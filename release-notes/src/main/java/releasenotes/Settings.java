package releasenotes;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Every knob the release notes agent has, in one place.
 *
 * Each setting comes from an environment variable, so you can change it without touching
 * the code. The Ollama names match the other agents where the setting is the same, so one
 * set of exports works for every agent in this repo (NOTES_MODEL falls back to REVIEW_MODEL).
 * The defaults are starting points, not measured values.
 *
 * @param githubToken       a GitHub token that can read the repo (and, with --draft-release, write releases)
 * @param githubApiUrl      where GitHub's API lives; only tests change this
 * @param ollamaUrl         where Ollama is listening on your Mac
 * @param model             the Ollama model that writes the notes
 * @param contextTokens     how much text the model may read at once (Ollama's num_ctx)
 * @param think             let the model reason before answering (slower, usually better wording)
 * @param temperature       Qwen suggests 1.0 with thinking on
 * @param topP              Qwen suggests 0.95 with thinking on
 * @param topK              Qwen suggests 20 with thinking on
 * @param requestTimeoutSec how long to wait for the model before giving up on one request
 * @param batchSize         how many PRs the model reads in one request
 * @param maxBodyChars      how much of each PR's description the model gets to read
 * @param maxPrs            the most PRs one run will write up (the newest are kept)
 * @param skipLabels        PRs with any of these labels are left out of the notes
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
        int requestTimeoutSec,
        int batchSize,
        int maxBodyChars,
        int maxPrs,
        Set<String> skipLabels) {

    public static final String DEFAULT_MODEL = "qwen3.8:27b";
    public static final String DEFAULT_SKIP_LABELS = "skip-release-notes,no-release-notes,skip-changelog";

    public static Settings fromEnv() {
        return from(System.getenv());
    }

    public static Settings from(Map<String, String> env) {
        String model = env.get("NOTES_MODEL");
        if (model == null || model.isBlank()) {
            model = env.getOrDefault("REVIEW_MODEL", DEFAULT_MODEL);
        }
        return new Settings(
                env.getOrDefault("GITHUB_TOKEN", ""),
                env.getOrDefault("GITHUB_API_URL", "https://api.github.com"),
                env.getOrDefault("OLLAMA_URL", "http://localhost:11434"),
                model.strip(),
                intOf(env, "NOTES_CONTEXT_TOKENS", 32768),
                Boolean.parseBoolean(env.getOrDefault("NOTES_THINK", "true")),
                doubleOf(env, "NOTES_TEMPERATURE", 1.0),
                doubleOf(env, "NOTES_TOP_P", 0.95),
                intOf(env, "NOTES_TOP_K", 20),
                intOf(env, "NOTES_TIMEOUT_SECONDS", 900),
                Math.max(1, intOf(env, "NOTES_BATCH_SIZE", 25)),
                Math.max(100, intOf(env, "NOTES_MAX_BODY_CHARS", 1500)),
                Math.max(1, intOf(env, "NOTES_MAX_PRS", 300)),
                labels(env.getOrDefault("NOTES_SKIP_LABELS", DEFAULT_SKIP_LABELS)));
    }

    /** A copy with a different model, for the --model flag. */
    public Settings withModel(String newModel) {
        return new Settings(githubToken, githubApiUrl, ollamaUrl, newModel, contextTokens, think, temperature,
                topP, topK, requestTimeoutSec, batchSize, maxBodyChars, maxPrs, skipLabels);
    }

    private static Set<String> labels(String csv) {
        return Arrays.stream(csv.split(","))
                .map(s -> s.strip().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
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
