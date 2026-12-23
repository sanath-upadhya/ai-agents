package evals;

import evals.cases.BenchmarkCase;
import evals.cases.CaseFile;
import evals.cases.PlantedIssue;
import evals.review.Finding;
import evals.review.ParsedReview;
import evals.score.CaseScore;
import evals.score.Scorer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScorerTest {

    private static final PlantedIssue LEAK = new PlantedIssue("leak", "A.java", 10, 12, "resource-leak", "high",
            "reader never closed", List.of("close", "leak"));
    private static final PlantedIssue RACE = new PlantedIssue("race", "A.java", 30, 30, "concurrency", "high",
            "HashMap shared across threads", List.of("thread", "concurrent"));
    private static final CaseFile FILE = new CaseFile("A.java", "added", "", 40, Set.of());
    private static final BenchmarkCase CASE = new BenchmarkCase("c", "t", "d", List.of(FILE), List.of(LEAK, RACE));
    private static final BenchmarkCase CLEAN = new BenchmarkCase("clean", "t", "d", List.of(FILE), List.of());

    private static Finding at(String file, Integer line, String title) {
        return new Finding("bug", "high", file, line, true, title, "");
    }

    private static CaseScore score(BenchmarkCase c, Finding... findings) {
        return Scorer.score(c, new ParsedReview(true, "", List.of(findings)), 3);
    }

    @Test
    void findingInsideTheIssueCatchesIt() {
        CaseScore s = score(CASE, at("A.java", 11, "Reader is never closed"));
        assertEquals(1, s.matches().size());
        assertEquals("leak", s.matches().get(0).issueId());
        assertTrue(s.matches().get(0).named());
        assertEquals(List.of("race"), s.missed());
        assertTrue(s.falseAlarms().isEmpty());
    }

    @Test
    void toleranceAllowsANearbyLineButNotAFarOne() {
        assertEquals(1, score(CASE, at("A.java", 7, "x")).matches().size());   // 3 above line 10
        CaseScore far = score(CASE, at("A.java", 6, "x"));                     // 4 above
        assertTrue(far.matches().isEmpty());
        assertEquals(List.of(0), far.falseAlarms());
    }

    @Test
    void rightLineWrongFileIsAFalseAlarm() {
        CaseScore s = score(CASE, at("B.java", 11, "leak"));
        assertTrue(s.matches().isEmpty());
        assertEquals(List.of(0), s.falseAlarms());
    }

    @Test
    void namedButNotRightLocationStillCountsAsCaughtOnlyByLocation() {
        CaseScore s = score(CASE, at("A.java", 12, "Something odd here"));
        assertEquals(1, s.matches().size());
        assertFalse(s.matches().get(0).named());
        assertEquals(0, s.namedCount());
    }

    @Test
    void secondFindingOnACaughtIssueIsADuplicateNotAFalseAlarm() {
        CaseScore s = score(CASE, at("A.java", 10, "leak"), at("A.java", 12, "also not closed"));
        assertEquals(1, s.matches().size());
        assertEquals(List.of(1), s.duplicates());
        assertTrue(s.falseAlarms().isEmpty());
    }

    @Test
    void findingWithoutALineCatchesOnlyWhenItNamesTheProblem() {
        assertEquals(1, score(CASE, at("A.java", null, "The map is not thread-safe")).matches().size());
        CaseScore vague = score(CASE, at("A.java", null, "Looks risky"));
        assertTrue(vague.matches().isEmpty());
        assertEquals(List.of(0), vague.falseAlarms());
    }

    @Test
    void aFindingThatNamesTheProblemWinsOverACloserOne() {
        // Both findings are near both issues when the issues are close together.
        PlantedIssue a = new PlantedIssue("a", "A.java", 10, 10, "x", "high", "", List.of("alpha"));
        PlantedIssue b = new PlantedIssue("b", "A.java", 12, 12, "x", "high", "", List.of("beta"));
        BenchmarkCase c = new BenchmarkCase("c", "t", "d", List.of(FILE), List.of(a, b));
        CaseScore s = score(c, at("A.java", 12, "alpha problem"), at("A.java", 10, "beta problem"));
        assertEquals(2, s.matches().size());
        assertTrue(s.matches().stream().allMatch(m -> m.named()));
        assertEquals(0, s.matches().get(0).findingIndex()); // issue a went to the finding that says "alpha", not the closer one
    }

    @Test
    void everyFindingOnACleanPrIsAFalseAlarm() {
        CaseScore s = score(CLEAN, at("A.java", 3, "x"), at("A.java", 9, "y"));
        assertEquals(List.of(0, 1), s.falseAlarms());
        assertTrue(s.missed().isEmpty());
    }

    @Test
    void anUnreadableAnswerMissesEverything() {
        CaseScore s = Scorer.score(CASE, ParsedReview.unreadable(), 3);
        assertEquals(List.of("leak", "race"), s.missed());
        assertTrue(s.matches().isEmpty());
    }
}
