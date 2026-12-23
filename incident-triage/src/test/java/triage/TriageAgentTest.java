package triage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import triage.llm.ChatModel;
import triage.llm.ModelTurn;
import triage.llm.ToolCall;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class TriageAgentTest {

    @Test
    void writesAReportAndATrace(@TempDir Path out) throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        var calls = new java.util.ArrayDeque<ToolCall>(List.of(
                new ToolCall(null, "search_logs", json.readTree("{\"pattern\":\"No space\"}")),
                new ToolCall(null, "submit_report", json.readTree("""
                        {"summary":"Disk full.","root_cause":"Postgres volume full.","confidence":"medium",
                         "evidence":[{"line":94,"why":"No space left."}],"fix_steps":["Free disk space"]}"""))));
        ChatModel fake = (messages, tools) -> {
            ToolCall c = calls.poll();
            return new ModelTurn("", "thinking about " + c.name(), List.of(c), json.createObjectNode().put("role", "assistant"), 0);
        };

        PrintStream oldOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        int code;
        try {
            System.setOut(new PrintStream(captured, true));
            code = TriageAgent.run(new String[]{"--alert", "holdem 5xx", "--out", out.toString(), "samples/holdem-db-disk-full.log"},
                    Settings.from(java.util.Map.of()), fake);
        } finally {
            System.setOut(oldOut);
        }
        assertEquals(0, code);
        String printed = captured.toString();
        assertTrue(printed.startsWith("# Incident triage: holdem 5xx"));
        assertTrue(printed.contains("**Likely root cause** (confidence: medium): Postgres volume full."));
        assertTrue(printed.contains("could not extend file"));

        List<Path> files;
        try (Stream<Path> s = Files.list(out)) {
            files = s.sorted().toList();
        }
        assertEquals(2, files.size());
        String trace = Files.readString(files.stream().filter(p -> p.toString().endsWith("_trace.md")).findFirst().orElseThrow());
        assertTrue(trace.contains("> thinking about search_logs"));
        assertTrue(trace.contains("**Called** `search_logs`"));
    }

    @Test
    void rejectsBadArguments() throws Exception {
        assertEquals(2, TriageAgent.run(new String[]{}, Settings.from(java.util.Map.of()), null));
        assertEquals(2, TriageAgent.run(new String[]{"--last", "soon", "x.log"}, Settings.from(java.util.Map.of()), null));
    }

    @Test
    void readsDurations() {
        assertEquals(java.time.Duration.ofMinutes(30), TriageAgent.Options.duration("30m"));
        assertEquals(java.time.Duration.ofDays(1), TriageAgent.Options.duration("1d"));
    }
}
