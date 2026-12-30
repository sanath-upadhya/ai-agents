package docsync.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Runs read-only git commands in your repository. The agent never commits, checks out,
 * stashes or resets anything: it only asks git what changed.
 */
public class Git {

    /** What a git command printed, and how it ended. */
    public record Result(int exitCode, String out, String err) {
        public boolean ok() {
            return exitCode == 0;
        }
    }

    private final Path repo;

    public Git(Path repo) {
        this.repo = repo;
    }

    public Path repo() {
        return repo;
    }

    public Result run(String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add("git");
        // Keep the output the same whatever the user's git config says.
        command.add("-c");
        command.add("core.quotepath=off");
        command.add("-c");
        command.add("color.ui=never");
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command).directory(repo.toFile());
        ChildEnvironment.scrub(pb.environment());
        pb.environment().put("GIT_PAGER", "cat");
        pb.environment().put("LC_ALL", "C");
        Process p = pb.start();
        p.getOutputStream().close();
        // Read both streams on their own threads so a big diff can't fill a pipe and hang git.
        var out = new StreamReader(p.getInputStream());
        var err = new StreamReader(p.getErrorStream());
        out.start();
        err.start();
        try {
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("git " + String.join(" ", args) + " took over two minutes");
            }
            out.join();
            err.join();
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running git", e);
        }
        return new Result(p.exitValue(), out.text(), err.text());
    }

    /** Like {@link #run} but fails with git's own message if git fails. */
    public String must(String... args) throws IOException {
        Result r = run(args);
        if (!r.ok()) {
            throw new IOException("git " + String.join(" ", args) + " failed: " + r.err().strip());
        }
        return r.out();
    }

    public boolean isRepo() throws IOException {
        Result r = run("rev-parse", "--is-inside-work-tree");
        return r.ok() && r.out().strip().equals("true");
    }

    /** The top folder of the repository. */
    public Path topLevel() throws IOException {
        return Path.of(must("rev-parse", "--show-toplevel").strip());
    }

    public boolean refExists(String ref) throws IOException {
        return run("rev-parse", "--verify", "--quiet", ref + "^{commit}").ok();
    }

    public String currentBranch() throws IOException {
        Result r = run("symbolic-ref", "--short", "-q", "HEAD");
        return r.ok() ? r.out().strip() : "";
    }

    public boolean hasUncommittedChanges() throws IOException {
        return !must("status", "--porcelain", "--untracked-files=all").isBlank();
    }

    /** A file as it was at {@code ref}, or empty if it didn't exist there. */
    public Optional<String> show(String ref, String path) throws IOException {
        Result r = run("show", ref + ":" + path);
        return r.ok() ? Optional.of(r.out()) : Optional.empty();
    }

    /** Every file git knows about plus new files it isn't ignoring, relative to the top folder. */
    public List<String> listFiles() throws IOException {
        String out = must("ls-files", "--cached", "--others", "--exclude-standard", "--full-name");
        return out.lines().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }

    /** New files that aren't committed or staged yet: {@code git diff} doesn't show them. */
    public List<String> untrackedFiles() throws IOException {
        String out = must("ls-files", "--others", "--exclude-standard", "--full-name");
        return out.lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private static final class StreamReader extends Thread {
        private final java.io.InputStream in;
        private volatile String text = "";

        StreamReader(java.io.InputStream in) {
            this.in = in;
            setDaemon(true);
        }

        @Override
        public void run() {
            try {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // The process ended; whatever was read is all there is.
            }
        }

        String text() {
            return text;
        }
    }
}
