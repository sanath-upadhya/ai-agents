package swarm.review;

import swarm.agents.Specialist;

import java.util.List;

/**
 * A finding in the final review: one problem, possibly reported by several agents.
 *
 * @param file        where it is, taken from one of the agents' findings (never from the lead's own text)
 * @param foundBy     every specialist that reported it
 * @param sourceIds   the ids of the specialist findings that were merged into this one; the first is the main one
 * @param alsoAt      other places the same problem was reported, when the merged findings point to different lines
 */
public record MergedFinding(String severity, String file, Integer line, boolean lineChecked, String title,
                            String detail, List<Specialist> foundBy, List<Integer> sourceIds, List<String> alsoAt) {

    public String location() {
        return line == null ? file : file + ":" + line;
    }
}
