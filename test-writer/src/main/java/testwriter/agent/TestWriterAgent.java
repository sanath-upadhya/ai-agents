package testwriter.agent;

import testwriter.Settings;
import testwriter.controlplane.ControlPlaneEvents;
import testwriter.llm.AssistantTurn;
import testwriter.llm.ChatMessage;
import testwriter.llm.ChatModel;
import testwriter.llm.ToolCall;
import testwriter.project.Sandbox;
import testwriter.project.TargetClass;
import testwriter.run.TestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The agent loop: the model picks a tool, the program runs it, the result goes back to the
 * model, and round it goes until the tests pass and the agent calls finish, or a limit is hit.
 *
 * <pre>
 *   model ──tool call──▶ Toolbox (checks, then acts) ──result──▶ model ──▶ ...
 * </pre>
 *
 * Unlike pr-review-swarm, which is a fixed pipeline, this is a real tool-calling loop:
 * the model decides what to read, when to run the tests and how to react to failures.
 * The program keeps it honest with limits (test runs, turns, bug reports) and the checks
 * in {@link Toolbox} and {@link TestFileGuard}.
 */
public final class TestWriterAgent {

    private final Settings settings;
    private final ChatModel model;
    private final TestRunner runner;
    private final Consumer<String> log;
    private final boolean showThinking;
    private final ControlPlaneEvents events;
    private final StringBuilder transcript = new StringBuilder();

    public TestWriterAgent(Settings settings, ChatModel model, TestRunner runner, Consumer<String> log, boolean showThinking) {
        this(settings, model, runner, log, showThinking, ControlPlaneEvents.fromEnv());
    }

    TestWriterAgent(Settings settings, ChatModel model, TestRunner runner, Consumer<String> log,
                    boolean showThinking, ControlPlaneEvents events) {
        this.settings = settings;
        this.model = model;
        this.runner = runner;
        this.log = log;
        this.showThinking = showThinking;
        this.events = events;
    }

    /** Everything that happened, step by step, including the model's thinking. Written to transcript.md. */
    public String transcript() {
        return transcript.toString();
    }

    public AgentResult run(Sandbox sandbox, TargetClass target) throws IOException {
        Map<String, String> before = sandbox.fingerprint();
        Toolbox tools = new Toolbox(settings, sandbox, target, runner);
        String source = Files.readString(sandbox.root().resolve(target.sourcePath()), StandardCharsets.UTF_8);
        String pom = Files.isRegularFile(sandbox.root().resolve("pom.xml"))
                ? Files.readString(sandbox.root().resolve("pom.xml"), StandardCharsets.UTF_8) : "";
        Path handWritten = target.existingHandWrittenTest(sandbox.root());

        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(Prompts.system(settings.maxTestRuns(), settings.maxBugReports(), settings.minTests())));
        messages.add(ChatMessage.user(Prompts.firstMessage(target, source, sandbox.mainSources(), handWritten,
                pom.contains("mockito"), settings.maxTestRuns())));
        transcript.append("# Transcript: tests for ").append(target.qualifiedName()).append("\n\n")
                .append("## First message to the model\n\n").append(messages.get(1).content()).append("\n\n");

        Duration modelTime = Duration.ZERO;
        int turns = 0;
        String problem = "";
        boolean modelFailed = false;

        while (turns < settings.maxTurns() && !tools.finished()) {
            turns++;
            AssistantTurn reply;
            Instant start = Instant.now();
            try {
                reply = model.chat(Conversation.forModel(messages, settings.contextTokens()), tools.specs());
            } catch (IOException e) {
                problem = e.getMessage();
                modelFailed = true;
                log.accept("  The model failed: " + problem);
                break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                problem = "Interrupted";
                modelFailed = true;
                break;
            }
            Duration took = Duration.between(start, Instant.now());
            modelTime = modelTime.plus(took);
            record(turns, reply, took);
            events.turn(settings.model(), reply.totalTokens(), reply.promptTokens(),
                    reply.completionTokens(), took.toMillis());

            messages.add(ChatMessage.assistant(reply.content(), reply.toolCalls()));
            if (reply.toolCalls().isEmpty()) {
                if (JavaText.hasFencedClass(reply.content())) {
                    // A model that pastes the file into its reply instead of calling the tool: take the file.
                    String result = executeTool(tools, new ToolCall("write_test_file",
                            com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("content", reply.content())));
                    log.accept("  Turn " + turns + ": wrote the file in its reply (treated as write_test_file) → " + firstLine(result));
                    messages.add(ChatMessage.user("(The program took the Java code in your reply as a write_test_file call.) "
                            + result + "\nNext time, call the tool directly."));
                    transcript.append("**Program:** took the code in the reply as write_test_file → ").append(result).append("\n\n");
                } else {
                    log.accept("  Turn " + turns + ": replied without calling a tool; asked it to use one");
                    messages.add(ChatMessage.user(Prompts.NUDGE));
                }
                continue;
            }
            for (ToolCall call : reply.toolCalls()) {
                String result = executeTool(tools, call);
                messages.add(ChatMessage.tool(call.name(), result));
                log.accept("  Turn " + turns + ": " + describe(call) + " → " + (call.name().equals("read_file") && result.startsWith("1: ")
                        ? result.lines().count() + " lines" : firstLine(result)));
                transcript.append("**").append(call.name()).append("** ").append(shortArgs(call)).append("\n\n```\n")
                        .append(result.length() > 4000 ? result.substring(0, 4000) + "\n..." : result).append("\n```\n\n");
                if (tools.finished()) {
                    break;
                }
            }
            if (tools.outOfRuns() && !tools.green()) {
                problem = "Used all " + settings.maxTestRuns() + " test runs without getting every test to pass.";
                break;
            }
        }
        if (problem.isEmpty() && !tools.finished() && !tools.green() && turns >= settings.maxTurns()) {
            problem = "Used all " + settings.maxTurns() + " turns without getting every test to pass.";
        }

        Map<String, String> after = sandbox.fingerprint();
        List<String> changed = new ArrayList<>();
        for (String file : before.keySet()) {
            if (!before.get(file).equals(after.get(file))) {
                changed.add(file);
            }
        }
        after.keySet().stream().filter(f -> !before.containsKey(f)).forEach(changed::add);

        AgentResult.Status status;
        if (tools.currentSource() == null) {
            status = modelFailed ? AgentResult.Status.MODEL_ERROR : AgentResult.Status.NO_TEST_FILE;
            if (problem.isEmpty()) {
                problem = "The agent never saved a test file.";
            }
        } else if (tools.green()) {
            status = AgentResult.Status.PASSED;
            problem = "";
        } else {
            status = modelFailed ? AgentResult.Status.MODEL_ERROR : AgentResult.Status.NOT_PASSING;
            if (problem.isEmpty()) {
                problem = tools.lastRun() == null ? "The tests were never run." : "The latest version didn't pass: " + tools.lastRun().headline() + ".";
            }
        }
        return new AgentResult(status, tools.finished(), tools.summary(), tools.currentSource(), tools.runs(),
                tools.versionCount(), tools.rejectedWrites(), tools.bugReports(), tools.removedTests(), turns,
                modelTime, problem, changed);
    }

    /**
     * One tool call through the control-plane seam: emit the call, refuse
     * tools this run was not granted (default-deny; the denial is the tool
     * result and the loop continues), otherwise execute and emit the outcome.
     * Standalone, {@code granted} is always true and nothing is emitted.
     */
    private String executeTool(Toolbox tools, ToolCall call) {
        events.toolCall(call.name(), null);
        if (!events.granted(call.name())) {
            String denial = "Denied by the control plane: tool '" + call.name()
                    + "' was not granted to this run. Use a granted tool instead.";
            events.toolResult(call.name(), "denied: not granted");
            return denial;
        }
        String result = tools.execute(call);
        events.toolResult(call.name(), firstLine(result));
        return result;
    }

    private void record(int turn, AssistantTurn reply, Duration took) {
        transcript.append("## Turn ").append(turn).append(" (model took ").append(took.toSeconds()).append(" s)\n\n");
        if (!reply.thinking().isBlank()) {
            transcript.append("<details><summary>Thinking</summary>\n\n").append(reply.thinking()).append("\n\n</details>\n\n");
            if (showThinking) {
                log.accept("\n--- Model thinking (turn " + turn + ") ---\n" + reply.thinking() + "\n--- End of thinking ---");
            }
        }
        if (!reply.content().isBlank()) {
            transcript.append("**Model said:** ").append(reply.content()).append("\n\n");
        }
    }

    private static String describe(ToolCall call) {
        return switch (call.name()) {
            case "read_file" -> "read " + call.arg("path");
            case "list_files" -> "listed " + (call.arg("dir").isBlank() ? "." : call.arg("dir"));
            case "write_test_file" -> "wrote the test file";
            case "run_tests" -> "ran the tests";
            case "report_bug" -> "reported a suspected bug in " + call.arg("test_method");
            case "finish" -> "finish";
            default -> "called " + call.name();
        };
    }

    private static String shortArgs(ToolCall call) {
        if (call.name().equals("write_test_file")) {
            return "\n\n```java\n" + call.arg("content").strip() + "\n```";
        }
        String args = call.arguments().toString();
        return args.equals("{}") ? "" : "`" + (args.length() > 300 ? args.substring(0, 300) + "..." : args) + "`";
    }

    private static String firstLine(String text) {
        String line = text.strip().split("\\R", 2)[0];
        return line.length() > 160 ? line.substring(0, 157) + "..." : line;
    }
}
