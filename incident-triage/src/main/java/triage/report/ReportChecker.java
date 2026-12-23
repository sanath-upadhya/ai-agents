package triage.report;

import com.fasterxml.jackson.databind.JsonNode;
import triage.logs.LogLine;
import triage.logs.LogStore;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Turns the model's submit_report call into a {@link Report}, and checks it.
 *
 * A model can write a confident report around a log line that doesn't exist. So the program
 * never takes the model's word for what a line says: it looks each cited line number up in the
 * loaded logs and quotes the real line. A number that doesn't exist is dropped and noted.
 * A real line the model was never shown is kept but marked "check by hand". With no line left
 * to stand on, confidence is lowered to low.
 */
public final class ReportChecker {

    private ReportChecker() {
    }

    public static Report check(JsonNode args, LogStore store, Set<Integer> seen, List<String> notes) {
        List<String> allNotes = new ArrayList<>(notes);
        List<Evidence> evidence = new ArrayList<>();
        Set<Integer> used = new LinkedHashSet<>();
        for (JsonNode item : args.path("evidence")) {
            int id = lineNumber(item.path("line"));
            String why = item.path("why").asText("").strip();
            if (id <= 0) {
                allNotes.add("Dropped a citation with no usable line number" + (why.isEmpty() ? "." : ": \"" + why + "\"."));
                continue;
            }
            Optional<LogLine> line = store.byId(id);
            if (line.isEmpty()) {
                allNotes.add("Dropped a citation of line #" + id + ", which doesn't exist in the loaded logs.");
                continue;
            }
            if (used.add(id)) {
                evidence.add(new Evidence(line.get(), why, seen.contains(id)));
            }
        }

        String confidence = args.path("confidence").asText("low").toLowerCase(Locale.ROOT).strip();
        if (!List.of("high", "medium", "low").contains(confidence)) {
            confidence = "low";
        }
        if (evidence.isEmpty() && !confidence.equals("low")) {
            allNotes.add("Confidence lowered to low: none of the cited lines could be found in the logs.");
            confidence = "low";
        }

        String summary = args.path("summary").asText("").strip();
        String rootCause = args.path("root_cause").asText("").strip();
        boolean complete = !rootCause.isEmpty();
        if (!complete) {
            allNotes.add("The model didn't name a root cause.");
        }
        return new Report(summary, rootCause.isEmpty() ? "Not determined." : rootCause, confidence, evidence,
                strings(args.path("timeline")), strings(args.path("fix_steps")), strings(args.path("next_checks")),
                allNotes, complete);
    }

    /** When the model never called submit_report: keep whatever it wrote, clearly marked as unfinished. */
    public static Report unfinished(String lastText, List<String> notes) {
        List<String> allNotes = new ArrayList<>(notes);
        allNotes.add("The model didn't hand in a structured report, so this shows its last message as written, unchecked.");
        String text = lastText == null || lastText.isBlank() ? "(The model wrote nothing.)" : lastText.strip();
        return new Report(text, "Not determined.", "low", List.of(), List.of(), List.of(), List.of(), allNotes, false);
    }

    private static int lineNumber(JsonNode v) {
        if (v.isNumber()) {
            return v.asInt();
        }
        if (v.isTextual()) {
            try {
                return Integer.parseInt(v.asText().trim().replaceFirst("^#", ""));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        if (array.isTextual() && !array.asText().isBlank()) {
            out.add(array.asText().strip());
            return out;
        }
        for (JsonNode n : array) {
            String s = n.isTextual() ? n.asText() : n.toString();
            if (!s.isBlank()) {
                out.add(s.strip());
            }
        }
        return out;
    }
}
