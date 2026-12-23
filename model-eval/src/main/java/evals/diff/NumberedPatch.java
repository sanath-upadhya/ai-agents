package evals.diff;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copied from pr-reviewer (reviewer.diff.NumberedPatch) so the eval shows the model exactly
 * the same numbered diff the reviewer does. Keep the two in step if you change one.
 *
 * Writes the line number next to every line of a diff.
 *
 * A raw diff only says where each block ("hunk") starts, as in "@@ -10,6 +12,8 @@".
 * Working out the number of the fifth line after that is easy for a program and
 * surprisingly error-prone for a small model. So the program does the counting, and the
 * model just copies the number it sees. That's the trick that makes "file and line" in
 * the review trustworthy.
 *
 * Output looks like this (number = line in the new version of the file):
 * <pre>
 * @@ -10,6 +12,8 @@ class OrderService
 *   12   unchanged line
 *   13 + added line
 *      - removed line (it has no number in the new file)
 * </pre>
 */
public final class NumberedPatch {

    private static final Pattern HUNK_HEADER = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*");

    /** One hunk of a diff, already numbered. */
    public record Hunk(String text, int changedLines, Set<Integer> newLines) {
    }

    private NumberedPatch() {
    }

    /** Splits a unified diff into numbered hunks. */
    public static List<Hunk> hunks(String patch) {
        List<Hunk> hunks = new ArrayList<>();
        if (patch == null || patch.isBlank()) {
            return hunks;
        }
        StringBuilder text = null;
        Set<Integer> lines = null;
        int changed = 0;
        int newLine = 0;

        for (String line : patch.split("\n", -1)) {
            Matcher header = HUNK_HEADER.matcher(line);
            if (header.matches()) {
                if (text != null) {
                    hunks.add(new Hunk(text.toString(), changed, Collections.unmodifiableSet(lines)));
                }
                text = new StringBuilder(line).append('\n');
                lines = new TreeSet<>();
                changed = 0;
                newLine = Integer.parseInt(header.group(1));
                continue;
            }
            if (text == null) {
                continue; // anything before the first @@ isn't part of a hunk
            }
            if (line.startsWith("+")) {
                text.append(String.format("%5d + %s%n", newLine, line.substring(1)));
                lines.add(newLine++);
                changed++;
            } else if (line.startsWith("-")) {
                text.append(String.format("%5s - %s%n", "", line.substring(1)));
                changed++;
            } else if (line.startsWith("\\")) {
                text.append("        ").append(line).append('\n'); // "\ No newline at end of file"
            } else if (line.startsWith(" ")) {
                text.append(String.format("%5d   %s%n", newLine, line.substring(1)));
                lines.add(newLine++);
            }
        }
        if (text != null) {
            hunks.add(new Hunk(text.toString().stripTrailing() + "\n", changed, Collections.unmodifiableSet(lines)));
        }
        return hunks;
    }
}
