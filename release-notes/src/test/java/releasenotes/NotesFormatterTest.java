package releasenotes;

import org.junit.jupiter.api.Test;
import releasenotes.github.PrCollector;
import releasenotes.notes.Entry;
import releasenotes.notes.Group;
import releasenotes.notes.NotesFormatter;
import releasenotes.notes.ReleaseNotes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static releasenotes.Prs.pr;

class NotesFormatterTest {

    private final PrCollector.Range range = new PrCollector.Range("me/app", "v1.0.0", "main",
            "https://github.com/me/app", List.of(), List.of());

    @Test
    void breakingFirstThenGroupsInOrderAndEmptyGroupsLeftOut() {
        ReleaseNotes notes = new ReleaseNotes("Mostly new agents.", List.of(
                new Entry(pr(3, "c"), Group.FIXED, "Fixed a crash", false, false),
                new Entry(pr(1, "a"), Group.NEW, "A new agent", false, false),
                new Entry(pr(2, "b"), Group.IMPROVED, "The --post flag is now --post-comment", true, false),
                new Entry(Prs.byBot(4, "d"), Group.UNDER_THE_HOOD, "Newer JUnit", false, false)),
                List.of("check me"), "", "test-model");

        String md = NotesFormatter.notes(range, notes);
        assertTrue(md.startsWith("## What's changed since v1.0.0\n\nMostly new agents.\n"), md);
        int breaking = md.indexOf("### Breaking changes");
        int added = md.indexOf("### New");
        int fixed = md.indexOf("### Fixed");
        int hood = md.indexOf("### Under the hood");
        assertTrue(breaking >= 0 && breaking < added && added < fixed && fixed < hood, md);
        assertFalse(md.contains("### Improved"), "the only improved entry is breaking, so it's listed once, up top");
        assertFalse(md.contains("### Docs"));
        assertTrue(md.contains("- A new agent ([#1](https://github.com/me/app/pull/1))"), md);
        assertTrue(md.contains("Contributors: sanath-upadhya\n"), "bots aren't listed: " + md);
        assertTrue(md.contains("https://github.com/me/app/compare/v1.0.0...main"), md);
        assertFalse(md.contains("check me"), "the check list never goes in the notes");
        assertTrue(NotesFormatter.checks(notes).contains("- check me"));
    }

    @Test
    void saysSoWhenNothingWasMerged() {
        String md = NotesFormatter.notes(range, new ReleaseNotes("", List.of(), List.of(), "", null));
        assertTrue(md.contains("No pull requests were merged into main since v1.0.0."), md);
    }
}
