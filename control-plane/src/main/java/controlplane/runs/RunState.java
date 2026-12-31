package controlplane.runs;

import java.util.EnumSet;
import java.util.Set;

/**
 * The run state machine. M2 enters WAITING_APPROVAL while a run is paused
 * for an operator decision and BUDGET_EXCEEDED when a cap stops it. A run
 * waiting for approval can still be killed, breach its wall-clock budget,
 * or exit on its own (approval timeout), so every terminal state is
 * reachable from WAITING_APPROVAL.
 */
public enum RunState {
    QUEUED,
    RUNNING,
    WAITING_APPROVAL,
    SUCCEEDED,
    FAILED,
    KILLED,
    BUDGET_EXCEEDED;

    private static final java.util.Map<RunState, Set<RunState>> ALLOWED = java.util.Map.of(
            QUEUED, EnumSet.of(RUNNING, FAILED, KILLED, BUDGET_EXCEEDED),
            RUNNING, EnumSet.of(WAITING_APPROVAL, SUCCEEDED, FAILED, KILLED, BUDGET_EXCEEDED),
            WAITING_APPROVAL, EnumSet.of(RUNNING, SUCCEEDED, FAILED, KILLED, BUDGET_EXCEEDED),
            SUCCEEDED, EnumSet.noneOf(RunState.class),
            FAILED, EnumSet.noneOf(RunState.class),
            KILLED, EnumSet.noneOf(RunState.class),
            BUDGET_EXCEEDED, EnumSet.noneOf(RunState.class));

    public boolean canTransitionTo(RunState next) {
        return ALLOWED.get(this).contains(next);
    }

    public boolean isTerminal() {
        return ALLOWED.get(this).isEmpty();
    }

    /** States a crashed control plane can leave behind; recovered as FAILED (orphaned). */
    public boolean isActive() {
        return this == QUEUED || this == RUNNING || this == WAITING_APPROVAL;
    }
}
