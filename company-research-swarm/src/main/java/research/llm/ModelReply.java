package research.llm;

/**
 * What the model sent back.
 *
 * @param content  the final answer: the JSON the agent was asked for
 * @param thinking the reasoning the model did before answering, or "" if it gave none
 *                 (thinking turned off, or a model that doesn't think)
 */
public record ModelReply(String content, String thinking, long promptTokens, long completionTokens) {

    /** Reply without token counts (fakes, older callers): tokens are 0, never estimated. */
    public ModelReply(String content, String thinking) {
        this(content, thinking, 0, 0);
    }

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    public ModelReply withTokens(long prompt, long completion) {
        return new ModelReply(content, thinking, prompt, completion);
    }

    public boolean hasThinking() {
        return thinking != null && !thinking.isBlank();
    }
}
