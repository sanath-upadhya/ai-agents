package qa;

import org.junit.jupiter.api.Test;
import qa.agent.Citation;
import qa.agent.Citations;
import qa.index.Chunk;
import qa.index.CodeIndex;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitationsTest {

    private final CodeIndex index = new CodeIndex("/repo", "none",
            Map.of("src/auth/Login.java", new CodeIndex.FileInfo("x", 50),
                    "src/auth/Logout.java", new CodeIndex.FileInfo("y", 10)),
            List.of(new Chunk("src/auth/Login.java", 1, 30, "Login.handle", "...")),
            List.of());

    private String resolve(String p) {
        if (index.files().containsKey(p)) {
            return p;
        }
        List<String> m = index.files().keySet().stream().filter(f -> f.endsWith("/" + p)).toList();
        return m.size() == 1 ? m.get(0) : null;
    }

    @Test
    void checksEveryReferenceAndWritesGoodOnesInFull() {
        String answer = """
                Login is handled in `Login.java:12-20`, and the session ends in src/auth/Logout.java#L3-L5.
                Tokens are refreshed in `src/auth/Refresh.java:8` and the cookie is set at src/auth/Login.java:40-90.
                Ollama listens on 127.0.0.1:11434 and the docs are at https://example.com/a/b.java:10.
                """;
        Citations.Checked c = Citations.check(answer, index, this::resolve, Optional.empty());

        assertTrue(c.text().contains("`src/auth/Login.java:12-20`"), c.text());
        assertTrue(c.text().contains("`src/auth/Logout.java:3-5`"), c.text());
        assertTrue(c.text().contains("`src/auth/Refresh.java:8` (not found)"), c.text());
        assertTrue(c.text().contains("`src/auth/Login.java:40-90` (not found)"), c.text());
        assertTrue(c.text().contains("127.0.0.1:11434"), "addresses are left alone");
        assertTrue(c.text().contains("https://example.com/a/b.java:10"), "links are left alone");

        assertEquals(List.of("src/auth/Login.java:12-20", "src/auth/Logout.java:3-5"),
                c.verified().stream().map(Citation::location).toList());
        assertEquals("Login.handle", c.verified().get(0).symbol());
        assertEquals(List.of("no indexed file matches this path", "the file has 50 lines"),
                c.unverified().stream().map(Citation::problem).toList());
    }

    @Test
    void ambiguousShortPathsAreNotGuessed() {
        CodeIndex two = new CodeIndex("/repo", "none",
                Map.of("a/Util.java", new CodeIndex.FileInfo("1", 9), "b/Util.java", new CodeIndex.FileInfo("2", 9)),
                List.of(), List.of());
        Citations.Checked c = Citations.check("See Util.java:3.", two,
                p -> two.files().containsKey(p) ? p : null, Optional.empty());
        assertFalse(c.citations().get(0).verified());
    }
}
