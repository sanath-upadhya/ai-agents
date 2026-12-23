package upgrader.build;

import java.io.IOException;
import java.nio.file.Path;

/** Builds and tests a project. The real one runs Maven; tests use a fake for speed. */
public interface BuildRunner {

    BuildResult build(Path project) throws IOException, InterruptedException;
}
