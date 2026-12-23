package testwriter.agent;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import testwriter.llm.AssistantTurn;
import testwriter.llm.ChatMessage;
import testwriter.llm.ChatModel;
import testwriter.llm.ToolCall;
import testwriter.llm.ToolSpec;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** A pretend model that gives the replies it's told to, in order, and remembers what it was sent. */
final class ScriptedModel implements ChatModel {

    final List<List<ChatMessage>> received = new ArrayList<>();
    private final Deque<AssistantTurn> replies = new ArrayDeque<>();

    ScriptedModel then(AssistantTurn reply) {
        replies.add(reply);
        return this;
    }

    ScriptedModel then(ToolCall... calls) {
        return then(AssistantTurn.calls(calls));
    }

    @Override
    public AssistantTurn chat(List<ChatMessage> messages, List<ToolSpec> tools) throws IOException {
        received.add(List.copyOf(messages));
        if (replies.isEmpty()) {
            throw new IOException("the script ran out");
        }
        return replies.poll();
    }

    /** The text of the last tool result the model was sent before its n-th reply (1-based). */
    String lastToolResultBefore(int reply) {
        List<ChatMessage> msgs = received.get(reply - 1);
        for (int i = msgs.size() - 1; i >= 0; i--) {
            if (msgs.get(i).role().equals("tool")) {
                return msgs.get(i).content();
            }
        }
        return "";
    }

    static ToolCall call(String name, String... keyValues) {
        ObjectNode args = JsonNodeFactory.instance.objectNode();
        for (int i = 0; i < keyValues.length; i += 2) {
            args.put(keyValues[i], keyValues[i + 1]);
        }
        return new ToolCall(name, args);
    }

    static ToolCall write(String content) {
        return call("write_test_file", "content", content);
    }

    static ToolCall runTests() {
        return call("run_tests");
    }

    static ToolCall finish() {
        return call("finish", "summary", "Covers the main paths.");
    }
}
