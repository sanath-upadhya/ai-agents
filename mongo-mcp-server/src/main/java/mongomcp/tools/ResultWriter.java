package mongomcp.tools;

import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

/**
 * Turns results into the JSON text the AI reads, and keeps it under the size limit by
 * dropping documents from the end (and saying so) rather than cutting JSON mid-way.
 */
final class ResultWriter {

    private static final JsonWriterSettings JSON = JsonWriterSettings.builder()
            .outputMode(JsonMode.RELAXED)
            .indent(true)
            .build();

    private final int maxChars;

    ResultWriter(int maxChars) {
        this.maxChars = maxChars;
    }

    String write(Document result) {
        return result.toJson(JSON);
    }

    /**
     * Writes {@code header} plus a "documents" list, trimming the list to fit.
     * Adds "truncated": true and a note when anything was dropped for size.
     */
    String writeWithDocuments(Document header, List<Document> documents) {
        List<Document> kept = new ArrayList<>(documents);
        while (true) {
            Document out = new Document(header);
            out.put("returned", kept.size());
            out.put("documents", kept);
            if (kept.size() < documents.size()) {
                out.put("truncated", true);
                out.put("note", "Some documents were left out to keep the answer small. "
                        + "Ask for fewer fields with a projection, or a lower limit.");
            }
            String json = out.toJson(JSON);
            if (json.length() <= maxChars || kept.isEmpty()) {
                return json;
            }
            int drop = Math.max(1, kept.size() / 4);
            kept = new ArrayList<>(kept.subList(0, kept.size() - drop));
        }
    }
}
