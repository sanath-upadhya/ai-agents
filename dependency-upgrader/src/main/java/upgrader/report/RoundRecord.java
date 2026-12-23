package upgrader.report;

import upgrader.build.BuildResult;
import upgrader.fix.Edit;
import upgrader.fix.EditResult;

import java.time.Duration;
import java.util.List;

/**
 * One fix round: what the model said, what was changed, and what the build did after.
 *
 * @param number     1, 2, 3...
 * @param diagnosis  the model's explanation, or "" if its answer couldn't be used
 * @param applied    edits that went into the files
 * @param rejected   edits the guard rails refused, with reasons
 * @param after      the build after this round (null if nothing changed, so no build ran)
 * @param undone     true if this round made the build worse and was rolled back
 * @param problem    why the model's answer couldn't be used, or null
 * @param modelTime  how long the model took
 */
public record RoundRecord(int number, String diagnosis, List<Edit> applied, List<EditResult.Rejected> rejected,
                          BuildResult after, boolean undone, String problem, Duration modelTime) {

    /** How the round is described to the model in the next round. */
    public String forPrompt() {
        StringBuilder out = new StringBuilder("Round ").append(number).append(": ");
        if (problem != null) {
            out.append("your answer couldn't be used: ").append(problem).append(".");
            return out.toString();
        }
        out.append("you said: ").append(diagnosis.isBlank() ? "(no diagnosis)" : diagnosis).append('\n');
        out.append("  ").append(applied.size()).append(applied.size() == 1 ? " edit was" : " edits were")
                .append(" applied");
        for (Edit e : applied) {
            out.append("\n    - ").append(e.file()).append(": ").append(e.why().isBlank() ? "(no reason given)" : e.why());
        }
        for (EditResult.Rejected r : rejected) {
            out.append("\n  Rejected edit to ").append(r.edit().file()).append(": ").append(r.reason());
        }
        if (after == null) {
            out.append("\n  Nothing changed, so the build wasn't rerun.");
        } else if (undone) {
            out.append("\n  After it the build ").append(after.oneLine())
                    .append(", which is worse, so these edits were undone. Try a different fix.");
        } else {
            out.append("\n  After it the build ").append(after.oneLine()).append('.');
        }
        return out.toString();
    }
}
