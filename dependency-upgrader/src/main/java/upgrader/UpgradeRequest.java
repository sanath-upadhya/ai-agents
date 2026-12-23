package upgrader;

import upgrader.pom.Coordinates;

import java.nio.file.Path;

/**
 * One upgrade to do.
 *
 * @param project   your Maven project's folder (never changed)
 * @param library   the library to upgrade
 * @param to        the version to move to
 * @param runDir    where the work copy, report and patch go
 * @param notes     a file or web page with release notes; null to look for them; "none" to skip
 * @param openPr    push a branch and open a draft PR when the build passes
 * @param prRepo    owner/name to open the PR on, if origin isn't a github.com address; usually null
 */
public record UpgradeRequest(Path project, Coordinates library, String to, Path runDir, String notes,
                             boolean openPr, String prRepo) {
}
