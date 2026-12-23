package qa.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns "src/Foo.java:10-20" into a GitHub link, when the folder is a clone of a GitHub repo.
 *
 * It reads {@code .git/config} for the "origin" remote and {@code .git/HEAD} for the current
 * commit (only reading, never running git), and makes a permalink to that commit, so the link
 * keeps pointing at the same lines after the code changes. The folder can also be a subfolder
 * of the clone: the path from the clone's top is added in front.
 *
 * If you have changes you haven't committed, the line numbers match your files on disk, which
 * may differ from the commit the link points at.
 */
public final class RepoLinks {

    private static final Pattern GITHUB = Pattern.compile(
            "github\\.com[:/]([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?$");

    private final String base;     // https://github.com/owner/repo/blob/<sha>/
    private final String prefix;   // path of the folder inside the repo, "" or "sub/dir/"

    private RepoLinks(String base, String prefix) {
        this.base = base;
        this.prefix = prefix;
    }

    /** Empty when the folder isn't inside a git clone with a GitHub origin. */
    public static Optional<RepoLinks> detect(Path folder) {
        try {
            Path root = folder.toAbsolutePath().normalize();
            for (Path dir = root; dir != null; dir = dir.getParent()) {
                Path git = dir.resolve(".git");
                if (Files.isDirectory(git)) {
                    Optional<String> url = originUrl(git.resolve("config"));
                    Optional<String> sha = headCommit(git);
                    if (url.isEmpty() || sha.isEmpty()) {
                        return Optional.empty();
                    }
                    Matcher m = GITHUB.matcher(url.get());
                    if (!m.find()) {
                        return Optional.empty();
                    }
                    String inside = dir.relativize(root).toString().replace('\\', '/');
                    return Optional.of(new RepoLinks("https://github.com/" + m.group(1) + "/" + m.group(2)
                            + "/blob/" + sha.get() + "/", inside.isEmpty() ? "" : inside + "/"));
                }
            }
        } catch (IOException e) {
            // Unreadable git files: no links, plain paths only.
        }
        return Optional.empty();
    }

    public String link(String path, int start, int end) {
        String anchor = start == end ? "#L" + start : "#L" + start + "-L" + end;
        return base + (prefix + path).replace(" ", "%20") + anchor;
    }

    private static Optional<String> originUrl(Path config) throws IOException {
        if (!Files.isRegularFile(config)) {
            return Optional.empty();
        }
        boolean inOrigin = false;
        for (String raw : Files.readAllLines(config)) {
            String line = raw.strip();
            if (line.startsWith("[")) {
                inOrigin = line.replace(" ", "").equals("[remote\"origin\"]");
            } else if (inOrigin && line.startsWith("url")) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    return Optional.of(line.substring(eq + 1).strip());
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> headCommit(Path git) throws IOException {
        Path headFile = git.resolve("HEAD");
        if (!Files.isRegularFile(headFile)) {
            return Optional.empty();
        }
        String head = Files.readString(headFile).strip();
        if (!head.startsWith("ref:")) {
            return isSha(head) ? Optional.of(head) : Optional.empty(); // detached HEAD
        }
        String ref = head.substring(4).strip();
        Path loose = git.resolve(ref).normalize();
        if (loose.startsWith(git) && Files.isRegularFile(loose)) {
            String sha = Files.readString(loose).strip();
            return isSha(sha) ? Optional.of(sha) : Optional.empty();
        }
        Path packed = git.resolve("packed-refs");
        if (Files.isRegularFile(packed)) {
            List<String> lines = Files.readAllLines(packed);
            for (String line : lines) {
                String[] parts = line.strip().split(" ");
                if (parts.length == 2 && parts[1].equals(ref) && isSha(parts[0])) {
                    return Optional.of(parts[0]);
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isSha(String s) {
        return s.matches("[0-9a-f]{40}|[0-9a-f]{64}");
    }
}
