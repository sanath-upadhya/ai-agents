package testwriter.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The model asking to run one tool.
 *
 * @param name      the tool's name, for example "run_tests"
 * @param arguments the arguments the model filled in, as a JSON object
 */
public record ToolCall(String name, ObjectNode arguments) {

    public ToolCall {
        name = name == null ? "" : name.strip();
        arguments = arguments == null ? JsonNodeFactory.instance.objectNode() : arguments;
    }

    /** One argument as text, or "" if the model left it out. */
    public String arg(String key) {
        JsonNode v = arguments.get(key);
        return v == null || v.isNull() ? "" : v.isTextual() ? v.asText() : v.toString();
    }

    /** A copy with one argument replaced, used to shorten old messages. */
    public ToolCall withArg(String key, String value) {
        ObjectNode copy = arguments.deepCopy();
        copy.put(key, value);
        return new ToolCall(name, copy);
    }
}
