package controlplane.replay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import controlplane.observability.Span;
import controlplane.policy.Redactor;
import controlplane.registry.AgentManifest;
import controlplane.runs.Approval;
import controlplane.runs.AuditEvent;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import controlplane.runs.RunState;
import controlplane.runs.RunStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5 acceptance: a finished run tree exports as a versioned, scrubbed
 * replay bundle; planted secrets, paths, tokens, emails and IPs never
 * survive; the scrub-check catches leaks independently; unfinished runs
 * and sample labelling behave honestly.
 */
class ReplayExportTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant T0 = Instant.parse("2026-12-31T10:00:00Z");
    private static final String PLANTED_SECRET = "planted-secret-value-1234";
    private static final String PLANTED_TOKEN = "ghp_1234567890abcdefghijklmnopqrstuv";

    private static AgentManifest manifest(String id, AgentManifest.Shape shape) {
        return new AgentManifest(id, id, "test", shape, 1, true, id,
                List.of("sh", "run.sh"), List.of(), List.of(), List.of(),
                "exits", new AgentManifest.Limits(10, 60, 10_000L));
    }

    private static Run run(String id, String agentId, String parentId, int depth,
                           String role, RunState state) {
        return new Run(id, agentId, state,
                List.of("sh", "/Users/operator/secret-dir/run.sh", "--token", PLANTED_TOKEN),
                "/Users/operator/work", "/home/operator/data/run.log",
                state == RunState.SUCCEEDED ? 0 : null,
                state == RunState.FAILED
                        ? "failed at /Users/operator/work from 192.168.1.20, mail op@example.com"
                        : null,
                T0, T0.plusSeconds(1), T0.plusSeconds(61),
                "agent:" + agentId, "operator-personal-name",
                List.of("review_diff:diff/**"),
                new Run.Budget(10, 60, 10_000L, 20, null),
                new Run.Usage(2, 100, 3, 0.0),
                parentId, depth, role);
    }

    private ReplayExporter.Source source(RunState rootState, boolean sample) {
        Run child = run("child-uuid-1", "fake-child", "root-uuid-1", 1,
                "security", RunState.SUCCEEDED);
        Run root = run("root-uuid-1", "fake-swarm", null, 0, null, rootState);
        RunManager.RunTree childTree = new RunManager.RunTree(
                child, child.usage(), List.of(), List.of());
        RunManager.RunTree tree = new RunManager.RunTree(
                root, root.usage().plus(child.usage()), List.of(childTree),
                List.of(new RunStore.ArtifactClaim(
                        root.id(), "review.md", child.id(), T0.plusSeconds(30))));
        Span span = new Span("traceid", "spanid0000000001", null, root.id(),
                "model turn", Span.Kind.CLIENT, T0.plusSeconds(2), T0.plusSeconds(5),
                Span.Status.OK,
                Map.of("gen_ai.request.model", "qwen-test",
                        "gen_ai.usage.total_tokens", 42L,
                        "tool.outcome", "wrote /Users/operator/out.md with " + PLANTED_SECRET,
                        "run.id", root.id()));
        Approval approval = new Approval("approval-1", root.id(), "fake-swarm",
                "post_comment", "Post review from /home/operator/repo",
                "details " + PLANTED_TOKEN, Approval.Status.APPROVED,
                "operator-personal-name", T0.plusSeconds(10), T0.plusSeconds(25),
                "operator-personal-name", "looks fine");
        AuditEvent event = new AuditEvent(1, root.id(), T0.plusSeconds(3),
                "operator-personal-name", "run.admitted",
                "{\"run.id\":\"root-uuid-1\",\"run.initiated_by\":\"operator-personal-name\","
                        + "\"secrets.requested\":[\"GITHUB_TOKEN\"],"
                        + "\"note\":\"Bearer abcdefgh12345678 from 10.0.0.9\"}",
                "0".repeat(64), "f".repeat(64));
        Scrubber scrubber = new Scrubber(
                new Redactor(List.of(PLANTED_SECRET)),
                List.of("operator-personal-name", "operator"));
        return new ReplayExporter.Source(tree,
                Map.of(root.id(), List.of(span), child.id(), List.of()),
                Map.of(root.id(), List.of(event), child.id(), List.of()),
                Map.of(root.id(), List.of(approval), child.id(), List.of()),
                Map.of("fake-swarm", manifest("fake-swarm", AgentManifest.Shape.SWARM),
                        "fake-child", manifest("fake-child", AgentManifest.Shape.PIPELINE)),
                scrubber, sample, null, T0.plusSeconds(3600));
    }

    @Test
    void exportsScrubbedTreeBundle() throws Exception {
        String json = new ReplayExporter(source(RunState.SUCCEEDED, false)).exportJson();
        JsonNode bundle = JSON.readTree(json);

        assertEquals(1, bundle.path("schemaVersion").asInt());
        assertEquals("agent-control-plane-replay", bundle.path("kind").asText());
        assertFalse(bundle.path("sample").asBoolean());
        JsonNode run = bundle.path("run");
        assertEquals("run-1", run.path("ref").asText());
        assertEquals("fake-swarm", run.path("agentId").asText());
        assertEquals("swarm", run.path("shape").asText());
        assertEquals("SUCCEEDED", run.path("state").asText());
        assertEquals(200, bundle.path("totals").path("tokens").asLong());
        JsonNode child = run.path("children").get(0);
        assertEquals("run-2", child.path("ref").asText());
        assertEquals("pipeline", child.path("shape").asText());
        assertEquals("security", child.path("role").asText());
        assertEquals("run-2", bundle.path("artifacts").get(0).path("ownerRef").asText());
        assertEquals(15_000, run.path("approvals").get(0).path("waitMs").asLong());
        assertEquals("operator", run.path("events").get(0).path("actor").asText());

        // Nothing planted or private survives anywhere in the bundle.
        for (String leak : List.of(PLANTED_SECRET, PLANTED_TOKEN, "/Users/", "/home/",
                "operator-personal-name", "root-uuid-1", "child-uuid-1",
                "192.168.1.20", "10.0.0.9", "op@example.com", "GITHUB_TOKEN",
                "secret-dir", "Bearer abcdefgh")) {
            assertFalse(json.contains(leak), "bundle leaks: " + leak);
        }
        assertFalse(run.has("command"));
        assertFalse(run.has("workingDirectory"));
        assertFalse(run.has("logPath"));
    }

    @Test
    void sampleBundleIsLabelledSample() throws Exception {
        String json = new ReplayExporter(source(RunState.SUCCEEDED, true)).exportJson();
        JsonNode bundle = JSON.readTree(json);
        assertTrue(bundle.path("sample").asBoolean());
        assertTrue(bundle.path("label").asText().toLowerCase().contains("sample"));
    }

    @Test
    void unfinishedRunCannotExport() {
        ReplayExporter exporter = new ReplayExporter(source(RunState.RUNNING, false));
        assertThrows(IllegalStateException.class, exporter::exportJson);
    }

    @Test
    void scrubCheckCatchesLeaksIndependently() {
        Scrubber scrubber = new Scrubber(new Redactor(List.of()), List.of("myhostname"));
        assertTrue(scrubber.check("{\"a\":\"clean bundle\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"" + PLANTED_TOKEN + "\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"/Users/someone/file\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"someone@example.com\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"10.1.2.3\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"myhostname\"}").isEmpty());
        assertFalse(scrubber.check("{\"a\":\"/opt/app/secret\"}").isEmpty());
    }

    @Test
    void scrubberRewritesPrivateText() {
        Scrubber scrubber = new Scrubber(new Redactor(List.of(PLANTED_SECRET)), List.of());
        String out = scrubber.scrub("key=" + PLANTED_SECRET
                + " at /Users/someone/project, mail a@b.example, ip 172.16.0.5, "
                + "api_key=abcdef123456");
        assertFalse(out.contains(PLANTED_SECRET));
        assertFalse(out.contains("/Users/"));
        assertFalse(out.contains("a@b.example"));
        assertFalse(out.contains("172.16.0.5"));
        assertFalse(out.contains("abcdef123456"));
        assertTrue(scrubber.check(out).isEmpty());
    }
}
