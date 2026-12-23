package docsync.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Everything that changed in your repository since a starting point ("the base"), up to the
 * files as they are on disk now, uncommitted edits and new files included.
 *
 * Comparing against what's on disk is deliberate: the agent's fixes are line edits to those
 * same files, so the diff, the doc blocks and the edits all describe one version.
 */
public class ChangeSet {

    private static final long MAX_FILE_BYTES = 1_000_000;

    private final Git git;
    private final Path root;
    private final String base;
    private final String baseLabel;
    private final List<FileDiff> files;
    private final Map<String, Optional<String>> oldCache = new HashMap<>();

    private ChangeSet(Git git, Path root, String base, String baseLabel, List<FileDiff> files) {
        this.git = git;
        this.root = root;
        this.base = base;
        this.baseLabel = baseLabel;
        this.files = files;
    }

    /**
     * @param requestedBase a branch, tag or commit to compare with, or null to pick one: where
     *                      this branch left main (or master), else the last commit when there are
     *                      uncommitted changes, else the commit before it
     */
    public static ChangeSet load(Git git, String requestedBase) throws IOException {
        Path root = git.topLevel();
        Git atRoot = new Git(root);
        String base;
        String label;
        if (requestedBase != null) {
            if (!atRoot.refExists(requestedBase)) {
                throw new IOException("Can't find '" + requestedBase + "' in this repository. Check the name with `git branch -a` or `git log`.");
            }
            base = atRoot.must("rev-parse", requestedBase + "^{commit}").strip();
            label = requestedBase;
        } else {
            String[] picked = pickBase(atRoot);
            base = picked[0];
            label = picked[1];
        }
        String diff = atRoot.must("diff", "--no-color", "--no-ext-diff", "-M", "--unified=3", base, "--");
        List<FileDiff> files = new ArrayList<>(DiffParser.parse(diff));
        Set<String> seen = new LinkedHashSet<>();
        files.forEach(f -> seen.add(f.path()));
        for (String path : atRoot.untrackedFiles()) {
            if (seen.contains(path)) {
                continue;
            }
            Optional<String> text = readText(root.resolve(path));
            text.ifPresent(t -> files.add(newFile(path, t)));
        }
        return new ChangeSet(atRoot, root, base, label, List.copyOf(files));
    }

    static String[] pickBase(Git git) throws IOException {
        String branch = git.currentBranch();
        for (String main : List.of("main", "master", "origin/main", "origin/master")) {
            String shortName = main.replace("origin/", "");
            if (!branch.equals(shortName) && git.refExists(main) && git.refExists("HEAD")) {
                Git.Result mb = git.run("merge-base", main, "HEAD");
                if (mb.ok()) {
                    return new String[] {mb.out().strip(), "where this branch left " + main};
                }
            }
        }
        if (!git.refExists("HEAD")) {
            throw new IOException("This repository has no commits yet, so there's nothing to compare with.");
        }
        if (git.hasUncommittedChanges()) {
            return new String[] {git.must("rev-parse", "HEAD").strip(), "the last commit (HEAD)"};
        }
        if (git.refExists("HEAD~1")) {
            return new String[] {git.must("rev-parse", "HEAD~1").strip(), "the commit before the last (HEAD~1)"};
        }
        throw new IOException("Only one commit and nothing uncommitted, so there's nothing to compare. Pass --base.");
    }

    /** A brand-new file as a diff where every line is added. */
    static FileDiff newFile(String path, String text) {
        List<String> lines = text.isEmpty() ? List.of() : List.of(text.split("\n", -1));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines = lines.subList(0, lines.size() - 1);
        }
        Set<Integer> numbers = new LinkedHashSet<>();
        StringBuilder hunk = new StringBuilder("@@ -0,0 +1," + lines.size() + " @@\n");
        for (int i = 0; i < lines.size(); i++) {
            numbers.add(i + 1);
            hunk.append('+').append(lines.get(i)).append('\n');
        }
        return new FileDiff(null, path, numbers, List.of(), lines, lines.isEmpty() ? List.of() : List.of(hunk.toString()));
    }

    /** The file as it is on disk now, or empty if it's gone, binary or very big. */
    public Optional<String> current(String path) {
        return readText(root.resolve(path));
    }

    /** The file as it was at the base, or empty if it didn't exist there. */
    public Optional<String> before(String path) throws IOException {
        Optional<String> cached = oldCache.get(path);
        if (cached == null) {
            cached = git.show(base, path);
            oldCache.put(path, cached);
        }
        return cached;
    }

    public static Optional<String> readText(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
                return Optional.empty();
            }
            byte[] bytes = Files.readAllBytes(file);
            for (byte b : bytes) {
                if (b == 0) {
                    return Optional.empty();
                }
            }
            return Optional.of(new String(bytes, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public Git git() {
        return git;
    }

    public Path root() {
        return root;
    }

    public String base() {
        return base;
    }

    public String baseLabel() {
        return baseLabel;
    }

    public List<FileDiff> files() {
        return files;
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }

    /** Changed files that aren't docs: the code side of the change. */
    public List<FileDiff> codeFiles() {
        return files.stream().filter(f -> !FileDiff.isDoc(f.path())).toList();
    }
}
