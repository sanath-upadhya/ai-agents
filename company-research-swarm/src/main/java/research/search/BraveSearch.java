package research.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Searches through the Brave Search API. You need your own API key from Brave, read from
 * the BRAVE_API_KEY environment variable, never from a file in the repo.
 */
public class BraveSearch implements SearchTool {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String apiUrl;
    private final String apiKey;

    public BraveSearch(String apiUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("SEARCH_PROVIDER=brave needs BRAVE_API_KEY to be set.");
        }
        this.apiUrl = apiUrl.replaceAll("/+$", "");
        this.apiKey = apiKey.strip();
    }

    @Override
    public String name() {
        return "brave";
    }

    @Override
    public List<SearchResult> search(String query, int maxResults) throws IOException, InterruptedException {
        URI uri = URI.create(apiUrl + "/res/v1/web/search?count=" + Math.min(20, maxResults)
                + "&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("X-Subscription-Token", apiKey)
                .GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new IOException("Brave refused the API key (" + response.statusCode() + "). Check BRAVE_API_KEY.");
        }
        if (response.statusCode() != 200) {
            throw new IOException("Brave answered " + response.statusCode());
        }
        List<SearchResult> results = new ArrayList<>();
        for (JsonNode r : json.readTree(response.body()).path("web").path("results")) {
            String url = r.path("url").asText("");
            if (!url.isBlank()) {
                results.add(new SearchResult(stripTags(r.path("title").asText("")), url,
                        stripTags(r.path("description").asText(""))));
            }
            if (results.size() >= maxResults) {
                break;
            }
        }
        return results;
    }

    /** Brave marks the matching words with &lt;strong&gt;; we only want the text. */
    static String stripTags(String s) {
        return s.replaceAll("<[^>]+>", "");
    }
}
