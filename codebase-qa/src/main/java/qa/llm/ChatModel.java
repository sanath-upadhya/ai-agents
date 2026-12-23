package qa.llm;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.List;

/** A model that can hold a conversation and, if given tools, ask for them to be run. */
public interface ChatModel {

    /**
     * @param messages the conversation so far (system, user, assistant and tool messages)
     * @param tools    tool definitions in Ollama's format, or null for none
     */
    ChatReply chat(List<ObjectNode> messages, ArrayNode tools) throws IOException, InterruptedException;

    /** Thrown when the chosen model can't call tools at all, so the agent can carry on without them. */
    class ToolsNotSupported extends IOException {
        public ToolsNotSupported(String message) {
            super(message);
        }
    }
}
