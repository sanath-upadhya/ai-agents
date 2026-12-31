package controlplane.web;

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
 * options for grants, budget and scoped secret names (never values).
 */
@RestController
@RequestMapping("/api")
public final class ApiController {

    private final RunManager runManager;
    private final ExecutorService logTailExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "control-plane-log-tail");
        thread.setDaemon(true);
        return thread;
    });

    public ApiController(RunManager runManager) {
        this.runManager = runManager;
    }

    public record LaunchRequest(String agentId, List<String> args, String initiatedBy,
                                List<String> grants, Run.Budget budget, List<String> secretEnv) {
    }

    public record DecideRequest(String decision, String decidedBy, String reason) {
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
