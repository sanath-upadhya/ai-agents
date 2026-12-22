package reviewer.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import reviewer.Settings;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Calls the model through Ollama's own API on your Mac (POST /api/chat).
 *
 * Nothing leaves your computer: the request goes to localhost, and Ollama runs the model
 * on the Mac's GPU. Ollama's native API is used rather than its OpenAI-style one because
 * it lets us set two things that matter here:
 * <ul>
 *   <li>{@code num_ctx}: how much text the model may read. Ollama's default is small,
 *       and a diff that doesn't fit gets silently cut off.</li>
 *   <li>{@code think}: whether the model reasons before answering.</li>
 * </ul>
 */
public class OllamaClient implements LocalModel {

    /** Some model builds put their reasoning inline as &lt;think&gt;...&lt;/think&gt;; we drop it. */
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>.*?</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;

    public OllamaClient(Settings settings) {
        this.settings = settings;
    }

    @Override
    public String chat(String systemPrompt, String userMessage) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", false);
        body.put("think", settings.think());
        body.putArray("messages")
                .add(json.createObjectNode().put("role", "system").put("content", systemPrompt))
                .add(json.createObjectNode().put("role", "user").put("content", userMessage));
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

        JsonNode answer = json.readTree(response.body());
        if (response.statusCode() != 200) {
            String error = answer.path("error").asText(response.body());
            if (error.contains("not found")) {
                error += ". Check the name with `ollama list`, or set REVIEW_MODEL.";
            }
            throw new IOException("Ollama answered " + response.statusCode() + ": " + error);
        }
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this answer may be cut short.");
        }
        String content = answer.path("message").path("content").asText("");
        return THINK_BLOCK.matcher(content).replaceAll("").strip();
    }
}
