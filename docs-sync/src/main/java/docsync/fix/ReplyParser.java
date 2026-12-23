package docsync.fix;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the model's answer. Models wrap JSON in prose or code fences, leave trailing commas,
 * or write "true" as a string, so this is forgiving about the wrapping and strict about the
 * content: an answer without a readable verdict is treated as no answer.
 */
public final class ReplyParser {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .build();

    private ReplyParser() {
    }

    public static Optional<Verdict> parse(String reply) {
        if (reply == null) {
            return Optional.empty();
        }
        for (String candidate : jsonObjects(reply)) {
            try {
                JsonNode root = JSON.readTree(candidate);
                Optional<Verdict> v = toVerdict(root);
                if (v.isPresent()) {
                    return v;
                }
            } catch (Exception ignored) {
                // try the next {...} in the text
            }
        }
        return Optional.empty();
    }

    private static Optional<Verdict> toVerdict(JsonNode root) {
        if (!root.isObject() || (!root.has("stale") && !root.has("edits"))) {
            return Optional.empty();
        }
        List<Edit> edits = new ArrayList<>();
        for (JsonNode e : root.path("edits")) {
            String find = e.path("find").asText(null);
            String replace = e.has("replace") ? e.path("replace").asText("") : null;
            if (find != null && replace != null) {
                edits.add(new Edit(find, replace));
            }
        }
        JsonNode s = root.path("stale");
        boolean stale;
        if (s.isBoolean()) {
            stale = s.asBoolean();
        } else if (s.isTextual()) {
            String t = s.asText().strip().toLowerCase();
            stale = t.equals("true") || t.equals("yes");
        } else {
            stale = !edits.isEmpty();
        }
        return Optional.of(new Verdict(stale, root.path("reason").asText(""), stale ? edits : List.of()));
    }

    /** Every balanced {...} in the text, outermost first, skipping braces inside strings. */
    static List<String> jsonObjects(String text) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = -1;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"' && depth > 0) {
                inString = true;
            } else if (c == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}' && depth > 0) {
                depth--;
                if (depth == 0) {
                    out.add(text.substring(start, i + 1));
                }
            }
        }
        return out;
    }
}
