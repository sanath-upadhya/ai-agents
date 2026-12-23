package testwriter.llm;

import java.util.List;

/**
 * One message in the conversation with the model.
 *
 * @param role      "system", "user", "assistant" or "tool"
 * @param content   the text
 * @param toolCalls for an assistant message: the tools it asked to call (empty otherwise)
 * @param toolName  for a tool message: which tool this is the result of (null otherwise)
 */
public record ChatMessage(String role, String content, List<ToolCall> toolCalls, String toolName) {

    public ChatMessage {
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ChatMessage system(String text) {
        return new ChatMessage("system", text, List.of(), null);
    }

    public static ChatMessage user(String text) {
        return new ChatMessage("user", text, List.of(), null);
    }

    public static ChatMessage assistant(String text, List<ToolCall> calls) {
        return new ChatMessage("assistant", text, calls, null);
    }

    public static ChatMessage tool(String name, String result) {
        return new ChatMessage("tool", result, List.of(), name);
    }
}
