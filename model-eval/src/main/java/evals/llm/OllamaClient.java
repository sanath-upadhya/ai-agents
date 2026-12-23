package evals.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to Ollama on your Mac. Besides the review itself, it can list the models you have,
 * load one before timing starts, and unload it afterwards so the next model has the memory.
 *
 * Everything goes to localhost. Nothing is sent to GitHub or to a cloud model.
 */
public class OllamaClient {

    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>(.*?)</think>");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final ModelSettings settings;

    public OllamaClient(ModelSettings settings) {
        this.settings = settings;
    }

    /** Names of the models Ollama has, as `ollama list` shows them (for example "qwen3.8:27b"). */
    public Set<String> installedModels() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri("/api/tags")).timeout(Duration.ofSeconds(30)).GET().build();
        JsonNode answer = send(request);
        Set<String> names = new LinkedHashSet<>();
        for (JsonNode m : answer.path("models")) {
            names.add(m.path("name").asText());
        }
        return names;
    }

    /** True when the model is installed. "llama3" matches "llama3:latest", as in Ollama itself. */
    public static boolean isInstalled(String model, Set<String> installed) {
        return installed.contains(model) || (!model.contains(":") && installed.contains(model + ":latest"));
    }

    /** Loads the model into memory (an empty chat does that) and returns how long it took. */
    public long load(String model) throws IOException, InterruptedException {
        long start = System.nanoTime();
        ObjectNode body = json.createObjectNode().put("model", model);
        body.putArray("messages");
        send(post("/api/chat", body, settings.timeoutSec()));
        return (System.nanoTime() - start) / 1_000_000;
    }

    /** Frees the model's memory, so the next model doesn't have to share it. */
    public void unload(String model) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode().put("model", model).put("keep_alive", 0);
        body.putArray("messages");
        send(post("/api/chat", body, 60));
    }

    /** Asks the model for one review. */
    public ModelAnswer review(String model, String systemPrompt, String userMessage) throws IOException, InterruptedException {
        try {
            return ask(model, systemPrompt, userMessage, settings.think());
        } catch (IOException e) {
            // Some models can't think. Ask again without it rather than failing every case.
            if (settings.think() && e.getMessage() != null && e.getMessage().contains("does not support thinking")) {
                return ask(model, systemPrompt, userMessage, false);
            }
            throw e;
        }
    }

    private ModelAnswer ask(String model, String systemPrompt, String userMessage, boolean think)
            throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("model", model);
        body.put("stream", false);
        body.put("think", think);
        body.putArray("messages")
                .add(json.createObjectNode().put("role", "system").put("content", systemPrompt))
                .add(json.createObjectNode().put("role", "user").put("content", userMessage));
        ObjectNode options = body.putObject("options")
                .put("num_ctx", settings.contextTokens())
                .put("temperature", settings.temperature())
                .put("top_p", settings.topP())
                .put("top_k", settings.topK());
        if (settings.seed() != null) {
            options.put("seed", settings.seed());
        }

        long start = System.nanoTime();
        JsonNode answer = send(post("/api/chat", body, settings.timeoutSec()));
        long wall = (System.nanoTime() - start) / 1_000_000;

        ModelStats stats = new ModelStats(
                answer.path("prompt_eval_count").asLong(0),
                answer.path("eval_count").asLong(0),
                wall,
                answer.path("load_duration").asLong(0) / 1_000_000,
                answer.path("eval_duration").asLong(0) / 1_000_000);

        String content = answer.path("message").path("content").asText("");
        StringBuilder thinking = new StringBuilder(answer.path("message").path("thinking").asText("").strip());
        Matcher m = THINK_BLOCK.matcher(content);
        while (m.find()) {
            thinking.append(thinking.isEmpty() ? "" : "\n\n").append(m.group(1).strip());
        }
        content = THINK_BLOCK.matcher(content).replaceAll("").strip();
        return new ModelAnswer(content, thinking.toString(), stats, think);
    }

    private HttpRequest post(String path, ObjectNode body, int timeoutSec) throws IOException {
        return HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
    }

    private JsonNode send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (ConnectException e) {
            throw new IOException("Couldn't reach Ollama at " + settings.ollamaUrl()
                    + ". Is the Ollama app running? (Try: ollama list)", e);
        }
        String text = response.body() == null ? "" : response.body();
        JsonNode answer;
        try {
            answer = json.readTree(text.isBlank() ? "{}" : text);
        } catch (IOException e) {
            throw new IOException("Ollama sent something that isn't JSON (status " + response.statusCode() + ")", e);
        }
        if (response.statusCode() != 200) {
            throw new IOException("Ollama answered " + response.statusCode() + ": " + answer.path("error").asText(text));
        }
        return answer;
    }

    private URI uri(String path) {
        return URI.create(settings.ollamaUrl().replaceAll("/+$", "") + path);
    }
}
