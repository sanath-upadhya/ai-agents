package qa.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import qa.Settings;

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
 * Talks to Ollama on your Mac. Nothing leaves your computer: every request goes to localhost.
 *
 * Two endpoints:
 * <ul>
 *   <li>{@code POST /api/embed}: turns pieces of code (and questions) into vectors, using a
 *       small embedding model such as nomic-embed-text.</li>
 *   <li>{@code POST /api/chat} with {@code tools}: the answering model reads the conversation
 *       and either answers or asks for tools to be run (search the code, open a file, ...).</li>
 * </ul>
 */
public class OllamaClient implements ChatModel, Embedder {

    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;

    public OllamaClient(Settings settings) {
        this.settings = settings;
    }

    @Override
    public List<float[]> embed(List<String> texts) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.embedModel());
        ArrayNode input = body.putArray("input");
        texts.forEach(input::add);
        body.put("truncate", true); // a piece longer than the model's window is cut, not refused

        JsonNode answer = post("/api/embed", body, "QA_EMBED_MODEL", settings.embedModel());
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode e : answer.path("embeddings")) {
            float[] v = new float[e.size()];
            for (int i = 0; i < v.length; i++) {
                v[i] = (float) e.get(i).asDouble();
            }
            vectors.add(v);
        }
        return vectors;
    }

    @Override
    public ChatReply chat(List<ObjectNode> messages, ArrayNode tools) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", false);
        body.put("think", settings.think());
        ArrayNode list = body.putArray("messages");
        messages.forEach(list::add);
        if (tools != null && !tools.isEmpty()) {
            body.set("tools", tools);
        }
        body.putObject("options")
                .put("num_ctx", settings.contextTokens())
                .put("temperature", settings.temperature())
                .put("top_p", settings.topP())
                .put("top_k", settings.topK());

        JsonNode answer = post("/api/chat", body, "QA_MODEL", settings.model());
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this reply may be cut short.");
        }
        ObjectNode message = answer.path("message").isObject()
                ? (ObjectNode) answer.get("message") : json.createObjectNode().put("role", "assistant");
        return parseReply(message);
    }

    /** Reads content, thinking and tool calls out of an assistant message. */
    ChatReply parseReply(ObjectNode message) throws JsonProcessingException {
        String content = message.path("content").asText("");
        StringBuilder thinking = new StringBuilder(message.path("thinking").asText(""));
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            thinking.append(thinking.isEmpty() ? "" : "\n\n").append(m.group(1).strip());
        }
        content = THINK_BLOCK.matcher(content).replaceAll("").strip();

        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode fn = call.path("function");
            JsonNode args = fn.path("arguments");
            if (args.isTextual()) {
                // Some models send the arguments as a JSON string instead of an object.
                args = args.asText().isBlank() ? json.createObjectNode() : json.readTree(args.asText());
            }
            calls.add(new ToolCall(fn.path("name").asText(), args.isMissingNode() ? json.createObjectNode() : args));
        }
        return new ChatReply(content, thinking.toString().strip(), calls, message);
    }

    private JsonNode post(String endpoint, ObjectNode body, String settingName, String model)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.ollamaUrl().replaceAll("/+$", "") + endpoint))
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
            throw new IOException("Ollama took longer than " + settings.requestTimeoutSec()
                    + " seconds to answer. Raise QA_TIMEOUT_SECONDS, or try a smaller model.", e);
        }
        JsonNode answer;
        try {
            answer = json.readTree(response.body().isBlank() ? "{}" : response.body());
        } catch (JsonProcessingException e) {
            throw new IOException("Ollama sent something that isn't JSON (status " + response.statusCode() + ").", e);
        }
        if (response.statusCode() != 200) {
            String error = answer.path("error").asText(response.body());
            if (error.contains("does not support tools")) {
                throw new ToolsNotSupported(error);
            }
            if (error.contains("not found")) {
                error += ". Pull it with `ollama pull " + model + "`, or set " + settingName + " to a model you have (`ollama list`).";
            }
            throw new IOException("Ollama answered " + response.statusCode() + ": " + error);
        }
        return answer;
    }
}
