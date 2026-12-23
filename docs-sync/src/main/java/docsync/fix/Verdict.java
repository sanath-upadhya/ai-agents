package docsync.fix;

import java.util.List;

/**
 * What the model said about one doc block.
 *
 * @param stale  true if it says the change made the block wrong
 * @param reason its one- or two-sentence explanation
 * @param edits  the fixes it proposes (empty if not stale)
 */
public record Verdict(boolean stale, String reason, List<Edit> edits) {

    public Verdict {
        reason = reason == null ? "" : reason.strip();
        edits = edits == null ? List.of() : List.copyOf(edits);
    }
}
