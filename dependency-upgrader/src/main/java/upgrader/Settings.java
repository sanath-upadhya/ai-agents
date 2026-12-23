package upgrader;

import java.util.Map;

/**
 * Every knob the upgrader has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching
 * the code. The Ollama names match pr-reviewer's where the setting is the same, so one set
 * of exports works for every agent in this repo. The defaults are starting points, not
 * measured values.
 *
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model that writes the fixes
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before answering (slower, usually better fixes)
 * @param temperature       Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              Qwen suggests 20 with thinking on
 * @param requestTimeoutSec how long to wait for the model before giving up on one request
 * @param buildCommand      how to build and test the project (run in the work copy)
 * @param buildTimeoutSec   how long one build may take
 * @param maxRounds         the most fix rounds before the agent stops and reports
 * @param maxNotesChars     how much of the release notes the model gets to read
 * @param maxFileChars      how much of one source file the model gets to read
 * @param githubToken       a GitHub token, for release notes and (with --open-pr) opening the PR
 * @param githubApiUrl      where GitHub's API lives; only tests change this
 * @param mavenRepoUrl      where to read a library's POM, to find its GitHub repo; only tests change this
 */
public record Settings(
        String ollamaUrl,
        String model,
        int contextTokens,
        boolean think,
        double temperature,
        double topP,
        int topK,
        int requestTimeoutSec,
        String buildCommand,
        int buildTimeoutSec,
        int maxRounds,
        int maxNotesChars,
        int maxFileChars,
        String githubToken,
        String githubApiUrl,
        String mavenRepoUrl) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /**
     * "clean" matters: without it Maven can reuse classes compiled against the old library
     * and report a passing build that isn't real.
     */
    public static final String DEFAULT_BUILD = "mvn -B -q clean test";

    public static Settings fromEnv() {
        return from(System.getenv());
    }

    static Settings from(Map<String, String> env) {
        String model = env.get("UPGRADE_MODEL");
        if (model == null || model.isBlank()) {
            model = env.getOrDefault("REVIEW_MODEL", DEFAULT_MODEL);
        }
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                model.strip(),
                intOf(env, "UPGRADE_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("UPGRADE_THINK", "true")),
                doubleOf(env, "UPGRADE_TEMPERATURE", 1.0),
                doubleOf(env, "UPGRADE_TOP_P", 0.95),
                intOf(env, "UPGRADE_TOP_K", 20),
                intOf(env, "UPGRADE_TIMEOUT_SECONDS", 900),
                env.getOrDefault("UPGRADE_BUILD", DEFAULT_BUILD),
                intOf(env, "UPGRADE_BUILD_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "UPGRADE_MAX_ROUNDS", 5)),
                intOf(env, "UPGRADE_MAX_NOTES_CHARS", 12000),
                intOf(env, "UPGRADE_MAX_FILE_CHARS", 16000),
                env.getOrDefault("GITHUB_TOKEN", ""),
                env.getOrDefault("GITHUB_API_URL", "https://api.github.com"),
                env.getOrDefault("MAVEN_REPO_URL", "https://repo1.maven.org/maven2"));
    }

    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                buildCommand, buildTimeoutSec, maxRounds, maxNotesChars, maxFileChars, githubToken, githubApiUrl,
                mavenRepoUrl);
    }

    public Settings withMaxRounds(int rounds) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                buildCommand, buildTimeoutSec, Math.max(1, rounds), maxNotesChars, maxFileChars, githubToken,
                githubApiUrl, mavenRepoUrl);
    }

    public Settings withBuildCommand(String command) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                command, buildTimeoutSec, maxRounds, maxNotesChars, maxFileChars, githubToken, githubApiUrl,
                mavenRepoUrl);
    }

    private static int intOf(Map<String, String> env, String key, int fallback) {
        String v = env.get(key);
        return v == null || v.isBlank() ? fallback : Integer.parseInt(v.trim());
    }

    private static double doubleOf(Map<String, String> env, String key, double fallback) {
        String v = env.get(key);
        return v == null || v.isBlank() ? fallback : Double.parseDouble(v.trim());
    }
}
