package docsync.llm;

import java.io.IOException;

/**
 * Anything that can answer a prompt. The real one is Ollama on your Mac; the tests use a
 * scripted fake. Keeping this small is what lets the agent be tested without a 20 GB model.
 */
public interface ChatModel {

    /**
     * @param system the instructions
     * @param user   the question: the code change and the doc block
     */
    ModelReply ask(String system, String user) throws IOException, InterruptedException;

    /** The model's name, for the report. */
    String name();
}
