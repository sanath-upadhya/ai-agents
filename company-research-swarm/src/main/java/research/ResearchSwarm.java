package research;

import research.agents.Grounding;
import research.agents.PlannerAgent;
import research.agents.SearchAgent;
import research.agents.WriterAgent;
import research.llm.LocalModel;
import research.model.Fact;
import research.model.Plan;
import research.model.QuestionResult;
import research.model.Research;
import research.model.ResearchQuestion;
import research.search.SearchTool;
import research.web.PageFetcher;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * The swarm: planner, then one search agent per question, then the writer.
 *
 * <pre>
 *   planner ──► questions ──► search agent 1 ─┐
 *                         ├─► search agent 2 ─┼─► checked facts ──► writer ──► notes
 *                         └─► search agent N ─┘
 * </pre>
 *
 * Search agents run one after another by default: on a 32 GB Mac one local model is the
 * bottleneck, and requests sent at once just queue. {@code --parallel N} runs N at once for a
 * bigger machine. Results are always put back in question order, so the notes come out the
 * same either way.
 */
public class ResearchSwarm {

    private final Settings settings;
    private final LocalModel plannerModel;
    private final LocalModel searchModel;
    private final LocalModel writerModel;
    private final SearchTool search;
    private final PageFetcher fetcher;
    private final Consumer<String> progress;

    public ResearchSwarm(Settings settings, LocalModel model, SearchTool search, PageFetcher fetcher, Consumer<String> progress) {
        this(settings, model, model, model, search, fetcher, progress);
    }

    public ResearchSwarm(Settings settings, LocalModel plannerModel, LocalModel searchModel, LocalModel writerModel,
                         SearchTool search, PageFetcher fetcher, Consumer<String> progress) {
        this.settings = settings;
        this.plannerModel = plannerModel;
        this.searchModel = searchModel;
        this.writerModel = writerModel;
        this.search = search;
        this.fetcher = fetcher;
        this.progress = progress == null ? s -> { } : progress;
    }

    public Research run(String company, String role, String focus, List<String> extraUrls, LocalDate date)
            throws InterruptedException {
        progress.accept("Planner: splitting the research on " + company + " into questions...");
        Plan plan = new PlannerAgent(plannerModel, settings.maxQuestions()).plan(company, role, focus);
        if (plan.fallbackReason() != null) {
            progress.accept("  Using the built-in questions (" + plan.fallbackReason() + ").");
        }
        for (ResearchQuestion q : plan.questions()) {
            progress.accept("  " + q.number() + ". " + q.topic() + ": " + q.question());
        }

        SearchAgent agent = new SearchAgent(searchModel, search, fetcher, company, extraUrls,
                settings.resultsPerQuery(), settings.pagesPerQuestion(), settings.charsPerPage());
        List<QuestionResult> results = runSearchAgents(agent, plan.questions());

        List<Fact> facts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (QuestionResult r : results) {
            for (Fact f : r.facts()) {
                if (seen.add(Grounding.normalize(f.text()))) {
                    facts.add(f);
                }
            }
        }

        progress.accept("Writer: turning " + facts.size() + " checked facts into notes...");
        var notes = new WriterAgent(writerModel).write(company, role, facts);
        if (notes.fallbackReason() != null) {
            progress.accept("  Listing the facts as found (" + notes.fallbackReason() + ").");
        }
        return new Research(company, role, settings.model(), search.name(), date, plan, results, facts, notes);
    }

    private List<QuestionResult> runSearchAgents(SearchAgent agent, List<ResearchQuestion> questions)
            throws InterruptedException {
        List<QuestionResult> results = new ArrayList<>();
        if (settings.parallel() <= 1) {
            for (ResearchQuestion q : questions) {
                progress.accept("Search agent " + q.number() + ": " + q.topic() + "...");
                results.add(report(agent.research(q)));
            }
            return results;
        }
        ExecutorService pool = Executors.newFixedThreadPool(settings.parallel());
        try {
            List<Future<QuestionResult>> futures = new ArrayList<>();
            for (ResearchQuestion q : questions) {
                futures.add(pool.submit(() -> agent.research(q)));
            }
            progress.accept("Search agents: " + questions.size() + " at work, " + settings.parallel() + " at a time...");
            for (Future<QuestionResult> f : futures) {
                try {
                    results.add(report(f.get()));
                } catch (java.util.concurrent.ExecutionException e) {
                    throw new IllegalStateException("a search agent crashed", e.getCause());
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return results;
    }

    private QuestionResult report(QuestionResult r) {
        String line = "  " + r.question().topic() + ": read " + r.sourcesRead().size() + " pages, kept "
                + r.facts().size() + " facts, dropped " + r.dropped().size();
        progress.accept(r.error() == null ? line : line + " (" + r.error() + ")");
        if (r.sourcesRead().isEmpty() && !r.problems().isEmpty()) {
            progress.accept("    " + r.problems().get(0));
        }
        return r;
    }
}
