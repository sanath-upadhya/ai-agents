package releasenotes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import releasenotes.llm.ModelReply;
import releasenotes.llm.OllamaClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OllamaClientTest {

    static Settings settingsFor(String ollamaUrl) {
        return Settings.from(Map.of("OLLAMA_URL", ollamaUrl, "NOTES_MODEL", "test-model",
                "NOTES_CONTEXT_TOKENS", "16384"));
    }

    @Test
    void sendsTheRightRequestAndDropsInlineThinking() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok("""
                {"model":"test-model","message":{"role":"assistant",
                 "content":"<think>let me look</think>{\\"summary\\":\\"ok\\",\\"findings\\":[]}",
                 "thinking":"separate reasoning field"},"done":true,"done_reason":"stop"}"""))) {

            ModelReply reply = new OllamaClient(settingsFor(ollama.url())).chat("system text", "user text");
            assertEquals("{\"summary\":\"ok\",\"findings\":[]}", reply.content());
            assertEquals("separate reasoning field\n\nlet me look", reply.thinking(),
                    "keeps both the thinking field and any inline <think> block");

            FakeServer.Request req = ollama.requests.get(0);
            assertEquals("POST", req.method());
            assertEquals("/api/chat", req.pathAndQuery());
            JsonNode body = new ObjectMapper().readTree(req.body());
            assertEquals("test-model", body.path("model").asText());
            assertFalse(body.path("stream").asBoolean(true));
            assertTrue(body.path("think").asBoolean());
            assertEquals(16384, body.path("options").path("num_ctx").asInt());
            assertEquals(0.95, body.path("options").path("top_p").asDouble(), 1e-9);
            assertEquals(20, body.path("options").path("top_k").asInt());
            assertEquals("system", body.path("messages").get(0).path("role").asText());
            assertEquals("user text", body.path("messages").get(1).path("content").asText());
        }
    }

    @Test
    void explainsAMissingModel() throws Exception {
        try (FakeServer ollama = new FakeServer(req ->
                new FakeServer.Response(404, "{\"error\":\"model 'test-model' not found\"}"))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaClient(settingsFor(ollama.url())).chat("s", "u"));
            assertTrue(e.getMessage().contains("ollama list"), e.getMessage());
        }
    }

    @Test
    void explainsWhenOllamaIsNotRunning() throws Exception {
        String deadUrl;
        try (FakeServer gone = new FakeServer(req -> FakeServer.Response.ok("{}"))) {
            deadUrl = gone.url();
        } // closed: nothing listens there now
        IOException e = assertThrows(IOException.class,
                () -> new OllamaClient(settingsFor(deadUrl)).chat("s", "u"));
        assertTrue(e.getMessage().contains("Is the Ollama app running"), e.getMessage());
    }

    @Test
    void streamsThinkingLiveWhenAsked() throws Exception {
        String ndjson = String.join("\n",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"thinking\":\"First I read \"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"thinking\":\"the diff.\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"summary\\\":\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\\\"ok\\\",\\\"findings\\\":[]}\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true,\"done_reason\":\"stop\"}");
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok(ndjson))) {
            List<String> printed = new ArrayList<>();
            ModelReply reply = new OllamaClient(settingsFor(ollama.url()), printed::add).chat("s", "u");

            assertTrue(new ObjectMapper().readTree(ollama.requests.get(0).body()).path("stream").asBoolean(),
                    "asks Ollama to stream");
            assertEquals("{\"summary\":\"ok\",\"findings\":[]}", reply.content());
            assertEquals("First I read the diff.", reply.thinking());
            assertEquals(List.of("\n--- Model thinking ---\n", "First I read ", "the diff.", "\n--- End of thinking ---\n"),
                    printed, "thinking is printed piece by piece as it arrives");
        }
    }

    @Test
    void doesNotStreamWithoutTheFlag() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok(
                "{\"message\":{\"content\":\"ok\"},\"done\":true}"))) {
            ModelReply reply = new OllamaClient(settingsFor(ollama.url())).chat("s", "u");
            assertFalse(new ObjectMapper().readTree(ollama.requests.get(0).body()).path("stream").asBoolean(true));
            assertEquals("", reply.thinking());
            assertFalse(reply.hasThinking());
        }
    }

    @Test
    void reportsAnErrorThatArrivesMidStream() throws Exception {
        String ndjson = "{\"message\":{\"thinking\":\"hmm\"},\"done\":false}\n{\"error\":\"out of memory\"}";
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok(ndjson))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaClient(settingsFor(ollama.url()), text -> { }).chat("s", "u"));
            assertTrue(e.getMessage().contains("out of memory"), e.getMessage());
        }
    }
}
