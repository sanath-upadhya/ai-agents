package testwriter.run;

import java.time.Duration;
import java.util.List;

/**
 * The result of one test run.
 *
 * @param status        how it went overall
 * @param tests         one entry per test method (empty if it didn't compile)
 * @param compileErrors "file:line: message" for each compile error
 * @param outputTail    the end of Maven's output, for when nothing more specific was found
 * @param coverage      coverage of the class under test, or null if not measured
 * @param duration      how long Maven took
 */
public record TestRunResult(Status status, List<TestCaseResult> tests, List<String> compileErrors,
                            String outputTail, Coverage coverage, Duration duration) {

    public enum Status {
        /** Every test that ran passed (set-aside tests are skipped, which is fine). */
        PASSED,
        /** At least one test failed or threw. */
        FAILED,
        /** The test file didn't compile. */
        COMPILE_ERROR,
        /** Maven took longer than the time limit and was stopped. */
        TIMED_OUT,
        /** Maven failed for another reason (for example it couldn't download a dependency). */
        BUILD_ERROR
    }

    public TestRunResult {
        tests = tests == null ? List.of() : List.copyOf(tests);
        compileErrors = compileErrors == null ? List.of() : List.copyOf(compileErrors);
        outputTail = outputTail == null ? "" : outputTail;
        duration = duration == null ? Duration.ZERO : duration;
    }

    public List<TestCaseResult> broken() {
        return tests.stream().filter(TestCaseResult::broken).toList();
    }

    public long count(TestCaseResult.Outcome outcome) {
        return tests.stream().filter(t -> t.outcome() == outcome).count();
    }

    /** A one-line description, for the console and the report. */
    public String headline() {
        return switch (status) {
            case PASSED -> {
                long skipped = count(TestCaseResult.Outcome.SKIPPED);
                yield "all " + (tests.size() - skipped) + " tests passed"
                        + (skipped > 0 ? " (" + skipped + " set aside as suspected bugs)" : "");
            }
            case FAILED -> broken().size() + " of " + tests.size() + " tests failed: "
                    + String.join(", ", broken().stream().map(TestCaseResult::name).toList());
            case COMPILE_ERROR -> "the test file didn't compile (" + compileErrors.size() + " error"
                    + (compileErrors.size() == 1 ? "" : "s") + ")";
            case TIMED_OUT -> "Maven took too long and was stopped";
            case BUILD_ERROR -> "Maven failed before the tests ran";
        };
    }

    /** For tests: a run where every named test passed. */
    public static TestRunResult passing(String... names) {
        return new TestRunResult(Status.PASSED, java.util.Arrays.stream(names).map(TestCaseResult::passed).toList(),
                List.of(), "", null, Duration.ofSeconds(1));
    }
}
