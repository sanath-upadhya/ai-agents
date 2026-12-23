package evals.score;

import evals.cases.BenchmarkCase;
import evals.cases.PlantedIssue;
import evals.review.Finding;
import evals.review.ParsedReview;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Compares a review with the answer key.
 *
 * <p>A finding <b>catches</b> a planted issue when it is on the same file and its line is
 * inside the issue's lines or within {@code tolerance} lines of them. The tolerance allows for
 * a model pointing at the method signature or the line just above.
 *
 * <p>A finding with no line can still catch an issue on its file, but only if its wording
 * names the problem.
 *
 * <p>Each issue is caught at most once and each finding catches at most one issue. When
 * several pairings are possible, findings that name the problem win, then the closest line.
 * Leftover findings next to an issue that's already caught are <b>duplicates</b>; everything
 * else is a <b>false alarm</b>.
 *
 * <p>Location decides "caught", wording decides "named". Keyword matching is crude, which is
 * why it is reported separately instead of being folded into the main score.
 */
public final class Scorer {

    private record Candidate(int finding, PlantedIssue issue, int distance, boolean named) {
    }

    private Scorer() {
    }

    public static CaseScore score(BenchmarkCase c, ParsedReview review, int tolerance) {
        List<String> allIds = c.expected().stream().map(PlantedIssue::id).toList();
        if (!review.parsed()) {
            return CaseScore.failed(allIds);
        }

        List<Finding> findings = review.findings();
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < findings.size(); i++) {
            Finding f = findings.get(i);
            for (PlantedIssue issue : c.expected()) {
                if (!issue.file().equals(f.file())) {
                    continue;
                }
                boolean named = issue.isNamedIn(f.text());
                if (f.line() != null) {
                    int d = issue.distanceTo(f.line());
                    if (d <= tolerance) {
                        candidates.add(new Candidate(i, issue, d, named));
                    }
                } else if (named) {
                    candidates.add(new Candidate(i, issue, tolerance + 1, true));
                }
            }
        }
        candidates.sort(Comparator.comparing((Candidate k) -> !k.named())
                .thenComparingInt(Candidate::distance)
                .thenComparingInt(Candidate::finding));

        List<Match> matches = new ArrayList<>();
        Set<Integer> usedFindings = new HashSet<>();
        Set<String> caught = new HashSet<>();
        for (Candidate k : candidates) {
            if (usedFindings.contains(k.finding()) || caught.contains(k.issue().id())) {
                continue;
            }
            usedFindings.add(k.finding());
            caught.add(k.issue().id());
            matches.add(new Match(k.issue().id(), k.finding(), k.distance(), k.named()));
        }

        Set<Integer> nearSomething = new HashSet<>();
        candidates.forEach(k -> nearSomething.add(k.finding()));
        List<Integer> falseAlarms = new ArrayList<>();
        List<Integer> duplicates = new ArrayList<>();
        for (int i = 0; i < findings.size(); i++) {
            if (usedFindings.contains(i)) {
                continue;
            }
            (nearSomething.contains(i) ? duplicates : falseAlarms).add(i);
        }
        matches.sort(Comparator.comparingInt(m -> allIds.indexOf(m.issueId())));
        List<String> missed = allIds.stream().filter(id -> !caught.contains(id)).toList();
        return new CaseScore(List.copyOf(matches), missed, List.copyOf(falseAlarms), List.copyOf(duplicates));
    }
}
