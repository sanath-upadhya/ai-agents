package qa.llm;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * One reply from the model.
 *
 * @param content   the visible text (the answer, once the model stops calling tools)
 * @param thinking  the model's reasoning, if thinking is on; never shown as the answer
 * @param toolCalls tools the model wants run before it answers; empty when it is done
 * @param message   the assistant message exactly as Ollama sent it, to put back in the conversation
 */
public record ChatReply(String content, String thinking, List<ToolCall> toolCalls, ObjectNode message) {

    public boolean wantsTools() {
        return !toolCalls.isEmpty();
    }
}
