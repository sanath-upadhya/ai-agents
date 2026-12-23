package research.agents;

import com.fasterxml.jackson.databind.JsonNode;
import research.llm.JsonAnswers;
import research.llm.LocalModel;
import research.llm.ModelReply;
import research.model.Plan;
import research.model.ResearchQuestion;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The planner: splits "research this company" into a handful of focused questions, each with
 * the web searches that should answer it.
 *
 * The program checks its plan: at most {@code maxQuestions}, every question has a search, and
 * every search mentions the company (a search for "engineering culture" alone would find
 * articles about other companies). If the planner fails, a built-in list of questions is used,
 * so a bad answer from the model never stops the run.
 */
public class PlannerAgent {

    static final String SYSTEM_PROMPT = """
            You are the planner in a small team of research agents. The team prepares someone for a job \
            interview at a company. Search agents will look up each question you write on the web, and a \
            writer agent will turn what they find into interview prep notes.

            Split the research into %d focused questions or fewer. Cover what an interviewer expects a \
            candidate to know: what the company does and for whom, its products, how it makes money and \
            how big it is, its engineering and technology, recent news from the last year, and its culture \
            and interview process. If a role is given, add a question about what that team or role works on.

            For each question write one or two web search queries. Every query must contain the company's \
            name. Prefer queries that find the company's own pages, its engineering blog, and reputable news.

            Answer with JSON only, in this shape:
            {"questions": [{"topic": "Products", "question": "What products does it sell, and to whom?", \
            "queries": ["<company> products", "<company> customers"]}]}
            """;

    private final LocalModel model;
    private final int maxQuestions;

    public PlannerAgent(LocalModel model, int maxQuestions) {
        this.model = model;
        this.maxQuestions = maxQuestions;
    }

    public Plan plan(String company, String role, String focus) {
        long start = System.nanoTime();
        String thinking = "";
        try {
            ModelReply reply = model.chat(SYSTEM_PROMPT.formatted(maxQuestions), userMessage(company, role, focus));
            thinking = reply.thinking();
            List<ResearchQuestion> questions = parse(reply.content(), company, maxQuestions);
            if (questions.isEmpty()) {
                return new Plan(defaults(company, role, maxQuestions), "the planner wrote no usable questions",
                        thinking, millisSince(start));
            }
            return new Plan(questions, null, thinking, millisSince(start));
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return new Plan(defaults(company, role, maxQuestions), "the planner failed: " + e.getMessage(),
                    thinking, millisSince(start));
        }
    }

    static String userMessage(String company, String role, String focus) {
        StringBuilder sb = new StringBuilder("Company: ").append(company).append('\n');
        if (role != null && !role.isBlank()) {
            sb.append("Role the candidate is interviewing for: ").append(role).append('\n');
        }
        if (focus != null && !focus.isBlank()) {
            sb.append("The candidate especially wants to know about: ").append(focus).append('\n');
        }
        return sb.toString();
    }

    /** Reads and checks the planner's answer. Questions with nothing usable in them are skipped. */
    static List<ResearchQuestion> parse(String answer, String company, int maxQuestions) throws Exception {
        JsonNode root = JsonAnswers.object(answer);
        List<ResearchQuestion> out = new ArrayList<>();
        for (JsonNode q : root.path("questions")) {
            if (out.size() >= maxQuestions) {
                break;
            }
            String question = q.path("question").asText("").strip();
            if (question.isBlank()) {
                continue;
            }
            String topic = q.path("topic").asText("").strip();
            if (topic.isBlank()) {
                topic = "Question " + (out.size() + 1);
            }
            Set<String> queries = new LinkedHashSet<>();
            for (JsonNode query : q.path("queries")) {
                String text = query.asText("").strip();
                if (!text.isBlank() && queries.size() < 2) {
                    queries.add(withCompany(text, company));
                }
            }
            if (queries.isEmpty()) {
                queries.add(withCompany(topic, company));
            }
            out.add(new ResearchQuestion(out.size() + 1, trim(topic, 60), trim(question, 300), List.copyOf(queries)));
        }
        return out;
    }

    /** Puts the company's name in front of a query that doesn't already contain it. */
    static String withCompany(String query, String company) {
        String q = trim(query, 200);
        return q.toLowerCase(Locale.ROOT).contains(company.toLowerCase(Locale.ROOT)) ? q : company + " " + q;
    }

    /** The questions used when the planner can't make any. */
    static List<ResearchQuestion> defaults(String company, String role, int maxQuestions) {
        List<String[]> rows = new ArrayList<>(List.of(
                new String[]{"Overview", "What does the company do, for whom, and where is it based?", "what does " + company + " do", company + " about"},
                new String[]{"Products", "What are its main products or services, and who are its customers?", company + " products", company + " customers"},
                new String[]{"Business", "How does it make money, how big is it, and who funds or owns it?", company + " revenue business model", company + " funding OR employees"},
                new String[]{"Engineering", "What technology does it use, and how do its engineering teams work?", company + " engineering blog", company + " tech stack"},
                new String[]{"Recent news", "What has happened at the company in the last year?", company + " news"},
                new String[]{"Culture and interviews", "What is its culture like, and what is its interview process?", company + " interview process", company + " culture values"}));
        if (role != null && !role.isBlank()) {
            rows.add(1, new String[]{"The role", "What would a " + role + " work on there?", company + " " + role});
        }
        List<ResearchQuestion> out = new ArrayList<>();
        for (String[] r : rows) {
            if (out.size() >= maxQuestions) {
                break;
            }
            List<String> queries = new ArrayList<>(List.of(r).subList(2, r.length));
            out.add(new ResearchQuestion(out.size() + 1, r[0], r[1], queries));
        }
        return out;
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    static long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
