package releasenotes.github;

import java.time.Instant;
import java.util.List;

/**
 * One merged pull request, with what the notes need from it.
 *
 * @param number         the PR number
 * @param title          the PR's title
 * @param body           the PR's description ("" if it has none)
 * @param author         the login of whoever opened it
 * @param labels         its labels, as written on GitHub
 * @param mergedAt       when it was merged
 * @param mergeCommitSha the commit the merge put on the branch
 * @param url            its web address
 * @param areas          the top-level folders (or root files) it changed, filled in later
 */
public record MergedPr(
        int number,
        String title,
        String body,
        String author,
        List<String> labels,
        Instant mergedAt,
        String mergeCommitSha,
        String url,
        List<String> areas) {

    public MergedPr withAreas(List<String> newAreas) {
        return new MergedPr(number, title, body, author, labels, mergedAt, mergeCommitSha, url, List.copyOf(newAreas));
    }

    public boolean byBot() {
        return author.endsWith("[bot]");
    }
}
