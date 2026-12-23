package qa;

import java.nio.file.Path;
import java.util.Map;

/**
 * Every knob the agent has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching
 * the code. The defaults are starting points, not measured values: tune them on your own repos.
 *
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model that reads the code and answers
 * @param embedModel        the Ollama embedding model that turns code into vectors, or "none" for keyword search only
 * @param contextTokens     how much text the answering model may read at once (Ollama's num_ctx)
 * @param think             let the answering model reason before each step (slower)
 * @param temperature       how adventurous the model's wording is
 * @param topP              nucleus sampling cut-off
 * @param topK              only pick from the model's top K next words
 * @param maxSteps          the most tool calls the model may make before it has to answer
 * @param seedResults       how many search results the model gets up front, before any tool call
 * @param indexDir          where indexes are kept (never inside the folder you ask about)
 * @param maxFileKb         files bigger than this are left out of the index
 * @param embedBatch        how many chunks go to the embedding model per request
 * @param requestTimeoutSec how long to wait for one model reply before giving up
 */
public record Settings(
        String ollamaUrl,
        String model,
        String embedModel,
        int contextTokens,
        boolean think,
        double temperature,
        double topP,
        int topK,
        int maxSteps,
        int seedResults,
        Path indexDir,
        int maxFileKb,
        int embedBatch,
        int requestTimeoutSec) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";
    public static final String DEFAULT_EMBED_MODEL = "nomic-embed-text";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                env.getOrDefault("QA_MODEL", DEFAULT_MODEL),
                env.getOrDefault("QA_EMBED_MODEL", DEFAULT_EMBED_MODEL),
                intOf(env, "QA_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("QA_THINK", "false")),
                doubleOf(env, "QA_TEMPERATURE", 0.7),
                doubleOf(env, "QA_TOP_P", 0.8),
                intOf(env, "QA_TOP_K", 20),
                intOf(env, "QA_MAX_STEPS", 6),
                intOf(env, "QA_SEED_RESULTS", 6),
                Path.of(env.getOrDefault("QA_INDEX_DIR", "indexes")),
                intOf(env, "QA_MAX_FILE_KB", 512),
                intOf(env, "QA_EMBED_BATCH", 16),
                intOf(env, "QA_TIMEOUT_SECONDS", 600));
    }

    /** True when embeddings are switched off and search uses keywords only. */
    public boolean keywordOnly() {
        return embedModel == null || embedModel.isBlank() || embedModel.equalsIgnoreCase("none");
    }

    /**
     * Some embedding models were trained to see a short label in front of the text, saying
     * whether it is a document or a question. nomic-embed-text is one of them.
     */
    public String documentPrefix() {
        return embedModel.startsWith("nomic-embed-text") ? "search_document: " : "";
    }

    public String queryPrefix() {
        return embedModel.startsWith("nomic-embed-text") ? "search_query: " : "";
    }

    /** A copy with a different answering model, for the --model flag. */
    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, embedModel, contextTokens, think, temperature, topP, topK,
                maxSteps, seedResults, indexDir, maxFileKb, embedBatch, requestTimeoutSec);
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
