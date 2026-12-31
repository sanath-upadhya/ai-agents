package docsync.llm;

/**
 * What the model answered.
 *
 * @param content  the answer itself (the JSON with the verdict and edits)
 * @param thinking the reasoning it did first, or "" if none
 * @param promptTokens tokens Ollama reported for the prompt (0 when unreported)
 * @param completionTokens tokens Ollama reported for the reply (0 when unreported)
 */
public record ModelReply(String content, String thinking, long promptTokens, long completionTokens) {

    public ModelReply {
        content = content == null ? "" : content;
        thinking = thinking == null ? "" : thinking;
    }

    public ModelReply(String content, String thinking) {
        this(content, thinking, 0, 0);
    }

    /** Real token usage when the model reported it; 0 means unreported, not free. */
    public long totalTokens() {
        return promptTokens + completionTokens;
    }
}
