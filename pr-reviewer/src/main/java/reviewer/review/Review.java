package reviewer.review;

import reviewer.github.PullRequest;

import java.util.List;

/** The finished review of a whole PR. */
public record Review(
        PullRequest pr,
        String model,
        String summary,
        List<Finding> findings,
        int pieces,
        int reviewedLines,
        List<String> skippedFiles,
        List<String> problems) {
}
