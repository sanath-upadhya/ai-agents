package swarm.agents;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import swarm.review.Finding;
import swarm.review.MergedFinding;
import swarm.review.Verdict;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Checks that the program, not the lead model, has the last word on what's real. */
class LeadAgentTest {

    static final ObjectMapper JSON = new ObjectMapper();

    static List<Finding> findings() {
        return List.of(
                new Finding(1, Specialist.SECURITY, "low", "src/A.java", 10, false, "Token logged", "d1", ""),
                new Finding(2, Specialist.CORRECTNESS, "medium", "src/A.java", 12, true, "Token printed", "d2", "snip"),
                new Finding(3, Specialist.PERFORMANCE, "low", "src/B.java", 5, true, "Slow loop", "d3", ""),
                new Finding(4, Specialist.TESTS, "low", "src/C.java", null, false, "No test", "d4", ""));
    }

    static LeadAgent.Decision apply(String json) throws Exception {
        return LeadAgent.apply(JSON.readTree(json), findings());
    }

    @Test
    void mergesAtTheCheckedLocationAndCreditsEveryAgent() throws Exception {
        LeadAgent.Decision d = apply("""
                {"summary":"S","verdict":"comment",
                 "keep":[{"ids":[1,2],"severity":"high","title":"Secret in logs","detail":"Remove it.","file":"src/Made/Up.java","line":999}],
                 "drop":[{"id":3,"reason":"Loop runs twice."},{"id":4}]}""");
        assertEquals("S", d.summary());
        assertEquals(Verdict.WORTH_A_LOOK, d.verdict());
        assertEquals(1, d.kept().size());
        MergedFinding m = d.kept().get(0);
        assertEquals("src/A.java", m.file(), "the lead can't move a finding");
        assertEquals(12, m.line(), "the checked line wins over the unchecked one");
        assertTrue(m.lineChecked());
        assertEquals(List.of(Specialist.CORRECTNESS, Specialist.SECURITY), m.foundBy());
        assertEquals(List.of(2, 1), m.sourceIds());
        assertEquals(List.of("src/A.java:10"), m.alsoAt());
        assertEquals("high", m.severity());
        assertEquals("Secret in logs", m.title());
        assertEquals(2, d.dropped().size());
        assertEquals("(no reason given)", d.dropped().get(1).reason());
        assertTrue(d.notes().isEmpty());
    }

    @Test
    void keepsWhatTheLeadForgetsAndIgnoresWhatItInvents() throws Exception {
        LeadAgent.Decision d = apply("""
                {"keep":[{"ids":[3,3,42],"severity":"urgent","title":"","detail":""}],
                 "drop":[{"id":3,"reason":"again"},{"id":77,"reason":"nope"}]}""");
        assertNull(d.summary());
        assertNull(d.verdict());
        assertEquals(0, d.dropped().size(), "3 was already kept, 77 doesn't exist");
        assertEquals(4, d.kept().size(), "1, 2 and 4 weren't mentioned, so they stay");
        MergedFinding three = d.kept().stream().filter(k -> k.sourceIds().equals(List.of(3))).findFirst().orElseThrow();
        assertEquals("low", three.severity(), "an unknown severity falls back to the worst in the group");
        assertEquals("Slow loop", three.title(), "an empty title falls back to the specialist's");
        assertEquals(2, d.notes().size());
        assertTrue(d.notes().get(0).contains("didn't mention 3 findings"));
        assertTrue(d.notes().get(1).contains("referred to 4 finding numbers"));
    }

    @Test
    void theLeadMessageNumbersFindingsAndFlagsUncheckedLines() {
        String msg = LeadAgent.userMessage(
                new swarm.github.PullRequest("me/app", 7, "T", "", "a", "main", "f", ""),
                java.util.Map.of(Specialist.SECURITY, List.of("Looks risky.")), findings());
        assertTrue(msg.contains("[1] security | low | src/A.java:10 (that line isn't in the diff)"));
        assertTrue(msg.contains("[2] correctness | medium | src/A.java:12\nTitle: Token printed\nDetail: d2\nCode near that line:\nsnip"));
        assertTrue(msg.contains("- Security: Looks risky."));
    }
}
