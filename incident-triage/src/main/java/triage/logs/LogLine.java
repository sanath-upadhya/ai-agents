package triage.logs;

import java.time.Instant;

/**
 * One line of a log, after parsing and redaction.
 *
 * @param id           the line's number across every file loaded, starting at 1. The model cites
 *                     these as evidence, and the program checks that each cited number exists.
 * @param source       the service or file the line came from (for {@code docker compose logs}
 *                     output, the service name before the "|")
 * @param time         when it was written, or null if the line had no timestamp
 * @param level        how serious it is; stack-trace lines take their parent line's level
 * @param text         the line as the model and the report see it, with secrets masked
 * @param message      the part after the timestamp and level, used to group similar errors
 * @param continuation true for the "at ..." and "Caused by:" lines under an exception
 */
public record LogLine(int id, String source, Instant time, Level level, String text,
                      String message, boolean continuation) {
}
