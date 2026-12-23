package testwriter.llm;

import java.io.IOException;
import java.util.List;

/**
 * Anything that can take a conversation and a list of tools and answer with text or tool
 * calls. The real one is Ollama on your Mac; the tests use a scripted fake. Keeping this
 * small is what lets the agent loop be tested without a 20 GB model.
 */
public interface ChatModel {

    AssistantTurn chat(List<ChatMessage> messages, List<ToolSpec> tools) throws IOException, InterruptedException;
}
