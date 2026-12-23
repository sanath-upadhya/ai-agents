package upgrader;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.build.BuildError;
import upgrader.build.BuildResult;
import upgrader.build.BuildRunner;
import upgrader.build.Phase;
import upgrader.llm.LocalModel;
import upgrader.llm.ModelReply;
import upgrader.pom.Coordinates;
import upgrader.report.UpgradeOutcome;
import upgrader.report.UpgradeOutcome.Status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The agent's loop, with a fake model and a fake build, so each test runs in a fraction of
 * a second and can script exactly what happens: a build that gets better, one that gets
 * worse, one that never changes. (SampleProjectEndToEndTest runs the real Maven build.)
 */
class UpgradeAgentTest {

    @TempDir
    Path tmp;
    Path project;
    final List<String> prompts = new ArrayList<>();
    final List<String> log = new ArrayList<>();
    static final Coordinates GUAVA = new Coordinates("com.google.guava", "guava");
    static final String MAIN = "src/main/java/demo/Order.java";

    @BeforeEach
    void setUp() throws IOException {
        project = tmp.resolve("my-project");
        write(project.resolve("pom.xml"), """
                <project>
                  <properties><guava.version>17.0</guava.version></properties>
                  <dependencies>
                    <dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId><version>${guava.version}</version></dependency>
                  </dependencies>
                </project>
                """);
        write(project.resolve(MAIN), """
                package demo;

                class Order {
                    // marker
                }
                """);
        write(project.resolve("src/test/java/demo/OrderTest.java"), """
                package demo;

                class OrderTest {
                    @Test
                    void works() { }
                }
                """);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static BuildResult pass() {
        return new BuildResult(Phase.PASSED, List.of(), "", Duration.ofSeconds(1), false);
    }

    static BuildResult fail(Phase phase, int errors) {
        List<BuildError> list = new ArrayList<>();
        for (int i = 1; i <= errors; i++) {
            list.add(new BuildError(MAIN, i, "cannot find symbol " + i));
        }
        return new BuildResult(phase, list, "[ERROR] " + MAIN + ":[1,1] cannot find symbol", Duration.ofSeconds(1), false);
    }

    /** A build that returns these results in order. */
    static BuildRunner builds(BuildResult... results) {
        Deque<BuildResult> queue = new ArrayDeque<>(Arrays.asList(results));
        return dir -> {
            assertFalse(queue.isEmpty(), "more builds than the test expected");
            return queue.poll();
        };
    }

    static String edit(String file, String find, String replace) {
        return """
                {"diagnosis": "Something moved.", "edits": [{"file": "%s", "find": "%s", "replace": "%s", "why": "because"}]}
                """.formatted(file, find, replace);
    }

    /** A model that answers fix prompts with these replies in order, and the summary prompt with a fixed line. */
    LocalModel model(String... replies) {
        Deque<String> queue = new ArrayDeque<>(Arrays.asList(replies));
        return (system, user) -> {
            if (system.contains("description of a pull request")) {
                return new ModelReply("- Moved things to the new API.", "summary thinking");
            }
            prompts.add(user);
            assertFalse(queue.isEmpty(), "the model was asked more often than the test expected");
            return new ModelReply(queue.poll(), "thinking for round " + prompts.size());
        };
    }

    UpgradeOutcome run(LocalModel model, BuildRunner builds) throws Exception {
        Settings settings = Settings.from(Map.of("UPGRADE_MODEL", "test-model"));
        return new UpgradeAgent(settings, model, builds, log::add)
                .run(new UpgradeRequest(project, GUAVA, "33.8.0-jre", tmp.resolve("run"), "none", false, null));
    }

    String work(String file) throws IOException {
        return Files.readString(tmp.resolve("run/work").resolve(file));
    }

    @Test
    void fixesTheBuildOverTwoRoundsAndWritesTheReport() throws Exception {
        UpgradeOutcome o = run(
                model(edit(MAIN, "// marker", "// fixed main code"), edit(MAIN, "// fixed main code", "// fixed tests too")),
                builds(pass(), fail(Phase.COMPILE, 2), fail(Phase.TEST_COMPILE, 3), pass()));

        assertEquals(Status.PASSED, o.status(), log.toString());
        assertEquals(2, o.rounds().size());
        assertTrue(work(MAIN).contains("// fixed tests too"));
        assertTrue(work("pom.xml").contains("<guava.version>33.8.0-jre</guava.version>"));
        assertTrue(Files.readString(project.resolve("pom.xml")).contains("<guava.version>17.0</guava.version>"),
                "your own project is never changed");
        assertFalse(o.rounds().get(0).undone(), "test-compile errors after compile errors is progress, even with more errors");

        assertTrue(prompts.get(0).contains("This is fix round 1 of at most 5"));
        assertTrue(prompts.get(1).contains("Round 1: you said: Something moved."), "round 2 is told what round 1 did");

        String report = Files.readString(o.runDir().resolve("report.md"));
        assertTrue(report.contains("**Result: builds and tests pass after 2 fix rounds**"), report);
        assertTrue(report.contains("- Moved things to the new API."), "the model's summary leads the report");
        assertTrue(report.contains("`pom.xml: property <guava.version>`: 17.0 → 33.8.0-jre"), report);
        String patch = Files.readString(o.runDir().resolve("upgrade.patch"));
        assertTrue(patch.contains("-  <properties><guava.version>17.0</guava.version></properties>"), patch);
        assertTrue(patch.contains("+    // fixed tests too"), patch);
        assertTrue(Files.readString(o.runDir().resolve("thinking.md")).contains("thinking for round 2"));
    }

    @Test
    void undoesARoundThatMakesTheBuildWorse() throws Exception {
        UpgradeOutcome o = run(
                model(edit(MAIN, "// marker", "// bad idea"), edit(MAIN, "// marker", "// good idea")),
                builds(pass(), fail(Phase.TEST_COMPILE, 1), fail(Phase.COMPILE, 4), pass()));

        assertEquals(Status.PASSED, o.status());
        assertTrue(o.rounds().get(0).undone());
        assertFalse(work(MAIN).contains("bad idea"), "round 1's edit was rolled back");
        assertTrue(work(MAIN).contains("good idea"));
        assertTrue(prompts.get(1).contains("which is worse, so these edits were undone"), prompts.get(1));
    }

    @Test
    void stopsWhenTheSameErrorsComeBackThreeTimes() throws Exception {
        UpgradeOutcome o = run(
                model(edit(MAIN, "// marker", "// try 1"), edit(MAIN, "// try 1", "// try 2")),
                builds(pass(), fail(Phase.COMPILE, 2), fail(Phase.COMPILE, 2), fail(Phase.COMPILE, 2)));
        assertEquals(Status.STUCK, o.status());
        assertEquals(2, o.rounds().size(), "it stopped without using all five rounds");
        assertTrue(Files.readString(o.runDir().resolve("report.md")).contains("## Last build errors"));
    }

    @Test
    void stopsAfterTheLastRound() throws Exception {
        Settings settings = Settings.from(Map.of("UPGRADE_MAX_ROUNDS", "1"));
        UpgradeOutcome o = new UpgradeAgent(settings, model(edit(MAIN, "// marker", "// try")),
                builds(pass(), fail(Phase.COMPILE, 2), fail(Phase.COMPILE, 1)), log::add)
                .run(new UpgradeRequest(project, GUAVA, "33.8.0-jre", tmp.resolve("run"), "none", false, null));
        assertEquals(Status.STILL_FAILING, o.status());
        assertEquals(1, o.lastBuild().errors().size(), "the best attempt is kept");
    }

    @Test
    void tellsTheModelWhyItsEditWasRejected() throws Exception {
        UpgradeOutcome o = run(
                model(edit("src/test/java/demo/OrderTest.java", "@Test", ""),
                        edit(MAIN, "// marker", "// real fix")),
                builds(pass(), fail(Phase.TESTS, 1), pass()));
        assertEquals(Status.PASSED, o.status());
        assertNull(o.rounds().get(0).after(), "nothing changed in round 1, so no build ran");
        assertTrue(prompts.get(1).contains("Rejected edit to src/test/java/demo/OrderTest.java: it removes a test"),
                prompts.get(1));
    }

    @Test
    void wontStartOnAProjectThatAlreadyFailsToBuild() throws Exception {
        UpgradeOutcome o = run(model(), builds(fail(Phase.COMPILE, 1)));
        assertEquals(Status.BASELINE_FAILED, o.status());
        assertTrue(prompts.isEmpty(), "the model is never asked");
        assertTrue(work("pom.xml").contains("17.0"), "the version wasn't changed");
    }

    @Test
    void stopsWhenTheVersionDoesntExist() throws Exception {
        UpgradeOutcome o = run(model(), builds(pass(), fail(Phase.RESOLVE, 1)));
        assertEquals(Status.VERSION_NOT_FOUND, o.status());
        assertTrue(prompts.isEmpty());
    }

    @Test
    void stopsWhenTheModelSaysItNeedsAPerson() throws Exception {
        UpgradeOutcome o = run(model("{\"diagnosis\":\"d\",\"edits\":[],\"give_up\":\"The class was removed with no replacement.\"}"),
                builds(pass(), fail(Phase.COMPILE, 1)));
        assertEquals(Status.GAVE_UP, o.status());
        assertTrue(o.message().contains("no replacement"));
    }

    @Test
    void saysSoWhenOllamaIsntRunning() throws Exception {
        LocalModel down = (s, u) -> {
            throw new IOException("Couldn't reach Ollama at http://localhost:11434. Is the Ollama app running?");
        };
        UpgradeOutcome o = run(down, builds(pass(), fail(Phase.COMPILE, 1)));
        assertEquals(Status.MODEL_FAILED, o.status());
        assertTrue(o.rounds().isEmpty());
    }

    @Test
    void nothingToDoWhenAlreadyOnThatVersion() throws Exception {
        Files.writeString(project.resolve("pom.xml"), Files.readString(project.resolve("pom.xml")).replace("17.0", "33.8.0-jre"));
        UpgradeOutcome o = run(model(), builds());
        assertEquals(Status.ALREADY_UP_TO_DATE, o.status());
    }

    @Test
    void namesTheBranchAfterTheUpgrade() {
        assertEquals("upgrade/guava-33.8.0-jre", UpgradeAgent.branchName(
                new UpgradeRequest(project, GUAVA, "33.8.0-jre", tmp, null, false, null)));
    }
}
