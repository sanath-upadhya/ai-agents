package evals.score;

import evals.llm.ModelStats;
import evals.review.ParsedReview;

/**
 * One model reviewing one case once.
 *
 * @param error   why the review failed (timeout, Ollama error), or null
 * @param stats   tokens and timings, or null when the request failed
 */
public record ReviewRun(String model, String caseId, int run, ParsedReview review, CaseScore score,
                        ModelStats stats, boolean thinkingUsed, String error) {

    /** True when the request failed or the answer couldn't be read. */
    public boolean failed() {
        return error != null || !review.parsed();
    }
}
