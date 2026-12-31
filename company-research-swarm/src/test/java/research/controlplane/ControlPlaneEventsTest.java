package research.controlplane;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M4 adapter: standalone is a no-op; plane-launched spawns block on the decision file. */
class ControlPlaneEventsTest {

    @TempDir
    Path temp;

    @Test
    void standaloneSpawnIsAllowedNoOp() {
        ControlPlaneEvents events = ControlPlaneEvents.disabled();
        ControlPlaneEvents.Child child = events.spawnChild("any", "role", List.of("x"), List.of());
        assertTrue(child.allowed());
        assertNull(child.runId());
        assertTrue(events.claimArtifact(child, "a.md"));
        assertTrue(events.requestApproval(child, "post_comment", "s", "d"));
        assertFalse(events.childKilled(child));
    }

    @Test
    void spawnBlocksForPlaneDecisionAndParsesGrants() throws Exception {
        Path approvals = Files.createDirectories(temp.resolve("approvals"));
        Map<String, String> env = Map.of(
                "CONTROL_PLANE_EVENTS", "stdout",
                "CONTROL_PLANE_APPROVALS_DIR", approvals.toString(),
                "CONTROL_PLANE_GRANTS", "spawn_child,review_diff",
                "CONTROL_PLANE_APPROVAL_TIMEOUT_SECONDS", "10");
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv(env::get);
        // Act as the plane: read the spawn request off stdout, answer it.
        java.io.PipedOutputStream pipeOut = new java.io.PipedOutputStream();
        java.io.PipedInputStream pipeIn = new java.io.PipedInputStream(pipeOut);
        java.io.PrintStream original = System.out;
        var pool = Executors.newSingleThreadExecutor();
        var answered = pool.submit(() -> {
            try (var reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(pipeIn, java.nio.charset.StandardCharsets.UTF_8))) {
                String line = reader.readLine();
                String spawnId = line.replaceAll(".*\"spawnId\":\"([^\"]+)\".*", "$1");
                Files.writeString(approvals.resolve("spawn-" + spawnId + ".json"),
                        "{\"decision\":\"allow\",\"childRunId\":\"child-1\","
                                + "\"grants\":[\"review_diff:diff/**\"],\"reason\":\"\"}");
                return line;
            }
        });
        ControlPlaneEvents.Child child;
        try {
            System.setOut(new java.io.PrintStream(pipeOut, true, java.nio.charset.StandardCharsets.UTF_8));
            child = events.spawnChild("child-agent", "specialist:a",
                    List.of("review_diff"), List.of());
        } finally {
            System.setOut(original);
        }
        String request = answered.get(10, java.util.concurrent.TimeUnit.SECONDS);
        pool.shutdown();
        assertTrue(request.startsWith("CP_EVENT "), request);
        assertTrue(request.contains("\"type\":\"spawn_child\""), request);
        assertTrue(child.allowed());
        assertEquals("child-1", child.runId());
        assertEquals(java.util.Set.of("review_diff"), child.grants());

        // Kill flag: the plane drops child-<id>.killed; adapter sees it.
        assertFalse(events.childKilled(child));
        Files.writeString(approvals.resolve("child-child-1.killed"), "KILLED");
        assertTrue(events.childKilled(child));
    }

    @Test
    void spawnTimesOutDeniedWithoutPlane() throws Exception {
        Path approvals = Files.createDirectories(temp.resolve("approvals2"));
        Map<String, String> env = Map.of(
                "CONTROL_PLANE_EVENTS", "stdout",
                "CONTROL_PLANE_APPROVALS_DIR", approvals.toString(),
                "CONTROL_PLANE_GRANTS", "spawn_child",
                "CONTROL_PLANE_APPROVAL_TIMEOUT_SECONDS", "1");
        ControlPlaneEvents.Child denied = ControlPlaneEvents.fromEnv(env::get)
                .spawnChild("child-agent", "role", List.of("review_diff"), List.of());
        assertFalse(denied.allowed());
        assertTrue(denied.denyReason().contains("did not answer"), denied.denyReason());
    }

    @Test
    void spawnWithoutGrantIsDeniedImmediately() {
        Map<String, String> env = Map.of(
                "CONTROL_PLANE_EVENTS", "stdout",
                "CONTROL_PLANE_APPROVALS_DIR", temp.toString(),
                "CONTROL_PLANE_GRANTS", "review_diff");
        ControlPlaneEvents.Child child = ControlPlaneEvents.fromEnv(env::get)
                .spawnChild("child-agent", "role", List.of(), List.of());
        assertFalse(child.allowed());
        assertTrue(child.denyReason().contains("spawn_child"), child.denyReason());
        assertEquals(null, child.runId());
    }
}
