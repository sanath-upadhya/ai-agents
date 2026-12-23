package releasenotes;

import releasenotes.github.MergedPr;

import java.time.Instant;
import java.util.List;

/** Builds PRs for tests. */
final class Prs {

    private Prs() {
    }

    static MergedPr pr(int number, String title) {
        return pr(number, title, "", List.of());
    }

    static MergedPr pr(int number, String title, String body, List<String> labels) {
        return new MergedPr(number, title, body, "sanath-upadhya", labels, Instant.parse("2026-12-20T10:00:00Z"),
                "sha" + number, "https://github.com/me/app/pull/" + number, List.of());
    }

    static MergedPr byBot(int number, String title) {
        return new MergedPr(number, title, "", "dependabot[bot]", List.of("dependencies"),
                Instant.parse("2026-12-20T10:00:00Z"), "sha" + number, "https://github.com/me/app/pull/" + number, List.of());
    }
}
