package testwriter.run;

import java.util.Locale;
import java.util.Map;

/**
 * Removes secret-looking variables from a child process environment.
 *
 * Builds, tests and git commands run project code (plugins, tests, hooks, drivers)
 * that the model may have influenced, so they must not inherit the agent's own
 * credentials. Everything else (PATH, HOME, JAVA_HOME, proxies, ...) is kept so
 * builds behave as they would from your shell.
 */
public final class ChildEnvironment {

    private ChildEnvironment() {
    }

    /** Scrubs the given environment in place; pass {@code processBuilder.environment()}. */
    public static void scrub(Map<String, String> environment) {
        environment.keySet().removeIf(ChildEnvironment::isSecret);
    }

    static boolean isSecret(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.contains("TOKEN")
                || upper.contains("API_KEY")
                || upper.contains("APIKEY")
                || upper.contains("SECRET")
                || upper.contains("PASSWORD")
                || upper.contains("PASSWD")
                || upper.contains("CREDENTIAL")
                || upper.contains("PRIVATE_KEY")
                || upper.equals("MONGODB_URI")
                || upper.startsWith("MONGO_MCP_")
                || upper.startsWith("AWS_");
    }
}
