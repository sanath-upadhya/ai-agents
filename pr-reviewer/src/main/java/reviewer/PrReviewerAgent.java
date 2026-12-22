package reviewer;

import reviewer.diff.DiffChunker;
import reviewer.github.ChangedFile;
import reviewer.github.GitHubClient;
import reviewer.github.PullRequest;
import reviewer.llm.OllamaClient;
import reviewer.review.PrReviewer;
import reviewer.review.Review;
import reviewer.review.ReviewFormatter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reviews a GitHub pull request with a model running on your own Mac.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="sanath-upadhya/churn-of-ages#42"
 *   mvn -q compile exec:java -Dexec.args="https://github.com/owner/repo/pull/42"
 *   mvn -q compile exec:java -Dexec.args="owner/repo#42 --show-thinking"
 *   mvn -q compile exec:java -Dexec.args="owner/repo#42 --post-comment"
 * </pre>
 *
 * By default it only READS from GitHub and prints the review. It saves a copy in reviews/,
 * plus the model's thinking in a second file next to it.
 * It writes to GitHub only when you add --post-comment.
 */
public class PrReviewerAgent {

    private static final Pattern SHORT_FORM = Pattern.compile("^([\\w.-]+/[\\w.-]+)#(\\d+)$");
    private static final Pattern URL_FORM = Pattern.compile("^https://github\\.com/([\\w.-]+/[\\w.-]+)/pull/(\\d+)\\S*$");

    /** The PR to review, plus the options from the command line. */
    record Args(String repo, int number, boolean postComment, String model, boolean showThinking) {
    }

    public static void main(String[] argv) throws Exception {
        Args args;
        try {
            args = parse(argv);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("""
                    Usage:  mvn -q compile exec:java -Dexec.args="owner/repo#123 [--show-thinking] [--post-comment] [--model NAME]"
                      owner/repo#123      the PR to review (a github.com PR link works too)
                      --show-thinking     print the model's thinking live while it works
                      --post-comment      ALSO post the review as a comment on the PR (writes to GitHub)
                      --model NAME        use a different Ollama model for this run""");
            System.exit(2);
            return;
        }

        Settings settings = Settings.fromEnv();
        if (args.model() != null) {
            settings = settings.withModel(args.model());
        }
        if (settings.githubToken().isBlank()) {
            System.err.println("Note: GITHUB_TOKEN isn't set, so only public repos will work.");
        }

        GitHubClient github = new GitHubClient(settings.githubApiUrl(), settings.githubToken());
        // With --show-thinking, the model's reasoning is printed as it arrives. It goes to
        // stderr, like the progress lines, so the review on stdout stays clean.
        OllamaClient model = args.showThinking()
                ? new OllamaClient(settings, text -> { System.err.print(text); System.err.flush(); })
                : new OllamaClient(settings);
        int exit = run(args, settings, github, model, Path.of("reviews"));
        System.exit(exit);
    }

    /** The whole run, separated from main() so tests can drive it with fakes. */
    static int run(Args args, Settings settings, GitHubClient github, reviewer.llm.LocalModel model, Path outDir)
            throws Exception {
        System.err.println("Reading PR #" + args.number() + " from " + args.repo() + "...");
        PullRequest pr = github.getPullRequest(args.repo(), args.number());
        List<ChangedFile> files = github.getChangedFiles(args.repo(), args.number());
        System.err.println("\"" + pr.title() + "\" changes " + files.size() + " files.");

        PrReviewer reviewer = new PrReviewer(model,
                new DiffChunker(settings.maxLinesWhole(), settings.maxLinesPerChunk()),
                settings.model(), System.err::println);
        Review review = reviewer.review(pr, files);
        String markdown = ReviewFormatter.markdown(review);

        // 1. Always: print it, and keep a copy.
        System.out.println();
        System.out.println(markdown);
        Files.createDirectories(outDir);
        Path saved = outDir.resolve(args.repo().replace('/', '_') + "_pr" + args.number() + ".md");
        Files.writeString(saved, markdown);
        System.err.println("Saved a copy to " + saved);

        String thinking = ReviewFormatter.thinkingMarkdown(review);
        if (thinking != null) {
            Path thinkingFile = outDir.resolve(args.repo().replace('/', '_') + "_pr" + args.number() + "_thinking.md");
            Files.writeString(thinkingFile, thinking);
            System.err.println("Saved the model's thinking to " + thinkingFile);
        }

        // 2. Only with --post-comment: write it to GitHub.
        if (args.postComment()) {
            boolean nothingReviewed = review.pieces() == 0 || review.problems().size() >= review.pieces();
            if (nothingReviewed && review.findings().isEmpty()) {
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
        String model = null;
        List<String> rest = new ArrayList<>(List.of(argv));
        for (int i = 0; i < rest.size(); i++) {
            String a = rest.get(i);
            switch (a) {
                case "--post-comment" -> post = true;
                case "--show-thinking" -> showThinking = true;
                case "--model" -> {
                    if (i + 1 >= rest.size()) {
                        throw new IllegalArgumentException("--model needs a name after it.");
                    }
                    model = rest.get(++i);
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
        for (Pattern p : List.of(SHORT_FORM, URL_FORM)) {
            Matcher m = p.matcher(target);
            if (m.matches()) {
                return new Args(m.group(1), Integer.parseInt(m.group(2)), post, model, showThinking);
            }
        }
        throw new IllegalArgumentException("I don't recognise \"" + target + "\". Use owner/repo#123 or a PR link.");
    }
}
