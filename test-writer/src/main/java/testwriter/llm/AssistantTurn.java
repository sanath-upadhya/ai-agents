package testwriter.llm;

import java.util.List;

/**
 * One reply from the model.
 *
 * @param content   any text it wrote
 * @param thinking  the reasoning it did first, or "" if none
 * @param toolCalls the tools it asked to call, in order (empty if it only wrote text)
 * @param promptTokens tokens Ollama reported for the prompt (0 when unreported)
 * @param completionTokens tokens Ollama reported for the reply (0 when unreported)
 */
public record AssistantTurn(String content, String thinking, List<ToolCall> toolCalls,
                            long promptTokens, long completionTokens) {

    public AssistantTurn {
        content = content == null ? "" : content;
        thinking = thinking == null ? "" : thinking;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public AssistantTurn(String content, String thinking, List<ToolCall> toolCalls) {
        this(content, thinking, toolCalls, 0, 0);
    }

    /** Real token usage when the model reported it; 0 means unreported, not free. */
    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    public static AssistantTurn calls(ToolCall... calls) {
        return new AssistantTurn("", "", List.of(calls));
    }

    public static AssistantTurn text(String text) {
        return new AssistantTurn(text, "", List.of());
    }
}
