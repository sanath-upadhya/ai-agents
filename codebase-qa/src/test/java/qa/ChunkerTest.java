package qa;

import org.junit.jupiter.api.Test;
import qa.index.Chunk;
import qa.index.Chunker;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkerTest {

    /** n lines of filler inside a method body. */
    private static String body(int n) {
        return IntStream.range(0, n).mapToObj(i -> "        total += " + i + ";").collect(Collectors.joining("\n"));
    }

    @Test
    void javaMethodsBecomeTheirOwnPiecesWithTheirCommentsAndAnnotations() {
        String code = """
                package demo;

                import java.util.List;

                public class Wallet {
                    private int total;

                    /** Adds coins. "{" in a string must not confuse the brace count: '{' */
                    @Deprecated
                    public void add(int coins) {
                        String s = "}}}";
                %s
                    }

                    // Takes coins away.
                    public void spend(int coins) {
                %s
                    }
                }
                """.formatted(body(55), body(55));
        List<Chunk> chunks = Chunker.chunk("src/demo/Wallet.java", code);

        Chunk add = chunks.stream().filter(c -> c.symbol().equals("Wallet.add")).findFirst().orElseThrow();
        Chunk spend = chunks.stream().filter(c -> c.symbol().equals("Wallet.spend")).findFirst().orElseThrow();
        assertTrue(add.text().contains("/** Adds coins.") && add.text().contains("@Deprecated"), add.text());
        assertTrue(spend.text().startsWith("    // Takes coins away."), spend.text());
        assertTrue(add.endLine() < spend.startLine());
        // Line numbers are 1-based and match the file.
        String[] lines = code.split("\n");
        assertEquals(lines[spend.startLine() - 1], spend.text().split("\n")[0]);
        assertEquals(lines[spend.endLine() - 1], spend.text().split("\n")[spend.text().split("\n").length - 1]);
    }

    @Test
    void smallNeighboursAreJoinedAndTheWholeFileIsCovered() {
        String code = """
                public class Tiny {
                    int a;
                    int b;
                    int get() { return a; }
                    void set(int x) { a = x; }
                }
                """;
        List<Chunk> chunks = Chunker.chunk("Tiny.java", code);
        assertEquals(1, chunks.size());
        assertEquals(1, chunks.get(0).startLine());
        assertEquals(6, chunks.get(0).endLine());
        assertEquals("Tiny", chunks.get(0).symbol());
    }

    @Test
    void aVeryLongMethodIsSplitIntoOverlappingWindows() {
        String code = "class Big {\n    void huge() {\n" + body(300) + "\n    }\n}\n";
        List<Chunk> chunks = Chunker.chunk("Big.java", code);
        assertTrue(chunks.size() >= 4, "got " + chunks.size());
        // The first piece is the class line; the method's windows follow and overlap.
        for (int i = 2; i < chunks.size(); i++) {
            assertTrue(chunks.get(i).startLine() <= chunks.get(i - 1).endLine(), "windows overlap");
            assertTrue(chunks.get(i).endLine() - chunks.get(i).startLine() + 1 <= 80);
        }
        assertEquals(304, chunks.get(chunks.size() - 1).endLine());
        assertTrue(chunks.stream().allMatch(c -> c.symbol().equals("Big.huge") || c.symbol().equals("Big")));
    }

    @Test
    void pythonCutsAtDefAndClassWithDecorators() {
        String code = """
                import os

                class Store:
                    def get(self, key):
                %s

                    @staticmethod
                    def make():
                %s

                def main():
                    print("hi")
                """.formatted("        x = 1\n".repeat(60), "        y = 2\n".repeat(60));
        List<Chunk> chunks = Chunker.chunk("app/store.py", code);
        Chunk make = chunks.stream().filter(c -> c.symbol().equals("Store.make")).findFirst().orElseThrow();
        assertTrue(make.text().strip().startsWith("@staticmethod"), make.text());
        assertTrue(chunks.stream().anyMatch(c -> c.symbol().equals("Store.get")));
    }

    @Test
    void markdownCutsAtHeadingsButNotInsideCodeFences() {
        String code = "# Title\n" + "intro\n".repeat(70) + "```\n# not a heading\n```\n## Setup\n" + "step\n".repeat(70);
        List<Chunk> chunks = Chunker.chunk("README.md", code);
        assertEquals(List.of("Title", "Setup"), chunks.stream().map(Chunk::symbol).toList());
    }

    @Test
    void otherFilesAreKeptWholeOrWindowed() {
        assertEquals(1, Chunker.chunk("config.yaml", "a: 1\nb: 2\n").size());
        List<Chunk> big = Chunker.chunk("data.txt", "line\n".repeat(500));
        assertTrue(big.size() > 5);
        assertEquals(500, big.get(big.size() - 1).endLine());
    }

    @Test
    void blankFilesGiveNoPieces() {
        assertTrue(Chunker.chunk("empty.java", "\n\n   \n").isEmpty());
    }
}
