package testwriter.controlplane;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Tier-1 adapter: standalone is a no-op, plane-launched is default-deny. */
class ControlPlaneEventsTest {

    @TempDir
    Path temp;

    @Test
    void standaloneApprovesAndGrantsEverything() {
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv(name -> null);
        assertFalse(events.enabled());
        assertTrue(events.granted("anything"));
        assertTrue(events.requestApproval("apply_edits", "s", "d"),
                "no control plane, no gate: the CLI's own flags decided");
    }

    @Test
    void planeLaunchedIsDefaultDenyAndBlocksForDecision() throws Exception {
        Map<String, String> env = Map.of(
                "CONTROL_PLANE_EVENTS", "stdout",
                "CONTROL_PLANE_APPROVALS_DIR", temp.toString(),
                "CONTROL_PLANE_GRANTS", "read_file,apply_edits");
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv(env::get);
        assertTrue(events.enabled());
        assertTrue(events.granted("read_file"));
        assertFalse(events.granted("shell"), "not granted means denied");
        assertFalse(events.requestApproval("shell", "s", "d"),
                "out-of-grant consequential action is refused without asking");

        // Capture the emitted needs_approval event to learn the approval id,
        // then write the operator decision the adapter is polling for.
        java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
        java.io.PrintStream original = System.out;
        Thread decider = new Thread(() -> {
            try {
                for (int i = 0; i < 100; i++) {
                    String text = captured.toString(java.nio.charset.StandardCharsets.UTF_8);
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile("\"approvalId\":\"([^\"]+)\"").matcher(text);
                    if (m.find()) {
                        Files.writeString(temp.resolve(m.group(1) + ".json"),
                                "{\"decision\":\"approve\"}");
                        return;
                    }
                    Thread.sleep(50);
                }
            } catch (Exception ignored) {
            }
        });
        boolean approved;
        try {
            System.setOut(new java.io.PrintStream(captured, true, java.nio.charset.StandardCharsets.UTF_8));
            decider.start();
            approved = events.requestApproval("apply_edits", "Apply?", "one file");
        } finally {
            System.setOut(original);
        }
        decider.join(5000);
        assertTrue(approved, "operator approval unblocks the gated action");
        assertTrue(captured.toString(java.nio.charset.StandardCharsets.UTF_8)
                .contains("CP_EVENT"), "events are emitted on stdout with the prefix");
    }

    @Test
    void approvalTimeoutDenies() {
        Map<String, String> env = Map.of(
                "CONTROL_PLANE_EVENTS", "stdout",
                "CONTROL_PLANE_APPROVALS_DIR", temp.toString(),
                "CONTROL_PLANE_GRANTS", "apply_edits",
                "CONTROL_PLANE_APPROVAL_TIMEOUT_SECONDS", "1");
        ControlPlaneEvents events = ControlPlaneEvents.fromEnv(env::get);
        assertFalse(events.requestApproval("apply_edits", "Apply?", "one file"),
                "no decision within the timeout means the consequential thing does not happen");
    }
}
