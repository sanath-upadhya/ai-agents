package research.model;

import java.util.List;

/**
 * What one search agent came back with.
 *
 * @param question     the question it worked on
 * @param sourcesRead  the pages it was shown
 * @param problems     searches or pages that failed, in plain words
 * @param facts        facts that passed the program's checks
 * @param dropped      facts that didn't, with the reason
 * @param thinking     the model's reasoning, or ""
 * @param error        why the agent failed as a whole, or null
 * @param modelMillis  time spent waiting for the model
 */
public record QuestionResult(
        ResearchQuestion question,
        List<Source> sourcesRead,
        List<String> problems,
        List<Fact> facts,
        List<DroppedFact> dropped,
        String thinking,
        String error,
        long modelMillis) {
}
