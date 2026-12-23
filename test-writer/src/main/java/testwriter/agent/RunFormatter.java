package testwriter.agent;

import testwriter.run.Coverage;
import testwriter.run.TestCaseResult;
import testwriter.run.TestRunResult;

import java.util.List;

/** Turns a test run into the message the agent reads. The first line is always a one-line summary. */
final class RunFormatter {

    private RunFormatter() {
    }

    static String forModel(TestRunResult r, int runNumber, int maxRuns, String simpleName, List<String> sourceLines) {
        StringBuilder sb = new StringBuilder();
        sb.append("Run ").append(runNumber).append(" of ").append(maxRuns).append(": ").append(r.headline()).append(".\n");

        for (TestCaseResult t : r.broken()) {
            sb.append('\n').append(t.outcome() == TestCaseResult.Outcome.ERROR ? "ERROR " : "FAILED ").append(t.name()).append('\n');
            sb.append("  ").append(t.message().replace("\n", "\n  ")).append('\n');
            if (!t.trace().isBlank()) {
                sb.append("  ").append(t.trace().replace("\n", "\n  ")).append('\n');
            }
        }
        if (!r.compileErrors().isEmpty()) {
            sb.append("\nCompile errors:\n");
            r.compileErrors().stream().limit(20).forEach(e -> sb.append("- ").append(e).append('\n'));
        }
        if (r.status() == TestRunResult.Status.BUILD_ERROR || r.status() == TestRunResult.Status.TIMED_OUT) {
            String tail = r.outputTail();
            sb.append("\nEnd of Maven's output:\n").append(tail.length() > 3000 ? tail.substring(tail.length() - 3000) : tail).append('\n');
        }

        Coverage c = r.coverage();
        if (c != null) {
            sb.append("\nCoverage of ").append(simpleName).append(": ").append(c.oneLine()).append(".\n");
            appendLines(sb, "Lines no test ran", c.missedLines(), sourceLines);
            appendLines(sb, "Lines where only some branches ran", c.partlyCovered(), sourceLines);
        }

        sb.append('\n').append(switch (r.status()) {
            case PASSED -> "Next: if important behaviour is still untested and you have runs left, add tests and run again. Otherwise call finish.";
            case FAILED -> "Next: for each failure, fix the test if it expected the wrong thing. If the class contradicts its own "
                    + "documentation, call report_bug instead of changing the test to match the bug. Then write the whole file and run again.";
            case COMPILE_ERROR -> "Next: fix the compile errors and write the whole file again.";
            case TIMED_OUT -> "Next: a test probably loops forever or waits on something. Find it, fix it, and write the whole file again.";
            case BUILD_ERROR -> "Next: Maven failed before running the tests. If the output points at your test file, fix it; "
                    + "otherwise this may be a problem with the project setup, and you should call finish to stop.";
        });
        return sb.toString();
    }

    private static void appendLines(StringBuilder sb, String title, List<Integer> numbers, List<String> sourceLines) {
        if (numbers.isEmpty()) {
            return;
        }
        sb.append(title).append(":\n");
        int shown = 0;
        for (int nr : numbers) {
            String text = nr >= 1 && nr <= sourceLines.size() ? sourceLines.get(nr - 1).strip() : "";
            sb.append("  ").append(nr).append(": ").append(text).append('\n');
            if (++shown == 25) {
                sb.append("  ... and ").append(numbers.size() - shown).append(" more\n");
                break;
            }
        }
    }
}
