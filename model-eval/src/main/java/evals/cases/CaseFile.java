package evals.cases;

import java.util.Set;

/**
 * One file of a test PR, with its diff already numbered the way pr-reviewer numbers it.
 *
 * @param lines the new-file line numbers that appear in the diff
 */
public record CaseFile(String filename, String status, String numberedDiff, int changedLines, Set<Integer> lines) {
}
