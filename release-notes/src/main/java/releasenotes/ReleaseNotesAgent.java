package releasenotes;

import releasenotes.github.GitHubClient;
import releasenotes.github.PrCollector;
import releasenotes.llm.LocalModel;
import releasenotes.llm.OllamaClient;
import releasenotes.notes.NotesFormatter;
import releasenotes.notes.NotesWriter;
import releasenotes.notes.ReleaseNotes;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes release notes for a GitHub repo from the PRs merged since its last tag.
 *
 * <pre>
 * mvn -q compile exec:java -Dexec.args="owner/repo"
 * mvn -q compile exec:java -Dexec.args="owner/repo --since v1.2.0 --base main"
 * mvn -q compile exec:java -Dexec.args="owner/repo --draft-release v1.3.0"
 * </pre>
 *
 * It only reads from GitHub unless you pass --draft-release, and even then it only makes a
 * draft, which you publish yourself.
 */
public final class ReleaseNotesAgent {

    private static final Pattern REPO = Pattern.compile(
            "^(?:https?://github\\.com/)?([\\w.-]+)/([\\w.-]+?)(?:\\.git)?(?:/.*)?$");

    static final String USAGE = """
            Usage: release-notes owner/repo [options]

              --since TAG            Notes since this tag (default: the highest version tag)
              --base BRANCH          The branch the PRs were merged into (default: the repo's default branch)
              --model NAME           Ollama model for this run (default: NOTES_MODEL, then REVIEW_MODEL, then qwen3.8:27b)
              --no-model             Write the notes from PR titles alone, without the model
              --show-thinking        Print the model's thinking while it works
              --out DIR              Where to save the notes (default: release-notes/)
              --draft-release TAG    Also create a DRAFT GitHub release with this tag and the notes as its text.
                                     Nothing is published and no tag is made until you press Publish on GitHub.
              --release-name NAME    The draft release's title (default: the tag)
            """;

    private ReleaseNotesAgent() {
    }

    public static void main(String[] args) {
        int code = run(args, Settings.fromEnv(), System.out, System.err);
        System.exit(code);
    }

    /** Options from the command line. */
    record Options(String repo, String since, String base, String model, boolean noModel, boolean showThinking,
                   Path outDir, String draftTag, String releaseName) {
    }

    static Options parse(String[] args) {
        String repo = null, since = null, base = null, model = null, draftTag = null, releaseName = null;
        boolean noModel = false, showThinking = false;
        Path out = Path.of("release-notes");
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--since" -> since = value(args, ++i, a);
                case "--base" -> base = value(args, ++i, a);
                case "--model" -> model = value(args, ++i, a);
                case "--no-model" -> noModel = true;
                case "--show-thinking" -> showThinking = true;
                case "--out" -> out = Path.of(value(args, ++i, a));
                case "--draft-release" -> draftTag = value(args, ++i, a);
                case "--release-name" -> releaseName = value(args, ++i, a);
                default -> {
                    if (a.startsWith("--") || repo != null) {
                        throw new IllegalArgumentException("Unknown option: " + a);
                    }
                    Matcher m = REPO.matcher(a.strip());
                    if (!m.matches()) {
                        throw new IllegalArgumentException("Give the repo as owner/name or a github.com link, not: " + a);
                    }
                    repo = m.group(1) + "/" + m.group(2);
                }
            }
        }
        if (repo == null) {
            throw new IllegalArgumentException("Which repo? Give it as owner/name.");
        }
        if (releaseName != null && draftTag == null) {
            throw new IllegalArgumentException("--release-name only works with --draft-release.");
        }
        return new Options(repo, since, base, model, noModel, showThinking, out, draftTag, releaseName);
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length || args[i].startsWith("--")) {
            throw new IllegalArgumentException(flag + " needs a value.");
        }
        return args[i];
    }

    static int run(String[] args, Settings settings, PrintStream out, PrintStream err) {
        Options opts;
        try {
            opts = parse(args);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.println();
            err.print(USAGE);
            return 2;
        }
        if (opts.model() != null) {
            settings = settings.withModel(opts.model());
        }
        if (opts.draftTag() != null && settings.githubToken().isBlank()) {
            err.println("--draft-release needs GITHUB_TOKEN with Contents: read and write on " + opts.repo() + ".");
            return 2;
        }

        GitHubClient github = new GitHubClient(settings.githubApiUrl(), settings.githubToken());
        try {
            PrCollector.Range range = new PrCollector(github, err::println)
                    .collect(opts.repo(), opts.since(), opts.base(), settings.skipLabels(), settings.maxPrs());
            err.println("Found " + range.prs().size() + " merged PR" + (range.prs().size() == 1 ? "" : "s") + ".");

            LocalModel model = null;
            if (!opts.noModel() && !range.prs().isEmpty()) {
                model = new OllamaClient(settings, opts.showThinking() ? s -> {
                    err.print(s);
                    err.flush();
                } : null);
            }
            ReleaseNotes notes = new NotesWriter(model, settings.model(), settings.batchSize(),
                    settings.maxBodyChars(), err::println).write(range);

            String markdown = NotesFormatter.notes(range, notes);
            String checks = NotesFormatter.checks(notes);
            out.println(markdown);
            err.println("---");
            err.println(NotesFormatter.footer(notes));
            if (!checks.isEmpty()) {
                err.println();
                err.print(checks);
            }

            Path saved = save(opts, range, markdown, checks, notes.thinking());
            err.println("Saved the notes to " + saved);

            if (opts.draftTag() != null) {
                return draftRelease(github, opts, range, markdown, notes, err);
            }
            return 0;
        } catch (IOException e) {
            err.println("Stopped: " + e.getMessage());
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            err.println("Stopped: interrupted.");
            return 1;
        }
    }

    private static int draftRelease(GitHubClient github, Options opts, PrCollector.Range range, String markdown,
                                    ReleaseNotes notes, PrintStream err) throws IOException, InterruptedException {
        if (notes.entries().isEmpty()) {
            err.println("Not making a draft release: no PRs were merged since " + range.fromTag() + ".");
            return 1;
        }
        if (opts.draftTag().equals(range.fromTag()) || github.releaseOrTagExists(opts.repo(), opts.draftTag())) {
            err.println("Not making a draft release: " + opts.draftTag()
                    + " already exists as a tag or release on " + opts.repo() + ". Pick a new tag.");
            return 1;
        }
        String name = opts.releaseName() != null ? opts.releaseName() : opts.draftTag();
        String url = github.createDraftRelease(opts.repo(), opts.draftTag(), range.base(), name, markdown);
        err.println("Made a draft release (not published, no tag yet): " + url);
        err.println("Read it on GitHub and press Publish when you're happy; that's when the tag " + opts.draftTag()
                + " is created on " + range.base() + ".");
        return 0;
    }

    /** Saves the notes, plus the "check" list and the model's thinking when there are any. Returns the notes file. */
    private static Path save(Options opts, PrCollector.Range range, String markdown, String checks, String thinking)
            throws IOException {
        Files.createDirectories(opts.outDir());
        String stem = safe(range.repo().replace('/', '_') + "_"
                + (range.fromTag() == null ? "start" : range.fromTag()) + "_to_" + range.base());
        Path notesFile = opts.outDir().resolve(stem + ".md");
        Files.writeString(notesFile, markdown, StandardCharsets.UTF_8);
        Path checkFile = opts.outDir().resolve(stem + "_check.md");
        if (checks.isEmpty()) {
            Files.deleteIfExists(checkFile);
        } else {
            Files.writeString(checkFile, checks, StandardCharsets.UTF_8);
        }
        Path thinkingFile = opts.outDir().resolve(stem + "_thinking.md");
        if (thinking.isBlank()) {
            Files.deleteIfExists(thinkingFile);
        } else {
            Files.writeString(thinkingFile, "# Model thinking\n\nA working draft: it can include ideas the model "
                    + "later dropped. Never published.\n\n" + thinking + "\n", StandardCharsets.UTF_8);
        }
        return notesFile;
    }

    private static String safe(String name) {
        return name.replaceAll("[^\\w.-]+", "-");
    }
}
