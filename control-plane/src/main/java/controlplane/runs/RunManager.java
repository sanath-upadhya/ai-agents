package controlplane.runs;

import controlplane.registry.AgentManifest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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
 * Launches runs, owns their state transitions, and holds the kill switch.
 *
 * <p>M1 scope: admission is just "registered and enabled", the wrapper is
 * Tier-0, and there are no approvals or budgets yet — those are M2. What M1
 * does guarantee: every transition is persisted before its side effect, a
 * killed run ends KILLED (not FAILED), and a restarted control plane recovers
 * orphaned runs instead of forgetting them.
 */
public final class RunManager implements AutoCloseable {

    private final Map<String, AgentManifest> registry;
    private final RunStore store;
    private final Path repoRoot;
    private final Path dataDir;
    private final ProcessRunner processRunner;
    private final ExecutorService executor;
    private final Map<String, ProcessRunner.RunningProcess> live = new ConcurrentHashMap<>();
    private final Set<String> killRequested = ConcurrentHashMap.newKeySet();

    public RunManager(Map<String, AgentManifest> registry, RunStore store,
                      Path repoRoot, Path dataDir) {
        this(registry, store, repoRoot, dataDir, new ProcessRunner(),
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "control-plane-run");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    RunManager(Map<String, AgentManifest> registry, RunStore store, Path repoRoot, Path dataDir,
               ProcessRunner processRunner, ExecutorService executor) {
        this.registry = registry;
        this.store = store;
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.processRunner = processRunner;
        this.executor = executor;
    }

    /** Recover runs a previous process left active. Call once at startup. */
    public int recoverOrphans() {
        return store.recoverOrphans(Instant.now());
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

    /**
     * Queue a run of a registered, enabled agent and start it asynchronously.
     * The QUEUED record is durable before this method returns.
     */
    public Run launch(String agentId, List<String> args) {
        AgentManifest manifest = registry.get(agentId);
        if (manifest == null) {
            throw new NoSuchElementException("unknown agent: " + agentId);
        }
        if (!manifest.enabled()) {
            throw new IllegalStateException("agent is registered but not enabled in M1: " + agentId);
        }
        Path workingDirectory = repoRoot.resolve(manifest.workingDirectory()).normalize();
        if (!workingDirectory.startsWith(repoRoot) || !Files.isDirectory(workingDirectory)) {
            throw new IllegalStateException("working directory for " + agentId
                    + " does not exist inside the repo: " + workingDirectory);
        }
        String id = UUID.randomUUID().toString();
        Path logFile = dataDir.resolve("runs").resolve(id).resolve("output.log");
        Run queued = new Run(id, agentId, RunState.QUEUED, manifest.commandFor(args),
                workingDirectory.toString(), logFile.toString(), null, null,
                Instant.now(), null, null);
        store.insert(queued);
        executor.submit(() -> execute(manifest, queued));
        return queued;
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
        ProcessRunner.RunningProcess process = live.get(runId);
        if (process != null) {
            process.kill();
            // The execute() waiter observes the exit and persists KILLED.
            return store.findById(runId).orElse(run);
        }
        if (run.state() == RunState.QUEUED) {
            Run killed = run.finished(RunState.KILLED, null, "killed before it started", Instant.now());
            store.update(killed);
            return killed;
        }
        // RUNNING with no live process in this process: an orphan that
        // startup recovery should have caught. Record it, do not pretend.
        Run killed = run.finished(RunState.KILLED, null,
                "killed; no live process was owned by this control plane", Instant.now());
        store.update(killed);
        return killed;
    }

    private void execute(AgentManifest manifest, Run queued) {
        Run current = store.findById(queued.id()).orElse(queued);
        if (current.state() != RunState.QUEUED) {
            return; // killed while queued; kill() already recorded it
        }
        Run running = current.started(Instant.now());
        store.update(running); // persisted before the process exists
        ProcessRunner.RunningProcess process;
        try {
            process = processRunner.start(running.command(),
                    Path.of(running.workingDirectory()),
                    manifest.envAllowlist(),
                    Path.of(running.logPath()));
        } catch (RuntimeException e) {
            store.update(running.finished(RunState.FAILED, null,
                    "could not start: " + e.getMessage(), Instant.now()));
            return;
        }
        live.put(running.id(), process);
        try {
            if (killRequested.contains(running.id())) {
                process.kill();
            }
            int exitCode = process.awaitExit();
            Run latest = store.findById(running.id()).orElse(running);
            if (latest.state().isTerminal()) {
                return;
            }
            if (killRequested.contains(running.id())) {
                store.update(latest.finished(RunState.KILLED, exitCode,
                        "killed by operator", Instant.now()));
            } else if (exitCode == 0) {
                store.update(latest.finished(RunState.SUCCEEDED, exitCode, null, Instant.now()));
            } else {
                store.update(latest.finished(RunState.FAILED, exitCode,
                        "exited with code " + exitCode, Instant.now()));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.kill();
            Run latest = store.findById(running.id()).orElse(running);
            if (!latest.state().isTerminal()) {
                store.update(latest.finished(RunState.FAILED, null,
                        "control plane interrupted the run", Instant.now()));
            }
        } finally {
            live.remove(running.id());
            killRequested.remove(running.id());
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
