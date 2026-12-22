package reviewer.review;

import reviewer.github.PullRequest;

import java.util.List;
import java.util.Map;

/**
 * The finished review of a whole PR.
 *
 * @param thinking the model's reasoning for each piece it reviewed ("The whole PR",
 *                 "Part 1 of 3", "Overall summary"), in order; empty if it didn't think
 */
public record Review(
        PullRequest pr,
        String model,
        String summary,
        List<Finding> findings,
        int pieces,
        int reviewedLines,
        List<String> skippedFiles,
        List<String> problems,
        Map<String, String> thinking) {
}
