package controlplane.runs;

import java.time.Instant;

/**
 * One entry in the append-only, hash-chained audit log. Each event hashes
 * its predecessor, so editing or deleting history breaks the chain and
 * verification fails. Payloads are redacted before they reach this table.
 */
public record AuditEvent(
        long seq, String runId, Instant at, String actor, String type,
        String payload, String prevHash, String hash) {
}
