package controlplane.runs;

import java.time.Instant;

/**
 * One approval request: a run paused before a consequential action, waiting
 * for the operator. Bound to the run and to whoever initiated it, so a
 * decision is evidence about that run, not a floating yes/no.
 */
public record Approval(
        String id, String runId, String agentId, String action, String summary, String details,
        Status status, String initiatedBy, Instant createdAt,
        Instant decidedAt, String decidedBy, String decisionReason) {

    public enum Status { PENDING, APPROVED, DENIED }
}
