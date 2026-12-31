package research.llm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Wraps a model and records each reply (with duration) on the calling
 * thread, so the control-plane adapter can attribute model turns to the
 * child run that made them. Transparent: prompts and replies pass through
 * unchanged, and standalone runs simply never drain the recording.
 */
public final class RecordingModel implements LocalModel {

    /** One recorded model call. */
    public record Call(ModelReply reply, long durationMs) {
    }

    private final LocalModel delegate;
    private final ThreadLocal<List<Call>> calls = ThreadLocal.withInitial(ArrayList::new);

    public RecordingModel(LocalModel delegate) {
        this.delegate = delegate;
    }

    @Override
    public ModelReply chat(String systemPrompt, String userMessage)
            throws IOException, InterruptedException {
        long started = System.nanoTime();
        ModelReply reply = delegate.chat(systemPrompt, userMessage);
        calls.get().add(new Call(reply, (System.nanoTime() - started) / 1_000_000));
        return reply;
    }

    /** Forget this thread's recorded calls (start of a child job). */
    public void clear() {
        calls.get().clear();
    }

    /** Take this thread's recorded calls since the last clear/drain. */
    public List<Call> drain() {
        List<Call> out = List.copyOf(calls.get());
        calls.get().clear();
        return out;
    }
}
