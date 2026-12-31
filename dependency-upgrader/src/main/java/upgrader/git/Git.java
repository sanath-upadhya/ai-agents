package upgrader.git;

import upgrader.build.ChildEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs git commands and returns their output. */
public final class Git {

    private Git() {
    }

    public record Result(int exitCode, String output) {
        public boolean ok() {
            return exitCode == 0;
        }
    }

    public static Result run(Path dir, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(dir.toFile())
                .redirectErrorStream(true);
        ChildEnvironment.scrub(builder.environment());
        Process p = builder.start();
        p.getOutputStream().close();
        byte[] out = p.getInputStream().readAllBytes();
        if (!p.waitFor(5, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            throw new IOException("git " + String.join(" ", args) + " took too long");
        }
        return new Result(p.exitValue(), new String(out, StandardCharsets.UTF_8).stripTrailing());
    }

    /** Like {@link #run}, but throws with git's message when it fails. */
    public static String must(Path dir, String... args) throws IOException, InterruptedException {
        Result r = run(dir, args);
        if (!r.ok()) {
            throw new IOException("git " + String.join(" ", args) + " failed: " + r.output());
        }
        return r.output();
    }
}
