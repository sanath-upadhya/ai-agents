package mongomcp.tools;

import io.modelcontextprotocol.json.McpJsonDefaults;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import mongomcp.guard.GuardException;
import org.bson.Document;

/**
 * Reads tool arguments sent by the AI app. Filters and pipelines can arrive as JSON objects
 * or as JSON text; both are parsed as MongoDB Extended JSON, so {"$oid": "..."} and
 * {"$date": "..."} work.
 */
final class Args {

    private final Map<String, Object> raw;

    Args(Map<String, Object> raw) {
        this.raw = raw == null ? Map.of() : raw;
    }

    String requireString(String name) {
        Object value = raw.get(name);
        if (!(value instanceof String s) || s.isBlank()) {
            throw new GuardException("'" + name + "' is required.");
        }
        return s.trim();
    }

    int intOr(String name, int fallback) {
        Object value = raw.get(name);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new GuardException("'" + name + "' must be a whole number.");
        }
    }

    Document document(String name) {
        Object value = raw.get(name);
        if (value == null) {
            return new Document();
        }
        String json = value instanceof String s ? s : toJson(value);
        if (json.isBlank()) {
            return new Document();
        }
        try {
            return Document.parse(json);
        } catch (RuntimeException e) {
            throw new GuardException("'" + name + "' is not a valid JSON object: " + e.getMessage());
        }
    }

    List<Document> pipeline(String name) {
        Object value = raw.get(name);
        if (value == null) {
            throw new GuardException("'" + name + "' is required.");
        }
        String json = value instanceof String s ? s : toJson(value);
        try {
            Object stages = Document.parse("{\"p\": " + json + "}").get("p");
            if (!(stages instanceof List<?> list)) {
                throw new GuardException("'" + name + "' must be a list of stages.");
            }
            return list.stream().map(stage -> {
                if (!(stage instanceof Document d)) {
                    throw new GuardException("Each pipeline stage must be an object.");
                }
                return d;
            }).toList();
        } catch (GuardException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GuardException("'" + name + "' is not a valid JSON list: " + e.getMessage());
        }
    }

    private static String toJson(Object value) {
        try {
            return McpJsonDefaults.getMapper().writeValueAsString(value);
        } catch (IOException e) {
            throw new GuardException("Could not read the arguments: " + e.getMessage());
        }
    }
}
