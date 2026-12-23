package evals.score;

/**
 * A finding that hit a planted issue.
 *
 * @param findingIndex position of the finding in the model's list, from 0
 * @param distance     lines between the finding and the issue (0 = inside the issue's lines)
 * @param named        true when the finding's wording also names the problem (uses one of its keywords)
 */
public record Match(String issueId, int findingIndex, int distance, boolean named) {
}
