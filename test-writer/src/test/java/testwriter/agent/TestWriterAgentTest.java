package testwriter.agent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import testwriter.Settings;
import testwriter.llm.AssistantTurn;
import testwriter.project.Sandbox;
import testwriter.project.TargetClass;
import testwriter.run.TestCaseResult;
import testwriter.run.TestRunResult;
import testwriter.run.TestRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static testwriter.agent.ScriptedModel.call;
import static testwriter.agent.ScriptedModel.finish;
import static testwriter.agent.ScriptedModel.runTests;
import static testwriter.agent.ScriptedModel.write;

/**
 * The agent loop, with a scripted model and a pretend test runner (no Maven, no Ollama).
 * The sandbox is a real copy of sample-project.
 */
class TestWriterAgentTest {

    private static final TargetClass TARGET = TargetClass.parse("com.example.shop.PriceCalculator");

    @TempDir
    Path tmp;

    private Sandbox sandbox;
    private final List<String> log = new ArrayList<>();

    @BeforeEach
    void copySampleProject() throws Exception {
        sandbox = Sandbox.copyOf(Path.of("sample-project"), tmp.resolve("project"));
    }

    /** A valid test file with these test methods. A method whose name contains "wrong" fails in the pretend runner. */
    static String testFile(String... names) {
        StringBuilder sb = new StringBuilder("""
                package com.example.shop;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;

                class PriceCalculatorGeneratedTest {
                """);
        for (String n : names) {
            sb.append("    @Test\n    void ").append(n).append("() {\n        assertEquals(2, 1 + 1);\n    }\n\n");
        }
        return sb.append("}\n").toString();
    }

    /** Fails every test whose name contains "wrong", unless the program disabled it. */
    private TestRunner pretendRunner(List<String> runsSeen) {
        return (dir, testClass, classUnderTest) -> {
            try {
                String src = Files.readString(dir.resolve(TARGET.testPath()));
                runsSeen.add(src);
                List<TestCaseResult> results = new ArrayList<>();
                for (String name : new TestFileGuard(TARGET, 1).check(TestFileGuard.stripBugMarkers(src)).testNames()) {
                    boolean disabled = java.util.regex.Pattern.compile(
                            "Disabled\\(\"Suspected bug[^\\n]*\\)\\s*@Test\\s*void " + name + "\\(").matcher(src).find();
                    if (disabled) {
                        results.add(TestCaseResult.skipped(name));
                    } else if (name.contains("wrong")) {
                        results.add(TestCaseResult.failed(name, "expected: <0.00> but was: <5.99>"));
                    } else {
                        results.add(TestCaseResult.passed(name));
                    }
                }
                boolean broken = results.stream().anyMatch(TestCaseResult::broken);
                return new TestRunResult(broken ? TestRunResult.Status.FAILED : TestRunResult.Status.PASSED,
                        results, List.of(), "", null, Duration.ofSeconds(1));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    private AgentResult run(ScriptedModel model, Settings settings, List<String> runsSeen) throws Exception {
        return new TestWriterAgent(settings, model, pretendRunner(runsSeen), log::add, false).run(sandbox, TARGET);
    }

    private AgentResult run(ScriptedModel model) throws Exception {
        return run(model, Settings.defaults(), new ArrayList<>());
    }

    @Test
    void readsWritesRunsFixesAndFinishes() throws Exception {
        String v1 = testFile("addsLines", "emptyOrder", "wrongExpectation");
        String v2 = testFile("addsLines", "emptyOrder", "rightExpectation");
        ScriptedModel model = new ScriptedModel()
                .then(call("read_file", "path", "src/main/java/com/example/shop/LineItem.java"))
                .then(write(v1))
                .then(runTests())
                .then(write(v2), runTests())
                .then(finish());
        List<String> runs = new ArrayList<>();
        AgentResult result = run(model, Settings.defaults(), runs);

        assertEquals(AgentResult.Status.PASSED, result.status(), result.problem());
        assertTrue(result.finishedByAgent());
        assertEquals(2, result.runs().size());
        assertEquals(v2, result.finalSource());
        assertEquals(v2, Files.readString(sandbox.root().resolve(TARGET.testPath())), "the test was written in the sandbox");
        assertFalse(Files.exists(Path.of("sample-project/src/test")), "the real project is never touched");
        assertEquals(List.of("wrongExpectation"), result.removedTests());

        // The model saw the file it asked for, and then the failure it had to fix.
        assertTrue(model.lastToolResultBefore(2).contains("public record LineItem"));
        String failure = model.lastToolResultBefore(4);
        assertTrue(failure.startsWith("Run 1 of 6: 1 of 3 tests failed: wrongExpectation."), failure);
        assertTrue(failure.contains("expected: <0.00> but was: <5.99>"));
        // The first message holds the class under test and names the other files.
        String first = model.received.get(0).get(1).content();
        assertTrue(first.contains("public class PriceCalculator"));
        assertTrue(first.contains("- src/main/java/com/example/shop/Coupon.java"));
        assertTrue(first.contains("Mockito is NOT available"));
        assertTrue(result.changedFiles().isEmpty());
    }

    @Test
    void finishIsRefusedUntilTheLatestVersionPassed() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(write(testFile("a", "b", "c")))
                .then(finish())
                .then(runTests())
                .then(write(testFile("a", "b", "c", "d")))
                .then(finish())
                .then(runTests())
                .then(finish());
        AgentResult result = run(model);

        assertTrue(model.lastToolResultBefore(3).startsWith("Not finished: you haven't run the tests yet."));
        assertTrue(model.lastToolResultBefore(6).startsWith("Not finished: the file changed after the last run."));
        assertEquals(AgentResult.Status.PASSED, result.status());
        assertEquals(7, result.turns());
    }

    @Test
    void refusedVersionsAreNotSaved() throws Exception {
        String weakened = testFile("a", "b", "c").replace("    @Test\n    void c", "    @org.junit.jupiter.api.Disabled\n    @Test\n    void c");
        ScriptedModel model = new ScriptedModel()
                .then(write(weakened))
                .then(runTests())
                .then(write(testFile("a", "b", "c")), runTests())
                .then(finish());
        AgentResult result = run(model);

        assertTrue(model.lastToolResultBefore(2).startsWith("Not saved."), model.lastToolResultBefore(2));
        assertTrue(model.lastToolResultBefore(3).startsWith("There's no test file yet."));
        assertEquals(1, result.rejectedWrites());
        assertEquals(1, result.versions());
        assertEquals(AgentResult.Status.PASSED, result.status());
    }

    @Test
    void aFailingTestCanBeSetAsideAsASuspectedBug() throws Exception {
        String v1 = testFile("a", "b", "wrongButDocumented");
        ScriptedModel model = new ScriptedModel()
                .then(write(v1))
                .then(call("report_bug", "test_method", "b", "reason", "it passed, so this must be refused"))
                .then(runTests())
                .then(call("report_bug", "test_method", "wrongButDocumented", "reason", "Javadoc says \"at or above\" 50.00 ships free"))
                .then(write(v1 + "\n"))   // the model rewrites the file without the marker: the program puts it back
                .then(runTests())
                .then(finish());
        List<String> runs = new ArrayList<>();
        AgentResult result = run(model, Settings.defaults().withMaxBugReports(1), runs);

        assertTrue(model.lastToolResultBefore(3).startsWith("Not set aside: you can only set aside a test that failed in the latest run"));
        assertTrue(model.lastToolResultBefore(5).startsWith("Set aside wrongButDocumented as a suspected bug"));
        assertEquals(AgentResult.Status.PASSED, result.status(), result.problem());
        assertEquals("Javadoc says \"at or above\" 50.00 ships free", result.bugReports().get("wrongButDocumented"));
        assertTrue(result.finalSource().contains("@org.junit.jupiter.api.Disabled(\"Suspected bug in PriceCalculator: Javadoc says 'at or above' 50.00 ships free\")"));
        assertTrue(result.lastRun().headline().contains("1 set aside as suspected bugs"));
    }

    @Test
    void bugReportsAreCappedAndOnlyForFailingTests() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(write(testFile("a", "wrongOne", "wrongTwo")))
                .then(runTests())
                .then(call("report_bug", "test_method", "a", "reason", "x"))
                .then(call("report_bug", "test_method", "wrongOne", "reason", "doc says so"))
                .then(call("report_bug", "test_method", "wrongTwo", "reason", "doc says so too"));
        AgentResult result = run(model, Settings.defaults().withMaxBugReports(1), new ArrayList<>());

        assertTrue(model.lastToolResultBefore(4).startsWith("Not set aside: a didn't fail"));
        assertTrue(model.lastToolResultBefore(5).startsWith("Set aside wrongOne"));
        assertTrue(model.lastToolResultBefore(6).startsWith("Not set aside: you've used all 1 bug reports"));
        assertEquals(1, result.bugReports().size());
        assertTrue(result.finalSource().contains("Suspected bug in PriceCalculator: doc says so\")"));
        assertFalse(result.finalSource().contains("doc says so too"));
    }

    @Test
    void stopsWhenTheTestRunsAreUsedUp() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(write(testFile("a", "b", "wrongOne")))
                .then(runTests())
                .then(write(testFile("a", "b", "wrongTwo")))
                .then(runTests())
                .then(write(testFile("a", "b", "wrongThree")))
                .then(runTests());
        AgentResult result = run(model, Settings.defaults().withMaxTestRuns(2), new ArrayList<>());

        assertEquals(AgentResult.Status.NOT_PASSING, result.status());
        assertEquals(2, result.runs().size());
        assertEquals(4, result.turns(), "the loop stops as soon as the last run is used up");
        assertTrue(result.problem().startsWith("Used all 2 test runs"));
        assertNotNull(result.finalSource());
    }

    @Test
    void runningTheSameVersionTwiceDoesNotUseARun() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(write(testFile("a", "b", "c")))
                .then(runTests())
                .then(runTests())
                .then(finish());
        AgentResult result = run(model);

        assertTrue(model.lastToolResultBefore(4).startsWith("Nothing has changed since the last run"));
        assertEquals(1, result.runs().size());
    }

    @Test
    void readFileStaysInsideTheProjectSource() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(call("read_file", "path", "../../../../etc/passwd"))
                .then(call("read_file", "path", "target/classes/x.class"))
                .then(call("read_file", "path", "pom.xml"))
                .then(call("list_files", "dir", "src/main/java"))
                .then(call("list_files", "dir", ".."));
        run(model);

        assertTrue(model.lastToolResultBefore(2).startsWith("You can't read '../../../../etc/passwd'"));
        assertTrue(model.lastToolResultBefore(3).startsWith("You can't read 'target/classes/x.class'"));
        assertTrue(model.lastToolResultBefore(4).contains("<artifactId>sample-shop</artifactId>"));
        assertTrue(model.lastToolResultBefore(5).contains("src/main/java/com/example/shop/PriceCalculator.java"));
        assertTrue(model.lastToolResultBefore(6).startsWith("You can't list '..'"));
    }

    @Test
    void aFileWrittenInPlainTextIsTakenAsAToolCall() throws Exception {
        ScriptedModel model = new ScriptedModel()
                .then(AssistantTurn.text("Here are the tests:\n```java\n" + testFile("a", "b", "c") + "```"))
                .then(AssistantTurn.text("I think that's good."))
                .then(runTests())
                .then(finish());
        AgentResult result = run(model);

        assertEquals(AgentResult.Status.PASSED, result.status());
        String after = model.received.get(1).get(model.received.get(1).size() - 1).content();
        assertTrue(after.startsWith("(The program took the Java code in your reply as a write_test_file call.) Saved version 1"), after);
        String nudge = model.received.get(2).get(model.received.get(2).size() - 1).content();
        assertEquals(Prompts.NUDGE, nudge);
    }

    @Test
    void aModelErrorStopsTheRun() throws Exception {
        ScriptedModel model = new ScriptedModel().then(write(testFile("a", "b", "c")));   // then the script runs out
        AgentResult result = run(model);

        assertEquals(AgentResult.Status.MODEL_ERROR, result.status());
        assertEquals("the script ran out", result.problem());
    }

    @Test
    void anUnknownToolGetsAHelpfulAnswer() throws Exception {
        ScriptedModel model = new ScriptedModel().then(call("edit_class", "content", "class PriceCalculator {}"));
        run(model);
        assertTrue(model.lastToolResultBefore(2).startsWith("There's no tool called 'edit_class'"));
        assertTrue(Files.readString(sandbox.root().resolve(TARGET.sourcePath())).contains("FREE_SHIPPING_THRESHOLD"));
    }

    @Test
    void longConversationsKeepOnlyTheLatestVersionInFull() throws Exception {
        String v1 = testFile("a", "b", "wrongOne");
        String v2 = testFile("a", "b", "wrongTwo");
        String v3 = testFile("a", "b", "c");
        ScriptedModel model = new ScriptedModel()
                .then(write(v1), runTests())
                .then(write(v2), runTests())
                .then(write(v3), runTests())
                .then(finish());
        // A context so small that the conversation is over half of it right away.
        run(model, Settings.defaults().withContextTokens(2000), new ArrayList<>());

        String lastRequest = model.received.get(3).toString();
        assertTrue(lastRequest.contains(Conversation.OLD_VERSION));
        assertFalse(lastRequest.contains("void wrongOne() {"), "older versions are shortened");
        assertTrue(lastRequest.contains("void c() {"), "the latest version is kept in full");
        assertTrue(lastRequest.contains("(details left out to save space)"), "older run results are shortened");
    }
}
