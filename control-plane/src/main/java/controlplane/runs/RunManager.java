package controlplane.runs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import controlplane.policy.PolicyEngine;
import controlplane.policy.Redactor;
import controlplane.registry.AgentManifest;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Launches runs, owns their state transitions, enforces policy and budgets,
 * ingests Tier-1 events, holds the approval queue and the kill switch.
 *
 * <p>M2 guarantees, on top of M1's durable state machine:
 * <ul>
 *   <li>Admission: grants are a subset of the manifest (default-deny),
 *       budget caps may only tighten the manifest caps, requested secrets
 *       must be declared in the manifest's {@code secretEnv}.</li>
 *   <li>Identity: each run records its agent principal, its own run id as
 *       run identity, and {@code initiatedBy}; approvals bind to both.</li>
 *   <li>Tier-1 events ({@code CP_EVENT {json}} lines on stdout, opt-in via
 *       env the plane sets) are policy-checked, metered and audited live.
 *       Out-of-grant tool calls are denied and audited; the run continues
 *       with the denial as the tool result (the agent adapter enforces the
 *       same grant list before executing, so a denied tool never runs).</li>
 *   <li>Approvals pause the run in WAITING_APPROVAL; the agent blocks on a
 *       decision file in its run directory until the operator decides, the
 *       run is killed, or its wall-clock budget breaches.</li>
 *   <li>Budget breach (turns/tokens/tool calls/estimated USD/wall clock)
 *       stops the process gracefully and records BUDGET_EXCEEDED with the
 *       reason. Tokens are metered only when the model reports them.</li>
 *   <li>Secrets are injected per run from the plane's environment, held in
 *       memory only for redaction, and never persisted: output lines are
 *       redacted before they reach the log file, events, audit or API.</li>
 * </ul>
 */
public final class RunManager implements AutoCloseable {

    /** Tier-1 event prefix on the agent's stdout. See README for the protocol. */
    static final String EVENT_PREFIX = "CP_EVENT ";

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Launch options beyond agent + args. All optional; nulls mean defaults. */
    public record LaunchOptions(String initiatedBy, List<String> grants, Run.Budget budget,
                                List<String> secretEnv) {
        public static final LaunchOptions DEFAULTS = new LaunchOptions(null, null, null, null);
    }

    private final Map<String, AgentManifest> registry;
    private final RunStore store;
    private final Path repoRoot;
    private final Path dataDir;
    private final ProcessRunner processRunner;
    private final ExecutorService executor;
    private final PolicyEngine policy = new PolicyEngine();
    private final Map<String, ProcessRunner.RunningProcess> live = new ConcurrentHashMap<>();
    private final Set<String> killRequested = ConcurrentHashMap.newKeySet();
    private final Map<String, String> budgetBreaches = new ConcurrentHashMap<>();
    /** Injected secret values per run, memory only, for redaction. Never persisted. */
    private final Map<String, List<String>> runSecrets = new ConcurrentHashMap<>();
    /** Environment source, replaceable in tests so planted secrets stay planted. */
    private final java.util.function.Function<String, String> envSource;

    public RunManager(Map<String, AgentManifest> registry, RunStore store,
                      Path repoRoot, Path dataDir) {
        this(registry, store, repoRoot, dataDir, new ProcessRunner(),
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "control-plane-run");
                    thread.setDaemon(true);
                    return thread;
                }), System::getenv);
    }

    RunManager(Map<String, AgentManifest> registry, RunStore store, Path repoRoot, Path dataDir,
               ProcessRunner processRunner, ExecutorService executor,
               java.util.function.Function<String, String> envSource) {
        this.registry = registry;
        this.store = store;
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.processRunner = processRunner;
        this.executor = executor;
        this.envSource = envSource;
    }

    /** Recover runs a previous process left active. Call once at startup. */
    public int recoverOrphans() {
        int recovered = store.recoverOrphans(Instant.now());
        if (recovered > 0) {
            store.appendAudit(null, "control-plane", "runs.orphans_recovered",
                    "{\"count\":" + recovered + "}");
        }
        return recovered;
    }

    public List<AgentManifest> agents() {
        return registry.values().stream()
                .sorted(java.util.Comparator.comparing(AgentManifest::id))
                .toList();
    }

    public Optional<Run> find(String runId) {
        return store.findById(runId);
    }

    public List<Run> runs(int limit) {
        return store.list(limit);
    }

    public List<Approval> approvals(Approval.Status status) {
        return store.listApprovals(status, 200);
    }

    public List<AuditEvent> audit(String runId) {
        return store.auditForRun(runId, 1000);
    }

    public boolean verifyAudit() {
        return store.verifyAuditChain();
    }

    /** Redactor for a run's persisted/shown text (log tail, details). */
    public Redactor redactorFor(String runId) {
        return new Redactor(runSecrets.getOrDefault(runId, List.of()));
    }

    public Run launch(String agentId, List<String> args) {
        return launch(agentId, args, LaunchOptions.DEFAULTS);
    }

    /**
     * Admit and queue a run. Admission failures (unknown/disabled agent,
     * undeclared grant, loosened budget, undeclared secret) are audited and
     * thrown; the QUEUED record is durable before this method returns.
     */
    public Run launch(String agentId, List<String> args, LaunchOptions options) {
        LaunchOptions opts = options == null ? LaunchOptions.DEFAULTS : options;
        String initiatedBy = opts.initiatedBy() == null || opts.initiatedBy().isBlank()
                ? "operator" : opts.initiatedBy().strip();
        try {
            AgentManifest manifest = registry.get(agentId);
            if (manifest == null) {
                throw new NoSuchElementException("unknown agent: " + agentId);
            }
            if (!manifest.enabled()) {
                throw new IllegalStateException("agent is registered but not enabled: " + agentId);
            }
            PolicyEngine.Admission admission = policy.admit(manifest, opts.grants(), opts.budget());
            List<String> secretNames = opts.secretEnv() == null ? List.of() : opts.secretEnv();
            for (String name : secretNames) {
                if (!manifest.secretEnv().contains(name)) {
                    throw new IllegalArgumentException("secret '" + name + "' is not declared in "
                            + agentId + "'s secretEnv (default-deny: secrets are injected only when declared)");
                }
                if (envSource.apply(name) == null) {
                    throw new IllegalArgumentException("secret '" + name
                            + "' is declared but not set in the control plane's environment");
                }
            }
            Path workingDirectory = repoRoot.resolve(manifest.workingDirectory()).normalize();
            if (!workingDirectory.startsWith(repoRoot) || !Files.isDirectory(workingDirectory)) {
                throw new IllegalStateException("working directory for " + agentId
                        + " does not exist inside the repo: " + workingDirectory);
            }
            String id = UUID.randomUUID().toString();
            Path runDir = dataDir.resolve("runs").resolve(id);
            Path logFile = runDir.resolve("output.log");
            Run queued = new Run(id, agentId, RunState.QUEUED, manifest.commandFor(args),
                    workingDirectory.toString(), logFile.toString(), null, null,
                    Instant.now(), null, null,
                    manifest.principal(), initiatedBy, admission.grants(), admission.budget(), Run.Usage.ZERO);
            store.insert(queued);
            store.appendAudit(id, initiatedBy, "run.admitted",
                    "{\"agent\":\"" + agentId + "\",\"principal\":\"" + manifest.principal()
                            + "\",\"grants\":" + json(admission.grants())
                            + ",\"budget\":" + json(admission.budget())
                            + ",\"secretEnv\":" + json(secretNames) + "}");
            List<String> secretValues = new ArrayList<>();
            for (String name : secretNames) {
                secretValues.add(envSource.apply(name));
            }
            // Allowlisted variables with secret-shaped names are redacted too,
            // even though manifests should declare real secrets in secretEnv.
            for (String name : manifest.envAllowlist()) {
                String value = envSource.apply(name);
                if (value != null && name.matches(".*(TOKEN|SECRET|PASSWORD|KEY).*")) {
                    secretValues.add(value);
                }
            }
            runSecrets.put(id, List.copyOf(secretValues));
            executor.submit(() -> execute(manifest, queued, admission.grantedTools(), secretNames));
            return queued;
        } catch (RuntimeException e) {
            store.appendAudit(null, initiatedBy, "run.admission_denied",
                    "{\"agent\":\"" + agentId + "\",\"reason\":" + json(String.valueOf(e.getMessage())) + "}");
            throw e;
        }
    }

    /**
     * Decide a pending approval: record it, audit it, and hand the decision
     * to the blocked agent through its run directory. The run returns to
     * RUNNING; the agent itself applies or discards the gated action.
     */
    public Approval decide(String approvalId, boolean approve, String decidedBy, String reason) {
        Approval current = store.findApproval(approvalId)
                .orElseThrow(() -> new NoSuchElementException("unknown approval: " + approvalId));
        String actor = decidedBy == null || decidedBy.isBlank() ? "operator" : decidedBy.strip();
        Approval decided = store.decideApproval(approvalId,
                approve ? Approval.Status.APPROVED : Approval.Status.DENIED,
                actor, reason, Instant.now());
        store.appendAudit(decided.runId(), actor, "approval.decided",
                "{\"approval\":\"" + approvalId + "\",\"action\":\"" + decided.action()
                        + "\",\"decision\":\"" + decided.status() + "\",\"initiatedBy\":\""
                        + decided.initiatedBy() + "\",\"reason\":" + json(reason == null ? "" : reason) + "}");
        Path approvalsDir = dataDir.resolve("runs").resolve(decided.runId()).resolve("approvals");
        try {
            Files.createDirectories(approvalsDir);
            Path tmp = approvalsDir.resolve(approvalId + ".json.tmp");
            Path dest = approvalsDir.resolve(approvalId + ".json");
            Files.writeString(tmp, "{\"decision\":\"" + (approve ? "approve" : "deny")
                    + "\",\"decidedBy\":" + json(actor) + ",\"reason\":" + json(reason == null ? "" : reason) + "}",
                    StandardCharsets.UTF_8);
            Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot hand approval decision to run " + decided.runId(), e);
        }
        Run run = store.findById(decided.runId()).orElse(null);
        if (run != null && run.state() == RunState.WAITING_APPROVAL && live.containsKey(run.id())) {
            store.update(run.withState(RunState.RUNNING));
        }
        return decided;
    }

    /**
     * Kill a queued or running run. Returns the run as now recorded; a running
     * process is terminated and its waiter records KILLED. Killing a terminal
     * run is a no-op that returns it unchanged.
     */
    public Run kill(String runId) {
        Run run = store.findById(runId)
                .orElseThrow(() -> new NoSuchElementException("unknown run: " + runId));
        if (run.state().isTerminal()) {
            return run;
        }
        killRequested.add(runId);
        store.appendAudit(runId, "operator", "run.kill_requested", "{}");
        ProcessRunner.RunningProcess process = live.get(runId);
        if (process != null) {
            process.kill();
            return store.findById(runId).orElse(run);
        }
        if (run.state() == RunState.QUEUED) {
            Run killed = run.finished(RunState.KILLED, null, "killed before it started", Instant.now());
            store.update(killed);
            return killed;
        }
        Run killed = run.finished(RunState.KILLED, null,
                "killed; no live process was owned by this control plane", Instant.now());
        store.update(killed);
        return killed;
    }

    private void execute(AgentManifest manifest, Run queued, List<String> grantedTools,
                         List<String> secretNames) {
        Run current = store.findById(queued.id()).orElse(queued);
        if (current.state() != RunState.QUEUED) {
            return; // killed while queued; kill() already recorded it
        }
        Run running = current.started(Instant.now());
        store.update(running); // persisted before the process exists
        store.appendAudit(running.id(), running.principal(), "run.started",
                "{\"command\":" + json(running.command()) + "}");
        Path runDir = dataDir.resolve("runs").resolve(running.id());
        Path approvalsDir = runDir.resolve("approvals");
        Redactor redactor = redactorFor(running.id());
        BufferedWriter logWriter;
        try {
            Files.createDirectories(approvalsDir);
            logWriter = Files.newBufferedWriter(Path.of(running.logPath()),
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            finish(running, RunState.FAILED, null, "could not open run log: " + e.getMessage());
            return;
        }
        Map<String, String> env = childEnvironment(manifest, running, grantedTools, secretNames, approvalsDir);
        ProcessRunner.RunningProcess process;
        try {
            process = processRunner.start(running.command(), Path.of(running.workingDirectory()), env,
                    line -> handleLine(manifest, running.id(), grantedTools, redactor, logWriter, line));
        } catch (RuntimeException e) {
            closeQuietly(logWriter);
            finish(running, RunState.FAILED, null, "could not start: " + redactor.redact(e.getMessage()));
            return;
        }
        live.put(running.id(), process);
        Thread monitor = startBudgetMonitor(running.id(), process);
        try {
            if (killRequested.contains(running.id()) || budgetBreaches.containsKey(running.id())) {
                process.kill();
            }
            int exitCode = process.awaitExit();
            Run latest = store.findById(running.id()).orElse(running);
            if (latest.state().isTerminal()) {
                return;
            }
            String breach = budgetBreaches.get(running.id());
            if (breach != null) {
                finish(latest, RunState.BUDGET_EXCEEDED, exitCode, "budget exceeded: " + breach);
            } else if (killRequested.contains(running.id())) {
                finish(latest, RunState.KILLED, exitCode, "killed by operator");
            } else if (exitCode == 0) {
                finish(latest, RunState.SUCCEEDED, exitCode, null);
            } else {
                finish(latest, RunState.FAILED, exitCode, "exited with code " + exitCode);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.kill();
            Run latest = store.findById(running.id()).orElse(running);
            if (!latest.state().isTerminal()) {
                finish(latest, RunState.FAILED, null, "control plane interrupted the run");
            }
        } finally {
            monitor.interrupt();
            live.remove(running.id());
            killRequested.remove(running.id());
            budgetBreaches.remove(running.id());
            runSecrets.remove(running.id());
            closeQuietly(logWriter);
        }
    }

    private void finish(Run run, RunState terminal, Integer exitCode, String reason) {
        Run done = run.finished(terminal, exitCode, reason, Instant.now());
        store.update(done);
        store.appendAudit(done.id(), done.principal(), "run.finished",
                "{\"state\":\"" + terminal + "\",\"exitCode\":" + exitCode
                        + ",\"reason\":" + json(reason == null ? "" : reason)
                        + ",\"usage\":" + json(done.usage()) + "}");
    }

    /** Wall-clock budget enforcement for runs that emit no events (Tier-0). */
    private Thread startBudgetMonitor(String runId, ProcessRunner.RunningProcess process) {
        Thread monitor = new Thread(() -> {
            while (process.isAlive() && !Thread.currentThread().isInterrupted()) {
                Run run = store.findById(runId).orElse(null);
                if (run == null || run.state().isTerminal()) {
                    return;
                }
                long wall = run.startedAt() == null ? 0
                        : Duration.between(run.startedAt(), Instant.now()).toSeconds();
                String breach = policy.budgetBreach(run.budget(), run.usage(), wall);
                if (breach != null && budgetBreaches.putIfAbsent(runId, breach) == null) {
                    store.appendAudit(runId, "control-plane", "budget.breached",
                            "{\"reason\":" + json(breach) + "}");
                    process.kill();
                    return;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }, "control-plane-budget-monitor");
        monitor.setDaemon(true);
        monitor.start();
        return monitor;
    }

    private Map<String, String> childEnvironment(AgentManifest manifest, Run run,
                                                 List<String> grantedTools, List<String> secretNames,
                                                 Path approvalsDir) {
        Map<String, String> env = new HashMap<>();
        for (String name : List.of("PATH", "HOME", "JAVA_HOME", "LANG")) {
            copyIfPresent(env, name);
        }
        for (String name : manifest.envAllowlist()) {
            copyIfPresent(env, name);
        }
        for (String name : secretNames) {
            env.put(name, envSource.apply(name));
        }
        if (!secretNames.isEmpty()) {
            store.appendAudit(run.id(), "control-plane", "secrets.injected",
                    "{\"names\":" + json(secretNames) + "}");
        }
        // Tier-1 protocol: opt-in, set only by the plane. Standalone CLI
        // runs have none of this and behave exactly as before M2.
        env.put("CONTROL_PLANE_EVENTS", "stdout");
        env.put("CONTROL_PLANE_RUN_ID", run.id());
        env.put("CONTROL_PLANE_PRINCIPAL", run.principal());
        env.put("CONTROL_PLANE_INITIATED_BY", run.initiatedBy());
        env.put("CONTROL_PLANE_APPROVALS_DIR", approvalsDir.toString());
        env.put("CONTROL_PLANE_GRANTS", String.join(",", grantedTools));
        return env;
    }

    private void copyIfPresent(Map<String, String> env, String name) {
        String value = envSource.apply(name);
        if (value != null) {
            env.put(name, value);
        }
    }

    /** One line of child output: an event to ingest, or a log line to redact and keep. */
    private void handleLine(AgentManifest manifest, String runId, List<String> grantedTools,
                            Redactor redactor, BufferedWriter logWriter, String line) {
        if (line.startsWith(EVENT_PREFIX)) {
            handleEvent(manifest, runId, grantedTools, redactor, line.substring(EVENT_PREFIX.length()));
            return;
        }
        synchronized (logWriter) {
            try {
                logWriter.write(redactor.redact(line));
                logWriter.newLine();
                logWriter.flush();
            } catch (IOException ignored) {
                // Log loss must not kill the run; state/audit still record it.
            }
        }
    }

    private void handleEvent(AgentManifest manifest, String runId, List<String> grantedTools,
                             Redactor redactor, String jsonText) {
        JsonNode event;
        try {
            event = JSON.readTree(jsonText);
        } catch (IOException e) {
            store.appendAudit(runId, manifest.principal(), "event.unparseable",
                    "{\"line\":" + json(redactor.redact(jsonText)) + "}");
            return;
        }
        String type = event.path("type").asText("");
        Run run = store.findById(runId).orElse(null);
        if (run == null) {
            return;
        }
        switch (type) {
            case "turn", "usage" -> {
                Run.Usage usage = run.usage().plus(
                        event.path("turns").asLong(type.equals("turn") ? 1 : 0),
                        event.path("tokens").asLong(0),
                        event.path("toolCalls").asLong(0),
                        event.path("estimatedUsd").asDouble(0));
                store.update(run.withUsage(usage));
                checkBudget(runId);
            }
            case "tool_call" -> {
                String tool = event.path("tool").asText("");
                String scope = event.path("scope").asText(null);
                PolicyEngine.Verdict verdict = policy.toolCall(manifest, Set.copyOf(grantedTools), tool, scope);
                Run.Usage usage = run.usage().plus(0, 0, 1, 0);
                store.update(run.withUsage(usage));
                store.appendAudit(runId, manifest.principal(),
                        verdict.decision() == PolicyEngine.Decision.DENY ? "tool.denied" : "tool.allowed",
                        "{\"tool\":" + json(tool) + ",\"scope\":" + json(scope == null ? "" : scope)
                                + ",\"decision\":\"" + verdict.decision() + "\",\"reason\":"
                                + json(redactor.redact(verdict.reason())) + "}");
                checkBudget(runId);
            }
            case "tool_result" -> store.appendAudit(runId, manifest.principal(), "tool.result",
                    "{\"tool\":" + json(event.path("tool").asText(""))
                            + ",\"outcome\":" + json(redactor.redact(event.path("outcome").asText(""))) + "}");
            case "needs_approval" -> {
                String approvalId = event.path("approvalId").asText(UUID.randomUUID().toString());
                String action = event.path("action").asText("consequential_action");
                PolicyEngine.Verdict verdict = policy.toolCall(manifest, Set.copyOf(grantedTools), action, null);
                if (verdict.decision() == PolicyEngine.Decision.DENY) {
                    // Out-of-grant consequential action: deny without bothering
                    // the operator, audit it, and tell the agent at once.
                    store.appendAudit(runId, manifest.principal(), "approval.auto_denied",
                            "{\"approval\":" + json(approvalId) + ",\"action\":" + json(action)
                                    + ",\"reason\":" + json(verdict.reason()) + "}");
                    writeDecision(runId, approvalId, false, "control-plane", verdict.reason());
                    return;
                }
                Approval approval = new Approval(approvalId, runId, manifest.id(), action,
                        redactor.redact(event.path("summary").asText(action)),
                        redactor.redact(event.path("details").asText("")),
                        Approval.Status.PENDING, run.initiatedBy(), Instant.now(), null, null, null);
                store.insertApproval(approval);
                store.appendAudit(runId, manifest.principal(), "approval.requested",
                        "{\"approval\":" + json(approvalId) + ",\"action\":" + json(action)
                                + ",\"summary\":" + json(approval.summary()) + "}");
                Run latest = store.findById(runId).orElse(run);
                if (latest.state() == RunState.RUNNING) {
                    store.update(latest.withState(RunState.WAITING_APPROVAL));
                }
            }
            case "done" -> store.appendAudit(runId, manifest.principal(), "agent.done",
                    "{\"outcome\":" + json(redactor.redact(event.path("outcome").asText(""))) + "}");
            default -> store.appendAudit(runId, manifest.principal(), "event.unknown",
                    "{\"type\":" + json(type) + "}");
        }
    }

    private void checkBudget(String runId) {
        Run run = store.findById(runId).orElse(null);
        if (run == null || run.state().isTerminal()) {
            return;
        }
        long wall = run.startedAt() == null ? 0
                : Duration.between(run.startedAt(), Instant.now()).toSeconds();
        String breach = policy.budgetBreach(run.budget(), run.usage(), wall);
        if (breach != null && budgetBreaches.putIfAbsent(runId, breach) == null) {
            store.appendAudit(runId, "control-plane", "budget.breached",
                    "{\"reason\":" + json(breach) + ",\"usage\":" + json(run.usage()) + "}");
            ProcessRunner.RunningProcess process = live.get(runId);
            if (process != null) {
                process.kill();
            }
        }
    }

    private void writeDecision(String runId, String approvalId, boolean approve,
                               String decidedBy, String reason) {
        Path approvalsDir = dataDir.resolve("runs").resolve(runId).resolve("approvals");
        try {
            Files.createDirectories(approvalsDir);
            Path tmp = approvalsDir.resolve(approvalId + ".json.tmp");
            Files.writeString(tmp, "{\"decision\":\"" + (approve ? "approve" : "deny")
                    + "\",\"decidedBy\":" + json(decidedBy) + ",\"reason\":" + json(reason) + "}",
                    StandardCharsets.UTF_8);
            Files.move(tmp, approvalsDir.resolve(approvalId + ".json"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write approval decision for run " + runId, e);
        }
    }

    private static void closeQuietly(BufferedWriter writer) {
        try {
            writer.close();
        } catch (IOException ignored) {
        }
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (IOException e) {
            return "\"\"";
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
