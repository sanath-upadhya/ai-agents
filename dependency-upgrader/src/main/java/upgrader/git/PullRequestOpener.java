package upgrader.git;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import upgrader.Settings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opens a draft pull request with the upgrade, only when you pass {@code --open-pr} and
 * only when the build passes.
 *
 * It pushes the work copy's branch to your project's {@code origin} with your own git
 * login (a new branch; it never force-pushes or touches an existing branch), then asks
 * GitHub's API to open a draft PR with the report as its description. Draft, so nothing
 * gets merged or pings reviewers until you've looked at it. The token needs Contents
 * (read and write) and Pull requests (read and write) on that repository.
 */
public final class PullRequestOpener {

    private static final Pattern GITHUB = Pattern.compile("github\\.com[/:]([\\w.-]+)/([\\w.-]+?)(?:\\.git)?/?$");

    private final Settings settings;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();

    public PullRequestOpener(Settings settings) {
        this.settings = settings;
    }

    /**
     * @param repoOverride owner/name to open the PR on, when origin isn't a plain github.com URL; may be null
     * @return the PR's web address
     */
    public String open(WorkCopy copy, String repoOverride, String title, String body)
            throws IOException, InterruptedException {
        if (!copy.fromGit()) {
            throw new IOException("--open-pr needs the project to be in a git repository with a GitHub origin.");
        }
        if (settings.githubToken().isBlank()) {
            throw new IOException("--open-pr needs GITHUB_TOKEN (Contents and Pull requests: read and write).");
        }
        Path repoTop = Path.of(Git.must(copy.original(), "rev-parse", "--show-toplevel"));
        String originUrl = Git.must(repoTop, "remote", "get-url", "origin");
        String base = Git.must(repoTop, "rev-parse", "--abbrev-ref", "HEAD");
        String repo = repoOverride != null ? repoOverride : repoFrom(originUrl);
        if (repo == null) {
            throw new IOException("origin (" + originUrl + ") isn't a github.com address; pass --pr-repo owner/name.");
        }
        String branch = copy.branch();

        Git.Result exists = Git.run(copy.root(), "ls-remote", "--heads", originUrl, branch);
        if (exists.ok() && !exists.output().isBlank()) {
            throw new IOException("The branch " + branch + " already exists on origin. Delete it or rerun later.");
        }
        Git.must(copy.root(), "push", "--quiet", originUrl, branch + ":refs/heads/" + branch);

        ObjectNode request = json.createObjectNode()
                .put("title", title)
                .put("head", branch)
                .put("base", base)
                .put("body", body)
                .put("draft", true);
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(
                        URI.create(settings.githubApiUrl().replaceAll("/+$", "") + "/repos/" + repo + "/pulls"))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("Authorization", "Bearer " + settings.githubToken())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(request)))
                .build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 201) {
            throw new IOException("The branch " + branch + " was pushed, but GitHub didn't open the PR (HTTP "
                    + response.statusCode() + "): " + response.body());
        }
        JsonNode pr = json.readTree(response.body());
        return pr.path("html_url").asText();
    }

    static String repoFrom(String originUrl) {
        Matcher m = GITHUB.matcher(originUrl.strip());
        return m.find() ? m.group(1) + "/" + m.group(2) : null;
    }
}
