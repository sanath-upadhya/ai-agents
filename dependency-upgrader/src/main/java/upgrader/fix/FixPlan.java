package upgrader.fix;

import java.util.List;

/**
 * The model's answer for one round.
 *
 * @param diagnosis what the model thinks broke and why
 * @param edits     the changes it wants
 * @param giveUp    set when the model says it can't be fixed without a person (for example,
 *                  a feature was removed with no replacement); null otherwise
 */
public record FixPlan(String diagnosis, List<Edit> edits, String giveUp) {
}
