package testwriter.agent;

import testwriter.project.TargetClass;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks every version of the test file before it's saved, so the agent can't make tests
 * "pass" by weakening them, and can't do anything risky from inside a test.
 *
 * A version that breaks a rule is not saved; the agent gets the list of problems back and
 * has to write the file again. The checks are deliberately simple text checks: they catch
 * the usual shortcuts a model takes under pressure, not a determined attacker.
 */
public final class TestFileGuard {

    /** Marks the @Disabled lines the program itself adds for tests set aside as suspected bugs. */
    static final String BUG_MARKER = "Suspected bug in ";

    private static final Pattern TEST_ANNOTATION = Pattern.compile("@(?:org\\.junit\\.jupiter\\.api\\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\\b");
    private static final Pattern METHOD = Pattern.compile("\\bvoid\\s+(\\w+)\\s*\\(");
    private static final Pattern ASSERTION = Pattern.compile("\\b(?:assert\\w*|fail|verify\\w*|expect\\w*|check\\w*)\\s*\\(");
    private static final Pattern MARKER_LINE = Pattern.compile("(?m)^[ \\t]*@(?:org\\.junit\\.jupiter\\.api\\.)?Disabled\\(\"" + BUG_MARKER + "[^\\n]*\\)[ \\t]*\\R");

    /** Things that skip a test or hide its failure, and why each is refused. */
    private static final Map<Pattern, String> WEAKENING = Map.of(
            Pattern.compile("@(?:\\w+\\.)*(?:Disabled\\w*|Ignore|EnabledIf\\w*|EnabledOn\\w*)\\b"),
            "Don't disable or skip tests (@Disabled, @Ignore, @EnabledIf...). Fix the test, or call report_bug if the class is wrong.",
            Pattern.compile("\\bAssumptions\\b|\\bassume(?:True|False|That)\\s*\\(|\\bassumingThat\\s*\\("),
            "Don't use assumptions (assumeTrue...): they turn a failing test into a skipped one.",
            Pattern.compile("catch\\s*\\([^)]*\\b(?:AssertionError|AssertionFailedError|Throwable|Error)\\b"),
            "Don't catch AssertionError, Throwable or Error: that hides failing assertions. Use assertThrows for expected exceptions.",
            Pattern.compile("\\bassertTrue\\s*\\(\\s*true\\s*[,)]|\\bassertFalse\\s*\\(\\s*false\\s*[,)]|\\bassert(?:Equals|Same)\\s*\\(\\s*(\\w+)\\s*,\\s*\\1\\s*[,)]"),
            "Don't write assertions that are always true, like assertTrue(true) or assertEquals(x, x).");

    /** Things a test has no business doing on your Mac, and why each is refused. */
    private static final Map<Pattern, String> UNSAFE = Map.of(
            Pattern.compile("\\bProcessBuilder\\b|\\bRuntime\\s*\\.\\s*getRuntime\\b|\\bSystem\\s*\\.\\s*exit\\b"),
            "Tests may not start programs or exit the JVM.",
            Pattern.compile("\\bjava\\.net\\b|\\bSocket\\b|\\bHttpClient\\b|\\bURLConnection\\b|\\bnew\\s+URL\\s*\\("),
            "Tests may not use the network.",
            Pattern.compile("\\bFiles\\s*\\.\\s*(?:delete\\w*|move|write\\w*)\\s*\\(|\\.delete\\s*\\(\\s*\\)|\\bdeleteOnExit\\b"),
            "Tests may not write, move or delete files. Test through the class's public methods.",
            Pattern.compile("\\bsetAccessible\\b|\\bgetDeclared(?:Method|Field|Constructor)s?\\b|\\bjava\\.lang\\.reflect\\b"),
            "Don't use reflection to reach private parts. Test through the class's public methods.",
            Pattern.compile("\\bThread\\s*\\.\\s*sleep\\b"),
            "Don't use Thread.sleep: it makes tests slow and flaky.");

    private final TargetClass target;
    private final int minTests;

    public TestFileGuard(TargetClass target, int minTests) {
        this.target = target;
        this.minTests = minTests;
    }

    /** What the guard found: the problems (none means the file is accepted) and the test method names. */
    public record Verdict(List<String> problems, List<String> testNames) {
        public boolean ok() {
            return problems.isEmpty();
        }
    }

    public Verdict check(String source) {
        List<String> problems = new ArrayList<>();
        if (source.length() > 60_000) {
            problems.add("The file is too long (" + source.length() + " characters, limit 60,000). Write fewer, more focused tests.");
            return new Verdict(problems, List.of());
        }
        String code = JavaText.codeOnly(source);

        Matcher pkg = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;").matcher(code);
        String found = pkg.find() ? pkg.group(1) : "";
        if (!found.equals(target.packageName())) {
            problems.add(target.packageName().isEmpty()
                    ? "The test must be in the default package (no package line), like the class under test."
                    : "The first line must be `package " + target.packageName() + ";` (the class under test's package), not "
                    + (found.isEmpty() ? "no package" : "`package " + found + ";`") + ".");
        }
        if (!Pattern.compile("\\bclass\\s+" + Pattern.quote(target.testSimpleName()) + "\\b").matcher(code).find()) {
            problems.add("The test class must be named " + target.testSimpleName() + ".");
        }

        List<String> names = new ArrayList<>();
        List<int[]> bodies = new ArrayList<>();
        Matcher ann = TEST_ANNOTATION.matcher(code);
        List<Integer> starts = new ArrayList<>();
        while (ann.find()) {
            starts.add(ann.start());
        }
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : code.length();
            Matcher m = METHOD.matcher(code).region(starts.get(i), end);
            if (m.find()) {
                names.add(m.group(1));
                bodies.add(new int[]{m.end(), end});
            }
        }
        if (names.size() < minTests) {
            problems.add("Write at least " + minTests + " tests; this file has " + names.size() + ".");
        }
        for (int i = 0; i < names.size(); i++) {
            String body = code.substring(bodies.get(i)[0], bodies.get(i)[1]);
            if (!ASSERTION.matcher(body).find()) {
                problems.add("Test " + names.get(i) + " has no assertion. Every test must check something (assertEquals, assertThrows...).");
            }
        }
        Matcher mock = Pattern.compile("\\b(?:mock|spy)\\s*\\(\\s*" + Pattern.quote(target.simpleName()) + "\\s*\\.class"
                + "|@(?:[\\w.]+\\.)?(?:Mock|Spy)\\b(?:\\s+(?:private|final|static|protected))*\\s+" + Pattern.quote(target.simpleName()) + "\\b").matcher(code);
        if (mock.find()) {
            problems.add("Don't mock or spy " + target.simpleName() + " itself: then the tests check the mock, not the class.");
        }
        for (Map<Pattern, String> rules : List.of(WEAKENING, UNSAFE)) {
            for (Map.Entry<Pattern, String> rule : rules.entrySet()) {
                if (rule.getKey().matcher(code).find() && !problems.contains(rule.getValue())) {
                    problems.add(rule.getValue());
                }
            }
        }
        return new Verdict(problems, List.copyOf(new LinkedHashSet<>(names)));
    }

    /** Removes the program's own "suspected bug" @Disabled lines (they're put back after the check). */
    static String stripBugMarkers(String source) {
        return MARKER_LINE.matcher(source).replaceAll("");
    }

    /**
     * Adds {@code @Disabled("Suspected bug in Class: reason")} above a test method. Returns
     * the source unchanged if the method isn't found.
     */
    static String disableForBug(String source, String method, String className, String reason) {
        String code = JavaText.codeOnly(source);
        Matcher m = Pattern.compile("\\bvoid\\s+" + Pattern.quote(method) + "\\s*\\(").matcher(code);
        if (!m.find()) {
            return source;
        }
        int annotationAt = -1;
        Matcher ann = TEST_ANNOTATION.matcher(code);
        while (ann.find() && ann.start() < m.start()) {
            annotationAt = ann.start();
        }
        int insertAt = annotationAt >= 0 ? annotationAt : m.start();
        int lineStart = source.lastIndexOf('\n', insertAt - 1) + 1;
        String indent = source.substring(lineStart, insertAt).replaceAll("\\S.*", "");
        String safeReason = reason.replaceAll("\\s+", " ").replace("\\", "/").replace("\"", "'").strip();
        if (safeReason.length() > 200) {
            safeReason = safeReason.substring(0, 197) + "...";
        }
        String line = indent + "@org.junit.jupiter.api.Disabled(\"" + BUG_MARKER + className + ": " + safeReason + "\")\n";
        return source.substring(0, lineStart) + line + source.substring(lineStart);
    }
}
