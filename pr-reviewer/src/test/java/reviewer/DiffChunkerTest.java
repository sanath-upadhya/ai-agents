package reviewer;

import org.junit.jupiter.api.Test;
import reviewer.diff.Chunk;
import reviewer.diff.DiffChunker;
import reviewer.diff.FilePart;
import reviewer.github.ChangedFile;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiffChunkerTest {

    /** A made-up file whose diff adds {@code hunks} blocks of {@code linesPerHunk} lines each. */
    static ChangedFile file(String name, int hunks, int linesPerHunk) {
        StringBuilder patch = new StringBuilder();
        int start = 1;
        for (int h = 0; h < hunks; h++) {
            patch.append("@@ -").append(start).append(",0 +").append(start).append(',').append(linesPerHunk).append(" @@\n");
            for (int i = 0; i < linesPerHunk; i++) {
                patch.append("+line ").append(i).append('\n');
            }
            start += linesPerHunk + 100;
        }
        return new ChangedFile(name, "modified", hunks * linesPerHunk, 0, patch.toString());
    }

    @Test
    void smallPrIsReviewedInOnePiece() {
        DiffChunker.Plan plan = new DiffChunker(1000, 600).plan(List.of(file("A.java", 2, 100), file("B.java", 1, 300)));
        assertEquals(1, plan.chunks().size());
        assertEquals("the whole PR", plan.chunks().get(0).label());
        assertEquals(500, plan.reviewedLines());
        assertEquals(2, plan.chunks().get(0).parts().size());
    }

    @Test
    void bigPrIsSplitIntoPiecesUnderTheLimit() {
        List<ChangedFile> files = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            files.add(file("F" + i + ".java", 1, 250)); // 1,500 lines in all
        }
        DiffChunker.Plan plan = new DiffChunker(1000, 600).plan(files);
        assertEquals(3, plan.chunks().size());
        for (Chunk c : plan.chunks()) {
            assertTrue(c.changedLines() <= 600, "piece too big: " + c.changedLines());
        }
        assertEquals("part 2 of 3", plan.chunks().get(1).label());
    }

    @Test
    void hugeFileIsSplitBetweenHunks() {
        DiffChunker.Plan plan = new DiffChunker(1000, 600).plan(List.of(file("Huge.java", 8, 200))); // 1,600 lines
        List<FilePart> parts = plan.chunks().stream().flatMap(c -> c.parts().stream()).toList();
        assertEquals(3, parts.size());
        assertEquals("hunks 1-3 of 8", parts.get(0).note());
        assertEquals("hunks 4-6 of 8", parts.get(1).note());
        assertEquals("hunks 7-8 of 8", parts.get(2).note());
        assertEquals(1600, parts.stream().mapToInt(FilePart::changedLines).sum());
    }

    @Test
    void generatedFilesAndFilesWithoutADiffAreSkippedAndListed() {
        DiffChunker.Plan plan = new DiffChunker(1000, 600).plan(List.of(
                file("App.java", 1, 10),
                file("web/package-lock.json", 1, 5000),
                new ChangedFile("logo.png", "added", 0, 0, null)));
        assertEquals(10, plan.reviewedLines());
        assertEquals(2, plan.skipped().size());
        assertTrue(plan.skipped().get(0).startsWith("web/package-lock.json"));
        assertTrue(plan.skipped().get(1).startsWith("logo.png"));
    }

    @Test
    void emptyPrGivesNoPieces() {
        assertTrue(new DiffChunker(1000, 600).plan(List.of()).chunks().isEmpty());
    }
}
