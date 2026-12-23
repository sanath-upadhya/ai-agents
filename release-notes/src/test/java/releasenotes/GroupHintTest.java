package releasenotes;

import org.junit.jupiter.api.Test;
import releasenotes.notes.Group;
import releasenotes.notes.GroupHint;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static releasenotes.Prs.pr;

class GroupHintTest {

    @Test
    void labelsComeFirst() {
        assertEquals(Group.FIXED, GroupHint.guess(pr(1, "Add retries", "", List.of("bug"))));
        assertEquals(Group.DOCS, GroupHint.guess(pr(2, "Tidy up", "", List.of("documentation"))));
        assertEquals(Group.NEW, GroupHint.guess(pr(3, "Tidy up", "", List.of("feature"))));
        assertEquals(Group.UNDER_THE_HOOD, GroupHint.guess(pr(4, "Tidy up", "", List.of("dependencies"))));
    }

    @Test
    void lookalikeLabelsDontMatch() {
        // "docker" isn't docs and "decision" isn't CI.
        assertEquals(Group.NEW, GroupHint.guess(pr(1, "Add a Docker image", "", List.of("docker", "decision"))));
    }

    @Test
    void conventionalPrefixes() {
        assertEquals(Group.NEW, GroupHint.guess(pr(1, "feat(cli): add --since")));
        assertEquals(Group.FIXED, GroupHint.guess(pr(2, "fix: crash on empty repo")));
        assertEquals(Group.DOCS, GroupHint.guess(pr(3, "docs: explain tokens")));
        assertEquals(Group.UNDER_THE_HOOD, GroupHint.guess(pr(4, "chore: bump jackson")));
    }

    @Test
    void plainTitlesAndBots() {
        assertEquals(Group.NEW, GroupHint.guess(pr(1, "Add company research swarm")));
        assertEquals(Group.FIXED, GroupHint.guess(pr(2, "Fix line numbers in split PRs")));
        assertEquals(Group.DOCS, GroupHint.guess(pr(3, "Rewrite the README setup steps")));
        assertEquals(Group.UNDER_THE_HOOD, GroupHint.guess(Prs.byBot(4, "Update junit")));
        assertEquals(Group.IMPROVED, GroupHint.guess(pr(5, "Make the default model Qwen")));
        // Real titles from this repo: the first word decides, not a word further along.
        assertEquals(Group.NEW, GroupHint.guess(pr(6, "Add model-eval: score local models' PR reviews against planted bugs")));
        assertEquals(Group.NEW, GroupHint.guess(pr(7, "Add dependency-upgrader: an agent that upgrades a library")));
    }

    @Test
    void breakingOnlyWhenThePrSaysSo() {
        assertTrue(GroupHint.saysBreaking(pr(1, "feat!: rename --post to --post-comment")));
        assertTrue(GroupHint.saysBreaking(pr(2, "Rename flag", "BREAKING CHANGE: --post is gone", List.of())));
        assertTrue(GroupHint.saysBreaking(pr(3, "Rename flag", "", List.of("breaking-change"))));
        assertFalse(GroupHint.saysBreaking(pr(4, "Remove an unused helper")));
    }

    @Test
    void plainTitleDropsThePrefix() {
        assertEquals("Add --since", GroupHint.plainTitle(pr(1, "feat(cli): add --since")));
        assertEquals("Add a swarm", GroupHint.plainTitle(pr(2, "Add a swarm")));
        assertEquals("pr-reviewer: save the thinking", GroupHint.plainTitle(pr(3, "pr-reviewer: save the thinking")));
    }
}
