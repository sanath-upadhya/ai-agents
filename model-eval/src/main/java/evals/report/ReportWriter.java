package evals.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import evals.cases.BenchmarkCase;
import evals.cases.PlantedIssue;
import evals.llm.ModelAnswer;
import evals.review.Finding;
import evals.score.EvalResults;
import evals.score.Match;
import evals.score.ModelSummary;
import evals.score.ReviewRun;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes the results folder:
 * <pre>
 * report.md                         the tables to read
 * results.json                      the same numbers for scripts and charts
 * answers/&lt;model&gt;/&lt;case&gt;-run&lt;N&gt;.json   every raw answer, its thinking and how it was scored
 * </pre>
 */
public final class ReportWriter {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ROOT).withZone(ZoneId.systemDefault());
    private static final int MAX_FALSE_ALARMS_LISTED = 15;

    private ReportWriter() {
    }

    /** Folder-safe version of a model name ("qwen3.8:27b" becomes "qwen3.8_27b"). */
    public static String safe(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Saves one raw answer, so any score can be checked by reading what the model actually said. */
    public static void saveAnswer(Path outDir, ReviewRun run, ModelAnswer answer) throws IOException {
        Path dir = outDir.resolve("answers").resolve(safe(run.model()));
        Files.createDirectories(dir);
        ObjectNode node = JSON.createObjectNode();
        node.put("model", run.model());
        node.put("case", run.caseId());
        node.put("run", run.run());
        if (run.error() != null) {
            node.put("error", run.error());
        }
        node.put("parsed", run.review().parsed());
        node.set("score", JSON.valueToTree(run.score()));
        node.set("findings", JSON.valueToTree(run.review().findings()));
        if (run.stats() != null) {
            node.set("stats", JSON.valueToTree(run.stats()));
        }
        node.put("answer", answer == null ? "" : answer.content());
        node.put("thinking", answer == null ? "" : answer.thinking());
        JSON.writeValue(dir.resolve(run.caseId() + "-run" + run.run() + ".json").toFile(), node);
    }

    /** Writes report.md and results.json. */
    public static void write(Path outDir, EvalResults results, List<BenchmarkCase> cases) throws IOException {
        Files.createDirectories(outDir);
        Files.writeString(outDir.resolve("report.md"), markdown(results, cases));
        JSON.writeValue(outDir.resolve("results.json").toFile(), json(results));
    }

    // ------------------------------------------------------------------ Markdown

    public static String markdown(EvalResults r, List<BenchmarkCase> cases) {
        Map<String, BenchmarkCase> byId = cases.stream()
                .collect(Collectors.toMap(BenchmarkCase::id, Function.identity()));
        List<ModelSummary> ranked = new ArrayList<>(r.summaries());
        ranked.sort(Comparator.comparingDouble(ModelSummary::f1).reversed()
                .thenComparing(ModelSummary::medianReviewMillis));
        long clean = cases.stream().filter(BenchmarkCase::isClean).count();
        int issues = cases.stream().mapToInt(c -> c.expected().size()).sum();

        StringBuilder m = new StringBuilder();
        m.append("# Model eval: PR reviews\n\n");
        m.append("Run on ").append(WHEN.format(r.started())).append(". ")
                .append(cases.size()).append(" test PRs (").append(cases.size() - clean)
                .append(" with ").append(issues).append(" planted problems, ").append(clean).append(" clean), ")
                .append(r.runsPerCase()).append(r.runsPerCase() == 1 ? " run" : " runs").append(" per PR. ")
                .append("Thinking ").append(r.settings().think() ? "on" : "off")
                .append(", temperature ").append(trim(r.settings().temperature()))
                .append(", context ").append(r.settings().contextTokens()).append(" tokens")
                .append(r.settings().seed() == null ? "" : ", seed " + r.settings().seed())
                .append(", line tolerance ").append(r.tolerance()).append(".\n\n");

        if (ranked.isEmpty()) {
            m.append("No model was evaluated.\n");
        } else {
            m.append("## Quality\n\n");
            m.append("Sorted by F1. Caught = a finding on the right file within ").append(r.tolerance())
                    .append(" lines of the problem. Named = that finding also describes the problem.\n\n");
            m.append("| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |\n");
            m.append("|---|---|---|---|---|---|---|---|---|\n");
            for (ModelSummary s : ranked) {
                m.append("| ").append(code(s.model()))
                        .append(" | ").append(pct(s.caught(), s.planted()))
                        .append(" | ").append(pct(s.named(), s.planted()))
                        .append(" | ").append(pct(s.highCaught(), s.highPlanted()))
                        .append(" | ").append(pct(s.precision()))
                        .append(" | ").append(num(s.f1()))
                        .append(" | ").append(s.falseAlarms())
                        .append(" | ").append(num(s.falseAlarmsPerCleanReview()))
                        .append(" | ").append(s.failedReviews()).append(" of ").append(s.reviews())
                        .append(" |\n");
            }
            m.append("\n## Speed\n\n");
            m.append("Review time leaves out loading the model, which happens once per model.\n\n");
            m.append("| Model | Load time | Median review | Slowest review | Output tokens per review | Writing speed | Lines on real diff lines |\n");
            m.append("|---|---|---|---|---|---|---|\n");
            for (ModelSummary s : ranked) {
                m.append("| ").append(code(s.model()))
                        .append(" | ").append(secs(s.loadMillis()))
                        .append(" | ").append(secs(s.medianReviewMillis()))
                        .append(" | ").append(secs(s.slowestReviewMillis()))
                        .append(" | ").append(Math.round(s.meanOutputTokens()))
                        .append(" | ").append(s.medianTokensPerSecond() == 0 ? "-"
                                : String.format(Locale.ROOT, "%.1f tok/s", s.medianTokensPerSecond()))
                        .append(" | ").append(pct(s.findingsOnShownLines(), s.findingsWithLine()))
                        .append(" |\n");
            }
            List<String> noThinking = ranked.stream().filter(ModelSummary::thinkingTurnedOff).map(ModelSummary::model).toList();
            if (r.settings().think() && !noThinking.isEmpty()) {
                m.append("\nThese models don't support thinking, so they ran without it: ")
                        .append(noThinking.stream().map(ReportWriter::code).collect(Collectors.joining(", "))).append(".\n");
            }

            m.append("\n## Problem by problem\n\n");
            m.append("How many runs caught each planted problem.\n\n");
            m.append("| Problem | Test PR | Category | Severity |");
            ranked.forEach(s -> m.append(' ').append(code(s.model())).append(" |"));
            m.append("\n|---|---|---|---|");
            ranked.forEach(s -> m.append("---|"));
            m.append('\n');
            for (BenchmarkCase c : cases) {
                for (PlantedIssue i : c.expected()) {
                    m.append("| ").append(i.id()).append(" | ").append(c.id()).append(" | ").append(i.category())
                            .append(" | ").append(i.severity()).append(" |");
                    for (ModelSummary s : ranked) {
                        int hits = s.caughtByIssue().getOrDefault(i.id(), 0);
                        m.append(' ').append(r.runsPerCase() == 1 ? (hits > 0 ? "yes" : "no") : hits + "/" + r.runsPerCase())
                                .append(" |");
                    }
                    m.append('\n');
                }
            }

            m.append("\n## By category\n\n");
            Set<String> categories = new LinkedHashSet<>();
            cases.forEach(c -> c.expected().forEach(i -> categories.add(i.category())));
            m.append("| Category |");
            ranked.forEach(s -> m.append(' ').append(code(s.model())).append(" |"));
            m.append("\n|---|");
            ranked.forEach(s -> m.append("---|"));
            m.append('\n');
            for (String cat : categories) {
                m.append("| ").append(cat).append(" |");
                for (ModelSummary s : ranked) {
                    m.append(' ').append(pct(s.caughtByCategory().getOrDefault(cat, 0),
                            s.plantedByCategory().getOrDefault(cat, 0))).append(" |");
                }
                m.append('\n');
            }

            m.append("\n## False alarms to check by hand\n\n");
            m.append("A false alarm only means the finding isn't in the answer key. Some may be real problems: ")
                    .append("if one is, add it to that case's case.json and it will count from then on.\n");
            for (ModelSummary s : ranked) {
                List<String> lines = new ArrayList<>();
                for (ReviewRun run : r.reviews()) {
                    if (!run.model().equals(s.model())) {
                        continue;
                    }
                    for (int idx : run.score().falseAlarms()) {
                        Finding f = run.review().findings().get(idx);
                        lines.add("- " + run.caseId() + (r.runsPerCase() > 1 ? " (run " + run.run() + ")" : "") + ": "
                                + code(f.file() + (f.line() == null ? "" : ":" + f.line())) + " " + oneLine(f.title()));
                    }
                }
                m.append("\n**").append(s.model()).append("**: ");
                if (lines.isEmpty()) {
                    m.append("none.\n");
                } else {
                    m.append(lines.size()).append(lines.size() == 1 ? " false alarm.\n\n" : " false alarms.\n\n");
                    lines.stream().limit(MAX_FALSE_ALARMS_LISTED).forEach(l -> m.append(l).append('\n'));
                    if (lines.size() > MAX_FALSE_ALARMS_LISTED) {
                        m.append("- and ").append(lines.size() - MAX_FALSE_ALARMS_LISTED)
                                .append(" more in results.json\n");
                    }
                }
            }

            List<ReviewRun> failed = r.reviews().stream().filter(ReviewRun::failed).toList();
            if (!failed.isEmpty()) {
                m.append("\n## Failed reviews\n\n");
                for (ReviewRun f : failed) {
                    m.append("- ").append(code(f.model())).append(" on ").append(f.caseId())
                            .append(r.runsPerCase() > 1 ? " (run " + f.run() + ")" : "").append(": ")
                            .append(f.error() != null ? oneLine(f.error()) : "the answer wasn't readable JSON")
                            .append('\n');
                }
            }
        }

        if (!r.skippedModels().isEmpty()) {
            m.append("\n## Skipped models\n\n");
            r.skippedModels().forEach((model, why) -> m.append("- ").append(code(model)).append(": ").append(why).append('\n'));
        }

        m.append("\n## How to read this\n\n");
        m.append("- **Caught** is recall: planted problems found, over all runs.\n");
        m.append("- **Precision** is the share of findings that hit a planted problem. Extra findings on a problem ")
                .append("that's already caught are duplicates and don't count either way.\n");
        m.append("- **F1** balances the two: a model that flags everything, or one that flags nothing, scores low.\n");
        m.append("- **Lines on real diff lines** is the share of findings whose line number exists in the diff; ")
                .append("the rest point at lines the model made up.\n");
        m.append("- Each review's raw answer and thinking are in answers/, so any score can be checked.\n");
        if (r.runsPerCase() == 1) {
            m.append("- With one run per PR, a single lucky or unlucky answer moves the numbers a lot. ")
                    .append("Use --runs 3 or more before drawing conclusions.\n");
        }
        return m.toString();
    }

    // ------------------------------------------------------------------ JSON

    static ObjectNode json(EvalResults r) {
        ObjectNode root = JSON.createObjectNode();
        root.put("started", r.started().toString());
        root.put("finished", r.finished().toString());
        root.set("settings", JSON.valueToTree(r.settings()));
        root.put("runsPerCase", r.runsPerCase());
        root.put("lineTolerance", r.tolerance());
        root.set("cases", JSON.valueToTree(r.caseIds()));
        ArrayNode models = root.putArray("models");
        for (ModelSummary s : r.summaries()) {
            ObjectNode n = JSON.valueToTree(s);
            n.put("recall", s.recall());
            n.put("namedRecall", s.namedRecall());
            n.put("highSeverityRecall", s.highRecall());
            n.put("precision", s.precision());
            n.put("f1", s.f1());
            n.put("falseAlarmsPerCleanReview", s.falseAlarmsPerCleanReview());
            n.put("lineAccuracy", s.lineAccuracy());
            models.add(n);
        }
        root.set("skippedModels", JSON.valueToTree(r.skippedModels()));
        ArrayNode reviews = root.putArray("reviews");
        for (ReviewRun run : r.reviews()) {
            ObjectNode n = reviews.addObject();
            n.put("model", run.model());
            n.put("case", run.caseId());
            n.put("run", run.run());
            n.put("parsed", run.review().parsed());
            if (run.error() != null) {
                n.put("error", run.error());
            }
            n.set("caught", JSON.valueToTree(run.score().matches().stream().map(Match::issueId).toList()));
            n.set("missed", JSON.valueToTree(run.score().missed()));
            ArrayNode alarms = n.putArray("falseAlarms");
            for (int idx : run.score().falseAlarms()) {
                alarms.add(JSON.valueToTree(run.review().findings().get(idx)));
            }
            n.put("duplicates", run.score().duplicates().size());
            if (run.stats() != null) {
                n.set("stats", JSON.valueToTree(run.stats()));
            }
        }
        return root;
    }

    // ------------------------------------------------------------------ helpers

    static String pct(int a, int b) {
        return b == 0 ? "-" : Math.round(100.0 * a / b) + "% (" + a + "/" + b + ")";
    }

    static String pct(double v) {
        return Double.isNaN(v) ? "-" : Math.round(100 * v) + "%";
    }

    static String num(double v) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.2f", v);
    }

    static String secs(long millis) {
        return String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private static String code(String s) {
        return "`" + s.replace("`", "'") + "`";
    }

    private static String oneLine(String s) {
        String t = s.replaceAll("\\s+", " ").replace("|", "/").strip();
        return t.length() > 140 ? t.substring(0, 137) + "..." : t;
    }
}
