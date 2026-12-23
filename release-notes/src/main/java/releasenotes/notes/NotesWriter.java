package releasenotes.notes;

import releasenotes.github.MergedPr;
import releasenotes.github.PrCollector;
import releasenotes.llm.LocalModel;
import releasenotes.llm.ModelReply;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The pipeline from PRs to notes.
 *
 * <pre>
 * PRs ──> batches of 25 ──> model writes a line per PR ──> program checks it ──> model writes the summary
 * </pre>
 *
 * This is a fixed pipeline, not a tool-calling loop: the program already has everything the
 * model needs, so it asks one focused question per batch. If a request fails (Ollama not
 * running, a timeout), that batch falls back to the PR titles and the run still finishes,
 * with a note on the "check by hand" list.
 */
public final class NotesWriter {

    private final LocalModel model;
    private final String modelName;
    private final int batchSize;
    private final int maxBodyChars;
    private final Consumer<String> progress;

    /**
     * @param model     the model, or null to write the notes from PR titles alone (--no-model)
     * @param modelName its name, for the footer
     */
    public NotesWriter(LocalModel model, String modelName, int batchSize, int maxBodyChars, Consumer<String> progress) {
        this.model = model;
        this.modelName = modelName;
        this.batchSize = batchSize;
        this.maxBodyChars = maxBodyChars;
        this.progress = progress;
    }

    public ReleaseNotes write(PrCollector.Range range) throws InterruptedException {
        List<String> checks = new ArrayList<>(range.warnings());
        List<MergedPr> prs = range.prs();
        if (model == null) {
            return new ReleaseNotes("", prs.stream().map(Entry::fromTitle).toList(), checks, "", null);
        }

        List<Entry> entries = new ArrayList<>();
        StringBuilder thinking = new StringBuilder();
        int batches = (prs.size() + batchSize - 1) / batchSize;
        for (int i = 0; i < batches; i++) {
            List<MergedPr> batch = prs.subList(i * batchSize, Math.min(prs.size(), (i + 1) * batchSize));
            String label = batches == 1 ? "all " + batch.size() + " PRs" : "batch " + (i + 1) + " of " + batches;
            progress.accept("Asking " + modelName + " to write up " + label + "...");
            try {
                ModelReply reply = model.chat(NotesPrompt.ENTRIES_SYSTEM,
                        NotesPrompt.entriesMessage(range.repo(), range.fromTag(), batch, maxBodyChars));
                addThinking(thinking, "Lines for " + label, reply);
                entries.addAll(NotesParser.parseEntries(reply.content(), batch, checks));
            } catch (IOException e) {
                checks.add("Couldn't get lines for " + label + " from the model (" + e.getMessage()
                        + "), so those lines are the PR titles.");
                batch.forEach(pr -> entries.add(Entry.fromTitle(pr)));
            }
        }

        String summary = "";
        if (!entries.isEmpty()) {
            progress.accept("Asking " + modelName + " for the summary...");
            try {
                ModelReply reply = model.chat(NotesPrompt.SUMMARY_SYSTEM, NotesPrompt.summaryMessage(range.repo(), entries));
                addThinking(thinking, "Summary", reply);
                summary = NotesParser.parseSummary(reply.content());
                if (summary.isEmpty()) {
                    checks.add("The model gave no usable summary, so the notes start straight with the changes.");
                }
            } catch (IOException e) {
                checks.add("Couldn't get a summary from the model (" + e.getMessage() + ").");
            }
        }
        return new ReleaseNotes(summary, entries, checks, thinking.toString().strip(), modelName);
    }

    private static void addThinking(StringBuilder thinking, String heading, ModelReply reply) {
        if (reply.hasThinking()) {
            thinking.append("## ").append(heading).append("\n\n").append(reply.thinking().strip()).append("\n\n");
        }
    }
}
