package research.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Reads the JSON object out of a model's answer. Models often wrap it in ```json fences or
 * add a sentence before it, so we take everything from the first '{' to the last '}'.
 */
public final class JsonAnswers {

    private static final ObjectMapper JSON = new ObjectMapper();

    private JsonAnswers() {
    }

    public static JsonNode object(String answer) throws IOException {
        if (answer == null) {
            throw new IOException("the model gave no answer");
        }
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IOException("the model's answer wasn't JSON");
        }
        JsonNode node;
        try {
            node = JSON.readTree(answer.substring(start, end + 1));
        } catch (IOException e) {
            throw new IOException("the model's answer wasn't valid JSON");
        }
        if (!node.isObject()) {
            throw new IOException("the model's answer wasn't a JSON object");
        }
        return node;
    }
}
