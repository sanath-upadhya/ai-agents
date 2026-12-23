package triage;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import triage.agent.Step;
import triage.agent.Tools;
import triage.agent.TriageLoop;
import triage.llm.OllamaChat;
import triage.logs.LogParser;
import triage.logs.LogStore;
import triage.logs.Redactor;
import triage.report.Evidence;
import triage.report.Report;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the whole agent loop against the Hold'em sample logs, with a scripted fake Ollama. */
class TriageLoopTest {

    static final Path SAMPLE = Path.of("samples/holdem-db-disk-full.log");

    static LogStore sample() throws IOException {
        try (Reader r = Files.newBufferedReader(SAMPLE)) {
            return new LogStore(new LogParser(new Redactor()).parse(r, "sample"));
        }
    }

    static Settings settings(String url, int maxSteps) {
        Map<String, String> env = new HashMap<>();
        env.put("OLLAMA_URL", url);
        env.put("TRIAGE_MAX_STEPS", String.valueOf(maxSteps));
        env.put("TRIAGE_TIMEOUT_SECONDS", "10");
        return Settings.from(env);
    }

    private static final String REPORT = """
            {"summary":"Postgres ran out of disk during the nightly archive job and crashed, so the app returned 5xx.",
             "root_cause":"The Postgres data volume filled up while HandHistoryArchiveJob copied hands into hand_history_archive.",
             "confidence":"high",
             "evidence":[{"line":94,"why":"First error: Postgres can't extend a table file, no space left."},
                         {"line":"#106","why":"Postgres panics writing WAL, also out of space."},
                         {"line":99999,"why":"Made-up line."}],
             "timeline":["03:00 archive job starts","03:04:41 disk full","03:05:05 Postgres crashes"],
             "fix_steps":["Check free space with df -h on the host","Free or grow the volume","Restart Postgres and confirm it accepts connections"],
             "next_checks":["How big is hand_history_archive?"]}
            """;

    @Test
    void investigatesWithToolsThenHandsInACheckedReport() throws Exception {
        try (ScriptedOllama ollama = new ScriptedOllama(List.of(
                ScriptedOllama.tool("error_summary", "{\"min_level\":\"ERROR\"}"),
                ScriptedOllama.tool("search_logs", "{\"pattern\":\"No space left\",\"service\":\"postgres\"}"),
                ScriptedOllama.tool("get_context", "{\"line\":94,\"before\":5,\"after\":3}"),
                ScriptedOllama.tool("submit_report", REPORT)))) {

            LogStore store = sample();
            Tools tools = new Tools(store, 6000);
            List<String> progress = new ArrayList<>();
            TriageLoop loop = new TriageLoop(new OllamaChat(settings(ollama.url(), 12)), 12, 32768, progress::add, null);
            TriageLoop.Outcome out = loop.run(store, tools, "holdem 5xx above 5%", null, null, List.of());
            Report report = out.report();

            assertTrue(report.complete());
            assertEquals("high", report.confidence());
            assertEquals(List.of(94, 106), report.evidence().stream().map(e -> e.line().id()).toList());
            assertTrue(report.evidence().stream().allMatch(Evidence::seenByModel));
            // The quoted evidence is the real log line, not the model's words.
            assertTrue(report.evidence().get(0).line().text().contains("could not extend file"));
            assertTrue(report.notes().stream().anyMatch(n -> n.contains("#99999")));
            assertTrue(report.notes().stream().anyMatch(n -> n.contains("Used 4 of 12 steps")));
            assertEquals(3, report.fixSteps().size());

            assertEquals(4, ollama.calls());
            JsonNode first = ollama.request(0);
            assertEquals("qwen3.8:27b", first.path("model").asText());
            assertTrue(first.path("think").asBoolean());
            assertEquals(32768, first.path("options").path("num_ctx").asInt());
            assertEquals(6, first.path("tools").size());
            assertTrue(first.path("messages").get(1).path("content").asText().contains("holdem 5xx above 5%"));

            // Each later request carries the model's tool call and the tool's answer.
            JsonNode last = ollama.request(3).path("messages");
            JsonNode toolAnswer = last.get(last.size() - 1);
            assertEquals("tool", toolAnswer.path("role").asText());
            assertEquals("get_context", toolAnswer.path("tool_name").asText());
            assertTrue(toolAnswer.path("content").asText().contains("Around line #94"));
            JsonNode assistant = last.get(last.size() - 2);
            assertEquals("assistant", assistant.path("role").asText());
            assertEquals("get_context", assistant.path("tool_calls").get(0).path("function").path("name").asText());

            List<Step> steps = out.steps();
            assertEquals(4, steps.size());
            assertEquals("Let me look at search_logs.", steps.get(1).thinking());
            assertTrue(steps.get(1).result().contains("lines match") || steps.get(1).result().contains("line matches"));
            assertEquals(4, progress.size());
        }
    }

    @Test
    void nudgesOnceThenStopsIfTheModelKeepsTalking() throws Exception {
        try (ScriptedOllama ollama = new ScriptedOllama(List.of(
                ScriptedOllama.text("I think the database is unhappy."),
                ScriptedOllama.text("Definitely the database.")))) {
            LogStore store = sample();
            TriageLoop loop = new TriageLoop(new OllamaChat(settings(ollama.url(), 12)), 12, 32768, s -> { }, null);
            Report report = loop.run(store, new Tools(store, 6000), null, null, null, List.of()).report();

            assertFalse(report.complete());
            assertEquals("Definitely the database.", report.summary());
            assertEquals("low", report.confidence());
            assertEquals(2, ollama.calls());
            JsonNode msgs = ollama.request(1).path("messages");
            assertTrue(msgs.get(msgs.size() - 1).path("content").asText().contains("submit_report"));
        }
    }

    @Test
    void asksForTheReportWhenStepsRunOut() throws Exception {
        try (ScriptedOllama ollama = new ScriptedOllama(List.of(
                ScriptedOllama.tool("list_services", "{}"),
                ScriptedOllama.tool("timeline", "{\"pattern\":\"5xx\"}"),
                ScriptedOllama.tool("submit_report", REPORT)))) {
            LogStore store = sample();
            TriageLoop loop = new TriageLoop(new OllamaChat(settings(ollama.url(), 2)), 2, 32768, s -> { }, null);
            Report report = loop.run(store, new Tools(store, 6000), null, null, null, List.of()).report();

            assertTrue(report.complete());
            assertEquals(3, ollama.calls());
            JsonNode finalRequest = ollama.request(2);
            assertEquals(1, finalRequest.path("tools").size());
            assertEquals("submit_report", finalRequest.path("tools").get(0).path("function").path("name").asText());
            assertTrue(report.notes().stream().anyMatch(n -> n.contains("Used all 2 steps")));
        }
    }

    @Test
    void trimsOlderToolAnswersNearTheContextLimit() throws Exception {
        try (ScriptedOllama ollama = new ScriptedOllama(List.of(
                ScriptedOllama.tool("list_services", "{}", "", 1000),
                ScriptedOllama.tool("error_summary", "{}", "", 2000),
                ScriptedOllama.tool("search_logs", "{\"pattern\":\"ERROR\"}", "", 7500),
                ScriptedOllama.tool("submit_report", REPORT)))) {
            LogStore store = sample();
            List<String> progress = new ArrayList<>();
            TriageLoop loop = new TriageLoop(new OllamaChat(settings(ollama.url(), 12)), 12, 8192, progress::add, null);
            loop.run(store, new Tools(store, 6000), null, null, null, List.of());

            JsonNode msgs = ollama.request(3).path("messages");
            List<String> toolContents = new ArrayList<>();
            msgs.forEach(m -> {
                if ("tool".equals(m.path("role").asText())) {
                    toolContents.add(m.path("content").asText());
                }
            });
            assertEquals(3, toolContents.size());
            assertTrue(toolContents.get(0).startsWith("[Older tool answer removed"));
            assertFalse(toolContents.get(1).startsWith("[Older tool answer removed"));
            assertFalse(toolContents.get(2).startsWith("[Older tool answer removed"));
            assertTrue(progress.stream().anyMatch(p -> p.contains("removed 1 older tool answers")));
        }
    }

    @Test
    void acceptsArgumentsSentAsAJsonString() throws Exception {
        String stringArgs = """
                {"model":"test","message":{"role":"assistant","content":"",
                 "tool_calls":[{"id":"call_1","function":{"name":"search_logs","arguments":"{\\"pattern\\":\\"PANIC\\"}"}}]},"done":true}
                """;
        try (ScriptedOllama ollama = new ScriptedOllama(List.of(stringArgs, ScriptedOllama.tool("submit_report", REPORT)))) {
            LogStore store = sample();
            TriageLoop loop = new TriageLoop(new OllamaChat(settings(ollama.url(), 12)), 12, 32768, s -> { }, null);
            TriageLoop.Outcome out = loop.run(store, new Tools(store, 6000), null, null, null, List.of());
            assertTrue(out.steps().get(0).result().contains("PANIC"));
            JsonNode msgs = ollama.request(1).path("messages");
            assertEquals("call_1", msgs.get(msgs.size() - 1).path("tool_call_id").asText());
        }
    }

    @Test
    void explainsWhenOllamaIsNotRunning() {
        Settings s = settings("http://127.0.0.1:1", 3);
        IOException e = assertThrows(IOException.class,
                () -> new OllamaChat(s).chat(List.of(), null));
        assertTrue(e.getMessage().contains("Is the Ollama app running?"), e.getMessage());
    }

    @Test
    void explainsWhenTheModelCannotCallTools() throws Exception {
        try (FakeServer server = new FakeServer(req -> new FakeServer.Response(400,
                "{\"error\":\"registry.ollama.ai/library/gemma:2b does not support tools\"}"))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaChat(settings(server.url(), 3)).chat(List.of(), null));
            assertTrue(e.getMessage().contains("needs a model that can call tools"), e.getMessage());
        }
    }
}
