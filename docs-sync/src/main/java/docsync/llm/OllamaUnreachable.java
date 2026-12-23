package docsync.llm;

import java.io.IOException;

/** Ollama isn't answering at all. Worth stopping the run for, rather than failing every block one by one. */
public class OllamaUnreachable extends IOException {

    public OllamaUnreachable(String message, Throwable cause) {
        super(message, cause);
    }
}
