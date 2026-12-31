package research.controlplane;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tier-1 adapter for the agent control plane, M4 orchestration edition.
 * Entirely opt-in: it does anything only when the control plane launched
 * this process and set {@code CONTROL_PLANE_EVENTS=stdout}. Run standalone,
 * every method is a no-op (spawns "succeed" with no child id, approvals
 * pass) and the CLI behaves exactly as it did before the control plane.
 *
 * <p>Protocol: {@code CP_EVENT {json}} lines on stdout. A specialist or
 * researcher job first emits {@code spawn_child} and blocks polling
 * {@code <approvalsDir>/spawn-<spawnId>.json}: the plane admits the child
 * run (attenuated grants, shared tree budget, depth cap) and answers with
 * the child run id, or denies with a reason the swarm records as a failed
 * job. Events for the job then carry {@code childRunId} so the plane
 * meters, policy-checks and traces them as the child. {@code child_done}
 * reports the outcome. Artifact claims and approvals use the same file
 * handshake. Children execute in this process — the plane is honest about
 * that; what it owns is identity, grants, budget, trace and audit.
 */
public final class ControlPlaneEvents {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final boolean enabled;
    private final Path approvalsDir;
    private final Set<String> grants;
    private final long timeoutSeconds;

    /** A spawned child run. {@code runId} is null when standalone or denied. */
    public record Child(String runId, Set<String> grants, String denyReason) {
        public boolean allowed() {
            return denyReason == null;
        }

        static Child standalone() {
            return new Child(null, Set.of(), null);
        }

        static Child denied(String reason) {
            return new Child(null, Set.of(), reason);
        }
    }

    private ControlPlaneEvents(boolean enabled, Path approvalsDir, Set<String> grants,
                               long timeoutSeconds) {
        this.enabled = enabled;
        this.approvalsDir = approvalsDir;
        this.grants = grants;
        this.timeoutSeconds = timeoutSeconds;
    }

    public static ControlPlaneEvents fromEnv() {
        return fromEnv(System::getenv);
    }

    static ControlPlaneEvents fromEnv(java.util.function.Function<String, String> env) {
        boolean enabled = "stdout".equals(env.apply("CONTROL_PLANE_EVENTS"));
        String dir = env.apply("CONTROL_PLANE_APPROVALS_DIR");
        String grants = env.apply("CONTROL_PLANE_GRANTS");
        String timeout = env.apply("CONTROL_PLANE_APPROVAL_TIMEOUT_SECONDS");
        return new ControlPlaneEvents(enabled,
                dir == null ? null : Path.of(dir),
                grants == null || grants.isBlank() ? Set.of()
                        : Arrays.stream(grants.split(",")).map(String::strip).collect(Collectors.toSet()),
                timeout == null ? 0 : Long.parseLong(timeout));
    }

    public static ControlPlaneEvents disabled() {
        return new ControlPlaneEvents(false, null, Set.of(), 0);
    }

    public boolean enabled() {
        return enabled;
    }

    /** Default-deny for the parent run's own tools. */
    public boolean granted(String tool) {
        return !enabled || grants.contains(tool);
    }

    /**
     * Ask the plane to spawn a child run and block for admission. Denial,
     * timeout and interruption all return a denied child: the job does not
     * run without its child identity.
     */
    public Child spawnChild(String agentId, String role, List<String> requestedGrants,
                            List<String> secretEnv) {
        if (!enabled) {
            return Child.standalone();
        }
        if (!granted("spawn_child")) {
            return Child.denied("spawn_child was not granted to this run");
        }
        String spawnId = UUID.randomUUID().toString();
        ObjectNode event = event("spawn_child", null);
        event.put("spawnId", spawnId);
        event.put("agentId", agentId);
        event.put("role", role);
        var grantsNode = event.putArray("grants");
        requestedGrants.forEach(grantsNode::add);
        var secretsNode = event.putArray("secretEnv");
        secretEnv.forEach(secretsNode::add);
        emit(event);
        JsonNode decision = awaitDecision("spawn-" + spawnId + ".json");
        if (decision == null) {
            return Child.denied("control plane did not answer the spawn request");
        }
        if (!"allow".equals(decision.path("decision").asText(""))) {
            return Child.denied(decision.path("reason").asText("spawn denied by control plane"));
        }
        Set<String> childGrants = new java.util.HashSet<>();
        decision.path("grants").forEach(g -> {
            String grant = g.asText("");
            childGrants.add(grant.contains(":") ? grant.substring(0, grant.indexOf(':')) : grant);
        });
        return new Child(decision.path("childRunId").asText(null), Set.copyOf(childGrants), null);
    }

    /** True when the operator killed this child; its result must be discarded. */
    public boolean childKilled(Child child) {
        return enabled && child != null && child.runId() != null && approvalsDir != null
                && Files.isRegularFile(approvalsDir.resolve("child-" + child.runId() + ".killed"));
    }

    public void childDone(Child child, boolean succeeded, String reason) {
        if (!enabled || child == null || child.runId() == null) {
            return;
        }
        ObjectNode event = event("child_done", null);
        event.put("childRunId", child.runId());
        event.put("outcome", succeeded ? "succeeded" : "failed");
        event.put("reason", reason == null ? "" : reason);
        emit(event);
    }

    /** Claim an artifact for the parent (child == null) or a child run. */
    public boolean claimArtifact(Child child, String artifact) {
        if (!enabled) {
            return true;
        }
        String claimId = UUID.randomUUID().toString();
        ObjectNode event = event("claim_artifact", null);
        event.put("claimId", claimId);
        if (child != null && child.runId() != null) {
            event.put("childRunId", child.runId());
        }
        event.put("artifact", artifact);
        emit(event);
        JsonNode decision = awaitDecision("claim-" + claimId + ".json");
        return decision != null && "allow".equals(decision.path("decision").asText(""));
    }

    /** One model turn under a child's identity (or the parent's when child is null). */
    public void turn(Child child, String model, long tokens, long promptTokens,
                     long completionTokens, long durationMs) {
        ObjectNode event = event("turn", child);
        event.put("turns", 1);
        event.put("tokens", tokens);
        if (model != null && !model.isBlank()) {
            event.put("model", model);
        }
        event.put("promptTokens", promptTokens);
        event.put("completionTokens", completionTokens);
        event.put("durationMs", durationMs);
        emit(event);
    }

    public void toolCall(Child child, String tool, String scope) {
        ObjectNode event = event("tool_call", child);
        event.put("tool", tool);
        if (scope != null) {
            event.put("scope", scope);
        }
        emit(event);
    }

    public void toolResult(Child child, String tool, String outcome) {
        ObjectNode event = event("tool_result", child);
        event.put("tool", tool);
        event.put("outcome", outcome == null ? "" : outcome);
        emit(event);
    }

    public void done(String outcome) {
        ObjectNode event = event("done", null);
        event.put("outcome", outcome == null ? "" : outcome);
        emit(event);
    }

    /**
     * Approval gate for a consequential action, under the parent's or a
     * child's identity. Standalone returns true (the CLI's own flags
     * decided); denial/timeout/interruption return false.
     */
    public boolean requestApproval(Child child, String action, String summary, String details) {
        if (!enabled) {
            return true;
        }
        Set<String> effective = child != null && child.runId() != null ? child.grants() : grants;
        if (!effective.contains(action)) {
            toolCall(child, action, null);
            toolResult(child, action, "denied: not granted to this run");
            return false;
        }
        String approvalId = UUID.randomUUID().toString();
        ObjectNode event = event("needs_approval", child);
        event.put("approvalId", approvalId);
        event.put("action", action);
        event.put("summary", summary);
        event.put("details", details == null ? "" : details);
        emit(event);
        JsonNode decision = awaitDecision(approvalId + ".json");
        return decision != null && "approve".equals(decision.path("decision").asText(""));
    }

    private JsonNode awaitDecision(String fileName) {
        if (approvalsDir == null) {
            return null;
        }
        Path decision = approvalsDir.resolve(fileName);
        long deadline = timeoutSeconds > 0
                ? System.nanoTime() + timeoutSeconds * 1_000_000_000L : Long.MAX_VALUE;
        while (System.nanoTime() < deadline) {
            try {
                if (Files.isRegularFile(decision)) {
                    return JSON.readTree(Files.readString(decision, StandardCharsets.UTF_8));
                }
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (IOException e) {
                return null;
            }
        }
        return null;
    }

    private ObjectNode event(String type, Child child) {
        ObjectNode event = JSON.createObjectNode().put("type", type);
        if (child != null && child.runId() != null) {
            event.put("childRunId", child.runId());
        }
        return event;
    }

    private void emit(ObjectNode event) {
        if (!enabled) {
            return;
        }
        synchronized (System.out) {
            try {
                System.out.println("CP_EVENT " + JSON.writeValueAsString(event));
                System.out.flush();
            } catch (IOException ignored) {
                // Events are evidence, not control flow; never fail the run for one.
            }
        }
    }
}
