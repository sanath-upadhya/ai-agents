package evals.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import evals.cases.BenchmarkCase;
import evals.cases.CaseFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads a model's JSON review, with the same forgiving rules as pr-reviewer's parser: it
 * finds the outermost {...} even inside ```json fences, and matches a shortened path such as
 * "OrderService.java" to the one file in the PR that ends with it.
 *
 * One difference: pr-reviewer drops findings on files that aren't in the PR. Here they are
 * kept, with the file name as given, so they count as false alarms. A model that invents
 * files should score worse for it.
 */
public final class ReviewParser {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ReviewParser() {
    }

    public static ParsedReview parse(String answer, BenchmarkCase c) {
        if (answer == null) {
            return ParsedReview.unreadable();
        }
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return ParsedReview.unreadable();
        }
        JsonNode root;
        try {
            root = JSON.readTree(answer.substring(start, end + 1));
        } catch (Exception e) {
            return ParsedReview.unreadable();
        }
        if (!root.isObject()) {
            return ParsedReview.unreadable();
        }

        Map<String, CaseFile> files = c.files().stream()
                .collect(Collectors.toMap(CaseFile::filename, Function.identity()));
        List<Finding> findings = new ArrayList<>();
        for (JsonNode f : root.path("findings")) {
            String given = f.path("file").asText("").strip();
            String file = files.containsKey(given) ? given : matchByEnding(given, files.keySet());
            if (file == null) {
                file = given.isEmpty() ? "(no file)" : given;
            }
            Integer line = f.path("line").canConvertToInt() && f.path("line").asInt() > 0
                    ? f.path("line").asInt() : null;
            boolean checked = line != null && files.containsKey(file) && files.get(file).lines().contains(line);
            findings.add(new Finding(
                    normalise(f.path("kind").asText(), Set.of("bug", "risk"), "risk"),
                    normalise(f.path("severity").asText(), Set.of("high", "medium", "low"), "low"),
                    file,
                    line,
                    checked,
                    f.path("title").asText("(no title)").strip(),
                    f.path("detail").asText("").strip()));
        }
        return new ParsedReview(true, root.path("summary").asText("").strip(), List.copyOf(findings));
    }

    private static String matchByEnding(String file, Set<String> known) {
        if (file.isEmpty()) {
            return null;
        }
        List<String> matches = known.stream().filter(k -> k.endsWith("/" + file)).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static String normalise(String value, Set<String> allowed, String fallback) {
        String v = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return allowed.contains(v) ? v : fallback;
    }
}
