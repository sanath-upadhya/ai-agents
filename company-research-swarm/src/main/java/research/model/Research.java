package research.model;

import java.time.LocalDate;
import java.util.List;

/**
 * Everything one run produced: the plan, each search agent's work, the checked facts and the notes.
 *
 * @param facts the facts that passed every check, in question order; notes refer to them by
 *              1-based position
 */
public record Research(
        String company,
        String role,
        String model,
        String searchTool,
        LocalDate date,
        Plan plan,
        List<QuestionResult> results,
        List<Fact> facts,
        Notes notes) {
}
