package qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qa.search.Tokens;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The whole agent against a fake Ollama: index a small repo, ask a question, let the "model"
 * call tools, and check the printed answer and every request sent. No real model needed.
 */
class EndToEndTest {

    private static final String SHA = "89abcdef0123456789abcdef0123456789abcdef";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path repo;
    @TempDir
    Path indexDir;

    @BeforeEach
    void makeRepo() throws Exception {
        FileScannerTest.write(repo, "src/main/java/app/Login.java", """
                class Login {
                    void handle(String token) {
                        if (!TokenValidator.validateToken(token)) throw new IllegalStateException();
                    }
                }
                """);
        FileScannerTest.write(repo, "src/main/java/app/TokenValidator.java", """
                class TokenValidator {

                    static boolean validateToken(String token) {
                        // Expired or revoked tokens are refused.
                        if (token == null || token.isBlank()) return false;
                        return !Revocations.contains(token)
                                && Clock.now() < expiryOf(token);
                    }
                }
                """);
        FileScannerTest.write(repo, "README.md", "# Demo\nA login demo.\n");
        FileScannerTest.write(repo, ".git/config", "[remote \"origin\"]\n\turl = https://github.com/sanath-upadhya/demo.git\n");
        FileScannerTest.write(repo, ".git/HEAD", "ref: refs/heads/main\n");
        FileScannerTest.write(repo, ".git/refs/heads/main", SHA + "\n");
    }

    // ---------------------------------------------------------------- fake Ollama

    /** Embeddings: a 32-number bag of words, so texts sharing words end up close. */
    static String embedReply(String body) throws Exception {
        ObjectNode reply = JSON.createObjectNode();
        ArrayNode all = reply.putArray("embeddings");
        for (JsonNode input : JSON.readTree(body).path("input")) {
            double[] v = new double[32];
            for (String t : Tokens.of(input.asText())) {
                v[Math.floorMod(t.hashCode(), 32)] += 1;
            }
            ArrayNode arr = all.addArray();
            for (double d : v) {
                arr.add(d);
            }
        }
        return JSON.writeValueAsString(reply);
    }

    static String toolCall(String name, String argsJson) throws Exception {
        ObjectNode msg = JSON.createObjectNode().put("role", "assistant").put("content", "");
        msg.putArray("tool_calls").addObject().putObject("function").put("name", name).set("arguments", JSON.readTree(argsJson));
        return JSON.writeValueAsString(JSON.createObjectNode().put("done", true).set("message", msg));
    }

    static String answer(String text) throws Exception {
        ObjectNode msg = JSON.createObjectNode().put("role", "assistant").put("content", text);
        return JSON.writeValueAsString(JSON.createObjectNode().put("done", true).set("message", msg));
    }

    private FakeServer ollama(Function<String, String> chat) throws Exception {
        return new FakeServer(req -> {
            try {
                if (req.pathAndQuery().equals("/api/embed")) {
                    return FakeServer.Response.ok(embedReply(req.body()));
                }
                if (req.pathAndQuery().equals("/api/chat")) {
                    String reply = chat.apply(req.body());
                    return reply.startsWith("ERROR ") ? new FakeServer.Response(400, reply.substring(6)) : FakeServer.Response.ok(reply);
                }
                return new FakeServer.Response(404, "{\"error\":\"no such endpoint\"}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    record Run(int exit, String out, String err) {
    }

    private Run run(FakeServer server, Map<String, String> extraEnv, String... args) {
        Map<String, String> env = new HashMap<>(Map.of(
                "OLLAMA_URL", server == null ? "http://127.0.0.1:9" : server.url(),
                "QA_INDEX_DIR", indexDir.toString()));
        env.putAll(extraEnv);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = CodebaseQaAgent.run(args, Settings.from(env), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private static List<JsonNode> bodies(FakeServer server, String path) {
        return server.requests.stream().filter(r -> r.pathAndQuery().equals(path)).map(r -> {
            try {
                return JSON.readTree(r.body());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).toList();
    }

    private List<String> repoFiles() throws Exception {
        try (Stream<Path> s = Files.walk(repo)) {
            return s.map(p -> repo.relativize(p).toString()).sorted().toList();
        }
    }

    // ---------------------------------------------------------------- tests

    @Test
    void answersWithToolsAndChecksEveryReference() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<String> before = repoFiles();
        try (FakeServer server = ollama(body -> {
            try {
                return switch (calls.incrementAndGet()) {
                    case 1 -> toolCall("find_text", "{\"text\":\"validateToken\"}");
                    case 2 -> toolCall("read_file", "{\"path\":\"TokenValidator.java\",\"start_line\":1,\"end_line\":9}");
                    default -> answer("""
                            Tokens are checked in `TokenValidator.validateToken`, which refuses blank, revoked and expired tokens.

                            - `TokenValidator.java:3-8`: the checks
                            - `src/main/java/app/Login.java:3`: where login calls it
                            - `src/main/java/app/Session.java:1`: session setup""");
                };
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        })) {
            Run r = run(server, Map.of(), "ask", repo.toString(), "Where", "are", "login", "tokens", "validated?");

            assertEquals(0, r.exit(), r.err());
            assertTrue(r.err().contains("step 1: find_text(\"validateToken\")"), r.err());
            assertTrue(r.err().contains("step 2: read_file(TokenValidator.java:1-9)"), r.err());
            assertTrue(r.out().contains("- `src/main/java/app/TokenValidator.java:3-8`: the checks"), r.out());
            assertTrue(r.out().contains("`src/main/java/app/Session.java:1` (not found)"), r.out());
            assertTrue(r.out().contains("Sources (checked: the files and lines exist)\n"
                    + "- src/main/java/app/TokenValidator.java:3-8  TokenValidator\n"
                    + "  https://github.com/sanath-upadhya/demo/blob/" + SHA + "/src/main/java/app/TokenValidator.java#L3-L8\n"
                    + "- src/main/java/app/Login.java:3  Login\n"
                    + "  https://github.com/sanath-upadhya/demo/blob/" + SHA + "/src/main/java/app/Login.java#L3\n"), r.out());
            assertTrue(r.out().contains("Couldn't verify (check these by hand)\n"
                    + "- src/main/java/app/Session.java:1: no indexed file matches this path"), r.out());

            List<JsonNode> chats = bodies(server, "/api/chat");
            assertEquals(3, chats.size());
            JsonNode first = chats.get(0);
            assertEquals(4, first.path("tools").size());
            assertEquals(32768, first.path("options").path("num_ctx").asInt());
            assertFalse(first.path("stream").asBoolean());
            String firstUser = first.path("messages").get(1).path("content").asText();
            assertTrue(firstUser.startsWith("Question: Where are login tokens validated?"), firstUser);
            assertTrue(firstUser.contains("Search results for the question"), firstUser);

            JsonNode second = chats.get(1).path("messages");
            JsonNode toolMsg = second.get(second.size() - 1);
            assertEquals("tool", toolMsg.path("role").asText());
            assertEquals("find_text", toolMsg.path("tool_name").asText());
            assertTrue(toolMsg.path("content").asText().contains("src/main/java/app/Login.java:3:"));
            assertEquals("assistant", second.get(second.size() - 2).path("role").asText());

            List<JsonNode> embeds = bodies(server, "/api/embed");
            assertTrue(embeds.get(0).path("input").get(0).asText().startsWith("search_document: File: "));
            assertTrue(embeds.get(embeds.size() - 1).path("input").get(0).asText().startsWith("search_query: Where are"));
            assertEquals("nomic-embed-text", embeds.get(0).path("model").asText());
        }
        assertEquals(before, repoFiles(), "the agent never writes into the folder it reads");
    }

    @Test
    void answersFromTheFirstSearchWhenTheModelCantCallTools() throws Exception {
        try (FakeServer server = ollama(body -> {
            try {
                if (JSON.readTree(body).has("tools")) {
                    return "ERROR {\"error\":\"registry.ollama.ai/library/tiny:latest does not support tools\"}";
                }
                return answer("It's in `src/main/java/app/TokenValidator.java:3-8`.");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        })) {
            Run r = run(server, Map.of(), "ask", repo.toString(), "token validation", "--model", "tiny");
            assertEquals(0, r.exit(), r.err());
            assertTrue(r.err().contains("can't call tools"), r.err());
            assertTrue(r.out().startsWith("It's in `src/main/java/app/TokenValidator.java:3-8`."), r.out());
            List<JsonNode> chats = bodies(server, "/api/chat");
            assertEquals("tiny", chats.get(0).path("model").asText());
            assertTrue(chats.get(1).path("messages").get(0).path("content").asText().contains("You can't call tools here"));
        }
    }

    @Test
    void makesTheModelAnswerWhenItRunsOutOfSteps() throws Exception {
        try (FakeServer server = ollama(body -> {
            try {
                return JSON.readTree(body).has("tools")
                        ? toolCall("search_code", "{\"query\":\"token\"}")
                        : answer("Best guess: `README.md:1-2`.");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        })) {
            Run r = run(server, Map.of("QA_MAX_STEPS", "2"), "ask", repo.toString(), "tokens?");
            assertEquals(0, r.exit(), r.err());
            List<JsonNode> chats = bodies(server, "/api/chat");
            assertEquals(3, chats.size());
            JsonNode last = chats.get(2);
            assertFalse(last.has("tools"));
            JsonNode msgs = last.path("messages");
            assertTrue(msgs.get(msgs.size() - 1).path("content").asText().startsWith("You've used all your tool calls"));
            assertTrue(r.out().contains("- README.md:1-2  Demo"), r.out());
        }
    }

    @Test
    void explainsAMissingEmbeddingModel() throws Exception {
        try (FakeServer server = new FakeServer(req ->
                new FakeServer.Response(404, "{\"error\":\"model \\\"nomic-embed-text\\\" not found, try pulling it first\"}"))) {
            Run r = run(server, Map.of(), "index", repo.toString());
            assertEquals(1, r.exit());
            assertTrue(r.err().contains("ollama pull nomic-embed-text"), r.err());
            assertTrue(r.err().contains("QA_EMBED_MODEL"), r.err());
        }
    }

    @Test
    void explainsWhenOllamaIsNotRunning() {
        Run r = run(null, Map.of(), "index", repo.toString());
        assertEquals(1, r.exit());
        assertTrue(r.err().contains("Is the Ollama app running?"), r.err());
    }

    @Test
    void keywordOnlySearchNeedsNoModelAtAll() {
        Run r = run(null, Map.of("QA_EMBED_MODEL", "none"), "search", repo.toString(), "validate", "token");
        assertEquals(0, r.exit(), r.err());
        assertTrue(r.out().startsWith("src/main/java/app/TokenValidator.java:1-9  TokenValidator  [keywords]"), r.out());
        assertTrue(r.err().contains("(keywords only)"));
    }

    @Test
    void printsUsageForBadCommands() {
        assertEquals(2, run(null, Map.of(), "ask").exit());
        assertEquals(2, run(null, Map.of("QA_EMBED_MODEL", "none"), "dance", repo.toString()).exit());
    }
}
