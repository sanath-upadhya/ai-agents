package controlplane.runs;

import java.util.EnumSet;
import java.util.Set;

/**
 * The run state machine. M1 enters QUEUED, RUNNING and the terminal states;
 * WAITING_APPROVAL and BUDGET_EXCEEDED are defined now so M2 (policy,
 * approvals, budgets) does not have to migrate stored runs to add them.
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
            QUEUED, EnumSet.of(RUNNING, FAILED, KILLED),
            RUNNING, EnumSet.of(WAITING_APPROVAL, SUCCEEDED, FAILED, KILLED, BUDGET_EXCEEDED),
            WAITING_APPROVAL, EnumSet.of(RUNNING, FAILED, KILLED),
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
