package triage.llm;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.List;

/** Something that can carry on a conversation and call tools. Ollama in real use; a fake in tests. */
public interface ChatModel {

    /**
     * @param messages the conversation so far (system, user, assistant and tool messages)
     * @param tools    the tools the model may call, as JSON schemas
     */
    ModelTurn chat(List<ObjectNode> messages, ArrayNode tools) throws IOException, InterruptedException;
}
