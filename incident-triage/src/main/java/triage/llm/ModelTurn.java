package triage.llm;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * One answer from the model.
 *
 * @param content      what it wrote as plain text (often empty when it calls tools)
 * @param thinking     its reasoning before answering, if thinking is on
 * @param toolCalls    the tools it wants to run, in order (empty when it just talks)
 * @param message      the assistant message exactly as Ollama sent it, to put back in the conversation
 * @param promptTokens how many tokens the whole conversation took up on this call (0 if unknown)
 */
public record ModelTurn(String content, String thinking, List<ToolCall> toolCalls, ObjectNode message,
                        int promptTokens) {
}
