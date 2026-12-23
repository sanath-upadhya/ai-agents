package mongomcp.schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.bson.Document;
import org.bson.types.Binary;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;

/**
 * Works out a collection's shape from sample documents: every field path, the types seen
 * there, and how often it appears. MongoDB has no fixed schema, so this is what lets the AI
 * write a correct filter on the first try.
 */
public final class SchemaSampler {

    private static final int MAX_DEPTH = 4;

    private SchemaSampler() {}

    /** One field path in the sampled documents. */
    public record Field(String path, List<String> types, int seenIn, double percent) {}

    public static List<Field> describe(List<Document> sample) {
        Map<String, TreeSet<String>> types = new TreeMap<>();
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (Document doc : sample) {
            Map<String, TreeSet<String>> inThisDoc = new TreeMap<>();
            walk("", doc, 0, inThisDoc);
            inThisDoc.forEach((path, t) -> {
                types.computeIfAbsent(path, k -> new TreeSet<>()).addAll(t);
                seen.merge(path, 1, Integer::sum);
            });
        }
        List<Field> fields = new ArrayList<>();
        int total = Math.max(1, sample.size());
        types.forEach((path, t) -> {
            int count = seen.getOrDefault(path, 0);
            double pct = Math.round(count * 1000.0 / total) / 10.0;
            fields.add(new Field(path, List.copyOf(t), count, pct));
        });
        return fields;
    }

    private static void walk(String prefix, Map<String, Object> doc, int depth,
                             Map<String, TreeSet<String>> out) {
        for (Map.Entry<String, Object> entry : doc.entrySet()) {
            String path = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            Object value = entry.getValue();
            out.computeIfAbsent(path, k -> new TreeSet<>()).add(typeName(value));
            if (depth < MAX_DEPTH) {
                descend(path, value, depth, out);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void descend(String path, Object value, int depth, Map<String, TreeSet<String>> out) {
        if (value instanceof Map<?, ?> map) {
            walk(path, (Map<String, Object>) map, depth + 1, out);
        } else if (value instanceof List<?> list) {
            // Arrays of objects: describe the objects' fields under "path[]".
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    walk(path + "[]", (Map<String, Object>) m, depth + 1, out);
                } else if (item != null) {
                    out.computeIfAbsent(path + "[]", k -> new TreeSet<>()).add(typeName(item));
                }
            }
        }
    }

    static String typeName(Object value) {
        if (value == null) return "null";
        if (value instanceof String) return "string";
        if (value instanceof Integer) return "int";
        if (value instanceof Long) return "long";
        if (value instanceof Double) return "double";
        if (value instanceof Decimal128) return "decimal";
        if (value instanceof Boolean) return "bool";
        if (value instanceof java.util.Date) return "date";
        if (value instanceof ObjectId) return "objectId";
        if (value instanceof Binary) return "binary";
        if (value instanceof Map<?, ?>) return "object";
        if (value instanceof List<?>) return "array";
        return value.getClass().getSimpleName();
    }
}
