package reviewer;

import org.junit.jupiter.api.Test;
import reviewer.diff.Chunk;
import reviewer.diff.FilePart;
import reviewer.review.ChunkReview;
import reviewer.review.Finding;
import reviewer.review.ReviewParser;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReviewParserTest {

    static final Chunk CHUNK = new Chunk(1, 1, List.of(
            new FilePart("src/main/java/app/OrderService.java", "modified", "", 3, Set.of(10, 11, 12), ""),
            new FilePart("web/src/api.ts", "modified", "", 2, Set.of(5, 6), "")));

    @Test
    void readsJsonWrappedInFencesAndProse() {
        String answer = """
                Here is my review:
                ```json
                {"summary": "Adds validation.", "findings": [
                  {"kind": "bug", "severity": "HIGH", "file": "src/main/java/app/OrderService.java",
                   "line": 11, "title": "Null order", "detail": "validate runs before the null check."}
                ]}
                ```
                """;
        ChunkReview r = ReviewParser.parse(answer, CHUNK);
        assertTrue(r.parsed());
        assertEquals("Adds validation.", r.summary());
        Finding f = r.findings().get(0);
        assertEquals("bug", f.kind());
        assertEquals("high", f.severity());
        assertEquals(11, f.line());
        assertTrue(f.lineChecked());
    }

    @Test
    void checksFindingsAgainstTheDiff() {
        String answer = """
                {"summary": "s", "findings": [
                  {"kind": "risk", "severity": "medium", "file": "OrderService.java", "line": 12, "title": "short path"},
                  {"kind": "risk", "severity": "low", "file": "web/src/api.ts", "line": 99, "title": "made-up line"},
                  {"kind": "bug", "severity": "high", "file": "NotInThisPr.java", "line": 1, "title": "made-up file"},
                  {"kind": "nitpick", "severity": "urgent", "file": "web/src/api.ts", "title": "odd labels"}
                ]}""";
        List<Finding> findings = ReviewParser.parse(answer, CHUNK).findings();
        assertEquals(3, findings.size(), "the made-up file is dropped");

        assertEquals("src/main/java/app/OrderService.java", findings.get(0).file(), "short path matched to the full one");
        assertTrue(findings.get(0).lineChecked());

        assertEquals(99, findings.get(1).line());
        assertFalse(findings.get(1).lineChecked(), "line 99 was never shown to the model");

        assertEquals("risk", findings.get(2).kind());
        assertEquals("low", findings.get(2).severity());
        assertNull(findings.get(2).line());
    }

    @Test
    void keepsTheRawAnswerWhenItIsNotJson() {
        ChunkReview r = ReviewParser.parse("Looks fine to me!", CHUNK);
        assertFalse(r.parsed());
        assertEquals("Looks fine to me!", r.rawAnswer());
        assertFalse(ReviewParser.parse("{ broken json", CHUNK).parsed());
    }
}
