package qa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qa.index.FileScanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileScannerTest {

    static void write(Path root, String path, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test
    void keepsCodeAndLeavesOutNoiseBinariesSecretsAndIgnoredFiles(@TempDir Path root, @TempDir Path outside) throws IOException {
        write(root, "src/main/App.java", "class App {}");
        write(root, "README.md", "# hi");
        write(root, ".env.example", "TOKEN=put-yours-here");
        write(root, "node_modules/lib/index.js", "x");
        write(root, "target/classes/App.class", "x");
        write(root, ".git/config", "x");
        write(root, ".env", "TOKEN=secret");
        write(root, "certs/server.pem", "-----BEGIN PRIVATE KEY-----");
        write(root, "package-lock.json", "{}");
        write(root, "web/app.min.js", "x");
        write(root, "generated/Code.java", "class Code {}");
        write(root, "logs/run.log", "x");
        write(root, "docs/keep.log", "x");
        write(root, "empty.txt", "");
        write(root, "big.txt", "x".repeat(3 * 1024));
        Files.write(root.resolve("data.dat"), new byte[]{1, 2, 0, 3});
        Files.write(root.resolve("logo.png"), new byte[]{1, 2, 3});
        write(root, ".gitignore", "# comment\ngenerated/\n*.log\n!docs/keep.log\n/topdir\n");
        write(root, "topdir/x.txt", "x");
        write(root, "nested/topdir/y.txt", "y");

        write(outside, "secret.txt", "outside the folder");
        try {
            Files.createSymbolicLink(root.resolve("link-out"), outside);
            Files.createSymbolicLink(root.resolve("link.txt"), outside.resolve("secret.txt"));
        } catch (UnsupportedOperationException | IOException noSymlinks) {
            // Fine: the rest of the test still runs.
        }

        List<String> found = new FileScanner(root, 2).scan();
        assertEquals(List.of(".env.example", ".gitignore", "README.md", "nested/topdir/y.txt", "src/main/App.java"), found);
    }

    @Test
    void recognisesSecretLookingNames() {
        assertTrue(FileScanner.looksSecret(".env"));
        assertTrue(FileScanner.looksSecret(".env.production"));
        assertTrue(FileScanner.looksSecret("id_rsa"));
        assertTrue(FileScanner.looksSecret("prod.key"));
        assertFalse(FileScanner.looksSecret(".env.example"));
        assertFalse(FileScanner.looksSecret("KeyStore.java"));
    }
}
