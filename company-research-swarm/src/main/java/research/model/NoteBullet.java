package research.model;

import java.util.List;

/**
 * One line of the notes and the facts that back it.
 *
 * @param text    what the writer wrote
 * @param factIds the facts it rests on, as 1-based positions in the swarm's fact list
 */
public record NoteBullet(String text, List<Integer> factIds) {
}
