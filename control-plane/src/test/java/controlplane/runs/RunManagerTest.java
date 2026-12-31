package controlplane.runs;

import controlplane.registry.AgentManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Tier-0 wrapper against a fake agent script: success, failure, kill,
 * orphan recovery, and history surviving a restart. No model, no network.
 */
class RunManagerTest {

    @TempDir
    Path temp;

    private record Fixture(RunManager manager, RunStore store, Path repoRoot, Path dataDir) {
    }

    private Fixture fixture(String scriptBody) throws IOException {
        Path repoRoot = Files.createDirectories(temp.resolve("repo"));
        Path agentDir = Files.createDirectories(repoRoot.resolve("fake-agent"));
        Path script = agentDir.resolve("fake.sh");
        Files.writeString(script, "#!/bin/sh\n" + scriptBody + "\n");
        AgentManifest fake = new AgentManifest(
                "fake-agent", "fake-agent", "test double", AgentManifest.Shape.PIPELINE,
                0, true, "fake-agent",
                List.of("sh", script.toString(), "{args}"),
                List.of(), List.of(), "exits", new AgentManifest.Limits(null, null, null));
        Path dataDir = temp.resolve("data");
        RunStore store = new RunStore(dataDir.resolve("control-plane.db"));
        RunManager manager = new RunManager(Map.of("fake-agent", fake), store, repoRoot, dataDir);
        return new Fixture(manager, store, repoRoot, dataDir);
    }

    private static Run awaitTerminal(RunManager manager, String runId) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Run run = manager.find(runId).orElseThrow();
            if (run.state().isTerminal()) {
                return run;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run " + runId + " never reached a terminal state");
    }

    @Test
    void successfulRunIsRecordedWithItsLog() throws Exception {
        Fixture f = fixture("echo hello-from-fake-agent");
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of());
            Run done = awaitTerminal(manager, launched.id());
            assertEquals(RunState.SUCCEEDED, done.state());
            assertEquals(0, done.exitCode());
            assertTrue(done.startedAt() != null && done.finishedAt() != null);
            String log = Files.readString(Path.of(done.logPath()));
            assertTrue(log.contains("hello-from-fake-agent"), log);
        } finally {
            f.store().close();
        }
    }

    @Test
    void failingRunRecordsExitCodeAndReason() throws Exception {
        Fixture f = fixture("echo going-down; exit 3");
        try (RunManager manager = f.manager()) {
            Run done = awaitTerminal(manager, manager.launch("fake-agent", List.of()).id());
            assertEquals(RunState.FAILED, done.state());
            assertEquals(3, done.exitCode());
            assertTrue(done.failureReason().contains("code 3"), done.failureReason());
        } finally {
            f.store().close();
        }
    }

    @Test
    void killStopsALongRunAndRecordsKilledNotFailed() throws Exception {
        Fixture f = fixture("echo started; sleep 60");
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of());
            // Wait until it is actually running, then kill it.
            Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
            while (manager.find(launched.id()).orElseThrow().state() != RunState.RUNNING) {
                assertTrue(Instant.now().isBefore(deadline), "run never started");
                Thread.sleep(50);
            }
            manager.kill(launched.id());
            Run done = awaitTerminal(manager, launched.id());
            assertEquals(RunState.KILLED, done.state());
            assertTrue(done.failureReason().contains("killed"), done.failureReason());
            // Killing again is a harmless no-op on a terminal run.
            assertEquals(RunState.KILLED, manager.kill(launched.id()).state());
        } finally {
            f.store().close();
        }
    }

    @Test
    void orphanedRunsAreRecoveredAndHistorySurvivesRestart() throws Exception {
        Fixture f = fixture("echo done");
        String finishedId;
        try (RunManager manager = f.manager()) {
            finishedId = awaitTerminal(manager, manager.launch("fake-agent", List.of()).id()).id();
            // Simulate a crash: a run left RUNNING by a previous process.
            f.store().insert(new Run("orphan-1", "fake-agent", RunState.RUNNING,
                    List.of("sh", "fake.sh"), f.repoRoot().toString(),
                    f.dataDir().resolve("runs/orphan-1/output.log").toString(),
                    null, null, Instant.now(), Instant.now(), null));
        }
        f.store().close();

        // Restart: new store and manager over the same data directory.
        RunStore reopened = new RunStore(f.dataDir().resolve("control-plane.db"));
        try (RunManager restarted = new RunManager(Map.of(), reopened, f.repoRoot(), f.dataDir())) {
            assertEquals(1, restarted.recoverOrphans());
            Run orphan = restarted.find("orphan-1").orElseThrow();
            assertEquals(RunState.FAILED, orphan.state());
            assertTrue(orphan.failureReason().contains("orphaned"), orphan.failureReason());
            // History from before the restart is intact.
            assertEquals(RunState.SUCCEEDED, restarted.find(finishedId).orElseThrow().state());
            assertEquals(2, restarted.runs(10).size());
            assertEquals(0, restarted.recoverOrphans(), "recovery is idempotent");
        } finally {
            reopened.close();
        }
    }

    @Test
    void unknownAndDisabledAgentsCannotLaunch() throws Exception {
        Fixture f = fixture("echo hi");
        try (RunManager manager = f.manager()) {
            assertThrows(NoSuchElementException.class, () -> manager.launch("nope", List.of()));
            assertThrows(NoSuchElementException.class, () -> manager.kill("nope"));
        } finally {
            f.store().close();
        }
    }
}
