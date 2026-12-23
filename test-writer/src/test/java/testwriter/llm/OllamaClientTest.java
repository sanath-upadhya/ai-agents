package testwriter.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;
import testwriter.FakeServer;
import testwriter.Settings;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OllamaClientTest {

    private final ObjectMapper json = new ObjectMapper();

    private static final ToolSpec RUN = new ToolSpec("run_tests", "Run the tests",
            JsonNodeFactory.instance.objectNode().put("type", "object"));

    @Test
    void sendsToolsAndHistoryAndReadsToolCalls() throws Exception {
        String answer = """
                {"model":"qwen3.8:27b","done":true,"message":{"role":"assistant","content":"",
                 "thinking":"I should read the class first.",
                 "tool_calls":[{"function":{"name":"read_file","arguments":{"path":"pom.xml"}}},
                               {"function":{"name":"run_tests","arguments":"{}"}}]}}
                """;
        try (FakeServer ollama = new FakeServer(r -> FakeServer.Response.ok(answer))) {
            OllamaClient client = new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url()));
            List<ChatMessage> history = List.of(
                    ChatMessage.system("sys"),
                    ChatMessage.user("hi"),
                    ChatMessage.assistant("", List.of(new ToolCall("run_tests", null))),
                    ChatMessage.tool("run_tests", "Run 1 of 6: all 3 tests passed."));
            AssistantTurn turn = client.chat(history, List.of(RUN));

            assertEquals("I should read the class first.", turn.thinking());
            assertEquals(2, turn.toolCalls().size());
            assertEquals("read_file", turn.toolCalls().get(0).name());
            assertEquals("pom.xml", turn.toolCalls().get(0).arg("path"));
            assertEquals("run_tests", turn.toolCalls().get(1).name());

            JsonNode sent = json.readTree(ollama.requests.get(0).body());
            assertEquals("/api/chat", ollama.requests.get(0).pathAndQuery());
            assertEquals("qwen3.8:27b", sent.path("model").asText());
            assertEquals(false, sent.path("stream").asBoolean(true));
            assertEquals(32768, sent.path("options").path("num_ctx").asInt());
            assertEquals("function", sent.path("tools").get(0).path("type").asText());
            assertEquals("run_tests", sent.path("tools").get(0).path("function").path("name").asText());
            JsonNode messages = sent.path("messages");
            assertEquals("run_tests", messages.get(2).path("tool_calls").get(0).path("function").path("name").asText());
            assertTrue(messages.get(2).path("tool_calls").get(0).path("function").path("arguments").isObject());
            assertEquals("tool", messages.get(3).path("role").asText());
            assertEquals("run_tests", messages.get(3).path("tool_name").asText());
        }
    }

    @Test
    void movesInlineThinkingOutOfTheAnswer() throws Exception {
        String answer = "{\"message\":{\"role\":\"assistant\",\"content\":\"<think>hmm</think>Done.\"}}";
        try (FakeServer ollama = new FakeServer(r -> FakeServer.Response.ok(answer))) {
            AssistantTurn turn = new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url())).chat(List.of(), List.of());
            assertEquals("Done.", turn.content());
            assertEquals("hmm", turn.thinking());
            assertTrue(turn.toolCalls().isEmpty());
        }
    }

    @Test
    void explainsAMissingModelOrOneWithoutTools() throws Exception {
        try (FakeServer ollama = new FakeServer(r -> new FakeServer.Response(404, "{\"error\":\"model 'qwen3.8:27b' not found\"}"))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url())).chat(List.of(), List.of(RUN)));
            assertTrue(e.getMessage().contains("ollama list"), e.getMessage());
        }
        try (FakeServer ollama = new FakeServer(r -> new FakeServer.Response(400, "{\"error\":\"registry.ollama.ai/library/tiny does not support tools\"}"))) {
            IOException e = assertThrows(IOException.class,
                    () -> new OllamaClient(Settings.defaults().withOllamaUrl(ollama.url())).chat(List.of(), List.of(RUN)));
            assertTrue(e.getMessage().contains("can call tools"), e.getMessage());
        }
    }
}
