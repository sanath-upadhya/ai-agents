package reviewer.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import reviewer.diff.Chunk;
import reviewer.diff.FilePart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns the model's answer into findings, and checks each one against the diff.
 *
 * Small models don't always answer with clean JSON: they may wrap it in ```json fences or
 * add a sentence before it. The parser looks for the outermost {...} and reads that. If it
 * still can't, the raw answer is kept so you can read it yourself.
 */
public final class ReviewParser {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ReviewParser() {
    }

    public static ChunkReview parse(String answer, Chunk chunk) {
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return new ChunkReview("", List.of(), false, answer);
        }
        JsonNode root;
        try {
            root = JSON.readTree(answer.substring(start, end + 1));
        } catch (Exception e) {
            return new ChunkReview("", List.of(), false, answer);
        }

        // Which files and lines the model was actually shown in this piece.
        Map<String, Set<Integer>> shown = new HashMap<>();
        for (FilePart part : chunk.parts()) {
            shown.computeIfAbsent(part.filename(), k -> new HashSet<>()).addAll(part.lines());
        }

        List<Finding> findings = new ArrayList<>();
        for (JsonNode f : root.path("findings")) {
            String file = f.path("file").asText("").strip();
            if (!shown.containsKey(file)) {
                file = matchByEnding(file, shown.keySet());
            }
            if (file == null) {
                continue; // the model named a file that isn't in this piece: drop it
            }
            Integer line = f.path("line").canConvertToInt() && f.path("line").asInt() > 0
                    ? f.path("line").asInt() : null;
            boolean checked = line != null && shown.get(file).contains(line);
            findings.add(new Finding(
                    normalise(f.path("kind").asText(), Set.of("bug", "risk"), "risk"),
                    normalise(f.path("severity").asText(), Set.of("high", "medium", "low"), "low"),
                    file,
                    line,
                    checked,
                    f.path("title").asText("(no title)").strip(),
                    f.path("detail").asText("").strip()));
        }
        return new ChunkReview(root.path("summary").asText("").strip(), findings, true, answer);
    }

    /** Models sometimes shorten paths ("OrderService.java" for "src/main/.../OrderService.java"). */
    private static String matchByEnding(String file, Set<String> known) {
        if (file.isEmpty()) {
            return null;
        }
        List<String> matches = known.stream().filter(k -> k.endsWith("/" + file) || k.endsWith(file)).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static String normalise(String value, Set<String> allowed, String fallback) {
        String v = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return allowed.contains(v) ? v : fallback;
    }
}
