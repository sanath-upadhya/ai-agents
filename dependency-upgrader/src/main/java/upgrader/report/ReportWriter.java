package upgrader.report;

import upgrader.build.BuildResult;
import upgrader.fix.Edit;
import upgrader.fix.EditResult;
import upgrader.notes.ReleaseNotes;
import upgrader.pom.Coordinates;
import upgrader.pom.VersionSpot;

import java.time.Duration;
import java.util.List;

/**
 * Writes the upgrade report as Markdown. The same text is the PR description when you
 * use --open-pr, so it leads with what a reviewer needs: did it work, what changed, what
 * to check by hand.
 */
public final class ReportWriter {

    private static final int MAX_DIFF_CHARS = 30000;

    private ReportWriter() {
    }

    public record Input(Coordinates lib, String from, String to, UpgradeOutcome outcome, List<VersionSpot> spots,
                        String summary, List<String> checkByHand, ReleaseNotes notes, String stat, String diff,
                        String model, String warning) {
    }

    public static String write(Input in) {
        UpgradeOutcome o = in.outcome();
        StringBuilder out = new StringBuilder();
        out.append("# Upgrade ").append(in.lib()).append(" from ").append(in.from()).append(" to ").append(in.to())
                .append("\n\n");
        out.append("**Result: ").append(headline(o)).append("**\n\n");
        out.append(o.message()).append("\n\n");
        if (in.warning() != null) {
            out.append("> ").append(in.warning()).append("\n\n");
        }

        if (in.summary() != null && !in.summary().isBlank()) {
            out.append("## What changed\n\n").append(in.summary().strip()).append("\n\n");
        }

        if (in.spots() != null && !in.spots().isEmpty()) {
            out.append("## Version changed in\n\n");
            for (VersionSpot s : in.spots()) {
                out.append("- `").append(s.describe()).append("`: ").append(s.version()).append(" → ")
                        .append(in.to()).append('\n');
            }
            out.append('\n');
        }

        if (!in.checkByHand().isEmpty()) {
            out.append("## Check by hand\n\n");
            in.checkByHand().stream().distinct().forEach(c -> out.append("- ").append(c).append('\n'));
            out.append('\n');
        }

        if (!o.rounds().isEmpty()) {
            out.append("## How the agent got there\n\n");
            out.append("| Round | What the model changed | Build after | Model time |\n|---|---|---|---|\n");
            for (RoundRecord r : o.rounds()) {
                String changed = r.problem() != null ? "answer unusable: " + r.problem()
                        : r.applied().size() + " edit" + (r.applied().size() == 1 ? "" : "s")
                        + (r.rejected().isEmpty() ? "" : ", " + r.rejected().size() + " rejected");
                String after = r.after() == null ? "not rerun" : r.after().oneLine() + (r.undone() ? " (worse, undone)" : "");
                out.append("| ").append(r.number()).append(" | ").append(cell(changed)).append(" | ")
                        .append(cell(after)).append(" | ").append(duration(r.modelTime())).append(" |\n");
            }
            out.append('\n');
            for (RoundRecord r : o.rounds()) {
                out.append("### Round ").append(r.number()).append("\n\n");
                if (r.problem() != null) {
                    out.append("The model's answer couldn't be used: ").append(r.problem()).append(".\n\n");
                    continue;
                }
                if (!r.diagnosis().isBlank()) {
                    out.append("**Diagnosis:** ").append(r.diagnosis()).append("\n\n");
                }
                for (Edit e : r.applied()) {
                    out.append("- `").append(e.file()).append("`: ").append(e.why().isBlank() ? "(no reason given)" : e.why())
                            .append(r.undone() ? " *(undone)*" : "").append('\n');
                }
                for (EditResult.Rejected rej : r.rejected()) {
                    out.append("- Rejected, `").append(rej.edit().file()).append("`: ").append(rej.reason()).append('\n');
                }
                out.append('\n');
            }
        }

        BuildResult last = o.lastBuild();
        if (last != null && !last.passed()) {
            out.append("## Last build errors\n\n```\n").append(last.excerpt().strip()).append("\n```\n\n");
        }

        out.append("## Release notes\n\n");
        if (in.notes() == null || in.notes().isEmpty()) {
            out.append("None used").append(in.notes() != null && in.notes().problem() != null
                    ? " (" + in.notes().problem() + ")" : "").append(". The model worked from the build errors alone.\n\n");
        } else {
            out.append("From ").append(in.notes().source()).append(" (").append(in.notes().releases().size())
                    .append(in.notes().releases().size() == 1 ? " release" : " releases").append(").\n\n");
        }

        if (in.diff() != null && !in.diff().isBlank()) {
            out.append("## The full change\n\n");
            if (in.stat() != null && !in.stat().isBlank()) {
                out.append("```\n").append(in.stat().replaceAll("^\\n+", "").stripTrailing()).append("\n```\n\n");
            }
            String diff = in.diff().length() > MAX_DIFF_CHARS
                    ? in.diff().substring(0, MAX_DIFF_CHARS) + "\n... (cut short; the whole change is in upgrade.patch)\n"
                    : in.diff();
            out.append("<details><summary>Diff</summary>\n\n```diff\n").append(diff.strip()).append("\n```\n\n</details>\n\n");
        }
        out.append("---\nMade by [dependency-upgrader](https://github.com/sanath-upadhya/ai-agents/tree/main/dependency-upgrader)")
                .append(" with `").append(in.model()).append("` running locally through Ollama.\n");
        return out.toString();
    }

    static String headline(UpgradeOutcome o) {
        int rounds = o.rounds().size();
        return switch (o.status()) {
            case PASSED -> rounds == 0 ? "builds and tests pass, no code changes needed"
                    : "builds and tests pass after " + rounds + (rounds == 1 ? " fix round" : " fix rounds");
            case STILL_FAILING -> "still failing after " + rounds + (rounds == 1 ? " round" : " rounds");
            case STUCK -> "stopped: the same errors three builds in a row";
            case GAVE_UP -> "stopped: the model says this needs a person's decision";
            case ALREADY_UP_TO_DATE -> "nothing to do";
            case BASELINE_FAILED -> "stopped: the project didn't build before the upgrade";
            case VERSION_NOT_FOUND -> "stopped: Maven couldn't download the new version";
            case MODEL_FAILED -> "stopped: couldn't get answers from the model";
        };
    }

    private static String cell(String text) {
        return text.replace("|", "\\|").replace("\n", " ");
    }

    private static String duration(Duration d) {
        if (d == null) {
            return "";
        }
        long s = d.toSeconds();
        return s < 60 ? s + " s" : (s / 60) + " min " + (s % 60) + " s";
    }
}
