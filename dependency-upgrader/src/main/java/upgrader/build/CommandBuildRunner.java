package upgrader.build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Runs the build command (by default {@code mvn -B -q clean test}) in the work copy and
 * reads its output. This runs your project's own build and tests, exactly as if you
 * typed the command yourself, but in the copy, never in your original folder.
 */
public final class CommandBuildRunner implements BuildRunner {

    private final String command;
    private final int timeoutSec;

    public CommandBuildRunner(String command, int timeoutSec) {
        this.command = command;
        this.timeoutSec = timeoutSec;
    }

    @Override
    public BuildResult build(Path project) throws IOException, InterruptedException {
        Instant started = Instant.now();
        ProcessBuilder builder = new ProcessBuilder("sh", "-c", command)
                .directory(project.toFile())
                .redirectErrorStream(true);
        // The build runs project code the model may have edited: no agent credentials.
        ChildEnvironment.scrub(builder.environment());
        Process process = builder.start();
        process.getOutputStream().close();

        ByteArrayOutputStream log = new ByteArrayOutputStream();
        Thread reader = Thread.ofVirtual().start(() -> copy(process.getInputStream(), log));
        boolean finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
        reader.join(Duration.ofSeconds(10));
        String output = log.toString(StandardCharsets.UTF_8);
        Duration took = Duration.between(started, Instant.now());

        BuildResult parsed = BuildOutputParser.parse(output, finished ? process.exitValue() : -1, project, took);
        return finished ? parsed
                : new BuildResult(parsed.phase(), parsed.errors(), parsed.excerpt(), took, true);
    }

    private static void copy(InputStream in, ByteArrayOutputStream out) {
        try (in) {
            in.transferTo(out);
        } catch (IOException ignored) {
            // the process was stopped; keep what we have
        }
    }
}
