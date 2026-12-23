package evals.cases;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import evals.diff.NumberedPatch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Reads the test PRs from the cases folder. Each case is a folder with two files:
 * <ul>
 *   <li>{@code diff.patch}: the PR's changes as a git diff (what {@code git diff} prints)</li>
 *   <li>{@code case.json}: title, description, and the planted issues with file and lines</li>
 * </ul>
 * The loader also checks the answer key against the diff: a planted issue must sit on lines
 * the model is actually shown, or the case could never be scored fairly.
 */
public final class CaseLoader {

    private static final ObjectMapper JSON = new ObjectMapper();

    private CaseLoader() {
    }

    /** Every case in the folder, sorted by name. */
    public static List<BenchmarkCase> loadAll(Path casesDir) throws IOException {
        if (!Files.isDirectory(casesDir)) {
            throw new IOException("No cases folder at " + casesDir.toAbsolutePath());
        }
        List<BenchmarkCase> cases = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(casesDir)) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
                cases.add(load(dir));
            }
        }
        if (cases.isEmpty()) {
            throw new IOException("The cases folder " + casesDir.toAbsolutePath() + " has no cases in it");
        }
        return cases;
    }

    public static BenchmarkCase load(Path dir) throws IOException {
        String id = dir.getFileName().toString();
        List<CaseFile> files = parseGitDiff(Files.readString(dir.resolve("diff.patch")));
        JsonNode meta = JSON.readTree(dir.resolve("case.json").toFile());

        List<PlantedIssue> expected = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode e : meta.path("expected")) {
            List<String> keywords = new ArrayList<>();
            e.path("keywords").forEach(k -> keywords.add(k.asText().toLowerCase(Locale.ROOT)));
            PlantedIssue issue = new PlantedIssue(
                    e.path("id").asText(),
                    e.path("file").asText(),
                    e.path("lines").path(0).asInt(),
                    e.path("lines").path(e.path("lines").size() - 1).asInt(),
                    e.path("category").asText("other"),
                    e.path("severity").asText("medium"),
                    e.path("summary").asText(""),
                    List.copyOf(keywords));
            check(id, issue, files, ids);
            expected.add(issue);
        }
        return new BenchmarkCase(id, meta.path("title").asText(id), meta.path("description").asText(""),
                files, List.copyOf(expected));
    }

    private static void check(String caseId, PlantedIssue issue, List<CaseFile> files, Set<String> ids) throws IOException {
        String where = "Case " + caseId + ", issue " + issue.id() + ": ";
        if (issue.id().isBlank() || !ids.add(issue.id())) {
            throw new IOException(where + "every issue needs its own id");
        }
        CaseFile file = files.stream().filter(f -> f.filename().equals(issue.file())).findFirst()
                .orElseThrow(() -> new IOException(where + "file " + issue.file() + " is not in diff.patch"));
        if (issue.startLine() <= 0 || issue.endLine() < issue.startLine()) {
            throw new IOException(where + "lines must be [start, end] with start <= end");
        }
        for (int line = issue.startLine(); line <= issue.endLine(); line++) {
            if (!file.lines().contains(line)) {
                throw new IOException(where + "line " + line + " is not shown in the diff");
            }
        }
        if (issue.keywords().isEmpty()) {
            throw new IOException(where + "give at least one keyword");
        }
    }

    /**
     * Splits a git diff into files. Each file starts with a "diff --git a/x b/x" line; the
     * hunks start at the first "@@" line.
     */
    static List<CaseFile> parseGitDiff(String diff) {
        List<CaseFile> files = new ArrayList<>();
        String[] sections = ("\n" + diff).split("\ndiff --git ");
        for (String section : sections) {
            if (section.isBlank()) {
                continue;
            }
            String header = section.lines().findFirst().orElse("");
            String filename = header.substring(header.lastIndexOf(" b/") + 3).strip();
            String status = section.contains("\nnew file mode") ? "added"
                    : section.contains("\ndeleted file mode") ? "removed" : "modified";
            int hunkStart = section.indexOf("\n@@");
            String patch = hunkStart < 0 ? "" : section.substring(hunkStart + 1);

            StringBuilder numbered = new StringBuilder();
            Set<Integer> lines = new HashSet<>();
            int changed = 0;
            for (NumberedPatch.Hunk hunk : NumberedPatch.hunks(patch)) {
                numbered.append(hunk.text());
                lines.addAll(hunk.newLines());
                changed += hunk.changedLines();
            }
            files.add(new CaseFile(filename, status, numbered.toString(), changed, Set.copyOf(lines)));
        }
        return List.copyOf(files);
    }
}
