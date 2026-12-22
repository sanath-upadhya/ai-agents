package reviewer.review;

import reviewer.diff.Chunk;
import reviewer.diff.DiffChunker;
import reviewer.github.ChangedFile;
import reviewer.github.PullRequest;
import reviewer.llm.LocalModel;
import reviewer.llm.ModelReply;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The reviewer itself: a fixed pipeline, not a free-roaming agent loop.
 *
 * <pre>
 *   PR files -> split into pieces -> model reviews each piece -> check findings -> merge
 * </pre>
 *
 * Why a pipeline? In the first agent, Claude decided which tool to call next. Here the
 * program already knows everything the model needs (the diff), so it fetches it up front
 * and asks the model one focused question per piece. With a 30B model on a laptop that
 * is faster, more predictable, and doesn't depend on the model calling tools perfectly.
 */
public class PrReviewer {

    private final LocalModel model;
    private final DiffChunker chunker;
    private final String modelName;
    private final Consumer<String> progress;

    public PrReviewer(LocalModel model, DiffChunker chunker, String modelName, Consumer<String> progress) {
        this.model = model;
        this.chunker = chunker;
        this.modelName = modelName;
        this.progress = progress;
    }

    public Review review(PullRequest pr, List<ChangedFile> files) throws InterruptedException {
        DiffChunker.Plan plan = chunker.plan(files);
        List<String> problems = new ArrayList<>();
        List<ChunkReview> results = new ArrayList<>();
        Map<String, String> thinking = new LinkedHashMap<>();

        if (plan.chunks().isEmpty()) {
            return new Review(pr, modelName, "Nothing to review: no file in this PR has a readable diff.",
                    List.of(), 0, 0, plan.skipped(), problems, thinking);
        }
        progress.accept(plan.reviewedLines() + " changed lines to review, in " + plan.chunks().size()
                + (plan.chunks().size() == 1 ? " piece." : " pieces."));

        for (Chunk chunk : plan.chunks()) {
            progress.accept("Reviewing " + chunk.label() + " (" + chunk.parts().size() + " file parts, "
                    + chunk.changedLines() + " changed lines)...");
            long started = System.nanoTime();
            try {
                ModelReply reply = model.chat(ReviewPrompt.SYSTEM_PROMPT, ReviewPrompt.userMessage(pr, chunk));
                if (reply.hasThinking()) {
                    thinking.put(capitalise(chunk.label()), reply.thinking());
                }
                String answer = reply.content();
                ChunkReview result = ReviewParser.parse(answer, chunk);
                if (!result.parsed()) {
                    problems.add("The model's answer for " + chunk.label()
                            + " wasn't in the expected format. Its raw answer:\n" + answer);
                }
                results.add(result);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                problems.add("Couldn't review " + chunk.label() + ": " + e.getMessage());
            }
            progress.accept(String.format("  done in %.0f s", (System.nanoTime() - started) / 1e9));
        }

        String summary = summarise(results, problems, thinking);
        return new Review(pr, modelName, summary, merge(results),
                plan.chunks().size(), plan.reviewedLines(), plan.skipped(), problems, thinking);
    }

    /** One piece: use its summary. Several: ask the model for one summary of all of them. */
    private String summarise(List<ChunkReview> results, List<String> problems, Map<String, String> thinking)
            throws InterruptedException {
        List<String> summaries = results.stream().map(ChunkReview::summary).filter(s -> !s.isBlank()).toList();
        if (summaries.isEmpty()) {
            return "(No summary: the model gave none.)";
        }
        if (summaries.size() == 1) {
            return summaries.get(0);
        }
        progress.accept("Writing one summary for the whole PR...");
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < summaries.size(); i++) {
            all.append("Part ").append(i + 1).append(": ").append(summaries.get(i)).append("\n\n");
        }
        try {
            ModelReply reply = model.chat(ReviewPrompt.SUMMARY_PROMPT, all.toString());
            if (reply.hasThinking()) {
                thinking.put("Overall summary", reply.thinking());
            }
            return reply.content().strip();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            problems.add("Couldn't write the overall summary: " + e.getMessage());
            return String.join("\n\n", summaries);
        }
    }

    private static String capitalise(String label) {
        return Character.toUpperCase(label.charAt(0)) + label.substring(1);
    }

    /** Puts all findings together, worst first, dropping exact repeats. */
    static List<Finding> merge(List<ChunkReview> results) {
        Map<String, Finding> unique = new LinkedHashMap<>();
        for (ChunkReview r : results) {
            for (Finding f : r.findings()) {
                unique.putIfAbsent(f.file() + "|" + f.line() + "|" + f.title().toLowerCase(), f);
            }
        }
        return unique.values().stream()
                .sorted(Comparator.comparingInt(Finding::severityRank)
                        .thenComparing(Finding::file)
                        .thenComparing(f -> f.line() == null ? Integer.MAX_VALUE : f.line()))
                .toList();
    }
}
