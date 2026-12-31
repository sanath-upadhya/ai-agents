package controlplane.web;

import controlplane.evals.EvalService;
import controlplane.observability.Metrics;
import controlplane.observability.ObservabilityStore.ApprovedModel;
import controlplane.observability.ObservabilityStore.EvalCase;
import controlplane.observability.ObservabilityStore.EvalRun;
import controlplane.observability.Span;
import controlplane.registry.AgentManifest;
import controlplane.runs.Approval;
import controlplane.runs.AuditEvent;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The operations API. Localhost only (see application.properties); there is
 * no authentication yet because there is no network exposure to authenticate
 * against — that changes before any VPS deploy, not after. M2 adds the
 * approval queue, per-run audit trail and chain verification, and launch
 * options for grants, budget and scoped secret names (never values). M3
 * adds the run trace timeline, metrics, and the eval gate (launch/import/
 * record scores, promote a model version, promote a trace to an eval case).
 */
@RestController
@RequestMapping("/api")
public final class ApiController {

    private final RunManager runManager;
    private final EvalService evalService;
    private final ExecutorService logTailExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "control-plane-log-tail");
        thread.setDaemon(true);
        return thread;
    });

    public ApiController(RunManager runManager, EvalService evalService) {
        this.runManager = runManager;
        this.evalService = evalService;
    }

    public record LaunchRequest(String agentId, List<String> args, String initiatedBy,
                                List<String> grants, Run.Budget budget, List<String> secretEnv) {
    }

    public record DecideRequest(String decision, String decidedBy, String reason) {
    }

    public record ClaimArtifactRequest(String artifact) {
    }

    @GetMapping("/agents")
    public List<AgentManifest> agents() {
        return runManager.agents();
    }

    @PostMapping("/runs")
    public ResponseEntity<Run> launch(@RequestBody LaunchRequest request) {
        if (request == null || request.agentId() == null || request.agentId().isBlank()) {
            throw new IllegalArgumentException("agentId is required");
        }
        Run run = runManager.launch(request.agentId(),
                request.args() == null ? List.of() : request.args(),
                new RunManager.LaunchOptions(request.initiatedBy(), request.grants(),
                        request.budget(), request.secretEnv()));
        return ResponseEntity.status(HttpStatus.CREATED).body(run);
    }

    @GetMapping("/runs")
    public List<Run> runs() {
        return runManager.runs(100);
    }

    @GetMapping("/runs/{id}")
    public Run run(@PathVariable("id") String id) {
        return runManager.find(id)
                .orElseThrow(() -> new NoSuchElementException("unknown run: " + id));
    }

    /**
     * M4 run tree: the run, its descendants, combined (tree) usage and the
     * tree's artifact ownership. Combined cost is the tree usage; estimated
     * USD is honestly 0 for local Ollama runs.
     */
    @GetMapping("/runs/{id}/tree")
    public RunManager.RunTree tree(@PathVariable("id") String id) {
        return runManager.tree(id);
    }

    /**
     * M5 public replay bundle: scrubbed, self-contained JSON for the
     * read-only website page. Finished runs only; export fails closed if
     * the scrub-check finds anything leak-shaped. {@code ?sample=true}
     * labels demo data as sample in the bundle itself.
     */
    @GetMapping(value = "/runs/{id}/replay", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> replay(
            @PathVariable("id") String id,
            @org.springframework.web.bind.annotation.RequestParam(
                    value = "sample", defaultValue = "false") boolean sample,
            @org.springframework.web.bind.annotation.RequestParam(
                    value = "label", required = false) String label) {
        String json = runManager.replayBundle(id, sample, label);
        return ResponseEntity.ok()
                .header("Content-Disposition",
                        "attachment; filename=\"replay-" + id + ".json\"")
                .body(json);
    }

    /** Claim an artifact for a run inside its tree (single-owner rule). */
    @PostMapping("/runs/{id}/artifacts")
    public ResponseEntity<?> claimArtifact(@PathVariable("id") String id,
                                           @RequestBody ClaimArtifactRequest request) {
        if (request == null || request.artifact() == null || request.artifact().isBlank()) {
            throw new IllegalArgumentException("artifact is required");
        }
        var claim = runManager.claimArtifact(id, request.artifact());
        if (!claim.ownerRunId().equals(id)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "artifact", claim.artifact(),
                    "ownerRunId", claim.ownerRunId(),
                    "error", "artifact already owned by run " + claim.ownerRunId()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(claim);
    }

    /** Pending approvals by default; ?status=APPROVED|DENIED|ALL for history. */
    @GetMapping("/approvals")
    public List<Approval> approvals(
            @org.springframework.web.bind.annotation.RequestParam(value = "status", required = false)
            String status) {
        if (status == null || status.isBlank() || status.equalsIgnoreCase("PENDING")) {
            return runManager.approvals(Approval.Status.PENDING);
        }
        if (status.equalsIgnoreCase("ALL")) {
            return runManager.approvals(null);
        }
        try {
            return runManager.approvals(Approval.Status.valueOf(status.toUpperCase()));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("status must be PENDING, APPROVED, DENIED or ALL");
        }
    }

    @PostMapping("/approvals/{id}/decide")
    public Approval decide(@PathVariable("id") String id, @RequestBody DecideRequest request) {
        if (request == null || request.decision() == null) {
            throw new IllegalArgumentException("decision is required (approve|deny)");
        }
        boolean approve = switch (request.decision().toLowerCase()) {
            case "approve", "approved" -> true;
            case "deny", "denied" -> false;
            default -> throw new IllegalArgumentException("decision must be approve or deny");
        };
        return runManager.decide(id, approve, request.decidedBy(), request.reason());
    }

    /** The run's hash-chained audit trail, oldest first. Payloads are redacted. */
    @GetMapping("/runs/{id}/audit")
    public List<AuditEvent> audit(@PathVariable("id") String id) {
        run(id);
        return runManager.audit(id);
    }

    /** Recompute the audit hash chain; false means history was tampered with. */
    @GetMapping("/audit/verify")
    public Map<String, Boolean> verifyAudit() {
        return Map.of("valid", runManager.verifyAudit());
    }

    /** The run's trace: OTel-shaped spans, oldest first. Attributes are redacted. */
    @GetMapping("/runs/{id}/trace")
    public List<Span> trace(@PathVariable("id") String id) {
        run(id);
        return runManager.trace(id);
    }

    /** Success rate, tokens/cost per run, approval wait, tool denial rate. */
    @GetMapping("/metrics")
    public Metrics metrics() {
        return runManager.metrics();
    }

    public record EvalLaunchRequest(String agentId, String model, Integer runsPerCase,
                                    String initiatedBy) {
    }

    public record EvalImportRequest(String agentId, String model, String resultsPath,
                                    String initiatedBy) {
    }

    public record EvalRecordRequest(String agentId, String model, Double f1, Double recall,
                                    Double precision, String initiatedBy) {
    }

    public record PromoteRequest(Boolean force, String reason, String promotedBy) {
    }

    public record PromoteTraceRequest(String title, String description, String createdBy) {
    }

    /** Eval runs, most recent first; ?agent=<id> filters. */
    @GetMapping("/evals")
    public List<EvalRun> evals(
            @org.springframework.web.bind.annotation.RequestParam(value = "agent", required = false)
            String agent) {
        return evalService.evals(agent);
    }

    @GetMapping("/evals/{id}")
    public EvalRun eval(@PathVariable("id") String id) {
        return evalService.eval(id);
    }

    /** Launch model-eval for a model (needs Ollama); scores land when the run finishes. */
    @PostMapping("/evals/launch")
    public ResponseEntity<EvalRun> launchEval(@RequestBody EvalLaunchRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("agentId and model are required");
        }
        EvalRun eval = evalService.launch(request.agentId(), request.model(),
                request.runsPerCase() == null ? 1 : request.runsPerCase(), request.initiatedBy());
        return ResponseEntity.status(HttpStatus.CREATED).body(eval);
    }

    /** Import an existing model-eval results.json from inside the repo/data dir. */
    @PostMapping("/evals/import")
    public ResponseEntity<EvalRun> importEval(@RequestBody EvalImportRequest request) {
        if (request == null || request.resultsPath() == null) {
            throw new IllegalArgumentException("agentId, model and resultsPath are required");
        }
        EvalRun eval = evalService.importResults(request.agentId(), request.model(),
                request.resultsPath(), request.initiatedBy());
        return ResponseEntity.status(HttpStatus.CREATED).body(eval);
    }

    /** Record scores directly; source is labelled manual, never disguised. */
    @PostMapping("/evals/record")
    public ResponseEntity<EvalRun> recordEval(@RequestBody EvalRecordRequest request) {
        if (request == null || request.f1() == null) {
            throw new IllegalArgumentException("agentId, model and f1 are required");
        }
        EvalRun eval = evalService.recordManual(request.agentId(), request.model(), request.f1(),
                request.recall(), request.precision(), request.initiatedBy());
        return ResponseEntity.status(HttpStatus.CREATED).body(eval);
    }

    /** Promote the eval's model to the agent's approved default (gate-checked). */
    @PostMapping("/evals/{id}/promote")
    public ApprovedModel promote(@PathVariable("id") String id,
                                 @RequestBody(required = false) PromoteRequest request) {
        PromoteRequest req = request == null ? new PromoteRequest(null, null, null) : request;
        return evalService.promote(id, Boolean.TRUE.equals(req.force()), req.reason(), req.promotedBy());
    }

    /** Approved default model per agent, as set by promotion. */
    @GetMapping("/evals/approved")
    public List<ApprovedModel> approvedModels() {
        return evalService.approvedModels();
    }

    /** Promote a run's trace to a draft eval case (scrubbed; needs diff + answer key). */
    @PostMapping("/runs/{id}/promote-to-eval-case")
    public ResponseEntity<EvalCase> promoteTrace(@PathVariable("id") String id,
                                                 @RequestBody(required = false) PromoteTraceRequest request) {
        PromoteTraceRequest req = request == null ? new PromoteTraceRequest(null, null, null) : request;
        EvalCase evalCase = evalService.promoteTrace(id, req.title(), req.description(), req.createdBy());
        return ResponseEntity.status(HttpStatus.CREATED).body(evalCase);
    }

    @GetMapping("/eval-cases")
    public List<EvalCase> evalCases() {
        return evalService.evalCases();
    }

    @GetMapping("/eval-cases/{id}")
    public EvalCase evalCase(@PathVariable("id") String id) {
        return evalService.evalCase(id);
    }

    @PostMapping("/runs/{id}/kill")
    public Run kill(@PathVariable("id") String id) {
        return runManager.kill(id);
    }

    /** The run's captured stdout/stderr so far, as plain text. */
    @GetMapping(value = "/runs/{id}/log", produces = MediaType.TEXT_PLAIN_VALUE)
    public String log(@PathVariable("id") String id) throws IOException {
        Path logFile = Path.of(run(id).logPath());
        // Lines were redacted before writing; redact again on the way out in
        // case this run's secrets are still held in memory.
        return Files.exists(logFile)
                ? runManager.redactorFor(id).redact(Files.readString(logFile, StandardCharsets.UTF_8)) : "";
    }

    /**
     * Live log tail as server-sent events: existing lines first, then new
     * lines as the agent writes them, then a {@code done} event once the run
     * is terminal and the log is drained.
     */
    @GetMapping(value = "/runs/{id}/log/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamLog(@PathVariable("id") String id) {
        Run run = run(id);
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        logTailExecutor.submit(() -> tail(run, emitter));
        return emitter;
    }

    private void tail(Run run, SseEmitter emitter) {
        Path logFile = Path.of(run.logPath());
        try {
            while (!Files.exists(logFile)) {
                if (runManager.find(run.id()).map(r -> r.state().isTerminal()).orElse(true)) {
                    emitter.send(SseEmitter.event().name("done").data(""));
                    emitter.complete();
                    return;
                }
                Thread.sleep(100);
            }
            try (BufferedReader reader = Files.newBufferedReader(logFile, StandardCharsets.UTF_8)) {
                while (true) {
                    String line = reader.readLine();
                    if (line != null) {
                        emitter.send(SseEmitter.event().name("line").data(runManager.redactorFor(run.id()).redact(line)));
                        continue;
                    }
                    boolean terminal = runManager.find(run.id())
                            .map(r -> r.state().isTerminal()).orElse(true);
                    if (terminal) {
                        // One last drain in case the final lines landed with the exit.
                        String rest;
                        while ((rest = reader.readLine()) != null) {
                            emitter.send(SseEmitter.event().name("line").data(runManager.redactorFor(run.id()).redact(rest)));
                        }
                        emitter.send(SseEmitter.event().name("done").data(""));
                        emitter.complete();
                        return;
                    }
                    Thread.sleep(200);
                }
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            emitter.completeWithError(e);
        }
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> notFound(NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> badRequest(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }
}
