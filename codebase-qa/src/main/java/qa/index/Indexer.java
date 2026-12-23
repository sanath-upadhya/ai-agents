package qa.index;

import qa.llm.Embedder;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Builds the index, or brings an existing one up to date.
 *
 * Every run hashes each file (SHA-256). A file whose hash matches the saved index keeps its
 * pieces and vectors; only new and changed files are cut up and sent to the embedding model,
 * and deleted files drop out. So the first run on a repo takes a while, and later runs take
 * seconds. Switching embedding model rebuilds everything, because vectors from two models
 * can't be compared.
 */
public final class Indexer {

    /** What a refresh did, for the progress line. */
    public record Stats(int files, int changedFiles, int removedFiles, int embeddedChunks, int totalChunks) {
        public boolean changedAnything() {
            return changedFiles > 0 || removedFiles > 0;
        }
    }

    public record Result(CodeIndex index, Stats stats) {
    }

    private final IndexStore store;
    private final Embedder embedder; // null in keyword-only mode
    private final String embedModel;
    private final String documentPrefix;
    private final int batchSize;
    private final int maxFileKb;
    private final Consumer<String> progress;

    public Indexer(IndexStore store, Embedder embedder, String embedModel, String documentPrefix,
                   int batchSize, int maxFileKb, Consumer<String> progress) {
        this.store = store;
        this.embedder = embedder;
        this.embedModel = embedder == null ? "none" : embedModel;
        this.documentPrefix = documentPrefix;
        this.batchSize = Math.max(1, batchSize);
        this.maxFileKb = maxFileKb;
        this.progress = progress;
    }

    public Result refresh(Path folder, boolean rebuild) throws IOException, InterruptedException {
        Path root = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Not a folder: " + root);
        }
        CodeIndex old = rebuild ? null : store.load(root)
                .filter(i -> i.embedModel().equals(embedModel))
                .orElse(null);

        // Old pieces and vectors, grouped by file, so unchanged files can keep theirs.
        Map<String, List<Integer>> oldByFile = new HashMap<>();
        if (old != null) {
            for (int i = 0; i < old.chunks().size(); i++) {
                oldByFile.computeIfAbsent(old.chunks().get(i).path(), k -> new ArrayList<>()).add(i);
            }
        }

        List<String> paths = new FileScanner(root, maxFileKb).scan();
        Map<String, CodeIndex.FileInfo> files = new LinkedHashMap<>();
        List<Chunk> chunks = new ArrayList<>();
        List<float[]> vectors = new ArrayList<>();
        List<Integer> needVectors = new ArrayList<>(); // positions in `chunks` that still need a vector
        int changed = 0;

        for (String path : paths) {
            byte[] bytes = Files.readAllBytes(root.resolve(path));
            String text = decode(bytes);
            if (text == null) {
                continue; // not UTF-8 text: leave it out
            }
            String hash = IndexStore.sha256(bytes);
            int lineCount = text.isEmpty() ? 0 : text.split("\\R", -1).length - (text.endsWith("\n") ? 1 : 0);
            files.put(path, new CodeIndex.FileInfo(hash, lineCount));

            CodeIndex.FileInfo before = old == null ? null : old.files().get(path);
            if (before != null && before.sha256().equals(hash)) {
                for (int i : oldByFile.getOrDefault(path, List.of())) {
                    chunks.add(old.chunks().get(i));
                    vectors.add(old.hasVectors() ? old.vectors().get(i) : null);
                }
                continue;
            }
            changed++;
            for (Chunk c : Chunker.chunk(path, text)) {
                needVectors.add(chunks.size());
                chunks.add(c);
                vectors.add(null);
            }
        }
        int removed = old == null ? 0 : (int) old.files().keySet().stream().filter(p -> !files.containsKey(p)).count();

        if (embedder != null) {
            embedMissing(chunks, vectors, needVectors);
        }
        CodeIndex index = new CodeIndex(root.toString(), embedModel, files, chunks,
                embedder == null ? List.of() : vectors);
        if (old == null || changed > 0 || removed > 0) {
            store.save(root, index);
        }
        return new Result(index, new Stats(files.size(), changed, removed, needVectors.size(), chunks.size()));
    }

    private void embedMissing(List<Chunk> chunks, List<float[]> vectors, List<Integer> need)
            throws IOException, InterruptedException {
        for (int from = 0; from < need.size(); from += batchSize) {
            List<Integer> batch = need.subList(from, Math.min(from + batchSize, need.size()));
            List<String> texts = new ArrayList<>();
            for (int i : batch) {
                texts.add(documentPrefix + chunks.get(i).embeddingText());
            }
            List<float[]> got = embedder.embed(texts);
            if (got.size() != batch.size()) {
                throw new IOException("The embedding model returned " + got.size() + " vectors for " + batch.size() + " pieces.");
            }
            for (int k = 0; k < batch.size(); k++) {
                vectors.set(batch.get(k), got.get(k));
            }
            progress.accept("  embedded " + Math.min(from + batchSize, need.size()) + " of " + need.size() + " pieces");
        }
    }

    /** Strict UTF-8, so files in other encodings are skipped instead of indexed as garbage. */
    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
