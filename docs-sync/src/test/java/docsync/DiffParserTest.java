package docsync;

import docsync.git.DiffParser;
import docsync.git.FileDiff;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiffParserTest {

    private static final String DIFF = """
            diff --git a/src/Main.java b/src/Main.java
            index 1111111..2222222 100644
            --- a/src/Main.java
            +++ b/src/Main.java
            @@ -10,4 +10,5 @@ public final class Main {
                     String customer = null;
            -        case "--max-retries" -> x();
            +        case "--retries" -> x();
            +        case "--dry-run" -> y();
                     return;
            @@ -40,2 +41,2 @@
            -    int t = env("INVOICE_TIMEOUT_SECONDS");
            +    int t = env("INVOICE_TIMEOUT_MS");
                 done();
            diff --git a/old.txt b/old.txt
            deleted file mode 100644
            index 3333333..0000000
            --- a/old.txt
            +++ /dev/null
            @@ -1,1 +0,0 @@
            -bye
            diff --git a/new.md b/new.md
            new file mode 100644
            index 0000000..4444444
            --- /dev/null
            +++ b/new.md
            @@ -0,0 +1,2 @@
            +# Hi
            +there
            diff --git a/A.java b/B.java
            similarity index 100%
            rename from A.java
            rename to B.java
            diff --git a/logo.png b/logo.png
            index 5555555..6666666 100644
            Binary files a/logo.png and b/logo.png differ
            """;

    @Test
    void readsLinesAndPaths() {
        List<FileDiff> files = DiffParser.parse(DIFF);
        assertEquals(4, files.size(), "binary file is skipped");

        FileDiff main = files.get(0);
        assertEquals("src/Main.java", main.oldPath());
        assertEquals("src/Main.java", main.newPath());
        assertEquals(Set.of(11, 12, 41), main.addedLines());
        assertEquals(List.of("        case \"--max-retries\" -> x();", "    int t = env(\"INVOICE_TIMEOUT_SECONDS\");"), main.removed());
        assertEquals(3, main.added().size());
        assertEquals(2, main.hunks().size());
        assertTrue(main.hunks().get(0).startsWith("@@ -10,4 +10,5 @@"));
        assertTrue(main.touches(12, 20));
        assertFalse(main.touches(13, 40));

        FileDiff deleted = files.get(1);
        assertTrue(deleted.isDeleted());
        assertEquals("old.txt", deleted.path());

        FileDiff added = files.get(2);
        assertTrue(added.isNew());
        assertNull(added.oldPath());
        assertEquals(Set.of(1, 2), added.addedLines());

        FileDiff renamed = files.get(3);
        assertEquals("A.java", renamed.oldPath());
        assertEquals("B.java", renamed.newPath());
        assertTrue(renamed.hunks().isEmpty());
    }

    @Test
    void patchTextHasHeaders() {
        FileDiff main = DiffParser.parse(DIFF).get(0);
        String patch = main.patchText();
        assertTrue(patch.startsWith("--- a/src/Main.java\n+++ b/src/Main.java\n@@ -10,4"));
    }
}
