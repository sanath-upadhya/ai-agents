package upgrader.fix;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the model's JSON answer. Small models often wrap JSON in ```json fences or add a
 * sentence before it, so this looks for the outermost {...} rather than demanding a
 * clean answer.
 */
public final class FixReplyParser {

    private static final ObjectMapper JSON = new ObjectMapper();

    private FixReplyParser() {
    }

    /** @throws IllegalArgumentException with a reason the model can act on next round */
    public static FixPlan parse(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("the answer had no JSON object in it");
        }
        JsonNode root;
        try {
            root = JSON.readTree(content.substring(start, end + 1));
        } catch (Exception e) {
            throw new IllegalArgumentException("the answer wasn't valid JSON (" + firstLine(e.getMessage()) + ")");
        }
        String diagnosis = root.path("diagnosis").asText("").strip();
        String giveUp = root.path("give_up").asText("").strip();
        List<Edit> edits = new ArrayList<>();
        for (JsonNode e : root.path("edits")) {
            String file = e.path("file").asText("").strip();
            String find = e.path("find").asText("");
            if (file.isEmpty() || find.isEmpty()) {
                continue; // nothing usable; EditApplier reports what was applied
            }
            edits.add(new Edit(file, find, e.path("replace").asText(""), e.path("why").asText("").strip()));
        }
        if (edits.isEmpty() && giveUp.isEmpty()) {
            throw new IllegalArgumentException("the answer had no edits with both a file and find text");
        }
        return new FixPlan(diagnosis, List.copyOf(edits), giveUp.isEmpty() ? null : giveUp);
    }

    private static String firstLine(String text) {
        if (text == null) {
            return "unknown error";
        }
        int nl = text.indexOf('\n');
        return nl < 0 ? text : text.substring(0, nl);
    }
}
