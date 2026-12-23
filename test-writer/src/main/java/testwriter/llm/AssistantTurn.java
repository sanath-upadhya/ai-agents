package testwriter.llm;

import java.util.List;

/**
 * One reply from the model.
 *
 * @param content   any text it wrote
 * @param thinking  the reasoning it did first, or "" if none
 * @param toolCalls the tools it asked to call, in order (empty if it only wrote text)
 */
public record AssistantTurn(String content, String thinking, List<ToolCall> toolCalls) {

    public AssistantTurn {
        content = content == null ? "" : content;
        thinking = thinking == null ? "" : thinking;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static AssistantTurn calls(ToolCall... calls) {
        return new AssistantTurn("", "", List.of(calls));
    }

    public static AssistantTurn text(String text) {
        return new AssistantTurn(text, "", List.of());
    }
}
