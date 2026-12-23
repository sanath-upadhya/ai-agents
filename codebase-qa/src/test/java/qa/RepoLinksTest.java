package qa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qa.agent.RepoLinks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepoLinksTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    @Test
    void makesPermalinksFromAnHttpsOrigin(@TempDir Path repo) throws Exception {
        FileScannerTest.write(repo, ".git/config", """
                [core]
                	bare = false
                [remote "upstream"]
                	url = https://github.com/someone-else/fork.git
                [remote "origin"]
                	url = https://github.com/sanath-upadhya/churn-of-ages.git
                	fetch = +refs/heads/*:refs/remotes/origin/*
                """);
        FileScannerTest.write(repo, ".git/HEAD", "ref: refs/heads/main\n");
        FileScannerTest.write(repo, ".git/refs/heads/main", SHA + "\n");
        RepoLinks links = RepoLinks.detect(repo).orElseThrow();
        assertEquals("https://github.com/sanath-upadhya/churn-of-ages/blob/" + SHA + "/src/Game.java#L10-L20",
                links.link("src/Game.java", 10, 20));
        assertEquals("https://github.com/sanath-upadhya/churn-of-ages/blob/" + SHA + "/src/Game.java#L7",
                links.link("src/Game.java", 7, 7));
    }

    @Test
    void worksFromASubfolderWithSshOriginAndPackedRefs(@TempDir Path repo) throws Exception {
        FileScannerTest.write(repo, ".git/config", "[remote \"origin\"]\n\turl = git@github.com:owner/repo.git\n");
        FileScannerTest.write(repo, ".git/HEAD", "ref: refs/heads/dev\n");
        FileScannerTest.write(repo, ".git/packed-refs", "# pack-refs with: peeled\n" + SHA + " refs/heads/dev\n");
        FileScannerTest.write(repo, "pr-reviewer/README.md", "x");
        RepoLinks links = RepoLinks.detect(repo.resolve("pr-reviewer")).orElseThrow();
        assertEquals("https://github.com/owner/repo/blob/" + SHA + "/pr-reviewer/README.md#L1", links.link("README.md", 1, 1));
    }

    @Test
    void noLinksForOtherHostsOrNoGit(@TempDir Path repo, @TempDir Path plain) throws Exception {
        FileScannerTest.write(repo, ".git/config", "[remote \"origin\"]\n\turl = https://gitlab.com/owner/repo.git\n");
        FileScannerTest.write(repo, ".git/HEAD", SHA + "\n");
        assertTrue(RepoLinks.detect(repo).isEmpty());
        assertTrue(RepoLinks.detect(plain).isEmpty());
    }
}
