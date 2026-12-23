package docsync;

import docsync.git.Git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;

/**
 * Builds the sample repository from {@code sample/before} and {@code sample/after}: the
 * "before" files are committed on main, then a branch commits the "after" files, a code
 * change that leaves the README and some Javadoc out of date. The agent can then be tried on
 * it with nothing of yours involved.
 */
public final class SampleRepo {

    private SampleRepo() {
    }

    public static Path create(Path sampleDir, Path target) throws IOException {
        Path before = sampleDir.resolve("before");
        Path after = sampleDir.resolve("after");
        if (!Files.isDirectory(before) || !Files.isDirectory(after)) {
            throw new IOException("Can't find " + before + " and " + after + ". Run this from the docs-sync folder.");
        }
        if (Files.exists(target)) {
            throw new IOException(target + " already exists.");
        }
        Files.createDirectories(target);
        copyTree(before, target);
        Git git = new Git(target);
        git.must("init", "-q", "-b", "main");
        git.must("add", "-A");
        commit(git, "Invoice sender with retries and a timeout setting");
        git.must("checkout", "-q", "-b", "rename-options");
        clearExceptGit(target);
        copyTree(after, target);
        git.must("add", "-A");
        commit(git, "Rename options, timeout in milliseconds, add dry run");
        return target;
    }

    private static void commit(Git git, String message) throws IOException {
        // A fixed author for the sample only, so it works whatever your git config holds.
        git.must("-c", "user.name=docs-sync sample", "-c", "user.email=sample@example.invalid",
                "-c", "commit.gpgsign=false", "commit", "-q", "-m", message);
    }

    static void copyTree(Path from, Path to) throws IOException {
        try (var walk = Files.walk(from)) {
            for (Path p : walk.toList()) {
                Path dest = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(p, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void clearExceptGit(Path dir) throws IOException {
        try (var list = Files.list(dir)) {
            for (Path p : list.toList()) {
                if (p.getFileName().toString().equals(".git")) {
                    continue;
                }
                try (var walk = Files.walk(p)) {
                    for (Path q : walk.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(q);
                    }
                }
            }
        }
    }
}
