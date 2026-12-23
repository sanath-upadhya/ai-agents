package qa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qa.index.CodeIndex;
import qa.index.IndexStore;
import qa.index.Indexer;
import qa.llm.Embedder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexerTest {

    /** Counts how many texts it was asked to embed. */
    static final class CountingEmbedder implements Embedder {
        final AtomicInteger texts = new AtomicInteger();
        final List<String> seen = new ArrayList<>();

        @Override
        public List<float[]> embed(List<String> batch) {
            texts.addAndGet(batch.size());
            seen.addAll(batch);
            List<float[]> out = new ArrayList<>();
            for (String t : batch) {
                out.add(new float[]{t.length(), t.hashCode() % 7, 1f});
            }
            return out;
        }
    }

    private Indexer indexer(Path indexDir, Embedder embedder, String model) {
        return new Indexer(new IndexStore(indexDir), embedder, model, "search_document: ", 2, 512, line -> { });
    }

    @Test
    void reEmbedsOnlyWhatChanged(@TempDir Path repo, @TempDir Path indexDir) throws Exception {
        FileScannerTest.write(repo, "A.java", "class A {\n  void a() {}\n}\n");
        FileScannerTest.write(repo, "B.java", "class B {\n  void b() {}\n}\n");
        FileScannerTest.write(repo, "C.md", "# C\ntext\n");
        CountingEmbedder embedder = new CountingEmbedder();

        Indexer.Result first = indexer(indexDir, embedder, "nomic-embed-text").refresh(repo, false);
        assertEquals(3, first.stats().files());
        assertEquals(3, embedder.texts.get());
        assertTrue(embedder.seen.get(0).startsWith("search_document: File: A.java"), embedder.seen.get(0));

        Indexer.Result second = indexer(indexDir, embedder, "nomic-embed-text").refresh(repo, false);
        assertEquals(3, embedder.texts.get(), "nothing changed, nothing embedded");
        assertFalse(second.stats().changedAnything());

        FileScannerTest.write(repo, "B.java", "class B {\n  void b() { int changed = 1; }\n}\n");
        Files.delete(repo.resolve("C.md"));
        Indexer.Result third = indexer(indexDir, embedder, "nomic-embed-text").refresh(repo, false);
        assertEquals(4, embedder.texts.get(), "only B.java embedded again");
        assertEquals(1, third.stats().changedFiles());
        assertEquals(1, third.stats().removedFiles());
        assertEquals(List.of("A.java", "B.java"), new ArrayList<>(third.index().files().keySet()));
        assertTrue(third.index().hasVectors());

        // Another embedding model: vectors can't be mixed, so everything is embedded again.
        indexer(indexDir, embedder, "other-embedder").refresh(repo, false);
        assertEquals(6, embedder.texts.get());

        // --rebuild does the same.
        indexer(indexDir, embedder, "other-embedder").refresh(repo, true);
        assertEquals(8, embedder.texts.get());
    }

    @Test
    void savesAndLoadsTheSameIndex(@TempDir Path repo, @TempDir Path indexDir) throws Exception {
        FileScannerTest.write(repo, "src/A.java", "class A {\n  int x;\n}\n");
        CodeIndex built = indexer(indexDir, new CountingEmbedder(), "m").refresh(repo, false).index();
        CodeIndex loaded = new IndexStore(indexDir).load(repo).orElseThrow();
        assertEquals(built.chunks(), loaded.chunks());
        assertEquals(built.files(), loaded.files());
        assertArrayEquals(built.vectors().get(0), loaded.vectors().get(0));
        assertEquals(3, loaded.files().get("src/A.java").lineCount());
        // The index lives in the index folder, never in the repo.
        try (var files = Files.list(repo)) {
            assertEquals(List.of("src"), files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void keywordOnlyModeStoresNoVectors(@TempDir Path repo, @TempDir Path indexDir) throws IOException, InterruptedException {
        FileScannerTest.write(repo, "A.java", "class A {}\n");
        CodeIndex index = indexer(indexDir, null, "nomic-embed-text").refresh(repo, false).index();
        assertEquals("none", index.embedModel());
        assertFalse(index.hasVectors());
        assertEquals(1, index.chunks().size());
    }
}
