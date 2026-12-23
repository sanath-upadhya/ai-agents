package testwriter.agent;

import testwriter.run.TestRunResult;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * How a run of the agent ended, and everything the report needs.
 *
 * @param status            the outcome
 * @param finishedByAgent   true if the agent called finish (it may also have stopped green without saying so)
 * @param summary           the agent's own summary, from its finish call
 * @param finalSource       the last saved version of the test file, or null if none was saved
 * @param runs              every test run, in order
 * @param versions          how many versions of the file were saved
 * @param rejectedWrites    how many versions the guard refused
 * @param bugReports        tests set aside as suspected bugs in the class: method name to the agent's reason
 * @param removedTests      tests that were in an earlier version but not the final one
 * @param turns             how many replies the model gave
 * @param modelTime         time spent waiting for the model
 * @param problem           what went wrong, if the status isn't PASSED ("" otherwise)
 * @param changedFiles      files outside src/test that changed during the run (should be empty)
 */
public record AgentResult(Status status, boolean finishedByAgent, String summary, String finalSource,
                          List<TestRunResult> runs, int versions, int rejectedWrites, Map<String, String> bugReports,
                          List<String> removedTests, int turns, Duration modelTime, String problem,
                          List<String> changedFiles) {

    public enum Status {
        /** The latest version of the test file passed. */
        PASSED,
        /** The agent ran out of test runs or turns before the tests passed. */
        NOT_PASSING,
        /** The agent never saved a test file. */
        NO_TEST_FILE,
        /** The model couldn't be reached or failed. */
        MODEL_ERROR
    }

    public TestRunResult lastRun() {
        return runs.isEmpty() ? null : runs.get(runs.size() - 1);
    }
}
