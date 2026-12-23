package research;

import java.util.Locale;
import java.util.Map;

/**
 * Every knob the swarm has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching the
 * code, and API keys never end up in the repo. {@code OLLAMA_URL} has the same name as in the
 * other agents in this repo, so one export works for all of them. The defaults are starting
 * points, not measured values.
 *
 * @param ollamaUrl          where Ollama is listening on your Mac
 * @param model              the Ollama model every agent uses
 * @param contextTokens      how much text the model may read at once (Ollama's num_ctx)
 * @param think              let the model reason before answering (slower, usually more careful)
 * @param temperature        Qwen suggests 1.0 with thinking on
 * @param topP               Qwen suggests 0.95 with thinking on
 * @param topK               Qwen suggests 20 with thinking on
 * @param requestTimeoutSec  how long to wait for the model before giving up on one request
 * @param parallel           how many search agents work at the same time (1 = one after another)
 * @param searchProvider     which search tool the search agents use: searxng, brave or ollama
 * @param searxngUrl         where your SearXNG instance listens (provider searxng)
 * @param braveApiKey        Brave Search API key (provider brave)
 * @param braveApiUrl        where Brave's API lives; only tests change this
 * @param ollamaApiKey       ollama.com API key for Ollama's web search (provider ollama)
 * @param ollamaSearchUrl    where Ollama's web search API lives; only tests change this
 * @param maxQuestions       the most research questions the planner may make
 * @param resultsPerQuery    search results asked for per query
 * @param pagesPerQuestion   the most web pages one search agent reads
 * @param charsPerPage       how much of each page a search agent is shown
 * @param pageTimeoutSec     how long to wait for one web page
 * @param allowPrivateHosts  fetch pages on localhost or private networks; off for real runs, only tests turn it on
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
        int parallel,
        String searchProvider,
        String searxngUrl,
        String braveApiKey,
        String braveApiUrl,
        String ollamaApiKey,
        String ollamaSearchUrl,
        int maxQuestions,
        int resultsPerQuery,
        int pagesPerQuestion,
        int charsPerPage,
        int pageTimeoutSec,
        boolean allowPrivateHosts) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                env.getOrDefault("RESEARCH_MODEL", DEFAULT_MODEL),
                intOf(env, "RESEARCH_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("RESEARCH_THINK", "true")),
                doubleOf(env, "RESEARCH_TEMPERATURE", 1.0),
                doubleOf(env, "RESEARCH_TOP_P", 0.95),
                intOf(env, "RESEARCH_TOP_K", 20),
                intOf(env, "RESEARCH_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "RESEARCH_PARALLEL", 1)),
                env.getOrDefault("SEARCH_PROVIDER", "searxng").strip().toLowerCase(Locale.ROOT),
                env.getOrDefault("SEARXNG_URL", "http://localhost:8080"),
                env.getOrDefault("BRAVE_API_KEY", ""),
                env.getOrDefault("BRAVE_API_URL", "https://api.search.brave.com"),
                env.getOrDefault("OLLAMA_API_KEY", ""),
                env.getOrDefault("OLLAMA_WEB_SEARCH_URL", "https://ollama.com/api/web_search"),
                clamp(intOf(env, "RESEARCH_MAX_QUESTIONS", 6), 1, 12),
                clamp(intOf(env, "RESEARCH_RESULTS_PER_QUERY", 5), 1, 10),
                clamp(intOf(env, "RESEARCH_PAGES_PER_QUESTION", 3), 1, 8),
                Math.max(1000, intOf(env, "RESEARCH_CHARS_PER_PAGE", 6000)),
                intOf(env, "RESEARCH_PAGE_TIMEOUT_SECONDS", 20),
                false);
    }

    /** A copy with another model, for the --model flag. */
    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                parallel, searchProvider, searxngUrl, braveApiKey, braveApiUrl, ollamaApiKey, ollamaSearchUrl,
                maxQuestions, resultsPerQuery, pagesPerQuestion, charsPerPage, pageTimeoutSec, allowPrivateHosts);
    }

    /** A copy with another number of search agents at once, for the --parallel flag. */
    public Settings withParallel(int newParallel) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                Math.max(1, newParallel), searchProvider, searxngUrl, braveApiKey, braveApiUrl, ollamaApiKey,
                ollamaSearchUrl, maxQuestions, resultsPerQuery, pagesPerQuestion, charsPerPage, pageTimeoutSec,
                allowPrivateHosts);
    }

    /** A copy with another search provider, for the --provider flag. */
    public Settings withSearchProvider(String provider) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                parallel, provider.strip().toLowerCase(Locale.ROOT), searxngUrl, braveApiKey, braveApiUrl,
                ollamaApiKey, ollamaSearchUrl, maxQuestions, resultsPerQuery, pagesPerQuestion, charsPerPage,
                pageTimeoutSec, allowPrivateHosts);
    }

    /** A copy with another question limit, for the --questions flag. */
    public Settings withMaxQuestions(int n) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                parallel, searchProvider, searxngUrl, braveApiKey, braveApiUrl, ollamaApiKey, ollamaSearchUrl,
                clamp(n, 1, 12), resultsPerQuery, pagesPerQuestion, charsPerPage, pageTimeoutSec, allowPrivateHosts);
    }

    /** A copy that may fetch pages on localhost. Tests only: their fake web pages live there. */
    public Settings allowingPrivateHosts() {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                parallel, searchProvider, searxngUrl, braveApiKey, braveApiUrl, ollamaApiKey, ollamaSearchUrl,
                maxQuestions, resultsPerQuery, pagesPerQuestion, charsPerPage, pageTimeoutSec, true);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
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
