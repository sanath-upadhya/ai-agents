package swarm;

import java.util.Map;

/**
 * Every knob the swarm has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching
 * the code. The names match pr-reviewer's where the setting is the same, so one set of
 * exports works for both. The defaults are starting points, not measured values.
 *
 * @param githubToken       a GitHub token that can read the repo (and comment, if you use --post-comment)
 * @param githubApiUrl      where GitHub's API lives; only tests change this
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model the specialist agents use
 * @param leadModel         the Ollama model the lead agent uses (the same one unless you say otherwise)
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before answering (slower, usually better reviews)
 * @param temperature       Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              Qwen suggests 20 with thinking on
 * @param maxLinesWhole     review the whole PR in one go when it changes at most this many lines
 * @param maxLinesPerChunk  above that, split the PR into pieces of about this many changed lines
 * @param requestTimeoutSec how long to wait for the model before giving up on one request
 * @param parallel          how many agent requests to send to Ollama at the same time (1 = one after another)
 * @param leadMaxFindings   the most findings the lead agent reads; any beyond that are merged by code
 */
public record Settings(
        String githubToken,
        String githubApiUrl,
        String ollamaUrl,
        String model,
        String leadModel,
        int contextTokens,
        boolean think,
        double temperature,
        double topP,
        int topK,
        int maxLinesWhole,
        int maxLinesPerChunk,
        int requestTimeoutSec,
        int parallel,
        int leadMaxFindings) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    static Settings from(Map<String, String> env) {
        String model = env.getOrDefault("REVIEW_MODEL", DEFAULT_MODEL);
        String lead = env.get("LEAD_MODEL");
        return new Settings(
                env.getOrDefault("GITHUB_TOKEN", ""),
                env.getOrDefault("GITHUB_API_URL", "https://api.github.com"),
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                model,
                lead == null || lead.isBlank() ? model : lead.strip(),
                intOf(env, "REVIEW_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("REVIEW_THINK", "true")),
                doubleOf(env, "REVIEW_TEMPERATURE", 1.0),
                doubleOf(env, "REVIEW_TOP_P", 0.95),
                intOf(env, "REVIEW_TOP_K", 20),
                intOf(env, "REVIEW_MAX_LINES_WHOLE", 1000),
                intOf(env, "REVIEW_MAX_LINES_PER_CHUNK", 600),
                intOf(env, "REVIEW_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "SWARM_PARALLEL", 1)),
                Math.max(1, intOf(env, "SWARM_LEAD_MAX_FINDINGS", 60)));
    }

    /** A copy where every agent uses {@code newModel}, for the --model flag. */
    public Settings withModel(String newModel) {
        boolean leadFollows = leadModel.equals(model);
        return new Settings(githubToken, githubApiUrl, ollamaUrl, newModel, leadFollows ? newModel : leadModel,
                contextTokens, think, temperature, topP, topK, maxLinesWhole, maxLinesPerChunk,
                requestTimeoutSec, parallel, leadMaxFindings);
    }

    /** A copy with a different lead model, for the --lead-model flag. */
    public Settings withLeadModel(String newLeadModel) {
        return new Settings(githubToken, githubApiUrl, ollamaUrl, model, newLeadModel, contextTokens, think,
                temperature, topP, topK, maxLinesWhole, maxLinesPerChunk, requestTimeoutSec, parallel, leadMaxFindings);
    }

    /** A copy with a different number of requests at once, for the --parallel flag. */
    public Settings withParallel(int newParallel) {
        return new Settings(githubToken, githubApiUrl, ollamaUrl, model, leadModel, contextTokens, think,
                temperature, topP, topK, maxLinesWhole, maxLinesPerChunk, requestTimeoutSec,
                Math.max(1, newParallel), leadMaxFindings);
    }

    /**
     * The settings the lead agent's Ollama client uses: the same as everyone's, but with the
     * lead model. (OllamaClient always sends {@link #model()}.)
     */
    public Settings forLead() {
        return new Settings(githubToken, githubApiUrl, ollamaUrl, leadModel, leadModel, contextTokens, think,
                temperature, topP, topK, maxLinesWhole, maxLinesPerChunk, requestTimeoutSec, parallel, leadMaxFindings);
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
