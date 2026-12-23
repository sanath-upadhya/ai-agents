package mongomcp.guard;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.bson.Document;

/**
 * The checks every request passes before it reaches MongoDB.
 *
 * The server only ever calls read methods on the driver, so it cannot insert, update or delete.
 * This class closes the remaining gaps: aggregation stages that write ($out, $merge), operators
 * that run JavaScript on the server ($where, $function, $accumulator), admin-style stages, and
 * the system databases and collections.
 */
public final class QueryGuard {

    /** Aggregation stages a pipeline may use. Anything else is refused. */
    public static final Set<String> ALLOWED_STAGES = Set.of(
            "$match", "$project", "$addFields", "$set", "$unset", "$group", "$sort", "$limit",
            "$skip", "$count", "$sortByCount", "$unwind", "$bucket", "$bucketAuto", "$facet",
            "$lookup", "$sample", "$replaceRoot", "$replaceWith");

    /** Operators refused anywhere in a filter, projection, sort or pipeline. */
    public static final Set<String> BLOCKED_OPERATORS = Set.of(
            "$where", "$function", "$accumulator", "$out", "$merge");

    /** Databases that hold MongoDB's own data, never exposed. */
    public static final Set<String> SYSTEM_DATABASES = Set.of("admin", "local", "config");

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_\\-.]{1,120}");

    private final Set<String> allowedDatabases;

    /** @param allowedDatabases databases the server may read; empty means every non-system database */
    public QueryGuard(Set<String> allowedDatabases) {
        this.allowedDatabases = Set.copyOf(allowedDatabases);
    }

    public boolean isDatabaseVisible(String database) {
        if (SYSTEM_DATABASES.contains(database)) {
            return false;
        }
        return allowedDatabases.isEmpty() || allowedDatabases.contains(database);
    }

    public void checkDatabase(String database) {
        requireName("database", database);
        if (!isDatabaseVisible(database)) {
            throw new GuardException("Database '" + database + "' is not available to this server.");
        }
    }

    public void checkCollection(String database, String collection) {
        checkDatabase(database);
        requireName("collection", collection);
        if (collection.startsWith("system.")) {
            throw new GuardException("System collections are not available to this server.");
        }
    }

    /** A field path such as "player.country". */
    public void checkFieldPath(String field) {
        if (field == null || field.isBlank() || field.startsWith("$") || field.length() > 200
                || field.contains("\0")) {
            throw new GuardException("'" + field + "' is not a valid field name. Use a plain path like player.country.");
        }
    }

    /** A filter, projection or sort document. */
    public void checkDocument(String what, Document document) {
        scan(what, document, 0);
    }

    public void checkPipeline(List<Document> pipeline) {
        if (pipeline.size() > 20) {
            throw new GuardException("A pipeline can have at most 20 stages.");
        }
        for (Document stage : pipeline) {
            if (stage.size() != 1) {
                throw new GuardException("Each pipeline stage must have exactly one key, like {\"$match\": {...}}.");
            }
            String name = stage.keySet().iterator().next();
            if (!ALLOWED_STAGES.contains(name)) {
                throw new GuardException("The " + name + " stage is not allowed. Allowed stages: "
                        + String.join(", ", ALLOWED_STAGES.stream().sorted().toList()) + ".");
            }
            scan("pipeline", stage, 0);
            checkNested(name, stage.get(name));
        }
    }

    /** $facet and $lookup carry pipelines of their own, which get the same checks. */
    @SuppressWarnings("unchecked")
    private void checkNested(String stageName, Object body) {
        if (stageName.equals("$facet") && body instanceof Map<?, ?> facets) {
            for (Object sub : facets.values()) {
                checkPipeline(asPipeline(sub));
            }
        }
        if (stageName.equals("$lookup") && body instanceof Map<?, ?> lookup) {
            Object from = lookup.get("from");
            if (from != null && (!(from instanceof String s) || s.startsWith("system."))) {
                throw new GuardException("$lookup can only join a normal collection in the same database.");
            }
            if (lookup.get("pipeline") != null) {
                checkPipeline(asPipeline(lookup.get("pipeline")));
            }
        }
    }

    private static List<Document> asPipeline(Object value) {
        if (!(value instanceof List<?> list)) {
            throw new GuardException("A sub-pipeline must be a list of stages.");
        }
        return list.stream().map(item -> {
            if (item instanceof Document d) {
                return d;
            }
            if (item instanceof Map<?, ?> m) {
                Document d = new Document();
                m.forEach((k, v) -> d.put(String.valueOf(k), v));
                return d;
            }
            throw new GuardException("Each pipeline stage must be an object.");
        }).toList();
    }

    private void scan(String what, Object value, int depth) {
        if (depth > 30) {
            throw new GuardException("The " + what + " is nested too deeply.");
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (BLOCKED_OPERATORS.contains(key)) {
                    throw new GuardException(key + " is not allowed: this server is read-only and runs no server-side code.");
                }
                scan(what, entry.getValue(), depth + 1);
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                scan(what, item, depth + 1);
            }
        }
    }

    private static void requireName(String kind, String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new GuardException("'" + name + "' is not a valid " + kind + " name.");
        }
    }
}
