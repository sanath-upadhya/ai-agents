package evals.cases;

import java.util.List;
import java.util.Locale;

/**
 * A problem that was put into a test PR on purpose: the answer key.
 *
 * @param file      path of the file, exactly as it appears in the diff
 * @param startLine first line of the problem, numbered as in the new file
 * @param endLine   last line of the problem (same as startLine for a one-line problem)
 * @param category  for example "security" or "concurrency", used to group results
 * @param severity  "high", "medium" or "low"
 * @param summary   what a good review would say, for people reading the report
 * @param keywords  words a review that names the real problem is likely to use, all lower case
 */
public record PlantedIssue(String id, String file, int startLine, int endLine, String category,
                           String severity, String summary, List<String> keywords) {

    /** How far a line is from this issue: 0 inside it, otherwise the gap to the nearest end. */
    public int distanceTo(int line) {
        if (line < startLine) {
            return startLine - line;
        }
        return line > endLine ? line - endLine : 0;
    }

    /** True when the text uses at least one of the issue's keywords. */
    public boolean isNamedIn(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return keywords.stream().anyMatch(lower::contains);
    }
}
