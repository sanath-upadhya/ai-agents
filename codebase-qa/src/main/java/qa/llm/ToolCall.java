package qa.llm;

import com.fasterxml.jackson.databind.JsonNode;

/** The model asking to run one tool, with its arguments as JSON. */
public record ToolCall(String name, JsonNode arguments) {
}
