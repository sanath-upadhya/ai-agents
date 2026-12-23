package evals.llm;

import java.util.Map;

/**
 * How every model is asked. All models in one run get the same settings, so the comparison
 * is fair. The defaults match pr-reviewer's, so the eval measures the reviewer you actually use.
 *
 * @param ollamaUrl     where Ollama is listening on your Mac
 * @param contextTokens how much text the model may read at once (Ollama's num_ctx)
 * @param think         let the model reason before answering
 * @param temperature   sampling temperature; above 0 the same model can answer differently each run
 * @param topP          nucleus sampling
 * @param topK          only pick from the model's top K next words
 * @param seed          fixed random seed, or null for a new one each run
 * @param timeoutSec    how long to wait for one review before counting it as failed
 */
public record ModelSettings(String ollamaUrl, int contextTokens, boolean think, double temperature,
                            double topP, int topK, Integer seed, int timeoutSec) {

    public static ModelSettings fromEnv() {
        return from(System.getenv());
    }

    public static ModelSettings from(Map<String, String> env) {
        String seed = env.get("EVAL_SEED");
        return new ModelSettings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                intOf(env, "EVAL_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("EVAL_THINK", "true")),
                doubleOf(env, "EVAL_TEMPERATURE", 1.0),
                doubleOf(env, "EVAL_TOP_P", 0.95),
                intOf(env, "EVAL_TOP_K", 20),
                seed == null || seed.isBlank() ? null : Integer.valueOf(seed.trim()),
                intOf(env, "EVAL_TIMEOUT_SECONDS", 900));
    }

    public ModelSettings withThink(boolean newThink) {
        return new ModelSettings(ollamaUrl, contextTokens, newThink, temperature, topP, topK, seed, timeoutSec);
    }

    public ModelSettings withSeed(Integer newSeed) {
        return new ModelSettings(ollamaUrl, contextTokens, think, temperature, topP, topK, newSeed, timeoutSec);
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
