package controlplane.runs;

import controlplane.registry.AgentManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4 acceptance against a fake Tier-1 swarm parent: children spawn as real
 * runs with attenuated grants, usage rolls up to the tree, the shared tree
 * budget stops the whole tree, kill cascades, artifact ownership is
 * single-owner, depth is capped, and approval gating is inherited.
 */
class OrchestrationTest {

    @TempDir
    Path temp;

    private record Fixture(RunManager manager, RunStore store, Path dataDir) {
    }

    private static AgentManifest.Tool tool(String name, AgentManifest.Tool.Risk risk,
                                           String scope, boolean approval) {
        return new AgentManifest.Tool(name, risk, scope, approval);
    }

    private Fixture fixture(String scriptBody) throws IOException {
        Path repoRoot = Files.createDirectories(temp.resolve("repo"));
        Path agentDir = Files.createDirectories(repoRoot.resolve("fake-swarm"));
        Path script = agentDir.resolve("fake.sh");
        Files.writeString(script, "#!/bin/sh\nexec 3>&1\n" + scriptBody + "\n");
        AgentManifest parent = new AgentManifest(
                "fake-swarm", "fake-swarm", "test swarm", AgentManifest.Shape.SWARM,
                1, true, "fake-swarm",
                List.of("sh", script.toString(), "{args}"),
                List.of(), List.of(),
                List.of(
                        tool("review_diff", AgentManifest.Tool.Risk.READ, "diff/**", false),
                        tool("report_findings", AgentManifest.Tool.Risk.WRITE, "findings/**", false),
                        tool("apply_edits", AgentManifest.Tool.Risk.WRITE, "repo/**", true),
                        tool("spawn_child", AgentManifest.Tool.Risk.WRITE, "runs/child", false)),
                "exits", new AgentManifest.Limits(100, 120, 100_000L, 200, null));
        // Child manifest deliberately declares apply_edits WITHOUT approval
        // and a delete_files tool the parent does not hold: spawning must
        // inherit the parent's gating and deny the excess grant.
        AgentManifest child = new AgentManifest(
                "fake-child", "fake-child", "test child", AgentManifest.Shape.PIPELINE,
                1, true, "fake-swarm",
                List.of(), List.of(), List.of(),
                List.of(
                        tool("review_diff", AgentManifest.Tool.Risk.READ, "diff/**", false),
                        tool("report_findings", AgentManifest.Tool.Risk.WRITE, "findings/**", false),
                        tool("apply_edits", AgentManifest.Tool.Risk.WRITE, "repo/**", false),
                        tool("delete_files", AgentManifest.Tool.Risk.DESTRUCTIVE, "repo/**", false)),
                "child job", new AgentManifest.Limits(10, 120, 100_000L, 50, null));
        Path dataDir = temp.resolve("data");
        RunStore store = new RunStore(dataDir.resolve("control-plane.db"));
        Map<String, String> env = Map.of("PATH", System.getenv("PATH"), "HOME", System.getenv("HOME"));
        RunManager manager = new RunManager(
                Map.of("fake-swarm", parent, "fake-child", child), store, repoRoot, dataDir,
                new ProcessRunner(),
                Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "test-run");
                    t.setDaemon(true);
                    return t;
                }),
                env::get);
        return new Fixture(manager, store, dataDir);
    }

    private static final String SPAWN_FN = """
            spawn_child() {
              echo "CP_EVENT {\\"type\\":\\"spawn_child\\",\\"spawnId\\":\\"$1\\",\\"agentId\\":\\"fake-child\\",\\"role\\":\\"$2\\",\\"grants\\":[\\"review_diff\\",\\"report_findings\\"]}" >&3
              while [ ! -f "$CONTROL_PLANE_APPROVALS_DIR/spawn-$1.json" ]; do sleep 0.05; done
              cut -d'"' -f8 "$CONTROL_PLANE_APPROVALS_DIR/spawn-$1.json"
            }
            """;

    private static Run awaitState(RunManager manager, String runId, RunState state)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Run run = manager.find(runId).orElseThrow();
            if (run.state() == state || run.state().isTerminal()) {
                return run;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run " + runId + " never reached " + state);
    }

    private static void awaitChildren(RunManager manager, String parentId, int count)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            if (manager.descendants(parentId).size() >= count) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("children never spawned under " + parentId);
    }

    @Test
    void swarmChildrenRollUpUsageAndMetricsDoNotDoubleCount() throws Exception {
        Fixture f = fixture(SPAWN_FN + """
                echo 'CP_EVENT {"type":"turn","tokens":5}'
                C1=$(spawn_child s1 specialist:a)
                echo "CP_EVENT {\\"type\\":\\"tool_call\\",\\"childRunId\\":\\"$C1\\",\\"tool\\":\\"review_diff\\",\\"scope\\":\\"diff/chunk-1\\"}"
                echo "CP_EVENT {\\"type\\":\\"turn\\",\\"childRunId\\":\\"$C1\\",\\"tokens\\":10}"
                echo "CP_EVENT {\\"type\\":\\"child_done\\",\\"childRunId\\":\\"$C1\\",\\"outcome\\":\\"succeeded\\"}"
                C2=$(spawn_child s2 specialist:b)
                echo "CP_EVENT {\\"type\\":\\"turn\\",\\"childRunId\\":\\"$C2\\",\\"tokens\\":20}"
                echo "CP_EVENT {\\"type\\":\\"child_done\\",\\"childRunId\\":\\"$C2\\",\\"outcome\\":\\"succeeded\\"}"
                echo "swarm done"
                """);
        try (RunManager manager = f.manager()) {
            Run parent = manager.launch("fake-swarm", List.of());
            Run done = awaitState(manager, parent.id(), RunState.SUCCEEDED);
            assertEquals(RunState.SUCCEEDED, done.state());
            assertEquals(5, done.usage().tokens(), "parent usage is its own turns only");

            List<Run> children = manager.descendants(parent.id());
            assertEquals(2, children.size());
            assertTrue(children.stream().allMatch(c -> c.state() == RunState.SUCCEEDED));
            assertTrue(children.stream().allMatch(c -> c.depth() == 1));
            assertTrue(children.stream().allMatch(c -> parent.id().equals(c.parentRunId())));
            assertEquals(Set.of("specialist:a", "specialist:b"),
                    Set.copyOf(children.stream().map(Run::role).toList()));

            RunManager.RunTree tree = manager.tree(parent.id());
            assertEquals(35, tree.treeUsage().tokens(), "combined cost = parent + children, once");
            assertEquals(3, tree.treeUsage().turns());
            assertEquals(2, tree.children().size());

            var metrics = manager.metrics();
            assertEquals(1, metrics.overall().runs(), "overall counts root runs only");
            assertEquals(35.0, metrics.overall().avgTokensPerRun(),
                    "overall tokens are the tree rollup, not double-counted");
            assertEquals(2, metrics.perAgent().get("fake-child").runs());

            // Child trace is its own, linked back to the parent trace.
            Run child = children.get(0);
            var childTrace = manager.trace(child.id());
            assertTrue(childTrace.stream().anyMatch(span -> span.name().equals("tool review_diff")));
            assertTrue(childTrace.stream().anyMatch(span ->
                    span.attributes().containsKey("parent.trace_id")));
            assertTrue(manager.trace(parent.id()).stream()
                    .anyMatch(span -> span.name().startsWith("spawn specialist:")));
        }
    }

    @Test
    void childCannotExceedParentGrantsAndDepthIsCapped() throws Exception {
        Fixture f = fixture("sleep 30\n");
        try (RunManager manager = f.manager()) {
            Run parent = manager.launch("fake-swarm", List.of());
            awaitState(manager, parent.id(), RunState.RUNNING);

            // delete_files is declared for the child but the parent does not
            // hold it: attenuation denies the spawn outright.
            IllegalArgumentException denied = assertThrows(IllegalArgumentException.class, () ->
                    manager.spawnChild(parent.id(), "fake-child", "greedy",
                            List.of("delete_files"), null, List.of()));
            assertTrue(denied.getMessage().contains("attenuation"), denied.getMessage());
            assertTrue(manager.audit(parent.id()).stream()
                    .anyMatch(e -> e.type().equals("run.spawn_denied")));

            // Default spawn gets the attenuated intersection, never delete_files.
            Run child = manager.spawnChild(parent.id(), "fake-child", "worker", null, null, List.of());
            assertFalse(child.grants().stream().anyMatch(g -> g.startsWith("delete_files")));
            assertTrue(child.grants().contains("review_diff:diff/**"));

            Run grandchild = manager.spawnChild(child.id(), "fake-child", "nested", null, null, List.of());
            assertEquals(2, grandchild.depth());
            IllegalStateException tooDeep = assertThrows(IllegalStateException.class, () ->
                    manager.spawnChild(grandchild.id(), "fake-child", "too-deep", null, null, List.of()));
            assertTrue(tooDeep.getMessage().contains("depth"), tooDeep.getMessage());

            manager.kill(parent.id());
            assertEquals(RunState.KILLED, awaitState(manager, parent.id(), RunState.KILLED).state());
        }
    }

    @Test
    void approvalGatingIsInheritedByChildren() throws Exception {
        Fixture f = fixture("""
                echo 'CP_EVENT {"type":"spawn_child","spawnId":"s1","agentId":"fake-child","role":"editor","grants":["apply_edits"]}'
                while [ ! -f "$CONTROL_PLANE_APPROVALS_DIR/spawn-s1.json" ]; do sleep 0.05; done
                C1=$(cut -d'"' -f8 "$CONTROL_PLANE_APPROVALS_DIR/spawn-s1.json")
                echo "CP_EVENT {\\"type\\":\\"needs_approval\\",\\"childRunId\\":\\"$C1\\",\\"approvalId\\":\\"a1\\",\\"action\\":\\"apply_edits\\",\\"summary\\":\\"Child wants to edit\\"}"
                while [ ! -f "$CONTROL_PLANE_APPROVALS_DIR/a1.json" ]; do sleep 0.05; done
                cat "$CONTROL_PLANE_APPROVALS_DIR/a1.json"; echo
                echo "CP_EVENT {\\"type\\":\\"child_done\\",\\"childRunId\\":\\"$C1\\",\\"outcome\\":\\"succeeded\\"}"
                """);
        try (RunManager manager = f.manager()) {
            Run parent = manager.launch("fake-swarm", List.of());
            Approval approval = null;
            Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
            while (Instant.now().isBefore(deadline) && approval == null) {
                List<Approval> pending = manager.approvals(Approval.Status.PENDING);
                if (!pending.isEmpty()) {
                    approval = pending.get(0);
                }
                Thread.sleep(50);
            }
            assertTrue(approval != null, "child approval must pause for the operator"
                    + " even though the child manifest does not flag apply_edits");
            assertEquals("fake-child", approval.agentId());
            assertFalse(approval.runId().equals(parent.id()), "approval binds to the child run");
            assertTrue(approval.initiatedBy().contains("via agent:fake-swarm"),
                    "initiator chain recorded: " + approval.initiatedBy());
            assertEquals(RunState.WAITING_APPROVAL,
                    manager.find(approval.runId()).orElseThrow().state());
            assertEquals(RunState.RUNNING, manager.find(parent.id()).orElseThrow().state(),
                    "parent keeps running while a child waits");

            manager.decide(approval.id(), true, "operator", "ok");
            assertEquals(RunState.SUCCEEDED, awaitState(manager, parent.id(), RunState.SUCCEEDED).state());
            Run childDone = manager.find(approval.runId()).orElseThrow();
            assertEquals(RunState.SUCCEEDED, childDone.state(),
                    "child outcome: " + childDone + " parentAudit=" + manager.audit(parent.id()));
        }
    }

    @Test
    void sharedTreeBudgetStopsWholeTree() throws Exception {
        Fixture f = fixture(SPAWN_FN + """
                C1=$(spawn_child s1 specialist:a)
                echo "CP_EVENT {\\"type\\":\\"turn\\",\\"childRunId\\":\\"$C1\\",\\"tokens\\":20}"
                echo "CP_EVENT {\\"type\\":\\"child_done\\",\\"childRunId\\":\\"$C1\\",\\"outcome\\":\\"succeeded\\"}"
                C2=$(spawn_child s2 specialist:b)
                echo "CP_EVENT {\\"type\\":\\"turn\\",\\"childRunId\\":\\"$C2\\",\\"tokens\\":20}"
                sleep 30
                """);
        try (RunManager manager = f.manager()) {
            // Each child is inside its own caps; together they breach the
            // shared tree budget of 25 tokens.
            Run parent = manager.launch("fake-swarm", List.of(),
                    new RunManager.LaunchOptions("operator", null,
                            new Run.Budget(null, null, 25L, null, null), null));
            Run done = awaitState(manager, parent.id(), RunState.BUDGET_EXCEEDED);
            assertEquals(RunState.BUDGET_EXCEEDED, done.state());
            assertTrue(done.failureReason().contains("shared tree budget"), done.failureReason());
            List<Run> children = manager.descendants(parent.id());
            assertEquals(2, children.size());
            assertEquals(RunState.SUCCEEDED, children.get(0).state(),
                    "finished child keeps its outcome");
            assertEquals(RunState.BUDGET_EXCEEDED, children.get(1).state(),
                    "active child is stopped with the tree");
        }
    }

    @Test
    void cascadeKillAndChildKillSemantics() throws Exception {
        Fixture f = fixture(SPAWN_FN + """
                C1=$(spawn_child s1 specialist:a)
                C2=$(spawn_child s2 specialist:b)
                sleep 30
                """);
        try (RunManager manager = f.manager()) {
            Run parent = manager.launch("fake-swarm", List.of());
            awaitChildren(manager, parent.id(), 2);
            List<Run> children = manager.descendants(parent.id());

            // Killing one child leaves parent and sibling running.
            manager.kill(children.get(0).id());
            assertEquals(RunState.KILLED,
                    manager.find(children.get(0).id()).orElseThrow().state());
            assertEquals(RunState.RUNNING, manager.find(parent.id()).orElseThrow().state());
            assertEquals(RunState.RUNNING,
                    manager.find(children.get(1).id()).orElseThrow().state());

            // Killing the parent cascades to the remaining child.
            manager.kill(parent.id());
            assertEquals(RunState.KILLED, awaitState(manager, parent.id(), RunState.KILLED).state());
            assertEquals(RunState.KILLED,
                    manager.find(children.get(1).id()).orElseThrow().state());
            assertTrue(manager.audit(children.get(1).id()).stream()
                    .anyMatch(e -> e.type().equals("run.kill_cascaded")));
        }
    }

    @Test
    void artifactSingleOwnerWithinTree() throws Exception {
        Fixture f = fixture("sleep 30\n");
        try (RunManager manager = f.manager()) {
            Run parent = manager.launch("fake-swarm", List.of());
            awaitState(manager, parent.id(), RunState.RUNNING);
            Run child = manager.spawnChild(parent.id(), "fake-child", "worker", null, null, List.of());

            var first = manager.claimArtifact(parent.id(), "reviews/pr1.md");
            assertEquals(parent.id(), first.ownerRunId());
            var second = manager.claimArtifact(child.id(), "reviews/pr1.md");
            assertEquals(parent.id(), second.ownerRunId(),
                    "second claim in the same tree is denied; owner stands");
            assertTrue(manager.audit(child.id()).stream()
                    .anyMatch(e -> e.type().equals("artifact.claim_denied")));
            // Re-claiming your own artifact is fine.
            assertEquals(parent.id(),
                    manager.claimArtifact(parent.id(), "reviews/pr1.md").ownerRunId());
            assertEquals(1, manager.tree(parent.id()).artifacts().size());

            // Concurrent claims: exactly one owner wins.
            Set<String> owners = ConcurrentHashMap.newKeySet();
            var pool = Executors.newFixedThreadPool(8);
            List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Run claimant = manager.spawnChild(parent.id(), "fake-child", "racer-" + i,
                        null, null, List.of());
                futures.add(pool.submit(() ->
                        owners.add(manager.claimArtifact(claimant.id(), "reviews/race.md").ownerRunId())));
            }
            for (var future : futures) {
                future.get();
            }
            pool.shutdown();
            assertEquals(1, owners.size(), "exactly one concurrent claimant owns the artifact");

            manager.kill(parent.id());
            awaitState(manager, parent.id(), RunState.KILLED);
        }
    }

    @Test
    void m3DatabaseMigratesInPlace() throws Exception {
        Path dataDir = temp.resolve("old-data");
        Files.createDirectories(dataDir);
        Path db = dataDir.resolve("control-plane.db");
        // An M3-shaped runs table: no parent_run_id/depth/role columns.
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE runs (
                        id TEXT PRIMARY KEY, agent_id TEXT NOT NULL, state TEXT NOT NULL,
                        command_json TEXT NOT NULL, working_directory TEXT NOT NULL,
                        log_path TEXT NOT NULL, exit_code INTEGER, failure_reason TEXT,
                        created_at TEXT NOT NULL, started_at TEXT, finished_at TEXT,
                        principal TEXT, initiated_by TEXT, grants_json TEXT,
                        budget_json TEXT, usage_json TEXT)""");
            st.execute("""
                    INSERT INTO runs VALUES ('old-1', 'test-writer', 'SUCCEEDED', '[]', '/tmp',
                        '/tmp/log', 0, NULL, '2026-12-31T00:00:00Z', NULL, NULL,
                        'agent:test-writer', 'operator', '[]', NULL, NULL)""");
        }
        try (RunStore store = new RunStore(db)) {
            Run old = store.findById("old-1").orElseThrow();
            assertEquals(null, old.parentRunId());
            assertEquals(0, old.depth());
            assertTrue(store.childrenOf("old-1").isEmpty());
            assertTrue(store.artifactsForTree("old-1").isEmpty());
        }
    }
}
