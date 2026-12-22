package reviewer;

import java.util.Map;

/**
 * Every knob the reviewer has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without
 * touching the code. The defaults are starting points, not measured values: tune
 * them on your own PRs.
 *
 * @param githubToken       a GitHub token that can read the repo (and comment, if you use --post-comment)
 * @param githubApiUrl      where GitHub's API lives; only tests change this
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model name to review with
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before answering (slower, usually better reviews)
 * @param temperature       how adventurous the model's wording is; Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              only pick from the model's top K next words; Qwen suggests 20
 * @param maxLinesWhole     review the whole PR in one go when it changes at most this many lines
 * @param maxLinesPerChunk  above that, split the PR into pieces of about this many changed lines
 * @param requestTimeoutSec how long to wait for the model before giving up on one piece
 */
public record Settings(
        String githubToken,
        String githubApiUrl,
        String ollamaUrl,
        String model,
        int contextTokens,
        boolean think,
        double temperature,
        double topP,
        int topK,
        int maxLinesWhole,
        int maxLinesPerChunk,
        int requestTimeoutSec) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    static Settings from(Map<String, String> env) {
        return new Settings(
                env.getOrDefault("GITHUB_TOKEN", ""),
                env.getOrDefault("GITHUB_API_URL", "https://api.github.com"),
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                env.getOrDefault("REVIEW_MODEL", DEFAULT_MODEL),
                intOf(env, "REVIEW_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("REVIEW_THINK", "true")),
                doubleOf(env, "REVIEW_TEMPERATURE", 1.0),
                doubleOf(env, "REVIEW_TOP_P", 0.95),
                intOf(env, "REVIEW_TOP_K", 20),
                intOf(env, "REVIEW_MAX_LINES_WHOLE", 1000),
                intOf(env, "REVIEW_MAX_LINES_PER_CHUNK", 600),
                intOf(env, "REVIEW_TIMEOUT_SECONDS", 900));
    }

    /** A copy with a different model, for the --model flag. */
    public Settings withModel(String newModel) {
        return new Settings(githubToken, githubApiUrl, ollamaUrl, newModel, contextTokens, think,
                temperature, topP, topK, maxLinesWhole, maxLinesPerChunk, requestTimeoutSec);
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
