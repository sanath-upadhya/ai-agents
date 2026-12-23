package upgrader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.build.BuildError;
import upgrader.build.BuildOutputParser;
import upgrader.build.BuildResult;
import upgrader.build.Phase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BuildOutputParserTest {

    @TempDir
    Path project;

    static String log(String name, Path project) throws IOException {
        try (InputStream in = BuildOutputParserTest.class.getResourceAsStream("/logs/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("{{PROJECT}}", project.toString());
        }
    }

    private void sampleSources() throws IOException {
        for (String f : List.of("src/main/java/com/example/orders/Order.java",
                "src/test/java/com/example/orders/OrderBookTest.java")) {
            Files.createDirectories(project.resolve(f).getParent());
            Files.writeString(project.resolve(f), "class X {}");
        }
    }

    @Test
    void readsCompileErrorsOnceEachWithTheirDetails() throws IOException {
        BuildResult r = BuildOutputParser.parse(log("compile-error.log", project), 1, project, Duration.ZERO);

        assertEquals(Phase.COMPILE, r.phase());
        assertEquals(2, r.errors().size(), "Maven prints each error twice; keep one");
        BuildError first = r.errors().get(0);
        assertEquals("src/main/java/com/example/orders/Order.java", first.file(), "paths are relative to the project");
        assertEquals(20, first.line());
        assertTrue(first.message().contains("firstNonNull"), first.message());
        assertTrue(first.message().contains("location: class com.google.common.base.Objects"), first.message());
        assertFalse(r.excerpt().contains("Re-run Maven"), "Maven's boilerplate is dropped");
        assertTrue(r.excerpt().startsWith("[ERROR] src/main/java/com/example/orders/Order.java:[20,28]"),
                "paths in the log are made relative too:\n" + r.excerpt());
        assertEquals("failed while compiling the main code (2 errors)", r.oneLine());
    }

    @Test
    void readsFailingTestsAndKeepsOnlyOurStackFrames() throws IOException {
        sampleSources();
        BuildResult r = BuildOutputParser.parse(log("test-failure.log", project), 1, project, Duration.ZERO);

        assertEquals(Phase.TESTS, r.phase());
        assertEquals(2, r.errors().size());
        assertTrue(r.errors().stream().allMatch(e ->
                "src/test/java/com/example/orders/OrderBookTest.java".equals(e.file())), r.errors().toString());
        assertTrue(r.excerpt().contains("Order.java:20)   <- src/main/java/com/example/orders/Order.java"),
                "frames in our own code point at the file:\n" + r.excerpt());
        assertFalse(r.excerpt().contains("java.base/java.lang.reflect"), "JDK frames are dropped");
    }

    @Test
    void spotsAVersionMavenCantDownload() throws IOException {
        BuildResult r = BuildOutputParser.parse(log("missing-version.log", project), 1, project, Duration.ZERO);
        assertEquals(Phase.RESOLVE, r.phase());
        assertFalse(r.errors().isEmpty(), "unpinned errors are still listed");
    }

    @Test
    void aZeroExitIsAPass() {
        BuildResult r = BuildOutputParser.parse("[WARNING] something\n", 0, project, Duration.ZERO);
        assertTrue(r.passed());
        assertTrue(r.errors().isEmpty());
    }

    @Test
    void laterPhasesCountAsProgressEvenWithMoreErrors() {
        BuildResult compile = new BuildResult(Phase.COMPILE, List.of(new BuildError("a", 1, "x")), "", Duration.ZERO, false);
        BuildResult tests = new BuildResult(Phase.TEST_COMPILE, List.of(new BuildError("a", 1, "x"),
                new BuildError("b", 2, "y")), "", Duration.ZERO, false);
        BuildResult fewer = new BuildResult(Phase.TEST_COMPILE, List.of(new BuildError("b", 2, "y")), "", Duration.ZERO, false);
        assertTrue(tests.betterThan(compile));
        assertTrue(fewer.betterThan(tests));
        assertFalse(compile.betterThan(fewer));
    }
}
