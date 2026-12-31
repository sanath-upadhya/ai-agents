package swarm;

import swarm.agents.LeadAgent;
import swarm.agents.Specialist;
import swarm.agents.SpecialistPrompt;
import swarm.diff.Chunk;
import swarm.diff.DiffChunker;
import swarm.github.ChangedFile;
import swarm.github.PullRequest;
import swarm.controlplane.ControlPlaneEvents;
import swarm.llm.LocalModel;
import swarm.llm.RecordingModel;
import swarm.llm.ModelReply;
import swarm.review.AgentStats;
import swarm.review.DroppedFinding;
import swarm.review.DuplicateMerger;
import swarm.review.Finding;
import swarm.review.FindingParser;
import swarm.review.MergedFinding;
import swarm.review.SpecialistResult;
import swarm.review.SwarmReview;
import swarm.review.Verdict;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * Runs the swarm: specialists first, then the lead.
 *
 * <pre>
 *                      ┌─> security agent    ─┐
 *   PR diff ─> pieces ─┼─> performance agent ─┼─> checked findings ─> lead agent ─> review
 *                      ├─> tests agent       ─┤
 *                      └─> correctness agent ─┘
 * </pre>
 *
 * Each (specialist, piece) pair is one job: one request to the model. Jobs run one after
 * another by default, because one Mac running one 19 GB model is the bottleneck: sending
 * four requests at once only makes them queue, or, if Ollama is set to run them together,
 * needs a separate context's worth of memory for each. With {@code parallel > 1} the jobs
 * go to a small thread pool, for a bigger machine or a server.
 *
 * Results are always put back in job order, so the review is the same however the jobs ran.
 */
public class ReviewSwarm {

    /** One request: one specialist reviewing one piece. */
    private record Job(int index, Specialist agent, Chunk chunk) {
        String label() {
            return agent.displayName() + " agent, " + chunk.label();
        }
    }

    /** What came back from a job. */
    private record JobResult(Job job, SpecialistResult result, String thinking, String problem, double seconds) {
    }

    private final RecordingModel specialistModel;
    private final RecordingModel leadModel;
    private final ControlPlaneEvents events;
    private final DiffChunker chunker;
    private final List<Specialist> agents;
    private final int parallel;
    private final int leadMaxFindings;
    private final String specialistModelName;
    private final String leadModelName;
    private final Consumer<String> progress;

    /**
     * @param leadModel the lead agent's model, or null to merge findings with code only (--no-lead)
     */
    public ReviewSwarm(LocalModel specialistModel, LocalModel leadModel, DiffChunker chunker, List<Specialist> agents,
                       int parallel, int leadMaxFindings, String specialistModelName, String leadModelName,
                       Consumer<String> progress) {
        this(specialistModel, leadModel, chunker, agents, parallel, leadMaxFindings,
                specialistModelName, leadModelName, progress, ControlPlaneEvents.disabled());
    }

    public ReviewSwarm(LocalModel specialistModel, LocalModel leadModel, DiffChunker chunker, List<Specialist> agents,
                       int parallel, int leadMaxFindings, String specialistModelName, String leadModelName,
                       Consumer<String> progress, ControlPlaneEvents events) {
        this.specialistModel = new RecordingModel(specialistModel);
        this.leadModel = leadModel == null ? null : new RecordingModel(leadModel);
        this.events = events == null ? ControlPlaneEvents.disabled() : events;
        this.chunker = chunker;
        this.agents = List.copyOf(agents);
        this.parallel = Math.max(1, parallel);
        this.leadMaxFindings = Math.max(1, leadMaxFindings);
        this.specialistModelName = specialistModelName;
        this.leadModelName = leadModel == null ? null : leadModelName;
        this.progress = progress;
    }

    public SwarmReview review(PullRequest pr, List<ChangedFile> files) throws InterruptedException {
        DiffChunker.Plan plan = chunker.plan(files);
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Map<String, String> thinking = new LinkedHashMap<>();

        if (plan.chunks().isEmpty()) {
            return new SwarmReview(pr, specialistModelName, leadModelName, agents,
                    "Nothing to review: no file in this PR has a readable diff.", Verdict.LOOKS_GOOD, false,
                    List.of(), List.of(), List.of(), 0, 0, 0, 0, plan.skipped(), notes, problems, thinking);
        }

        // 1. The specialists.
        List<Job> jobs = new ArrayList<>();
        for (Chunk chunk : plan.chunks()) {
            for (Specialist agent : agents) {
                jobs.add(new Job(jobs.size(), agent, chunk));
            }
        }
        progress.accept(plan.reviewedLines() + " changed lines in " + plan.chunks().size()
                + (plan.chunks().size() == 1 ? " piece" : " pieces") + ", " + agents.size()
                + (agents.size() == 1 ? " specialist" : " specialists") + ": " + jobs.size()
                + (jobs.size() == 1 ? " request" : " requests")
                + (parallel > 1 ? ", up to " + parallel + " at a time." : ", one at a time."));

        List<JobResult> results = runAll(pr, files, jobs);

        // 2. Number every finding, in job order, and collect summaries and thinking.
        List<Finding> all = new ArrayList<>();
        Map<Specialist, List<String>> summaries = new EnumMap<>(Specialist.class);
        agents.forEach(a -> summaries.put(a, new ArrayList<>()));
        int failed = 0;
        for (JobResult r : results) {
            if (r.thinking() != null && !r.thinking().isBlank()) {
                thinking.put(r.job().label(), r.thinking());
            }
            if (r.problem() != null) {
                problems.add(r.problem());
                failed++;
                continue;
            }
            summaries.get(r.job().agent()).add(r.result().summary());
            for (Finding f : r.result().findings()) {
                all.add(f.withId(all.size() + 1));
            }
        }
        progress.accept("The specialists raised " + all.size() + (all.size() == 1 ? " finding." : " findings."));

        // 3. The lead agent, or code if there is no lead.
        List<MergedFinding> merged;
        List<DroppedFinding> dropped = List.of();
        String summary = null;
        Verdict verdict = null;
        boolean leadDecided = false;

        if (failed == jobs.size()) {
            merged = List.of();
            summary = "The review didn't complete: no specialist could review the PR. See the problems below.";
        } else if (leadModel == null) {
            merged = DuplicateMerger.merge(all);
            notes.add("No lead agent this run (--no-lead): duplicates were merged by code, and nothing was dropped.");
        } else {
            List<Finding> forLead = all;
            List<Finding> overflow = List.of();
            if (all.size() > leadMaxFindings) {
                List<Finding> byWorst = all.stream()
                        .sorted(Comparator.comparingInt((Finding f) -> Finding.severityRank(f.severity()))
                                .thenComparingInt(Finding::id))
                        .toList();
                forLead = byWorst.subList(0, leadMaxFindings);
                overflow = byWorst.subList(leadMaxFindings, byWorst.size());
                notes.add("The specialists raised " + all.size() + " findings; the lead agent read the "
                        + leadMaxFindings + " most severe, and code merged the other " + overflow.size() + ".");
            }
            progress.accept("Lead agent is merging and checking " + forLead.size()
                    + (forLead.size() == 1 ? " finding..." : " findings..."));
            long started = System.nanoTime();
            LeadAgent.Decision decision = null;
            ControlPlaneEvents.Child leadChild = events.spawnChild("pr-review-lead", "lead",
                    List.of("merge_findings", "report_review"), List.of());
            if (!leadChild.allowed()) {
                problems.add("The lead agent could not spawn as a child run ("
                        + leadChild.denyReason() + "), so duplicates were merged by code instead.");
            } else try {
                events.toolCall(leadChild, "merge_findings", "findings/all");
                leadModel.clear();
                decision = new LeadAgent(leadModel).decide(pr, summaries, forLead);
                for (RecordingModel.Call call : leadModel.drain()) {
                    events.turn(leadChild, leadModelName, call.reply().totalTokens(),
                            call.reply().promptTokens(), call.reply().completionTokens(),
                            call.durationMs());
                }
                events.toolResult(leadChild, "merge_findings",
                        decision == null ? "unparseable answer" : "merged");
                events.childDone(leadChild, decision != null,
                        decision == null ? "lead answer not in expected format" : "");
                if (decision == null) {
                    problems.add("The lead agent's answer wasn't in the expected format, so duplicates were merged by code instead and nothing was dropped.");
                }
            } catch (InterruptedException e) {
                events.childDone(leadChild, false, "interrupted");
                throw e;
            } catch (Exception e) {
                events.childDone(leadChild, false, String.valueOf(e.getMessage()));
                problems.add("The lead agent couldn't finish (" + e.getMessage()
                        + "), so duplicates were merged by code instead and nothing was dropped.");
            }
            progress.accept(String.format("  done in %.0f s", (System.nanoTime() - started) / 1e9));

            if (decision != null) {
                leadDecided = true;
                List<MergedFinding> combined = new ArrayList<>(decision.kept());
                combined.addAll(DuplicateMerger.merge(overflow));
                merged = DuplicateMerger.sortWorstFirst(combined);
                dropped = decision.dropped();
                summary = decision.summary();
                verdict = decision.verdict();
                notes.addAll(decision.notes());
                if (decision.thinking() != null && !decision.thinking().isBlank()) {
                    thinking.put("Lead agent", decision.thinking());
                }
            } else {
                merged = DuplicateMerger.merge(all);
            }
        }

        if (summary == null) {
            summary = summaryByCode(summaries);
        }
        if (verdict == null) {
            verdict = Verdict.fromFindings(merged);
        }

        return new SwarmReview(pr, specialistModelName, leadModelName, agents, summary, verdict, leadDecided,
                merged, dropped, stats(results, all, merged, dropped), plan.chunks().size(), plan.reviewedLines(),
                jobs.size(), failed, plan.skipped(), notes, problems, thinking);
    }

    /** Runs the jobs one at a time, or on a small pool, and returns results in job order. */
    private List<JobResult> runAll(PullRequest pr, List<ChangedFile> files, List<Job> jobs) throws InterruptedException {
        if (parallel == 1) {
            List<JobResult> results = new ArrayList<>();
            for (Job job : jobs) {
                progress.accept("[" + (job.index() + 1) + "/" + jobs.size() + "] " + job.label() + "...");
                JobResult r = run(pr, files, job);
                progress.accept(String.format("  done in %.0f s, %d findings", r.seconds(),
                        r.result() == null ? 0 : r.result().findings().size()));
                results.add(r);
            }
            return results;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(parallel, jobs.size()));
        try {
            List<Future<JobResult>> futures = new ArrayList<>();
            for (Job job : jobs) {
                futures.add(pool.submit(() -> {
                    JobResult r = run(pr, files, job);
                    progress.accept(String.format("  %s: done in %.0f s", job.label(), r.seconds()));
                    return r;
                }));
            }
            List<JobResult> results = new ArrayList<>();
            for (int i = 0; i < futures.size(); i++) {
                try {
                    results.add(futures.get(i).get());
                } catch (ExecutionException e) {
                    Job job = jobs.get(i);
                    results.add(new JobResult(job, null, null,
                            "Couldn't run the " + job.label() + ": " + e.getCause(), 0));
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private JobResult run(PullRequest pr, List<ChangedFile> files, Job job) throws InterruptedException {
        long started = System.nanoTime();
        ControlPlaneEvents.Child child = events.spawnChild("pr-review-specialist",
                "specialist:" + job.agent().displayName() + ":" + job.chunk().label(),
                List.of("review_diff", "report_findings"), List.of());
        if (!child.allowed()) {
            return new JobResult(job, null, null, "Couldn't spawn the " + job.label()
                    + " as a child run: " + child.denyReason(),
                    (System.nanoTime() - started) / 1e9);
        }
        try {
            events.toolCall(child, "review_diff", "diff/chunk-" + (job.index() + 1));
            specialistModel.clear();
            ModelReply reply = specialistModel.chat(SpecialistPrompt.SYSTEM_PROMPT,
                    SpecialistPrompt.userMessage(pr, files, job.chunk(), job.agent()));
            for (RecordingModel.Call call : specialistModel.drain()) {
                events.turn(child, specialistModelName, call.reply().totalTokens(),
                        call.reply().promptTokens(), call.reply().completionTokens(),
                        call.durationMs());
            }
            double seconds = (System.nanoTime() - started) / 1e9;
            if (events.childKilled(child)) {
                events.toolResult(child, "review_diff", "discarded: child killed by operator");
                return new JobResult(job, null, reply.thinking(),
                        "The " + job.label() + " was killed by the operator; its findings were discarded.",
                        seconds);
            }
            SpecialistResult result = FindingParser.parse(reply.content(), job.agent(), job.chunk());
            events.toolResult(child, "review_diff",
                    result.parsed() ? result.findings().size() + " findings" : "unparseable answer");
            events.childDone(child, result.parsed(),
                    result.parsed() ? "" : "answer not in expected format");
            if (!result.parsed()) {
                return new JobResult(job, null, reply.thinking(), "The " + job.label()
                        + " answered in an unexpected format. Its raw answer:\n" + reply.content(), seconds);
            }
            return new JobResult(job, result, reply.thinking(), null, seconds);
        } catch (InterruptedException e) {
            events.childDone(child, false, "interrupted");
            throw e;
        } catch (Exception e) {
            events.childDone(child, false, String.valueOf(e.getMessage()));
            return new JobResult(job, null, null, "Couldn't run the " + job.label() + ": " + e.getMessage(),
                    (System.nanoTime() - started) / 1e9);
        }
    }

    /** Without a lead, the summary is each specialist's own words, one line each. */
    private static String summaryByCode(Map<Specialist, List<String>> summaries) {
        StringBuilder s = new StringBuilder();
        summaries.forEach((agent, list) -> {
            String joined = String.join(" ", list.stream().filter(x -> !x.isBlank()).toList());
            if (!joined.isBlank()) {
                s.append("- **").append(agent.displayName()).append(":** ").append(joined).append('\n');
            }
        });
        return s.isEmpty() ? "(No summary: the agents gave none.)" : s.toString().strip();
    }

    private List<AgentStats> stats(List<JobResult> results, List<Finding> all, List<MergedFinding> merged,
                                   List<DroppedFinding> dropped) {
        Map<Integer, Finding> byId = new LinkedHashMap<>();
        all.forEach(f -> byId.put(f.id(), f));
        Map<Specialist, int[]> counts = new EnumMap<>(Specialist.class); // raised, kept, merged, dropped, failed
        Map<Specialist, Double> seconds = new EnumMap<>(Specialist.class);
        for (Specialist a : agents) {
            counts.put(a, new int[5]);
            seconds.put(a, 0.0);
        }
        for (JobResult r : results) {
            seconds.merge(r.job().agent(), r.seconds(), Double::sum);
            if (r.problem() != null) {
                counts.get(r.job().agent())[4]++;
            }
        }
        all.forEach(f -> counts.get(f.agent())[0]++);
        for (MergedFinding m : merged) {
            for (int i = 0; i < m.sourceIds().size(); i++) {
                Finding f = byId.get(m.sourceIds().get(i));
                if (f != null) {
                    counts.get(f.agent())[i == 0 ? 1 : 2]++;
                }
            }
        }
        dropped.forEach(d -> counts.get(d.finding().agent())[3]++);
        return agents.stream().map(a -> {
            int[] c = counts.get(a);
            return new AgentStats(a, c[0], c[1], c[2], c[3], seconds.get(a), c[4]);
        }).toList();
    }
}
