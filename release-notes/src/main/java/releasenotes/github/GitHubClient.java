package releasenotes.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Talks to GitHub's REST API.
 *
 * Every call but one only reads. The one that writes, {@link #createDraftRelease}, is only
 * used when you pass --draft-release, and it always makes a draft: GitHub doesn't create
 * the tag or show the release to anyone until you press Publish yourself.
 */
public class GitHubClient {

    /** A safety cap on paging, so a huge repo can't keep the agent paging for ever. */
    private static final int MAX_PAGES = 30;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String apiUrl;
    private final String token;

    public GitHubClient(String apiUrl, String token) {
        this.apiUrl = apiUrl.replaceAll("/+$", "");
        this.token = token;
    }

    /** The repo's default branch and web address. */
    public record RepoInfo(String defaultBranch, String htmlUrl) {
    }

    /** What GitHub's compare says lies between two refs. */
    public record Comparison(Set<String> commitShas, int totalCommits, Instant mergeBaseDate) {
        /** True when every commit between the two refs was read. */
        public boolean complete() {
            return commitShas.size() >= totalCommits;
        }
    }

    public RepoInfo getRepo(String repo) throws IOException, InterruptedException {
        JsonNode r = get("/repos/" + repo);
        return new RepoInfo(r.path("default_branch").asText("main"), r.path("html_url").asText(""));
    }

    /** Every tag name, in the order GitHub lists them. */
    public List<String> getTags(String repo) throws IOException, InterruptedException {
        List<String> tags = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode batch = get("/repos/" + repo + "/tags?per_page=100&page=" + page);
            batch.forEach(t -> tags.add(t.path("name").asText()));
            if (batch.size() < 100) {
                break;
            }
        }
        return tags;
    }

    /** When the commit a ref points at was made (committer date). */
    public Instant getCommitDate(String repo, String ref) throws IOException, InterruptedException {
        JsonNode c = get("/repos/" + repo + "/commits/" + ref(ref));
        return Instant.parse(c.path("commit").path("committer").path("date").asText());
    }

    /**
     * The commits on {@code head} that aren't in {@code base}: for a tag and a branch, exactly
     * the commits added since the tag. Read 100 at a time, up to a cap.
     */
    public Comparison compare(String repo, String base, String head) throws IOException, InterruptedException {
        Set<String> shas = new HashSet<>();
        int total = 0;
        Instant mergeBase = null;
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode c = get("/repos/" + repo + "/compare/" + ref(base) + "..." + ref(head)
                    + "?per_page=100&page=" + page);
            total = c.path("total_commits").asInt();
            if (mergeBase == null) {
                String date = c.path("merge_base_commit").path("commit").path("committer").path("date").asText("");
                mergeBase = date.isEmpty() ? null : Instant.parse(date);
            }
            JsonNode commits = c.path("commits");
            commits.forEach(commit -> shas.add(commit.path("sha").asText()));
            if (commits.size() < 100 || shas.size() >= total) {
                break;
            }
        }
        return new Comparison(shas, total, mergeBase);
    }

    /**
     * Merged PRs into {@code base}, newest activity first, back to {@code notBefore}
     * (or all of them when it is null). GitHub has no "merged since" filter, so this pages
     * through closed PRs sorted by last update and stops once a whole page is older than
     * the cutoff: a PR is always updated when it's merged, so nothing merged later can be
     * further down the list.
     */
    public List<MergedPr> getMergedPullRequests(String repo, String base, Instant notBefore)
            throws IOException, InterruptedException {
        List<MergedPr> prs = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode batch = get("/repos/" + repo + "/pulls?state=closed&base=" + query(base)
                    + "&sort=updated&direction=desc&per_page=100&page=" + page);
            boolean anyRecent = false;
            for (JsonNode p : batch) {
                Instant updated = Instant.parse(p.path("updated_at").asText());
                if (notBefore == null || !updated.isBefore(notBefore)) {
                    anyRecent = true;
                }
                if (!p.hasNonNull("merged_at")) {
                    continue;
                }
                Instant merged = Instant.parse(p.get("merged_at").asText());
                if (notBefore != null && merged.isBefore(notBefore)) {
                    continue;
                }
                List<String> labels = new ArrayList<>();
                p.path("labels").forEach(l -> labels.add(l.path("name").asText()));
                prs.add(new MergedPr(
                        p.path("number").asInt(),
                        p.path("title").asText(""),
                        p.path("body").asText(""),
                        p.path("user").path("login").asText(""),
                        List.copyOf(labels),
                        merged,
                        p.path("merge_commit_sha").asText(""),
                        p.path("html_url").asText(""),
                        List.of()));
            }
            if (batch.size() < 100 || !anyRecent) {
                break;
            }
        }
        return prs;
    }

    /** The paths of the files a PR changed (the first 100 are enough to see which parts it touched). */
    public List<String> getChangedPaths(String repo, int number) throws IOException, InterruptedException {
        List<String> paths = new ArrayList<>();
        get("/repos/" + repo + "/pulls/" + number + "/files?per_page=100").forEach(f -> paths.add(f.path("filename").asText()));
        return paths;
    }

    /** True if a release (draft or published) already uses this tag name, or the tag itself exists. */
    public boolean releaseOrTagExists(String repo, String tag) throws IOException, InterruptedException {
        for (JsonNode r : get("/repos/" + repo + "/releases?per_page=100")) {
            if (tag.equals(r.path("tag_name").asText())) {
                return true;
            }
        }
        HttpResponse<String> ref = http.send(base("/repos/" + repo + "/git/ref/tags/" + ref(tag)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (ref.statusCode() == 404) {
            return false;
        }
        check(ref);
        return true;
    }

    /**
     * Creates a DRAFT release with the notes as its text. This writes to GitHub, so the
     * program only calls it with --draft-release. Nobody else sees a draft, and GitHub only
     * creates the tag when you publish it. Returns the draft's web address.
     */
    public String createDraftRelease(String repo, String tag, String targetBranch, String name, String body)
            throws IOException, InterruptedException {
        ObjectNode request = json.createObjectNode()
                .put("tag_name", tag)
                .put("target_commitish", targetBranch)
                .put("name", name)
                .put("body", body)
                .put("draft", true);
        HttpRequest post = base("/repos/" + repo + "/releases")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(request)))
                .header("Content-Type", "application/json")
                .build();
        return json.readTree(send(post)).path("html_url").asText("");
    }

    private JsonNode get(String path) throws IOException, InterruptedException {
        return json.readTree(send(base(path).GET().build()));
    }

    private HttpRequest.Builder base(String path) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(apiUrl + path))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "release-notes-agent");
        if (token != null && !token.isBlank()) {
            b.header("Authorization", "Bearer " + token);
        }
        return b;
    }

    private String send(HttpRequest request) throws IOException, InterruptedException {
        return check(http.send(request, HttpResponse.BodyHandlers.ofString())).body();
    }

    private static HttpResponse<String> check(HttpResponse<String> response) throws IOException {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return response;
        }
        String hint = switch (status) {
            case 401 -> " (the GITHUB_TOKEN is missing, wrong or expired)";
            case 403 -> " (the token isn't allowed to do this, or you hit GitHub's rate limit)";
            case 404 -> " (no such repo, tag or branch, or the token can't see this private repo)";
            case 422 -> " (GitHub refused the request: " + response.body() + ")";
            default -> "";
        };
        throw new IOException("GitHub answered " + status + hint + " for " + response.request().uri().getPath());
    }

    /** A branch or tag name in a URL path. Slashes stay, because GitHub reads them as part of the name. */
    private static String ref(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("%2F", "/").replace("+", "%20");
    }

    private static String query(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
