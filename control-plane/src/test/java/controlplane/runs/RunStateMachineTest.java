package controlplane.runs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunStateMachineTest {

    @Test
    void happyPathAndKillPathAreAllowed() {
        assertTrue(RunState.QUEUED.canTransitionTo(RunState.RUNNING));
        assertTrue(RunState.QUEUED.canTransitionTo(RunState.KILLED));
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.SUCCEEDED));
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.FAILED));
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.KILLED));
        // Defined for M2, not entered in M1.
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.WAITING_APPROVAL));
        assertTrue(RunState.WAITING_APPROVAL.canTransitionTo(RunState.RUNNING));
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.BUDGET_EXCEEDED));
    }

    @Test
    void terminalStatesAreFinalAndSkipsAreRejected() {
        for (RunState terminal : List.of(RunState.SUCCEEDED, RunState.FAILED,
                RunState.KILLED, RunState.BUDGET_EXCEEDED)) {
            assertTrue(terminal.isTerminal());
            assertFalse(terminal.isActive());
            for (RunState next : RunState.values()) {
                assertFalse(terminal.canTransitionTo(next),
                        terminal + " must not move to " + next);
            }
        }
        assertFalse(RunState.QUEUED.canTransitionTo(RunState.SUCCEEDED),
                "a run cannot succeed without running");
        assertTrue(RunState.QUEUED.isActive());
        assertTrue(RunState.RUNNING.isActive());
    }

    @Test
    void runRecordEnforcesTransitions() {
        Run queued = new Run("r1", "fake", RunState.QUEUED, List.of("sh", "fake.sh"),
                "/tmp", "/tmp/r1/output.log", null, null, Instant.now(), null, null);
        Run running = queued.started(Instant.now());
        assertEquals(RunState.RUNNING, running.state());
        Run done = running.finished(RunState.SUCCEEDED, 0, null, Instant.now());
        assertEquals(0, done.exitCode());
        assertThrows(IllegalStateException.class,
                () -> done.finished(RunState.FAILED, 1, "too late", Instant.now()));
        assertThrows(IllegalStateException.class,
                () -> queued.finished(RunState.SUCCEEDED, 0, null, Instant.now()));
    }
}
