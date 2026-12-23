package upgrader.notes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import upgrader.Settings;
import upgrader.pom.Coordinates;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds release notes for the versions between old and new.
 *
 * <ol>
 *   <li>If you pass {@code --notes}, it reads that file or web page and nothing else.</li>
 *   <li>Otherwise it reads the new version's POM from Maven Central, finds the library's
 *       GitHub repo in its {@code <scm>} section (following up to two parent POMs, since
 *       many libraries only set it there), and reads that repo's GitHub releases.</li>
 *   <li>If neither works, the agent carries on with the compiler errors alone, which is
 *       often enough, and the report says notes weren't found.</li>
 * </ol>
 * These are only reads. The notes are written by the library's authors, so the prompt
 * marks them as information to weigh, never as instructions.
 */
public final class ReleaseNotesFetcher {

    private static final Pattern GITHUB_REPO = Pattern.compile("github\\.com[/:]([\\w.-]+)/([\\w.-]+?)(?:\\.git)?(?:[/#?].*)?$");
    private static final Pattern SCM = Pattern.compile("(?s)<scm>(.*?)</scm>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>(.*?)</parent>");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ObjectMapper json = new ObjectMapper();
    private final Settings settings;

    public ReleaseNotesFetcher(Settings settings) {
        this.settings = settings;
    }

    /** Notes from a file or a web page you named. */
    public ReleaseNotes fromUser(String source) {
        try {
            String text = source.matches("(?i)https?://.*") ? get(source, false) : Files.readString(Path.of(source),
                    StandardCharsets.UTF_8);
            return new ReleaseNotes(source, List.of(new ReleaseNotes.Release("notes you gave", "0", text)), null);
        } catch (Exception e) {
            return ReleaseNotes.none("couldn't read " + source + ": " + e.getMessage());
        }
    }

    /** Notes found on their own, from Maven Central and GitHub releases. */
    public ReleaseNotes find(Coordinates lib, String from, String to) {
        String repo;
        try {
            repo = githubRepo(lib.groupId(), lib.artifactId(), to, 0);
        } catch (Exception e) {
            return ReleaseNotes.none("couldn't read " + lib + " " + to + "'s POM from Maven Central: " + e.getMessage());
        }
        if (repo == null) {
            return ReleaseNotes.none("the POM of " + lib + " doesn't point to a GitHub repo");
        }
        try {
            List<ReleaseNotes.Release> releases = new ArrayList<>();
            JsonNode list = json.readTree(get(settings.githubApiUrl().replaceAll("/+$", "")
                    + "/repos/" + repo + "/releases?per_page=100", true));
            for (JsonNode r : list) {
                if (r.path("draft").asBoolean(false)) {
                    continue;
                }
                String tag = r.path("tag_name").asText("");
                String version = Versions.fromTag(tag);
                if (version == null || Versions.compare(version, from) <= 0 || Versions.compare(version, to) > 0) {
                    continue;
                }
                String name = r.path("name").asText("").isBlank() ? tag : r.path("name").asText();
                releases.add(new ReleaseNotes.Release(name, version, r.path("body").asText("")));
            }
            if (releases.isEmpty()) {
                return ReleaseNotes.none("github.com/" + repo + " has no GitHub releases between " + from + " and " + to);
            }
            releases.sort(Comparator.comparing(ReleaseNotes.Release::version, Versions::compare));
            return new ReleaseNotes("GitHub releases of github.com/" + repo, List.copyOf(releases), null);
        } catch (Exception e) {
            return ReleaseNotes.none("couldn't read the GitHub releases of " + repo + ": " + e.getMessage());
        }
    }

    /** The newest release version on Maven Central, for when you don't give --to. */
    public String latestRelease(Coordinates lib) throws IOException, InterruptedException {
        String xml = get(settings.mavenRepoUrl().replaceAll("/+$", "") + "/" + lib.groupId().replace('.', '/')
                + "/" + lib.artifactId() + "/maven-metadata.xml", false);
        Matcher m = Pattern.compile("<release>\\s*([^<]+?)\\s*</release>").matcher(xml);
        if (!m.find()) {
            m = Pattern.compile("<latest>\\s*([^<]+?)\\s*</latest>").matcher(xml);
            if (!m.find()) {
                throw new IOException("Maven Central doesn't list a release of " + lib);
            }
        }
        return m.group(1);
    }

    private String githubRepo(String groupId, String artifactId, String version, int depth)
            throws IOException, InterruptedException {
        String pom = get(settings.mavenRepoUrl().replaceAll("/+$", "") + "/" + groupId.replace('.', '/') + "/"
                + artifactId + "/" + version + "/" + artifactId + "-" + version + ".pom", false);
        Matcher scm = SCM.matcher(pom);
        if (scm.find()) {
            for (String tag : List.of("url", "connection", "developerConnection")) {
                Matcher t = Pattern.compile("<" + tag + ">\\s*([^<]+?)\\s*</" + tag + ">").matcher(scm.group(1));
                if (t.find()) {
                    Matcher gh = GITHUB_REPO.matcher(t.group(1));
                    if (gh.find()) {
                        return gh.group(1) + "/" + gh.group(2);
                    }
                }
            }
        }
        Matcher url = Pattern.compile("<url>\\s*([^<]*github\\.com[^<]*?)\\s*</url>").matcher(pom.replaceAll(
                "(?s)<(parent|dependencies|dependencyManagement|build|distributionManagement|licenses|developers)>.*?</\\1>", ""));
        if (url.find()) {
            Matcher gh = GITHUB_REPO.matcher(url.group(1));
            if (gh.find()) {
                return gh.group(1) + "/" + gh.group(2);
            }
        }
        Matcher parent = PARENT.matcher(pom);
        if (depth < 2 && parent.find()) {
            String body = parent.group(1);
            String g = tag(body, "groupId");
            String a = tag(body, "artifactId");
            String v = tag(body, "version");
            if (g != null && a != null && v != null && !v.contains("${")) {
                return githubRepo(g, a, v, depth + 1);
            }
        }
        return null;
    }

    private String get(String url, boolean github) throws IOException, InterruptedException {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET();
        if (github) {
            req.header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28");
            if (!settings.githubToken().isBlank()) {
                req.header("Authorization", "Bearer " + settings.githubToken());
            }
        }
        HttpResponse<String> response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode() + " from " + url);
        }
        return response.body();
    }

    private static String tag(String body, String name) {
        Matcher m = Pattern.compile("<" + name + ">\\s*([^<]+?)\\s*</" + name + ">").matcher(body);
        return m.find() ? m.group(1) : null;
    }
}
