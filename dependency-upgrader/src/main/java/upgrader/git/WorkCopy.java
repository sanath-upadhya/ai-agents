package upgrader.git;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;

/**
 * The copy of your project the agent works in. Your own folder is never touched.
 *
 * If the project is in a git repository, the copy is a fresh {@code git clone} of that
 * repository, so it has your history and the agent's work sits on its own branch. (A
 * clone has your last commit, not uncommitted changes; the agent warns you about those.)
 * Otherwise the files are copied (skipping {@code target/} and the like) and a new git
 * repository is started in the copy, only so each round can be saved and undone.
 *
 * Every round is a commit. That gives the report a clean diff, and lets the agent undo a
 * round that made things worse with one {@code git reset}.
 *
 * @param root       the top of the copy (the clone)
 * @param project    the project folder inside it (the same as root unless the project is a
 *                   subfolder of its repository)
 * @param original   your project folder
 * @param fromGit    whether the copy is a clone of your repository
 * @param warning    something you should know, like uncommitted changes left behind, or null
 */
public record WorkCopy(Path root, Path project, Path original, boolean fromGit, String warning) {

    private static final Set<String> SKIP = Set.of("target", ".git", ".idea", "node_modules", "build", ".gradle");

    public static WorkCopy create(Path original, Path destination) throws IOException, InterruptedException {
        Path source = original.toAbsolutePath().normalize();
        if (!Files.isRegularFile(source.resolve("pom.xml"))) {
            throw new IOException(source + " has no pom.xml. Point --project at a Maven project's folder.");
        }
        Files.createDirectories(destination.getParent());

        Git.Result top = Git.run(source, "rev-parse", "--show-toplevel");
        if (top.ok() && !top.output().isBlank()) {
            Path repo = Path.of(top.output()).toRealPath();
            Path sub = repo.relativize(source.toRealPath());
            String status = Git.must(repo, "status", "--porcelain", "--", sub.toString().isEmpty() ? "." : sub.toString());
            Git.must(destination.getParent(), "clone", "--quiet", "--no-hardlinks", repo.toString(),
                    destination.toString());
            prepare(destination);
            String warning = status.isBlank() ? null
                    : "Your project has uncommitted changes. The agent works on a clone of your last commit, so they aren't in it.";
            return new WorkCopy(destination, destination.resolve(sub.toString()), source, true, warning);
        }

        copyTree(source, destination);
        Git.must(destination, "init", "--quiet");
        prepare(destination);
        Git.must(destination, "add", "-A");
        Git.must(destination, "commit", "--quiet", "-m", "Starting point (copy of " + source.getFileName() + ")");
        return new WorkCopy(destination, destination, source, false, null);
    }

    public String head() throws IOException, InterruptedException {
        return Git.must(root, "rev-parse", "HEAD");
    }

    public void startBranch(String name) throws IOException, InterruptedException {
        Git.must(root, "checkout", "--quiet", "-b", name);
    }

    public String branch() throws IOException, InterruptedException {
        return Git.must(root, "rev-parse", "--abbrev-ref", "HEAD");
    }

    /** Saves everything as a commit; returns its id, or the current one if nothing changed. */
    public String commit(String message) throws IOException, InterruptedException {
        Git.must(root, "add", "-A");
        if (Git.run(root, "diff", "--cached", "--quiet").ok()) {
            return head();
        }
        Git.must(root, "commit", "--quiet", "-m", message);
        return head();
    }

    /** Puts every file back as it was at {@code commit}, dropping later commits. */
    public void resetTo(String commit) throws IOException, InterruptedException {
        Git.must(root, "reset", "--quiet", "--hard", commit);
        Git.must(root, "clean", "-fdq");
    }

    /** The change since {@code commit}, as a patch you can apply with git apply. */
    public String diffSince(String commit) throws IOException, InterruptedException {
        return Git.must(root, "diff", commit, "HEAD");
    }

    /** Files changed since {@code commit}, with counts of added and removed lines. */
    public String statSince(String commit) throws IOException, InterruptedException {
        return Git.must(root, "diff", "--stat", commit, "HEAD");
    }

    /**
     * Keeps build output out of the round commits (in .git/info/exclude, which only this copy
     * reads), and makes sure commits have an author: yours if git knows it, else a neutral one.
     */
    private static void prepare(Path repo) throws IOException, InterruptedException {
        Path exclude = repo.resolve(".git/info/exclude");
        Files.createDirectories(exclude.getParent());
        Files.writeString(exclude, (Files.exists(exclude) ? Files.readString(exclude) + "\n" : "")
                + "# added by dependency-upgrader\ntarget/\n*.class\n.idea/\n*.iml\n.DS_Store\n");
        if (Git.run(repo, "config", "user.email").output().isBlank()) {
            Git.must(repo, "config", "user.email", "dependency-upgrader@localhost");
        }
        if (Git.run(repo, "config", "user.name").output().isBlank()) {
            Git.must(repo, "config", "user.name", "dependency-upgrader");
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(from) && SKIP.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile()) {
                    Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
