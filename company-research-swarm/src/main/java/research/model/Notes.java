package research.model;

import java.util.List;

/**
 * The interview prep notes, after the program has checked the writer's work.
 *
 * @param summary        a few lines at the top, or null
 * @param sections       the body
 * @param questionsToAsk questions the candidate could ask in the interview
 * @param droppedBullets lines the program removed, with reasons
 * @param fallbackReason null if the writer wrote the notes, otherwise why the facts are listed as found
 * @param thinking       the writer's reasoning, or ""
 * @param modelMillis    time spent waiting for the model
 */
public record Notes(
        NoteBullet summary,
        List<NoteSection> sections,
        List<NoteBullet> questionsToAsk,
        List<DroppedBullet> droppedBullets,
        String fallbackReason,
        String thinking,
        long modelMillis) {
}
