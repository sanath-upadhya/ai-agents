package triage;

import java.util.Map;

/**
 * Every knob the triage agent has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching
 * the code. The defaults are starting points, not measured values: tune them on your own
 * incidents.
 *
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model name; it must support tool calling
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before each step (slower, usually better)
 * @param temperature       how adventurous the model's wording is
 * @param topP              nucleus sampling, as Qwen suggests with thinking on
 * @param topK              only pick from the model's top K next words
 * @param maxSteps          how many tool calls the model may make before it must write its report
 * @param maxToolChars      the most text one tool answer may hand back to the model
 * @param requestTimeoutSec how long to wait for the model on one step
 */
public record Settings(
        String ollamaUrl,
        String model,
        int contextTokens,
        boolean think,
        double temperature,
        double topP,
        int topK,
        int maxSteps,
        int maxToolChars,
        int requestTimeoutSec) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                env.getOrDefault("TRIAGE_MODEL", DEFAULT_MODEL),
                intOf(env, "TRIAGE_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("TRIAGE_THINK", "true")),
                doubleOf(env, "TRIAGE_TEMPERATURE", 1.0),
                doubleOf(env, "TRIAGE_TOP_P", 0.95),
                intOf(env, "TRIAGE_TOP_K", 20),
                intOf(env, "TRIAGE_MAX_STEPS", 12),
                intOf(env, "TRIAGE_MAX_TOOL_CHARS", 6000),
                intOf(env, "TRIAGE_TIMEOUT_SECONDS", 600));
    }

    /** A copy with a different model, for the --model flag. */
    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, contextTokens, think, temperature, topP, topK,
                maxSteps, maxToolChars, requestTimeoutSec);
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
