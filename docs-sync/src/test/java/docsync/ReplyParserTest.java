package docsync;

import docsync.fix.Edit;
import docsync.fix.ReplyParser;
import docsync.fix.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyParserTest {

    @Test
    void readsJsonInsideProseAndFences() {
        String reply = """
                Sure, here you go:
                ```json
                {"stale": true, "reason": "The flag was renamed {to --retries}.",
                 "edits": [{"find": "--max-retries", "replace": "--retries"},]}
                ```
                """;
        Verdict v = ReplyParser.parse(reply).orElseThrow();
        assertTrue(v.stale());
        assertEquals("The flag was renamed {to --retries}.", v.reason());
        assertEquals(List.of(new Edit("--max-retries", "--retries")), v.edits());
    }

    @Test
    void stringBooleansAndNotStale() {
        Verdict v = ReplyParser.parse("{\"stale\": \"no\", \"reason\": \"Still right.\", \"edits\": [{\"find\":\"a\",\"replace\":\"b\"}]}").orElseThrow();
        assertFalse(v.stale());
        assertTrue(v.edits().isEmpty(), "edits on a not-stale answer are dropped");
    }

    @Test
    void skipsObjectsThatAreNotVerdicts() {
        Verdict v = ReplyParser.parse("{\"note\": 1} then {\"stale\": false, \"reason\": \"ok\"}").orElseThrow();
        assertFalse(v.stale());
        assertEquals("ok", v.reason());
    }

    @Test
    void nothingReadable() {
        assertTrue(ReplyParser.parse("I think it's fine.").isEmpty());
        assertTrue(ReplyParser.parse("{\"stale\": tru").isEmpty());
        assertTrue(ReplyParser.parse(null).isEmpty());
    }
}
