package swarm.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import swarm.agents.Specialist;
import swarm.diff.Chunk;
import swarm.diff.FilePart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns a specialist's answer into findings, and checks each one against the diff.
 *
 * Small models don't always answer with clean JSON: they may wrap it in ```json fences or
 * add a sentence before it. The parser looks for the outermost {...} and reads that. If it
 * still can't, the raw answer is kept so you can read it yourself.
 *
 * Every finding is checked: a file that wasn't in the piece is dropped, and a line that
 * wasn't in the diff is flagged. The code around the line is attached for the lead agent.
 */
public final class FindingParser {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int SNIPPET_LINES_AROUND = 3;

    private FindingParser() {
    }

    public static SpecialistResult parse(String answer, Specialist agent, Chunk chunk) {
        JsonNode root = readJson(answer);
        if (root == null) {
            return new SpecialistResult("", List.of(), false, answer);
        }

        // Which files and lines the agent was actually shown in this piece.
        Map<String, Set<Integer>> shown = new HashMap<>();
        Map<String, List<FilePart>> partsByFile = new HashMap<>();
        for (FilePart part : chunk.parts()) {
            shown.computeIfAbsent(part.filename(), k -> new HashSet<>()).addAll(part.lines());
            partsByFile.computeIfAbsent(part.filename(), k -> new ArrayList<>()).add(part);
        }

        List<Finding> findings = new ArrayList<>();
        for (JsonNode f : root.path("findings")) {
            String file = f.path("file").asText("").strip();
            if (!shown.containsKey(file)) {
                file = matchByEnding(file, shown.keySet());
            }
            if (file == null) {
                continue; // the agent named a file that isn't in this piece: drop it
            }
            Integer line = f.path("line").canConvertToInt() && f.path("line").asInt() > 0
                    ? f.path("line").asInt() : null;
            boolean checked = line != null && shown.get(file).contains(line);
            findings.add(new Finding(
                    0,
                    agent,
                    normalise(f.path("severity").asText(), Set.of("high", "medium", "low"), "low"),
                    file,
                    line,
                    checked,
                    f.path("title").asText("(no title)").strip(),
                    f.path("detail").asText("").strip(),
                    checked ? snippet(partsByFile.get(file), line) : ""));
        }
        return new SpecialistResult(root.path("summary").asText("").strip(), findings, true, answer);
    }

    /** The outermost {...} in the answer, read as JSON, or null if there isn't one. */
    public static JsonNode readJson(String answer) {
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return JSON.readTree(answer.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    /** A few numbered diff lines either side of {@code line}. */
    static String snippet(List<FilePart> parts, int line) {
        for (FilePart part : parts) {
            if (!part.lines().contains(line)) {
                continue;
            }
            List<String> rows = part.numberedDiff().lines().toList();
            for (int i = 0; i < rows.size(); i++) {
                if (numberOf(rows.get(i)) == line) {
                    int from = Math.max(0, i - SNIPPET_LINES_AROUND);
                    int to = Math.min(rows.size(), i + SNIPPET_LINES_AROUND + 1);
                    return String.join("\n", rows.subList(from, to));
                }
            }
        }
        return "";
    }

    /** The new-file number at the start of a numbered diff row, or -1 for removed lines and headers. */
    private static int numberOf(String row) {
        String head = row.length() >= 5 ? row.substring(0, 5).strip() : row.strip();
        try {
            return head.isEmpty() ? -1 : Integer.parseInt(head);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Models sometimes shorten paths ("OrderService.java" for "src/main/.../OrderService.java"). */
    private static String matchByEnding(String file, Set<String> known) {
        if (file.isEmpty()) {
            return null;
        }
        List<String> matches = known.stream().filter(k -> k.endsWith("/" + file) || k.endsWith(file)).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    static String normalise(String value, Set<String> allowed, String fallback) {
        String v = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return allowed.contains(v) ? v : fallback;
    }
}
