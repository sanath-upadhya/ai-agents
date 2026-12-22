package reviewer.github;

/** The parts of a pull request the reviewer cares about. */
public record PullRequest(
        String repo,
        int number,
        String title,
        String body,
        String author,
        String baseBranch,
        String headBranch,
        String url) {
}
