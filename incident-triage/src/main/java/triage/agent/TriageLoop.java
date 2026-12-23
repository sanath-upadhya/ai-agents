package triage.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import triage.llm.ChatModel;
import triage.llm.ModelTurn;
import triage.llm.ToolCall;
import triage.logs.LogStore;
import triage.report.Report;
import triage.report.ReportChecker;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The agent loop: the model picks a tool, the program runs it, the model reads the answer and
 * picks the next one, until it hands in a report.
 *
 * <pre>
 *   overview ──> model ──> tool call? ──yes──> run tool (read-only) ──> answer back to model ──┐
 *                  ^                                                                            │
 *                  └────────────────────────────────────────────────────────────────────────────┘
 *                         └─ submit_report ──> program checks the cited lines ──> report
 * </pre>
 *
 * Guard rails, because a 27B model on a laptop is good but not perfect:
 * <ul>
 *   <li>A step limit. When it runs out, the model gets one last turn where the only tool is
 *       submit_report.</li>
 *   <li>If the model answers in plain text instead of calling a tool, it's nudged once.</li>
 *   <li>When the conversation nears the model's context size, older tool answers are replaced
 *       by a short note, so Ollama doesn't silently cut off the start of the conversation
 *       (where the instructions are).</li>
 * </ul>
 */
public class TriageLoop {

    private static final String TRIMMED = "[Older tool answer removed to save room. Run the tool again if you need it.]";

    private final ObjectMapper json = new ObjectMapper();
    private final ChatModel model;
    private final int maxSteps;
    private final int contextTokens;
    private final Consumer<String> progress;
    private final Consumer<String> thinkingOut;

    /**
     * @param progress    where to print one line per step (stderr in real use)
     * @param thinkingOut where to print the model's thinking each step, or null to keep it quiet
     */
    public TriageLoop(ChatModel model, int maxSteps, int contextTokens, Consumer<String> progress, Consumer<String> thinkingOut) {
        this.model = model;
        this.maxSteps = maxSteps;
        this.contextTokens = contextTokens;
        this.progress = progress;
        this.thinkingOut = thinkingOut;
    }

    /** The report, plus every step for the trace file. */
    public record Outcome(Report report, List<Step> steps) {
    }

    public Outcome run(LogStore store, Tools tools, String alert, Instant from, Instant to, List<String> notes)
            throws IOException, InterruptedException {
        List<ObjectNode> messages = new ArrayList<>();
        messages.add(message("system", TriagePrompt.SYSTEM));
        messages.add(message("user", tools.overview(alert, from, to)
                + "\nInvestigate with the tools, then call submit_report."));

        ArrayNode allTools = tools.definitions();
        List<Step> steps = new ArrayList<>();
        List<String> runNotes = new ArrayList<>(notes);
        boolean nudged = false;
        String lastText = "";

        for (int step = 1; step <= maxSteps; step++) {
            ModelTurn turn = model.chat(messages, allTools);
            messages.add(turn.message());
            showThinking(step, turn);
            lastText = turn.content().isBlank() ? lastText : turn.content();

            if (turn.toolCalls().isEmpty()) {
                steps.add(new Step(step, turn.thinking(), turn.content(), null, null, null));
                if (nudged) {
                    progress.accept("  Step " + step + ": the model answered in text again, so it stops here.");
                    runNotes.add("Used " + step + " of " + maxSteps + " steps.");
                    return new Outcome(ReportChecker.unfinished(lastText, runNotes), steps);
                }
                progress.accept("  Step " + step + ": the model answered in text; asking it to use the tools.");
                messages.add(message("user", TriagePrompt.NUDGE));
                nudged = true;
                continue;
            }

            for (ToolCall call : turn.toolCalls()) {
                if (Tools.SUBMIT_REPORT.equals(call.name())) {
                    progress.accept("  Step " + step + ": report handed in.");
                    steps.add(new Step(step, turn.thinking(), turn.content(), call.name(), call.arguments(), null));
                    runNotes.add("Used " + step + " of " + maxSteps + " steps.");
                    return new Outcome(ReportChecker.check(call.arguments(), store, tools.seenLineIds(), runNotes), steps);
                }
                String result = tools.run(call.name(), call.arguments());
                progress.accept("  Step " + step + ": " + call.name() + " " + compact(call) + " -> " + firstLine(result));
                steps.add(new Step(step, turn.thinking(), turn.content(), call.name(), call.arguments(), result));
                messages.add(toolMessage(call, result));
            }
            trimIfNeeded(messages, turn.promptTokens());
        }

        // Out of steps: one last turn where handing in the report is the only option.
        progress.accept("  Out of steps; asking for the report.");
        messages.add(message("user", TriagePrompt.OUT_OF_STEPS));
        ModelTurn last = model.chat(messages, tools.reportOnly());
        showThinking(maxSteps + 1, last);
        runNotes.add("Used all " + maxSteps + " steps; the report was asked for at the end.");
        for (ToolCall call : last.toolCalls()) {
            if (Tools.SUBMIT_REPORT.equals(call.name())) {
                steps.add(new Step(maxSteps + 1, last.thinking(), last.content(), call.name(), call.arguments(), null));
                return new Outcome(ReportChecker.check(call.arguments(), store, tools.seenLineIds(), runNotes), steps);
            }
        }
        steps.add(new Step(maxSteps + 1, last.thinking(), last.content(), null, null, null));
        return new Outcome(ReportChecker.unfinished(last.content().isBlank() ? lastText : last.content(), runNotes), steps);
    }

    /**
     * Ollama doesn't fail when a conversation is longer than num_ctx: it drops the oldest part,
     * which is where the instructions live. So once the conversation passes 70% of the context,
     * the oldest tool answers (all but the last two) are swapped for a short note.
     */
    void trimIfNeeded(List<ObjectNode> messages, int promptTokens) {
        int used = promptTokens > 0 ? promptTokens : estimateTokens(messages);
        if (used < contextTokens * 0.7) {
            return;
        }
        List<ObjectNode> toolMsgs = messages.stream().filter(m -> "tool".equals(m.path("role").asText())).toList();
        int trimmed = 0;
        for (int i = 0; i < toolMsgs.size() - 2; i++) {
            ObjectNode m = toolMsgs.get(i);
            if (!TRIMMED.equals(m.path("content").asText())) {
                m.put("content", TRIMMED);
                trimmed++;
            }
        }
        if (trimmed > 0) {
            progress.accept("  (Conversation near the model's limit: removed " + trimmed + " older tool answers.)");
        }
    }

    static int estimateTokens(List<ObjectNode> messages) {
        int chars = 0;
        for (ObjectNode m : messages) {
            chars += m.toString().length();
        }
        return chars / 4; // rough: about 4 characters per token for English and logs
    }

    private void showThinking(int step, ModelTurn turn) {
        if (thinkingOut != null && !turn.thinking().isBlank()) {
            thinkingOut.accept("\n--- Step " + step + " thinking ---\n" + turn.thinking() + "\n");
        }
    }

    private ObjectNode message(String role, String content) {
        return json.createObjectNode().put("role", role).put("content", content);
    }

    private ObjectNode toolMessage(ToolCall call, String result) {
        ObjectNode m = message("tool", result);
        m.put("tool_name", call.name());
        if (call.id() != null && !call.id().isBlank()) {
            m.put("tool_call_id", call.id());
        }
        return m;
    }

    private static String compact(ToolCall call) {
        String s = call.arguments().toString();
        return s.length() > 100 ? s.substring(0, 100) + "...}" : s;
    }

    private static String firstLine(String s) {
        String first = s.strip().split("\n", 2)[0];
        return first.length() > 90 ? first.substring(0, 90) + "..." : first;
    }
}
