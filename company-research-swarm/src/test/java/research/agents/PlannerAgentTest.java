package research.agents;

import org.junit.jupiter.api.Test;
import research.llm.ModelReply;
import research.model.Plan;
import research.model.ResearchQuestion;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlannerAgentTest {

    @Test
    void everySearchMentionsTheCompanyAndThePlanIsCapped() throws Exception {
        String answer = """
                Here is my plan:
                ```json
                {"questions": [
                  {"topic": "Products", "question": "What does it sell?", "queries": ["Acme Ledger products", "pricing plans", "third query is ignored"]},
                  {"topic": "", "question": "Who works there?", "queries": []},
                  {"topic": "Blank", "question": "  "},
                  {"topic": "Extra", "question": "Over the cap", "queries": ["x"]}
                ]}
                ```""";
        List<ResearchQuestion> qs = PlannerAgent.parse(answer, "Acme Ledger", 2);
        assertEquals(2, qs.size());
        assertEquals(List.of("Acme Ledger products", "Acme Ledger pricing plans"), qs.get(0).queries());
        assertEquals("Question 2", qs.get(1).topic());
        assertEquals(List.of("Acme Ledger Question 2"), qs.get(1).queries());
        assertEquals(2, qs.get(1).number());
    }

    @Test
    void aBadAnswerFallsBackToTheBuiltInQuestions() {
        PlannerAgent planner = new PlannerAgent((system, user) -> new ModelReply("I can't help with that.", "hmm"), 6);
        Plan plan = planner.plan("Acme Ledger", "Backend engineer", null);
        assertNotNull(plan.fallbackReason());
        assertEquals(6, plan.questions().size());
        assertEquals("The role", plan.questions().get(1).topic());
        assertTrue(plan.questions().stream().flatMap(q -> q.queries().stream()).allMatch(q -> q.contains("Acme Ledger")));
        assertEquals("hmm", plan.thinking());
    }

    @Test
    void theModelIsToldTheRoleAndFocus() {
        String[] seen = new String[2];
        PlannerAgent planner = new PlannerAgent((system, user) -> {
            seen[0] = system;
            seen[1] = user;
            return new ModelReply("{\"questions\":[{\"topic\":\"T\",\"question\":\"Q?\",\"queries\":[\"Acme q\"]}]}", "");
        }, 4);
        Plan plan = planner.plan("Acme", "SRE", "on-call");
        assertNull(plan.fallbackReason());
        assertTrue(seen[0].contains("4 focused questions"));
        assertTrue(seen[1].contains("SRE") && seen[1].contains("on-call"));
    }
}
