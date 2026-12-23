package evals.score;

import evals.llm.ModelSettings;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Everything one eval run produced.
 *
 * @param skippedModels model name to why it was skipped (for example, not installed)
 */
public record EvalResults(Instant started, Instant finished, ModelSettings settings, int runsPerCase,
                          int tolerance, List<String> caseIds, List<ModelSummary> summaries,
                          List<ReviewRun> reviews, Map<String, String> skippedModels) {
}
