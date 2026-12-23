package swarm.review;

import swarm.agents.Specialist;

import java.util.List;
import java.util.stream.Collectors;

/** Writes the swarm's review as Markdown: readable in the terminal, and ready to post on GitHub. */
public final class SwarmFormatter {

    private SwarmFormatter() {
    }

    public static String markdown(SwarmReview r) {
        StringBuilder m = new StringBuilder();
        m.append("## Swarm review of PR #").append(r.pr().number()).append(": ").append(r.pr().title()).append("\n\n");
        m.append("**Verdict: ").append(r.verdict().label()).append("** ")
                .append(r.leadDecided() ? "(the lead agent's call)" : "(set by code from the worst severity found)")
                .append("\n\n");
        m.append("### Summary\n\n").append(r.summary()).append("\n\n");

        m.append("### Findings\n\n");
        if (r.findings().isEmpty()) {
            m.append("None found.\n\n");
        }
        for (String severity : List.of("high", "medium", "low")) {
            List<MergedFinding> group = r.findings().stream().filter(f -> f.severity().equals(severity)).toList();
            if (group.isEmpty()) {
                continue;
            }
            m.append("#### ").append(Character.toUpperCase(severity.charAt(0))).append(severity.substring(1))
                    .append("\n\n");
            group.forEach(f -> finding(m, f));
            m.append('\n');
        }

        if (!r.dropped().isEmpty()) {
            m.append("<details>\n<summary>Dropped by the lead agent (").append(r.dropped().size())
                    .append(")</summary>\n\n");
            for (DroppedFinding d : r.dropped()) {
                Finding f = d.finding();
                m.append("- [").append(f.agent().key()).append(", ").append(f.severity()).append("] ")
                        .append(f.title()).append(", `").append(f.location()).append("`: ")
                        .append(d.reason()).append('\n');
            }
            m.append("\n</details>\n\n");
        }

        m.append("### How the swarm worked\n\n");
        m.append("| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |\n");
        m.append("|---|---|---|---|---|---|\n");
        for (AgentStats s : r.stats()) {
            m.append("| ").append(s.agent().displayName());
            if (s.failed() > 0) {
                m.append(" (").append(s.failed()).append(s.failed() == 1 ? " piece failed)" : " pieces failed)");
            }
            m.append(" | ").append(s.raised()).append(" | ").append(s.kept()).append(" | ").append(s.mergedAway())
                    .append(" | ").append(s.dropped()).append(" | ").append(time(s.seconds())).append(" |\n");
        }
        m.append('\n');
        r.notes().forEach(n -> m.append("- ").append(n).append('\n'));
        if (!r.notes().isEmpty()) {
            m.append('\n');
        }

        if (!r.skippedFiles().isEmpty()) {
            m.append("### Not reviewed\n\n");
            r.skippedFiles().forEach(s -> m.append("- ").append(s).append('\n'));
            m.append('\n');
        }
        if (!r.problems().isEmpty()) {
            m.append("### Problems while reviewing\n\n");
            r.problems().forEach(p -> m.append("- ").append(p.replace("\n", "\n  ")).append('\n'));
            m.append('\n');
        }

        m.append("---\n_Reviewed locally by ").append(r.agents().size())
                .append(r.agents().size() == 1 ? " specialist agent" : " specialist agents");
        if (r.leadModel() != null) {
            m.append(" and a lead agent");
        }
        m.append(" on ").append(r.specialistModel());
        if (r.leadModel() != null && !r.leadModel().equals(r.specialistModel())) {
            m.append(" (lead: ").append(r.leadModel()).append(')');
        }
        m.append(" (").append(r.reviewedLines()).append(" changed lines, ").append(r.pieces())
                .append(r.pieces() == 1 ? " piece, " : " pieces, ").append(r.requests())
                .append(" specialist requests). Small models can miss things and get things wrong; treat this as a second pair of eyes._\n");
        return m.toString();
    }

    /** Every agent's thinking in one Markdown file, or null when there is none. */
    public static String thinkingMarkdown(SwarmReview r) {
        if (r.thinking().isEmpty()) {
            return null;
        }
        StringBuilder m = new StringBuilder();
        m.append("# Agent thinking for PR #").append(r.pr().number()).append(": ").append(r.pr().title()).append("\n\n");
        m.append("What each agent reasoned through before answering. It's a working draft, ")
                .append("so it can include ideas the agent later dropped.\n\n");
        r.thinking().forEach((label, text) -> m.append("## ").append(label).append("\n\n").append(text.strip()).append("\n\n"));
        return m.toString();
    }

    private static void finding(StringBuilder m, MergedFinding f) {
        m.append("- **").append(f.title()).append("**, `").append(f.location()).append('`');
        if (f.line() != null && !f.lineChecked()) {
            m.append(" (that line isn't in the diff, so check where it means)");
        }
        m.append(", found by ").append(f.foundBy().stream().map(Specialist::key).collect(Collectors.joining(", ")));
        m.append("\n  ").append(f.detail().replace("\n", "\n  ")).append('\n');
        if (!f.alsoAt().isEmpty()) {
            m.append("  Also reported at: ")
                    .append(f.alsoAt().stream().map(a -> "`" + a + "`").collect(Collectors.joining(", ")))
                    .append('\n');
        }
    }

    private static String time(double seconds) {
        if (seconds < 60) {
            return String.format("%.0f s", seconds);
        }
        return String.format("%d min %02d s", (long) seconds / 60, (long) seconds % 60);
    }
}
