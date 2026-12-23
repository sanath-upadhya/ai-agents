package qa.index;

import java.util.List;
import java.util.Map;

/**
 * Everything the agent knows about a folder: its pieces of code, and one vector per piece.
 *
 * @param root       the folder, as an absolute path
 * @param embedModel the embedding model the vectors came from, or "none"
 * @param files      every indexed file, with the SHA-256 of its contents and its line count
 * @param chunks     the searchable pieces
 * @param vectors    one vector per piece, in the same order; empty in keyword-only mode
 */
public record CodeIndex(String root, String embedModel, Map<String, FileInfo> files,
                        List<Chunk> chunks, List<float[]> vectors) {

    public record FileInfo(String sha256, int lineCount) {
    }

    public boolean hasVectors() {
        return !vectors.isEmpty() && vectors.size() == chunks.size();
    }
}
