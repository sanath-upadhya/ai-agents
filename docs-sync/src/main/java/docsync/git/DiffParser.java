package docsync.git;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the output of {@code git diff} into one {@link FileDiff} per file.
 *
 * It keeps what the agent needs: which lines of the new file changed (to find the methods
 * whose Javadoc may now be wrong), and the text of removed and added lines (to find names,
 * flags and settings that disappeared).
 */
public final class DiffParser {

    private static final Pattern HUNK = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*");

    private DiffParser() {
    }

    public static List<FileDiff> parse(String diff) {
        List<FileDiff> files = new ArrayList<>();
        Builder current = null;
        int newLine = 0;
        StringBuilder hunk = null;
        boolean inHunk = false;
        for (String line : diff.split("\n", -1)) {
            if (line.startsWith("diff --git ")) {
                if (current != null) {
                    current.closeHunk(hunk);
                    files.add(current.build());
                }
                current = new Builder();
                current.fromHeader(line);
                hunk = null;
                inHunk = false;
                continue;
            }
            if (current == null) {
                continue;
            }
            Matcher m = HUNK.matcher(line);
            if (m.matches()) {
                current.closeHunk(hunk);
                hunk = new StringBuilder(line).append('\n');
                newLine = Integer.parseInt(m.group(3));
                inHunk = true;
                continue;
            }
            if (!inHunk) {
                if (line.startsWith("--- ")) {
                    current.oldPath = pathOf(line.substring(4));
                    current.sawOld = true;
                } else if (line.startsWith("+++ ")) {
                    current.newPath = pathOf(line.substring(4));
                    current.sawNew = true;
                } else if (line.startsWith("rename from ")) {
                    current.oldPath = line.substring("rename from ".length());
                } else if (line.startsWith("rename to ")) {
                    current.newPath = line.substring("rename to ".length());
                } else if (line.startsWith("new file mode")) {
                    current.isNew = true;
                } else if (line.startsWith("deleted file mode")) {
                    current.isDeleted = true;
                } else if (line.startsWith("Binary files ")) {
                    current.binary = true;
                }
                continue;
            }
            if (line.startsWith("+")) {
                current.added.add(line.substring(1));
                current.addedLines.add(newLine++);
            } else if (line.startsWith("-")) {
                current.removed.add(line.substring(1));
            } else if (line.startsWith(" ")) {
                newLine++;
            } else if (line.startsWith("\\")) {
                // "\ No newline at end of file"
            } else if (line.isEmpty()) {
                continue;
            } else {
                inHunk = false;
                continue;
            }
            hunk.append(line).append('\n');
        }
        if (current != null) {
            current.closeHunk(hunk);
            files.add(current.build());
        }
        return files.stream().filter(f -> f != null).toList();
    }

    /** "a/src/Foo.java" → "src/Foo.java"; "/dev/null" → null. Git may quote odd names. */
    private static String pathOf(String raw) {
        String p = raw.strip();
        int tab = p.indexOf('\t');
        if (tab >= 0) {
            p = p.substring(0, tab);
        }
        if (p.startsWith("\"") && p.endsWith("\"") && p.length() > 1) {
            p = p.substring(1, p.length() - 1);
        }
        if (p.equals("/dev/null")) {
            return null;
        }
        if (p.startsWith("a/") || p.startsWith("b/")) {
            return p.substring(2);
        }
        return p;
    }

    private static final class Builder {
        String oldPath;
        String newPath;
        boolean sawOld;
        boolean sawNew;
        boolean isNew;
        boolean isDeleted;
        boolean binary;
        String headerOld;
        String headerNew;
        final Set<Integer> addedLines = new LinkedHashSet<>();
        final List<String> removed = new ArrayList<>();
        final List<String> added = new ArrayList<>();
        final List<String> hunks = new ArrayList<>();

        void fromHeader(String line) {
            // "diff --git a/x b/x": used only when there's no ---/+++ (a pure rename or mode change).
            String rest = line.substring("diff --git ".length());
            int split = rest.indexOf(" b/");
            if (rest.startsWith("a/") && split > 0) {
                headerOld = rest.substring(2, split);
                headerNew = rest.substring(split + 3);
            }
        }

        void closeHunk(StringBuilder hunk) {
            if (hunk != null && hunk.length() > 0) {
                hunks.add(hunk.toString());
            }
        }

        FileDiff build() {
            if (binary) {
                return null;
            }
            String o = sawOld ? oldPath : (oldPath != null ? oldPath : headerOld);
            String n = sawNew ? newPath : (newPath != null ? newPath : headerNew);
            if (isNew) {
                o = null;
            }
            if (isDeleted) {
                n = null;
            }
            if (o == null && n == null) {
                return null;
            }
            return new FileDiff(o, n, addedLines, removed, added, hunks);
        }
    }
}
