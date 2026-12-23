package releasenotes.github;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Finds the PRs that belong in the notes: merged into the branch since the last tag.
 *
 * <ol>
 *   <li>Pick the tag: --since, or the highest version among the repo's tags (see {@link TagPicker}).</li>
 *   <li>Ask GitHub's compare which commits the branch has that the tag doesn't.</li>
 *   <li>List PRs merged into the branch since about then, and keep the ones whose merge
 *       commit is in that list. Dates alone aren't exact (a PR merged a second after the tag
 *       was made can still be in the tag), so the commit list decides.</li>
 *   <li>Leave out PRs with a skip label, and read which folders each one changed.</li>
 * </ol>
 */
public final class PrCollector {

    /** Committer dates and merge times can be a little apart, so the date cutoff is generous. */
    private static final Duration SLACK = Duration.ofDays(1);

    private final GitHubClient github;
    private final Consumer<String> progress;

    public PrCollector(GitHubClient github, Consumer<String> progress) {
        this.github = github;
        this.progress = progress;
    }

    /**
     * What to write notes for.
     *
     * @param repo      owner/name
     * @param fromTag   the last release's tag, or null when the repo has none (first release)
     * @param base      the branch the PRs were merged into
     * @param repoUrl   the repo's web address
     * @param prs       the PRs, oldest merge first
     * @param warnings  anything a person should know about how the list was made
     */
    public record Range(String repo, String fromTag, String base, String repoUrl, List<MergedPr> prs,
                        List<String> warnings) {
    }

    public Range collect(String repo, String sinceTag, String baseBranch, Set<String> skipLabels, int maxPrs)
            throws IOException, InterruptedException {
        GitHubClient.RepoInfo info = github.getRepo(repo);
        String base = baseBranch != null ? baseBranch : info.defaultBranch();
        List<String> warnings = new ArrayList<>();

        String tag = sinceTag;
        if (tag == null) {
            tag = TagPicker.lastRelease(github.getTags(repo)).orElse(null);
        }

        List<MergedPr> prs;
        if (tag == null) {
            progress.accept("No tags yet, so these notes cover every PR merged into " + base + ".");
            prs = github.getMergedPullRequests(repo, base, null);
        } else {
            progress.accept("Writing notes for " + base + " since " + tag + ".");
            Instant tagDate = github.getCommitDate(repo, tag);
            GitHubClient.Comparison comparison = github.compare(repo, tag, base);
            Instant from = comparison.mergeBaseDate() != null && comparison.mergeBaseDate().isBefore(tagDate)
                    ? comparison.mergeBaseDate() : tagDate;
            List<MergedPr> candidates = github.getMergedPullRequests(repo, base, from.minus(SLACK));
            prs = new ArrayList<>();
            if (comparison.complete()) {
                for (MergedPr pr : candidates) {
                    if (comparison.commitShas().contains(pr.mergeCommitSha())) {
                        prs.add(pr);
                    }
                }
            } else {
                warnings.add("The branch has " + comparison.totalCommits() + " commits since " + tag
                        + ", more than GitHub lists in one compare, so PRs were chosen by merge date alone.");
                for (MergedPr pr : candidates) {
                    if (pr.mergedAt().isAfter(tagDate)) {
                        prs.add(pr);
                    }
                }
            }
        }

        List<MergedPr> kept = new ArrayList<>();
        for (MergedPr pr : prs) {
            if (pr.labels().stream().map(l -> l.toLowerCase(Locale.ROOT)).anyMatch(skipLabels::contains)) {
                progress.accept("  Leaving out #" + pr.number() + ": it has a skip label.");
            } else {
                kept.add(pr);
            }
        }
        kept.sort(Comparator.comparing(MergedPr::mergedAt));
        if (kept.size() > maxPrs) {
            warnings.add("Only the newest " + maxPrs + " of " + kept.size()
                    + " PRs are written up (NOTES_MAX_PRS). Pass --since with a newer tag, or raise the limit.");
            kept = new ArrayList<>(kept.subList(kept.size() - maxPrs, kept.size()));
        }

        List<MergedPr> withAreas = new ArrayList<>();
        for (MergedPr pr : kept) {
            withAreas.add(pr.withAreas(areasOf(github.getChangedPaths(repo, pr.number()))));
        }
        return new Range(repo, tag, base, info.htmlUrl(), withAreas, warnings);
    }

    /** "pr-reviewer/src/Foo.java" becomes "pr-reviewer/"; a file at the top stays as it is. */
    static List<String> areasOf(List<String> paths) {
        Set<String> areas = new LinkedHashSet<>();
        for (String p : paths) {
            int slash = p.indexOf('/');
            areas.add(slash < 0 ? p : p.substring(0, slash + 1));
        }
        return List.copyOf(areas);
    }
}
