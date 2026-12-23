package mongomcp;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Everything the server needs, read from environment variables.
 *
 * The connection string never lives in code or in the repo. The AI app that launches the
 * server (Claude Desktop, Claude Code, ...) passes it in through its own config.
 */
public record Settings(
        String mongoUri,
        Set<String> allowedDatabases,
        int defaultLimit,
        int maxLimit,
        int maxTimeMs,
        int maxResultChars) {

    /** The hard ceilings. Env vars can lower these, never raise them. */
    public static final int HARD_MAX_LIMIT = 100;
    public static final int HARD_MAX_TIME_MS = 30_000;
    public static final int HARD_MAX_RESULT_CHARS = 200_000;

    public static Settings fromEnv() {
        return fromMap(System.getenv());
    }

    public static Settings fromMap(Map<String, String> env) {
        String uri = env.get("MONGODB_URI");
        if (uri == null || uri.isBlank()) {
            throw new IllegalStateException(
                    "MONGODB_URI is not set. Put your connection string in the MCP client's config, "
                            + "for example mongodb://readonly-user:password@localhost:27017");
        }
        String dbs = env.getOrDefault("MONGO_MCP_DATABASES", "");
        Set<String> allowed = Arrays.stream(dbs.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());

        int maxLimit = clamp(intEnv(env, "MONGO_MCP_MAX_DOCS", 50), 1, HARD_MAX_LIMIT);
        int defaultLimit = Math.min(10, maxLimit);
        int maxTime = clamp(intEnv(env, "MONGO_MCP_MAX_TIME_MS", 5_000), 100, HARD_MAX_TIME_MS);
        int maxChars = clamp(intEnv(env, "MONGO_MCP_MAX_RESULT_CHARS", 40_000), 1_000, HARD_MAX_RESULT_CHARS);
        return new Settings(uri, allowed, defaultLimit, maxLimit, maxTime, maxChars);
    }

    /** The connection string with any password hidden, safe to print in logs. */
    public String redactedUri() {
        return mongoUri.replaceAll("(?<=://)([^:@/]+):([^@/]+)@", "$1:****@");
    }

    private static int intEnv(Map<String, String> env, String name, int fallback) {
        String value = env.get(name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(name + " must be a whole number, got: " + value);
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
