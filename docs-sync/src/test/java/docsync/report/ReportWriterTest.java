package docsync.report;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportWriterTest {

    @Test
    void lineDiffShowsOnlyChangedLines() {
        String before = "a\n * @param x old\n * @return y";
        String after = "a\n * @param z new\n * @param w added\n * @return y";
        String diff = ReportWriter.lineDiff(before, after);
        assertEquals(3, diff.lines().count(), diff);
        assertTrue(diff.contains("- * @param x old\n"));
        assertTrue(diff.contains("+ * @param z new\n"));
        assertTrue(diff.contains("+ * @param w added\n"));
    }

    @Test
    void headlines() {
        assertEquals("Nothing out of date found.", ReportWriter.headline(0, 0, false, false));
        assertEquals("3 doc blocks are out of date: 2 fixed in your files, 1 for you to check by hand.",
                ReportWriter.headline(2, 1, true, true));
        assertEquals("1 doc block is out of date: 1 for you to check by hand.", ReportWriter.headline(0, 1, false, false));
    }

    @Test
    void patchIsMadeByGitAndApplyRefusesFilesThatChanged(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        String patch = Fixes.patch(Map.of("docs/a.md", "one\ntwo\n"), Map.of("docs/a.md", "one\n2\n"));
        assertTrue(patch.startsWith("diff --git a/docs/a.md b/docs/a.md"), patch);
        assertTrue(patch.contains("-two\n+2\n"), patch);

        Files.writeString(tmp.resolve("a.md"), "edited meanwhile\n", StandardCharsets.UTF_8);
        try {
            Fixes.apply(tmp, Map.of("a.md", "one\ntwo\n"), Map.of("a.md", "one\n2\n"));
            throw new AssertionError("should refuse");
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage().contains("changed while the agent was working"));
        }
        assertEquals("edited meanwhile\n", Files.readString(tmp.resolve("a.md")));
    }
}
