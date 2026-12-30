package testwriter.run;

import testwriter.Settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Runs one test class with Maven, in the sandbox copy of the project, and reads the results.
 *
 * The command is roughly:
 * <pre>
 * mvn -B jacoco:prepare-agent test jacoco:report -Dtest=FooGeneratedTest -Dmaven.test.failure.ignore=true
 * </pre>
 * JaCoCo is called by its full name on the command line, so your pom doesn't need it.
 * {@code maven.test.failure.ignore} keeps Maven going after a failing test, so the coverage
 * report is written anyway; whether tests passed is read from Surefire's XML report, not
 * from Maven's exit code.
 */
public class MavenTestRunner implements TestRunner {

    static final String JACOCO = "org.jacoco:jacoco-maven-plugin:0.8.13";

    private final Settings settings;

    public MavenTestRunner(Settings settings) {
        this.settings = settings;
    }

    @Override
    public TestRunResult run(Path projectDir, String testClass, String classUnderTest) {
        Instant start = Instant.now();
        try {
            clearOldResults(projectDir);
            List<String> command = command(testClass);
            Path log = Files.createTempFile("test-writer-mvn", ".log");
            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(projectDir.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile());
            // Model-written tests run here: no agent credentials in their environment.
            ChildEnvironment.scrub(builder.environment());
            Process process = builder.start();
            boolean finished = process.waitFor(settings.runTimeoutSec(), TimeUnit.SECONDS);
            if (!finished) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            String output = Files.readString(log, StandardCharsets.UTF_8);
            Files.deleteIfExists(log);
            Duration took = Duration.between(start, Instant.now());
            if (!finished) {
                return new TestRunResult(TestRunResult.Status.TIMED_OUT, List.of(), List.of(),
                        MavenOutput.tail(output, 20), null, took);
            }

            List<TestCaseResult> tests = SurefireReport.read(projectDir, testClass);
            Coverage coverage = settings.coverage() ? JacocoReport.read(projectDir, classUnderTest) : null;
            if (tests == null) {
                List<String> errors = MavenOutput.compileErrors(output, projectDir);
                TestRunResult.Status status = errors.isEmpty() ? TestRunResult.Status.BUILD_ERROR : TestRunResult.Status.COMPILE_ERROR;
                return new TestRunResult(status, List.of(), errors, MavenOutput.tail(output, 30), null, took);
            }
            boolean anyBroken = tests.stream().anyMatch(TestCaseResult::broken);
            boolean anyRan = tests.stream().anyMatch(t -> t.outcome() != TestCaseResult.Outcome.SKIPPED);
            TestRunResult.Status status = anyBroken ? TestRunResult.Status.FAILED
                    : anyRan ? TestRunResult.Status.PASSED : TestRunResult.Status.BUILD_ERROR;
            return new TestRunResult(status, tests, List.of(), MavenOutput.tail(output, 30), coverage, took);
        } catch (IOException e) {
            return new TestRunResult(TestRunResult.Status.BUILD_ERROR, List.of(), List.of(),
                    "Couldn't start Maven (" + settings.mavenCommand() + "): " + e.getMessage()
                            + ". Is Maven installed? Set TEST_WRITER_MVN to its full path if it isn't on your PATH.",
                    null, Duration.between(start, Instant.now()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running Maven", e);
        } catch (Exception e) {
            return new TestRunResult(TestRunResult.Status.BUILD_ERROR, List.of(), List.of(),
                    "Couldn't read the test results: " + e.getMessage(), null, Duration.between(start, Instant.now()));
        }
    }

    List<String> command(String testClass) {
        List<String> cmd = new ArrayList<>(List.of(settings.mavenCommand(), "-B", "--no-transfer-progress"));
        if (settings.coverage()) {
            cmd.addAll(List.of(JACOCO + ":prepare-agent", "test", JACOCO + ":report"));
        } else {
            cmd.add("test");
        }
        cmd.add("-Dtest=" + testClass);
        cmd.add("-Dmaven.test.failure.ignore=true");
        cmd.add("-Dsurefire.failIfNoSpecifiedTests=false");
        return cmd;
    }

    /** Old reports would make a run that never got to the tests look like it did. */
    private static void clearOldResults(Path projectDir) throws IOException {
        for (String dir : new String[]{"target/surefire-reports", "target/site/jacoco"}) {
            Path p = projectDir.resolve(dir);
            if (Files.exists(p)) {
                try (Stream<Path> files = Files.walk(p)) {
                    for (Path f : files.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(f);
                    }
                }
            }
        }
        Files.deleteIfExists(projectDir.resolve("target/jacoco.exec"));
    }
}
