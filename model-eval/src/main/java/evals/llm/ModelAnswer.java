package evals.llm;

/**
 * What a model sent back for one review.
 *
 * @param content      the answer: the JSON review
 * @param thinking     the reasoning before the answer, or "" if none
 * @param stats        tokens and timings
 * @param thinkingUsed false when the model doesn't support thinking and was asked again without it
 */
public record ModelAnswer(String content, String thinking, ModelStats stats, boolean thinkingUsed) {
}
