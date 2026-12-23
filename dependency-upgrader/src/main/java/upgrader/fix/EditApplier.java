package upgrader.fix;

import upgrader.pom.Coordinates;
import upgrader.pom.PomEditor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes the model's edits in the work copy, with guard rails.
 *
 * The model is good at reading a compiler error and suggesting a fix. It is also capable
 * of "fixing" a build by deleting the failing test or putting the old version back. The
 * program checks every edit so the only way to a green build is a real fix:
 * <ul>
 *   <li>Only existing files under a {@code src/} folder, or a pom.xml, can change; nothing
 *       outside the work copy, in {@code target/} or in {@code .git/}.</li>
 *   <li>The find text must appear exactly once.</li>
 *   <li>The library must stay on the new version.</li>
 *   <li>No test may be removed, disabled or skipped, and the build may not be told to
 *       ignore test failures.</li>
 * </ul>
 * A file whose edits break a rule is put back as it was, and the reason goes to the model
 * in the next round. Allowed changes to tests, or to a pom.xml beyond the version, go on a
 * "check by hand" list in the report.
 */
public final class EditApplier {

    private static final Pattern TEST_MARK = Pattern.compile("@(Test|ParameterizedTest|RepeatedTest|TestFactory)\\b");
    private static final Pattern DISABLED_MARK = Pattern.compile("@(Disabled|Ignore)\\b");
    private static final Pattern ASSERT_CALL = Pattern.compile("\\b(assert\\w*|verify|expect\\w*)\\s*\\(");
    private static final Pattern SKIP_TESTS = Pattern.compile(
            "skipTests|maven\\.test\\.skip|testFailureIgnore|<skip>\\s*true|maven\\.test\\.failure\\.ignore|<excludes>");
    /** The line-number prefix the prompt shows ("  20| "), in case the model copies it. */
    private static final Pattern NUMBER_PREFIX = Pattern.compile("(?m)^\\s*\\d+\\| ?");

    private final Path project;
    private final Coordinates library;
    private final String targetVersion;

    public EditApplier(Path project, Coordinates library, String targetVersion) {
        this.project = project.toAbsolutePath().normalize();
        this.library = library;
        this.targetVersion = targetVersion;
    }

    public EditResult apply(List<Edit> edits) throws IOException {
        List<Edit> applied = new ArrayList<>();
        List<EditResult.Rejected> rejected = new ArrayList<>();
        List<String> checkByHand = new ArrayList<>();

        // Group by file, keeping the model's order inside each file.
        Map<Path, List<Edit>> byFile = new LinkedHashMap<>();
        for (Edit edit : edits) {
            String problem = pathProblem(edit.file());
            if (problem != null) {
                rejected.add(new EditResult.Rejected(edit, problem));
                continue;
            }
            byFile.computeIfAbsent(resolve(edit.file()), k -> new ArrayList<>()).add(edit);
        }

        for (Map.Entry<Path, List<Edit>> entry : byFile.entrySet()) {
            Path file = entry.getKey();
            String before = Files.readString(file, StandardCharsets.UTF_8);
            String text = before;
            List<Edit> madeHere = new ArrayList<>();
            for (Edit edit : entry.getValue()) {
                Replacement r = replace(text, edit.find(), edit.replace());
                if (r.problem != null) {
                    rejected.add(new EditResult.Rejected(edit, r.problem));
                } else {
                    text = r.text;
                    madeHere.add(edit);
                }
            }
            if (madeHere.isEmpty() || text.equals(before)) {
                continue;
            }
            String rel = project.relativize(file).toString().replace('\\', '/');
            String ruleBroken = ruleBroken(rel, before, text);
            if (ruleBroken == null && isPom(file)) {
                Files.writeString(file, text, StandardCharsets.UTF_8);
                ruleBroken = versionProblem();
                if (ruleBroken != null) {
                    Files.writeString(file, before, StandardCharsets.UTF_8);
                }
            }
            if (ruleBroken != null) {
                for (Edit edit : madeHere) {
                    rejected.add(new EditResult.Rejected(edit, ruleBroken + " (all edits to " + rel + " were undone)"));
                }
                continue;
            }
            Files.writeString(file, text, StandardCharsets.UTF_8);
            applied.addAll(madeHere);
            if (isTestFile(rel, before)) {
                String note = rel + " is a test and was changed";
                if (count(ASSERT_CALL, text) < count(ASSERT_CALL, before)) {
                    note += ", with fewer assertions than before";
                }
                checkByHand.add(note + ": make sure it still checks what it used to.");
            } else if (isPom(file)) {
                checkByHand.add(rel + " was changed beyond the version number: look at what was added or removed.");
            }
        }
        return new EditResult(List.copyOf(applied), List.copyOf(rejected), List.copyOf(checkByHand));
    }

    /** Why this path can't be edited, or null if it can. */
    String pathProblem(String file) {
        if (file == null || file.isBlank()) {
            return "no file was given";
        }
        Path p;
        try {
            p = resolve(file);
        } catch (Exception e) {
            return "\"" + file + "\" isn't a usable path";
        }
        if (!p.startsWith(project)) {
            return "\"" + file + "\" is outside the project";
        }
        String rel = project.relativize(p).toString().replace('\\', '/');
        if (rel.matches("(^|.*/)(target|\\.git|\\.mvn)(/.*)?")) {
            return "\"" + file + "\" is a build output or tool folder, which may not be edited";
        }
        boolean allowed = p.getFileName().toString().equals("pom.xml") || rel.matches("(^|.*/)src/.+");
        if (!allowed) {
            return "\"" + file + "\" isn't a pom.xml or under a src/ folder";
        }
        if (!Files.isRegularFile(p)) {
            return "\"" + file + "\" doesn't exist (edits can change files, not create them); check the path";
        }
        return null;
    }

    private String ruleBroken(String rel, String before, String after) {
        if (isTestFile(rel, before) || isTestFile(rel, after)) {
            if (count(TEST_MARK, after) < count(TEST_MARK, before)) {
                return "it removes a test; fix the code so the test passes instead";
            }
            if (count(DISABLED_MARK, after) > count(DISABLED_MARK, before)) {
                return "it disables a test; fix the code so the test passes instead";
            }
        }
        if (count(SKIP_TESTS, after) > count(SKIP_TESTS, before)) {
            return "it tells the build to skip or ignore tests";
        }
        return null;
    }

    /** Checks the library is still on the target version in every pom.xml. */
    private String versionProblem() {
        try {
            Set<String> versions = PomEditor.currentVersions(project, library);
            if (!versions.equals(Set.of(targetVersion))) {
                return "it changes " + library + " away from " + targetVersion + " (now " + versions
                        + "); the upgrade itself is not up for change";
            }
            return null;
        } catch (IOException e) {
            return "after it, " + library + " can't be found in the pom.xml any more";
        }
    }

    record Replacement(String text, String problem) {
    }

    /**
     * Replaces exactly one occurrence. If the exact text isn't there, it tries two forgiving
     * matches models often need: without the line-number prefixes from the prompt, and
     * ignoring indentation and trailing spaces.
     */
    static Replacement replace(String text, String find, String replace) {
        Replacement exact = exactlyOnce(text, find, replace);
        if (exact.problem == null || !exact.problem.startsWith("not found")) {
            return exact;
        }
        String unnumbered = NUMBER_PREFIX.matcher(find).replaceAll("");
        if (!unnumbered.equals(find)) {
            Replacement r = exactlyOnce(text, unnumbered, NUMBER_PREFIX.matcher(replace).replaceAll(""));
            if (r.problem == null || !r.problem.startsWith("not found")) {
                return r;
            }
            find = unnumbered;
            replace = NUMBER_PREFIX.matcher(replace).replaceAll("");
        }
        return looseMatch(text, find, replace);
    }

    private static Replacement exactlyOnce(String text, String find, String replace) {
        int first = text.indexOf(find);
        if (first < 0) {
            return new Replacement(null, "not found: the find text isn't in the file exactly as written");
        }
        if (text.indexOf(find, first + 1) >= 0) {
            return new Replacement(null, "the find text appears more than once; include more surrounding lines");
        }
        return new Replacement(text.substring(0, first) + replace + text.substring(first + find.length()), null);
    }

    /** Line-by-line match ignoring leading and trailing spaces. */
    private static Replacement looseMatch(String text, String find, String replace) {
        List<String> lines = text.lines().toList();
        List<String> want = find.strip().lines().map(String::strip).toList();
        if (want.isEmpty() || want.stream().allMatch(String::isEmpty)) {
            return new Replacement(null, "not found: the find text is empty");
        }
        int match = -1;
        for (int i = 0; i + want.size() <= lines.size(); i++) {
            boolean same = true;
            for (int j = 0; j < want.size() && same; j++) {
                same = lines.get(i + j).strip().equals(want.get(j));
            }
            if (same) {
                if (match >= 0) {
                    return new Replacement(null, "the find text appears more than once; include more surrounding lines");
                }
                match = i;
            }
        }
        if (match < 0) {
            return new Replacement(null, "not found: the find text isn't in the file; copy it exactly from the file shown");
        }
        // Keep the original indentation of the first matched line for the replacement's first line.
        String original = lines.get(match);
        String indent = original.substring(0, original.length() - original.stripLeading().length());
        String body = replace.strip().isEmpty() ? "" : indentFirst(replace.stripTrailing(), indent);
        List<String> out = new ArrayList<>(lines.subList(0, match));
        if (!body.isEmpty()) {
            out.add(body);
        }
        out.addAll(lines.subList(match + want.size(), lines.size()));
        String joined = String.join("\n", out);
        return new Replacement(text.endsWith("\n") ? joined + "\n" : joined, null);
    }

    private static String indentFirst(String replace, String indent) {
        String first = replace.lines().findFirst().orElse("");
        return first.isBlank() || Character.isWhitespace(first.charAt(0)) ? replace : indent + replace;
    }

    private Path resolve(String file) {
        return project.resolve(file.replace('\\', '/')).toAbsolutePath().normalize();
    }

    private static boolean isPom(Path file) {
        return file.getFileName().toString().equals("pom.xml");
    }

    private static boolean isTestFile(String rel, String text) {
        return rel.contains("src/test/") || TEST_MARK.matcher(text).find();
    }

    private static int count(Pattern p, String text) {
        Matcher m = p.matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}
