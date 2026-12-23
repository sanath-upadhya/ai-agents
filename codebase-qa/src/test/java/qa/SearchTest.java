package qa;

import org.junit.jupiter.api.Test;
import qa.index.Chunk;
import qa.index.CodeIndex;
import qa.llm.Embedder;
import qa.search.Hit;
import qa.search.HybridSearch;
import qa.search.Tokens;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchTest {

    private static final List<Chunk> CHUNKS = List.of(
            new Chunk("src/auth/SessionGuard.java", 1, 20, "SessionGuard.verify",
                    "boolean verify(String jwt) { return signer.check(jwt) && !revoked.contains(jwt); }"),
            new Chunk("src/game/WaveTimer.java", 1, 30, "WaveTimer.tick",
                    "void tick() { if (--secondsLeft == 0) spawnAsuraWave(); }"),
            new Chunk("src/util/Strings.java", 1, 10, "Strings.pad", "static String pad(String s) { return s; }"));

    @Test
    void splitsCodeNamesIntoWords() {
        List<String> t = Tokens.of("handleLoginRequest MAX_RETRY_COUNT parseHTTPResponse v2");
        assertTrue(t.containsAll(List.of("handleloginrequest", "handle", "login", "request",
                "max_retry_count", "max", "retry", "count", "http", "response", "v2")), t.toString());
        assertFalse(t.contains("where"));
        assertFalse(Tokens.of("Where is the code?").contains("where"));
    }

    @Test
    void keywordSearchFindsExactNamesAndPathWords() throws InterruptedException {
        CodeIndex index = new CodeIndex("/repo", "none", Map.of(), CHUNKS, List.of());
        HybridSearch search = new HybridSearch(index, null, "", w -> { });
        List<Hit> hits = search.search("where are asura waves spawned", 3);
        assertEquals("src/game/WaveTimer.java", hits.get(0).chunk().path());
        assertTrue(hits.get(0).byKeyword());
        assertEquals("src/auth/SessionGuard.java", search.search("session guard", 1).get(0).chunk().path());
        assertTrue(search.search("zebra", 3).isEmpty());
    }

    /**
     * A stand-in embedding model that "knows" logging in and tokens are about the same thing,
     * the way a real one does, though the words differ.
     */
    static final class ToyEmbedder implements Embedder {
        @Override
        public List<float[]> embed(List<String> texts) {
            List<float[]> out = new ArrayList<>();
            for (String t : texts) {
                String s = t.toLowerCase();
                out.add(new float[]{
                        s.contains("jwt") || s.contains("log in") || s.contains("signed in") ? 1 : 0,
                        s.contains("wave") || s.contains("enemies") ? 1 : 0,
                        0.1f});
            }
            return out;
        }
    }

    @Test
    void meaningSearchFindsCodeThatSharesNoWordsWithTheQuestion() throws InterruptedException {
        ToyEmbedder embedder = new ToyEmbedder();
        List<float[]> vectors = new ArrayList<>();
        for (Chunk c : CHUNKS) {
            vectors.add(embedder.embed(List.of(c.embeddingText())).get(0));
        }
        CodeIndex index = new CodeIndex("/repo", "toy", new LinkedHashMap<>(), CHUNKS, vectors);
        HybridSearch search = new HybridSearch(index, embedder, "", w -> { });

        Hit top = search.search("how do we know someone is signed in?", 2).get(0);
        assertEquals("src/auth/SessionGuard.java", top.chunk().path());
        assertTrue(top.byMeaning());
        assertFalse(top.byKeyword());
    }

    @Test
    void fallsBackToKeywordsIfTheEmbeddingModelFails() throws InterruptedException {
        List<float[]> vectors = List.of(new float[]{1}, new float[]{1}, new float[]{1});
        CodeIndex index = new CodeIndex("/repo", "toy", Map.of(), CHUNKS, vectors);
        List<String> warnings = new ArrayList<>();
        Embedder broken = texts -> {
            throw new IOException("Couldn't reach Ollama");
        };
        HybridSearch search = new HybridSearch(index, broken, "", warnings::add);
        assertEquals("src/game/WaveTimer.java", search.search("asura wave", 1).get(0).chunk().path());
        search.search("asura wave", 1);
        assertEquals(1, warnings.size(), "warns once, not on every search");
    }
}
