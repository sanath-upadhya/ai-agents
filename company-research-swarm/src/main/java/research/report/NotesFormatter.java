package research.report;

import research.model.Fact;
import research.model.NoteBullet;
import research.model.NoteSection;
import research.model.Notes;
import research.model.QuestionResult;
import research.model.Research;
import research.model.Source;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes the notes as Markdown. Every line ends with links to the pages its facts came from,
 * numbered in the order they first appear, and the full list of sources is at the bottom.
 * The links are worked out here from the facts, never taken from the writer's text.
 */
public final class NotesFormatter {

    private NotesFormatter() {
    }

    public static String format(Research r) {
        Notes notes = r.notes();
        Map<String, Integer> sourceNumbers = new LinkedHashMap<>();
        Map<String, Source> sources = new LinkedHashMap<>();

        StringBuilder body = new StringBuilder();
        if (notes.summary() != null) {
            body.append("## In short\n\n").append(line(notes.summary(), r.facts(), sourceNumbers, sources)).append("\n\n");
        }
        if (notes.fallbackReason() != null && !notes.sections().isEmpty()) {
            body.append("> The writer agent's notes couldn't be used (").append(notes.fallbackReason())
                    .append("), so these are the checked facts as the search agents found them.\n\n");
        }
        for (NoteSection section : notes.sections()) {
            body.append("## ").append(clean(section.title())).append("\n\n");
            for (NoteBullet b : section.bullets()) {
                body.append("- ").append(line(b, r.facts(), sourceNumbers, sources)).append('\n');
            }
            body.append('\n');
        }
        if (!notes.questionsToAsk().isEmpty()) {
            body.append("## Questions you could ask\n\n");
            for (NoteBullet b : notes.questionsToAsk()) {
                body.append("- ").append(line(b, r.facts(), sourceNumbers, sources)).append('\n');
            }
            body.append('\n');
        }

        List<String> gaps = gaps(r);
        if (!gaps.isEmpty()) {
            body.append("## Not found\n\nThe search agents found no checked facts for these, so the notes say nothing about them:\n\n");
            for (String g : gaps) {
                body.append("- ").append(g).append('\n');
            }
            body.append('\n');
        }

        if (!sources.isEmpty()) {
            body.append("## Sources\n\n");
            for (Map.Entry<String, Integer> e : sourceNumbers.entrySet()) {
                Source s = sources.get(e.getKey());
                body.append(e.getValue()).append(". [").append(clean(s.title())).append("](").append(s.url()).append(") (")
                        .append(domain(s.url())).append(")");
                if (s.fromSnippet()) {
                    body.append(", search snippet only: the page itself couldn't be read");
                }
                body.append('\n');
            }
            body.append('\n');
        }

        body.append("## How the swarm worked\n\n").append(swarmTable(r));

        StringBuilder out = new StringBuilder();
        out.append("# Interview prep: ").append(clean(r.company())).append("\n\n");
        List<String> meta = new ArrayList<>();
        if (r.role() != null && !r.role().isBlank()) {
            meta.add("Role: " + clean(r.role()));
        }
        meta.add("Researched " + r.date() + " with " + r.model() + " and " + r.searchTool() + " search");
        meta.add(r.facts().size() + " checked facts from " + distinctSources(r.facts()) + " pages");
        out.append(String.join(". ", meta)).append(".\n\n");
        out.append("> Written by AI agents from web pages. Every line links to the pages behind it; open them before you quote a number in an interview.\n\n");
        out.append(body);
        return out.toString();
    }

    /** A line of the notes with its source links, e.g. "Sells payroll software. [[1]](url) [[2]](url)". */
    private static String line(NoteBullet b, List<Fact> facts, Map<String, Integer> numbers, Map<String, Source> sources) {
        Set<Integer> cited = new LinkedHashSet<>();
        for (int id : b.factIds()) {
            Source s = facts.get(id - 1).source();
            Integer n = numbers.get(s.url());
            if (n == null) {
                n = numbers.size() + 1;
                numbers.put(s.url(), n);
                sources.put(s.url(), s);
            }
            cited.add(n);
        }
        StringBuilder sb = new StringBuilder(oneLine(b.text()));
        for (int n : cited) {
            String url = null;
            for (Map.Entry<String, Integer> e : numbers.entrySet()) {
                if (e.getValue() == n) {
                    url = e.getKey();
                }
            }
            sb.append(" [[").append(n).append("]](").append(url).append(')');
        }
        return sb.toString();
    }

    /** Questions that ended with no facts in the notes, and why. */
    static List<String> gaps(Research r) {
        Set<Object> answered = new LinkedHashSet<>();
        for (Fact f : r.facts()) {
            answered.add(f.question());
        }
        List<String> out = new ArrayList<>();
        for (QuestionResult q : r.results()) {
            if (answered.contains(q.question())) {
                continue;
            }
            String why = q.error() != null ? q.error()
                    : q.dropped().isEmpty() ? "the pages read didn't answer it"
                    : "every fact offered failed the checks";
            out.add(clean(q.question().topic()) + ": " + clean(q.question().question()) + " (" + why + ")");
        }
        return out;
    }

    private static String swarmTable(Research r) {
        StringBuilder sb = new StringBuilder("| Agent | Job | Pages read | Kept | Dropped | Model time |\n|---|---|---|---|---|---|\n");
        sb.append("| Planner | ").append(r.plan().questions().size()).append(" questions")
                .append(r.plan().fallbackReason() == null ? "" : " (built-in list: " + clean(r.plan().fallbackReason()) + ")")
                .append(" | - | - | - | ").append(duration(r.plan().modelMillis())).append(" |\n");
        for (QuestionResult q : r.results()) {
            sb.append("| Search agent ").append(q.question().number()).append(" | ").append(clean(q.question().topic()))
                    .append(q.error() == null ? "" : " (" + clean(q.error()) + ")")
                    .append(" | ").append(q.sourcesRead().size())
                    .append(" | ").append(q.facts().size()).append(" facts")
                    .append(" | ").append(q.dropped().size())
                    .append(" | ").append(duration(q.modelMillis())).append(" |\n");
        }
        Notes n = r.notes();
        int lines = (n.summary() == null ? 0 : 1) + n.questionsToAsk().size()
                + n.sections().stream().mapToInt(s -> s.bullets().size()).sum();
        String writerJob = n.fallbackReason() == null ? "Notes"
                : n.sections().isEmpty() ? "Notes (not written: " + clean(n.fallbackReason()) + ")"
                : "Notes (facts listed as found: " + clean(n.fallbackReason()) + ")";
        sb.append("| Writer | ").append(writerJob)
                .append(" | - | ").append(n.fallbackReason() == null ? lines + " lines" : "-")
                .append(" | ").append(n.droppedBullets().size())
                .append(" | ").append(duration(n.modelMillis())).append(" |\n");
        return sb.toString();
    }

    static String duration(long millis) {
        long s = Math.round(millis / 1000.0);
        return s < 60 ? s + " s" : (s / 60) + " min " + (s % 60) + " s";
    }

    static String domain(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? url : host.replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    private static int distinctSources(List<Fact> facts) {
        return (int) facts.stream().map(f -> f.source().url()).distinct().count();
    }

    /** Text from web pages or models, made safe to drop into a Markdown line or table. */
    static String clean(String s) {
        return oneLine(s).replace("|", "/").replace("[", "(").replace("]", ")");
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }
}
