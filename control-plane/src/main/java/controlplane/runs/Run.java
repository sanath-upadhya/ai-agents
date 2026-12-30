package controlplane.runs;

import java.time.Instant;
import java.util.List;

/**
 * One launched run, as persisted in SQLite and returned by the API.
 * {@code command} is the exact argv that was (or will be) executed, so a run
 * record is evidence of what ran, not just which agent was asked for.
 */
public record Run(
        String id,
        String agentId,
        RunState state,
        List<String> command,
        String workingDirectory,
        String logPath,
        Integer exitCode,
        String failureReason,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {

    public Run {
        command = command == null ? List.of() : List.copyOf(command);
    }

    Run withState(RunState next) {
        if (!state.canTransitionTo(next)) {
            throw new IllegalStateException(
                    "run " + id + " cannot move from " + state + " to " + next);
        }
        return new Run(id, agentId, next, command, workingDirectory, logPath,
                exitCode, failureReason, createdAt, startedAt, finishedAt);
    }

    Run started(Instant when) {
        Run running = withState(RunState.RUNNING);
        return new Run(id, agentId, running.state, command, workingDirectory, logPath,
                exitCode, failureReason, createdAt, when, finishedAt);
    }

    Run finished(RunState terminal, Integer code, String reason, Instant when) {
        Run done = withState(terminal);
        return new Run(id, agentId, done.state, command, workingDirectory, logPath,
                code, reason, createdAt, startedAt, when);
    }
}
