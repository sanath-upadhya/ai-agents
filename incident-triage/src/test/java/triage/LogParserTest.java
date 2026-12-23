package triage;

import org.junit.jupiter.api.Test;
import triage.logs.Level;
import triage.logs.LogLine;
import triage.logs.LogParser;
import triage.logs.Redactor;

import java.io.StringReader;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogParserTest {

    private List<LogLine> parse(String text) throws Exception {
        return new LogParser(new Redactor()).parse(new StringReader(text), "app");
    }

    @Test
    void readsComposePrefixSpringLevelsAndJoinsStackTraces() throws Exception {
        List<LogLine> lines = parse("""
                holdem-app-1  | 2026-12-21T03:04:42.233Z ERROR 1 --- [holdem] [scheduling-1] c.s.holdem.jobs.ArchiveJob : Archive batch 8 failed
                postgres-1    | 2026-12-21 03:04:43.100 UTC [61] LOG:  checkpoint starting
                holdem-app-1  | org.springframework.dao.DataAccessResourceFailureException: could not execute batch
                holdem-app-1  | \tat com.sanath.holdem.jobs.ArchiveJob.run(ArchiveJob.java:52)
                holdem-app-1  | Caused by: org.postgresql.util.PSQLException: ERROR: No space left on device
                """);
        assertEquals(5, lines.size());
        LogLine first = lines.get(0);
        assertEquals("holdem-app", first.source());
        assertEquals(Level.ERROR, first.level());
        assertEquals(Instant.parse("2026-12-21T03:04:42.233Z"), first.time());
        assertEquals("c.s.holdem.jobs.ArchiveJob: Archive batch 8 failed", first.message());

        LogLine pg = lines.get(1);
        assertEquals("postgres", pg.source());
        assertEquals(Level.INFO, pg.level());

        // The exception lines belong to holdem-app's error, even with a postgres line in between.
        for (LogLine cont : lines.subList(2, 5)) {
            assertTrue(cont.continuation(), cont.text());
            assertEquals(Level.ERROR, cont.level());
            assertEquals(first.time(), cont.time());
        }
        assertEquals(List.of(1, 2, 3, 4, 5), lines.stream().map(LogLine::id).toList());
    }

    @Test
    void readsCaddyAndMongoJson() throws Exception {
        List<LogLine> lines = parse("""
                {"level":"error","ts":1797822306.485,"logger":"http.log.access","msg":"handled request","status":502}
                {"t":{"$date":"2026-12-21T02:56:35.120+00:00"},"s":"W","c":"COMMAND","msg":"Slow query"}
                """);
        assertEquals(Level.ERROR, lines.get(0).level());
        assertEquals(Instant.ofEpochMilli(1797822306485L), lines.get(0).time());
        assertEquals("handled request status=5xx", lines.get(0).message());
        assertEquals(Level.WARN, lines.get(1).level());
        assertEquals(Instant.parse("2026-12-21T02:56:35.120Z"), lines.get(1).time());
        assertEquals("Slow query", lines.get(1).message());
    }

    @Test
    void readsOffsetsAndStripsColours() throws Exception {
        LogLine l = parse("\u001B[31m2026-12-21T05:00:00-05:00 WARN disk 91% full\u001B[0m\n").get(0);
        assertEquals(Instant.parse("2026-12-21T10:00:00Z"), l.time());
        assertEquals(Level.WARN, l.level());
        assertFalse(l.text().contains("\u001B"));
    }

    @Test
    void doesNotMistakeALevelForAServiceName() throws Exception {
        LogLine l = parse("INFO | worker started\n").get(0);
        assertEquals("app", l.source());
        assertEquals(Level.INFO, l.level());
    }

    @Test
    void keepsLinesItCannotRead() throws Exception {
        List<LogLine> lines = parse("something odd happened\n\n{not json\n");
        assertEquals(2, lines.size());
        assertNull(lines.get(0).time());
        assertEquals(Level.UNKNOWN, lines.get(0).level());
        assertFalse(lines.get(0).continuation());
    }

    @Test
    void masksSecretsBeforeAnythingElseSeesThem() throws Exception {
        LogLine l = parse("app-1 | 2026-12-21T02:55:02Z INFO Connecting to postgres://holdem:S3cret!@postgres:5432/holdem\n").get(0);
        assertFalse(l.text().contains("S3cret"));
        assertTrue(l.text().contains("postgres://holdem:[REDACTED]@postgres"));
    }
}
