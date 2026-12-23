package upgrader.report;

import upgrader.build.BuildResult;

import java.nio.file.Path;
import java.util.List;

/**
 * How the whole upgrade ended.
 *
 * @param status     the ending, see {@link Status}
 * @param message    one sentence for a person
 * @param rounds     every fix round
 * @param lastBuild  the last build kept (null if none ran)
 * @param runDir     the folder with the report, the patch and the work copy
 * @param prUrl      the draft PR, if one was opened
 */
public record UpgradeOutcome(Status status, String message, List<RoundRecord> rounds, BuildResult lastBuild,
                             Path runDir, String prUrl) {

    public enum Status {
        /** It builds and the tests pass on the new version. */
        PASSED,
        /** Rounds ran out with the build still failing. */
        STILL_FAILING,
        /** Three builds in a row failed in exactly the same way. */
        STUCK,
        /** The model said it needs a person's decision. */
        GAVE_UP,
        /** The project already uses that version. */
        ALREADY_UP_TO_DATE,
        /** The project didn't build before the upgrade, so its errors can't be blamed on it. */
        BASELINE_FAILED,
        /** Maven couldn't download the new version. */
        VERSION_NOT_FOUND,
        /** Ollama couldn't be reached or kept failing. */
        MODEL_FAILED
    }

    public boolean passed() {
        return status == Status.PASSED;
    }
}
