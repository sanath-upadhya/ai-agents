package research.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Searches through Ollama's hosted web search API. The model still runs on your Mac; only
 * the search query goes to ollama.com. It needs an API key from your ollama.com account,
 * read from the OLLAMA_API_KEY environment variable.
 */
public class OllamaWebSearch implements SearchTool {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String apiUrl;
    private final String apiKey;

    public OllamaWebSearch(String apiUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("SEARCH_PROVIDER=ollama needs OLLAMA_API_KEY to be set.");
        }
        this.apiUrl = apiUrl;
        this.apiKey = apiKey.strip();
    }

    @Override
    public String name() {
        return "ollama";
    }

    @Override
    public List<SearchResult> search(String query, int maxResults) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode().put("query", query).put("max_results", Math.min(10, maxResults));
        HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new IOException("Ollama's web search refused the API key (" + response.statusCode()
                    + "). Check OLLAMA_API_KEY.");
        }
        if (response.statusCode() != 200) {
            throw new IOException("Ollama's web search answered " + response.statusCode());
        }
        List<SearchResult> results = new ArrayList<>();
        for (JsonNode r : json.readTree(response.body()).path("results")) {
            String url = r.path("url").asText("");
            if (!url.isBlank()) {
                results.add(new SearchResult(r.path("title").asText(""), url, r.path("content").asText("")));
            }
            if (results.size() >= maxResults) {
                break;
            }
        }
        return results;
    }
}
