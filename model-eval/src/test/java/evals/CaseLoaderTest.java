package evals;

import evals.cases.BenchmarkCase;
import evals.cases.CaseLoader;
import evals.cases.PlantedIssue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CaseLoaderTest {

    /** The bundled test PRs load, and every planted problem sits on lines the model is shown. */
    @Test
    void bundledCasesAreValid() throws IOException {
        List<BenchmarkCase> cases = CaseLoader.loadAll(Path.of("cases"));
        assertEquals(13, cases.size());
        assertEquals(2, cases.stream().filter(BenchmarkCase::isClean).count());
        assertEquals(12, cases.stream().mapToInt(c -> c.expected().size()).sum());

        Set<String> ids = new HashSet<>();
        for (BenchmarkCase c : cases) {
            assertFalse(c.files().isEmpty(), c.id());
            for (PlantedIssue i : c.expected()) {
                assertTrue(ids.add(i.id()), "issue ids are unique across cases: " + i.id());
                assertFalse(i.summary().isBlank(), i.id());
            }
        }
    }

    @Test
    void readsNewAndChangedFilesWithLineNumbers() throws IOException {
        BenchmarkCase c = CaseLoader.load(Path.of("cases", "boxed-long-compare"));
        assertEquals(1, c.files().size());
        var file = c.files().get(0);
        assertEquals("src/main/java/com/acme/oms/compliance/QuantityLimitChecker.java", file.filename());
        assertEquals("modified", file.status());
        assertTrue(file.numberedDiff().contains("   29 +         return booked == max;"), file.numberedDiff());
        assertTrue(file.lines().contains(29));

        BenchmarkCase added = CaseLoader.load(Path.of("cases", "clean-notional-format"));
        assertEquals(2, added.files().size());
        assertTrue(added.files().stream().allMatch(f -> f.status().equals("added")));
    }

    @Test
    void rejectsAnIssueOnALineTheModelNeverSees(@TempDir Path dir) throws IOException {
        Path c = dir.resolve("bad-case");
        Files.createDirectories(c);
        Files.writeString(c.resolve("diff.patch"), """
                diff --git a/A.java b/A.java
                --- a/A.java
                +++ b/A.java
                @@ -1,2 +1,3 @@
                 class A {
                +    int x;
                 }
                """);
        Files.writeString(c.resolve("case.json"), """
                {"title": "t", "description": "d", "expected": [
                  {"id": "x", "file": "A.java", "lines": [40, 40], "category": "logic",
                   "severity": "low", "summary": "s", "keywords": ["x"]}]}
                """);
        IOException e = assertThrows(IOException.class, () -> CaseLoader.load(c));
        assertTrue(e.getMessage().contains("line 40 is not shown"), e.getMessage());
    }

    @Test
    void rejectsAnIssueOnAFileNotInTheDiff(@TempDir Path dir) throws IOException {
        Path c = dir.resolve("bad-file");
        Files.createDirectories(c);
        Files.writeString(c.resolve("diff.patch"), """
                diff --git a/A.java b/A.java
                --- a/A.java
                +++ b/A.java
                @@ -1,1 +1,2 @@
                 class A {
                +}
                """);
        Files.writeString(c.resolve("case.json"), """
                {"expected": [{"id": "x", "file": "B.java", "lines": [2, 2], "keywords": ["x"]}]}
                """);
        IOException e = assertThrows(IOException.class, () -> CaseLoader.load(c));
        assertTrue(e.getMessage().contains("B.java is not in diff.patch"), e.getMessage());
    }
}
