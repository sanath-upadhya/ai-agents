package research;

import research.agents.Grounding;
import research.controlplane.ControlPlaneEvents;
import research.agents.PlannerAgent;
import research.agents.SearchAgent;
import research.agents.WriterAgent;
import research.llm.LocalModel;
import research.llm.RecordingModel;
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
    private final RecordingModel plannerModel;
    private final RecordingModel searchModel;
    private final RecordingModel writerModel;
    private final ControlPlaneEvents events;
    private final SearchTool search;
    private final PageFetcher fetcher;
    private final Consumer<String> progress;

    public ResearchSwarm(Settings settings, LocalModel model, SearchTool search, PageFetcher fetcher, Consumer<String> progress) {
        this(settings, model, model, model, search, fetcher, progress);
    }

    public ResearchSwarm(Settings settings, LocalModel model, SearchTool search, PageFetcher fetcher,
                         Consumer<String> progress, ControlPlaneEvents events) {
        this(settings, model, model, model, search, fetcher, progress, events);
    }

    public ResearchSwarm(Settings settings, LocalModel plannerModel, LocalModel searchModel, LocalModel writerModel,
                         SearchTool search, PageFetcher fetcher, Consumer<String> progress) {
        this(settings, plannerModel, searchModel, writerModel, search, fetcher, progress,
                ControlPlaneEvents.disabled());
    }

    public ResearchSwarm(Settings settings, LocalModel plannerModel, LocalModel searchModel, LocalModel writerModel,
                         SearchTool search, PageFetcher fetcher, Consumer<String> progress,
                         ControlPlaneEvents events) {
        this.settings = settings;
        this.plannerModel = new RecordingModel(plannerModel);
        this.searchModel = new RecordingModel(searchModel);
        this.writerModel = new RecordingModel(writerModel);
        this.events = events == null ? ControlPlaneEvents.disabled() : events;
        this.search = search;
        this.fetcher = fetcher;
        this.progress = progress == null ? s -> { } : progress;
    }

    public Research run(String company, String role, String focus, List<String> extraUrls, LocalDate date)
            throws InterruptedException {
        progress.accept("Planner: splitting the research on " + company + " into questions...");
        ControlPlaneEvents.Child plannerChild = events.spawnChild("company-research-planner",
                "planner", List.of("plan_research"), List.of());
        Plan plan;
        if (!plannerChild.allowed()) {
            throw new IllegalStateException("planner could not spawn as a child run: "
                    + plannerChild.denyReason());
        }
        events.toolCall(plannerChild, "plan_research", "research/plan");
        plannerModel.clear();
        plan = new PlannerAgent(plannerModel, settings.maxQuestions()).plan(company, role, focus);
        drainTurns(plannerChild, plannerModel);
        events.toolResult(plannerChild, "plan_research", plan.questions().size() + " questions");
        events.childDone(plannerChild, true, "");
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
        ControlPlaneEvents.Child writerChild = events.spawnChild("company-research-writer",
                "writer", List.of("write_notes"), List.of());
        if (!writerChild.allowed()) {
            throw new IllegalStateException("writer could not spawn as a child run: "
                    + writerChild.denyReason());
        }
        events.toolCall(writerChild, "write_notes", "notes/draft");
        writerModel.clear();
        var notes = new WriterAgent(writerModel).write(company, role, facts);
        drainTurns(writerChild, writerModel);
        events.toolResult(writerChild, "write_notes", "notes drafted");
        events.childDone(writerChild, true, "");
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
                results.add(report(researchAsChild(agent, q)));
            }
            return results;
        }
        ExecutorService pool = Executors.newFixedThreadPool(settings.parallel());
        try {
            List<Future<QuestionResult>> futures = new ArrayList<>();
            for (ResearchQuestion q : questions) {
                futures.add(pool.submit(() -> researchAsChild(agent, q)));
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

    /**
     * One search question as a child run: spawn, search/fetch tool events,
     * model turns from the recording wrapper, artifact claim for its facts,
     * child_done. A denied spawn or an operator kill becomes a failed
     * question result, exactly like a search failure — the swarm continues.
     */
    private QuestionResult researchAsChild(SearchAgent agent, ResearchQuestion q)
            throws InterruptedException {
        ControlPlaneEvents.Child child = events.spawnChild("company-research-search",
                "search:" + q.number() + ":" + q.topic(),
                List.of("search_web", "fetch_page", "report_facts"),
                // Only request the search key when this process actually
                // holds it (the plane injected it for the parent run).
                System.getenv("BRAVE_API_KEY") == null ? List.of() : List.of("BRAVE_API_KEY"));
        if (!child.allowed()) {
            return new QuestionResult(q, List.of(), List.of(), List.of(), List.of(), "",
                    "search child could not spawn: " + child.denyReason(), 0);
        }
        events.toolCall(child, "search_web", "web/search");
        events.toolCall(child, "fetch_page", "web/pages");
        searchModel.clear();
        QuestionResult result = agent.research(q);
        drainTurns(child, searchModel);
        if (events.childKilled(child)) {
            return new QuestionResult(q, result.sourcesRead(), result.problems(), List.of(),
                    result.dropped(), result.thinking(),
                    "killed by the operator; facts discarded", result.modelMillis());
        }
        events.claimArtifact(child, "facts:question-" + q.number());
        events.toolResult(child, "search_web",
                result.sourcesRead().size() + " pages, " + result.facts().size() + " facts");
        events.childDone(child, result.error() == null,
                result.error() == null ? "" : result.error());
        return result;
    }

    private void drainTurns(ControlPlaneEvents.Child child, RecordingModel model) {
        for (RecordingModel.Call call : model.drain()) {
            events.turn(child, settings.model(), call.reply().totalTokens(),
                    call.reply().promptTokens(), call.reply().completionTokens(),
                    call.durationMs());
        }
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
