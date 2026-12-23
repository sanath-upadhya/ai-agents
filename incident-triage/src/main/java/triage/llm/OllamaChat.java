package triage.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import triage.Settings;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to the model through Ollama's own chat API on your Mac (POST /api/chat), with tools.
 *
 * Each call sends the whole conversation plus the list of tools. The model answers either
 * with text or with "tool_calls": the tools it wants run and their arguments. The program
 * runs those tools itself and sends the results back as "tool" messages on the next call.
 * The model never runs anything: it can only ask.
 *
 * Nothing leaves your computer: the request goes to localhost.
 */
public class OllamaChat implements ChatModel {

    /** Some model builds put their reasoning inline as &lt;think&gt;...&lt;/think&gt; instead of in its own field. */
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;

    public OllamaChat(Settings settings) {
        this.settings = settings;
    }

    @Override
    public ModelTurn chat(List<ObjectNode> messages, ArrayNode tools) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", false);
        body.put("think", settings.think());
        ArrayNode msgs = body.putArray("messages");
        messages.forEach(msgs::add);
        if (tools != null && !tools.isEmpty()) {
            body.set("tools", tools);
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
        } catch (HttpTimeoutException e) {
            throw new IOException("The model took longer than " + settings.requestTimeoutSec()
                    + " seconds on one step. Raise TRIAGE_TIMEOUT_SECONDS, or try a faster model.", e);
        }
        JsonNode answer = json.readTree(response.body().isBlank() ? "{}" : response.body());
        if (response.statusCode() != 200) {
            String error = answer.path("error").asText(response.body());
            if (error.contains("does not support tools")) {
                error += ". This agent needs a model that can call tools, like qwen3.8:27b.";
            } else if (error.contains("not found")) {
                error += ". Check the name with `ollama list`, or set TRIAGE_MODEL.";
            }
            throw new IOException("Ollama answered " + response.statusCode() + ": " + error);
        }
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this step may be cut short.");
        }

        JsonNode raw = answer.path("message");
        ObjectNode message = raw.isObject() ? ((ObjectNode) raw).deepCopy() : json.createObjectNode();
        message.put("role", "assistant");

        String content = message.path("content").asText("");
        StringBuilder thinking = new StringBuilder(message.path("thinking").asText("").strip());
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            if (!thinking.isEmpty()) {
                thinking.append("\n\n");
            }
            thinking.append(m.group(1).strip());
        }
        content = THINK_BLOCK.matcher(content).replaceAll("").strip();

        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode fn = call.path("function");
            JsonNode args = fn.path("arguments");
            if (args.isTextual()) {
                // OpenAI-style models send arguments as a JSON string.
                try {
                    args = json.readTree(args.asText());
                } catch (IOException e) {
                    args = json.createObjectNode().put("_unparsed", args.asText());
                }
            }
            if (args.isMissingNode() || args.isNull()) {
                args = json.createObjectNode();
            }
            calls.add(new ToolCall(call.path("id").asText(null), fn.path("name").asText(""), args));
        }
        return new ModelTurn(content, thinking.toString(), calls, message, answer.path("prompt_eval_count").asInt(0));
    }
}
