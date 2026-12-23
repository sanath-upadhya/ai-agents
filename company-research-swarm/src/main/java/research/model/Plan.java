package research.model;

import java.util.List;

/**
 * The planner's split of the research.
 *
 * @param questions      the questions, in order
 * @param fallbackReason null if the planner made them, otherwise why the built-in list was used
 * @param thinking       the model's reasoning, or ""
 * @param modelMillis    time spent waiting for the model
 */
public record Plan(List<ResearchQuestion> questions, String fallbackReason, String thinking, long modelMillis) {
}
