package swarm;

import swarm.agents.Specialist;
import swarm.diff.DiffChunker;
import swarm.github.ChangedFile;
import swarm.github.GitHubClient;
import swarm.github.PullRequest;
import swarm.llm.LocalModel;
import swarm.llm.OllamaClient;
import swarm.review.SwarmFormatter;
import swarm.review.SwarmReview;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reviews a GitHub pull request with a team of agents running on your own Mac.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="sanath-upadhya/churn-of-ages#42"
 *   mvn -q compile exec:java -Dexec.args="owner/repo#42 --agents security,correctness"
 *   mvn -q compile exec:java -Dexec.args="owner/repo#42 --show-thinking"
 *   mvn -q compile exec:java -Dexec.args="owner/repo#42 --post-comment"
 * </pre>
 *
 * By default it only READS from GitHub and prints the review. It saves a copy in reviews/,
 * plus every agent's thinking in a second file next to it.
 * It writes to GitHub only when you add --post-comment.
 */
public class PrReviewSwarm {

    private static final Pattern SHORT_FORM = Pattern.compile("^([\\w.-]+/[\\w.-]+)#(\\d+)$");
    private static final Pattern URL_FORM = Pattern.compile("^https://github\\.com/([\\w.-]+/[\\w.-]+)/pull/(\\d+)\\S*$");

    /** The PR to review, plus the options from the command line. */
    record Args(String repo, int number, boolean postComment, String model, String leadModel,
                boolean showThinking, List<Specialist> agents, boolean noLead, Integer parallel) {

        static Args of(String repo, int number) {
            return new Args(repo, number, false, null, null, false, List.of(Specialist.values()), false, null);
        }
    }

    public static void main(String[] argv) throws Exception {
        Args args;
        try {
            args = parse(argv);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("""
                    Usage:  mvn -q compile exec:java -Dexec.args="owner/repo#123 [options]"
                      owner/repo#123        the PR to review (a github.com PR link works too)
                      --agents a,b          which specialists to run (default: security,performance,tests,correctness)
                      --no-lead             skip the lead agent; merge duplicates with code only
                      --parallel N          send up to N requests to Ollama at once (default 1)
                      --model NAME          the Ollama model for every agent this run
                      --lead-model NAME     a different Ollama model for the lead agent
                      --show-thinking       print each agent's thinking live while it works
                      --post-comment        ALSO post the review as a comment on the PR (writes to GitHub)""");
            System.exit(2);
            return;
        }

        Settings settings = Settings.fromEnv();
        if (args.model() != null) {
            settings = settings.withModel(args.model());
        }
        if (args.leadModel() != null) {
            settings = settings.withLeadModel(args.leadModel());
        }
        if (args.parallel() != null) {
            settings = settings.withParallel(args.parallel());
        }
        if (settings.githubToken().isBlank()) {
            System.err.println("Note: GITHUB_TOKEN isn't set, so only public repos will work.");
        }

        // Live thinking only makes sense when one agent talks at a time; with several at
        // once the words would be mixed together. It's saved to the thinking file either way.
        Consumer<String> live = null;
        if (args.showThinking()) {
            if (settings.parallel() > 1) {
                System.err.println("Note: --show-thinking prints live only with one request at a time. "
                        + "The thinking is still saved to the thinking file.");
            } else {
                live = text -> {
                    System.err.print(text);
                    System.err.flush();
                };
            }
        }

        GitHubClient github = new GitHubClient(settings.githubApiUrl(), settings.githubToken());
        LocalModel specialists = new OllamaClient(settings, live);
        LocalModel lead = args.noLead() ? null : new OllamaClient(settings.forLead(), live);
        int exit = run(args, settings, github, specialists, lead, Path.of("reviews"));
        System.exit(exit);
    }

    /** The whole run, separated from main() so tests can drive it with fakes. */
    static int run(Args args, Settings settings, GitHubClient github, LocalModel specialists, LocalModel lead,
                   Path outDir) throws Exception {
        System.err.println("Reading PR #" + args.number() + " from " + args.repo() + "...");
        PullRequest pr = github.getPullRequest(args.repo(), args.number());
        List<ChangedFile> files = github.getChangedFiles(args.repo(), args.number());
        System.err.println("\"" + pr.title() + "\" changes " + files.size() + " files.");

        ReviewSwarm swarm = new ReviewSwarm(specialists, lead,
                new DiffChunker(settings.maxLinesWhole(), settings.maxLinesPerChunk()),
                args.agents(), settings.parallel(), settings.leadMaxFindings(),
                settings.model(), settings.leadModel(), System.err::println);
        SwarmReview review = swarm.review(pr, files);
        String markdown = SwarmFormatter.markdown(review);

        // 1. Always: print it, and keep a copy.
        System.out.println();
        System.out.println(markdown);
        Files.createDirectories(outDir);
        String base = args.repo().replace('/', '_') + "_pr" + args.number() + "_swarm";
        Path saved = outDir.resolve(base + ".md");
        Files.writeString(saved, markdown);
        System.err.println("Saved a copy to " + saved);

        String thinking = SwarmFormatter.thinkingMarkdown(review);
        if (thinking != null) {
            Path thinkingFile = outDir.resolve(base + "_thinking.md");
            Files.writeString(thinkingFile, thinking);
            System.err.println("Saved the agents' thinking to " + thinkingFile);
        }

        // 2. Only with --post-comment: write it to GitHub.
        if (args.postComment()) {
            if (review.nothingReviewed()) {
                System.err.println("Not posting: the review didn't complete, so there's nothing useful to post.");
                return 1;
            }
            String link = github.postComment(args.repo(), args.number(), markdown);
            System.err.println("Posted the review on the PR: " + link);
        }
        return review.problems().isEmpty() ? 0 : 1;
    }

    static Args parse(String[] argv) {
        String target = null;
        boolean post = false;
        boolean showThinking = false;
        boolean noLead = false;
        String model = null;
        String leadModel = null;
        Integer parallel = null;
        List<Specialist> agents = List.of(Specialist.values());
        List<String> rest = new ArrayList<>(List.of(argv));
        for (int i = 0; i < rest.size(); i++) {
            String a = rest.get(i);
            switch (a) {
                case "--post-comment" -> post = true;
                case "--show-thinking" -> showThinking = true;
                case "--no-lead" -> noLead = true;
                case "--model" -> model = valueAfter(rest, i++, a);
                case "--lead-model" -> leadModel = valueAfter(rest, i++, a);
                case "--agents" -> agents = Specialist.parseList(valueAfter(rest, i++, a));
                case "--parallel" -> {
                    String v = valueAfter(rest, i++, a);
                    try {
                        parallel = Integer.parseInt(v);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("--parallel needs a number, not \"" + v + "\".");
                    }
                    if (parallel < 1) {
                        throw new IllegalArgumentException("--parallel needs a number of 1 or more.");
                    }
                }
                default -> {
                    if (a.startsWith("--")) {
                        throw new IllegalArgumentException("Unknown option: " + a);
                    }
                    if (target != null) {
                        throw new IllegalArgumentException("Give one PR at a time.");
                    }
                    target = a;
                }
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("Which PR should I review?");
        }
        if (noLead && leadModel != null) {
            throw new IllegalArgumentException("--lead-model and --no-lead don't go together.");
        }
        for (Pattern p : List.of(SHORT_FORM, URL_FORM)) {
            Matcher m = p.matcher(target);
            if (m.matches()) {
                return new Args(m.group(1), Integer.parseInt(m.group(2)), post, model, leadModel, showThinking,
                        agents, noLead, parallel);
            }
        }
        throw new IllegalArgumentException("I don't recognise \"" + target + "\". Use owner/repo#123 or a PR link.");
    }

    private static String valueAfter(List<String> args, int i, String option) {
        if (i + 1 >= args.size() || args.get(i + 1).startsWith("--")) {
            throw new IllegalArgumentException(option + " needs a value after it.");
        }
        return args.get(i + 1);
    }
}
