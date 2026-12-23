package qa.llm;

import java.io.IOException;
import java.util.List;

/** Turns text into vectors (lists of numbers) so similar meanings end up close together. */
public interface Embedder {
    List<float[]> embed(List<String> texts) throws IOException, InterruptedException;
}
