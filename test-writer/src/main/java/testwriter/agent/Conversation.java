package testwriter.agent;

import testwriter.llm.ChatMessage;
import testwriter.llm.ToolCall;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the conversation inside the model's context.
 *
 * Every version of the test file and every test run stays in the conversation, so it grows
 * with each round. While it fits comfortably, it's sent unchanged: Ollama can then reuse
 * its work on everything it has already read. Once it passes half the context, older copies
 * of the test file and older run results are shortened to one line. Only the latest
 * version and the latest run matter for the next step.
 */
final class Conversation {

    static final String OLD_VERSION = "(an earlier version of the test file, left out to save space; the latest version is further down)";

    private Conversation() {
    }

    /** About 3.5 characters per token for code and English; close enough for a budget. */
    static int estimateTokens(List<ChatMessage> messages) {
        long chars = 0;
        for (ChatMessage m : messages) {
            chars += m.content().length();
            for (ToolCall c : m.toolCalls()) {
                chars += c.arguments().toString().length();
            }
        }
        return (int) (chars / 3.5);
    }

    static List<ChatMessage> forModel(List<ChatMessage> messages, int contextTokens) {
        if (estimateTokens(messages) <= contextTokens / 2) {
            return messages;
        }
        int lastWrite = -1;
        int lastRun = -1;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage m = messages.get(i);
            if (m.toolCalls().stream().anyMatch(c -> c.name().equals("write_test_file"))) {
                lastWrite = i;
            }
            if ("run_tests".equals(m.toolName())) {
                lastRun = i;
            }
        }
        List<ChatMessage> out = new ArrayList<>(messages.size());
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage m = messages.get(i);
            if (i < lastWrite && m.toolCalls().stream().anyMatch(c -> c.name().equals("write_test_file"))) {
                List<ToolCall> calls = m.toolCalls().stream()
                        .map(c -> c.name().equals("write_test_file") ? c.withArg("content", OLD_VERSION) : c)
                        .toList();
                out.add(ChatMessage.assistant(m.content(), calls));
            } else if (i < lastRun && "run_tests".equals(m.toolName())) {
                out.add(ChatMessage.tool(m.toolName(), m.content().strip().split("\\R", 2)[0] + " (details left out to save space)"));
            } else {
                out.add(m);
            }
        }
        return out;
    }
}
