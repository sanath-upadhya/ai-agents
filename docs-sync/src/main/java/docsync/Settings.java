package docsync;

import java.util.Map;

/**
 * Every knob the agent has, in one place.
 *
 * Each setting comes from an environment variable. The model settings reuse the names the
 * other agents in this repo use (REVIEW_MODEL, REVIEW_THINK, ...), so one set of exports works
 * for all of them; DOCS_SYNC_MODEL overrides the model for this agent only. The defaults are
 * starting points, not measured values.
 *
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model that judges and rewrites the docs
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before it answers (slower, usually better)
 * @param temperature       Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              Qwen suggests 20 with thinking on
 * @param requestTimeoutSec how long to wait for one model reply before giving up
 * @param maxCandidates     the most doc blocks sent to the model in one run (the rest are listed as skipped)
 * @param maxEvidenceChars  how much of the code change goes with each doc block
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
        int maxCandidates,
        int maxEvidenceChars) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        String model = firstSet(env, "DOCS_SYNC_MODEL", "REVIEW_MODEL");
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                model == null ? DEFAULT_MODEL : model,
                intOf(env, "REVIEW_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("REVIEW_THINK", "true")),
                doubleOf(env, "REVIEW_TEMPERATURE", 1.0),
                doubleOf(env, "REVIEW_TOP_P", 0.95),
                intOf(env, "REVIEW_TOP_K", 20),
                intOf(env, "REVIEW_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "DOCS_SYNC_MAX_CANDIDATES", 25)),
                Math.max(1000, intOf(env, "DOCS_SYNC_MAX_EVIDENCE_CHARS", 12000)));
    }

    /** Defaults, as if no environment variable were set. Handy in tests. */
    public static Settings defaults() {
        return from(Map.of());
    }

    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxCandidates, maxEvidenceChars);
    }

    public Settings withOllamaUrl(String url) {
        return new Settings(url, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxCandidates, maxEvidenceChars);
    }

    public Settings withThink(boolean on) {
        return new Settings(ollamaUrl, model, contextTokens, on, temperature, topP, topK, requestTimeoutSec,
                maxCandidates, maxEvidenceChars);
    }

    public Settings withMaxCandidates(int n) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                Math.max(1, n), maxEvidenceChars);
    }

    private static String firstSet(Map<String, String> env, String... keys) {
        for (String key : keys) {
            String v = env.get(key);
            if (v != null && !v.isBlank()) {
                return v.strip();
            }
        }
        return null;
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
