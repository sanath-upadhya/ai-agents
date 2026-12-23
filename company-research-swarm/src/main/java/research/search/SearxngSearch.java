package research.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.ConnectException;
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
 * Searches through SearXNG, a free, open-source search engine you run yourself (for example
 * in Docker on your Mac). It asks several public engines and merges their results, and it
 * needs no API key. Its JSON answer has to be switched on in SearXNG's settings.yml
 * ({@code search: formats: [html, json]}); the README shows how.
 */
public class SearxngSearch implements SearchTool {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String baseUrl;

    public SearxngSearch(String baseUrl) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    @Override
    public String name() {
        return "searxng";
    }

    @Override
    public List<SearchResult> search(String query, int maxResults) throws IOException, InterruptedException {
        URI uri = URI.create(baseUrl + "/search?format=json&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (ConnectException e) {
            throw new IOException("Couldn't reach SearXNG at " + baseUrl + ". Is it running? (See the README.)", e);
        }
        if (response.statusCode() == 403) {
            throw new IOException("SearXNG refused the JSON format (403). Add json to search.formats in its settings.yml.");
        }
        if (response.statusCode() != 200) {
            throw new IOException("SearXNG answered " + response.statusCode());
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
