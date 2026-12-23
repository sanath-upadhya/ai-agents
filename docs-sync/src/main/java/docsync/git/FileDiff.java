package docsync.git;

import java.util.List;
import java.util.Set;

/**
 * The change to one file.
 *
 * @param oldPath    the path before the change, or null for a new file
 * @param newPath    the path after the change, or null for a deleted file
 * @param addedLines line numbers in the new file that were added or changed
 * @param removed    the text of every removed line
 * @param added      the text of every added line
 * @param hunks      the diff of this file, one entry per hunk ("@@ ... @@" header included)
 */
public record FileDiff(String oldPath, String newPath, Set<Integer> addedLines,
                       List<String> removed, List<String> added, List<String> hunks) {

    public FileDiff {
        addedLines = Set.copyOf(addedLines);
        removed = List.copyOf(removed);
        added = List.copyOf(added);
        hunks = List.copyOf(hunks);
    }

    public boolean isNew() {
        return oldPath == null;
    }

    public boolean isDeleted() {
        return newPath == null;
    }

    /** The path to show: the new one, or the old one for a deleted file. */
    public String path() {
        return newPath != null ? newPath : oldPath;
    }

    public boolean touches(int fromLine, int toLine) {
        for (int line = fromLine; line <= toLine; line++) {
            if (addedLines.contains(line)) {
                return true;
            }
        }
        return false;
    }

    /** The hunks with this file's header on top, as one patch you could read. */
    public String patchText() {
        StringBuilder sb = new StringBuilder();
        sb.append("--- ").append(oldPath == null ? "/dev/null" : "a/" + oldPath).append('\n');
        sb.append("+++ ").append(newPath == null ? "/dev/null" : "b/" + newPath).append('\n');
        for (String h : hunks) {
            sb.append(h);
            if (!h.endsWith("\n")) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    public static boolean isDoc(String path) {
        String p = path.toLowerCase();
        return p.endsWith(".md") || p.endsWith(".markdown") || p.endsWith(".adoc") || p.endsWith(".rst")
                || p.endsWith(".txt");
    }

    public static boolean isJava(String path) {
        return path.endsWith(".java");
    }
}
