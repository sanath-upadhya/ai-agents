package evals;

import evals.llm.ModelAnswer;
import evals.llm.ModelSettings;
import evals.llm.OllamaClient;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OllamaClientTest {

    private static ModelSettings settings(String url) {
        return ModelSettings.from(Map.of("OLLAMA_URL", url, "EVAL_SEED", "7"));
    }

    @Test
    void readsTheAnswerThinkingAndOllamasTimings() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok("""
                {"message": {"role": "assistant", "content": "<think>extra</think>{\\"findings\\": []}",
                             "thinking": "first I read the diff"},
                 "prompt_eval_count": 1200, "eval_count": 300,
                 "load_duration": 2000000000, "eval_duration": 6000000000, "done": true}"""))) {
            ModelAnswer a = new OllamaClient(settings(ollama.url())).review("m", "sys", "user");
            assertEquals("{\"findings\": []}", a.content());
            assertEquals("first I read the diff\n\nextra", a.thinking());
            assertEquals(1200, a.stats().promptTokens());
            assertEquals(300, a.stats().outputTokens());
            assertEquals(2000, a.stats().loadMillis());
            assertEquals(50.0, a.stats().outputTokensPerSecond(), 0.001);
            assertTrue(a.thinkingUsed());

            String body = ollama.requests.get(0).body();
            assertTrue(body.contains("\"think\":true"), body);
            assertTrue(body.contains("\"seed\":7"), body);
            assertTrue(body.contains("\"num_ctx\":32768"), body);
            assertTrue(body.contains("\"stream\":false"), body);
        }
    }

    @Test
    void asksAgainWithoutThinkingWhenTheModelCantThink() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> req.body().contains("\"think\":true")
                ? new FakeServer.Response(400, "{\"error\": \"\\\"m\\\" does not support thinking\"}")
                : FakeServer.Response.ok("{\"message\": {\"content\": \"{}\"}, \"eval_count\": 5}"))) {
            ModelAnswer a = new OllamaClient(settings(ollama.url())).review("m", "sys", "user");
            assertFalse(a.thinkingUsed());
            assertEquals(2, ollama.requests.size());
        }
    }

    @Test
    void listsInstalledModelsAndMatchesLatest() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok("""
                {"models": [{"name": "qwen3.8:27b"}, {"name": "llama3:latest"}]}"""))) {
            Set<String> installed = new OllamaClient(settings(ollama.url())).installedModels();
            assertTrue(OllamaClient.isInstalled("qwen3.8:27b", installed));
            assertTrue(OllamaClient.isInstalled("llama3", installed));
            assertFalse(OllamaClient.isInstalled("qwen3.8", installed));
            assertEquals("/api/tags", ollama.requests.get(0).pathAndQuery());
        }
    }

    @Test
    void explainsAnOllamaError() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> new FakeServer.Response(500, "{\"error\": \"out of memory\"}"))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaClient(settings(ollama.url())).review("m", "s", "u"));
            assertTrue(e.getMessage().contains("out of memory"), e.getMessage());
        }
    }

    @Test
    void unloadAsksOllamaToFreeTheMemoryNow() throws Exception {
        try (FakeServer ollama = new FakeServer(req -> FakeServer.Response.ok("{\"done\": true}"))) {
            new OllamaClient(settings(ollama.url())).unload("m");
            assertTrue(ollama.requests.get(0).body().contains("\"keep_alive\":0"));
        }
    }
}
