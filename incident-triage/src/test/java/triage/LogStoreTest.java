package triage;

import org.junit.jupiter.api.Test;
import triage.logs.Level;
import triage.logs.LogLine;
import triage.logs.LogParser;
import triage.logs.LogStore;
import triage.logs.Redactor;

import java.io.StringReader;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogStoreTest {

    private static final String LOG = """
            app-1 | 2026-12-21T03:00:00Z INFO started
            db-1  | 2026-12-21T03:00:30Z INFO ready
            app-1 | 2026-12-21T03:01:00Z ERROR request 81231 failed for user 7
            app-1 | java.lang.IllegalStateException: pool closed
            app-1 | 2026-12-21T03:01:10Z ERROR request 81299 failed for user 12
            app-1 | java.lang.IllegalStateException: pool closed
            db-1  | 2026-12-21T03:01:20Z FATAL out of disk
            app-1 | 2026-12-21T03:04:00Z ERROR request 81300 failed for user 3
            app-1 | 2026-12-21T03:04:10Z WARN slow
            no timestamp here
            """;

    private LogStore store() throws Exception {
        List<LogLine> lines = new LogParser(new Redactor()).parse(new StringReader(LOG), "file");
        return new LogStore(lines);
    }

    @Test
    void groupsErrorsThatSayTheSameThingAndShowsTheirException() throws Exception {
        List<LogStore.ErrorGroup> groups = store().errorGroups(null, Level.ERROR, 10);
        assertEquals(3, groups.size());
        LogStore.ErrorGroup top = groups.get(0);
        assertEquals(2, top.count());
        assertEquals("request <n> failed for user <n>", top.signature());
        assertEquals("java.lang.IllegalStateException: pool closed", top.exception());
        assertEquals(3, top.exampleId());
        // The same message without a stack trace is its own group.
        assertTrue(groups.stream().anyMatch(g -> g.count() == 1 && g.exception() == null && g.signature().startsWith("request")));
    }

    @Test
    void searchFallsBackToPlainTextForBadRegex() throws Exception {
        LogStore.SearchResult r = store().search("pool (closed", null, null, null, null, 10);
        assertEquals(0, r.total());
        assertFalse(r.note().isEmpty());
        LogStore.SearchResult ok = store().search("POOL closed", "app", null, null, null, 1);
        assertEquals(2, ok.total());
        assertEquals(1, ok.lines().size());
    }

    @Test
    void contextStaysWithinOneService() throws Exception {
        List<LogLine> around = store().context(5, 3, 3);
        assertTrue(around.stream().allMatch(l -> l.source().equals("app")));
        assertEquals(List.of(1, 3, 4, 5, 6, 8, 9), around.stream().map(LogLine::id).toList());
    }

    @Test
    void timelineKeepsQuietSlices() throws Exception {
        List<LogStore.Bucket> buckets = store().timeline(null, "failed", 40);
        // 03:00:00 to 03:04:10 fits 10-second slices; the quiet minutes in between are still listed.
        assertTrue(buckets.size() > 20);
        assertEquals(Instant.parse("2026-12-21T03:00:00Z"), buckets.get(0).start());
        assertEquals(3, buckets.stream().mapToInt(LogStore.Bucket::matches).sum());
        assertTrue(buckets.stream().anyMatch(b -> b.lines() == 0));
    }

    @Test
    void windowKeepsLinesWithoutTimestampsAndLineNumbers() throws Exception {
        LogStore w = store().window(Instant.parse("2026-12-21T03:01:15Z"), Instant.parse("2026-12-21T03:05:00Z"));
        assertEquals(List.of(7, 8, 9, 10), w.all().stream().map(LogLine::id).toList());
        assertTrue(w.byId(7).isPresent());
        assertTrue(w.byId(1).isEmpty());
    }

    @Test
    void earliestErrorsComeFirstByTime() throws Exception {
        assertEquals(List.of(3, 5), store().earliest(Level.ERROR, 2).stream().map(LogLine::id).toList());
    }
}
