package testwriter.project;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * A private copy of your project that the agent works in.
 *
 * Your own project folder is never changed during a run: the copy is where the test file
 * is written and where Maven runs. Only {@code --apply} copies the finished test back.
 *
 * The sandbox also answers "may the agent read this path?" (only files under src/ and the
 * build file, never anything outside the copy), and remembers a fingerprint of every file
 * outside src/test, so the program can check at the end that nothing but the test changed.
 */
public final class Sandbox {

    /** Folders that are never copied: build output, version control, editor settings. */
    private static final Set<String> SKIPPED = Set.of("target", ".git", ".idea", ".vscode", "build", "node_modules", ".gradle");

    private final Path root;

    private Sandbox(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /** Copies {@code projectDir} into {@code into} (which must not exist yet) and opens it. */
    public static Sandbox copyOf(Path projectDir, Path into) throws IOException {
        Path source = projectDir.toAbsolutePath().normalize();
        Files.createDirectories(into);
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(source) && SKIPPED.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                Files.createDirectories(into.resolve(source.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile()) {
                    Files.copy(file, into.resolve(source.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return new Sandbox(into);
    }

    public Path root() {
        return root;
    }

    /**
     * Turns a path the model asked for into a real path inside the sandbox, or null if the
     * agent may not read it. Readable: the build file, READMEs, and anything under src/.
     */
    public Path readable(String requested) {
        if (requested == null || requested.isBlank()) {
            return null;
        }
        Path p = root.resolve(requested.strip().replace('\\', '/')).normalize();
        if (!p.startsWith(root) || p.equals(root)) {
            return null;
        }
        String rel = root.relativize(p).toString().replace('\\', '/');
        boolean allowed = rel.startsWith("src/") || rel.equals("pom.xml") || rel.matches("(?i)readme[^/]*");
        return allowed ? p : null;
    }

    /** Same rules as {@link #readable}, for folders; "" or "." means the project's top folder. */
    public Path listable(String requested) {
        if (requested == null || requested.isBlank() || requested.strip().equals(".")) {
            return root;
        }
        Path p = root.resolve(requested.strip().replace('\\', '/')).normalize();
        if (!p.startsWith(root)) {
            return null;
        }
        String rel = root.relativize(p).toString().replace('\\', '/');
        return rel.isEmpty() || rel.equals("src") || rel.startsWith("src/") ? p : null;
    }

    /** Every file under src/main/java, relative to the project, for the model's first message. */
    public List<String> mainSources() throws IOException {
        Path main = root.resolve("src/main/java");
        if (!Files.isDirectory(main)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(main)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> root.relativize(f).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        }
    }

    /**
     * A fingerprint of every file outside src/test and the build output. Comparing two of
     * these shows whether anything but the tests changed during the run.
     */
    public Map<String, String> fingerprint() throws IOException {
        Map<String, String> hashes = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                String rel = root.relativize(f).toString().replace('\\', '/');
                if (rel.startsWith("target/") || rel.startsWith("src/test/")) {
                    continue;
                }
                hashes.put(rel, sha256(Files.readAllBytes(f)));
            }
        }
        return hashes;
    }

    public void write(Path relative, String content) {
        try {
            Path target = root.resolve(relative);
            Files.createDirectories(target.getParent());
            Files.writeString(target, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void deleteIfPresent(Path relative) throws IOException {
        Files.deleteIfExists(root.resolve(relative));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
