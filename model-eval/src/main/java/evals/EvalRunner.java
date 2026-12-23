package evals;

import evals.cases.BenchmarkCase;
import evals.cases.PlantedIssue;
import evals.llm.ModelAnswer;
import evals.llm.ModelSettings;
import evals.llm.OllamaClient;
import evals.review.ParsedReview;
import evals.review.ReviewParser;
import evals.review.ReviewPrompt;
import evals.score.CaseScore;
import evals.score.EvalResults;
import evals.score.ModelSummary;
import evals.score.ReviewRun;
import evals.score.Scorer;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs every case through every model, one model at a time.
 *
 * For each model: check it's installed, load it (timed on its own, so loading never counts
 * as review time), run the cases, then unload it so the next model gets the memory. On a
 * 32 GB Mac two 20 GB models can't both stay loaded.
 */
public class EvalRunner {

    /** Called after each review, so the caller can save the raw answer. */
    public interface ReviewListener {
        void reviewed(ReviewRun run, ModelAnswer answer);
    }

    private final OllamaClient ollama;
    private final ModelSettings settings;
    private final Consumer<String> progress;
    private final ReviewListener listener;

    public EvalRunner(OllamaClient ollama, ModelSettings settings, Consumer<String> progress, ReviewListener listener) {
        this.ollama = ollama;
        this.settings = settings;
        this.progress = progress;
        this.listener = listener;
    }

    public EvalResults run(List<BenchmarkCase> cases, List<String> models, int runs, int tolerance, boolean unload)
            throws IOException, InterruptedException {
        Instant started = Instant.now();
        Map<String, BenchmarkCase> byId = cases.stream()
                .collect(Collectors.toMap(BenchmarkCase::id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        Set<String> installed = ollama.installedModels();

        List<ModelSummary> summaries = new ArrayList<>();
        List<ReviewRun> all = new ArrayList<>();
        Map<String, String> skipped = new LinkedHashMap<>();

        for (String model : models) {
            if (!OllamaClient.isInstalled(model, installed)) {
                skipped.put(model, "not installed in Ollama (try: ollama pull " + model + ")");
                progress.accept("Skipping " + model + ": it isn't installed. Installed: " + String.join(", ", installed));
                continue;
            }
            progress.accept("Loading " + model + " ...");
            long loadMillis;
            try {
                loadMillis = ollama.load(model);
            } catch (IOException e) {
                skipped.put(model, "couldn't be loaded: " + e.getMessage());
                progress.accept("Skipping " + model + ": " + e.getMessage());
                continue;
            }
            progress.accept(String.format("Loaded %s in %.1f s", model, loadMillis / 1000.0));

            List<ReviewRun> mine = new ArrayList<>();
            int total = cases.size() * runs;
            int done = 0;
            for (int run = 1; run <= runs; run++) {
                for (BenchmarkCase c : cases) {
                    done++;
                    ReviewRun result = reviewOnce(model, c, run, tolerance);
                    mine.add(result);
                    progress.accept(String.format("[%s] %d/%d  %-28s %s", model, done, total, c.id(), describe(c, result)));
                }
            }
            if (unload) {
                try {
                    ollama.unload(model);
                } catch (IOException e) {
                    progress.accept("Couldn't unload " + model + " (" + e.getMessage() + "); carrying on.");
                }
            }
            summaries.add(ModelSummary.of(model, loadMillis, mine, byId));
            all.addAll(mine);
        }
        return new EvalResults(started, Instant.now(), settings, runs, tolerance, List.copyOf(byId.keySet()),
                summaries, all, skipped);
    }

    private ReviewRun reviewOnce(String model, BenchmarkCase c, int run, int tolerance) throws InterruptedException {
        List<String> ids = c.expected().stream().map(PlantedIssue::id).toList();
        ModelAnswer answer = null;
        ReviewRun result;
        try {
            answer = ollama.review(model, ReviewPrompt.SYSTEM_PROMPT, ReviewPrompt.userMessage(c));
            ParsedReview review = ReviewParser.parse(answer.content(), c);
            CaseScore score = Scorer.score(c, review, tolerance);
            result = new ReviewRun(model, c.id(), run, review, score, answer.stats(), answer.thinkingUsed(), null);
        } catch (IOException e) {
            result = new ReviewRun(model, c.id(), run, ParsedReview.unreadable(), CaseScore.failed(ids), null,
                    settings.think(), e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        if (listener != null) {
            listener.reviewed(result, answer);
        }
        return result;
    }

    private static String describe(BenchmarkCase c, ReviewRun r) {
        if (r.error() != null) {
            return "failed: " + r.error();
        }
        if (!r.review().parsed()) {
            return "answer wasn't readable JSON";
        }
        String time = r.stats() == null ? "" : String.format(" (%.0f s)", r.stats().reviewMillis() / 1000.0);
        if (c.isClean()) {
            return "clean PR, " + r.score().falseAlarms().size() + " false alarm(s)" + time;
        }
        return String.format("caught %d/%d, %d false alarm(s)%s", r.score().matches().size(), c.expected().size(),
                r.score().falseAlarms().size(), time);
    }
}
