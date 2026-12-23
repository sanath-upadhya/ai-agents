package evals.review;

import java.util.List;

/**
 * A model's review after parsing.
 *
 * @param parsed false when the answer wasn't readable JSON; it then scores as catching nothing
 */
public record ParsedReview(boolean parsed, String summary, List<Finding> findings) {

    public static ParsedReview unreadable() {
        return new ParsedReview(false, "", List.of());
    }
}
