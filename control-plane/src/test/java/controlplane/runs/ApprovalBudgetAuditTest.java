package controlplane.runs;

import controlplane.registry.AgentManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2 acceptance against fake Tier-1 agents: approval pause/resume and deny,
 * out-of-grant denial audited, budget breach stops the run, planted secrets
 * never reach log/database/audit, and the audit hash chain detects tampering.
 */
class ApprovalBudgetAuditTest {

    @TempDir
    Path temp;

    private static final String PLANTED = "planted-secret-value-12345";

    private record Fixture(RunManager manager, RunStore store, Path dataDir) {
    }

    private Fixture fixture(String scriptBody) throws IOException {
        Path repoRoot = Files.createDirectories(temp.resolve("repo"));
        Path agentDir = Files.createDirectories(repoRoot.resolve("fake-agent"));
        Path script = agentDir.resolve("fake.sh");
        Files.writeString(script, "#!/bin/sh\n" + scriptBody + "\n");
        AgentManifest fake = new AgentManifest(
                "fake-agent", "fake-agent", "test double", AgentManifest.Shape.PIPELINE,
                1, true, "fake-agent",
                List.of("sh", script.toString(), "{args}"),
                List.of(), List.of("FAKE_SECRET"),
                List.of(
                        new AgentManifest.Tool("read_file", AgentManifest.Tool.Risk.READ, "src/**", false),
                        new AgentManifest.Tool("apply_edits", AgentManifest.Tool.Risk.WRITE, "repo/**", true)),
                "exits", new AgentManifest.Limits(100, 60, 100_000L, 100, null));
        Path dataDir = temp.resolve("data");
        RunStore store = new RunStore(dataDir.resolve("control-plane.db"));
        Map<String, String> env = Map.of("PATH", System.getenv("PATH"), "HOME", System.getenv("HOME"),
                "FAKE_SECRET", PLANTED);
        RunManager manager = new RunManager(Map.of("fake-agent", fake), store, repoRoot, dataDir,
                new ProcessRunner(),
                java.util.concurrent.Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "test-run");
                    t.setDaemon(true);
                    return t;
                }),
                env::get);
        return new Fixture(manager, store, dataDir);
    }

    private static Run awaitState(RunManager manager, String runId, RunState state) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Run run = manager.find(runId).orElseThrow();
            if (run.state() == state || run.state().isTerminal()) {
                return run;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run never reached " + state);
    }

    private static Approval awaitApproval(RunManager manager) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            List<Approval> pending = manager.approvals(Approval.Status.PENDING);
            if (!pending.isEmpty()) {
                return pending.get(0);
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no pending approval appeared");
    }

    private static final String APPROVAL_SCRIPT = """
            echo 'CP_EVENT {"type":"turn","tokens":42}'
            echo 'CP_EVENT {"type":"tool_call","tool":"shell","scope":"/etc"}'
            echo "the secret is $FAKE_SECRET"
            echo 'CP_EVENT {"type":"needs_approval","approvalId":"a1","action":"apply_edits","summary":"Apply edits?","details":"one file"}'
            while [ ! -f "$CONTROL_PLANE_APPROVALS_DIR/a1.json" ]; do sleep 0.1; done
            cat "$CONTROL_PLANE_APPROVALS_DIR/a1.json"
            echo "agent finished"
            """;

    @Test
    void approvalPausesThenApproveResumesAndAudits() throws Exception {
        Fixture f = fixture(APPROVAL_SCRIPT);
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions("operator", null, null, List.of("FAKE_SECRET")));
            Approval approval = awaitApproval(manager);
            assertEquals("apply_edits", approval.action());
            assertEquals(launched.id(), approval.runId());
            assertEquals(RunState.WAITING_APPROVAL,
                    awaitState(manager, launched.id(), RunState.WAITING_APPROVAL).state());

            manager.decide(approval.id(), true, "operator", "looks right");
            Run done = awaitState(manager, launched.id(), RunState.SUCCEEDED);
            assertEquals(RunState.SUCCEEDED, done.state());
            assertEquals(1, done.usage().turns());
            assertEquals(42, done.usage().tokens());
            assertEquals(1, done.usage().toolCalls(), "the denied shell call still counts as a call");
            assertEquals("agent:fake-agent", done.principal());
            assertTrue(done.grants().contains("apply_edits:repo/**"));

            String log = Files.readString(Path.of(done.logPath()));
            assertTrue(log.contains("\"decision\":\"approve\""), log);
            assertFalse(log.contains(PLANTED), "planted secret must not reach the log: " + log);
            assertFalse(log.contains("CP_EVENT"), "event lines are stripped from the log");

            List<String> types = manager.audit(launched.id()).stream().map(AuditEvent::type).toList();
            assertTrue(types.contains("run.admitted"), types.toString());
            assertTrue(types.contains("secrets.injected"), types.toString());
            assertTrue(types.contains("tool.denied"), "out-of-grant shell call denied and audited: " + types);
            assertTrue(types.contains("approval.requested"), types.toString());
            assertTrue(types.contains("approval.decided"), types.toString());
            assertTrue(types.contains("run.finished"), types.toString());
            assertTrue(manager.verifyAudit(), "hash chain verifies");
            for (AuditEvent event : manager.audit(launched.id())) {
                assertFalse(event.payload().contains(PLANTED), event.payload());
            }
            assertNoSecretOnDisk(f.dataDir());
        } finally {
            f.store().close();
        }
    }

    @Test
    void denyReachesTheAgentAndIsAudited() throws Exception {
        Fixture f = fixture(APPROVAL_SCRIPT);
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of());
            Approval approval = awaitApproval(manager);
            manager.decide(approval.id(), false, "operator", "not today");
            Run done = awaitState(manager, launched.id(), RunState.SUCCEEDED);
            assertEquals(RunState.SUCCEEDED, done.state(), "agent exits cleanly after a denial");
            String log = Files.readString(Path.of(done.logPath()));
            assertTrue(log.contains("\"decision\":\"deny\""), log);
            assertTrue(manager.audit(launched.id()).stream()
                    .anyMatch(e -> e.type().equals("approval.decided")
                            && e.payload().contains("DENIED")));
            // Deciding twice is refused.
            assertThrows(IllegalStateException.class,
                    () -> manager.decide(approval.id(), true, "operator", "again"));
        } finally {
            f.store().close();
        }
    }

    @Test
    void tokenBudgetBreachStopsTheRun() throws Exception {
        Fixture f = fixture("""
                echo 'CP_EVENT {"type":"usage","tokens":9999}'
                sleep 60
                """);
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions(null, null,
                            new Run.Budget(null, null, 100L, null, null), null));
            Run done = awaitState(manager, launched.id(), RunState.BUDGET_EXCEEDED);
            assertEquals(RunState.BUDGET_EXCEEDED, done.state());
            assertTrue(done.failureReason().contains("tokens"), done.failureReason());
            assertTrue(manager.audit(launched.id()).stream()
                    .anyMatch(e -> e.type().equals("budget.breached")));
        } finally {
            f.store().close();
        }
    }

    @Test
    void wallClockBudgetBreachStopsATier0Run() throws Exception {
        Fixture f = fixture("sleep 60");
        try (RunManager manager = f.manager()) {
            Run launched = manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions(null, null,
                            new Run.Budget(null, 1, null, null, null), null));
            Run done = awaitState(manager, launched.id(), RunState.BUDGET_EXCEEDED);
            assertEquals(RunState.BUDGET_EXCEEDED, done.state());
            assertTrue(done.failureReason().contains("wall clock"), done.failureReason());
        } finally {
            f.store().close();
        }
    }

    @Test
    void admissionDeniesUndeclaredGrantSecretAndLooserBudget() throws Exception {
        Fixture f = fixture("echo hi");
        try (RunManager manager = f.manager()) {
            assertThrows(IllegalArgumentException.class, () -> manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions(null, List.of("shell"), null, null)));
            assertThrows(IllegalArgumentException.class, () -> manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions(null, null, null, List.of("GITHUB_TOKEN"))));
            assertThrows(IllegalArgumentException.class, () -> manager.launch("fake-agent", List.of(),
                    new RunManager.LaunchOptions(null, null,
                            new Run.Budget(101, null, null, null, null), null)));
            assertTrue(manager.runs(10).isEmpty(), "denied admissions create no run");
        } finally {
            f.store().close();
        }
    }

    @Test
    void auditChainDetectsTampering() throws Exception {
        Fixture f = fixture("echo hi");
        String runId;
        try (RunManager manager = f.manager()) {
            runId = awaitState(manager, manager.launch("fake-agent", List.of()).id(),
                    RunState.SUCCEEDED).id();
            assertTrue(manager.verifyAudit());
        }
        f.store().close();
        // Rewrite history directly in SQLite, as an attacker with file access would.
        try (Connection c = DriverManager.getConnection(
                "jdbc:sqlite:" + f.dataDir().resolve("control-plane.db").toAbsolutePath());
             Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE audit_log SET payload = '{\"forged\":true}' WHERE seq = 1");
        }
        RunStore reopened = new RunStore(f.dataDir().resolve("control-plane.db"));
        try {
            assertFalse(reopened.verifyAuditChain(), "tampered payload breaks the hash chain");
            assertFalse(reopened.auditForRun(runId, 10).isEmpty());
        } finally {
            reopened.close();
        }
    }

    private static void assertNoSecretOnDisk(Path dataDir) throws IOException {
        try (var walk = Files.walk(dataDir)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                assertFalse(content.contains(PLANTED), "planted secret found in " + file);
            }
        }
    }
}
