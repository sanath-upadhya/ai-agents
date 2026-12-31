package docsync;

import docsync.controlplane.ControlPlaneEvents;
import docsync.find.CandidateFinder;
import docsync.find.ChangeAnalysis;
import docsync.find.CodeIndex;
import docsync.fix.Fixer;
import docsync.fix.Outcome;
import docsync.git.ChangeSet;
import docsync.git.FileDiff;
import docsync.git.Git;
import docsync.llm.ChatModel;
import docsync.llm.OllamaClient;
import docsync.report.Fixes;
import docsync.report.ReportWriter;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The command line.
 *
 * <pre>
 * docs-sync [path-to-repo] [--base REF] [--apply] [--check] [--model NAME] [--max N]
 *           [--no-think] [--show-thinking] [--sample] [--out DIR]
 * </pre>
 *
 * It compares your repository with a starting point, finds the docs the change may have made
 * wrong, asks the model about each one, checks the fixes, and writes a report and a patch.
 * Your files change only with --apply.
 */
public final class DocsSync {

    /** Options from the command line. */
    record Options(Path repo, String base, boolean apply, boolean check, String model, Integer max, boolean noThink,
                   boolean showThinking, boolean sample, Path out) {
    }

    /** The result of a run, for tests and the exit code. */
    public record Result(List<Outcome> outcomes, Path reportDir, List<String> written) {
        public long outOfDate() {
            return outcomes.stream().filter(o -> o.status() == Outcome.Status.FIXED
                    || o.status() == Outcome.Status.NEEDS_A_PERSON).count();
        }
    }

    private static final String USAGE = """
            Usage: docs-sync [path-to-repo] [options]

            Finds the README sections and Javadoc that your code change made out of date, and fixes them.
            Compares the repo with --base (default: where your branch left main) up to the files on disk now.

              --base REF        compare with this branch, tag or commit
              --apply           write the fixes into your files (default: only write a patch)
              --check           exit with code 1 if anything is out of date (for scripts and git hooks)
              --model NAME      use this Ollama model (default qwen3.8:27b, or DOCS_SYNC_MODEL / REVIEW_MODEL)
              --max N           check at most N doc blocks (default 25)
              --no-think        turn the model's thinking off (faster)
              --show-thinking   print the model's thinking after each block
              --sample          build the sample repo under runs/ and run on it
              --out DIR         where to write the report (default runs/)
            """;

    private DocsSync() {
    }

    public static void main(String[] args) {
        Options o;
        try {
            o = parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println();
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        if (o == null) {
            System.out.println(USAGE);
            return;
        }
        try {
            Settings settings = Settings.fromEnv();
            if (o.model() != null) {
                settings = settings.withModel(o.model());
            }
            if (o.max() != null) {
                settings = settings.withMaxCandidates(o.max());
            }
            if (o.noThink()) {
                settings = settings.withThink(false);
            }
            Path repo = o.repo();
            if (o.sample()) {
                repo = SampleRepo.create(Path.of("sample"), o.out().resolve("sample-repo-" + stamp()));
                System.out.println("Built the sample repo at " + repo);
            }
            Result r = run(repo, o, settings, new OllamaClient(settings), System.out);
            System.exit(o.check() && r.outOfDate() > 0 ? 1 : 0);
        } catch (IOException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.exit(130);
        }
    }

    static Options parse(String[] args) {
        Path repo = Path.of(".");
        String base = null;
        boolean apply = false;
        boolean check = false;
        String model = null;
        Integer max = null;
        boolean noThink = false;
        boolean showThinking = false;
        boolean sample = false;
        Path out = Path.of("runs");
        boolean repoSet = false;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "-h", "--help" -> {
                    return null;
                }
                case "--base" -> base = value(args, ++i, a);
                case "--apply" -> apply = true;
                case "--check" -> check = true;
                case "--model" -> model = value(args, ++i, a);
                case "--max" -> {
                    try {
                        max = Integer.parseInt(value(args, ++i, a));
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("--max needs a number.");
                    }
                }
                case "--no-think" -> noThink = true;
                case "--show-thinking" -> showThinking = true;
                case "--sample" -> sample = true;
                case "--out" -> out = Path.of(value(args, ++i, a));
                default -> {
                    if (a.startsWith("-")) {
                        throw new IllegalArgumentException("Unknown option " + a + ".");
                    }
                    if (repoSet) {
                        throw new IllegalArgumentException("Only one repository path, please.");
                    }
                    repo = Path.of(a);
                    repoSet = true;
                }
            }
        }
        if (sample && repoSet) {
            throw new IllegalArgumentException("--sample builds its own repo, so leave the path out.");
        }
        return new Options(repo, base, apply, check, model, max, noThink, showThinking, sample, out);
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length || args[i].startsWith("--")) {
            throw new IllegalArgumentException(flag + " needs a value.");
        }
        return args[i];
    }

    /** The whole run, with the model passed in so tests can use a fake one. */
    static Result run(Path repoPath, Options o, Settings settings, ChatModel model, PrintStream out)
            throws IOException, InterruptedException {
        long t0 = System.nanoTime();
        Git git = new Git(repoPath.toAbsolutePath().normalize());
        if (!Files.isDirectory(git.repo()) || !git.isRepo()) {
            throw new IOException(repoPath + " isn't a git repository. The agent needs git to see what changed.");
        }
        ChangeSet changes = ChangeSet.load(git, o.base());
        String repoName = changes.root().getFileName().toString();
        if (changes.isEmpty()) {
            out.println("Nothing changed since " + changes.baseLabel() + ", so there's nothing to check.");
            return new Result(List.of(), null, List.of());
        }
        CodeIndex index = CodeIndex.load(changes.git(), changes.root());
        ChangeAnalysis analysis = ChangeAnalysis.of(changes, index);
        CandidateFinder.Found found = new CandidateFinder(changes, analysis, index, settings).find();
        out.println("Compared " + repoName + " with " + changes.baseLabel() + ": " + changes.files().size()
                + " file" + (changes.files().size() == 1 ? "" : "s") + " changed.");
        if (found.toCheck().isEmpty()) {
            out.println("No README section or Javadoc looks affected by this change.");
            return new Result(List.of(), null, List.of());
        }
        out.println("Checking " + found.toCheck().size() + " doc block" + (found.toCheck().size() == 1 ? "" : "s")
                + " with " + model.name()
                + (found.skipped().isEmpty() ? "" : " (" + found.skipped().size() + " more over the limit)") + ":");

        // Read every file once. The model, the patch and --apply all work from these same texts.
        Map<String, String> raw = new HashMap<>();
        Map<String, String> lf = new HashMap<>();
        Function<String, String> text = path -> lf.computeIfAbsent(path, p -> {
            String r = changes.current(p).orElse("");
            raw.put(p, r);
            return r.replace("\r\n", "\n");
        });

        List<String> changedFiles = changes.files().stream().map(FileDiff::path).toList();
        Fixer fixer = new Fixer(model, analysis, changes.baseLabel(), changedFiles, out::println, settings.model());
        List<Outcome> outcomes = fixer.run(found.toCheck(), text);
        if (o.showThinking()) {
            for (Outcome oc : outcomes) {
                if (!oc.thinking().isBlank()) {
                    out.println("\n--- thinking: " + oc.candidate().where() + " ---\n" + oc.thinking().strip());
                }
            }
        }

        Map<String, String> fixedLf = Fixes.newTexts(outcomes, text);
        Map<String, String> before = new LinkedHashMap<>();
        Map<String, String> after = new LinkedHashMap<>();
        for (var e : fixedLf.entrySet()) {
            String r = raw.get(e.getKey());
            before.put(e.getKey(), r);
            after.put(e.getKey(), r.contains("\r\n") ? e.getValue().replace("\n", "\r\n") : e.getValue());
        }

        // Control-plane gate (opt-in via env; standalone this always approves):
        // applying the edits — writing the patch or, with --apply, the files —
        // is the consequential step, so the operator decides first. Deny
        // discards the edits: no patch, nothing applied, report still written.
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv();
        boolean applyApproved = true;
        if (events.enabled() && !after.isEmpty()) {
            long fixedCount = outcomes.stream().filter(x -> x.status() == Outcome.Status.FIXED).count();
            applyApproved = events.requestApproval("apply_edits",
                    "Apply " + fixedCount + " doc fix(es) in " + repoName + "?",
                    "Files: " + String.join(", ", after.keySet())
                            + (o.apply() ? " (written into your files)" : " (written as a patch)")
                            + "; deny discards the edits");
            out.println(applyApproved
                    ? "Control plane: applying the doc fixes (approved)."
                    : "Control plane: operator denied applying the doc fixes; discarding them.");
        }
        events.done(applyApproved ? "completed" : "apply denied");

        Path dir = o.out().resolve(repoName + "_" + stamp());
        Files.createDirectories(dir);
        String patch = applyApproved ? Fixes.patch(before, after) : "";
        if (!patch.isEmpty()) {
            Files.writeString(dir.resolve("docs-sync.patch"), patch, StandardCharsets.UTF_8);
        }
        List<String> written = List.of();
        if (o.apply() && applyApproved && !after.isEmpty()) {
            written = Fixes.apply(changes.root(), before, after);
        }
        long secs = Math.round((System.nanoTime() - t0) / 1e9);
        String report = ReportWriter.write(new ReportWriter.Run(repoName, changes.baseLabel(), changes.files().size(),
                model.name(), analysis, outcomes, found.skipped(), !written.isEmpty(), !patch.isEmpty(), secs));
        Files.writeString(dir.resolve("report.md"), report, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("thinking.md"), ReportWriter.thinking(outcomes), StandardCharsets.UTF_8);

        out.println();
        long fixed = outcomes.stream().filter(x -> x.status() == Outcome.Status.FIXED).count();
        long person = outcomes.stream().filter(x -> x.status() == Outcome.Status.NEEDS_A_PERSON).count();
        out.println(ReportWriter.headline((int) fixed, (int) person, !written.isEmpty(), !patch.isEmpty()));
        out.println("Report: " + dir.resolve("report.md"));
        if (!written.isEmpty()) {
            out.println("Wrote fixes to " + String.join(", ", written) + ". Review them with: git diff");
        } else if (!patch.isEmpty()) {
            out.println("Patch: " + dir.resolve("docs-sync.patch") + "  (apply with: git apply <patch>, or run again with --apply)");
        }
        return new Result(outcomes, dir, written);
    }

    private static String stamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
    }
}
