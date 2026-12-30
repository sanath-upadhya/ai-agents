package upgrader.build;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChildEnvironmentTest {

    @Test
    void removesSecretsButKeepsBuildEnvironment() {
        Map<String, String> env = new HashMap<>(Map.ofEntries(
                Map.entry("GITHUB_TOKEN", "x"),
                Map.entry("BRAVE_API_KEY", "x"),
                Map.entry("OLLAMA_API_KEY", "x"),
                Map.entry("MONGODB_URI", "x"),
                Map.entry("MONGO_MCP_DATABASES", "x"),
                Map.entry("AWS_SECRET_ACCESS_KEY", "x"),
                Map.entry("DB_PASSWORD", "x"),
                Map.entry("PATH", "/usr/bin"),
                Map.entry("HOME", "/home/example"),
                Map.entry("JAVA_HOME", "/opt/jdk"),
                Map.entry("MAVEN_OPTS", "-Xmx1g"),
                Map.entry("HTTPS_PROXY", "http://proxy:8080")));
        ChildEnvironment.scrub(env);
        assertEquals(
                Map.of("PATH", "/usr/bin", "HOME", "/home/example", "JAVA_HOME", "/opt/jdk",
                        "MAVEN_OPTS", "-Xmx1g", "HTTPS_PROXY", "http://proxy:8080"),
                env);
    }

    @Test
    void matchingIsCaseInsensitive() {
        assertTrue(ChildEnvironment.isSecret("github_token"));
        assertTrue(ChildEnvironment.isSecret("my_api_key"));
        assertFalse(ChildEnvironment.isSecret("REVIEW_MODEL"));
        assertFalse(ChildEnvironment.isSecret("OLLAMA_URL"));
    }
}
