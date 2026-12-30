package controlplane.runs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Tier-0 subprocess wrapper: the agent stays a CLI, the control plane launches
 * it, captures stdout/stderr to the run's log file, and can kill the whole
 * process tree. No agent changes needed — this is what {@code lab/run-all.sh}
 * does today, made operable. Tier-1 structured events are M2.
 *
 * <p>Scoped environment: the child does <em>not</em> inherit the control
 * plane's environment. It gets PATH and HOME (so {@code mvn} and Ollama
 * clients work) plus exactly the variables the manifest allowlists. Ambient
 * secrets such as GITHUB_TOKEN never reach a run by accident.
 */
public final class ProcessRunner {

    /** How long a killed process gets to exit on SIGTERM before SIGKILL. */
    static final Duration KILL_GRACE = Duration.ofSeconds(5);

    public RunningProcess start(List<String> command, Path workingDirectory,
                                List<String> envAllowlist, Path logFile) {
        try {
            Files.createDirectories(logFile.getParent());
            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(workingDirectory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
            Map<String, String> env = builder.environment();
            env.clear();
            copyIfPresent(env, "PATH");
            copyIfPresent(env, "HOME");
            copyIfPresent(env, "JAVA_HOME");
            copyIfPresent(env, "LANG");
            for (String name : envAllowlist) {
                copyIfPresent(env, name);
            }
            return new RunningProcess(builder.start());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start " + command + " in " + workingDirectory, e);
        }
    }

    private static void copyIfPresent(Map<String, String> env, String name) {
        String value = System.getenv(name);
        if (value != null) {
            env.put(name, value);
        }
    }

    /** A started child process and the kill switch for its whole tree. */
    public static final class RunningProcess {
        private final Process process;

        private RunningProcess(Process process) {
            this.process = process;
        }

        public boolean isAlive() {
            return process.isAlive();
        }

        /** Blocks until the process exits; returns its exit code. */
        public int awaitExit() throws InterruptedException {
            return process.waitFor();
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
