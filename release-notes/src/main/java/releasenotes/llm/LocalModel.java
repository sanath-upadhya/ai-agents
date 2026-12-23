package releasenotes.llm;

import java.io.IOException;

/**
 * Anything that can answer a prompt. The real one is Ollama on your Mac; the tests use
 * a fake. Keeping this as a small interface is what lets the review logic be tested
 * without a 20 GB model.
 */
public interface LocalModel {

    /** Sends a system prompt and a user message, returns the model's answer and its thinking. */
    ModelReply chat(String systemPrompt, String userMessage) throws IOException, InterruptedException;
}
