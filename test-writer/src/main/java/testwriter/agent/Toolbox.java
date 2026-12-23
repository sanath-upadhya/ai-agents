package testwriter.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import testwriter.Settings;
import testwriter.llm.ToolCall;
import testwriter.llm.ToolSpec;
import testwriter.project.Sandbox;
import testwriter.project.TargetClass;
import testwriter.run.TestCaseResult;
import testwriter.run.TestRunResult;
import testwriter.run.TestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The agent's tools, and the rules around them.
 *
 * The model decides which tool to call; this class decides what that call is allowed to
 * do. That split is the whole safety story: the model can ask for anything, but
 * <ul>
 *   <li>it can read only the project's source and build file, inside the sandbox copy;</li>
 *   <li>it can write exactly one file, the test file, and every version is checked first;</li>
 *   <li>it can run the tests a fixed number of times;</li>
 *   <li>it can set aside only a test that just failed, and only a few of them;</li>
 *   <li>it can only finish once the latest version has passed.</li>
 * </ul>
 */
public final class Toolbox {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_READ_CHARS = 40_000;

    private final Settings settings;
    private final Sandbox sandbox;
    private final TargetClass target;
    private final TestRunner runner;
    private final TestFileGuard guard;
    private final List<String> classLines;

    private String current;
    private final List<String> versions = new ArrayList<>();
    private final Set<String> everyTestName = new LinkedHashSet<>();
    private List<String> currentTestNames = List.of();
    private final List<TestRunResult> runs = new ArrayList<>();
    private int lastRunVersion = -1;
    private final Map<String, String> bugReports = new LinkedHashMap<>();
    private final List<String> withdrawnBugReports = new ArrayList<>();
    private int rejectedWrites;
    private boolean finished;
    private String summary = "";

    public Toolbox(Settings settings, Sandbox sandbox, TargetClass target, TestRunner runner) throws IOException {
        this.settings = settings;
        this.sandbox = sandbox;
        this.target = target;
        this.runner = runner;
        this.guard = new TestFileGuard(target, settings.minTests());
        this.classLines = Files.readAllLines(sandbox.root().resolve(target.sourcePath()), StandardCharsets.UTF_8);
    }

    /** The tools, as the model sees them. */
    public List<ToolSpec> specs() {
        return List.of(
                spec("read_file", "Read a file in the project: anything under src/, or pom.xml. Returns the file with line numbers.",
                        "path", "Path relative to the project folder, for example src/main/java/com/example/Foo.java"),
                spec("list_files", "List the files in a folder of the project (the top folder, or anything under src/).",
                        "dir", "Folder relative to the project folder, for example src/main/java/com/example. Use \".\" for the top."),
                spec("write_test_file", "Save the complete test file (" + target.testPath().toString().replace('\\', '/')
                                + "). Replaces the previous version. The program checks it and tells you if it's refused.",
                        "content", "The whole Java source of the test class"),
                spec("run_tests", "Compile and run the test file with Maven. Returns each failure and the coverage of the class under test."),
                spec("report_bug", "Set aside one test that failed in the latest run because the class under test seems wrong "
                                + "(it contradicts its own documentation). The test stays in the file, disabled with your reason, "
                                + "and a person checks it later.",
                        "test_method", "The failing test method's name",
                        "reason", "Why the class looks wrong, citing its documentation"),
                spec("finish", "Say you're done. Only accepted once the latest version of the file has passed.",
                        "summary", "Two or three sentences: what the tests cover and anything a person should know"));
    }

    /** Runs one tool call and returns the text the model gets back. */
    public String execute(ToolCall call) {
        try {
            return switch (call.name()) {
                case "read_file" -> readFile(call.arg("path"));
                case "list_files" -> listFiles(call.arg("dir"));
                case "write_test_file" -> writeTestFile(call.arg("content"));
                case "run_tests" -> runTests();
                case "report_bug" -> reportBug(call.arg("test_method"), call.arg("reason"));
                case "finish" -> finish(call.arg("summary"));
                default -> "There's no tool called '" + call.name() + "'. The tools are: read_file, list_files, "
                        + "write_test_file, run_tests, report_bug, finish.";
            };
        } catch (IOException e) {
            return "That didn't work: " + e.getMessage();
        }
    }

    String readFile(String path) throws IOException {
        Path p = sandbox.readable(path);
        if (p == null) {
            return "You can't read '" + path + "'. You can read files under src/ and pom.xml, inside the project.";
        }
        if (!Files.isRegularFile(p)) {
            return "There's no file at '" + path + "'. Use list_files to see what's there.";
        }
        List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            sb.append(i + 1).append(": ").append(lines.get(i)).append('\n');
            if (sb.length() > MAX_READ_CHARS) {
                sb.append("... (cut off here; the file has ").append(lines.size()).append(" lines)\n");
                break;
            }
        }
        return sb.toString();
    }

    String listFiles(String dir) throws IOException {
        Path p = sandbox.listable(dir);
        if (p == null) {
            return "You can't list '" + dir + "'. You can list the top folder and folders under src/.";
        }
        if (!Files.isDirectory(p)) {
            return "There's no folder at '" + dir + "'.";
        }
        boolean top = p.equals(sandbox.root());
        try (Stream<Path> files = top ? Files.list(p) : Files.walk(p, 6)) {
            List<String> names = files.filter(f -> !f.equals(p))
                    .map(f -> sandbox.root().relativize(f).toString().replace('\\', '/') + (Files.isDirectory(f) ? "/" : ""))
                    .filter(f -> !top || f.equals("pom.xml") || f.equals("src/") || f.toLowerCase().startsWith("readme"))
                    .sorted()
                    .limit(200)
                    .toList();
            return names.isEmpty() ? "(empty)" : String.join("\n", names);
        }
    }

    String writeTestFile(String content) {
        if (content.isBlank()) {
            return "Not saved: the content was empty. Send the whole test file in 'content'.";
        }
        String source = TestFileGuard.stripBugMarkers(JavaText.unfence(content));
        TestFileGuard.Verdict verdict = guard.check(source);
        if (!verdict.ok()) {
            rejectedWrites++;
            return "Not saved. Fix these and call write_test_file again with the whole file:\n- "
                    + String.join("\n- ", verdict.problems());
        }
        StringBuilder notes = new StringBuilder();
        for (String name : List.copyOf(bugReports.keySet())) {
            if (!verdict.testNames().contains(name)) {
                bugReports.remove(name);
                withdrawnBugReports.add(name);
                notes.append("\nNote: ").append(name).append(" is no longer in the file, so its bug report is withdrawn.");
            } else {
                source = TestFileGuard.disableForBug(source, name, target.simpleName(), bugReports.get(name));
            }
        }
        save(source, verdict.testNames());
        return "Saved version " + versions.size() + " with " + verdict.testNames().size() + " tests: "
                + String.join(", ", verdict.testNames()) + ". Call run_tests to try it." + notes;
    }

    String runTests() {
        if (current == null) {
            return "There's no test file yet. Call write_test_file first.";
        }
        if (lastRunVersion == versions.size()) {
            return "Nothing has changed since the last run, which ended: " + lastRun().headline()
                    + ". Change the file first (or call finish if it passed).";
        }
        if (runs.size() >= settings.maxTestRuns()) {
            return "No test runs left (the limit is " + settings.maxTestRuns() + "). Call finish if the last run passed; otherwise stop.";
        }
        TestRunResult result = runner.run(sandbox.root(), target.testQualifiedName(), target.qualifiedName());
        runs.add(result);
        lastRunVersion = versions.size();
        return RunFormatter.forModel(result, runs.size(), settings.maxTestRuns(), target.simpleName(), classLines);
    }

    String reportBug(String method, String reason) {
        method = method.strip().replaceAll("\\(\\)$", "");
        if (bugReports.size() >= settings.maxBugReports()) {
            return "Not set aside: you've used all " + settings.maxBugReports() + " bug reports. Fix the test instead, "
                    + "or leave it failing if you're sure the class is wrong.";
        }
        if (reason.isBlank()) {
            return "Not set aside: give the reason, citing the class's documentation.";
        }
        if (lastRun() == null || lastRunVersion != versions.size()) {
            return "Not set aside: you can only set aside a test that failed in the latest run of the current file. Run the tests first.";
        }
        final String name = method;
        boolean failed = lastRun().broken().stream().anyMatch(t -> t.name().equals(name));
        if (!failed) {
            return "Not set aside: " + method + " didn't fail in the latest run. Only a failing test can be reported as a bug.";
        }
        bugReports.put(method, reason.strip());
        save(TestFileGuard.disableForBug(current, method, target.simpleName(), reason), currentTestNames);
        int left = settings.maxBugReports() - bugReports.size();
        return "Set aside " + method + " as a suspected bug in " + target.simpleName() + ". It stays in the file with "
                + "@Disabled and your reason, and the report lists it for a person to check. You have " + left
                + " bug report" + (left == 1 ? "" : "s") + " left. Run the tests again to check the rest pass.";
    }

    String finish(String text) {
        TestRunResult last = lastRun();
        if (last == null) {
            return "Not finished: you haven't run the tests yet.";
        }
        if (lastRunVersion != versions.size()) {
            return "Not finished: the file changed after the last run. Run the tests on this version first.";
        }
        if (last.status() != TestRunResult.Status.PASSED) {
            return "Not finished: the latest run didn't pass (" + last.headline() + "). Fix it first.";
        }
        long ran = last.tests().size() - last.count(TestCaseResult.Outcome.SKIPPED);
        if (ran < settings.minTests()) {
            return "Not finished: only " + ran + " tests ran. Write at least " + settings.minTests() + " that run.";
        }
        finished = true;
        summary = text.strip();
        return "Finished. Thank you.";
    }

    private void save(String source, List<String> names) {
        sandbox.write(target.testPath(), source);
        current = source;
        versions.add(source);
        currentTestNames = names;
        everyTestName.addAll(names);
    }

    // What the agent loop and the report read.

    public boolean finished() {
        return finished;
    }

    public String summary() {
        return summary;
    }

    public String currentSource() {
        return current;
    }

    public int versionCount() {
        return versions.size();
    }

    public List<TestRunResult> runs() {
        return List.copyOf(runs);
    }

    public TestRunResult lastRun() {
        return runs.isEmpty() ? null : runs.get(runs.size() - 1);
    }

    /** True when the latest version of the file has been run and passed. */
    public boolean green() {
        return lastRun() != null && lastRunVersion == versions.size() && lastRun().status() == TestRunResult.Status.PASSED;
    }

    public boolean outOfRuns() {
        return runs.size() >= settings.maxTestRuns();
    }

    public Map<String, String> bugReports() {
        return Map.copyOf(bugReports);
    }

    public List<String> withdrawnBugReports() {
        return List.copyOf(withdrawnBugReports);
    }

    /** Tests that were in some earlier version but aren't in the final one. */
    public List<String> removedTests() {
        return everyTestName.stream().filter(n -> !currentTestNames.contains(n)).toList();
    }

    public int rejectedWrites() {
        return rejectedWrites;
    }

    private static ToolSpec spec(String name, String description, String... params) {
        ObjectNode schema = JSON.createObjectNode().put("type", "object");
        ObjectNode props = schema.putObject("properties");
        var required = schema.putArray("required");
        for (int i = 0; i < params.length; i += 2) {
            props.putObject(params[i]).put("type", "string").put("description", params[i + 1]);
            required.add(params[i]);
        }
        return new ToolSpec(name, description, schema);
    }
}
