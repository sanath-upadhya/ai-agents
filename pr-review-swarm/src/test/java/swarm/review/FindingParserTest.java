package swarm.review;

import org.junit.jupiter.api.Test;
import swarm.agents.Specialist;
import swarm.diff.Chunk;
import swarm.diff.FilePart;
import swarm.diff.NumberedPatch;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FindingParserTest {

    static Chunk chunk() {
        String patch = "@@ -1,3 +1,9 @@\n a\n b\n+c\n+d\n+e\n-old\n+f\n+g\n c2\n";
        NumberedPatch.Hunk h = NumberedPatch.hunks(patch).get(0);
        return new Chunk(1, 1, List.of(new FilePart("src/main/java/app/OrderService.java", "modified",
                h.text(), h.changedLines(), h.newLines(), "")));
    }

    @Test
    void readsFencedJsonChecksLinesAndAttachesCode() {
        String answer = """
                Here you go:
                ```json
                {"summary":"Risky.","findings":[
                  {"severity":"HIGH","file":"OrderService.java","line":5,"title":"Bad","detail":"Fix it."},
                  {"severity":"weird","file":"src/main/java/app/OrderService.java","line":500,"title":"Far away"},
                  {"severity":"low","file":"src/Other.java","line":1,"title":"Not in this piece"}]}
                ```""";
        SpecialistResult r = FindingParser.parse(answer, Specialist.SECURITY, chunk());
        assertTrue(r.parsed());
        assertEquals("Risky.", r.summary());
        assertEquals(2, r.findings().size(), "the finding on a file outside the piece is dropped");

        Finding bad = r.findings().get(0);
        assertEquals("src/main/java/app/OrderService.java", bad.file(), "a shortened path is matched");
        assertEquals("high", bad.severity());
        assertTrue(bad.lineChecked());
        assertEquals(Specialist.SECURITY, bad.agent());
        assertTrue(bad.snippet().contains("    5 + e"), bad.snippet());
        assertTrue(bad.snippet().contains("    2   b"));
        assertTrue(bad.snippet().contains("      - old"));

        Finding far = r.findings().get(1);
        assertEquals("low", far.severity());
        assertFalse(far.lineChecked());
        assertEquals("", far.snippet());
    }

    @Test
    void keepsTheRawAnswerWhenItIsNotJson() {
        SpecialistResult r = FindingParser.parse("I think it's fine.", Specialist.TESTS, chunk());
        assertFalse(r.parsed());
        assertEquals("I think it's fine.", r.rawAnswer());
    }
}
