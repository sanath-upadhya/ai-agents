package docsync;

import docsync.llm.ModelReply;
import docsync.llm.OllamaClient;
import docsync.llm.OllamaUnreachable;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OllamaClientTest {

    @Test
    void sendsSettingsAndReadsThinking() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok("""
                {"message": {"role": "assistant", "content": "<think>inline</think>{\\"stale\\": false}",
                 "thinking": "field"}, "done_reason": "stop"}
                """))) {
            OllamaClient client = new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url() + "/"));
            ModelReply r = client.ask("SYS", "USER");
            assertEquals("{\"stale\": false}", r.content());
            assertEquals("field\n\ninline", r.thinking());
            String body = ollama.requests.get(0).body();
            assertEquals("/api/chat", ollama.requests.get(0).pathAndQuery());
            assertTrue(body.contains("\"model\":\"qwen3.8:27b\""));
            assertTrue(body.contains("\"think\":true"));
            assertTrue(body.contains("\"num_ctx\":32768"));
            assertTrue(body.contains("\"role\":\"system\",\"content\":\"SYS\""));
        }
    }

    @Test
    void asksAgainWithoutThinkingIfTheModelCantThink() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (FakeServer ollama = new FakeServer(req -> calls.incrementAndGet() == 1
                ? new FakeServer.Response(400, "{\"error\": \"\\\"some-model\\\" does not support thinking\"}")
                : FakeServer.Response.ok("{\"message\": {\"content\": \"ok\"}}"))) {
            OllamaClient client = new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url()));
            assertEquals("ok", client.ask("s", "u").content());
            assertTrue(ollama.requests.get(1).body().contains("\"think\":false"));
            client.ask("s", "u");
            assertTrue(ollama.requests.get(2).body().contains("\"think\":false"), "remembered for the rest of the run");
        }
    }

    @Test
    void explainsErrors() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> new FakeServer.Response(404, "{\"error\": \"model 'x' not found\"}"))) {
            OllamaClient client = new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url()));
            IOException e = assertThrows(IOException.class, () -> client.ask("s", "u"));
            assertTrue(e.getMessage().contains("DOCS_SYNC_MODEL"));
        }
        OllamaClient nobody = new OllamaClient(Settings.defaults().withOllamaUrl("http://127.0.0.1:9"));
        assertThrows(OllamaUnreachable.class, () -> nobody.ask("s", "u"));
    }

    @Test
    void settingsFromEnvironment() {
        Settings s = Settings.from(java.util.Map.of("REVIEW_MODEL", "a", "DOCS_SYNC_MODEL", "b",
                "DOCS_SYNC_MAX_CANDIDATES", "7", "REVIEW_THINK", "false"));
        assertEquals("b", s.model());
        assertEquals(7, s.maxCandidates());
        assertEquals(false, s.think());
        assertEquals("a", Settings.from(java.util.Map.of("REVIEW_MODEL", "a")).model());
    }
}
