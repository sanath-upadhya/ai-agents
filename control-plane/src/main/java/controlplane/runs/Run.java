package controlplane.runs;

import java.time.Instant;
import java.util.List;

/**
 * One launched run, as persisted in SQLite and returned by the API.
 * {@code command} is the exact argv that was (or will be) executed, so a run
 * record is evidence of what ran, not just which agent was asked for.
 *
 * <p>M2 adds identity and evidence: {@code principal} is the agent principal
 * ({@code agent:<id>}), the run {@code id} is the short-lived run identity,
 * {@code initiatedBy} records on whose behalf it runs, {@code grants} are the
 * tool:scope grants admitted for this run (a subset of the manifest,
 * default-deny for everything else), and {@code budget}/{@code usage} are
 * the caps and what has been metered. Secret values are never in a run record.
 */
public record Run(
        String id, String agentId, RunState state, List<String> command,
        String workingDirectory, String logPath, Integer exitCode, String failureReason,
        Instant createdAt, Instant startedAt, Instant finishedAt,
        String principal, String initiatedBy, List<String> grants, Budget budget, Usage usage,
        String parentRunId, int depth, String role) {

    /** Per-run caps. Null means uncapped on that axis; local Ollama cost is 0. */
    public record Budget(Integer maxTurns, Integer maxWallClockSeconds, Long maxTokens,
                         Integer maxToolCalls, Double maxEstimatedUsd) {
        public static final Budget NONE = new Budget(null, null, null, null, null);
    }

    /**
     * Metered consumption, from Tier-1 usage events and the wall clock.
     * Turns, tool calls and time are always real; tokens are real only when
     * the model reports them (Ollama does), otherwise 0, never estimated.
     * Estimated USD is 0 for local runs.
     */
    public record Usage(long turns, long tokens, long toolCalls, double estimatedUsd) {
        public static final Usage ZERO = new Usage(0, 0, 0, 0.0);
        public Usage plus(long dTurns, long dTokens, long dToolCalls, double dUsd) {
            return new Usage(turns + dTurns, tokens + dTokens, toolCalls + dToolCalls, estimatedUsd + dUsd);
        }
        public Usage plus(Usage other) {
            return plus(other.turns, other.tokens, other.toolCalls, other.estimatedUsd);
        }
    }

    public Run {
        command = command == null ? List.of() : List.copyOf(command);
        grants = grants == null ? List.of() : List.copyOf(grants);
        principal = principal == null ? "agent:" + agentId : principal;
        initiatedBy = initiatedBy == null || initiatedBy.isBlank() ? "operator" : initiatedBy;
        budget = budget == null ? Budget.NONE : budget;
        usage = usage == null ? Usage.ZERO : usage;
    }

    /** M1 constructor, kept for tests and orphan fixtures. */
    public Run(String id, String agentId, RunState state, List<String> command,
               String workingDirectory, String logPath, Integer exitCode, String failureReason,
               Instant createdAt, Instant startedAt, Instant finishedAt) {
        this(id, agentId, state, command, workingDirectory, logPath, exitCode, failureReason,
                createdAt, startedAt, finishedAt, null, null, List.of(), Budget.NONE, Usage.ZERO,
                null, 0, null);
    }

    /** M2/M3 constructor (before the M4 run tree). */
    public Run(String id, String agentId, RunState state, List<String> command,
               String workingDirectory, String logPath, Integer exitCode, String failureReason,
               Instant createdAt, Instant startedAt, Instant finishedAt,
               String principal, String initiatedBy, List<String> grants, Budget budget, Usage usage) {
        this(id, agentId, state, command, workingDirectory, logPath, exitCode, failureReason,
                createdAt, startedAt, finishedAt, principal, initiatedBy, grants, budget, usage,
                null, 0, null);
    }

    public boolean isChild() {
        return parentRunId != null;
    }

    Run withState(RunState next) {
        if (!state.canTransitionTo(next)) {
            throw new IllegalStateException("run " + id + " cannot move from " + state + " to " + next);
        }
        return copy(next, exitCode, failureReason, startedAt, finishedAt, usage);
    }

    Run started(Instant when) {
        return copy(withState(RunState.RUNNING).state, exitCode, failureReason, when, finishedAt, usage);
    }

    Run finished(RunState terminal, Integer code, String reason, Instant when) {
        return copy(withState(terminal).state, code, reason, startedAt, when, usage);
    }

    Run withUsage(Usage next) {
        return copy(state, exitCode, failureReason, startedAt, finishedAt, next);
    }

    private Run copy(RunState nextState, Integer code, String reason,
                     Instant started, Instant finished, Usage nextUsage) {
        return new Run(id, agentId, nextState, command, workingDirectory, logPath,
                code, reason, createdAt, started, finished,
                principal, initiatedBy, grants, budget, nextUsage, parentRunId, depth, role);
    }
}
