package docsync.llm;

/**
 * What the model answered.
 *
 * @param content  the answer itself (the JSON with the verdict and edits)
 * @param thinking the reasoning it did first, or "" if none
 */
public record ModelReply(String content, String thinking) {

    public ModelReply {
        content = content == null ? "" : content;
        thinking = thinking == null ? "" : thinking;
    }
}
