package triage;

import org.junit.jupiter.api.Test;
import triage.logs.Redactor;

import static org.junit.jupiter.api.Assertions.*;

class RedactorTest {

    @Test
    void masksCommonSecretShapes() {
        Redactor r = new Redactor();
        assertEquals("url=postgres://app:[REDACTED]@db:5432/x", r.redact("url=postgres://app:hunter2@db:5432/x"));
        assertEquals("password=[REDACTED] user=bob", r.redact("password=hunter2 user=bob"));
        assertEquals("{\"api_key\": \"[REDACTED]\"}", r.redact("{\"api_key\": \"abc123def\"}"));
        assertEquals("Authorization: Bearer [REDACTED]", r.redact("Authorization: Bearer abcdefghijklmnop"));
        assertEquals("token [REDACTED]", r.redact("token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"));
        assertEquals("pushed with [REDACTED]", r.redact("pushed with ghp_abcdefghijklmnopqrstuvwxyz0123456789"));
        assertEquals("login ok for [EMAIL]", r.redact("login ok for maria.lopez@example.com"));
        assertEquals(7, r.maskedCount());
    }

    @Test
    void leavesOrdinaryLinesAlone() {
        Redactor r = new Redactor();
        String line = "GET /api/tables/7/state 200 12ms from 203.0.113.24";
        assertEquals(line, r.redact(line));
        assertEquals(0, r.maskedCount());
    }

    @Test
    void doesNotMaskTheSameSecretTwice() {
        Redactor r = new Redactor();
        assertEquals("Authorization: Bearer [REDACTED] token=[REDACTED]",
                r.redact("Authorization: Bearer abcdefghijkl token=xyz987"));
        assertEquals(2, r.maskedCount());
    }
}
