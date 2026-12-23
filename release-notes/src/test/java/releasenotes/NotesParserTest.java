package releasenotes;

import org.junit.jupiter.api.Test;
import releasenotes.github.MergedPr;
import releasenotes.notes.Entry;
import releasenotes.notes.Group;
import releasenotes.notes.NotesParser;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static releasenotes.Prs.pr;

class NotesParserTest {

    private final List<MergedPr> batch = List.of(
            pr(10, "Add release notes agent"),
            pr(11, "fix: crash when a PR has no body"),
            pr(12, "feat!: rename --post to --post-comment"));

    @Test
    void readsEntriesInPrOrder() {
        List<String> checks = new ArrayList<>();
        List<Entry> entries = NotesParser.parseEntries("""
                ```json
                {"entries": [
                  {"pr": 11, "group": "fixed", "breaking": false, "text": "No more crash on PRs without a description."},
                  {"pr": 10, "group": "new", "breaking": false, "text": "- a new agent writes release notes (#10)"},
                  {"pr": 12, "group": "improved", "breaking": false, "text": "The --post flag is now --post-comment."}
                ]}
                ```""", batch, checks);

        assertEquals(List.of(10, 11, 12), entries.stream().map(e -> e.pr().number()).toList());
        assertEquals("A new agent writes release notes", entries.get(0).text(), "bullet and PR link removed, capitalised");
        assertEquals(Group.FIXED, entries.get(1).group());
        assertTrue(entries.get(2).breaking(), "the PR's own '!' wins over the model's false");
        assertTrue(checks.isEmpty(), checks.toString());
    }

    @Test
    void dropsInventedPrsAndFillsMissingOnes() {
        List<String> checks = new ArrayList<>();
        List<Entry> entries = NotesParser.parseEntries("""
                {"entries": [
                  {"pr": 10, "group": "new", "text": "Release notes agent."},
                  {"pr": 99, "group": "new", "text": "Teleportation."},
                  {"pr": 11, "group": "fixed", "text": "   "}
                ]}""", batch, checks);

        assertEquals(3, entries.size());
        assertFalse(entries.stream().anyMatch(e -> e.text().contains("Teleportation")));
        Entry fromTitle = entries.get(1);
        assertTrue(fromTitle.fromTitle());
        assertEquals("Crash when a PR has no body", fromTitle.text());
        assertEquals(Group.FIXED, fromTitle.group(), "falls back to the program's guess");
        assertTrue(checks.stream().anyMatch(c -> c.contains("#99")), checks.toString());
        assertTrue(checks.stream().anyMatch(c -> c.contains("#11") && c.contains("#12")), checks.toString());
    }

    @Test
    void unknownGroupFallsBackAndVariantsAreRead() {
        List<Entry> entries = NotesParser.parseEntries("""
                {"entries": [
                  {"pr": 10, "group": "Features", "text": "A"},
                  {"pr": 11, "group": "spaceship", "text": "B"},
                  {"pr": 12, "group": "Bug fixes", "text": "C"}
                ]}""", batch, new ArrayList<>());
        assertEquals(Group.NEW, entries.get(0).group());
        assertEquals(Group.FIXED, entries.get(1).group(), "the guess from 'fix:'");
        assertEquals(Group.FIXED, entries.get(2).group());
    }

    @Test
    void breakingOnTheModelsWordAloneIsFlagged() {
        List<String> checks = new ArrayList<>();
        List<Entry> entries = NotesParser.parseEntries("""
                {"entries": [{"pr": 10, "group": "new", "breaking": true, "text": "A"}]}""",
                List.of(batch.get(0)), checks);
        assertTrue(entries.get(0).breaking());
        assertEquals(1, checks.size());
        assertTrue(checks.get(0).contains("#10"));
    }

    @Test
    void unreadableAnswerUsesTitles() {
        List<String> checks = new ArrayList<>();
        List<Entry> entries = NotesParser.parseEntries("Sorry, I can't help with that.", batch, checks);
        assertTrue(entries.stream().allMatch(Entry::fromTitle));
        assertEquals(1, checks.size());
    }

    @Test
    void summaryIsOneLine() {
        assertEquals("Two new agents and a fix.", NotesParser.parseSummary("{\"summary\": \"Two new agents\\n and a fix.\"}"));
        assertEquals("", NotesParser.parseSummary("no json"));
    }
}
