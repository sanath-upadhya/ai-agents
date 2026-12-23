package testwriter.llm;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A tool the model may call: its name, what it does, and its arguments as a JSON schema.
 * The model only sees this description; the program decides what the tool actually does.
 */
public record ToolSpec(String name, String description, ObjectNode parameters) {
}
