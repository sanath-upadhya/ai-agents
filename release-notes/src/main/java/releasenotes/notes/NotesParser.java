package releasenotes.notes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import releasenotes.github.MergedPr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Turns the model's answer into entries, and checks it against the PRs it was sent.
 *
 * <ul>
 *   <li>An entry for a PR that wasn't in the batch is dropped, so the model can't add a change
 *       that didn't happen.</li>
 *   <li>A PR the model left out, or wrote an empty line for, gets its own title instead, so no
 *       merged PR goes missing from the notes.</li>
 *   <li>A group that doesn't exist falls back to the program's guess.</li>
 *   <li>A PR that says it's breaking stays breaking. One the model calls breaking on its own
 *       goes on the "check by hand" list.</li>
 * </ul>
 *
 * Small models don't always answer with clean JSON: they may wrap it in ```json fences or add
 * a sentence before it. The parser reads the outermost {...}.
 */
public final class NotesParser {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_LINE = 300;

    private NotesParser() {
    }

    /**
     * @param checks where to add anything a person should look at before publishing
     */
    public static List<Entry> parseEntries(String answer, List<MergedPr> batch, List<String> checks) {
        Map<Integer, MergedPr> byNumber = new LinkedHashMap<>();
        batch.forEach(pr -> byNumber.put(pr.number(), pr));
        Map<Integer, Entry> written = new LinkedHashMap<>();

        Optional<JsonNode> root = readJson(answer);
        if (root.isEmpty()) {
            checks.add("The model's answer for PRs " + numbers(batch) + " wasn't readable JSON, so those lines are the PR titles.");
        } else {
            for (JsonNode e : root.get().path("entries")) {
                int number = e.path("pr").asInt(-1);
                MergedPr pr = byNumber.get(number);
                if (pr == null) {
                    checks.add("Dropped a line the model wrote for #" + number + ", which isn't one of the merged PRs.");
                    continue;
                }
                if (written.containsKey(number)) {
                    continue;
                }
                String text = clean(e.path("text").asText(""), number);
                if (text.isEmpty()) {
                    continue;
                }
                Group group = Group.fromModel(e.path("group").asText("")).orElse(GroupHint.guess(pr));
                boolean prSays = GroupHint.saysBreaking(pr);
                boolean modelSays = e.path("breaking").asBoolean(false);
                if (modelSays && !prSays) {
                    checks.add("The model marked #" + number + " as breaking, but the PR doesn't say so. Check it.");
                }
                written.put(number, new Entry(pr, group, text, prSays || modelSays, false));
            }
        }

        List<Entry> entries = new ArrayList<>();
        List<Integer> fromTitle = new ArrayList<>();
        for (MergedPr pr : batch) {
            Entry e = written.get(pr.number());
            if (e == null) {
                e = Entry.fromTitle(pr);
                fromTitle.add(pr.number());
            }
            entries.add(e);
        }
        if (!fromTitle.isEmpty() && root.isPresent()) {
            checks.add("The model wrote nothing usable for " + hashes(fromTitle) + ", so those lines are the PR titles.");
        }
        return entries;
    }

    /** The summary, or "" if the answer had none. */
    public static String parseSummary(String answer) {
        return readJson(answer)
                .map(r -> r.path("summary").asText("").strip().replaceAll("\\s+", " "))
                .orElse("");
    }

    /** One line, no bullet, no PR link at the end (the formatter adds its own), not too long. */
    static String clean(String text, int number) {
        String t = text.replaceAll("\\s+", " ").strip();
        t = t.replaceFirst("^[-*•]\\s*", "");
        t = t.replaceAll("\\s*\\(?\\[?#" + number + "\\]?(\\([^)]*\\))?\\)?\\.?$", "");
        t = t.strip();
        if (t.length() > MAX_LINE) {
            t = t.substring(0, MAX_LINE - 3).strip() + "...";
        }
        return GroupHint.capitalize(t);
    }

    private static Optional<JsonNode> readJson(String answer) {
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return Optional.empty();
        }
        try {
            return Optional.of(JSON.readTree(answer.substring(start, end + 1)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static String numbers(List<MergedPr> batch) {
        return hashes(batch.stream().map(MergedPr::number).toList());
    }

    private static String hashes(List<Integer> numbers) {
        return String.join(", ", numbers.stream().map(n -> "#" + n).toList());
    }
}
