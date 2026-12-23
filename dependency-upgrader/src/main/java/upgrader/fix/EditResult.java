package upgrader.fix;

import java.util.List;

/**
 * What happened to a round's edits.
 *
 * @param applied     edits now in the files
 * @param rejected    edits that weren't made, each with the reason (told to the model next round)
 * @param checkByHand things a person should look at even though they were allowed, like a changed test
 */
public record EditResult(List<Edit> applied, List<Rejected> rejected, List<String> checkByHand) {

    public record Rejected(Edit edit, String reason) {
    }
}
