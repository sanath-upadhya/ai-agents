package triage.llm;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The model asking to run one tool.
 *
 * @param id        the call's id, if Ollama gave one (newer versions do)
 * @param name      which tool
 * @param arguments the tool's arguments as a JSON object
 */
public record ToolCall(String id, String name, JsonNode arguments) {
}
