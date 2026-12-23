package research.report;

import research.model.DroppedBullet;
import research.model.DroppedFact;
import research.model.Fact;
import research.model.NoteBullet;
import research.model.NoteSection;
import research.model.QuestionResult;
import research.model.Research;
import research.model.ResearchQuestion;
import research.model.Source;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The research log: everything behind the notes, so you can see what each agent did and
 * check the program's decisions. The questions and searches, every page read, every fact kept
 * (with the exact words from its page), every fact or line thrown away (with the reason), and
 * each agent's thinking.
 */
public final class ResearchLog {

    private ResearchLog() {
    }

    public static String format(Research r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Research log: ").append(NotesFormatter.clean(r.company())).append("\n\n");
        sb.append(r.date()).append(", model ").append(r.model()).append(", search ").append(r.searchTool()).append("\n\n");

        sb.append("## Plan\n\n");
        if (r.plan().fallbackReason() != null) {
            sb.append("Built-in questions used: ").append(r.plan().fallbackReason()).append("\n\n");
        }
        for (ResearchQuestion q : r.plan().questions()) {
            sb.append(q.number()).append(". **").append(NotesFormatter.clean(q.topic())).append("**: ")
                    .append(NotesFormatter.clean(q.question())).append("\n   Searches: ");
            sb.append(String.join(", ", q.queries().stream().map(x -> "`" + x.replace("`", "'") + "`").toList())).append('\n');
        }
        sb.append('\n');
        thinking(sb, "Planner", r.plan().thinking());

        for (QuestionResult q : r.results()) {
            sb.append("## Search agent ").append(q.question().number()).append(": ")
                    .append(NotesFormatter.clean(q.question().topic())).append("\n\n");
            if (q.error() != null) {
                sb.append("Failed: ").append(q.error()).append("\n\n");
            }
            sb.append("Pages read:\n\n");
            if (q.sourcesRead().isEmpty()) {
                sb.append("- (none)\n");
            }
            for (int i = 0; i < q.sourcesRead().size(); i++) {
                Source s = q.sourcesRead().get(i);
                sb.append("- S").append(i + 1).append(": ").append(s.url())
                        .append(s.fromSnippet() ? " (search snippet only)" : "").append('\n');
            }
            for (String p : q.problems()) {
                sb.append("- Problem: ").append(p).append('\n');
            }
            sb.append("\nKept (").append(q.facts().size()).append("):\n\n");
            for (Fact f : q.facts()) {
                sb.append("- ").append(oneLine(f.text())).append("\n  > \"").append(oneLine(f.quote())).append("\"  \n  ")
                        .append(f.source().url()).append('\n');
            }
            if (!q.dropped().isEmpty()) {
                sb.append("\nDropped (").append(q.dropped().size()).append("):\n\n");
                for (DroppedFact d : q.dropped()) {
                    sb.append("- ").append(oneLine(d.text())).append(" (source ").append(oneLine(d.source()))
                            .append("): ").append(d.reason()).append('\n');
                }
            }
            sb.append('\n');
            thinking(sb, "Search agent " + q.question().number(), q.thinking());
        }

        sb.append("## Writer\n\n");
        if (r.notes().fallbackReason() != null) {
            sb.append("Notes not used: ").append(r.notes().fallbackReason()).append("\n\n");
        }
        List<DroppedBullet> dropped = r.notes().droppedBullets();
        sb.append("Lines removed by the program (").append(dropped.size()).append("):\n\n");
        for (DroppedBullet d : dropped) {
            sb.append("- ").append(oneLine(d.text())).append(": ").append(d.reason()).append('\n');
        }
        List<Integer> unused = unusedFacts(r);
        sb.append("\nChecked facts the notes don't use (").append(unused.size()).append("):\n\n");
        for (int id : unused) {
            Fact f = r.facts().get(id - 1);
            sb.append("- F").append(id).append(": ").append(oneLine(f.text())).append(" (").append(f.source().url()).append(")\n");
        }
        sb.append('\n');
        thinking(sb, "Writer", r.notes().thinking());
        return sb.toString();
    }

    static List<Integer> unusedFacts(Research r) {
        Set<Integer> used = new HashSet<>();
        if (r.notes().summary() != null) {
            used.addAll(r.notes().summary().factIds());
        }
        for (NoteSection s : r.notes().sections()) {
            for (NoteBullet b : s.bullets()) {
                used.addAll(b.factIds());
            }
        }
        for (NoteBullet b : r.notes().questionsToAsk()) {
            used.addAll(b.factIds());
        }
        return java.util.stream.IntStream.rangeClosed(1, r.facts().size()).filter(i -> !used.contains(i)).boxed().toList();
    }

    private static void thinking(StringBuilder sb, String who, String thinking) {
        if (thinking != null && !thinking.isBlank()) {
            sb.append("<details><summary>").append(who).append("'s thinking</summary>\n\n```text\n")
                    .append(thinking.replace("```", "'''")).append("\n```\n\n</details>\n\n");
        }
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }
}
