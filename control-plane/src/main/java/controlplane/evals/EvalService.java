package controlplane.evals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import controlplane.observability.ObservabilityStore;
import controlplane.observability.ObservabilityStore.ApprovedModel;
import controlplane.observability.ObservabilityStore.EvalCase;
import controlplane.observability.ObservabilityStore.EvalRun;
import controlplane.observability.Span;
import controlplane.policy.Redactor;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import controlplane.runs.RunState;
import controlplane.runs.RunStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * The eval gate (M3): {@code model-eval} wired as a regression gate per
 * agent/model version.
 *
 * <p>An eval records how one model scored on the model-eval suite (13
 * planted-bug PR cases; primary score F1) <em>for</em> one agent. Scores
 * arrive three ways, always labelled: {@code launch} (the plane runs
 * model-eval through the normal run machinery and ingests its
 * {@code results.json} when the run finishes), {@code import} (an existing
 * results.json from a standalone run), and {@code manual} (scores recorded
 * directly). The suite measures pr-review skill — pr-reviewer's exact
 * prompt — so gating test-writer or docs-sync on it is a proxy for general
 * model quality, not a direct measure of those agents. The gate says so
 * rather than pretending otherwise.
 *
 * <p>Delta and gate: each finished eval is compared with a baseline — the
 * eval that earned the agent's currently approved model, else the previous
 * finished eval for the agent. F1 dropping more than the threshold
 * (default 0.05) is BLOCKED, any smaller drop is WARN, otherwise PASS; no
 * baseline is PASS with the reason recorded.
 *
 * <p>Promote means: this model version becomes the agent's approved default
 * in registry state, and the plane injects it via the manifest's
 * {@code modelEnv} on future launches (operator environment still wins).
 * A BLOCKED eval cannot be promoted unless forced with a reason; either
 * way the decision is written to the hash-chained audit log. There is no
 * public deployment to promote to — this is a local system.
 */
public final class EvalService {

    public static final String SUITE = "model-eval";
    public static final double DEFAULT_MAX_F1_DROP = 0.05;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RunManager runManager;
    private final RunStore runStore;
    private final ObservabilityStore store;
    private final Path repoRoot;
    private final Path dataDir;
    private final double maxF1Drop;

    public EvalService(RunManager runManager, RunStore runStore, ObservabilityStore store,
                       Path repoRoot, Path dataDir, double maxF1Drop) {
        this.runManager = runManager;
        this.runStore = runStore;
        this.store = store;
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.maxF1Drop = maxF1Drop;
        runManager.addFinishListener(this::onRunFinished);
    }

    public List<EvalRun> evals(String agentId) {
        return store.listEvals(agentId, 100);
    }

    public EvalRun eval(String id) {
        return store.findEval(id).orElseThrow(() -> new NoSuchElementException("unknown eval: " + id));
    }

    public List<ApprovedModel> approvedModels() {
        return store.approvedModels();
    }

    /**
     * Launch model-eval for one model through the run machinery. The eval
     * record is PENDING until the run finishes and results.json is ingested.
     * Needs Ollama with the model pulled — that is the operator's Mac step.
     */
    public EvalRun launch(String agentId, String model, int runsPerCase, String initiatedBy) {
        requireAgent(agentId);
        requireModel(model);
        if (runsPerCase < 1 || runsPerCase > 10) {
            throw new IllegalArgumentException("runsPerCase must be between 1 and 10");
        }
        String id = UUID.randomUUID().toString();
        Path outDir = dataDir.resolve("evals").resolve(id);
        // Record first, launch second: a fast eval must not finish before
        // its record exists for the finish listener to ingest into.
        EvalRun eval = new EvalRun(id, agentId, model, SUITE, "launch", "PENDING",
                null, outDir.resolve("results.json").toString(),
                null, null, null, null, null, null, null, null,
                null, null, null, null, null, Instant.now(), null);
        store.insertEval(eval);
        Run run = runManager.launch(SUITE,
                List.of("--models", model, "--runs", String.valueOf(runsPerCase),
                        "--out", outDir.toString()),
                new RunManager.LaunchOptions(initiatedBy, null, null, null));
        eval = new EvalRun(id, agentId, model, SUITE, "launch", "PENDING",
                run.id(), eval.resultsPath(),
                null, null, null, null, null, null, null, null,
                null, null, null, null, null, eval.createdAt(), null);
        store.updateEval(eval);
        // If it somehow finished before the run id was recorded, ingest now.
        runManager.find(run.id()).filter(r -> r.state().isTerminal())
                .ifPresent(this::onRunFinished);
        runStore.appendAudit(run.id(), actor(initiatedBy), "eval.launched",
                "{\"eval\":\"" + id + "\",\"agent\":\"" + agentId + "\",\"model\":"
                        + json(model) + "}");
        return eval;
    }

    /** Import an existing model-eval results.json (path under the repo or data dir). */
    public EvalRun importResults(String agentId, String model, String resultsPath, String initiatedBy) {
        requireAgent(agentId);
        requireModel(model);
        Path path = Path.of(resultsPath).toAbsolutePath().normalize();
        if (!path.startsWith(repoRoot) && !path.startsWith(dataDir)) {
            throw new IllegalArgumentException(
                    "resultsPath must be inside the repo or the control-plane data dir: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("no results file at " + path);
        }
        JsonNode summary = modelSummary(readJson(path), model);
        EvalRun eval = scored(agentId, model, "import", null, path.toString(), summary);
        store.insertEval(eval);
        runStore.appendAudit(null, actor(initiatedBy), "eval.imported",
                "{\"eval\":\"" + eval.id() + "\",\"agent\":\"" + agentId + "\",\"model\":"
                        + json(model) + ",\"f1\":" + eval.f1() + ",\"gate\":\"" + eval.gate() + "\"}");
        return eval;
    }

    /** Record scores directly (source labelled manual; for plumbing and history). */
    public EvalRun recordManual(String agentId, String model, double f1, Double recall,
                                Double precision, String initiatedBy) {
        requireAgent(agentId);
        requireModel(model);
        if (f1 < 0 || f1 > 1) {
            throw new IllegalArgumentException("f1 must be between 0 and 1");
        }
        ObjectNode summary = JSON.createObjectNode();
        summary.put("model", model);
        summary.put("f1", f1);
        if (recall != null) {
            summary.put("recall", recall);
        }
        if (precision != null) {
            summary.put("precision", precision);
        }
        EvalRun eval = scored(agentId, model, "manual", null, null, summary);
        store.insertEval(eval);
        runStore.appendAudit(null, actor(initiatedBy), "eval.recorded",
                "{\"eval\":\"" + eval.id() + "\",\"agent\":\"" + agentId + "\",\"model\":"
                        + json(model) + ",\"f1\":" + f1 + ",\"gate\":\"" + eval.gate() + "\"}");
        return eval;
    }

    /**
     * Promote this eval's model to the agent's approved default. BLOCKED
     * evals need {@code force} plus a reason; the decision is audited.
     */
    public ApprovedModel promote(String evalId, boolean force, String reason, String promotedBy) {
        EvalRun eval = eval(evalId);
        if (!"FINISHED".equals(eval.status())) {
            throw new IllegalStateException("eval " + evalId + " is " + eval.status()
                    + "; only a finished eval can be promoted");
        }
        if ("BLOCKED".equals(eval.gate()) && !force) {
            throw new IllegalStateException("eval gate BLOCKED promotion of " + eval.model()
                    + " for " + eval.agentId() + ": " + eval.gateReason()
                    + " (force with a reason to override)");
        }
        if ("BLOCKED".equals(eval.gate()) && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("forcing a blocked promotion requires a reason");
        }
        ApprovedModel approved = new ApprovedModel(eval.agentId(), eval.model(), eval.id(),
                actor(promotedBy), Instant.now());
        store.approveModel(approved);
        runStore.appendAudit(eval.runId(), approved.promotedBy(), "eval.promoted",
                "{\"eval\":\"" + eval.id() + "\",\"agent\":\"" + eval.agentId() + "\",\"model\":"
                        + json(eval.model()) + ",\"gate\":\"" + eval.gate() + "\",\"forced\":" + force
                        + ",\"reason\":" + json(reason == null ? "" : reason) + "}");
        return approved;
    }

    // ---- Trace -> eval case ----

    /**
     * Promote a finished run's trace to a draft eval case. The case is
     * scrubbed (run secrets if still held, plus secret-shaped patterns),
     * stored in the database, and exported under
     * {@code data/eval-cases/<id>/} in model-eval's case format
     * ({@code case.json} + {@code diff.patch}) alongside the scrubbed
     * {@code trace.json}. A trace carries no diff and no answer key, so
     * {@code expected} starts empty: a human must add the diff and the
     * planted-issue answer key before model-eval can score it. Until then
     * it is a recorded regression candidate, not a runnable case.
     */
    public EvalCase promoteTrace(String runId, String title, String description, String createdBy) {
        Run run = runManager.find(runId)
                .orElseThrow(() -> new NoSuchElementException("unknown run: " + runId));
        List<Span> spans = runManager.trace(runId);
        Redactor redactor = runManager.redactorFor(runId);
        String caseTitle = title == null || title.isBlank()
                ? "Regression from " + run.agentId() + " run " + runId.substring(0, 8) : title.strip();
        String caseDescription = description == null || description.isBlank()
                ? defaultDescription(run, spans) : description.strip();
        ObjectNode caseJson = JSON.createObjectNode();
        caseJson.put("title", redactor.redact(caseTitle));
        caseJson.put("description", redactor.redact(caseDescription));
        caseJson.putArray("expected");
        String traceJson = redactor.redact(spansJson(spans));
        String id = UUID.randomUUID().toString();
        Path exportDir = dataDir.resolve("eval-cases").resolve(id);
        try {
            Files.createDirectories(exportDir);
            Files.writeString(exportDir.resolve("case.json"),
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(caseJson),
                    StandardCharsets.UTF_8);
            Files.writeString(exportDir.resolve("diff.patch"),
                    "# TODO: paste the diff this case should review (git diff output).\n"
                            + "# Promoted from control-plane run " + runId + " (" + run.agentId()
                            + ", " + run.state() + "). Add the answer key to case.json \"expected\"\n"
                            + "# before copying this folder into model-eval/cases/.\n",
                    StandardCharsets.UTF_8);
            Files.writeString(exportDir.resolve("trace.json"), traceJson, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot export eval case " + id, e);
        }
        EvalCase evalCase = new EvalCase(id, runId, run.agentId(), caseJson.get("title").asText(),
                caseJson.get("description").asText(), caseJson.toString(), traceJson,
                exportDir.toString(), Instant.now(), actor(createdBy));
        store.insertEvalCase(evalCase);
        runStore.appendAudit(runId, evalCase.createdBy(), "eval_case.promoted",
                "{\"case\":\"" + id + "\",\"agent\":\"" + run.agentId() + "\",\"spans\":"
                        + spans.size() + "}");
        return evalCase;
    }

    public List<EvalCase> evalCases() {
        return store.listEvalCases(100);
    }

    public EvalCase evalCase(String id) {
        return store.findEvalCase(id)
                .orElseThrow(() -> new NoSuchElementException("unknown eval case: " + id));
    }

    private String defaultDescription(Run run, List<Span> spans) {
        StringBuilder text = new StringBuilder();
        text.append("Promoted from a ").append(run.agentId()).append(" run that ended ")
                .append(run.state()).append(" (turns ").append(run.usage().turns())
                .append(", tokens ").append(run.usage().tokens())
                .append(", tool calls ").append(run.usage().toolCalls()).append("). ");
        if (run.failureReason() != null) {
            text.append("Failure: ").append(run.failureReason()).append(". ");
        }
        text.append("Trace spans: ");
        spans.forEach(span -> text.append(span.name()).append("; "));
        text.append("Add the diff and answer key before use as a model-eval case.");
        return text.toString();
    }

    // ---- Ingestion and gate ----

    private void onRunFinished(Run run) {
        store.findEvalByRunId(run.id()).ifPresent(eval -> {
            if (!"PENDING".equals(eval.status())) {
                return;
            }
            if (run.state() != RunState.SUCCEEDED) {
                store.updateEval(withStatus(eval, "FAILED",
                        "eval run ended " + run.state()
                                + (run.failureReason() == null ? "" : ": " + run.failureReason())));
                return;
            }
            try {
                JsonNode summary = modelSummary(readJson(Path.of(eval.resultsPath())), eval.model());
                store.updateEval(scored(eval, summary));
                EvalRun done = store.findEval(eval.id()).orElseThrow();
                runStore.appendAudit(run.id(), "control-plane", "eval.finished",
                        "{\"eval\":\"" + eval.id() + "\",\"agent\":\"" + eval.agentId()
                                + "\",\"model\":" + json(eval.model()) + ",\"f1\":" + done.f1()
                                + ",\"deltaF1\":" + done.deltaF1()
                                + ",\"gate\":\"" + done.gate() + "\"}");
            } catch (RuntimeException e) {
                store.updateEval(withStatus(eval, "FAILED",
                        "could not ingest results.json: " + e.getMessage()));
            }
        });
    }

    private EvalRun scored(String agentId, String model, String source, String runId,
                           String resultsPath, JsonNode summary) {
        EvalRun pending = new EvalRun(UUID.randomUUID().toString(), agentId, model, SUITE, source,
                "PENDING", runId, resultsPath, null, null, null, null, null, null, null, null,
                null, null, null, null, null, Instant.now(), null);
        return scored(pending, summary);
    }

    /** Fill scores from a model summary node, compute delta and gate. */
    private EvalRun scored(EvalRun eval, JsonNode summary) {
        double f1 = number(summary, "f1");
        EvalRun baseline = baselineFor(eval);
        Double delta = baseline == null || baseline.f1() == null ? null : f1 - baseline.f1();
        String gate;
        String gateReason;
        if (delta == null) {
            gate = "PASS";
            gateReason = "no baseline eval for " + eval.agentId() + " yet; first score on record";
        } else if (delta < -maxF1Drop) {
            gate = "BLOCKED";
            gateReason = "F1 dropped " + round(-delta) + " vs baseline " + baseline.model()
                    + " (" + round(baseline.f1()) + " -> " + round(f1)
                    + "), more than the allowed " + maxF1Drop;
        } else if (delta < 0) {
            gate = "WARN";
            gateReason = "F1 dropped " + round(-delta) + " vs baseline " + baseline.model()
                    + ", within the allowed " + maxF1Drop;
        } else {
            gate = "PASS";
            gateReason = "F1 held or improved vs baseline " + baseline.model()
                    + " (" + round(baseline.f1()) + " -> " + round(f1) + ")";
        }
        return new EvalRun(eval.id(), eval.agentId(), eval.model(), eval.suite(), eval.source(),
                "FINISHED", eval.runId(), eval.resultsPath(),
                f1, nullableNumber(summary, "recall"), nullableNumber(summary, "precision"),
                nullableNumber(summary, "namedRecall"), nullableNumber(summary, "highSeverityRecall"),
                nullableNumber(summary, "falseAlarmsPerCleanReview"),
                nullableInt(summary, "reviews"), nullableInt(summary, "failedReviews"),
                baseline == null ? null : baseline.id(), delta, gate, gateReason,
                summary.toString(), eval.createdAt(), Instant.now());
    }

    /**
     * Baseline: the eval that earned the approved model for this agent,
     * else the most recent finished eval for the agent (excluding itself).
     */
    private EvalRun baselineFor(EvalRun eval) {
        var approved = store.approvedModel(eval.agentId());
        if (approved.isPresent() && approved.get().evalId() != null
                && !approved.get().evalId().equals(eval.id())) {
            EvalRun baseline = store.findEval(approved.get().evalId()).orElse(null);
            if (baseline != null && "FINISHED".equals(baseline.status())) {
                return baseline;
            }
        }
        return store.listEvals(eval.agentId(), 50).stream()
                .filter(other -> !other.id().equals(eval.id()) && "FINISHED".equals(other.status()))
                .findFirst().orElse(null);
    }

    private EvalRun withStatus(EvalRun eval, String status, String reason) {
        return new EvalRun(eval.id(), eval.agentId(), eval.model(), eval.suite(), eval.source(),
                status, eval.runId(), eval.resultsPath(), eval.f1(), eval.recall(), eval.precision(),
                eval.namedRecall(), eval.highSeverityRecall(), eval.falseAlarmsPerClean(),
                eval.reviews(), eval.failedReviews(), eval.baselineEvalId(), eval.deltaF1(),
                eval.gate(), reason, eval.summaryJson(), eval.createdAt(), Instant.now());
    }

    /** The models[] entry for one model in a model-eval results.json. */
    static JsonNode modelSummary(JsonNode results, String model) {
        for (JsonNode entry : results.path("models")) {
            if (model.equals(entry.path("model").asText())) {
                return entry;
            }
        }
        throw new IllegalArgumentException("results.json has no scores for model '" + model
                + "' (skipped or not run?)");
    }

    private JsonNode readJson(Path path) {
        try {
            return JSON.readTree(path.toFile());
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read " + path + ": " + e.getMessage());
        }
    }

    private void requireAgent(String agentId) {
        if (agentId == null || runManager.agents().stream().noneMatch(a -> a.id().equals(agentId))) {
            throw new IllegalArgumentException("unknown agent: " + agentId);
        }
    }

    private static void requireModel(String model) {
        if (model == null || model.isBlank() || model.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("model is required and must not contain whitespace");
        }
    }

    private static String actor(String who) {
        return who == null || who.isBlank() ? "operator" : who.strip();
    }

    private static double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isNumber()) {
            throw new IllegalArgumentException("eval summary is missing numeric '" + field + "'");
        }
        return value.asDouble();
    }

    private static Double nullableNumber(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() && !Double.isNaN(value.asDouble()) ? value.asDouble() : null;
    }

    private static Integer nullableInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asInt() : null;
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (IOException e) {
            return "\"\"";
        }
    }

    /** Spans as JSON with ISO timestamps (no JavaTime module assumed). */
    private static String spansJson(List<Span> spans) {
        var array = JSON.createArrayNode();
        for (Span span : spans) {
            ObjectNode node = array.addObject();
            node.put("traceId", span.traceId());
            node.put("spanId", span.spanId());
            node.put("parentSpanId", span.parentSpanId());
            node.put("runId", span.runId());
            node.put("name", span.name());
            node.put("kind", span.kind().name());
            node.put("startAt", span.startAt().toString());
            node.put("endAt", span.endAt() == null ? null : span.endAt().toString());
            node.put("status", span.status().name());
            node.set("attributes", JSON.valueToTree(span.attributes()));
        }
        return array.toString();
    }
}
