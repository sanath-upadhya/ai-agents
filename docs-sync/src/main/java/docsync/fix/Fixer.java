package docsync.fix;

import docsync.controlplane.ControlPlaneEvents;
import docsync.find.Candidate;
import docsync.find.ChangeAnalysis;
import docsync.find.MarkdownSections;
import docsync.llm.ChatModel;
import docsync.llm.ModelReply;
import docsync.llm.OllamaUnreachable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The model's half of the work: for each doc block the program picked, ask whether the change
 * made it wrong and how to fix it, check the proposed edits, and give the model one more try
 * with the reasons if the checks refused them.
 */
public class Fixer {

    private final ChatModel model;
    private final ChangeAnalysis analysis;
    private final String compared;
    private final List<String> changedFiles;
    private final Consumer<String> log;
    private final ControlPlaneEvents events;
    private final String modelName;

    public Fixer(ChatModel model, ChangeAnalysis analysis, String compared, List<String> changedFiles, Consumer<String> log) {
        this(model, analysis, compared, changedFiles, log, ControlPlaneEvents.fromEnv(), null);
    }

    public Fixer(ChatModel model, ChangeAnalysis analysis, String compared, List<String> changedFiles,
                 Consumer<String> log, String modelName) {
        this(model, analysis, compared, changedFiles, log, ControlPlaneEvents.fromEnv(), modelName);
    }

    Fixer(ChatModel model, ChangeAnalysis analysis, String compared, List<String> changedFiles,
          Consumer<String> log, ControlPlaneEvents events, String modelName) {
        this.model = model;
        this.analysis = analysis;
        this.compared = compared;
        this.changedFiles = List.copyOf(changedFiles);
        this.log = log;
        this.events = events;
        this.modelName = modelName;
    }

    /** Ask the model, metering the turn and its real token usage for the control plane. */
    private ModelReply ask(String system, String user) throws IOException, InterruptedException {
        events.toolCall("check_candidate", null);
        long started = System.nanoTime();
        ModelReply reply = model.ask(system, user);
        events.turn(modelName, reply.totalTokens(), reply.promptTokens(), reply.completionTokens(),
                (System.nanoTime() - started) / 1_000_000);
        return reply;
    }

    /**
     * @param candidates the blocks to check, in order
     * @param fileText   gives the current text of a file (LF line endings), by path
     */
    public List<Outcome> run(List<Candidate> candidates, Function<String, String> fileText)
            throws IOException, InterruptedException {
        List<String> gone = analysis.gone().stream().map(ChangeAnalysis.Gone::name).toList();
        List<Outcome> out = new ArrayList<>();
        int i = 0;
        for (Candidate c : candidates) {
            i++;
            log.accept("  [" + i + "/" + candidates.size() + "] " + c.where());
            long t0 = System.nanoTime();
            Outcome o = check(c, fileText.apply(c.path()), gone);
            long secs = Math.round((System.nanoTime() - t0) / 1e9);
            log.accept("        -> " + describe(o) + " (" + secs + " s)");
            out.add(o);
        }
        return out;
    }

    Outcome check(Candidate c, String text, List<String> gone) throws IOException, InterruptedException {
        String block = MarkdownSections.slice(text, c.startLine(), c.endLine());
        String user = Prompts.user(c, block, analysis, compared, changedFiles);
        StringBuilder thinking = new StringBuilder();
        try {
            ModelReply reply = ask(Prompts.SYSTEM, user);
            thinking.append(reply.thinking());
            Optional<Verdict> verdict = ReplyParser.parse(reply.content());
            if (verdict.isEmpty()) {
                reply = ask(Prompts.SYSTEM, Prompts.retryUnreadable(user, reply.content()));
                appendThinking(thinking, reply.thinking());
                verdict = ReplyParser.parse(reply.content());
            }
            if (verdict.isEmpty()) {
                return fallback(c, block, "The model's answer couldn't be read, twice.", List.of(), thinking);
            }
            Verdict v = verdict.get();
            if (!v.stale()) {
                if (!c.facts().isEmpty()) {
                    return new Outcome(c, Outcome.Status.NEEDS_A_PERSON,
                            "The model thinks it's fine (" + v.reason() + "), but the program found a mistake it can prove.",
                            block, block, List.of(), List.of(), thinking.toString());
                }
                return new Outcome(c, Outcome.Status.UP_TO_DATE, v.reason(), block, block, List.of(), List.of(),
                        thinking.toString());
            }
            if (v.edits().isEmpty()) {
                return new Outcome(c, Outcome.Status.NEEDS_A_PERSON, v.reason(), block, block, List.of(), List.of(),
                        thinking.toString());
            }
            EditGuard.Result r = EditGuard.check(c, text, v.edits(), gone);
            List<String> refused = new ArrayList<>(r.refused());
            if (!r.refused().isEmpty()) {
                // One more try, with the reasons. The second answer replaces the first.
                ModelReply again = ask(Prompts.SYSTEM, Prompts.retryRefused(user, reply.content(), r.refused()));
                appendThinking(thinking, again.thinking());
                Optional<Verdict> v2 = ReplyParser.parse(again.content());
                if (v2.isPresent() && v2.get().stale() && !v2.get().edits().isEmpty()) {
                    EditGuard.Result r2 = EditGuard.check(c, text, v2.get().edits(), gone);
                    if (r2.applied().size() >= r.applied().size()) {
                        v = v2.get();
                        r = r2;
                        refused.addAll(r2.refused());
                    }
                }
            }
            if (!r.changed()) {
                return new Outcome(c, Outcome.Status.NEEDS_A_PERSON, v.reason(), block, block, List.of(), refused,
                        thinking.toString());
            }
            return new Outcome(c, Outcome.Status.FIXED, v.reason(), block, r.newBlock(), r.applied(), refused,
                    thinking.toString());
        } catch (OllamaUnreachable e) {
            throw e;
        } catch (IOException e) {
            return fallback(c, block, "Couldn't ask the model: " + e.getMessage(), List.of(), thinking);
        }
    }

    private static Outcome fallback(Candidate c, String block, String why, List<String> refused, StringBuilder thinking) {
        // A proven mistake still needs a person even when the model is no help.
        Outcome.Status s = c.facts().isEmpty() ? Outcome.Status.NOT_CHECKED : Outcome.Status.NEEDS_A_PERSON;
        return new Outcome(c, s, why, block, block, List.of(), refused, thinking.toString());
    }

    private static void appendThinking(StringBuilder sb, String more) {
        if (!more.isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("\n\n--- second try ---\n\n");
            }
            sb.append(more);
        }
    }

    private static String describe(Outcome o) {
        return switch (o.status()) {
            case UP_TO_DATE -> "still right";
            case FIXED -> "out of date, fixed with " + o.applied().size() + " edit" + (o.applied().size() == 1 ? "" : "s");
            case NEEDS_A_PERSON -> "out of date, needs a person";
            case NOT_CHECKED -> "not checked: " + o.reason();
        };
    }
}
