package controlplane.replay;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import controlplane.observability.Span;
import controlplane.registry.AgentManifest;
import controlplane.runs.Approval;
import controlplane.runs.AuditEvent;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import controlplane.runs.RunStore;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the public replay bundle for a finished run (M5): a self-contained,
 * versioned JSON document the website renders read-only. This is the only
 * artifact that crosses from the localhost console to the public site, so
 * it is built by allowlist, not by copying run records:
 *
 * <ul>
 *   <li>never included: command argv, working directory, log path, raw log
 *       text, raw prompts (never recorded), secret names or values,
 *       operator identity ({@code initiatedBy}/{@code decidedBy} become
 *       {@code "operator"}), run/span/trace UUIDs (runs are renumbered
 *       {@code run-1}, {@code run-2}, … in tree order);</li>
 *   <li>included: agent + honest shape, role/depth, outcome, timing as
 *       offsets from the root run, grants, budget caps, metered usage,
 *       trace spans, approvals, audit event types with scrubbed payloads,
 *       artifact ownership;</li>
 *   <li>every string passes {@link Scrubber}, and the serialized bundle
 *       must pass {@link Scrubber#check(String)} or export fails closed.</li>
 * </ul>
 *
 * Schema version 1 is documented in {@code control-plane/README.md}
 * ("Public replay export (M5)").
 */
public final class ReplayExporter {

    public static final int SCHEMA_VERSION = 1;

    /** Audit/span payload keys that never leave the machine. */
    private static final Set<String> DROPPED_KEYS = Set.of(
            "run.id", "run.parent_id", "child.run_id", "approval.id",
            "artifact.owner_run_id", "parent.trace_id", "parent.span_id",
            "run.initiated_by", "approval.decided_by", "secrets.requested",
            "secrets.injected", "command", "workingDirectory", "logPath");

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Everything the exporter needs, gathered by RunManager. */
    public record Source(
            RunManager.RunTree tree,
            Map<String, List<Span>> spansByRun,
            Map<String, List<AuditEvent>> auditByRun,
            Map<String, List<Approval>> approvalsByRun,
            Map<String, AgentManifest> manifests,
            Scrubber scrubber,
            boolean sample,
            String label,
            Instant exportedAt) {
    }

    private final Source source;
    private final Map<String, String> refs = new LinkedHashMap<>();
    private Instant epoch;

    public ReplayExporter(Source source) {
        this.source = source;
    }

    /** Export as pretty JSON, failing closed if the scrub-check finds a leak. */
    public String exportJson() {
        ObjectNode bundle = export();
        String json;
        try {
            json = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(bundle);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize replay bundle", e);
        }
        List<String> findings = source.scrubber().check(json);
        if (!findings.isEmpty()) {
            throw new IllegalStateException(
                    "replay export blocked by scrub-check: " + String.join("; ", findings));
        }
        return json;
    }

    public ObjectNode export() {
        Run root = source.tree().run();
        if (!root.state().isTerminal()) {
            throw new IllegalStateException(
                    "only a finished run can be exported as a public replay; run "
                            + root.id() + " is " + root.state());
        }
        epoch = root.createdAt();
        assignRefs(source.tree());

        ObjectNode bundle = JSON.createObjectNode();
        bundle.put("schemaVersion", SCHEMA_VERSION);
        bundle.put("kind", "agent-control-plane-replay");
        bundle.put("sample", source.sample());
        bundle.put("label", scrub(source.label() == null
                ? (source.sample() ? "Sample replay (demo data)" : "Run replay")
                : source.label()));
        bundle.put("exportedAt", source.exportedAt().toString());
        bundle.set("run", runNode(source.tree()));
        ArrayNode artifacts = bundle.putArray("artifacts");
        for (RunStore.ArtifactClaim claim : source.tree().artifacts()) {
            ObjectNode node = artifacts.addObject();
            node.put("artifact", scrub(claim.artifact()));
            node.put("ownerRef", refs.getOrDefault(claim.ownerRunId(), "run-?"));
        }
        bundle.set("totals", usageNode(source.tree().treeUsage()));
        ObjectNode scrub = bundle.putObject("scrub");
        scrub.put("version", Scrubber.SCRUB_VERSION);
        scrub.putArray("excluded").add("command argv").add("working directory")
                .add("log path and raw log text").add("raw prompts")
                .add("secret names and values").add("operator identity")
                .add("run/span/trace ids");
        scrub.putArray("checks").add("secret-shaped tokens").add("email addresses")
                .add("IP addresses").add("home and absolute local paths")
                .add("authorization headers");
        return bundle;
    }

    private void assignRefs(RunManager.RunTree node) {
        refs.put(node.run().id(), "run-" + (refs.size() + 1));
        node.children().forEach(this::assignRefs);
    }

    private ObjectNode runNode(RunManager.RunTree node) {
        Run run = node.run();
        AgentManifest manifest = source.manifests().get(run.agentId());
        ObjectNode out = JSON.createObjectNode();
        out.put("ref", refs.get(run.id()));
        out.put("agentId", run.agentId());
        out.put("displayName", manifest == null ? run.agentId() : manifest.displayName());
        out.put("shape", manifest == null ? "unknown" : manifest.shape().yamlName());
        if (run.role() != null) {
            out.put("role", scrub(run.role()));
        }
        out.put("depth", run.depth());
        out.put("state", run.state().name());
        if (run.exitCode() != null) {
            out.put("exitCode", run.exitCode());
        }
        if (run.failureReason() != null && !run.failureReason().isBlank()) {
            out.put("failureReason", scrub(run.failureReason()));
        }
        out.put("startOffsetMs", offsetMs(run.startedAt() == null ? run.createdAt() : run.startedAt()));
        if (run.startedAt() != null && run.finishedAt() != null) {
            out.put("durationMs", Math.max(0,
                    Duration.between(run.startedAt(), run.finishedAt()).toMillis()));
        }
        ArrayNode grants = out.putArray("grants");
        run.grants().forEach(g -> grants.add(scrub(g)));
        out.set("budget", budgetNode(run.budget()));
        out.set("usage", usageNode(run.usage()));
        out.set("treeUsage", usageNode(node.treeUsage()));
        out.set("spans", spansNode(run.id()));
        out.set("approvals", approvalsNode(run.id()));
        out.set("events", eventsNode(run.id()));
        ArrayNode children = out.putArray("children");
        node.children().forEach(child -> children.add(runNode(child)));
        return out;
    }

    private ArrayNode spansNode(String runId) {
        List<Span> spans = source.spansByRun().getOrDefault(runId, List.of());
        Map<String, Integer> indexBySpanId = new LinkedHashMap<>();
        for (int i = 0; i < spans.size(); i++) {
            indexBySpanId.put(spans.get(i).spanId(), i);
        }
        ArrayNode out = JSON.createArrayNode();
        for (Span span : spans) {
            ObjectNode node = out.addObject();
            node.put("name", scrub(span.name()));
            node.put("kind", span.kind().name());
            node.put("status", span.status().name());
            Integer parent = span.parentSpanId() == null
                    ? null : indexBySpanId.get(span.parentSpanId());
            if (parent != null) {
                node.put("parentIndex", parent);
            }
            node.put("startOffsetMs", offsetMs(span.startAt()));
            if (span.durationMs() != null) {
                node.put("durationMs", span.durationMs());
            }
            ObjectNode attrs = node.putObject("attributes");
            span.attributes().forEach((key, value) -> {
                if (!DROPPED_KEYS.contains(key)) {
                    attrs.set(key, JSON.valueToTree(source.scrubber().scrubValue(value)));
                }
            });
        }
        return out;
    }

    private ArrayNode approvalsNode(String runId) {
        ArrayNode out = JSON.createArrayNode();
        for (Approval approval : source.approvalsByRun().getOrDefault(runId, List.of())) {
            ObjectNode node = out.addObject();
            node.put("action", scrub(approval.action()));
            node.put("summary", scrub(approval.summary()));
            if (approval.details() != null && !approval.details().isBlank()) {
                node.put("details", scrub(approval.details()));
            }
            node.put("status", approval.status().name());
            node.put("requestedOffsetMs", offsetMs(approval.createdAt()));
            if (approval.decidedAt() != null) {
                node.put("waitMs", Math.max(0,
                        Duration.between(approval.createdAt(), approval.decidedAt()).toMillis()));
            }
            if (approval.decisionReason() != null && !approval.decisionReason().isBlank()) {
                node.put("decisionReason", scrub(approval.decisionReason()));
            }
        }
        return out;
    }

    private ArrayNode eventsNode(String runId) {
        ArrayNode out = JSON.createArrayNode();
        for (AuditEvent event : source.auditByRun().getOrDefault(runId, List.of())) {
            ObjectNode node = out.addObject();
            node.put("type", event.type());
            node.put("actor", scrubActor(event.actor()));
            node.put("offsetMs", offsetMs(event.at()));
            node.set("payload", payloadNode(event.payload()));
        }
        return out;
    }

    /** Agent principals and the plane itself are public; people are "operator". */
    private String scrubActor(String actor) {
        if (actor == null || actor.isBlank()) {
            return "operator";
        }
        if (actor.startsWith("agent:") || actor.equals("control-plane")) {
            return scrub(actor);
        }
        return "operator";
    }

    private JsonNode payloadNode(String payload) {
        if (payload == null || payload.isBlank()) {
            return JSON.createObjectNode();
        }
        try {
            JsonNode parsed = JSON.readTree(payload);
            return scrubNode(parsed);
        } catch (JsonProcessingException e) {
            return JSON.getNodeFactory().textNode(scrub(payload));
        }
    }

    private JsonNode scrubNode(JsonNode node) {
        if (node.isObject()) {
            ObjectNode out = JSON.createObjectNode();
            node.fields().forEachRemaining(entry -> {
                if (!DROPPED_KEYS.contains(entry.getKey())) {
                    out.set(entry.getKey(), scrubNode(entry.getValue()));
                }
            });
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = JSON.createArrayNode();
            node.forEach(item -> out.add(scrubNode(item)));
            return out;
        }
        if (node.isTextual()) {
            return JSON.getNodeFactory().textNode(scrub(node.asText()));
        }
        return node;
    }

    private ObjectNode budgetNode(Run.Budget budget) {
        ObjectNode out = JSON.createObjectNode();
        if (budget.maxTurns() != null) out.put("maxTurns", budget.maxTurns());
        if (budget.maxWallClockSeconds() != null) {
            out.put("maxWallClockSeconds", budget.maxWallClockSeconds());
        }
        if (budget.maxTokens() != null) out.put("maxTokens", budget.maxTokens());
        if (budget.maxToolCalls() != null) out.put("maxToolCalls", budget.maxToolCalls());
        if (budget.maxEstimatedUsd() != null) {
            out.put("maxEstimatedUsd", budget.maxEstimatedUsd());
        }
        return out;
    }

    private ObjectNode usageNode(Run.Usage usage) {
        ObjectNode out = JSON.createObjectNode();
        out.put("turns", usage.turns());
        out.put("tokens", usage.tokens());
        out.put("toolCalls", usage.toolCalls());
        out.put("estimatedUsd", usage.estimatedUsd());
        return out;
    }

    private long offsetMs(Instant at) {
        return at == null ? 0 : Math.max(0, Duration.between(epoch, at).toMillis());
    }

    private String scrub(String text) {
        return source.scrubber().scrub(text);
    }
}
