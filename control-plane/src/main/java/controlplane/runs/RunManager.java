package controlplane.runs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import controlplane.observability.Metrics;
import controlplane.observability.ObservabilityStore;
import controlplane.observability.OtlpExporter;
import controlplane.observability.Span;
import controlplane.policy.PolicyEngine;
import controlplane.policy.Redactor;
import controlplane.registry.AgentManifest;
import controlplane.replay.ReplayExporter;
import controlplane.replay.Scrubber;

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

    /**
     * Deepest run-tree level allowed (root = 0). Swarm children sit at depth
     * 1; one more level is allowed for a child that itself fans out, and
     * anything deeper is denied at spawn — recursion stays bounded and the
     * tree stays readable in the console.
     */
    public static final int MAX_DEPTH = 2;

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
    private final ObservabilityStore observability;
    private final OtlpExporter otlp;
    private final boolean ownsObservability;
    /** Open root span per run, and open tool/approval spans awaiting their end event. */
    private final Map<String, Span> rootSpans = new ConcurrentHashMap<>();
    private final Map<String, java.util.Deque<Span>> toolSpans = new ConcurrentHashMap<>();
    private final Map<String, Span> approvalSpans = new ConcurrentHashMap<>();
    private final Map<String, java.util.concurrent.atomic.AtomicInteger> turnCounts = new ConcurrentHashMap<>();
    private final List<java.util.function.Consumer<Run>> finishListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Serializes usage metering so concurrent children cannot lose updates. */
    private final Object meterLock = new Object();
    /** Effective approval-gated tools per run (M4: inherited gating included). */
    private final Map<String, Set<String>> approvalToolsByRun = new ConcurrentHashMap<>();
    /** Secret names injected per run (names only; values stay in runSecrets). */
    private final Map<String, List<String>> secretNamesByRun = new ConcurrentHashMap<>();
    /** Open spawn span in the parent trace, keyed by child run id. */
    private final Map<String, Span> spawnSpans = new ConcurrentHashMap<>();

    public RunManager(Map<String, AgentManifest> registry, RunStore store,
                      Path repoRoot, Path dataDir) {
        this(registry, store, repoRoot, dataDir, new ProcessRunner(),
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "control-plane-run");
                    thread.setDaemon(true);
                    return thread;
                }), System::getenv);
    }

    /** Test seam: fake process runner / environment (planted secrets stay planted). */
    public RunManager(Map<String, AgentManifest> registry, RunStore store, Path repoRoot, Path dataDir,
                      ProcessRunner processRunner, ExecutorService executor,
                      java.util.function.Function<String, String> envSource) {
        this(registry, store, repoRoot, dataDir, processRunner, executor, envSource,
                new ObservabilityStore(dataDir.toAbsolutePath().normalize().resolve("control-plane.db")),
                new OtlpExporter(null), true);
    }

    public RunManager(Map<String, AgentManifest> registry, RunStore store, Path repoRoot, Path dataDir,
                      ObservabilityStore observability, OtlpExporter otlp) {
        this(registry, store, repoRoot, dataDir, new ProcessRunner(),
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "control-plane-run");
                    thread.setDaemon(true);
                    return thread;
                }), System::getenv, observability, otlp, false);
    }

    private RunManager(Map<String, AgentManifest> registry, RunStore store, Path repoRoot, Path dataDir,
                       ProcessRunner processRunner, ExecutorService executor,
                       java.util.function.Function<String, String> envSource,
                       ObservabilityStore observability, OtlpExporter otlp, boolean ownsObservability) {
        this.registry = registry;
        this.store = store;
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.processRunner = processRunner;
        this.executor = executor;
        this.envSource = envSource;
        this.observability = observability;
        this.otlp = otlp;
        this.ownsObservability = ownsObservability;
    }

    public ObservabilityStore observability() {
        return observability;
    }

    /** Called with the terminal run record after every finish (eval ingestion hooks here). */
    public void addFinishListener(java.util.function.Consumer<Run> listener) {
        finishListeners.add(listener);
    }

    /** The run's trace: one trace per run, spans oldest first. */
    public List<Span> trace(String runId) {
        return observability.spansForRun(runId);
    }

    /**
     * Metrics over all stored runs, approvals and audited tool decisions.
     * Root runs carry tree-rollup usage (own + descendants) so the overall
     * row counts each token once; per-agent rows use each run's own usage.
     */
    public Metrics metrics() {
        List<Run> runs = store.list(Integer.MAX_VALUE);
        List<Run> withRollup = runs.stream()
                .map(r -> r.parentRunId() == null ? r.withUsage(treeUsage(r.id(), runs)) : r)
                .toList();
        return Metrics.compute(withRollup,
                store.listApprovals(null, Integer.MAX_VALUE), store.toolDecisionsByAgent());
    }

    /** A run with its descendants and the whole subtree's metered usage. */
    public record RunTree(Run run, Run.Usage treeUsage, List<RunTree> children,
                          List<RunStore.ArtifactClaim> artifacts) {
    }

    /** The run tree rooted at (or containing) {@code runId}'s subtree. */
    public RunTree tree(String runId) {
        Run run = store.findById(runId)
                .orElseThrow(() -> new NoSuchElementException("unknown run: " + runId));
        return treeOf(run, store.list(Integer.MAX_VALUE));
    }

    private RunTree treeOf(Run run, List<Run> all) {
        List<RunTree> children = all.stream()
                .filter(r -> run.id().equals(r.parentRunId()))
                .sorted(java.util.Comparator.comparing(Run::createdAt))
                .map(child -> treeOf(child, all))
                .toList();
        Run.Usage usage = run.usage();
        for (RunTree child : children) {
            usage = usage.plus(child.treeUsage());
        }
        List<RunStore.ArtifactClaim> artifacts = run.parentRunId() == null
                ? store.artifactsForTree(run.id()) : List.of();
        return new RunTree(run, usage, children, artifacts);
    }

    /** Metered usage of a whole tree: every run's own usage, summed once. */
    public Run.Usage treeUsage(String rootRunId) {
        return treeUsage(rootRunId, store.list(Integer.MAX_VALUE));
    }

    private Run.Usage treeUsage(String rootRunId, List<Run> all) {
        Run.Usage usage = Run.Usage.ZERO;
        for (Run run : all) {
            if (run.id().equals(rootRunId) || isDescendantOf(run, rootRunId, all)) {
                usage = usage.plus(run.usage());
            }
        }
        return usage;
    }

    private boolean isDescendantOf(Run run, String ancestorId, List<Run> all) {
        String parent = run.parentRunId();
        while (parent != null) {
            if (parent.equals(ancestorId)) {
                return true;
            }
            String next = parent;
            parent = all.stream().filter(r -> r.id().equals(next)).findFirst()
                    .map(Run::parentRunId).orElse(null);
        }
        return false;
    }

    /** All descendants of a run (not including itself), oldest first. */
    public List<Run> descendants(String runId) {
        List<Run> all = store.list(Integer.MAX_VALUE);
        return all.stream()
                .filter(r -> isDescendantOf(r, runId, all))
                .sorted(java.util.Comparator.comparing(Run::createdAt))
                .toList();
    }

    /** The root of the tree this run belongs to (itself when it is a root). */
    public Run rootOf(Run run) {
        Run current = run;
        while (current.parentRunId() != null) {
            Run parent = store.findById(current.parentRunId()).orElse(null);
            if (parent == null) {
                return current;
            }
            current = parent;
        }
        return current;
    }

    /**
     * M5 public replay bundle for a finished run tree, as scrubbed JSON.
     * Fails closed: a non-terminal root or any scrub-check finding throws.
     * {@code sample} must be true for demo/fake data so the public page can
     * label it as such; real exports pass false.
     */
    public String replayBundle(String runId, boolean sample, String label) {
        RunTree tree = tree(runId);
        List<Run> members = new ArrayList<>();
        collectMembers(tree, members);
        Map<String, List<Span>> spans = new HashMap<>();
        Map<String, List<AuditEvent>> audit = new HashMap<>();
        Map<String, List<Approval>> approvals = new HashMap<>();
        for (Run member : members) {
            spans.put(member.id(), observability.spansForRun(member.id()));
            audit.put(member.id(), store.auditForRun(member.id(), 1000));
            approvals.put(member.id(), new ArrayList<>());
        }
        for (Approval approval : store.listApprovals(null, Integer.MAX_VALUE)) {
            List<Approval> bucket = approvals.get(approval.runId());
            if (bucket != null) {
                bucket.add(approval);
            }
        }
        List<String> privateNames = new ArrayList<>();
        for (String candidate : List.of(
                System.getProperty("user.name", ""),
                envSource.apply("USER") == null ? "" : envSource.apply("USER"),
                envSource.apply("HOSTNAME") == null ? "" : envSource.apply("HOSTNAME"))) {
            if (!candidate.isBlank()) {
                privateNames.add(candidate);
            }
        }
        // Redact with every tree member's injected secrets, not just the root's.
        List<String> secretValues = new ArrayList<>();
        members.forEach(m -> secretValues.addAll(runSecrets.getOrDefault(m.id(), List.of())));
        Scrubber scrubber = new Scrubber(new Redactor(secretValues), privateNames);
        return new ReplayExporter(new ReplayExporter.Source(
                tree, spans, audit, approvals, registry, scrubber,
                sample, label, Instant.now())).exportJson();
    }

    private static void collectMembers(RunTree node, List<Run> out) {
        out.add(node.run());
        node.children().forEach(child -> collectMembers(child, out));
    }

    /** Recover runs a previous process left active. Call once at startup. */
    public int recoverOrphans() {
        int recovered = store.recoverOrphans(Instant.now());
        observability.closeOpenSpans(Instant.now(), "orphaned");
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
            if (manifest.childOnly() || manifest.command().isEmpty()) {
                throw new IllegalStateException("agent " + agentId + " is child-only: it has no"
                        + " standalone command and runs only when a parent swarm spawns it");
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
            approvalToolsByRun.put(id, admission.approvalTools());
            secretNamesByRun.put(id, List.copyOf(secretNames));
            startTrace(manifest, queued, admission, secretNames);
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
        // The blocked process is the tree root's; a child's approval decision
        // file lands in the root run directory the adapter polls.
        Run decidedRun = store.findById(decided.runId()).orElse(null);
        String processRunId = decidedRun == null ? decided.runId() : rootOf(decidedRun).id();
        Path approvalsDir = dataDir.resolve("runs").resolve(processRunId).resolve("approvals");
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
        Span approvalSpan = approvalSpans.remove(approvalId);
        if (approvalSpan != null) {
            Instant now = Instant.now();
            observability.updateSpan(approvalSpan.ended(now, Span.Status.OK, Map.of(
                    "approval.decision", decided.status().name(),
                    "approval.decided_by", actor,
                    "approval.wait_ms", Math.max(0,
                            Duration.between(approvalSpan.startAt(), now).toMillis()))));
        }
        Run run = store.findById(decided.runId()).orElse(null);
        if (run != null && run.state() == RunState.WAITING_APPROVAL
                && (live.containsKey(run.id()) || live.containsKey(rootOf(run).id()))) {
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
        // Cascade: killing a parent kills its whole subtree. Descendants
        // with their own process are killed directly; in-process children
        // are marked KILLED and flagged so the parent adapter discards
        // their result. Killing a child never touches parent or siblings.
        for (Run descendant : descendants(runId)) {
            if (descendant.state().isTerminal()) {
                continue;
            }
            killRequested.add(descendant.id());
            store.appendAudit(descendant.id(), "operator", "run.kill_cascaded",
                    "{\"fromRun\":" + json(runId) + "}");
            ProcessRunner.RunningProcess childProcess = live.get(descendant.id());
            if (childProcess != null) {
                childProcess.kill();
            } else {
                writeChildKillFlag(descendant);
                finish(descendant, RunState.KILLED, null,
                        "killed by cascade from parent run " + runId);
            }
        }
        ProcessRunner.RunningProcess process = live.get(runId);
        if (process != null) {
            process.kill();
            return store.findById(runId).orElse(run);
        }
        if (run.isChild()) {
            // In-process child: no process of its own to stop. Mark it and
            // flag it; the parent adapter discards the result and the swarm
            // records a failed job. Parent and siblings keep running.
            writeChildKillFlag(run);
            finish(run, RunState.KILLED, null, "killed by operator");
            return store.findById(runId).orElse(run);
        }
        if (run.state() == RunState.QUEUED) {
            Run killed = run.finished(RunState.KILLED, null, "killed before it started", Instant.now());
            store.update(killed);
            closeTrace(killed);
            return killed;
        }
        Run killed = run.finished(RunState.KILLED, null,
                "killed; no live process was owned by this control plane", Instant.now());
        store.update(killed);
        closeTrace(killed);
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
        // A finishing parent takes its still-active descendants with it:
        // killed/budget-exceeded trees keep that state; a parent that ends
        // any other way leaves unfinished children FAILED, never RUNNING
        // forever. Terminal descendants (child_done already recorded) stand.
        for (Run descendant : descendants(run.id())) {
            if (descendant.state().isTerminal()) {
                continue;
            }
            RunState childTerminal = switch (terminal) {
                case KILLED -> RunState.KILLED;
                case BUDGET_EXCEEDED -> RunState.BUDGET_EXCEEDED;
                default -> RunState.FAILED;
            };
            store.appendAudit(descendant.id(), "control-plane", "run.cascade_finished",
                    "{\"fromRun\":" + json(run.id()) + ",\"state\":\"" + childTerminal + "\"}");
            finish(descendant, childTerminal, null,
                    "parent run finished (" + terminal + ") before this child reported done");
        }
        Run latest = store.findById(run.id()).orElse(run);
        if (latest.state().isTerminal()) {
            return;
        }
        Run done = latest.finished(terminal, exitCode, reason, Instant.now());
        // Audit before the terminal state becomes visible, so a reader who
        // sees SUCCEEDED/FAILED/... also sees the run.finished evidence.
        store.appendAudit(done.id(), done.principal(), "run.finished",
                "{\"state\":\"" + terminal + "\",\"exitCode\":" + exitCode
                        + ",\"reason\":" + json(reason == null ? "" : reason)
                        + ",\"usage\":" + json(done.usage()) + "}");
        store.update(done);
        closeTrace(done);
        Span spawnSpan = spawnSpans.remove(done.id());
        if (spawnSpan != null) {
            observability.updateSpan(spawnSpan.ended(Instant.now(),
                    terminal == RunState.SUCCEEDED ? Span.Status.OK : Span.Status.ERROR,
                    Map.of("child.state", terminal.name(),
                            "gen_ai.usage.total_tokens", done.usage().tokens())));
        }
        approvalToolsByRun.remove(done.id());
        secretNamesByRun.remove(done.id());
        for (java.util.function.Consumer<Run> listener : finishListeners) {
            try {
                listener.accept(done);
            } catch (RuntimeException e) {
                store.appendAudit(done.id(), "control-plane", "finish_listener.failed",
                        "{\"reason\":" + json(String.valueOf(e.getMessage())) + "}");
            }
        }
    }


    // ---- M4 orchestration: child runs, shared budget, artifacts ----

    /**
     * Spawn a child run under a running parent. Admission is attenuation:
     * child grants must be declared in the child manifest and covered by the
     * parent's effective grants, approval gating is inherited, the child
     * budget tightens against the parent's caps, depth is capped, and a
     * requested secret must already be injected for the parent (children
     * execute in the parent process, so the plane injects nothing new).
     * Denials are audited and thrown; the spawn protocol turns them into a
     * deny decision the parent adapter records as a failed job.
     */
    public Run spawnChild(String parentRunId, String childAgentId, String role,
                          List<String> requestedGrants, Run.Budget requestedBudget,
                          List<String> requestedSecrets) {
        Run parent = store.findById(parentRunId)
                .orElseThrow(() -> new NoSuchElementException("unknown parent run: " + parentRunId));
        try {
            if (parent.state().isTerminal()) {
                throw new IllegalStateException("parent run " + parentRunId + " is already "
                        + parent.state() + "; it cannot spawn children");
            }
            if (parent.depth() >= MAX_DEPTH) {
                throw new IllegalStateException("depth limit: parent is at depth " + parent.depth()
                        + " and MAX_DEPTH is " + MAX_DEPTH + "; spawning deeper is denied");
            }
            AgentManifest childManifest = registry.get(childAgentId);
            if (childManifest == null) {
                throw new NoSuchElementException("unknown child agent: " + childAgentId);
            }
            if (!childManifest.enabled()) {
                throw new IllegalStateException("child agent is registered but not enabled: " + childAgentId);
            }
            List<String> secretNames = requestedSecrets == null ? List.of() : requestedSecrets;
            for (String name : secretNames) {
                if (!childManifest.secretEnv().contains(name)) {
                    throw new IllegalArgumentException("secret '" + name + "' is not declared in "
                            + childAgentId + "'s secretEnv (default-deny)");
                }
                if (!secretNamesByRun.getOrDefault(parentRunId, List.of()).contains(name)) {
                    throw new IllegalArgumentException("secret '" + name
                            + "' was not injected for the parent run; a child cannot widen secret access");
                }
            }
            PolicyEngine.Admission admission = policy.admitChild(parent.grants(),
                    approvalToolsByRun.getOrDefault(parentRunId, Set.of()), parent.budget(),
                    childManifest, requestedGrants, requestedBudget);
            String id = UUID.randomUUID().toString();
            String initiatedBy = parent.initiatedBy() + " via " + parent.principal()
                    + " run " + parent.id();
            Path runDir = dataDir.resolve("runs").resolve(id);
            Run queued = new Run(id, childAgentId, RunState.QUEUED,
                    List.of("(in-process child of run " + parent.id() + ")"),
                    parent.workingDirectory(), runDir.resolve("output.log").toString(),
                    null, null, Instant.now(), null, null,
                    childManifest.principal(), initiatedBy, admission.grants(), admission.budget(),
                    Run.Usage.ZERO, parent.id(), parent.depth() + 1,
                    role == null || role.isBlank() ? childAgentId : role.strip());
            store.insert(queued);
            approvalToolsByRun.put(id, admission.approvalTools());
            secretNamesByRun.put(id, List.copyOf(secretNames));
            runSecrets.put(id, runSecrets.getOrDefault(parentRunId, List.of()));
            store.appendAudit(id, parent.principal(), "run.spawned",
                    "{\"parentRun\":" + json(parent.id()) + ",\"agent\":" + json(childAgentId)
                            + ",\"role\":" + json(queued.role()) + ",\"depth\":" + queued.depth()
                            + ",\"grants\":" + json(admission.grants())
                            + ",\"approvalTools\":" + json(List.copyOf(admission.approvalTools()))
                            + ",\"budget\":" + json(admission.budget())
                            + ",\"secretEnv\":" + json(secretNames) + "}");
            store.appendAudit(parent.id(), parent.principal(), "run.spawned_child",
                    "{\"childRun\":" + json(id) + ",\"agent\":" + json(childAgentId)
                            + ",\"role\":" + json(queued.role()) + "}");
            startChildTrace(childManifest, queued, parent, admission);
            Run running = queued.started(Instant.now());
            store.update(running);
            return running;
        } catch (RuntimeException e) {
            store.appendAudit(parentRunId, parent.principal(), "run.spawn_denied",
                    "{\"childAgent\":" + json(childAgentId) + ",\"role\":" + json(role == null ? "" : role)
                            + ",\"reason\":" + json(String.valueOf(e.getMessage())) + "}");
            throw e;
        }
    }

    private void startChildTrace(AgentManifest manifest, Run child, Run parent,
                                 PolicyEngine.Admission admission) {
        Instant now = Instant.now();
        Span spawnSpan = childSpan(parent.id(), "spawn " + child.role(), Span.Kind.INTERNAL, now,
                Map.of("child.run_id", child.id(), "child.agent_id", manifest.id(),
                        "child.role", child.role(), "child.depth", child.depth()),
                redactorFor(parent.id()));
        spawnSpans.put(child.id(), spawnSpan);
        Span root = new Span(Span.traceIdFor(child.id()), Span.newSpanId(), null, child.id(),
                "run " + manifest.id(), Span.Kind.INTERNAL, now, null, Span.Status.UNSET,
                Map.of("agent.id", manifest.id(), "agent.shape", manifest.shape().yamlName(),
                        "agent.principal", manifest.principal(),
                        "run.initiated_by", child.initiatedBy(),
                        "run.id", child.id(),
                        "run.parent_id", parent.id(),
                        "run.role", child.role(),
                        "run.depth", child.depth(),
                        // Trace link to the parent trace/span (child keeps its
                        // own trace id, one trace per run as in M3).
                        "parent.trace_id", Span.traceIdFor(parent.id()),
                        "parent.span_id", spawnSpan.spanId()));
        observability.insertSpan(root);
        rootSpans.put(child.id(), root);
        observability.insertSpan(new Span(root.traceId(), Span.newSpanId(), root.spanId(), child.id(),
                "policy.admission", Span.Kind.INTERNAL, now, now, Span.Status.OK,
                Map.of("policy.decision", "ALLOW",
                        "policy.grants", String.join(",", admission.grants()),
                        "policy.attenuated_from", String.join(",", parent.grants()))));
    }

    /**
     * Claim an artifact for a run inside its tree (single-owner rule).
     * Returns the standing claim; when its owner is another run the claim
     * was denied. Both outcomes are audited.
     */
    public RunStore.ArtifactClaim claimArtifact(String runId, String artifact) {
        Run run = store.findById(runId)
                .orElseThrow(() -> new NoSuchElementException("unknown run: " + runId));
        if (artifact == null || artifact.isBlank()) {
            throw new IllegalArgumentException("artifact name must not be blank");
        }
        String name = redactorFor(runId).redact(artifact.strip());
        Run root = rootOf(run);
        RunStore.ArtifactClaim claim = store.claimArtifact(root.id(), name, runId, Instant.now());
        boolean mine = claim.ownerRunId().equals(runId);
        store.appendAudit(runId, run.principal(), mine ? "artifact.claimed" : "artifact.claim_denied",
                "{\"artifact\":" + json(name) + ",\"treeRoot\":" + json(root.id())
                        + ",\"ownerRun\":" + json(claim.ownerRunId()) + "}");
        instantSpan(runId, "artifact.claim", mine ? Span.Status.OK : Span.Status.ERROR,
                Map.of("artifact.name", name, "artifact.owner_run_id", claim.ownerRunId(),
                        "policy.decision", mine ? "ALLOW" : "DENY"),
                redactorFor(runId));
        return claim;
    }

    /** Flag file the parent adapter polls to learn a child was killed/breached. */
    private void writeChildKillFlag(Run child) {
        if (child.parentRunId() == null) {
            return;
        }
        Run root = rootOf(child);
        Path dir = dataDir.resolve("runs").resolve(root.id()).resolve("approvals");
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("child-" + child.id() + ".killed"),
                    child.state().name(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // The durable state is the evidence; the flag is a courtesy.
        }
    }

    /**
     * Meter usage for one run and enforce budgets: the run's own caps, and
     * the shared tree budget (root caps against root+descendants usage).
     * Atomic under meterLock, so concurrent children reporting usage cannot
     * lose each other's increments; a breach is detected on the event that
     * crosses the cap, so overshoot is bounded by that one event's usage.
     */
    private void meterUsage(String runId, long dTurns, long dTokens, long dToolCalls, double dUsd) {
        synchronized (meterLock) {
            Run run = store.findById(runId).orElse(null);
            if (run == null || run.state().isTerminal()) {
                return;
            }
            store.update(run.withUsage(run.usage().plus(dTurns, dTokens, dToolCalls, dUsd)));
            checkBudgets(runId);
        }
    }

    /** Own-budget and shared-tree-budget checks after metering. Caller holds meterLock or accepts a racy read. */
    private void checkBudgets(String runId) {
        Run run = store.findById(runId).orElse(null);
        if (run == null || run.state().isTerminal()) {
            return;
        }
        Run root = rootOf(run);
        // Shared tree budget first: it stops the whole tree.
        long rootWall = root.startedAt() == null ? 0
                : Duration.between(root.startedAt(), Instant.now()).toSeconds();
        String treeBreach = policy.budgetBreach(root.budget(), treeUsage(root.id()), rootWall);
        if (treeBreach != null) {
            breachTree(root, "shared tree budget: " + treeBreach);
            return;
        }
        if (!run.id().equals(root.id())) {
            long wall = run.startedAt() == null ? 0
                    : Duration.between(run.startedAt(), Instant.now()).toSeconds();
            String ownBreach = policy.budgetBreach(run.budget(), run.usage(), wall);
            if (ownBreach != null) {
                store.appendAudit(runId, "control-plane", "budget.breached",
                        "{\"reason\":" + json(ownBreach) + ",\"usage\":" + json(run.usage()) + "}");
                instantSpan(runId, "policy.budget", Span.Status.ERROR,
                        Map.of("policy.decision", "DENY", "policy.reason", ownBreach),
                        redactorFor(runId));
                writeChildKillFlag(run);
                finish(run, RunState.BUDGET_EXCEEDED, null, "budget exceeded: " + ownBreach);
            }
        }
    }

    /** Stop a whole tree for a shared-budget breach: kill the root process; finish() cascades. */
    private void breachTree(Run root, String reason) {
        if (budgetBreaches.putIfAbsent(root.id(), reason) != null) {
            return;
        }
        store.appendAudit(root.id(), "control-plane", "budget.breached",
                "{\"reason\":" + json(reason) + ",\"treeUsage\":" + json(treeUsage(root.id())) + "}");
        instantSpan(root.id(), "policy.budget", Span.Status.ERROR,
                Map.of("policy.decision", "DENY", "policy.reason", reason), redactorFor(root.id()));
        ProcessRunner.RunningProcess process = live.get(root.id());
        if (process != null) {
            process.kill();
        } else if (!root.state().isTerminal()) {
            finish(root, RunState.BUDGET_EXCEEDED, null, "budget exceeded: " + reason);
        }
    }

    // ---- Traces (M3): one trace per run, OTel-shaped spans in SQLite ----

    private void startTrace(AgentManifest manifest, Run queued,
                            PolicyEngine.Admission admission, List<String> secretNames) {
        Instant now = Instant.now();
        Span root = new Span(Span.traceIdFor(queued.id()), Span.newSpanId(), null, queued.id(),
                "run " + manifest.id(), Span.Kind.INTERNAL, now, null, Span.Status.UNSET,
                Map.of("agent.id", manifest.id(), "agent.shape", manifest.shape().yamlName(),
                        "agent.principal", manifest.principal(),
                        "run.initiated_by", queued.initiatedBy(),
                        "run.id", queued.id()));
        observability.insertSpan(root);
        rootSpans.put(queued.id(), root);
        observability.insertSpan(new Span(root.traceId(), Span.newSpanId(), root.spanId(), queued.id(),
                "policy.admission", Span.Kind.INTERNAL, now, now, Span.Status.OK,
                Map.of("policy.decision", "ALLOW",
                        "policy.grants", String.join(",", admission.grants()),
                        "secrets.requested", String.join(",", secretNames))));
    }

    private Span childSpan(String runId, String name, Span.Kind kind, Instant start,
                           Map<String, Object> attributes, Redactor redactor) {
        Span root = rootSpans.get(runId);
        Span span = new Span(Span.traceIdFor(runId), Span.newSpanId(),
                root == null ? null : root.spanId(), runId, name, kind, start, null,
                Span.Status.UNSET, redactAttributes(attributes, redactor));
        observability.insertSpan(span);
        return span;
    }

    private void instantSpan(String runId, String name, Span.Status status,
                             Map<String, Object> attributes, Redactor redactor) {
        Instant now = Instant.now();
        Span span = childSpan(runId, name, Span.Kind.INTERNAL, now, attributes, redactor);
        observability.updateSpan(span.ended(now, status, Map.of()));
    }

    private static Map<String, Object> redactAttributes(Map<String, Object> attributes, Redactor redactor) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        attributes.forEach((key, value) -> out.put(key,
                value instanceof String text ? redactor.redact(text) : value));
        return out;
    }

    /** Close any open tool spans and the root span; export if configured. */
    private void closeTrace(Run done) {
        Instant now = Instant.now();
        java.util.Deque<Span> open = toolSpans.remove(done.id());
        if (open != null) {
            open.forEach(span -> observability.updateSpan(span.ended(now, Span.Status.UNSET,
                    Map.of("tool.outcome", "run ended before tool_result"))));
        }
        turnCounts.remove(done.id());
        Span root = rootSpans.remove(done.id());
        if (root != null) {
            observability.updateSpan(root.ended(now,
                    done.state() == RunState.SUCCEEDED ? Span.Status.OK : Span.Status.ERROR,
                    Map.of("run.state", done.state().name(),
                            "run.exit_code", done.exitCode() == null ? -1 : done.exitCode(),
                            "gen_ai.usage.total_tokens", done.usage().tokens(),
                            "run.turns", done.usage().turns(),
                            "run.tool_calls", done.usage().toolCalls(),
                            "run.estimated_usd", done.usage().estimatedUsd())));
        }
        otlp.export(observability.spansForRun(done.id()));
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
                String breach = policy.budgetBreach(run.budget(), treeUsage(runId), wall);
                if (breach != null) {
                    breachTree(run, "shared tree budget: " + breach);
                    return;
                }
                // Child wall-clock caps (children emit no heartbeat of their own).
                for (Run descendant : descendants(runId)) {
                    if (descendant.state().isTerminal() || descendant.startedAt() == null
                            || descendant.budget().maxWallClockSeconds() == null) {
                        continue;
                    }
                    long childWall = Duration.between(descendant.startedAt(), Instant.now()).toSeconds();
                    if (childWall > descendant.budget().maxWallClockSeconds()) {
                        synchronized (meterLock) {
                            checkBudgets(descendant.id());
                        }
                    }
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
        // Promoted model (M3 eval gate): if a model version is approved for
        // this agent and the operator's environment does not already choose
        // one, the approved model is what runs. Operator env always wins.
        if (manifest.modelEnv() != null && !env.containsKey(manifest.modelEnv())) {
            observability.approvedModel(manifest.id()).ifPresent(approved -> {
                env.put(manifest.modelEnv(), approved.model());
                store.appendAudit(run.id(), "control-plane", "model.approved_applied",
                        "{\"model\":" + json(approved.model())
                                + ",\"eval\":" + json(approved.evalId() == null ? "" : approved.evalId())
                                + ",\"env\":" + json(manifest.modelEnv()) + "}");
            });
        }
        // Tier-1 protocol: opt-in, set only by the plane. Standalone CLI
        // runs have none of this and behave exactly as before M2.
        env.put("CONTROL_PLANE_EVENTS", "stdout");
        env.put("CONTROL_PLANE_RUN_ID", run.id());
        env.put("CONTROL_PLANE_PRINCIPAL", run.principal());
        env.put("CONTROL_PLANE_INITIATED_BY", run.initiatedBy());
        env.put("CONTROL_PLANE_APPROVALS_DIR", approvalsDir.toString());
        env.put("CONTROL_PLANE_GRANTS", String.join(",", grantedTools));
        env.put("CONTROL_PLANE_MAX_DEPTH", String.valueOf(MAX_DEPTH));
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
        Run processRun = store.findById(runId).orElse(null);
        if (processRun == null) {
            return;
        }
        // M4 orchestration events are handled in the parent's context.
        switch (type) {
            case "spawn_child" -> {
                handleSpawn(processRun, redactor, event);
                return;
            }
            case "child_done" -> {
                handleChildDone(processRun, redactor, event);
                return;
            }
            case "claim_artifact" -> {
                handleClaim(processRun, redactor, event);
                return;
            }
            default -> {
            }
        }
        // Events tagged with a childRunId belong to that child run: its
        // manifest, its attenuated grants, its usage, its trace. The tag is
        // only honoured for a real descendant of this process's run, so a
        // parent cannot attribute events to an unrelated run.
        Run run = processRun;
        AgentManifest targetManifest = manifest;
        List<String> targetGrants = grantedTools;
        String targetRunId = runId;
        String childRunId = event.path("childRunId").asText("");
        if (!childRunId.isBlank() && !childRunId.equals(runId)) {
            Run child = store.findById(childRunId).orElse(null);
            if (child == null || !isDescendantOf(child, runId, store.list(Integer.MAX_VALUE))) {
                store.appendAudit(runId, manifest.principal(), "event.child_mismatch",
                        "{\"childRunId\":" + json(childRunId) + ",\"type\":" + json(type) + "}");
                return;
            }
            run = child;
            targetRunId = child.id();
            targetManifest = registry.getOrDefault(child.agentId(), manifest);
            targetGrants = child.grants().stream()
                    .map(g -> g.contains(":") ? g.substring(0, g.indexOf(':')) : g)
                    .toList();
        }
        final Run targetRun = run;
        final AgentManifest targetAgent = targetManifest;
        final List<String> targetToolNames = targetGrants;
        final String tid = targetRunId;
        switch (type) {
            case "turn", "usage" -> {
                if (type.equals("turn")) {
                    modelSpan(targetAgent, tid, redactor, event);
                }
                meterUsage(tid,
                        event.path("turns").asLong(type.equals("turn") ? 1 : 0),
                        event.path("tokens").asLong(0),
                        event.path("toolCalls").asLong(0),
                        event.path("estimatedUsd").asDouble(0));
            }
            case "tool_call" -> {
                String tool = event.path("tool").asText("");
                String scope = event.path("scope").asText(null);
                PolicyEngine.Verdict verdict = policy.toolCall(targetAgent, Set.copyOf(targetToolNames), tool, scope);
                if (verdict.decision() == PolicyEngine.Decision.ALLOW
                        && approvalToolsByRun.getOrDefault(tid, Set.of()).contains(tool)) {
                    verdict = new PolicyEngine.Verdict(PolicyEngine.Decision.NEEDS_APPROVAL,
                            "tool '" + tool + "' is approval-gated for this run"
                                    + " (inherited gating may not be weakened by spawning)");
                }
                Span toolSpan = childSpan(tid, "tool " + tool, Span.Kind.INTERNAL, Instant.now(),
                        Map.of("tool.name", tool,
                                "tool.scope", scope == null ? "" : scope,
                                "policy.decision", verdict.decision().name(),
                                "policy.reason", verdict.reason()), redactor);
                toolSpans.computeIfAbsent(tid, k -> new java.util.concurrent.ConcurrentLinkedDeque<>())
                        .addLast(toolSpan);
                store.appendAudit(tid, targetAgent.principal(),
                        verdict.decision() == PolicyEngine.Decision.DENY ? "tool.denied" : "tool.allowed",
                        "{\"tool\":" + json(tool) + ",\"scope\":" + json(scope == null ? "" : scope)
                                + ",\"decision\":\"" + verdict.decision() + "\",\"reason\":"
                                + json(redactor.redact(verdict.reason())) + "}");
                meterUsage(tid, 0, 0, 1, 0);
            }
            case "tool_result" -> {
                String tool = event.path("tool").asText("");
                String outcome = redactor.redact(event.path("outcome").asText(""));
                java.util.Deque<Span> open = toolSpans.get(tid);
                if (open != null) {
                    open.stream().filter(span -> span.name().equals("tool " + tool)).findFirst()
                            .ifPresent(span -> {
                                open.remove(span);
                                observability.updateSpan(span.ended(Instant.now(),
                                        outcome.startsWith("denied") ? Span.Status.ERROR : Span.Status.OK,
                                        Map.of("tool.outcome", outcome)));
                            });
                }
                store.appendAudit(tid, targetAgent.principal(), "tool.result",
                        "{\"tool\":" + json(tool) + ",\"outcome\":" + json(outcome) + "}");
            }
            case "needs_approval" -> {
                String approvalId = event.path("approvalId").asText(UUID.randomUUID().toString());
                String action = event.path("action").asText("consequential_action");
                PolicyEngine.Verdict verdict = policy.toolCall(targetAgent, Set.copyOf(targetToolNames), action, null);
                if (verdict.decision() == PolicyEngine.Decision.ALLOW
                        && approvalToolsByRun.getOrDefault(tid, Set.of()).contains(action)) {
                    verdict = new PolicyEngine.Verdict(PolicyEngine.Decision.NEEDS_APPROVAL,
                            "action '" + action + "' is approval-gated for this run");
                }
                if (verdict.decision() == PolicyEngine.Decision.DENY) {
                    // Out-of-grant consequential action: deny without bothering
                    // the operator, audit it, and tell the agent at once.
                    store.appendAudit(tid, targetAgent.principal(), "approval.auto_denied",
                            "{\"approval\":" + json(approvalId) + ",\"action\":" + json(action)
                                    + ",\"reason\":" + json(verdict.reason()) + "}");
                    instantSpan(tid, "approval " + action, Span.Status.ERROR,
                            Map.of("approval.id", approvalId, "approval.action", action,
                                    "approval.decision", "AUTO_DENIED",
                                    "policy.reason", verdict.reason()), redactor);
                    writeDecision(tid, approvalId, false, "control-plane", verdict.reason());
                    return;
                }
                Approval approval = new Approval(approvalId, tid, targetAgent.id(), action,
                        redactor.redact(event.path("summary").asText(action)),
                        redactor.redact(event.path("details").asText("")),
                        Approval.Status.PENDING, targetRun.initiatedBy(), Instant.now(), null, null, null);
                approvalSpans.put(approvalId, childSpan(tid, "approval " + action,
                        Span.Kind.INTERNAL, Instant.now(),
                        Map.of("approval.id", approvalId, "approval.action", action,
                                "approval.summary", approval.summary()), redactor));
                store.insertApproval(approval);
                store.appendAudit(tid, targetAgent.principal(), "approval.requested",
                        "{\"approval\":" + json(approvalId) + ",\"action\":" + json(action)
                                + ",\"summary\":" + json(approval.summary()) + "}");
                Run latest = store.findById(tid).orElse(targetRun);
                if (latest.state() == RunState.RUNNING) {
                    store.update(latest.withState(RunState.WAITING_APPROVAL));
                }
            }
            case "done" -> store.appendAudit(tid, targetAgent.principal(), "agent.done",
                    "{\"outcome\":" + json(redactor.redact(event.path("outcome").asText(""))) + "}");
            default -> store.appendAudit(tid, targetAgent.principal(), "event.unknown",
                    "{\"type\":" + json(type) + "}");
        }
    }

    /** spawn_child: admit a child run and hand the decision back through the approvals dir. */
    private void handleSpawn(Run parent, Redactor redactor, JsonNode event) {
        String spawnId = event.path("spawnId").asText(UUID.randomUUID().toString());
        String childAgentId = event.path("agentId").asText("");
        String role = redactor.redact(event.path("role").asText(childAgentId));
        // A child may itself spawn (depth-capped): parentRunId names the
        // spawning run when it is not the process run.
        Run spawner = parent;
        String spawnerId = event.path("parentRunId").asText("");
        if (!spawnerId.isBlank() && !spawnerId.equals(parent.id())) {
            Run candidate = store.findById(spawnerId).orElse(null);
            if (candidate == null || !isDescendantOf(candidate, parent.id(), store.list(Integer.MAX_VALUE))) {
                writeSpawnDecision(parent, spawnId, false, null, List.of(),
                        "spawner " + spawnerId + " is not a descendant of this run");
                return;
            }
            spawner = candidate;
        }
        List<String> grants = stringList(event.path("grants"));
        List<String> secrets = stringList(event.path("secretEnv"));
        Run.Budget budget = null;
        JsonNode b = event.path("budget");
        if (b.isObject()) {
            budget = new Run.Budget(
                    b.hasNonNull("maxTurns") ? b.path("maxTurns").asInt() : null,
                    b.hasNonNull("maxWallClockSeconds") ? b.path("maxWallClockSeconds").asInt() : null,
                    b.hasNonNull("maxTokens") ? b.path("maxTokens").asLong() : null,
                    b.hasNonNull("maxToolCalls") ? b.path("maxToolCalls").asInt() : null,
                    b.hasNonNull("maxEstimatedUsd") ? b.path("maxEstimatedUsd").asDouble() : null);
        }
        try {
            Run child = spawnChild(spawner.id(), childAgentId, role,
                    grants.isEmpty() ? null : grants, budget, secrets);
            writeSpawnDecision(parent, spawnId, true, child.id(), child.grants(), "");
        } catch (RuntimeException e) {
            writeSpawnDecision(parent, spawnId, false, null, List.of(),
                    redactor.redact(String.valueOf(e.getMessage())));
        }
    }

    private void writeSpawnDecision(Run processRun, String spawnId, boolean allow,
                                    String childRunId, List<String> grants, String reason) {
        Path dir = dataDir.resolve("runs").resolve(processRun.id()).resolve("approvals");
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("spawn-" + spawnId + ".json.tmp");
            Files.writeString(tmp, "{\"decision\":\"" + (allow ? "allow" : "deny") + "\""
                    + ",\"childRunId\":" + json(childRunId == null ? "" : childRunId)
                    + ",\"grants\":" + json(grants)
                    + ",\"reason\":" + json(reason == null ? "" : reason) + "}",
                    StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve("spawn-" + spawnId + ".json"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot hand spawn decision to run " + processRun.id(), e);
        }
    }

    /** child_done: the parent reports a child's outcome; terminal state is recorded here. */
    private void handleChildDone(Run parent, Redactor redactor, JsonNode event) {
        String childRunId = event.path("childRunId").asText("");
        Run child = store.findById(childRunId).orElse(null);
        if (child == null || !isDescendantOf(child, parent.id(), store.list(Integer.MAX_VALUE))) {
            store.appendAudit(parent.id(), parent.principal(), "event.child_mismatch",
                    "{\"childRunId\":" + json(childRunId) + ",\"type\":\"child_done\"}");
            return;
        }
        if (child.state().isTerminal()) {
            return; // killed/breached already; the adapter's report changes nothing
        }
        String outcome = event.path("outcome").asText("succeeded");
        String reason = redactor.redact(event.path("reason").asText(""));
        store.appendAudit(child.id(), child.principal(), "agent.done",
                "{\"outcome\":" + json(outcome) + ",\"reason\":" + json(reason) + "}");
        if ("failed".equals(outcome)) {
            finish(child, RunState.FAILED, null, reason.isBlank() ? "child reported failure" : reason);
        } else {
            finish(child, RunState.SUCCEEDED, 0, null);
        }
    }

    /** claim_artifact: single-owner claim, decision handed back like spawn. */
    private void handleClaim(Run parent, Redactor redactor, JsonNode event) {
        String claimId = event.path("claimId").asText(UUID.randomUUID().toString());
        String claimantId = event.path("childRunId").asText(parent.id());
        Run claimant = store.findById(claimantId).orElse(null);
        String artifact = event.path("artifact").asText("");
        boolean allow = false;
        String owner = "";
        String reason = "";
        if (claimant == null || !(claimant.id().equals(parent.id())
                || isDescendantOf(claimant, parent.id(), store.list(Integer.MAX_VALUE)))) {
            reason = "claimant " + claimantId + " is not in this run tree";
        } else {
            try {
                RunStore.ArtifactClaim claim = claimArtifact(claimant.id(), artifact);
                owner = claim.ownerRunId();
                allow = owner.equals(claimant.id());
                reason = allow ? "" : "artifact already owned by run " + owner;
            } catch (RuntimeException e) {
                reason = redactor.redact(String.valueOf(e.getMessage()));
            }
        }
        Path dir = dataDir.resolve("runs").resolve(parent.id()).resolve("approvals");
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("claim-" + claimId + ".json.tmp");
            Files.writeString(tmp, "{\"decision\":\"" + (allow ? "allow" : "deny") + "\""
                    + ",\"ownerRunId\":" + json(owner) + ",\"reason\":" + json(reason) + "}",
                    StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve("claim-" + claimId + ".json"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot hand claim decision to run " + parent.id(), e);
        }
    }

    private static List<String> stringList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node.isArray()) {
            node.forEach(item -> out.add(item.asText("")));
        }
        return out;
    }

    /**
     * One model turn as a CLIENT span with GenAI semantic-convention
     * attributes. The event arrives after the call, so the adapter reports
     * its duration; without one the span is instantaneous rather than
     * inventing latency. Raw prompts are never recorded.
     */
    private void modelSpan(AgentManifest manifest, String runId, Redactor redactor, JsonNode event) {
        Instant end = Instant.now();
        long durationMs = Math.max(0, event.path("durationMs").asLong(0));
        int turn = turnCounts.computeIfAbsent(runId,
                k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
        Map<String, Object> attributes = new java.util.LinkedHashMap<>();
        attributes.put("gen_ai.system", "ollama");
        attributes.put("gen_ai.operation.name", "chat");
        String model = event.path("model").asText("");
        if (!model.isBlank()) {
            attributes.put("gen_ai.request.model", model);
            attributes.put("gen_ai.response.model", model);
        }
        attributes.put("gen_ai.usage.input_tokens", event.path("promptTokens").asLong(0));
        attributes.put("gen_ai.usage.output_tokens", event.path("completionTokens").asLong(0));
        attributes.put("gen_ai.usage.total_tokens", event.path("tokens").asLong(0));
        attributes.put("agent.turn", turn);
        Span span = childSpan(runId, "chat " + (model.isBlank() ? manifest.id() : model),
                Span.Kind.CLIENT, end.minusMillis(durationMs), attributes, redactor);
        observability.updateSpan(span.ended(end, Span.Status.OK, Map.of()));
    }

    private void checkBudget(String runId) {
        synchronized (meterLock) {
            checkBudgets(runId);
        }
    }

    private void writeDecision(String runId, String approvalId, boolean approve,
                               String decidedBy, String reason) {
        Run run = store.findById(runId).orElse(null);
        String processRunId = run == null ? runId : rootOf(run).id();
        Path approvalsDir = dataDir.resolve("runs").resolve(processRunId).resolve("approvals");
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
        if (ownsObservability) {
            observability.close();
        }
    }
}
