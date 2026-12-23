package docsync;

import docsync.find.Comments;
import docsync.find.Mentions;
import docsync.find.Symbols;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SymbolsTest {

    @Test
    void findsFlagsAndSettings() {
        String code = "case \"--max-retries\" -> ...; env(\"INVOICE_TIMEOUT_SECONDS\"); // HTTP JSON ---- a--b --X";
        assertEquals(Set.of("--max-retries"), Symbols.flags(code));
        assertEquals(Set.of("INVOICE_TIMEOUT_SECONDS"), Symbols.settings(code));
    }

    @Test
    void mentionsMatchesWholeNamesOnly() {
        assertTrue(Symbols.mentions("use `--retries 3`", "--retries"));
        assertFalse(Symbols.mentions("use --retries-max", "--retries"));
        assertFalse(Symbols.mentions("use --max-retries", "--retries"));
        assertTrue(Symbols.mentions("INVOICE_FROM=x", "INVOICE_FROM"));
        assertFalse(Symbols.mentions("INVOICE_FROM_NAME=x", "INVOICE_FROM"));
    }

    @Test
    void plainWordsCountOnlyInCodeContext() {
        assertFalse(Mentions.mentions("We send the invoice by email.", "send"));
        assertTrue(Mentions.mentions("Call `send` once per customer.", "send"));
        assertTrue(Mentions.mentions("sender.send(\"C-1042\")", "send"));
        assertTrue(Mentions.mentions("See {@link InvoiceSender#send}.", "send"));
        assertTrue(Mentions.mentions("Use {@code send} for one.", "send"));
        // Names that look like code count anywhere.
        assertTrue(Mentions.mentions("Call sendAll with the list.", "sendAll"));
        assertTrue(Mentions.mentions("The InvoiceSender class.", "InvoiceSender"));
        assertTrue(Mentions.mentions("Set INVOICE_FROM first.", "INVOICE_FROM"));
    }

    @Test
    void commentsAreStrippedButStringsKept() {
        String java = """
                /** Old flag: --max-retries */
                class A { // INVOICE_OLD
                  String s = "// not a comment --keep";
                  /* block
                     --gone */ int x;
                }
                """;
        String stripped = Comments.strip("A.java", java);
        assertFalse(stripped.contains("--max-retries"));
        assertFalse(stripped.contains("INVOICE_OLD"));
        assertFalse(stripped.contains("--gone"));
        assertTrue(stripped.contains("\"// not a comment --keep\""));
        assertEquals(java.lines().count(), stripped.lines().count(), "line count kept");

        String yaml = "# --old-flag\nargs: [--new-flag]\n";
        assertEquals("\nargs: [--new-flag]\n", Comments.strip("ci.yml", yaml));
        assertEquals("# kept\n", Comments.strip("notes.unknown", "# kept\n"));
    }
}
