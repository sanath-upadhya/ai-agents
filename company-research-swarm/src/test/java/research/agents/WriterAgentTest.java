package research.agents;

import org.junit.jupiter.api.Test;
import research.llm.ModelReply;
import research.model.DroppedBullet;
import research.model.Fact;
import research.model.Notes;
import research.model.ResearchQuestion;
import research.model.Source;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WriterAgentTest {

    static final ResearchQuestion OVERVIEW = new ResearchQuestion(1, "Overview", "What?", List.of("q"));
    static final ResearchQuestion NEWS = new ResearchQuestion(2, "Recent news", "News?", List.of("q"));
    static final List<Fact> FACTS = List.of(
            new Fact("Founded in 2015 in Lisbon.", "founded in 2015 in Lisbon", new Source("https://a.example", "A", false), OVERVIEW),
            new Fact("Sells accounting software to restaurants.", "sells accounting software to small restaurants", new Source("https://a.example", "A", false), OVERVIEW),
            new Fact("Raised a Series B in March 2026.", "raised a Series B in March 2026", new Source("https://n.example", "N", false), NEWS));

    @Test
    void removesLinesWithoutFactsWithMadeUpFactsOrWithNumbersNoFactHas() throws Exception {
        String json = """
                {"summary": {"text": "A Lisbon accounting company for restaurants, founded in 2015.", "facts": [1, 2]},
                 "sections": [
                   {"title": "What they do", "bullets": [
                     {"text": "Sells accounting software to restaurants.", "facts": ["F2"]},
                     {"text": "The market leader in Europe.", "facts": []},
                     {"text": "Has 300 customers.", "facts": [2]},
                     {"text": "Profitable since launch.", "facts": [9]}
                   ]},
                   {"title": "Empty after checks", "bullets": [{"text": "Nothing backs this.", "facts": []}]},
                   {"title": "Recent news", "bullets": [{"text": "Raised a Series B in March 2026.", "facts": [3, 3, 42]}]}
                 ],
                 "questionsToAsk": [
                   {"text": "What will the Series B money go to?", "facts": [3]},
                   {"text": "Why did you hire 500 engineers?", "facts": [3]},
                   {"text": "How big is the team?"}
                 ]}""";
        Notes notes = WriterAgent.check(json, FACTS, "", 0);

        assertNull(notes.fallbackReason());
        assertEquals(List.of(1, 2), notes.summary().factIds());
        assertEquals(List.of("What they do", "Recent news"), notes.sections().stream().map(s -> s.title()).toList());
        assertEquals(1, notes.sections().get(0).bullets().size());
        assertEquals(List.of(3), notes.sections().get(1).bullets().get(0).factIds(), "made-up and repeated numbers are removed");
        assertEquals(1, notes.questionsToAsk().size());

        List<String> reasons = notes.droppedBullets().stream().map(DroppedBullet::reason).toList();
        assertEquals(List.of("names no facts", "the number 300 isn't in the facts it names", "names only facts that don't exist",
                "names no facts", "the number 500 isn't in the facts it names", "names no facts"), reasons);
    }

    @Test
    void aWriterThatFailsOrWritesNothingUsableFallsBackToTheFactsAsFound() throws Exception {
        Notes bad = new WriterAgent((s, u) -> new ModelReply("not json", "")).write("Acme", null, FACTS);
        assertTrue(bad.fallbackReason().contains("writer failed"));
        assertEquals(List.of("Overview", "Recent news"), bad.sections().stream().map(s -> s.title()).toList());
        assertEquals(List.of(3), bad.sections().get(1).bullets().get(0).factIds());

        Notes unusable = WriterAgent.check("{\"sections\":[{\"title\":\"X\",\"bullets\":[{\"text\":\"Unbacked.\",\"facts\":[]}]}]}", FACTS, "", 0);
        assertEquals("every line the writer wrote failed the checks", unusable.fallbackReason());
        assertEquals(1, unusable.droppedBullets().size());
    }

    @Test
    void theWriterOnlySeesNumberedFactsNeverPages() {
        String msg = WriterAgent.userMessage("Acme", "SRE", FACTS);
        assertTrue(msg.contains("F3 [Recent news] Raised a Series B in March 2026. (from: N)"));
        assertFalse(msg.contains("https://"), "source links are added by the program, not the writer");
    }

    @Test
    void noFactsMeansNoModelCall() {
        Notes notes = new WriterAgent((s, u) -> { throw new AssertionError("should not be called"); }).write("Acme", null, List.of());
        assertNotNull(notes.fallbackReason());
        assertTrue(notes.sections().isEmpty());
    }
}
