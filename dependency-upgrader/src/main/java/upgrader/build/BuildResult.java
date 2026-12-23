package upgrader.build;

import java.time.Duration;
import java.util.List;
import java.util.TreeSet;

/**
 * What one build came to.
 *
 * @param phase    how far it got
 * @param errors   the errors found in the log, without Maven's repeats
 * @param excerpt  the useful part of the log, for the model and the report
 * @param took     how long it ran
 * @param timedOut whether it was stopped for taking too long
 */
public record BuildResult(Phase phase, List<BuildError> errors, String excerpt, Duration took, boolean timedOut) {

    public boolean passed() {
        return phase == Phase.PASSED;
    }

    /** Two builds with the same signature failed in exactly the same way. */
    public String signature() {
        TreeSet<String> keys = new TreeSet<>();
        errors.forEach(e -> keys.add(e.key()));
        return phase + "|" + String.join("|", keys);
    }

    /**
     * True if this build got further than {@code other}: a later phase, or the same phase
     * with fewer errors.
     */
    public boolean betterThan(BuildResult other) {
        if (phase != other.phase) {
            return phase.compareTo(other.phase) > 0;
        }
        return errors.size() < other.errors.size();
    }

    public String oneLine() {
        if (passed()) {
            return "build passed";
        }
        if (timedOut) {
            return "build timed out while " + phase.label();
        }
        return "failed while " + phase.label() + " (" + errors.size() + (errors.size() == 1 ? " error)" : " errors)");
    }
}
