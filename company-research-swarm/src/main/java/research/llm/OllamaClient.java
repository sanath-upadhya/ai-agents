package research.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import research.Settings;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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
 *
 * The model's reasoning comes back in a separate "thinking" field, apart from the answer.
 * The client keeps it, so the program can save it. If you give it a {@code liveThinking}
 * printer (the --show-thinking flag), it asks Ollama to stream the reply piece by piece
 * and prints the thinking as it arrives, so you can watch the model work.
 */
public class OllamaClient implements LocalModel {

    /** Some model builds put their reasoning inline as &lt;think&gt;...&lt;/think&gt; instead of in its own field. */
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;
    private final Consumer<String> liveThinking;

    /** Waits for the whole reply, prints nothing while the model works. */
    public OllamaClient(Settings settings) {
        this(settings, null);
    }

    /**
     * @param liveThinking where to print the model's thinking as it streams in, or null to
     *                     wait for the whole reply quietly
     */
    public OllamaClient(Settings settings, Consumer<String> liveThinking) {
        this.settings = settings;
        this.liveThinking = liveThinking;
    }

    @Override
    public ModelReply chat(String systemPrompt, String userMessage) throws IOException, InterruptedException {
        boolean stream = liveThinking != null;
        ObjectNode body = json.createObjectNode();
        body.put("model", settings.model());
        body.put("stream", stream);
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

        try {
            return stream ? streamed(request) : whole(request);
        } catch (ConnectException e) {
            throw new IOException("Couldn't reach Ollama at " + settings.ollamaUrl()
                    + ". Is the Ollama app running? (Try: ollama list)", e);
        }
    }

    /** One request, one JSON answer. */
    private ModelReply whole(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode answer = json.readTree(response.body());
        if (response.statusCode() != 200) {
            throw failure(response.statusCode(), answer, response.body());
        }
        warnIfCutShort(answer);
        JsonNode message = answer.path("message");
        return split(message.path("content").asText(""), message.path("thinking").asText(""))
                .withTokens(answer.path("prompt_eval_count").asLong(0),
                        answer.path("eval_count").asLong(0));
    }

    /**
     * Streaming: Ollama sends one small JSON object per line, each holding the next few
     * words of thinking or of the answer, and a last one with "done": true.
     */
    private ModelReply streamed(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        StringBuilder content = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        boolean printedAny = false;
        long promptTokens = 0;
        long completionTokens = 0;

        try (Stream<String> lines = response.body()) {
            if (response.statusCode() != 200) {
                String text = String.join("\n", (Iterable<String>) lines::iterator);
                throw failure(response.statusCode(), json.readTree(text.isBlank() ? "{}" : text), text);
            }
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next();
                if (line.isBlank()) {
                    continue;
                }
                JsonNode part = json.readTree(line);
                if (part.hasNonNull("error")) {
                    throw new IOException("Ollama stopped with an error: " + part.get("error").asText());
                }
                String think = part.path("message").path("thinking").asText("");
                if (!think.isEmpty()) {
                    if (!printedAny) {
                        liveThinking.accept("\n--- Model thinking ---\n");
                        printedAny = true;
                    }
                    liveThinking.accept(think);
                    thinking.append(think);
                }
                content.append(part.path("message").path("content").asText(""));
                if (part.path("done").asBoolean(false)) {
                    warnIfCutShort(part);
                    promptTokens = part.path("prompt_eval_count").asLong(0);
                    completionTokens = part.path("eval_count").asLong(0);
                }
            }
        }
        if (printedAny) {
            liveThinking.accept("\n--- End of thinking ---\n");
        }
        return split(content.toString(), thinking.toString()).withTokens(promptTokens, completionTokens);
    }

    /** Moves any inline &lt;think&gt; blocks out of the answer and into the thinking. */
    static ModelReply split(String content, String thinking) {
        StringBuilder allThinking = new StringBuilder(thinking == null ? "" : thinking.strip());
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            if (!allThinking.isEmpty()) {
                allThinking.append("\n\n");
            }
            allThinking.append(m.group(1).strip());
        }
        return new ModelReply(THINK_BLOCK.matcher(content).replaceAll("").strip(), allThinking.toString());
    }

    private static IOException failure(int status, JsonNode answer, String raw) {
        String error = answer.path("error").asText(raw);
        if (error.contains("not found")) {
            error += ". Check the name with `ollama list`, or set RESEARCH_MODEL.";
        }
        return new IOException("Ollama answered " + status + ": " + error);
    }

    private static void warnIfCutShort(JsonNode answer) {
        if ("length".equals(answer.path("done_reason").asText())) {
            System.err.println("  Warning: the model hit its output limit, so this answer may be cut short.");
        }
    }
}
