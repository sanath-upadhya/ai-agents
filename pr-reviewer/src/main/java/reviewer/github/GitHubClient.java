package reviewer.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Talks to GitHub's REST API. Three calls, nothing more:
 * read a PR, read its changed files, and (only if you ask) post one comment.
 */
public class GitHubClient {

    /** GitHub never lists more than 3,000 files for a PR (30 pages of 100). */
    private static final int MAX_PAGES = 30;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String apiUrl;
    private final String token;

    public GitHubClient(String apiUrl, String token) {
        this.apiUrl = apiUrl.replaceAll("/+$", "");
        this.token = token;
    }

    /** Reads the PR's title, description, author and branches. */
    public PullRequest getPullRequest(String repo, int number) throws IOException, InterruptedException {
        JsonNode pr = get("/repos/" + repo + "/pulls/" + number);
        return new PullRequest(
                repo,
                number,
                pr.path("title").asText(""),
                pr.path("body").asText(""),
                pr.path("user").path("login").asText(""),
                pr.path("base").path("ref").asText(""),
                pr.path("head").path("ref").asText(""),
                pr.path("html_url").asText(""));
    }

    /** Reads every file the PR changes, with its diff, a page of 100 at a time. */
    public List<ChangedFile> getChangedFiles(String repo, int number) throws IOException, InterruptedException {
        List<ChangedFile> files = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode batch = get("/repos/" + repo + "/pulls/" + number + "/files?per_page=100&page=" + page);
            for (JsonNode f : batch) {
                files.add(new ChangedFile(
                        f.path("filename").asText(),
                        f.path("status").asText(),
                        f.path("additions").asInt(),
                        f.path("deletions").asInt(),
                        f.hasNonNull("patch") ? f.get("patch").asText() : null));
            }
            if (batch.size() < 100) {
                break;
            }
        }
        return files;
    }

    /**
     * Posts the review as one comment on the PR's conversation tab.
     * This WRITES to GitHub, so the program only calls it when you pass --post-comment.
     * Returns the new comment's web address.
     */
    public String postComment(String repo, int number, String markdown) throws IOException, InterruptedException {
        String body = json.writeValueAsString(Map.of("body", markdown));
        HttpRequest request = base("/repos/" + repo + "/issues/" + number + "/comments")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json")
                .build();
        return json.readTree(send(request)).path("html_url").asText("");
    }

    private JsonNode get(String path) throws IOException, InterruptedException {
        return json.readTree(send(base(path).GET().build()));
    }

    private HttpRequest.Builder base(String path) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(apiUrl + path))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "pr-reviewer-agent");
        if (token != null && !token.isBlank()) {
            b.header("Authorization", "Bearer " + token);
        }
        return b;
    }

    private String send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return response.body();
        }
        String hint = switch (status) {
            case 401 -> " (the GITHUB_TOKEN is missing, wrong or expired)";
            case 403 -> " (the token isn't allowed to do this, or you hit GitHub's rate limit)";
            case 404 -> " (no such repo or PR, or the token can't see this private repo)";
            default -> "";
        };
        throw new IOException("GitHub answered " + status + hint + " for " + request.uri().getPath());
    }
}
