package docsync.report;

import docsync.find.Candidate;
import docsync.find.ChangeAnalysis;
import docsync.fix.Outcome;

import java.util.List;

/** Writes report.md: what changed, what's out of date, what was fixed, what needs a person. */
public final class ReportWriter {

    /** Everything the report needs. */
    public record Run(String repoName, String compared, int filesChanged, String model, ChangeAnalysis analysis,
                      List<Outcome> outcomes, List<Candidate> skipped, boolean applied, boolean patchWritten,
                      long seconds) {
    }

    private ReportWriter() {
    }

    public static String write(Run run) {
        List<Outcome> fixed = by(run, Outcome.Status.FIXED);
        List<Outcome> person = by(run, Outcome.Status.NEEDS_A_PERSON);
        List<Outcome> fine = by(run, Outcome.Status.UP_TO_DATE);
        List<Outcome> unchecked = by(run, Outcome.Status.NOT_CHECKED);

        StringBuilder sb = new StringBuilder();
        sb.append("## Docs sync for ").append(run.repoName()).append("\n\n");
        sb.append("**").append(headline(fixed.size(), person.size(), run.applied(), run.patchWritten())).append("**\n\n");
        sb.append("Compared ").append(run.compared()).append(" with the files as they are now: ")
                .append(run.filesChanged()).append(" file").append(run.filesChanged() == 1 ? "" : "s")
                .append(" changed. Checked ").append(run.outcomes().size()).append(" doc block")
                .append(run.outcomes().size() == 1 ? "" : "s").append(" with ").append(run.model())
                .append(" in ").append(run.seconds()).append(" s.\n\n");

        if (!person.isEmpty()) {
            sb.append("### Check these by hand\n\n");
            for (Outcome o : person) {
                sb.append("- **").append(o.candidate().where()).append("**: ").append(o.reason()).append('\n');
                for (String f : o.candidate().facts()) {
                    sb.append("  - Found by the program: ").append(f).append('\n');
                }
                for (String r : o.refused()) {
                    sb.append("  - Fix refused: ").append(r).append('\n');
                }
            }
            sb.append('\n');
        }

        if (!fixed.isEmpty()) {
            sb.append("### Fixed").append(run.applied() ? " (written to your files)" : " (in docs-sync.patch)").append("\n\n");
            for (Outcome o : fixed) {
                sb.append("#### ").append(o.candidate().where()).append("\n\n");
                sb.append(o.reason()).append("\n\n");
                for (String f : o.candidate().facts()) {
                    sb.append("- Found by the program: ").append(f).append('\n');
                }
                if (!o.candidate().facts().isEmpty()) {
                    sb.append('\n');
                }
                sb.append("```diff\n");
                sb.append(lineDiff(o.oldBlock(), o.newBlock()));
                sb.append("```\n\n");
                if (!o.refused().isEmpty()) {
                    sb.append("Refused along the way: ").append(String.join(" ", o.refused())).append("\n\n");
                }
            }
        }

        ChangeAnalysis a = run.analysis();
        sb.append("### What the change did, as the program sees it\n\n");
        if (a.gone().isEmpty() && a.added().isEmpty() && a.apiChanges().isEmpty()) {
            sb.append("No names removed, no flags or settings added, no signatures changed.\n\n");
        }
        if (!a.gone().isEmpty()) {
            sb.append("- Removed from all code: ");
            sb.append(String.join(", ", a.gone().stream().map(g -> "`" + g.name() + "` (" + g.what() + ")").toList()));
            sb.append('\n');
        }
        if (!a.added().isEmpty()) {
            sb.append("- Added: ");
            sb.append(String.join(", ", a.added().stream().map(x -> "`" + x.name() + "` (" + x.what() + ")").toList()));
            sb.append('\n');
        }
        for (ChangeAnalysis.MemberChange c : a.apiChanges()) {
            if (c.signatureChanged()) {
                sb.append("- Signature changed: `").append(c.before().signature()).append("` → `")
                        .append(c.after().signature()).append("` in ").append(c.path()).append('\n');
            } else {
                sb.append("- Definition changed: `").append(c.after().name()).append("` in ").append(c.path()).append('\n');
            }
        }
        sb.append('\n');

        if (!fine.isEmpty()) {
            sb.append("### Checked and still right\n\n");
            for (Outcome o : fine) {
                sb.append("- ").append(o.candidate().where()).append(": ").append(o.reason()).append('\n');
            }
            sb.append('\n');
        }
        if (!unchecked.isEmpty()) {
            sb.append("### Not checked\n\n");
            for (Outcome o : unchecked) {
                sb.append("- ").append(o.candidate().where()).append(": ").append(o.reason()).append('\n');
            }
            sb.append('\n');
        }
        if (!run.skipped().isEmpty()) {
            sb.append("### Skipped (over the limit of blocks per run)\n\n");
            for (Candidate c : run.skipped()) {
                sb.append("- ").append(c.where()).append('\n');
            }
            sb.append("\nRaise DOCS_SYNC_MAX_CANDIDATES or use --max to check them.\n\n");
        }
        return sb.toString();
    }

    public static String headline(int fixed, int person, boolean applied, boolean patch) {
        if (fixed == 0 && person == 0) {
            return "Nothing out of date found.";
        }
        StringBuilder sb = new StringBuilder();
        int total = fixed + person;
        sb.append(total).append(" doc block").append(total == 1 ? " is" : "s are").append(" out of date");
        if (fixed > 0) {
            sb.append(": ").append(fixed).append(" fixed");
            sb.append(applied ? " in your files" : patch ? " in docs-sync.patch" : "");
        }
        if (person > 0) {
            sb.append(fixed > 0 ? ", " : ": ").append(person).append(" for you to check by hand");
        }
        return sb.append('.').toString();
    }

    private static List<Outcome> by(Run run, Outcome.Status s) {
        return run.outcomes().stream().filter(o -> o.status() == s).toList();
    }

    /** The lines that differ between two versions of a block, as "-old" and "+new" lines (unified diff style). */
    static String lineDiff(String before, String after) {
        String[] a = before.split("\n", -1);
        String[] b = after.split("\n", -1);
        int[][] lcs = new int[a.length + 1][b.length + 1];
        for (int i = a.length - 1; i >= 0; i--) {
            for (int j = b.length - 1; j >= 0; j--) {
                lcs[i][j] = a[i].equals(b[j]) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int j = 0;
        while (i < a.length || j < b.length) {
            if (i < a.length && j < b.length && a[i].equals(b[j])) {
                i++;
                j++;
            } else if (i < a.length && (j == b.length || lcs[i + 1][j] >= lcs[i][j + 1])) {
                sb.append("-").append(a[i++]).append('\n');
            } else {
                sb.append("+").append(b[j++]).append('\n');
            }
        }
        return sb.toString();
    }

    /** thinking.md: the model's reasoning for each block. */
    public static String thinking(List<Outcome> outcomes) {
        StringBuilder sb = new StringBuilder("## The model's thinking, block by block\n\n");
        for (Outcome o : outcomes) {
            sb.append("### ").append(o.candidate().where()).append("\n\n");
            sb.append(o.thinking().isBlank() ? "(no thinking recorded)" : o.thinking().strip()).append("\n\n");
        }
        return sb.toString();
    }
}
