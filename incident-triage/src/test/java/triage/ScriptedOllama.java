package triage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * A fake Ollama that answers /api/chat with a fixed script of replies, one per call, and
 * records what it was sent. Lets the tests drive the whole agent loop without a model.
 */
class ScriptedOllama implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final Deque<String> replies = new ArrayDeque<>();
    final FakeServer server;

    ScriptedOllama(List<String> script) throws Exception {
        replies.addAll(script);
        server = new FakeServer(req -> {
            String next = replies.isEmpty() ? text("I have nothing more to say.") : replies.poll();
            return FakeServer.Response.ok(next);
        });
    }

    String url() {
        return server.url();
    }

    /** The JSON body of the n-th request (0-based). */
    JsonNode request(int n) throws Exception {
        return JSON.readTree(server.requests.get(n).body());
    }

    int calls() {
        return server.requests.size();
    }

    /** A reply where the model calls one tool. */
    static String tool(String name, String argsJson) {
        return tool(name, argsJson, "Let me look at " + name + ".", 1200);
    }

    static String tool(String name, String argsJson, String thinking, int promptTokens) {
        return """
                {"model":"test","message":{"role":"assistant","content":"","thinking":%s,
                 "tool_calls":[{"function":{"index":0,"name":"%s","arguments":%s}}]},
                 "done":true,"done_reason":"stop","prompt_eval_count":%d}
                """.formatted(quote(thinking), name, argsJson, promptTokens);
    }

    /** A reply where the model just writes text. */
    static String text(String content) {
        return """
                {"model":"test","message":{"role":"assistant","content":%s},"done":true,"done_reason":"stop","prompt_eval_count":900}
                """.formatted(quote(content));
    }

    static String quote(String s) {
        try {
            return JSON.writeValueAsString(s);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        server.close();
    }
}
