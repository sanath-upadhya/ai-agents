package reviewer.diff;

import java.util.Set;

/**
 * A file's numbered diff, or part of it when one file is too big for a single piece.
 *
 * @param lines line numbers (in the new file) that appear in this part, so the reviewer
 *              can tell when the model cites a line it was never shown
 * @param note  for example "hunks 1-4 of 9", or empty when this is the whole file
 */
public record FilePart(String filename, String status, String numberedDiff, int changedLines,
                       Set<Integer> lines, String note) {
}
