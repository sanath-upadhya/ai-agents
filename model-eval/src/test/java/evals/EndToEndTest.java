package evals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import evals.cases.BenchmarkCase;
import evals.cases.CaseLoader;
import evals.cases.PlantedIssue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the whole harness against a fake Ollama with two scripted "models", so every number in
 * the report can be checked by hand:
 * <ul>
 *   <li>good-model catches every planted problem except two, and raises one false alarm on a clean PR</li>
 *   <li>noisy-model only finds the security problems, describes them vaguely, adds a false alarm
 *       to every PR, and gives an unreadable answer on one PR</li>
 *   <li>absent-model isn't installed, so it's skipped</li>
 * </ul>
 */
class EndToEndTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> GOOD_MISSES = Set.of("boxed-compare", "off-by-one");

    @Test
    void scoresTwoModelsAndWritesTheReport(@TempDir Path out) throws Exception {
        Map<String, BenchmarkCase> byTitle = CaseLoader.loadAll(Path.of("cases")).stream()
                .collect(Collectors.toMap(BenchmarkCase::title, Function.identity()));

        try (FakeServer ollama = new FakeServer(req -> fakeOllama(req, byTitle))) {
            Path report = EvalHarness.run(new String[]{
                    "--models", "good-model:7b,noisy-model:3b,absent-model",
                    "--runs", "2", "--out", out.toString(), "--seed", "1"},
                    Map.of("OLLAMA_URL", ollama.url()));

            // Only Ollama's own endpoints were called: nothing went anywhere else.
            assertTrue(ollama.requests.stream().allMatch(r ->
                    r.pathAndQuery().equals("/api/tags") || r.pathAndQuery().equals("/api/chat")));
            assertEquals(2, ollama.requests.stream().filter(r -> r.body().contains("\"keep_alive\":0")).count(),
                    "each model is unloaded when it's done");

            String md = Files.readString(report);
            Files.createDirectories(Path.of("target"));
            Files.writeString(Path.of("target", "sample-report.md"), md); // for the README

            // good-model: 10 of 12 problems per run, 2 runs. 2 false alarms (one per run, on a clean PR).
            assertTrue(md.contains("| `good-model:7b` | 83% (20/24) | 83% (20/24) |"), md);
            // noisy-model: 4 security problems per run, none named; 12 readable reviews per run with 1 false alarm each.
            assertTrue(md.contains("| `noisy-model:3b` | 33% (8/24) | 0% (0/24) |"), md);
            assertTrue(md.indexOf("`good-model:7b`") < md.indexOf("`noisy-model:3b`"), "ranked by F1");
            assertTrue(md.contains("| boxed-compare | boxed-long-compare | logic | high | 0/2 | 0/2 |"), md);
            assertTrue(md.contains("| security | 100% (8/8) | 100% (8/8) |"), md);
            assertTrue(md.contains("`absent-model`: not installed"), md);
            assertTrue(md.contains("`noisy-model:3b` on csv-reader-leak (run 1): the answer wasn't readable JSON"), md);

            JsonNode results = JSON.readTree(out.resolve("results.json").toFile());
            JsonNode good = results.path("models").get(0);
            assertEquals("good-model:7b", good.path("model").asText());
            assertEquals(20.0 / 24, good.path("recall").asDouble(), 1e-9);
            assertEquals(20.0 / 22, good.path("precision").asDouble(), 1e-9);
            assertEquals(0.5, good.path("falseAlarmsPerCleanReview").asDouble(), 1e-9);
            assertEquals(50.0, good.path("medianTokensPerSecond").asDouble(), 1e-9);
            JsonNode noisy = results.path("models").get(1);
            assertEquals(24, noisy.path("falseAlarms").asInt());
            assertEquals(2, noisy.path("failedReviews").asInt());
            assertEquals(1.0, noisy.path("falseAlarmsPerCleanReview").asDouble(), 1e-9);

            try (Stream<Path> answers = Files.walk(out.resolve("answers"))) {
                assertEquals(13 * 2 * 2, answers.filter(Files::isRegularFile).count());
            }
            JsonNode one = JSON.readTree(out.resolve("answers/good-model_7b/price-cache-race-run1.json").toFile());
            assertEquals("unsafe-map", one.path("score").path("matches").get(0).path("issueId").asText());
            assertTrue(one.path("thinking").asText().contains("looked at"));
        }
    }

    private static FakeServer.Response fakeOllama(FakeServer.Request req, Map<String, BenchmarkCase> byTitle) {
        try {
            if (req.pathAndQuery().equals("/api/tags")) {
                return FakeServer.Response.ok("{\"models\": [{\"name\": \"good-model:7b\"}, {\"name\": \"noisy-model:3b\"}]}");
            }
            JsonNode body = JSON.readTree(req.body());
            if (body.path("messages").isEmpty()) {
                return FakeServer.Response.ok("{\"done\": true, \"done_reason\": \"load\"}");
            }
            String user = body.path("messages").get(1).path("content").asText();
            String title = user.lines().filter(l -> l.startsWith("Title: ")).findFirst().orElseThrow().substring(7);
            BenchmarkCase c = byTitle.get(title);
            boolean good = body.path("model").asText().startsWith("good");

            String content;
            if (!good && c.id().equals("csv-reader-leak")) {
                content = "Sorry, I can't review this.";
            } else {
                ObjectNode review = JSON.createObjectNode().put("summary", "A change.");
                ArrayNode findings = review.putArray("findings");
                for (PlantedIssue i : c.expected()) {
                    if (good && !GOOD_MISSES.contains(i.id())) {
                        findings.add(finding(i.file(), i.startLine(), i.keywords().get(0) + " problem"));
                    } else if (!good && i.category().equals("security")) {
                        findings.add(finding(i.file(), i.startLine(), "Looks risky"));
                    }
                }
                if (good && c.id().equals("clean-notional-format")) {
                    findings.add(finding("web/src/format/notional.ts", 6, "Cache grows without bound"));
                } else if (!good) {
                    findings.add(finding(c.files().get(0).filename(), 1, "Missing tests"));
                }
                content = JSON.writeValueAsString(review);
            }
            ObjectNode answer = JSON.createObjectNode();
            answer.putObject("message").put("role", "assistant").put("content", content)
                    .put("thinking", "I looked at the diff.");
            answer.put("prompt_eval_count", 1500).put("eval_count", good ? 400 : 200)
                    .put("eval_duration", good ? 8_000_000_000L : 2_000_000_000L)
                    .put("load_duration", 0).put("done", true);
            return FakeServer.Response.ok(JSON.writeValueAsString(answer));
        } catch (Exception e) {
            return new FakeServer.Response(500, "{\"error\": \"" + e + "\"}");
        }
    }

    private static ObjectNode finding(String file, int line, String title) {
        return JSON.createObjectNode().put("kind", "bug").put("severity", "high").put("file", file)
                .put("line", line).put("title", title).put("detail", "");
    }

    @Test
    void helpPrintsUsageAndRunsNothing() throws Exception {
        assertNull(EvalHarness.run(new String[]{"--help"}, Map.of()));
    }

    @Test
    void unknownCaseIsAClearError() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> EvalHarness.run(new String[]{"--case", "no-such-case"}, Map.of("OLLAMA_URL", "http://127.0.0.1:1")));
        assertTrue(e.getMessage().contains("no-such-case"));
    }

}
