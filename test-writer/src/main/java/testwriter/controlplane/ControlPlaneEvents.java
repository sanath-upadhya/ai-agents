package testwriter.controlplane;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tier-1 adapter for the agent control plane. Entirely opt-in: it does
 * anything only when the control plane launched this process and set
 * {@code CONTROL_PLANE_EVENTS=stdout} (plus run id, approvals directory and
 * granted tools). Run standalone, every method here is a no-op and the CLI
 * behaves exactly as it did before the control plane existed.
 *
 * <p>Protocol: one JSON object per line on stdout, prefixed
 * {@code CP_EVENT }. The plane strips those lines from the run log,
 * policy-checks and meters them, and audits them. Approval-gated actions
 * emit {@code needs_approval} and then block polling
 * {@code <approvalsDir>/<approvalId>.json} for the operator's decision,
 * which the plane writes atomically. A file handshake is deliberately the
 * simplest robust channel: no port, no auth surface, and it survives the
 * {@code mvn exec:java} launch shape both agents already use.
 */
public final class ControlPlaneEvents {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final boolean enabled;
    private final Path approvalsDir;
    private final Set<String> grants;
    private final long approvalTimeoutSeconds;

    private ControlPlaneEvents(boolean enabled, Path approvalsDir, Set<String> grants,
                               long approvalTimeoutSeconds) {
        this.enabled = enabled;
        this.approvalsDir = approvalsDir;
        this.grants = grants;
        this.approvalTimeoutSeconds = approvalTimeoutSeconds;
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

    /** Default-deny: when the plane launched us, only granted tools may run. */
    public boolean granted(String tool) {
        return !enabled || grants.contains(tool);
    }

    public void turn(long tokens) {
        turn(null, tokens, 0, 0, 0);
    }

    /**
     * One model turn, with what the trace needs: model name, Ollama's real
     * prompt/completion token counts (0 when unreported) and call duration.
     * The prompt itself is never sent.
     */
    public void turn(String model, long tokens, long promptTokens, long completionTokens,
                     long durationMs) {
        ObjectNode event = event("turn");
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

    public void usage(long tokens) {
        ObjectNode event = event("usage");
        event.put("tokens", tokens);
        emit(event);
    }

    public void toolCall(String tool, String scope) {
        ObjectNode event = event("tool_call");
        event.put("tool", tool);
        if (scope != null) {
            event.put("scope", scope);
        }
        emit(event);
    }

    public void toolResult(String tool, String outcome) {
        ObjectNode event = event("tool_result");
        event.put("tool", tool);
        event.put("outcome", outcome == null ? "" : outcome);
        emit(event);
    }

    public void done(String outcome) {
        ObjectNode event = event("done");
        event.put("outcome", outcome == null ? "" : outcome);
        emit(event);
    }

    /**
     * Ask the operator before a consequential action and block for the
     * answer. Returns true when approved — and also when standalone, where
     * there is no operator queue and the CLI's own flags already decided.
     * Denial, timeout and interruption all return false: when in doubt,
     * the consequential thing does not happen.
     */
    public boolean requestApproval(String action, String summary, String details) {
        if (!enabled) {
            return true;
        }
        if (!granted(action)) {
            toolCall(action, null);
            toolResult(action, "denied: not granted to this run");
            return false;
        }
        String approvalId = UUID.randomUUID().toString();
        ObjectNode event = event("needs_approval");
        event.put("approvalId", approvalId);
        event.put("action", action);
        event.put("summary", summary);
        event.put("details", details == null ? "" : details);
        emit(event);
        if (approvalsDir == null) {
            return false;
        }
        Path decision = approvalsDir.resolve(approvalId + ".json");
        long deadline = approvalTimeoutSeconds > 0
                ? System.nanoTime() + approvalTimeoutSeconds * 1_000_000_000L : Long.MAX_VALUE;
        while (System.nanoTime() < deadline) {
            try {
                if (Files.isRegularFile(decision)) {
                    String text = Files.readString(decision, StandardCharsets.UTF_8);
                    return JSON.readTree(text).path("decision").asText("").equals("approve");
                }
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (IOException e) {
                return false;
            }
        }
        return false;
    }

    private ObjectNode event(String type) {
        return JSON.createObjectNode().put("type", type);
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
