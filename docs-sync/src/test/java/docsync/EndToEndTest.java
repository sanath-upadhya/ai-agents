package docsync;

import docsync.find.Candidate;
import docsync.find.ChangeAnalysis;
import docsync.find.JavaSource;
import docsync.fix.Fixer;
import docsync.fix.Outcome;
import docsync.git.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the whole agent on the sample repo (real git, real files, real checks) with a scripted
 * model in place of Ollama.
 */
class EndToEndTest {

    private static final String SENDER = "src/main/java/com/example/invoice/InvoiceSender.java";
    private static final String MAIN = "src/main/java/com/example/invoice/Main.java";

    @TempDir
    Path tmp;

    private DocsSync.Options options(boolean apply, Path out) {
        return new DocsSync.Options(Path.of("."), null, apply, false, null, null, false, false, false, out);
    }

    @Test
    void findsChecksAndFixesTheSampleWithoutTouchingFiles() throws Exception {
        Path repo = SampleRepo.create(Path.of("sample"), tmp.resolve("repo"));
        Map<String, String> before = read(repo, "README.md", SENDER, MAIN);
        ScriptedDocsModel model = new ScriptedDocsModel(ScriptedDocsModel::sampleAnswer);
        ByteArrayOutputStream console = new ByteArrayOutputStream();

        DocsSync.Result r = DocsSync.run(repo, options(false, tmp.resolve("runs")), Settings.defaults(), model,
                new PrintStream(console, true, StandardCharsets.UTF_8));

        Map<String, Outcome.Status> byBlock = r.outcomes().stream().collect(Collectors.toMap(
                o -> o.candidate().where(), Outcome::status));
        assertEquals(8, r.outcomes().size(), byBlock.toString());
        assertEquals(6, count(r, Outcome.Status.FIXED), byBlock.toString());
        assertEquals(2, count(r, Outcome.Status.UP_TO_DATE), byBlock.toString());
        assertEquals(6, r.outOfDate());

        // The proven @param mistake is found by the program and goes first.
        Outcome send = r.outcomes().get(0);
        assertEquals("InvoiceSender.send(String, boolean)", send.candidate().where());
        assertEquals(3, send.candidate().facts().size());
        assertTrue(send.newBlock().contains("     * @param accountId the account's id"), send.newBlock() + send.refused() + send.status());
        assertTrue(send.newBlock().contains("     * @param dryRun if true"));

        // The Options section needed the second try, and the Configuration section an unreadable answer retried.
        Outcome options = find(r, "README.md, \"Options\"");
        assertEquals(Outcome.Status.FIXED, options.status());
        assertFalse(options.refused().isEmpty(), "the first try's refusal is kept for the report");
        assertEquals(Outcome.Status.FIXED, find(r, "README.md, \"Configuration\"").status());

        // Nothing written without --apply.
        assertEquals(before, read(repo, "README.md", SENDER, MAIN));
        Path patch = r.reportDir().resolve("docs-sync.patch");
        assertTrue(Files.exists(patch));
        Git.Result check = new Git(repo).run("apply", "--check", patch.toAbsolutePath().toString());
        assertTrue(check.ok(), "git apply accepts the patch: " + check.err());

        String report = Files.readString(r.reportDir().resolve("report.md"));
        assertTrue(report.contains("**6 doc blocks are out of date: 6 fixed in docs-sync.patch.**"), report);
        assertTrue(report.contains("Removed from all code: `--max-retries` (flag), `INVOICE_TIMEOUT_SECONDS` (setting)"), report);
        assertTrue(report.contains("Signature changed: `send(String)` → `send(String, boolean)`"), report);
        assertTrue(report.contains("### Checked and still right"));
        assertTrue(Files.readString(r.reportDir().resolve("thinking.md")).contains("Thinking about: InvoiceSender.send"));

        // What the model was told about the README's Usage section.
        String usagePrompt = model.prompts.stream().filter(p -> p.contains("## The documentation block (README.md, \"Usage\""))
                .findFirst().orElseThrow();
        assertTrue(usagePrompt.contains("Mentions `--max-retries`, a flag the change removed"));
        assertTrue(usagePrompt.contains("-                case \"--max-retries\""), "the diff hunk is in the prompt");
        assertTrue(console.toString(StandardCharsets.UTF_8).contains("Patch: "));
    }

    @Test
    void applyWritesTheFixesAndLeavesCodeAlone() throws Exception {
        Path repo = SampleRepo.create(Path.of("sample"), tmp.resolve("repo"));
        Map<String, String> before = read(repo, SENDER, MAIN);
        ScriptedDocsModel model = new ScriptedDocsModel(ScriptedDocsModel::sampleAnswer);

        DocsSync.Result r = DocsSync.run(repo, options(true, tmp.resolve("runs")), Settings.defaults(), model,
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

        assertEquals(List.of("README.md", SENDER, MAIN), r.written().stream().sorted().toList());
        String readme = Files.readString(repo.resolve("README.md"));
        assertFalse(readme.contains("--max-retries"));
        assertFalse(readme.contains("INVOICE_TIMEOUT_SECONDS"));
        assertTrue(readme.contains("java -jar invoice-sender.jar --customer C-1042 --retries 3"));
        assertTrue(readme.contains("| `--dry-run` | Print the invoices instead of sending them |"));
        assertTrue(readme.contains("boolean sent = sender.send(\"C-1042\", false);"));
        assertTrue(readme.endsWith("## License\n\nMIT\n"), "the rest of the README is untouched");

        for (String path : List.of(SENDER, MAIN)) {
            String now = Files.readString(repo.resolve(path));
            assertFalse(now.equals(before.get(path)), path + " got its Javadoc fixed");
            assertTrue(JavaSource.sameCode(before.get(path), now), path + ": code unchanged");
        }
        assertTrue(Files.readString(repo.resolve(SENDER)).contains(
                "     * @param accountId the account's id, for example \"C-1042\"\n"
                        + "     * @param dryRun if true, print the invoice instead of sending it\n"
                        + "     * @return true"));
        // The only uncommitted changes are the doc fixes.
        String status = new Git(repo).must("status", "--porcelain");
        assertEquals(3, status.lines().count(), status);
    }

    @Test
    void nothingChangedMeansNothingToDo() throws Exception {
        Path repo = SampleRepo.create(Path.of("sample"), tmp.resolve("repo"));
        DocsSync.Options o = new DocsSync.Options(Path.of("."), "HEAD", false, false, null, null, false, false, false,
                tmp.resolve("runs"));
        ScriptedDocsModel model = new ScriptedDocsModel(p -> null);
        DocsSync.Result r = DocsSync.run(repo, o, Settings.defaults(), model,
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(r.outcomes().isEmpty());
        assertNull(r.reportDir());
        assertTrue(model.prompts.isEmpty());
    }

    @Test
    void uncommittedChangesAndNewFilesCount() throws Exception {
        Path repo = SampleRepo.create(Path.of("sample"), tmp.resolve("repo"));
        Git git = new Git(repo);
        git.must("checkout", "-q", "main");
        // An uncommitted edit on main, plus a new file that git doesn't track yet.
        Path main = repo.resolve(MAIN);
        Files.writeString(main, Files.readString(main).replace("\"--max-retries\"", "\"--attempts\""));
        Files.writeString(repo.resolve("NOTES.md"), "Remember `--max-retries` defaults to 3.\n");
        ScriptedDocsModel model = new ScriptedDocsModel(p ->
                "{\"stale\": true, \"reason\": \"Renamed.\", \"edits\": []}");

        DocsSync.Result r = DocsSync.run(repo, options(false, tmp.resolve("runs")), Settings.defaults(), model,
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

        List<String> where = r.outcomes().stream().map(o -> o.candidate().where()).toList();
        assertTrue(where.stream().anyMatch(w -> w.startsWith("NOTES.md")), where.toString());
        assertTrue(where.stream().anyMatch(w -> w.startsWith("README.md, \"Options\"")), where.toString());
        assertTrue(r.outcomes().stream().allMatch(o -> o.status() == Outcome.Status.NEEDS_A_PERSON),
                "stale with no edits goes to a person");
        assertTrue(r.written().isEmpty());
        assertFalse(Files.exists(r.reportDir().resolve("docs-sync.patch")), "no fixes, no patch");
    }

    @Test
    void notARepository() {
        assertThrows(java.io.IOException.class, () -> DocsSync.run(tmp, options(false, tmp.resolve("runs")),
                Settings.defaults(), new ScriptedDocsModel(p -> null),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)));
    }

    @Test
    void aProvenMistakeStaysEvenIfTheModelDisagrees() throws Exception {
        String file = """
                class A {
                    /**
                     * @param old gone
                     */
                    void f(int now) {
                    }
                }
                """;
        Candidate c = new Candidate(Candidate.Kind.JAVADOC, "A.java", 2, 4, "A.f(int)", List.of("Signature changed."),
                List.of("`@param old` names a parameter that f(int) doesn't have."), "", 0);
        Fixer fixer = new Fixer(new ScriptedDocsModel(p -> "{\"stale\": false, \"reason\": \"Looks fine.\"}"),
                ChangeAnalysis.empty(), "main", List.of("A.java"), s -> { });
        Outcome o = fixer.run(List.of(c), p -> file).get(0);
        assertEquals(Outcome.Status.NEEDS_A_PERSON, o.status());
        assertTrue(o.reason().contains("Looks fine."));

        Fixer broken = new Fixer(new ScriptedDocsModel(p -> "no json at all"), ChangeAnalysis.empty(), "main",
                List.of("A.java"), s -> { });
        assertEquals(Outcome.Status.NEEDS_A_PERSON, broken.run(List.of(c), p -> file).get(0).status());
    }

    @Test
    void commandLineOptions() {
        DocsSync.Options o = DocsSync.parse(new String[] {"../repo", "--base", "develop", "--apply", "--check",
                "--model", "nemotron-cascade3", "--max", "5", "--no-think", "--show-thinking"});
        assertEquals(Path.of("../repo"), o.repo());
        assertEquals("develop", o.base());
        assertTrue(o.apply() && o.check() && o.noThink() && o.showThinking());
        assertEquals("nemotron-cascade3", o.model());
        assertEquals(5, o.max());
        assertNull(DocsSync.parse(new String[] {"--help"}));
        assertThrows(IllegalArgumentException.class, () -> DocsSync.parse(new String[] {"--base"}));
        assertThrows(IllegalArgumentException.class, () -> DocsSync.parse(new String[] {"--wat"}));
        assertThrows(IllegalArgumentException.class, () -> DocsSync.parse(new String[] {"--sample", "x"}));
        assertThrows(IllegalArgumentException.class, () -> DocsSync.parse(new String[] {"--max", "lots"}));
    }

    private static long count(DocsSync.Result r, Outcome.Status s) {
        return r.outcomes().stream().filter(o -> o.status() == s).count();
    }

    private static Outcome find(DocsSync.Result r, String prefix) {
        return r.outcomes().stream().filter(o -> o.candidate().where().startsWith(prefix)).findFirst().orElseThrow();
    }

    private static Map<String, String> read(Path repo, String... paths) throws Exception {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String p : paths) {
            out.put(p, Files.readString(repo.resolve(p)));
        }
        return out;
    }
}
