package testwriter.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import testwriter.Settings;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to the model through Ollama's own chat API on your Mac (POST /api/chat), with tools.
 *
 * Nothing leaves your computer: the request goes to localhost. Each request sends the whole
 * conversation so far plus the list of tools. The model answers either with text or with
 * one or more tool calls ({@code message.tool_calls}); the program runs the tools and sends
 * the results back as {@code role: "tool"} messages in the next request.
 *
 * Like the other agents in this repo, it sets {@code num_ctx} (Ollama's default context is
 * small, and a conversation that doesn't fit gets silently cut off) and {@code think}.
 */
public class OllamaClient implements ChatModel {

    /** Some model builds put their reasoning inline as &lt;think&gt;...&lt;/think&gt; instead of in its own field. */
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;

    public OllamaClient(Settings settings) {
        this.settings = settings;
    }

    @Override
    public AssistantTurn chat(List<ChatMessage> messages, List<ToolSpec> tools) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", false);
        body.put("think", settings.think());
        ArrayNode out = body.putArray("messages");
        for (ChatMessage m : messages) {
            out.add(toJson(m));
        }
        ArrayNode toolList = body.putArray("tools");
        for (ToolSpec t : tools) {
            ObjectNode fn = json.createObjectNode()
                    .put("name", t.name())
                    .put("description", t.description());
            fn.set("parameters", t.parameters());
            toolList.add(json.createObjectNode().put("type", "function").set("function", fn));
        }
        body.putObject("options")
                .put("num_ctx", settings.contextTokens())
                .put("temperature", settings.temperature())
                .put("top_p", settings.topP())
                .put("top_k", settings.topK());

        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.ollamaUrl().replaceAll("/+$", "") + "/api/chat"))
                .timeout(Duration.ofSeconds(settings.requestTimeoutSec()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (ConnectException e) {
            throw new IOException("Couldn't reach Ollama at " + settings.ollamaUrl()
                    + ". Is the Ollama app running? (Try: ollama list)", e);
        }
        JsonNode answer = response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
        if (response.statusCode() != 200) {
            String error = answer.path("error").asText(response.body());
            if (error.contains("not found")) {
                error += ". Check the name with `ollama list`, or set TEST_WRITER_MODEL.";
            } else if (error.contains("does not support tools")) {
                error += ". This agent needs a model that can call tools, such as qwen3.8:27b.";
            }
            throw new IOException("Ollama answered " + response.statusCode() + ": " + error);
        }
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this reply may be cut short.");
        }
        AssistantTurn turn = parse(answer.path("message"));
        // Ollama reports real token counts at the top level; surface them so
        // the control plane meters tokens honestly instead of estimating.
        return new AssistantTurn(turn.content(), turn.thinking(), turn.toolCalls(),
                answer.path("prompt_eval_count").asLong(0), answer.path("eval_count").asLong(0));
    }

    private ObjectNode toJson(ChatMessage m) {
        ObjectNode node = json.createObjectNode().put("role", m.role()).put("content", m.content());
        if (!m.toolCalls().isEmpty()) {
            ArrayNode calls = node.putArray("tool_calls");
            for (ToolCall c : m.toolCalls()) {
                ObjectNode fn = json.createObjectNode().put("name", c.name());
                fn.set("arguments", c.arguments());
                calls.add(json.createObjectNode().set("function", fn));
            }
        }
        if (m.toolName() != null) {
            node.put("tool_name", m.toolName());
        }
        return node;
    }

    AssistantTurn parse(JsonNode message) throws IOException {
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode fn = call.path("function");
            JsonNode args = fn.path("arguments");
            if (args.isTextual()) {
                // Some models send the arguments as a JSON string rather than an object.
                String text = args.asText().strip();
                args = text.isEmpty() ? json.createObjectNode() : json.readTree(text);
            }
            calls.add(new ToolCall(fn.path("name").asText(""), args.isObject() ? (ObjectNode) args : null));
        }
        String content = message.path("content").asText("");
        StringBuilder thinking = new StringBuilder(message.path("thinking").asText("").strip());
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            if (!thinking.isEmpty()) {
                thinking.append("\n\n");
            }
            thinking.append(m.group(1).strip());
        }
        return new AssistantTurn(THINK_BLOCK.matcher(content).replaceAll("").strip(), thinking.toString(), calls);
    }
}
