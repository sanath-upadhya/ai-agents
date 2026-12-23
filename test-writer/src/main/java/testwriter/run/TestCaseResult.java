package testwriter.run;

/**
 * What happened to one test method.
 *
 * @param name    the method name, for example "freeShippingAtThreshold"
 * @param outcome passed, failed (an assertion didn't hold), error (it threw) or skipped
 * @param message the failure message, for example "expected: &lt;0.00&gt; but was: &lt;5.99&gt;" ("" if it passed)
 * @param trace   the useful part of the stack trace ("" if it passed)
 */
public record TestCaseResult(String name, Outcome outcome, String message, String trace) {

    public enum Outcome { PASSED, FAILED, ERROR, SKIPPED }

    public boolean broken() {
        return outcome == Outcome.FAILED || outcome == Outcome.ERROR;
    }

    public static TestCaseResult passed(String name) {
        return new TestCaseResult(name, Outcome.PASSED, "", "");
    }

    public static TestCaseResult failed(String name, String message) {
        return new TestCaseResult(name, Outcome.FAILED, message, "");
    }

    public static TestCaseResult skipped(String name) {
        return new TestCaseResult(name, Outcome.SKIPPED, "", "");
    }
}
