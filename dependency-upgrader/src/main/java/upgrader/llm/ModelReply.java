package upgrader.llm;

/**
 * What the model sent back.
 *
 * @param content  the final answer: for the upgrader, the JSON list of edits
 * @param thinking the reasoning the model did before answering, or "" if it gave none
 *                 (thinking turned off, or a model that doesn't think)
 */
public record ModelReply(String content, String thinking) {

    public boolean hasThinking() {
        return thinking != null && !thinking.isBlank();
    }
}
