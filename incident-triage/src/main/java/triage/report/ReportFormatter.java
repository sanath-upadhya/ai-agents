package triage.report;

import triage.agent.Tools;

import java.time.Instant;
import java.util.List;

/** Writes a {@link Report} as Markdown, to print and to save. */
public final class ReportFormatter {

    private ReportFormatter() {
    }

    public static String markdown(Report r, String title, String model, Instant generatedAt) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Incident triage: ").append(title).append("\n\n");
        sb.append("_Written by incident-triage with `").append(model).append("` on ").append(Tools.time(generatedAt))
                .append(". It only read logs: nothing was changed on any server. The fix steps are suggestions for you to check and run._\n\n");

        sb.append("**Likely root cause** (confidence: ").append(r.confidence()).append("): ").append(r.rootCause()).append("\n\n");
        if (!r.summary().isBlank()) {
            sb.append("## What happened\n\n").append(r.summary()).append("\n\n");
        }

        sb.append("## Evidence\n\n");
        if (r.evidence().isEmpty()) {
            sb.append("No cited log line could be checked.\n\n");
        } else {
            sb.append("Each line below is quoted from the logs by its number, not copied from the model's answer.\n\n");
            for (Evidence e : r.evidence()) {
                sb.append("- **#").append(e.line().id()).append("** ").append(e.why().isBlank() ? "(no reason given)" : e.why());
                if (!e.seenByModel()) {
                    sb.append(" _(Check by hand: the model cited this line without having read it.)_");
                }
                sb.append("\n  ```\n  ").append(Tools.format(e.line()).replace("`", "'")).append("\n  ```\n");
            }
            sb.append("\n");
        }

        list(sb, "Timeline", r.timeline(), false);
        list(sb, "Suggested fix steps", r.fixSteps(), true);
        list(sb, "What to check next", r.nextChecks(), false);
        list(sb, "Notes from the program", r.notes(), false);
        return sb.toString();
    }

    private static void list(StringBuilder sb, String heading, List<String> items, boolean numbered) {
        if (items.isEmpty()) {
            return;
        }
        sb.append("## ").append(heading).append("\n\n");
        for (int i = 0; i < items.size(); i++) {
            sb.append(numbered ? (i + 1) + ". " : "- ").append(items.get(i)).append("\n");
        }
        sb.append("\n");
    }
}
