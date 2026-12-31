package docsync.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import docsync.Settings;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to the model through Ollama's own chat API on your Mac (POST /api/chat).
 *
 * Nothing leaves your computer: the request goes to localhost. Like the other agents in this
 * repo it sets {@code num_ctx} (Ollama's default context is small, and a prompt that doesn't
 * fit gets silently cut off) and {@code think}. If the model can't think, it asks again with
 * thinking off and remembers that for the rest of the run.
 */
public class OllamaClient implements ChatModel {

    /** Some model builds put their reasoning inline as &lt;think&gt;...&lt;/think&gt; instead of in its own field. */
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;
    private boolean think;

    public OllamaClient(Settings settings) {
        this.settings = settings;
        this.think = settings.think();
    }

    @Override
    public String name() {
        return settings.model();
    }

    @Override
    public ModelReply ask(String system, String user) throws IOException, InterruptedException {
        try {
            return send(system, user);
        } catch (ThinkingNotSupported e) {
            System.err.println("  " + settings.model() + " can't think, so asking again with thinking off.");
            think = false;
            return send(system, user);
        }
    }

    private ModelReply send(String system, String user) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", false);
        body.put("think", think);
        body.putArray("messages")
                .add(json.createObjectNode().put("role", "system").put("content", system))
                .add(json.createObjectNode().put("role", "user").put("content", user));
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
            throw new OllamaUnreachable("Couldn't reach Ollama at " + settings.ollamaUrl()
                    + ". Is the Ollama app running? (Try: ollama list)", e);
        }
        JsonNode answer = response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
        if (response.statusCode() != 200) {
            String error = answer.path("error").asText(response.body());
            if (think && error.contains("does not support thinking")) {
                throw new ThinkingNotSupported();
            }
            if (error.contains("not found")) {
                error += ". Check the name with `ollama list`, or set DOCS_SYNC_MODEL.";
            }
            throw new IOException("Ollama answered " + response.statusCode() + ": " + error);
        }
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this answer may be cut short.");
        }
        ModelReply reply = parse(answer.path("message"));
        // Ollama reports real token counts at the top level; surface them so
        // the control plane meters tokens honestly instead of estimating.
        return new ModelReply(reply.content(), reply.thinking(),
                answer.path("prompt_eval_count").asLong(0), answer.path("eval_count").asLong(0));
    }

    static ModelReply parse(JsonNode message) {
        String content = message.path("content").asText("");
        StringBuilder thinking = new StringBuilder(message.path("thinking").asText("").strip());
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            if (!thinking.isEmpty()) {
                thinking.append("\n\n");
            }
            thinking.append(m.group(1).strip());
        }
        return new ModelReply(THINK_BLOCK.matcher(content).replaceAll("").strip(), thinking.toString());
    }

    private static final class ThinkingNotSupported extends IOException {
    }
}
