package swarm.review;

import org.junit.jupiter.api.Test;
import swarm.agents.Specialist;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DuplicateMergerTest {

    static Finding f(int id, Specialist agent, String severity, String file, Integer line, String title) {
        return new Finding(id, agent, severity, file, line, line != null, title, "detail " + id, "");
    }

    @Test
    void mergesTheSameProblemFromDifferentAgents() {
        List<MergedFinding> merged = DuplicateMerger.merge(List.of(
                f(1, Specialist.CORRECTNESS, "medium", "A.java", 10, "Null check missing for userId"),
                f(2, Specialist.SECURITY, "high", "A.java", 11, "Missing null check on userId"),
                f(3, Specialist.PERFORMANCE, "low", "A.java", 10, "Query inside loop")));
        assertEquals(2, merged.size());
        MergedFinding first = merged.get(0);
        assertEquals("high", first.severity(), "the most severe finding leads the group");
        assertEquals(List.of(2, 1), first.sourceIds());
        assertEquals(List.of(Specialist.SECURITY, Specialist.CORRECTNESS), first.foundBy());
        assertEquals(List.of("A.java:10"), first.alsoAt());
        assertEquals(List.of(3), merged.get(1).sourceIds(), "a different problem on the same line stays separate");
    }

    @Test
    void keepsDistantOrOtherFileFindingsApart() {
        List<MergedFinding> merged = DuplicateMerger.merge(List.of(
                f(1, Specialist.SECURITY, "low", "A.java", 10, "Token logged"),
                f(2, Specialist.SECURITY, "low", "A.java", 40, "Token logged"),
                f(3, Specialist.SECURITY, "low", "B.java", 10, "Token logged")));
        assertEquals(3, merged.size());
    }

    @Test
    void sortsWorstFirstThenByHowManyAgentsAgree() {
        List<MergedFinding> merged = DuplicateMerger.merge(List.of(
                f(1, Specialist.TESTS, "low", "Z.java", 1, "No test"),
                f(2, Specialist.SECURITY, "medium", "B.java", 5, "Injection risk"),
                f(3, Specialist.CORRECTNESS, "medium", "C.java", 5, "Wrong order"),
                f(4, Specialist.TESTS, "medium", "C.java", 6, "Wrong order untested")));
        assertEquals(List.of(3, 4), merged.get(0).sourceIds());
        assertEquals(List.of(2), merged.get(1).sourceIds());
        assertEquals(List.of(1), merged.get(2).sourceIds());
    }
}
