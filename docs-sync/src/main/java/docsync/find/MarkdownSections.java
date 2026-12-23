package docsync.find;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a Markdown file into sections at its headings, the unit the agent asks about and
 * edits. A heading inside a fenced code block isn't a heading. A very long section is cut
 * into pieces at blank lines, so the model gets a block it can read whole.
 */
public final class MarkdownSections {

    /** One section: its heading text ("" before the first heading) and its lines (1-based, inclusive). */
    public record Section(String heading, int startLine, int endLine) {
    }

    static final int MAX_LINES = 100;

    private MarkdownSections() {
    }

    public static List<Section> split(String text) {
        List<String> lines = lines(text);
        List<Section> out = new ArrayList<>();
        boolean inFence = false;
        String fence = "";
        String heading = "";
        int start = 1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.stripLeading();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                String marker = trimmed.substring(0, 3);
                if (!inFence) {
                    inFence = true;
                    fence = marker;
                } else if (trimmed.startsWith(fence)) {
                    inFence = false;
                }
                continue;
            }
            if (!inFence && line.matches("^#{1,6}\\s+.*") && i > 0) {
                addPieces(out, lines, heading, start, i);
                heading = line.replaceFirst("^#{1,6}\\s+", "").replaceAll("\\s+#+\\s*$", "").strip();
                start = i + 1;
            } else if (!inFence && i == 0 && line.matches("^#{1,6}\\s+.*")) {
                heading = line.replaceFirst("^#{1,6}\\s+", "").strip();
            }
        }
        if (start <= lines.size()) {
            addPieces(out, lines, heading, start, lines.size());
        }
        return out;
    }

    private static void addPieces(List<Section> out, List<String> lines, String heading, int start, int end) {
        if (end < start) {
            return;
        }
        int from = start;
        while (end - from + 1 > MAX_LINES) {
            int cut = -1;
            boolean inFence = false;
            for (int n = from; n < from + MAX_LINES; n++) {
                String t = lines.get(n - 1).stripLeading();
                if (t.startsWith("```") || t.startsWith("~~~")) {
                    inFence = !inFence;
                }
                if (!inFence && t.isEmpty() && n > from + MAX_LINES / 2) {
                    cut = n;
                }
            }
            if (cut < 0) {
                cut = from + MAX_LINES - 1;
            }
            out.add(new Section(heading, from, cut));
            from = cut + 1;
        }
        out.add(new Section(heading, from, end));
    }

    public static List<String> lines(String text) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    /** Lines {@code start..end} (1-based, inclusive) joined back into text. */
    public static String slice(String text, int start, int end) {
        List<String> lines = lines(text);
        return String.join("\n", lines.subList(start - 1, Math.min(end, lines.size())));
    }
}
