package docsync;

import docsync.find.MarkdownSections;
import docsync.find.MarkdownSections.Section;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownSectionsTest {

    @Test
    void splitsAtHeadingsButNotInsideCodeFences() {
        String md = """
                # Title
                intro
                ## Usage
                ```bash
                # this is a shell comment, not a heading
                run it
                ```
                ## Options
                - a
                """;
        List<Section> s = MarkdownSections.split(md);
        assertEquals(3, s.size());
        assertEquals(new Section("Title", 1, 2), s.get(0));
        assertEquals(new Section("Usage", 3, 7), s.get(1));
        assertEquals(new Section("Options", 8, 9), s.get(2));
        assertEquals("## Options\n- a", MarkdownSections.slice(md, 8, 9));
    }

    @Test
    void longSectionsAreCutIntoPieces() {
        StringBuilder md = new StringBuilder("## Big\n");
        for (int i = 0; i < 250; i++) {
            md.append("line ").append(i).append('\n');
            if (i % 10 == 9) {
                md.append('\n');
            }
        }
        List<Section> s = MarkdownSections.split(md.toString());
        assertTrue(s.size() >= 3);
        int expectedStart = 1;
        for (Section piece : s) {
            assertEquals(expectedStart, piece.startLine(), "pieces cover the section with no gaps");
            assertTrue(piece.endLine() - piece.startLine() + 1 <= 100);
            expectedStart = piece.endLine() + 1;
        }
    }
}
