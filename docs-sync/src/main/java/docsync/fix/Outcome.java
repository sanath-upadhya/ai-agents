package docsync.fix;

import docsync.find.Candidate;

import java.util.List;

/**
 * What happened to one doc block.
 *
 * @param candidate the block and why it was picked
 * @param status    the result
 * @param reason    the model's explanation (or what went wrong)
 * @param oldBlock  the block as it was
 * @param newBlock  the block with the accepted edits (same as oldBlock if none)
 * @param applied   the edits that passed the checks
 * @param refused   why other edits were refused
 * @param thinking  the model's reasoning, for thinking.md
 */
public record Outcome(Candidate candidate, Status status, String reason, String oldBlock, String newBlock,
                      List<Edit> applied, List<String> refused, String thinking) {

    public enum Status {
        /** The model checked it and it's still right. */
        UP_TO_DATE,
        /** Out of date, and the agent has a checked fix. */
        FIXED,
        /** Out of date (by the model's word or a proven fact), but no fix passed the checks: for a person. */
        NEEDS_A_PERSON,
        /** The model didn't give a usable answer, or Ollama failed. */
        NOT_CHECKED
    }

    public Outcome {
        applied = List.copyOf(applied);
        refused = List.copyOf(refused);
        thinking = thinking == null ? "" : thinking;
    }
}
