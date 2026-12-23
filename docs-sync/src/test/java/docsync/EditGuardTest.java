package docsync;

import docsync.find.Candidate;
import docsync.fix.Edit;
import docsync.fix.EditGuard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditGuardTest {

    private static final String JAVA = """
            package a;

            public class S {
                /**
                 * Sends it.
                 *
                 * @param customerId the customer
                 */
                public boolean send(String accountId) {
                    return true;
                }
            }
            """;
    private static final Candidate JAVADOC = new Candidate(Candidate.Kind.JAVADOC, "S.java", 4, 8, "S.send(String)",
            List.of(), List.of(), "", 2);

    private static final String MD = """
            # Tool

            ## Options

            Use `--max-retries N` to retry. Retries default to 3.

            ```bash
            tool --max-retries 2
            ```

            ## Other

            Retries default to 3.
            """;
    private static final Candidate OPTIONS = new Candidate(Candidate.Kind.MARKDOWN, "README.md", 3, 10, "Options",
            List.of(), List.of(), "", 1);

    @Test
    void acceptsCommentOnlyJavadocEdit() {
        EditGuard.Result r = EditGuard.check(JAVADOC, JAVA,
                List.of(new Edit("@param customerId the customer", "@param accountId the account")), List.of());
        assertTrue(r.changed());
        assertTrue(r.newBlock().contains("@param accountId the account"));
        assertTrue(r.refused().isEmpty());
    }

    @Test
    void putsBackTheStarOnNewJavadocLines() {
        EditGuard.Result r = EditGuard.check(JAVADOC, JAVA,
                List.of(new Edit("@param customerId the customer", "@param accountId the account\n * @param dryRun only pretend\nand log it")),
                List.of());
        assertTrue(r.newBlock().contains("     * @param accountId the account\n     * @param dryRun only pretend\n     * and log it"), r.newBlock());
    }

    @Test
    void refusesEditThatWouldChangeCode() {
        // The block is the comment only, so getting at code means closing the comment: refused.
        EditGuard.Result r = EditGuard.check(JAVADOC, JAVA,
                List.of(new Edit("@param customerId the customer", "@param x */ int y; /**")), List.of());
        assertFalse(r.changed());
        assertEquals(1, r.refused().size());
    }

    @Test
    void codeCheckCatchesAnEditThatReachesCode() {
        // A block that (wrongly) covers code as well as the comment: the program still won't let code change.
        Candidate tooWide = new Candidate(Candidate.Kind.JAVADOC, "S.java", 4, 11, "S.send(String)",
                List.of(), List.of(), "", 2);
        EditGuard.Result r = EditGuard.check(tooWide, JAVA, List.of(new Edit("return true;", "return false;")), List.of());
        assertFalse(r.changed());
        assertTrue(r.refused().get(0).contains("change the file's code"), r.refused().toString());
    }

    @Test
    void refusesMissingAndAmbiguousAndUnchangedText() {
        EditGuard.Result r = EditGuard.check(OPTIONS, MD, List.of(
                new Edit("--max-retries M", "--retries N"),   // not in the block
                new Edit("--max-retries", "--retries"),       // twice in the block
                new Edit("Retries default to 3.", "Retries default to 3."), // no change
                new Edit("", "x")), List.of());
        assertFalse(r.changed());
        assertEquals(4, r.refused().size());
        assertTrue(r.refused().get(1).contains("2 times"));
    }

    @Test
    void textOutsideTheBlockIsNeverTouched() {
        // "Retries default to 3." is also in the Other section; only the Options copy may change.
        EditGuard.Result r = EditGuard.check(OPTIONS, MD,
                List.of(new Edit("Retries default to 3.", "Retries default to 5.")), List.of());
        assertTrue(r.changed());
        String newFile = EditGuard.replaceLines(MD, 3, 10, r.newBlock());
        assertTrue(newFile.contains("## Options\n\nUse `--max-retries N` to retry. Retries default to 5."));
        assertTrue(newFile.endsWith("## Other\n\nRetries default to 3.\n"));
    }

    @Test
    void refusesNewTextThatStillUsesARemovedName() {
        EditGuard.Result r = EditGuard.check(OPTIONS, MD,
                List.of(new Edit("Use `--max-retries N` to retry.", "Use `--max-retries N` or `--retries N` to retry.")),
                List.of("--max-retries"));
        assertFalse(r.changed());
        assertTrue(r.refused().get(0).contains("--max-retries"));
    }

    @Test
    void refusesBreakingACodeFenceOrRewritingEverything() {
        EditGuard.Result r = EditGuard.check(OPTIONS, MD, List.of(
                new Edit("```bash", "```bash\n```\n```bash"),
                new Edit("Retries", "x".repeat(3000))), List.of());
        assertFalse(r.changed());
        assertTrue(r.refused().get(0).contains("code fence"));
        assertTrue(r.refused().get(1).contains("rewrite"));
    }

    @Test
    void appliesSeveralEditsInOrder() {
        EditGuard.Result r = EditGuard.check(OPTIONS, MD, List.of(
                new Edit("Use `--max-retries N`", "Use `--retries N`"),
                new Edit("tool --max-retries 2", "tool --retries 2")), List.of("--max-retries"));
        assertEquals(2, r.applied().size());
        assertFalse(r.newBlock().contains("--max-retries"));
    }

    @Test
    void replaceLinesKeepsTheRestOfTheFile() {
        String text = "a\nb\nc\nd\n";
        assertEquals("a\nX\nY\nd\n", EditGuard.replaceLines(text, 2, 3, "X\nY"));
        assertEquals("a\nb\nc\nZ\n", EditGuard.replaceLines(text, 4, 4, "Z"));
    }
}
