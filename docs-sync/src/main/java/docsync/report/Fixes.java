package docsync.report;

import docsync.fix.EditGuard;
import docsync.fix.Outcome;
import docsync.git.Git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Turns the accepted fixes into new file contents, a patch you can read or apply with
 * {@code git apply}, and (with --apply) the files on disk.
 */
public final class Fixes {

    private Fixes() {
    }

    /** New text of every file that has at least one fix (LF line endings), keyed by path. */
    public static Map<String, String> newTexts(List<Outcome> outcomes, Function<String, String> currentText) {
        Map<String, List<Outcome>> byFile = new LinkedHashMap<>();
        for (Outcome o : outcomes) {
            if (o.status() == Outcome.Status.FIXED) {
                byFile.computeIfAbsent(o.candidate().path(), k -> new ArrayList<>()).add(o);
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (var e : byFile.entrySet()) {
            String text = currentText.apply(e.getKey());
            // Bottom-up, so an edit that adds lines doesn't shift the blocks above it.
            List<Outcome> list = new ArrayList<>(e.getValue());
            list.sort(Comparator.comparingInt((Outcome o) -> o.candidate().startLine()).reversed());
            for (Outcome o : list) {
                text = EditGuard.replaceLines(text, o.candidate().startLine(), o.candidate().endLine(), o.newBlock());
            }
            out.put(e.getKey(), text);
        }
        return out;
    }

    /**
     * A unified diff of the fixes, made by git itself so {@code git apply} accepts it.
     *
     * @param before the current text of each file, as read from disk
     * @param after  the fixed text of each file
     */
    public static String patch(Map<String, String> before, Map<String, String> after) throws IOException {
        if (after.isEmpty()) {
            return "";
        }
        Path tmp = Files.createTempDirectory("docs-sync-patch");
        try {
            StringBuilder sb = new StringBuilder();
            for (var e : after.entrySet()) {
                String path = e.getKey();
                Path a = tmp.resolve("a").resolve(path);
                Path b = tmp.resolve("b").resolve(path);
                Files.createDirectories(a.getParent());
                Files.createDirectories(b.getParent());
                Files.writeString(a, before.get(path), StandardCharsets.UTF_8);
                Files.writeString(b, e.getValue(), StandardCharsets.UTF_8);
                Git.Result r = new Git(tmp).run("diff", "--no-index", "--no-color", "--no-prefix", "--",
                        "a/" + path, "b/" + path);
                if (r.exitCode() > 1) {
                    throw new IOException("git diff failed: " + r.err().strip());
                }
                sb.append(r.out());
            }
            return sb.toString();
        } finally {
            deleteTree(tmp);
        }
    }

    /**
     * Writes the fixed files into the repository. Refuses a file that changed on disk since the
     * agent read it, so it never overwrites an edit you made while it was working.
     *
     * @return the paths written
     */
    public static List<String> apply(Path root, Map<String, String> readAtStart, Map<String, String> fixed) throws IOException {
        for (String path : fixed.keySet()) {
            String now = Files.readString(root.resolve(path), StandardCharsets.UTF_8);
            if (!now.equals(readAtStart.get(path))) {
                throw new IOException(path + " changed while the agent was working, so nothing was written. Run it again.");
            }
        }
        List<String> written = new ArrayList<>();
        for (var e : fixed.entrySet()) {
            Files.writeString(root.resolve(e.getKey()), e.getValue(), StandardCharsets.UTF_8);
            written.add(e.getKey());
        }
        return written;
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }
}
