package evals.llm;

/**
 * Ollama's own measurements for one answer, plus the time we waited for it.
 *
 * @param promptTokens tokens the model read (the prompt and the diff)
 * @param outputTokens tokens the model wrote, thinking included
 * @param wallMillis   how long the request took from our side
 * @param loadMillis   time Ollama spent loading the model into memory before answering
 * @param evalMillis   time spent writing the output tokens
 */
public record ModelStats(long promptTokens, long outputTokens, long wallMillis, long loadMillis, long evalMillis) {

    /** Time for the review itself, without the one-off cost of loading the model. */
    public long reviewMillis() {
        return Math.max(0, wallMillis - loadMillis);
    }

    /** Writing speed, or 0 when Ollama didn't say. */
    public double outputTokensPerSecond() {
        return evalMillis <= 0 ? 0 : outputTokens * 1000.0 / evalMillis;
    }
}
