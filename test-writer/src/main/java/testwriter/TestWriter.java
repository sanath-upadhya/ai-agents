package testwriter;

import testwriter.agent.AgentResult;
import testwriter.controlplane.ControlPlaneEvents;
import testwriter.agent.TestWriterAgent;
import testwriter.llm.OllamaClient;
import testwriter.project.Sandbox;
import testwriter.project.TargetClass;
import testwriter.report.ReportWriter;
import testwriter.run.MavenTestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Command line entry point.
 *
 * <pre>
 * mvn -q compile exec:java -Dexec.args="path/to/project com.example.Foo [options]"
 * </pre>
 */
public final class TestWriter {

    private static final String USAGE = """
            Usage: test-writer <project-folder> <class> [options]

              <project-folder>  a Maven project (the folder with pom.xml)
              <class>           com.example.Foo, or src/main/java/com/example/Foo.java

            Options:
              --apply           copy the finished test into your project (only if it passed)
              --model NAME      use this Ollama model
              --max-runs N      let the agent run the tests at most N times (default 6)
              --no-coverage     don't measure coverage with JaCoCo
              --show-thinking   print the model's thinking after each step (always saved to transcript.md)
            """;

    public static void main(String[] args) throws Exception {
        System.exit(run(args, Settings.fromEnv(), Path.of("runs")));
    }

    static int run(String[] args, Settings settings, Path runsDir) throws IOException {
        List<String> positional = new ArrayList<>();
        boolean apply = false;
        boolean showThinking = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--apply" -> apply = true;
                case "--show-thinking" -> showThinking = true;
                case "--no-coverage" -> settings = settings.withCoverage(false);
                case "--model" -> settings = settings.withModel(value(args, ++i, "--model"));
                case "--max-runs" -> settings = settings.withMaxTestRuns(Integer.parseInt(value(args, ++i, "--max-runs")));
                case "-h", "--help" -> {
                    System.out.println(USAGE);
                    return 0;
                }
                default -> {
                    if (args[i].startsWith("--")) {
                        System.err.println("Unknown option " + args[i] + "\n\n" + USAGE);
                        return 2;
                    }
                    positional.add(args[i]);
                }
            }
        }
        if (positional.size() != 2) {
            System.err.println(USAGE);
            return 2;
        }
        Path project = Path.of(positional.get(0)).toAbsolutePath().normalize();
        TargetClass target;
        try {
            target = TargetClass.parse(positional.get(1));
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 2;
        }
        String problem = checkProject(project, target);
        if (problem != null) {
            System.err.println(problem);
            return 2;
        }

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path runDir = runsDir.toAbsolutePath().resolve(target.simpleName() + "_" + stamp);
        System.out.println("Writing tests for " + target.qualifiedName() + " with " + settings.model()
                + " (up to " + settings.maxTestRuns() + " test runs).");
        System.out.println("Working in a copy of your project: " + runDir.resolve("project"));
        Sandbox sandbox = Sandbox.copyOf(project, runDir.resolve("project"));
        // An earlier generated test would be compiled with the new one; start clean.
        sandbox.deleteIfPresent(target.testPath());

        TestWriterAgent agent = new TestWriterAgent(settings, new OllamaClient(settings),
                new MavenTestRunner(settings), System.out::println, showThinking);
        AgentResult result = agent.run(sandbox, target);

        // Control-plane gate (opt-in via env; standalone this always approves):
        // keeping the generated tests is the consequential step, so the
        // operator decides before the test file is saved or applied. Deny
        // discards the generated test; report and transcript still record
        // what happened, and the exit code says the tests were not kept.
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv();
        boolean keepApproved = true;
        if (events.enabled() && result.finalSource() != null
                && result.status() == AgentResult.Status.PASSED) {
            keepApproved = events.requestApproval("keep_generated_tests",
                    "Keep the generated tests for " + target.qualifiedName() + "?",
                    result.summary() + " (" + result.runs().size() + " test runs, "
                            + result.turns() + " turns; deny discards the generated test file)");
            System.out.println(keepApproved
                    ? "Control plane: keeping the generated tests (approved)."
                    : "Control plane: operator denied keeping the generated tests; discarding them.");
        }
        events.done(result.status() + (keepApproved ? "" : " (keep denied)"));

        Path savedTest = runDir.resolve(target.testSimpleName() + ".java");
        if (result.finalSource() != null && keepApproved) {
            Files.writeString(savedTest, result.finalSource(), StandardCharsets.UTF_8);
        }
        String report = ReportWriter.markdown(result, target, settings.model(), savedTest.toString());
        Files.writeString(runDir.resolve("report.md"), report, StandardCharsets.UTF_8);
        Files.writeString(runDir.resolve("transcript.md"), agent.transcript(), StandardCharsets.UTF_8);

        System.out.println();
        System.out.println(report);
        System.out.println("Report, transcript (with the model's thinking) and test file saved in " + runDir);

        if (apply) {
            if (!keepApproved) {
                System.out.println("Not copied into your project, because keeping the tests was denied.");
            } else if (result.status() != AgentResult.Status.PASSED) {
                System.out.println("Not copied into your project, because the tests aren't passing.");
            } else {
                Path dest = project.resolve(target.testPath());
                if (Files.exists(dest)) {
                    System.out.println("Not copied: " + dest + " already exists. Delete it first, or copy " + savedTest + " by hand.");
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.writeString(dest, result.finalSource(), StandardCharsets.UTF_8);
                    System.out.println("Copied into your project: " + dest);
                }
            }
        }
        return result.status() == AgentResult.Status.PASSED && keepApproved ? 0 : 1;
    }

    /** Returns why the project can't be used, or null if it's fine. */
    static String checkProject(Path project, TargetClass target) throws IOException {
        if (!Files.isDirectory(project)) {
            return "There's no folder at " + project;
        }
        Path pom = project.resolve("pom.xml");
        if (!Files.isRegularFile(pom)) {
            return Files.exists(project.resolve("build.gradle")) || Files.exists(project.resolve("build.gradle.kts"))
                    ? "This is a Gradle project. The agent only runs Maven projects for now."
                    : "There's no pom.xml in " + project + ". Point it at the folder of a Maven project (or module).";
        }
        if (!Files.readString(pom, StandardCharsets.UTF_8).contains("junit-jupiter")) {
            return "The pom.xml doesn't use JUnit 5 (junit-jupiter). The agent writes JUnit 5 tests, so add "
                    + "org.junit.jupiter:junit-jupiter as a test dependency first.";
        }
        if (!Files.isRegularFile(project.resolve(target.sourcePath()))) {
            return "Couldn't find " + target.sourcePath() + " in " + project + ".";
        }
        return null;
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length) {
            throw new IllegalArgumentException(flag + " needs a value");
        }
        return args[i];
    }
}
