package testwriter;

import java.util.Map;

/**
 * Every knob the agent has, in one place.
 *
 * Each setting comes from an environment variable. The model settings reuse the names
 * pr-reviewer and pr-review-swarm use, so one set of exports works for all of them;
 * the agent's own limits start with TEST_WRITER_. The defaults are starting points, not
 * measured values.
 *
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model that writes the tests
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before each step (slower, usually better tests)
 * @param temperature       Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              Qwen suggests 20 with thinking on
 * @param requestTimeoutSec how long to wait for one model reply before giving up
 * @param maxTestRuns       the most times the agent may run the tests (the "fix rounds" cap)
 * @param maxTurns          the most replies the agent may give in total, tool calls included
 * @param maxBugReports     the most tests the agent may set aside as "the class looks wrong here"
 * @param minTests          a test file needs at least this many tests to be accepted
 * @param mavenCommand      how to start Maven (mvn, or a full path, or mvn.cmd on Windows)
 * @param runTimeoutSec     how long one Maven test run may take before it's stopped
 * @param coverage          measure line coverage with JaCoCo on each run and show the agent what's missed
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
        int maxTestRuns,
        int maxTurns,
        int maxBugReports,
        int minTests,
        String mavenCommand,
        int runTimeoutSec,
        boolean coverage) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";

    /** Reads the settings from environment variables, falling back to the defaults. */
    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        String model = firstSet(env, "TEST_WRITER_MODEL", "REVIEW_MODEL");
        return new Settings(
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                model == null ? DEFAULT_MODEL : model,
                intOf(env, "REVIEW_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("REVIEW_THINK", "true")),
                doubleOf(env, "REVIEW_TEMPERATURE", 1.0),
                doubleOf(env, "REVIEW_TOP_P", 0.95),
                intOf(env, "REVIEW_TOP_K", 20),
                intOf(env, "REVIEW_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "TEST_WRITER_MAX_RUNS", 6)),
                Math.max(2, intOf(env, "TEST_WRITER_MAX_TURNS", 30)),
                Math.max(0, intOf(env, "TEST_WRITER_MAX_BUG_REPORTS", 2)),
                Math.max(1, intOf(env, "TEST_WRITER_MIN_TESTS", 3)),
                env.getOrDefault("TEST_WRITER_MVN", "mvn"),
                intOf(env, "TEST_WRITER_RUN_TIMEOUT_SECONDS", 300),
                Boolean.parseBoolean(env.getOrDefault("TEST_WRITER_COVERAGE", "true")));
    }

    /** Defaults, as if no environment variable were set. Handy in tests. */
    public static Settings defaults() {
        return from(Map.of());
    }

    public Settings withModel(String newModel) {
        return new Settings(ollamaUrl, newModel, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxTestRuns, maxTurns, maxBugReports, minTests, mavenCommand, runTimeoutSec, coverage);
    }

    public Settings withMaxTestRuns(int runs) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                Math.max(1, runs), maxTurns, maxBugReports, minTests, mavenCommand, runTimeoutSec, coverage);
    }

    public Settings withCoverage(boolean on) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxTestRuns, maxTurns, maxBugReports, minTests, mavenCommand, runTimeoutSec, on);
    }

    public Settings withOllamaUrl(String url) {
        return new Settings(url, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxTestRuns, maxTurns, maxBugReports, minTests, mavenCommand, runTimeoutSec, coverage);
    }

    public Settings withContextTokens(int tokens) {
        return new Settings(ollamaUrl, model, tokens, think, temperature, topP, topK, requestTimeoutSec,
                maxTestRuns, maxTurns, maxBugReports, minTests, mavenCommand, runTimeoutSec, coverage);
    }

    public Settings withMaxBugReports(int reports) {
        return new Settings(ollamaUrl, model, contextTokens, think, temperature, topP, topK, requestTimeoutSec,
                maxTestRuns, maxTurns, Math.max(0, reports), minTests, mavenCommand, runTimeoutSec, coverage);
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
