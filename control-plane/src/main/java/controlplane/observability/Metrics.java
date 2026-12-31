package controlplane.observability;

import controlplane.runs.Approval;
import controlplane.runs.Run;
import controlplane.runs.RunState;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Run metrics computed from durable records — runs, approvals and the audit
 * log's tool decisions. No sampling, no estimates: every number is a count
 * or a mean over stored rows, and a rate with no denominator is null rather
 * than a made-up 0 or 100%. Cost is the metered estimated USD, which is
 * honestly 0 for local Ollama runs.
 */
public record Metrics(AgentMetrics overall, Map<String, AgentMetrics> perAgent) {

    public record AgentMetrics(
            String agentId, long runs, long terminalRuns, long succeeded,
            Double successRate, Double avgTokensPerRun, Double avgCostUsdPerRun,
            Double avgDurationMs, long approvals, long approvalsDecided,
            Double avgApprovalWaitMs, long toolCalls, long toolDenials,
            Double toolDenialRate) {
    }

    /** Tool decision counts from the audit log: agentId -> [allowed, denied]. */
    public static Metrics compute(List<Run> runs, List<Approval> approvals,
                                  Map<String, long[]> toolDecisionsByAgent) {
        Map<String, AgentMetrics> perAgent = new LinkedHashMap<>();
        runs.stream().map(Run::agentId).distinct().sorted().forEach(agentId ->
                perAgent.put(agentId, summarize(agentId,
                        runs.stream().filter(r -> r.agentId().equals(agentId)).toList(),
                        approvals.stream().filter(a -> a.agentId().equals(agentId)).toList(),
                        toolDecisionsByAgent.getOrDefault(agentId, new long[]{0, 0}))));
        long[] allDecisions = new long[]{0, 0};
        toolDecisionsByAgent.values().forEach(c -> {
            allDecisions[0] += c[0];
            allDecisions[1] += c[1];
        });
        // Overall counts root runs only (M4): children are already inside
        // their root's tree-rollup usage, so counting every run would
        // double-count tokens and inflate the run count. Per-agent rows
        // still include child runs under their own agent id. Callers pass
        // root runs carrying tree-rollup usage (see RunManager.metrics()).
        List<Run> roots = runs.stream().filter(r -> r.parentRunId() == null).toList();
        return new Metrics(summarize("all", roots, approvals, allDecisions), perAgent);
    }

    private static AgentMetrics summarize(String agentId, List<Run> runs, List<Approval> approvals,
                                          long[] decisions) {
        List<Run> terminal = runs.stream().filter(r -> r.state().isTerminal()).toList();
        long succeeded = terminal.stream().filter(r -> r.state() == RunState.SUCCEEDED).count();
        List<Run> timed = terminal.stream()
                .filter(r -> r.startedAt() != null && r.finishedAt() != null).toList();
        List<Approval> decided = approvals.stream().filter(a -> a.decidedAt() != null).toList();
        long toolCalls = decisions[0] + decisions[1];
        return new AgentMetrics(
                agentId,
                runs.size(),
                terminal.size(),
                succeeded,
                terminal.isEmpty() ? null : (double) succeeded / terminal.size(),
                runs.isEmpty() ? null
                        : runs.stream().mapToLong(r -> r.usage().tokens()).average().orElse(0),
                runs.isEmpty() ? null
                        : runs.stream().mapToDouble(r -> r.usage().estimatedUsd()).average().orElse(0),
                timed.isEmpty() ? null : timed.stream()
                        .mapToLong(r -> Duration.between(r.startedAt(), r.finishedAt()).toMillis())
                        .average().orElse(0),
                approvals.size(),
                decided.size(),
                decided.isEmpty() ? null : decided.stream()
                        .mapToLong(a -> Duration.between(a.createdAt(), a.decidedAt()).toMillis())
                        .average().orElse(0),
                toolCalls,
                decisions[1],
                toolCalls == 0 ? null : (double) decisions[1] / toolCalls);
    }
}
