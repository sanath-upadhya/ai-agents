package upgrader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.build.CommandBuildRunner;
import upgrader.git.Git;
import upgrader.llm.OllamaClient;
import upgrader.pom.Coordinates;
import upgrader.report.UpgradeOutcome;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The whole agent on the real sample project: a real Maven build of real code that breaks
 * when Guava goes from 17.0 to 33.8.0-jre. Only the model is fake, a tiny web server that
 * answers like Ollama with the fix a good model would give. It checks the parts a fake
 * build can't: that the log parser reads real Maven output, that the edits land in the
 * right files, and that the fixed project really builds.
 *
 * It needs mvn on your PATH and, the first time, the internet (to download Guava 33.8.0).
 * Skip it with -Dsample.run=false.
 */
class SampleProjectEndToEndTest {

    @TempDir
    Path tmp;
    static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void upgradesGuavaInTheSampleProject() throws Exception {
        assumeTrue(!"false".equals(System.getProperty("sample.run")), "turned off with -Dsample.run=false");
        assumeTrue(mavenIsInstalled(), "mvn isn't on the PATH");

        Path sample = tmp.resolve("sample-project");
        copy(Path.of("sample-project"), sample);
        List<String> prompts = new ArrayList<>();

        try (FakeServer ollama = new FakeServer(req -> {
            try {
                JsonNode body = JSON.readTree(req.body());
                String system = body.path("messages").get(0).path("content").asText();
                String user = body.path("messages").get(1).path("content").asText();
                prompts.add(user);
                String answer;
                if (system.contains("description of a pull request")) {
                    answer = "- `Objects.firstNonNull` and `Objects.toStringHelper` were removed in Guava 21; they now come from `MoreObjects`.";
                } else if (user.contains("failed while compiling the main code")) {
                    answer = fix("Guava 21 removed Objects.firstNonNull and Objects.toStringHelper; they live in MoreObjects now.",
                            List.of(
                                    edit("src/main/java/com/example/orders/Order.java", "import com.google.common.base.Objects;",
                                            "import com.google.common.base.MoreObjects;\nimport com.google.common.base.Objects;"),
                                    edit("src/main/java/com/example/orders/Order.java", "Objects.firstNonNull(desk,",
                                            "MoreObjects.firstNonNull(desk,"),
                                    edit("src/main/java/com/example/orders/Order.java", "return Objects.toStringHelper(this)",
                                            "return MoreObjects.toStringHelper(this)")));
                } else if (user.contains("failed while compiling the tests")) {
                    answer = fix("The test uses the removed Objects.firstNonNull too.", List.of(
                            edit("src/test/java/com/example/orders/OrderBookTest.java", "import com.google.common.base.Objects;",
                                    "import com.google.common.base.MoreObjects;"),
                            edit("src/test/java/com/example/orders/OrderBookTest.java", "Objects.firstNonNull(System",
                                    "MoreObjects.firstNonNull(System")));
                } else {
                    answer = "{\"diagnosis\":\"unexpected\",\"edits\":[],\"give_up\":\"the test didn't expect this prompt\"}";
                }
                ObjectNode reply = JSON.createObjectNode();
                reply.putObject("message").put("role", "assistant").put("content", answer).put("thinking", "reading the errors");
                reply.put("done", true);
                return FakeServer.Response.ok(JSON.writeValueAsString(reply));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        })) {
            Settings settings = Settings.from(Map.of("OLLAMA_URL", ollama.url(), "UPGRADE_MODEL", "fake-model"));
            UpgradeOutcome o = new UpgradeAgent(settings, new OllamaClient(settings),
                    new CommandBuildRunner(settings.buildCommand(), settings.buildTimeoutSec()), System.out::println)
                    .run(new UpgradeRequest(sample, new Coordinates("com.google.guava", "guava"), "33.8.0-jre",
                            tmp.resolve("run"), "none", false, null));

            assertEquals(UpgradeOutcome.Status.PASSED, o.status(), o.message());
            assertEquals(2, o.rounds().size(), "main code in round 1, then the test in round 2");
            assertTrue(prompts.get(0).contains("symbol:   method firstNonNull"), "the model saw the real compiler error");
            assertTrue(prompts.get(0).contains("### src/main/java/com/example/orders/Order.java"), "and the file it points at");
            assertTrue(prompts.get(0).contains(" 20|         this.desk = Objects.firstNonNull(desk, \"UNASSIGNED\");"),
                    "with line numbers");

            String report = Files.readString(o.runDir().resolve("report.md"));
            assertTrue(report.contains("builds and tests pass after 2 fix rounds"), report);
            assertTrue(report.contains("OrderBookTest.java is a test and was changed"), "test edits are flagged");

            // The patch applies to a fresh copy of the sample.
            Path fresh = tmp.resolve("fresh");
            copy(Path.of("sample-project"), fresh);
            Git.must(fresh, "init", "--quiet");
            Git.Result applied = Git.run(fresh, "apply", o.runDir().resolve("upgrade.patch").toString());
            assertTrue(applied.ok(), applied.output());
            assertTrue(Files.readString(fresh.resolve("src/main/java/com/example/orders/Order.java"))
                    .contains("MoreObjects.toStringHelper(this)"));
        }
    }

    static ObjectNode edit(String file, String find, String replace) {
        return JSON.createObjectNode().put("file", file).put("find", find).put("replace", replace).put("why", "moved to MoreObjects");
    }

    static String fix(String diagnosis, List<ObjectNode> edits) throws IOException {
        ObjectNode plan = JSON.createObjectNode().put("diagnosis", diagnosis);
        ArrayNode list = plan.putArray("edits");
        edits.forEach(list::add);
        return JSON.writeValueAsString(plan);
    }

    static boolean mavenIsInstalled() {
        try {
            Process p = new ProcessBuilder("sh", "-c", "command -v mvn").start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path f : files.filter(p -> !from.relativize(p).toString().startsWith("target")).toList()) {
                Path dest = to.resolve(from.relativize(f).toString());
                if (Files.isDirectory(f)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(f, dest);
                }
            }
        }
    }
}
