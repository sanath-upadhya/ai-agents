package upgrader;

import org.junit.jupiter.api.Test;
import upgrader.fix.FixPlan;
import upgrader.fix.FixReplyParser;

import static org.junit.jupiter.api.Assertions.*;

class FixReplyParserTest {

    @Test
    void readsJsonWrappedInFencesAndChatter() {
        FixPlan plan = FixReplyParser.parse("""
                Here is my fix:
                ```json
                {"diagnosis": "firstNonNull moved to MoreObjects.",
                 "edits": [{"file": "src/main/java/A.java", "find": "Objects.firstNonNull", "replace": "MoreObjects.firstNonNull", "why": "moved"},
                           {"file": "", "find": "x", "replace": "y"}],
                 "give_up": ""}
                ```""");
        assertEquals("firstNonNull moved to MoreObjects.", plan.diagnosis());
        assertEquals(1, plan.edits().size(), "an edit with no file is dropped");
        assertNull(plan.giveUp());
    }

    @Test
    void acceptsAGiveUpWithNoEdits() {
        FixPlan plan = FixReplyParser.parse("{\"diagnosis\":\"d\",\"edits\":[],\"give_up\":\"The API was removed with no replacement.\"}");
        assertEquals("The API was removed with no replacement.", plan.giveUp());
    }

    @Test
    void explainsUnusableAnswers() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> FixReplyParser.parse("I think you should..."))
                .getMessage().contains("no JSON"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> FixReplyParser.parse("{\"edits\": [}"))
                .getMessage().contains("valid JSON"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> FixReplyParser.parse("{\"diagnosis\":\"d\",\"edits\":[]}"))
                .getMessage().contains("no edits"));
    }
}
