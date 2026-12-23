package evals;

import evals.cases.BenchmarkCase;
import evals.cases.CaseFile;
import evals.review.ParsedReview;
import evals.review.ReviewParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReviewParserTest {

    private static final BenchmarkCase CASE = new BenchmarkCase("c", "t", "d",
            List.of(new CaseFile("src/main/java/a/OrderService.java", "modified", "", 5, Set.of(10, 11, 12))),
            List.of());

    @Test
    void readsJsonInsideFencesAndChecksLines() {
        ParsedReview r = ReviewParser.parse("""
                Here you go:
                ```json
                {"summary": "ok", "findings": [
                  {"kind": "BUG", "severity": "High", "file": "src/main/java/a/OrderService.java", "line": 11,
                   "title": "t", "detail": "d"},
                  {"kind": "risk", "severity": "low", "file": "OrderService.java", "line": 99, "title": "u"}
                ]}
                ```""", CASE);
        assertTrue(r.parsed());
        assertEquals(2, r.findings().size());
        assertEquals("bug", r.findings().get(0).kind());
        assertEquals("high", r.findings().get(0).severity());
        assertTrue(r.findings().get(0).lineChecked());
        assertEquals("src/main/java/a/OrderService.java", r.findings().get(1).file(), "short path matched");
        assertFalse(r.findings().get(1).lineChecked(), "line 99 isn't in the diff");
    }

    @Test
    void keepsFindingsOnFilesThatArentInThePrSoTheyCountAgainstTheModel() {
        ParsedReview r = ReviewParser.parse("""
                {"findings": [{"file": "Invented.java", "line": 3, "title": "x"}]}""", CASE);
        assertEquals("Invented.java", r.findings().get(0).file());
        assertFalse(r.findings().get(0).lineChecked());
    }

    @Test
    void notJsonIsUnreadable() {
        assertFalse(ReviewParser.parse("I think this looks fine.", CASE).parsed());
        assertFalse(ReviewParser.parse("{ not json }", CASE).parsed());
        assertFalse(ReviewParser.parse(null, CASE).parsed());
    }
}
