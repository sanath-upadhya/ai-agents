package triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import triage.logs.LogStore;
import triage.report.Report;
import triage.report.ReportChecker;
import triage.report.ReportFormatter;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReportCheckerTest {

    @Test
    void lowersConfidenceWhenNoCitedLineExists() throws Exception {
        LogStore store = TriageLoopTest.sample();
        Report r = ReportChecker.check(new ObjectMapper().readTree("""
                {"summary":"DNS broke.","root_cause":"DNS","confidence":"high","evidence":[{"line":123456,"why":"?"}],"fix_steps":[]}"""),
                store, Set.of(), List.of());
        assertEquals("low", r.confidence());
        assertTrue(r.evidence().isEmpty());
        assertTrue(r.notes().stream().anyMatch(n -> n.contains("Confidence lowered")));
    }

    @Test
    void marksEvidenceTheModelNeverReadAndShowsItInTheReport() throws Exception {
        LogStore store = TriageLoopTest.sample();
        Report r = ReportChecker.check(new ObjectMapper().readTree("""
                {"summary":"s","root_cause":"Disk full.","confidence":"medium","evidence":[{"line":94,"why":"No space."},{"line":94,"why":"dup"}],
                 "fix_steps":"Free some space"}"""), store, Set.of(), List.of());
        assertEquals(1, r.evidence().size());
        assertFalse(r.evidence().get(0).seenByModel());
        assertEquals(List.of("Free some space"), r.fixSteps());
        String md = ReportFormatter.markdown(r, "test", "qwen3.8:27b", Instant.parse("2026-12-21T04:00:00Z"));
        assertTrue(md.contains("Check by hand"));
        assertTrue(md.contains("1. Free some space"));
        assertTrue(md.contains("nothing was changed on any server"));
    }
}
