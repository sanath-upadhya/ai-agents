package evals.score;

import java.util.List;

/**
 * How one review did against one case's answer key.
 *
 * @param matches     planted issues the review caught, at most one finding each
 * @param missed      ids of planted issues no finding hit
 * @param falseAlarms indexes of findings that hit no planted issue
 * @param duplicates  indexes of extra findings on an issue another finding already caught;
 *                    they are not counted as false alarms, only reported
 */
public record CaseScore(List<Match> matches, List<String> missed, List<Integer> falseAlarms, List<Integer> duplicates) {

    public static CaseScore failed(List<String> allIssueIds) {
        return new CaseScore(List.of(), List.copyOf(allIssueIds), List.of(), List.of());
    }

    public long namedCount() {
        return matches.stream().filter(Match::named).count();
    }
}
