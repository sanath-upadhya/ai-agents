package upgrader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.git.Git;
import upgrader.git.PullRequestOpener;
import upgrader.git.WorkCopy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * --open-pr, against a local stand-in for GitHub: a bare git repo as origin, and a fake
 * GitHub API that records the PR request.
 */
class PullRequestOpenerTest {

    @TempDir
    Path tmp;

    private Path projectWithOrigin() throws Exception {
        Path origin = tmp.resolve("origin.git");
        Files.createDirectories(origin);
        Git.must(origin, "init", "--quiet", "--bare");
        Path project = tmp.resolve("project");
        Files.createDirectories(project.resolve("src"));
        Files.writeString(project.resolve("pom.xml"), "<project/>\n");
        Files.writeString(project.resolve("src/A.java"), "class A {}\n");
        Git.must(project, "init", "--quiet", "-b", "main");
        Git.must(project, "config", "user.email", "me@example.com");
        Git.must(project, "config", "user.name", "Me");
        Git.must(project, "add", "-A");
        Git.must(project, "commit", "--quiet", "-m", "first");
        Git.must(project, "remote", "add", "origin", origin.toString());
        Git.must(project, "push", "--quiet", "origin", "main");
        return project;
    }

    @Test
    void pushesANewBranchAndOpensADraftPr() throws Exception {
        Path project = projectWithOrigin();
        Files.writeString(project.resolve("src/B.java"), "class B {}\n"); // uncommitted
        WorkCopy copy = WorkCopy.create(project, tmp.resolve("run/work"));
        assertTrue(copy.fromGit());
        assertNotNull(copy.warning(), "uncommitted changes aren't in the clone, and it says so");
        assertFalse(Files.exists(copy.project().resolve("src/B.java")));

        copy.startBranch("upgrade/guava-33.8.0-jre");
        Files.writeString(copy.project().resolve("src/A.java"), "class A { int x; }\n");
        copy.commit("Round 1: fix");

        try (FakeServer github = new FakeServer(req -> new FakeServer.Response(201,
                "{\"html_url\":\"https://github.com/me/project/pull/7\"}"))) {
            Settings settings = Settings.from(Map.of("GITHUB_TOKEN", "t0ken", "GITHUB_API_URL", github.url()));
            String url = new PullRequestOpener(settings).open(copy, "me/project", "Upgrade guava", "the report");

            assertEquals("https://github.com/me/project/pull/7", url);
            FakeServer.Request req = github.requests.get(0);
            assertEquals("/repos/me/project/pulls", req.pathAndQuery());
            JsonNode body = new ObjectMapper().readTree(req.body());
            assertEquals("upgrade/guava-33.8.0-jre", body.path("head").asText());
            assertEquals("main", body.path("base").asText(), "the PR goes to the branch your project is on");
            assertTrue(body.path("draft").asBoolean(), "always a draft");
            assertEquals("the report", body.path("body").asText());
        }
        String branches = Git.must(tmp.resolve("origin.git"), "branch", "--list");
        assertTrue(branches.contains("upgrade/guava-33.8.0-jre"), branches);
    }

    @Test
    void neverPushesOverABranchThatExists() throws Exception {
        Path project = projectWithOrigin();
        Git.must(project, "push", "--quiet", "origin", "main:upgrade/guava-2");
        WorkCopy copy = WorkCopy.create(project, tmp.resolve("run/work"));
        copy.startBranch("upgrade/guava-2");
        Settings settings = Settings.from(Map.of("GITHUB_TOKEN", "t0ken", "GITHUB_API_URL", "http://127.0.0.1:1"));
        IOException e = assertThrows(IOException.class,
                () -> new PullRequestOpener(settings).open(copy, "me/project", "t", "b"));
        assertTrue(e.getMessage().contains("already exists"), e.getMessage());
    }

    @Test
    void needsATokenAndAGitRepo() throws Exception {
        Path plain = tmp.resolve("plain");
        Files.createDirectories(plain);
        Files.writeString(plain.resolve("pom.xml"), "<project/>\n");
        WorkCopy copy = WorkCopy.create(plain, tmp.resolve("run/work"));
        assertFalse(copy.fromGit());
        IOException e = assertThrows(IOException.class,
                () -> new PullRequestOpener(Settings.from(Map.of("GITHUB_TOKEN", "x"))).open(copy, null, "t", "b"));
        assertTrue(e.getMessage().contains("git repository"), e.getMessage());
    }
}
