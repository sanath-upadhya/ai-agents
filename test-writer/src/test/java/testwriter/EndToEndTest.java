package testwriter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import testwriter.project.Sandbox;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The whole program on the sample project: a fake Ollama plays the model (answering in
 * Ollama's real tool-calling format), and real Maven compiles and runs the tests it writes,
 * with real JaCoCo coverage. Skipped if Maven isn't on the PATH.
 *
 * The fake model's script: read a file, write tests with one wrong expectation (its own
 * mistake) and one correct test that exposes the sample's deliberate bug, run them, then
 * report the bug, fix its own mistake, run again, and finish.
 */
class EndToEndTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path tmp;

    @BeforeAll
    static void needsMaven() {
        boolean found;
        try {
            Process p = new ProcessBuilder("mvn", "-v").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            found = p.waitFor() == 0;
        } catch (Exception e) {
            found = false;
        }
        assumeTrue(found, "Maven isn't on the PATH");
    }

    private static String resource(String name) throws Exception {
        try (InputStream in = EndToEndTest.class.getResourceAsStream("/scripted/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String toolCalls(String thinking, ObjectNode... calls) throws Exception {
        ObjectNode message = JSON.createObjectNode().put("role", "assistant").put("content", "").put("thinking", thinking);
        ArrayNode list = message.putArray("tool_calls");
        for (ObjectNode c : calls) {
            list.add(c);
        }
        ObjectNode answer = JSON.createObjectNode().put("model", "fake").put("done", true);
        answer.set("message", message);
        return JSON.writeValueAsString(answer);
    }

    private static ObjectNode call(String name, String... kv) {
        ObjectNode args = JSON.createObjectNode();
        for (int i = 0; i < kv.length; i += 2) {
            args.put(kv[i], kv[i + 1]);
        }
        ObjectNode fn = JSON.createObjectNode().put("name", name);
        fn.set("arguments", args);
        return (ObjectNode) JSON.createObjectNode().set("function", fn);
    }

    @Test
    void writesRunsFixesReportsTheBugAndApplies() throws Exception {
        String v1 = resource("v1.java.txt");
        String v2 = resource("v2.java.txt");
        List<String> script = List.of(
                toolCalls("The class uses LineItem; I'll check its rules first.",
                        call("read_file", "path", "src/main/java/com/example/shop/LineItem.java")),
                toolCalls("I'll cover subtotal, coupons, shipping and the total, with the 50.00 boundary.",
                        call("write_test_file", "content", v1)),
                toolCalls("", call("run_tests")),
                toolCalls("couponTakesItsPercentOff: 10% of 80.00 is 8.00, so 72.00. My mistake. "
                                + "freeShippingAtThreshold: the Javadoc says 'at or above' 50.00 ships free, but the class charged 5.99. "
                                + "That's the class, not my test.",
                        call("report_bug", "test_method", "freeShippingAtThreshold",
                                "reason", "The Javadoc says domestic orders at or above FREE_SHIPPING_THRESHOLD (50.00) ship free, but 50.00 was charged 5.99. The check looks like > where it should be >=."),
                        call("write_test_file", "content", v2)),
                toolCalls("", call("run_tests")),
                toolCalls("", call("finish", "summary",
                        "13 tests cover subtotal, coupons (minimum spend, 100% off), shipping on both sides of the free-shipping threshold, and the order total. One test is set aside: an order of exactly 50.00 should ship free but doesn't.")));

        try (FakeServer ollama = new FakeServer(request -> {
            try {
                JsonNode body = JSON.readTree(request.body());
                int replies = 0;
                for (JsonNode m : body.path("messages")) {
                    if (m.path("role").asText().equals("assistant")) {
                        replies++;
                    }
                }
                return replies < script.size() ? FakeServer.Response.ok(script.get(replies))
                        : new FakeServer.Response(500, "{\"error\":\"script ran out\"}");
            } catch (Exception e) {
                return new FakeServer.Response(500, "{\"error\":\"" + e.getMessage() + "\"}");
            }
        })) {
            Path project = tmp.resolve("shop");
            Sandbox.copyOf(Path.of("sample-project"), project);
            Path runs = tmp.resolve("runs");

            PrintStream realOut = System.out;
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            int exit;
            try (PrintStream both = new PrintStream(new TeeStream(realOut, captured), true, StandardCharsets.UTF_8)) {
                System.setOut(both);
                exit = TestWriter.run(new String[]{project.toString(), "com.example.shop.PriceCalculator", "--apply"},
                        Settings.defaults().withOllamaUrl(ollama.url()), runs);
            } finally {
                System.setOut(realOut);
            }
            String console = captured.toString(StandardCharsets.UTF_8);
            Files.createDirectories(Path.of("target"));
            Files.writeString(Path.of("target/sample-run.txt"), console.replace(tmp.toString(), "/tmp/demo"));

            assertEquals(0, exit, console);
            // What the model was told after the first run: both failures, with Maven's real messages, and coverage.
            JsonNode fourth = JSON.readTree(ollama.requests.get(3).body()).path("messages");
            String runResult = fourth.get(fourth.size() - 1).path("content").asText();
            Files.writeString(Path.of("target/sample-run-1.txt"), runResult);
            assertTrue(runResult.startsWith("Run 1 of 6: 2 of 9 tests failed:"), runResult);
            assertTrue(runResult.contains("expected: <70.00> but was: <72.00>"), runResult);
            assertTrue(runResult.contains("expected: <0.00> but was: <5.99>"), runResult);
            assertTrue(runResult.contains("Coverage of PriceCalculator: lines"), runResult);

            Path runDir;
            try (Stream<Path> dirs = Files.list(runs)) {
                runDir = dirs.findFirst().orElseThrow();
            }
            String report = Files.readString(runDir.resolve("report.md"));
            assertTrue(report.contains("**Result: passing, all 12 tests passed (1 set aside as suspected bugs)**"), report);
            assertTrue(report.contains("### Check these by hand: suspected bugs in PriceCalculator"), report);
            assertTrue(report.contains("Coverage of PriceCalculator: lines 100%"), report);
            assertTrue(Files.readString(runDir.resolve("transcript.md")).contains("That's the class, not my test."));

            Path applied = project.resolve("src/test/java/com/example/shop/PriceCalculatorGeneratedTest.java");
            String appliedTest = Files.readString(applied);
            assertTrue(appliedTest.contains("@org.junit.jupiter.api.Disabled(\"Suspected bug in PriceCalculator: The Javadoc says"));
            assertTrue(appliedTest.contains("void internationalPaysFlatFeeEvenOnBigOrders()"));
            assertEquals(Files.readString(Path.of("sample-project/src/main/java/com/example/shop/PriceCalculator.java")),
                    Files.readString(project.resolve("src/main/java/com/example/shop/PriceCalculator.java")),
                    "the class under test is unchanged");
        }
    }

    /** Writes to two streams at once, so the test shows the output and can also check it. */
    private static final class TeeStream extends java.io.OutputStream {
        private final java.io.OutputStream a;
        private final java.io.OutputStream b;

        TeeStream(java.io.OutputStream a, java.io.OutputStream b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public void write(int c) throws java.io.IOException {
            a.write(c);
            b.write(c);
        }

        @Override
        public void write(byte[] buf, int off, int len) throws java.io.IOException {
            a.write(buf, off, len);
            b.write(buf, off, len);
        }
    }
}
