package qa.index;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Saves an index to disk and loads it back.
 *
 * Each indexed folder gets its own directory under the index folder (never inside the
 * folder being asked about, which the agent only reads):
 * <pre>
 *   indexes/my-repo-1a2b3c4d/
 *     chunks.json    which files were indexed (with their SHA-256) and every piece of code
 *     vectors.f32    one vector per piece, as raw 32-bit floats
 * </pre>
 * The vectors are kept apart from the JSON because a few thousand 768-number vectors would
 * make the JSON tens of megabytes and slow to read; as raw floats they load in milliseconds.
 * For a laptop-sized repo, a flat file and a brute-force search beat running a vector database.
 */
public final class IndexStore {

    static final int FORMAT = 1;
    private final ObjectMapper json = new ObjectMapper();
    private final Path indexDir;

    public IndexStore(Path indexDir) {
        this.indexDir = indexDir;
    }

    /** indexes/&lt;folder name&gt;-&lt;first 8 hex digits of the SHA-256 of its full path&gt; */
    public Path dirFor(Path root) {
        String abs = root.toAbsolutePath().normalize().toString();
        String name = root.toAbsolutePath().normalize().getFileName() == null ? "root"
                : root.toAbsolutePath().normalize().getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        return indexDir.resolve(name + "-" + sha256(abs.getBytes(StandardCharsets.UTF_8)).substring(0, 8));
    }

    public Optional<CodeIndex> load(Path root) throws IOException {
        Path dir = dirFor(root);
        Path meta = dir.resolve("chunks.json");
        if (!Files.isRegularFile(meta)) {
            return Optional.empty();
        }
        JsonNode node = json.readTree(meta.toFile());
        if (node.path("format").asInt() != FORMAT) {
            return Optional.empty(); // written by another version: rebuild
        }
        Map<String, CodeIndex.FileInfo> files = new LinkedHashMap<>();
        node.path("files").properties().forEach(e -> files.put(e.getKey(),
                new CodeIndex.FileInfo(e.getValue().path("sha256").asText(), e.getValue().path("lines").asInt())));
        List<Chunk> chunks = new ArrayList<>();
        for (JsonNode c : node.path("chunks")) {
            chunks.add(new Chunk(c.path("path").asText(), c.path("start").asInt(), c.path("end").asInt(),
                    c.path("symbol").asText(""), c.path("text").asText()));
        }
        List<float[]> vectors = readVectors(dir.resolve("vectors.f32"));
        if (!vectors.isEmpty() && vectors.size() != chunks.size()) {
            return Optional.empty(); // half-written: rebuild
        }
        return Optional.of(new CodeIndex(node.path("root").asText(), node.path("embedModel").asText(),
                files, chunks, vectors));
    }

    public void save(Path root, CodeIndex index) throws IOException {
        Path dir = dirFor(root);
        Files.createDirectories(dir);

        ObjectNode node = json.createObjectNode();
        node.put("format", FORMAT);
        node.put("root", index.root());
        node.put("embedModel", index.embedModel());
        ObjectNode files = node.putObject("files");
        index.files().forEach((path, info) -> files.putObject(path).put("sha256", info.sha256()).put("lines", info.lineCount()));
        ArrayNode chunks = node.putArray("chunks");
        for (Chunk c : index.chunks()) {
            chunks.addObject().put("path", c.path()).put("start", c.startLine()).put("end", c.endLine())
                    .put("symbol", c.symbol()).put("text", c.text());
        }

        // Write to temporary files, then move them into place, so a crash never leaves half an index.
        Path vecTmp = dir.resolve("vectors.f32.tmp");
        writeVectors(vecTmp, index.vectors());
        Path metaTmp = dir.resolve("chunks.json.tmp");
        json.writeValue(metaTmp.toFile(), node);
        Files.move(vecTmp, dir.resolve("vectors.f32"), StandardCopyOption.REPLACE_EXISTING);
        Files.move(metaTmp, dir.resolve("chunks.json"), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void writeVectors(Path file, List<float[]> vectors) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.writeInt(vectors.size());
            out.writeInt(vectors.isEmpty() ? 0 : vectors.get(0).length);
            for (float[] v : vectors) {
                for (float f : v) {
                    out.writeFloat(f);
                }
            }
        }
    }

    private static List<float[]> readVectors(Path file) throws IOException {
        List<float[]> vectors = new ArrayList<>();
        if (!Files.isRegularFile(file)) {
            return vectors;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            int count = in.readInt();
            int dims = in.readInt();
            for (int i = 0; i < count; i++) {
                float[] v = new float[dims];
                for (int d = 0; d < dims; d++) {
                    v[d] = in.readFloat();
                }
                vectors.add(v);
            }
        }
        return vectors;
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
