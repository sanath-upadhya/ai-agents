package evals.cases;

import java.util.List;

/**
 * One test PR: a diff, the title and description an author would write, and the answer key.
 * A case with no planted issues is a "clean" PR: every finding on it is a false alarm.
 */
public record BenchmarkCase(String id, String title, String description, List<CaseFile> files,
                            List<PlantedIssue> expected) {

    public boolean isClean() {
        return expected.isEmpty();
    }

    public int changedLines() {
        return files.stream().mapToInt(CaseFile::changedLines).sum();
    }
}
