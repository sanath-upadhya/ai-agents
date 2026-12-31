package controlplane.runs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Subprocess wrapper: the agent stays a CLI, the control plane launches it,
 * streams stdout/stderr line by line to a handler, and can kill the whole
 * process tree.
 *
 * <p>M1 captured output straight to the log file. M2 streams it through the
 * run manager instead, so Tier-1 {@code CP_EVENT} lines are ingested live
 * and every line is redacted <em>before</em> it reaches the log file — a
 * secret an agent prints never lands on disk.
 *
 * <p>Scoped environment: the child does <em>not</em> inherit the control
 * plane's environment. The caller builds the exact environment (PATH/HOME,
 * manifest allowlist, per-run injected secrets, Tier-1 protocol variables);
 * ambient secrets such as GITHUB_TOKEN never reach a run by accident.
 */
public final class ProcessRunner {

    /** How long a killed process gets to exit on SIGTERM before SIGKILL. */
    static final Duration KILL_GRACE = Duration.ofSeconds(5);

    public RunningProcess start(List<String> command, Path workingDirectory,
                                Map<String, String> environment, Consumer<String> lineHandler) {
        try {
            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(workingDirectory.toFile())
                    .redirectErrorStream(true);
            Map<String, String> env = builder.environment();
            env.clear();
            env.putAll(environment);
            Process process = builder.start();
            Thread reader = new Thread(() -> {
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        lineHandler.accept(line);
                    }
                } catch (IOException ignored) {
                    // Process killed; the waiter records the outcome.
                }
            }, "control-plane-run-output");
            reader.setDaemon(true);
            reader.start();
            return new RunningProcess(process, reader);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start " + command + " in " + workingDirectory, e);
        }
    }

    /** A started child process and the kill switch for its whole tree. */
    public static final class RunningProcess {
        private final Process process;
        private final Thread reader;

        private RunningProcess(Process process, Thread reader) {
            this.process = process;
            this.reader = reader;
        }

        public boolean isAlive() {
            return process.isAlive();
        }

        /** Blocks until the process exits and its output is drained; returns its exit code. */
        public int awaitExit() throws InterruptedException {
            int code = process.waitFor();
            reader.join(TimeUnit.SECONDS.toMillis(5));
            return code;
        }

        /**
         * SIGTERM the process tree, wait out the grace period, then SIGKILL
         * whatever is left. Descendants go first so a Maven child does not
         * outlive the agent that spawned it.
         */
        public void kill() {
            List<ProcessHandle> descendants = process.descendants().toList();
            descendants.forEach(ProcessHandle::destroy);
            process.destroy();
            try {
                if (!process.waitFor(KILL_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                    descendants.forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                    process.waitFor(KILL_GRACE.toMillis(), TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
    }
}
