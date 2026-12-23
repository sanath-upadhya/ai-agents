package testwriter.report;

import testwriter.agent.AgentResult;
import testwriter.project.TargetClass;
import testwriter.run.TestRunResult;

import java.util.List;
import java.util.Map;

/** Writes the run's report as Markdown: the outcome first, then what to check, then the details. */
public final class ReportWriter {

    private ReportWriter() {
    }

    public static String markdown(AgentResult r, TargetClass target, String model, String testFileLocation) {
        StringBuilder sb = new StringBuilder();
        sb.append("## Tests for ").append(target.simpleName()).append("\n\n");
        TestRunResult last = r.lastRun();
        sb.append("**Result: ").append(switch (r.status()) {
            case PASSED -> "passing" + (last != null ? ", " + last.headline() : "");
            case NOT_PASSING -> "not passing yet";
            case NO_TEST_FILE -> "no test file written";
            case MODEL_ERROR -> "stopped, the model failed";
        }).append("**\n\n");
        if (!r.problem().isBlank()) {
            sb.append(r.problem()).append("\n\n");
        }
        if (last != null && last.coverage() != null) {
            sb.append("Coverage of ").append(target.simpleName()).append(": ").append(last.coverage().oneLine()).append(".\n\n");
        }
        if (r.finalSource() != null) {
            sb.append("Test file: `").append(testFileLocation).append("`\n\n");
        }

        if (!r.bugReports().isEmpty()) {
            sb.append("### Check these by hand: suspected bugs in ").append(target.simpleName()).append("\n\n");
            sb.append("The agent believes the class, not the test, is wrong here. Each test is in the file, disabled with this reason.\n\n");
            for (Map.Entry<String, String> bug : r.bugReports().entrySet()) {
                sb.append("- **").append(bug.getKey()).append("**: ").append(bug.getValue()).append('\n');
            }
            sb.append('\n');
        }
        if (!r.removedTests().isEmpty()) {
            sb.append("### Tests the agent deleted along the way\n\n");
            sb.append("These were in an earlier version but not the final one. Usually that's a wrong test being dropped; ")
                    .append("check none of them was a correct test that kept failing.\n\n");
            r.removedTests().forEach(n -> sb.append("- ").append(n).append('\n'));
            sb.append('\n');
        }
        if (!r.changedFiles().isEmpty()) {
            sb.append("### Warning: files outside the tests changed\n\n");
            sb.append("The agent can't write these, so the test code or the build changed them while running:\n\n");
            r.changedFiles().forEach(f -> sb.append("- `").append(f).append("`\n"));
            sb.append('\n');
        }
        if (!r.summary().isBlank()) {
            sb.append("### The agent's summary\n\n").append(r.summary()).append("\n\n");
        }

        sb.append("### How it went\n\n");
        sb.append("| Run | Result | Maven time |\n|---|---|---|\n");
        List<TestRunResult> runs = r.runs();
        for (int i = 0; i < runs.size(); i++) {
            sb.append("| ").append(i + 1).append(" | ").append(runs.get(i).headline().replace("|", "\\|"))
                    .append(" | ").append(runs.get(i).duration().toSeconds()).append(" s |\n");
        }
        if (runs.isEmpty()) {
            sb.append("| - | never ran | - |\n");
        }
        sb.append("\n").append(r.turns()).append(" model replies, ").append(r.versions()).append(" versions of the file saved");
        if (r.rejectedWrites() > 0) {
            sb.append(", ").append(r.rejectedWrites()).append(" refused by the checks");
        }
        sb.append(". Model: ").append(model).append(", ").append(minutes(r.modelTime())).append(" thinking and writing.\n");
        return sb.toString();
    }

    private static String minutes(java.time.Duration d) {
        long s = d.toSeconds();
        return s < 60 ? s + " s" : (s / 60) + " min " + (s % 60) + " s";
    }
}
