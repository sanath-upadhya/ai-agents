package qa.index;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds the files worth indexing in a folder. It only reads.
 *
 * Left out:
 * <ul>
 *   <li>build output and tool folders ({@code .git}, {@code target}, {@code node_modules}, ...)</li>
 *   <li>binary files (pictures, archives, compiled code), and any file with a zero byte near its start</li>
 *   <li>lock files and minified files, which are long and say little</li>
 *   <li>files that usually hold secrets ({@code .env}, private keys, keystores), so they never
 *       reach the model or show up in an answer</li>
 *   <li>files bigger than {@code maxFileKb}</li>
 *   <li>simple patterns from the folder's top-level {@code .gitignore}</li>
 * </ul>
 * Symbolic links are not followed, so the scan can't wander outside the folder.
 */
public final class FileScanner {

    private static final Set<String> SKIP_DIRS = Set.of(
            ".git", ".hg", ".svn", "node_modules", "target", "build", "dist", "out", ".gradle",
            ".idea", ".vscode", "__pycache__", ".venv", "venv", ".tox", ".mypy_cache", ".pytest_cache",
            ".next", ".nuxt", "coverage", "vendor", ".terraform", ".codebase-qa");

    private static final Set<String> BINARY_EXTENSIONS = Set.of(
            "png", "jpg", "jpeg", "gif", "bmp", "ico", "webp", "svgz", "tiff", "psd",
            "pdf", "zip", "gz", "tgz", "bz2", "xz", "7z", "rar", "jar", "war", "ear", "class",
            "so", "dylib", "dll", "exe", "bin", "o", "a", "lib", "wasm", "pyc",
            "woff", "woff2", "ttf", "otf", "eot", "mp3", "mp4", "mov", "avi", "wav", "ogg", "webm",
            "db", "sqlite", "parquet", "pkl", "gguf", "safetensors", "onnx");

    private static final Set<String> NOISE_FILES = Set.of(
            "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "poetry.lock", "Cargo.lock",
            "Gemfile.lock", "composer.lock", "go.sum", ".DS_Store");

    private static final Set<String> SECRET_NAMES = Set.of(
            ".npmrc", ".netrc", ".pypirc", "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", "credentials");

    private static final Set<String> SECRET_EXTENSIONS = Set.of(
            "pem", "key", "p12", "pfx", "jks", "keystore", "crt", "cer", "der", "asc", "gpg");

    private final Path root;
    private final long maxBytes;
    /** Patterns matched against a file or folder's own name (bare .gitignore lines like "*.log"). */
    private final List<PathMatcher> ignoredNames = new ArrayList<>();
    /** Patterns matched against the path from the top of the folder (lines with a "/"). */
    private final List<PathMatcher> ignoredPaths = new ArrayList<>();

    public FileScanner(Path root, int maxFileKb) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        this.maxBytes = maxFileKb * 1024L;
        loadGitignore();
    }

    /** Relative paths, with forward slashes, of every file to index, in a stable order. */
    public List<String> scan() throws IOException {
        List<String> found = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(root) && (SKIP_DIRS.contains(dir.getFileName().toString()) || isIgnored(dir))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile() && wanted(file, attrs.size())) {
                    found.add(relative(file));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE; // unreadable file: leave it out
            }
        });
        found.sort(String::compareTo);
        return found;
    }

    /** True for names that usually hold secrets. Also used to refuse reading them through a tool. */
    public static boolean looksSecret(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.equals(".env") || name.startsWith(".env.")) {
            return !name.endsWith(".example") && !name.endsWith(".sample") && !name.endsWith(".template");
        }
        if (SECRET_NAMES.contains(name) || name.startsWith("id_rsa") || name.startsWith("id_ed25519")) {
            return true;
        }
        return SECRET_EXTENSIONS.contains(extension(name));
    }

    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private boolean wanted(Path file, long size) throws IOException {
        String name = file.getFileName().toString();
        String ext = extension(name);
        if (size == 0 || size > maxBytes) {
            return false;
        }
        if (BINARY_EXTENSIONS.contains(ext) || NOISE_FILES.contains(name) || looksSecret(name)) {
            return false;
        }
        if (name.endsWith(".min.js") || name.endsWith(".min.css") || name.endsWith(".map")) {
            return false;
        }
        if (isIgnored(file)) {
            return false;
        }
        return !looksBinary(file);
    }

    private static boolean looksBinary(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(8192);
            for (byte b : head) {
                if (b == 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private String relative(Path file) {
        return root.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private boolean isIgnored(Path path) {
        Path rel = root.relativize(path.toAbsolutePath().normalize());
        for (PathMatcher m : ignoredPaths) {
            if (m.matches(rel)) {
                return true;
            }
        }
        for (PathMatcher m : ignoredNames) {
            if (m.matches(rel.getFileName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the simple kinds of .gitignore line: "name", "dir/", "*.log", "/top-level-only".
     * Lines starting with "!" (exceptions) are skipped, so a few files that git keeps may be
     * left out of the index. That errs on the side of indexing less, never more.
     */
    private void loadGitignore() throws IOException {
        Path gitignore = root.resolve(".gitignore");
        if (!Files.isRegularFile(gitignore)) {
            return;
        }
        for (String raw : Files.readAllLines(gitignore)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            if (line.endsWith("/")) {
                line = line.substring(0, line.length() - 1);
            }
            boolean anchored = line.startsWith("/");
            if (anchored) {
                line = line.substring(1);
            }
            if (line.isEmpty()) {
                continue;
            }
            try {
                // A bare name matches that name anywhere; an anchored or nested pattern matches from the top.
                PathMatcher m = FileSystems.getDefault().getPathMatcher("glob:" + line);
                if (anchored || line.contains("/")) {
                    ignoredPaths.add(m);
                } else {
                    ignoredNames.add(m);
                }
            } catch (IllegalArgumentException badPattern) {
                // A pattern Java's glob can't read: skip it.
            }
        }
    }
}
