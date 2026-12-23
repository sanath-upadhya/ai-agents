package qa.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import qa.index.CodeIndex;
import qa.llm.ChatModel;
import qa.llm.ChatReply;
import qa.llm.ToolCall;
import qa.search.Hit;
import qa.search.HybridSearch;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The agent loop: retrieve, let the model look around with tools, answer, check the answer.
 *
 * <pre>
 *   question ──> search (keywords + meaning) ──> model gets the top pieces
 *                                                   │
 *                       ┌───── tool call? ◄─────────┘
 *                       │ yes: run search_code / find_text / read_file / list_files,
 *                       │      give the result back, ask again (at most maxSteps times)
 *                       │ no:  that's the answer
 *                       ▼
 *               check every file:line ──> answer + Sources
 * </pre>
 *
 * Unlike pr-reviewer, which knows everything the model needs up front, here the model decides
 * what to read next: the first search rarely holds the whole answer, and following a call into
 * another file is exactly what a person does when they ask "where is X handled?".
 *
 * The first search is done by the program, not the model, so even a model that is weak at
 * calling tools starts with the right code in front of it. If the model can't call tools at
 * all, the agent says so and answers from that first search.
 *
 * In chat mode the agent remembers earlier questions and answers (not the tool results, which
 * would fill the model's context quickly), so follow-ups like "and where is it tested?" work.
 */
public final class QaAgent {

    private static final int HISTORY_TURNS = 4;

    private final ObjectMapper json = new ObjectMapper();
    private final ChatModel model;
    private final CodeIndex index;
    private final HybridSearch search;
    private final CodeTools tools;
    private final Optional<RepoLinks> links;
    private final int maxSteps;
    private final int seedResults;
    private final Consumer<String> progress;
    private final List<ObjectNode> history = new ArrayList<>();
    private boolean toolsSupported = true;

    public QaAgent(ChatModel model, CodeIndex index, HybridSearch search, int maxSteps, int seedResults,
                   Consumer<String> progress) {
        this.model = model;
        this.index = index;
        this.search = search;
        this.tools = new CodeTools(index, search);
        this.links = RepoLinks.detect(Path.of(index.root()));
        this.maxSteps = Math.max(0, maxSteps);
        this.seedResults = Math.max(1, seedResults);
        this.progress = progress;
    }

    public Answer ask(String question) throws IOException, InterruptedException {
        List<Hit> seed = search.search(question, seedResults);
        progress.accept("  searched: " + seed.size() + " pieces to start from");
        String repoName = Path.of(index.root()).getFileName() == null ? index.root() : Path.of(index.root()).getFileName().toString();

        List<String> steps = new ArrayList<>();
        String finalText = null;
        List<ObjectNode> messages = start(repoName, question, seed);
        ArrayNode toolDefs = toolsSupported ? tools.definitions() : null;

        for (int step = 0; step <= maxSteps && finalText == null; step++) {
            boolean lastChance = step == maxSteps;
            if (lastChance && toolDefs != null && !steps.isEmpty()) {
                messages.add(message("user", Prompt.OUT_OF_STEPS));
            }
            ChatReply reply;
            try {
                reply = model.chat(messages, lastChance ? null : toolDefs);
            } catch (ChatModel.ToolsNotSupported e) {
                progress.accept("  This model can't call tools, so it will answer from the first search only.");
                toolsSupported = false;
                toolDefs = null;
                messages = start(repoName, question, seed);
                reply = model.chat(messages, null);
            }
            if (!reply.wantsTools() || toolDefs == null || lastChance) {
                finalText = reply.content();
                break;
            }
            messages.add(reply.message());
            for (ToolCall call : reply.toolCalls()) {
                String desc = CodeTools.describe(call);
                steps.add(desc);
                progress.accept("  step " + steps.size() + ": " + desc);
                messages.add(json.createObjectNode().put("role", "tool").put("tool_name", call.name())
                        .put("content", tools.run(call)));
            }
        }
        if (finalText == null || finalText.isBlank()) {
            throw new IOException("The model gave no answer. Try again, or try another model with --model.");
        }

        Citations.Checked checked = Citations.check(finalText, index, tools::resolve, links);
        remember(question, checked.text());
        return new Answer(question, checked.text(), checked.citations(), steps, toolsSupported);
    }

    private List<ObjectNode> start(String repoName, String question, List<Hit> seed) {
        List<ObjectNode> messages = new ArrayList<>();
        messages.add(message("system", Prompt.system(repoName, toolsSupported)));
        messages.addAll(history);
        messages.add(message("user", Prompt.question(question, CodeTools.formatHits(seed))));
        return messages;
    }

    private void remember(String question, String answer) {
        history.add(message("user", "Question: " + question));
        history.add(message("assistant", answer));
        while (history.size() > HISTORY_TURNS * 2) {
            history.remove(0);
            history.remove(0);
        }
    }

    private ObjectNode message(String role, String content) {
        return json.createObjectNode().put("role", role).put("content", content);
    }
}
