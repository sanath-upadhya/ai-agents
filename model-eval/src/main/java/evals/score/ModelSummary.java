package evals.score;

import evals.cases.BenchmarkCase;
import evals.cases.PlantedIssue;
import evals.llm.ModelStats;
import evals.review.Finding;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One model's numbers over all its reviews. Every rate is a total over all runs, not an
 * average of averages, so a case with two planted issues counts twice as much as a case with one.
 *
 * @param loadMillis       time to load the model into memory before the first review
 * @param caughtByIssue    issue id to how many of this model's runs caught it
 * @param plantedByCategory planted issues per category, over all runs
 * @param caughtByCategory  caught issues per category, over all runs
 */
public record ModelSummary(
        String model,
        int reviews,
        int failedReviews,
        int planted,
        int caught,
        int named,
        int highPlanted,
        int highCaught,
        int falseAlarms,
        int cleanReviews,
        int falseAlarmsOnClean,
        int duplicates,
        int findingsWithLine,
        int findingsOnShownLines,
        long loadMillis,
        long medianReviewMillis,
        long slowestReviewMillis,
        double meanOutputTokens,
        double medianTokensPerSecond,
        boolean thinkingTurnedOff,
        Map<String, Integer> caughtByIssue,
        Map<String, Integer> plantedByCategory,
        Map<String, Integer> caughtByCategory) {

    /** Share of planted issues caught. */
    public double recall() {
        return ratio(caught, planted);
    }

    /** Share of planted issues caught by a finding that also named the problem. */
    public double namedRecall() {
        return ratio(named, planted);
    }

    public double highRecall() {
        return ratio(highCaught, highPlanted);
    }

    /** Of the findings that weren't duplicates, the share that hit a planted issue. */
    public double precision() {
        return ratio(caught, caught + falseAlarms);
    }

    /** One number that balances catching bugs against raising false alarms. */
    public double f1() {
        double p = precision();
        double r = recall();
        return Double.isNaN(p) || Double.isNaN(r) || p + r == 0 ? 0 : 2 * p * r / (p + r);
    }

    public double falseAlarmsPerCleanReview() {
        return ratio(falseAlarmsOnClean, cleanReviews);
    }

    /** Share of findings whose line really is in the diff (the rest point at made-up lines). */
    public double lineAccuracy() {
        return ratio(findingsOnShownLines, findingsWithLine);
    }

    static double median(List<Double> sorted) {
        int n = sorted.size();
        if (n == 0) {
            return 0;
        }
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
    }

    static double ratio(double a, double b) {
        return b == 0 ? Double.NaN : a / b;
    }

    /** Adds up one model's reviews. */
    public static ModelSummary of(String model, long loadMillis, List<ReviewRun> runs, Map<String, BenchmarkCase> cases) {
        int failed = 0, planted = 0, caught = 0, named = 0, highPlanted = 0, highCaught = 0;
        int falseAlarms = 0, cleanReviews = 0, falseOnClean = 0, duplicates = 0, withLine = 0, onShown = 0;
        boolean thinkingOff = false;
        List<Long> times = new ArrayList<>();
        List<Double> speeds = new ArrayList<>();
        long tokens = 0;
        int withStats = 0;
        Map<String, Integer> byIssue = new LinkedHashMap<>();
        Map<String, Integer> plantedByCat = new LinkedHashMap<>();
        Map<String, Integer> caughtByCat = new LinkedHashMap<>();
        cases.values().forEach(c -> c.expected().forEach(i -> byIssue.putIfAbsent(i.id(), 0)));

        for (ReviewRun r : runs) {
            BenchmarkCase c = cases.get(r.caseId());
            if (r.failed()) {
                failed++;
            }
            if (!r.thinkingUsed()) {
                thinkingOff = true;
            }
            if (r.stats() != null) {
                ModelStats s = r.stats();
                times.add(s.reviewMillis());
                if (s.outputTokensPerSecond() > 0) {
                    speeds.add(s.outputTokensPerSecond());
                }
                tokens += s.outputTokens();
                withStats++;
            }
            for (PlantedIssue issue : c.expected()) {
                boolean hit = r.score().matches().stream().anyMatch(m -> m.issueId().equals(issue.id()));
                planted++;
                plantedByCat.merge(issue.category(), 1, Integer::sum);
                caughtByCat.merge(issue.category(), hit ? 1 : 0, Integer::sum);
                if ("high".equals(issue.severity())) {
                    highPlanted++;
                    highCaught += hit ? 1 : 0;
                }
                if (hit) {
                    caught++;
                    byIssue.merge(issue.id(), 1, Integer::sum);
                }
            }
            named += (int) r.score().namedCount();
            falseAlarms += r.score().falseAlarms().size();
            duplicates += r.score().duplicates().size();
            if (c.isClean()) {
                cleanReviews++;
                falseOnClean += r.score().falseAlarms().size();
            }
            for (Finding f : r.review().findings()) {
                if (f.line() != null) {
                    withLine++;
                    onShown += f.lineChecked() ? 1 : 0;
                }
            }
        }
        times.sort(null);
        speeds.sort(null);
        return new ModelSummary(model, runs.size(), failed, planted, caught, named, highPlanted, highCaught,
                falseAlarms, cleanReviews, falseOnClean, duplicates, withLine, onShown, loadMillis,
                (long) median(times.stream().map(Long::doubleValue).toList()),
                times.isEmpty() ? 0 : times.get(times.size() - 1),
                withStats == 0 ? 0 : (double) tokens / withStats,
                median(speeds),
                thinkingOff, byIssue, plantedByCat, caughtByCat);
    }
}
