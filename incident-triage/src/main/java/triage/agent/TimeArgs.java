package triage.agent;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/** Reads a time typed on the command line or sent by the model. A time with no zone is UTC. */
public final class TimeArgs {

    private TimeArgs() {
    }

    /** "2026-12-21T03:10:00Z", "2026-12-21T03:10:00-05:00", "2026-12-21 03:10" or "2026-12-21T03:10"; null if none fit. */
    public static Instant parse(String s) {
        String t = s.trim().replace(' ', 'T');
        try {
            return Instant.parse(t);
        } catch (DateTimeParseException ignored) {
            // try the next shape
        }
        try {
            return OffsetDateTime.parse(t).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next shape
        }
        try {
            return LocalDateTime.parse(t).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
