package triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import triage.agent.Step;
import triage.agent.TimeArgs;
import triage.agent.Tools;
import triage.agent.TriageLoop;
import triage.llm.ChatModel;
import triage.llm.OllamaChat;
import triage.logs.LogLine;
import triage.logs.LogParser;
import triage.logs.LogStore;
import triage.logs.Redactor;
import triage.report.ReportFormatter;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads server logs after an alert and writes a likely root cause with fix steps.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.args="--alert 'Hold'em 5xx above 5%' samples/holdem-db-disk-full.log"
 *   docker compose logs --since 1h --no-color | mvn -q compile exec:java -Dexec.args="-"
 * </pre>
 *
 * It only reads. It never runs a fix, and never connects to a server: you hand it the logs.
 */
public class TriageAgent {

    private static final String USAGE = """
            Usage: incident-triage [options] <log file>... | -
              -                   read logs from standard input (pipe `docker compose logs --no-color` in)
              --alert TEXT        what fired, for example "holdem 5xx rate above 5%%"
              --since TIME        only lines at or after TIME (2026-12-21T03:00:00Z; no zone means UTC)
              --until TIME        only lines at or before TIME
              --last DURATION     only the last 30m, 2h, 1d... before the newest line
              --model NAME        Ollama model for this run (default: TRIAGE_MODEL or %s)
              --show-thinking     print the model's thinking for each step
              --overview          print what the agent would start from, without calling the model
              --out DIR           where to save the report and trace (default: reports)
            """.formatted(Settings.DEFAULT_MODEL);

    public static void main(String[] args) {
        try {
            System.exit(run(args));
        } catch (IOException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.exit(130);
        }
    }

    static int run(String[] args) throws IOException, InterruptedException {
        return run(args, Settings.fromEnv(), null);
    }

    /** @param modelOverride a model to use instead of Ollama (tests), or null */
    static int run(String[] args, Settings settings, ChatModel modelOverride) throws IOException, InterruptedException {
        Options o;
        try {
            o = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage() + "\n\n" + USAGE);
            return 2;
        }
        if (o.help) {
            System.out.println(USAGE);
            return 0;
        }
        if (o.model != null) {
            settings = settings.withModel(o.model);
        }

        Redactor redactor = new Redactor();
        LogParser parser = new LogParser(redactor);
        List<LogLine> lines = new ArrayList<>();
        for (String input : o.inputs) {
            if (input.equals("-")) {
                lines.addAll(parser.parse(new InputStreamReader(System.in, StandardCharsets.UTF_8), "stdin"));
            } else {
                Path path = Path.of(input);
                if (!Files.isRegularFile(path)) {
                    throw new IOException("No such log file: " + input);
                }
                try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    lines.addAll(parser.parse(r, sourceName(path)));
                }
            }
        }
        LogStore all = new LogStore(lines);
        Instant from = o.since;
        Instant to = o.until;
        if (o.last != null && all.lastTime() != null) {
            to = to == null ? all.lastTime() : to;
            from = to.minus(o.last);
        }
        LogStore store = all.window(from, to);
        if (store.size() == 0) {
            throw new IOException("No log lines to look at" + (all.size() > 0 ? " in that time window." : "."));
        }

        Tools tools = new Tools(store, settings.maxToolChars());
        if (o.overview) {
            System.out.println(tools.overview(o.alert, from, to));
            return 0;
        }

        List<String> notes = new ArrayList<>();
        notes.add("Read " + store.size() + " log lines from " + String.join(", ", o.inputs) + ".");
        if (redactor.maskedCount() > 0) {
            notes.add("Masked " + redactor.maskedCount() + " secrets or email addresses before the model saw the logs.");
        }

        System.err.println("Triaging " + store.size() + " log lines with " + settings.model() + " (up to "
                + settings.maxSteps() + " steps)...");
        ChatModel model = modelOverride != null ? modelOverride : new OllamaChat(settings);
        TriageLoop loop = new TriageLoop(model, settings.maxSteps(), settings.contextTokens(), System.err::println,
                o.showThinking ? System.err::print : null);
        TriageLoop.Outcome outcome = loop.run(store, tools, o.alert, from, to, notes);

        Instant now = Instant.now();
        String title = o.alert != null && !o.alert.isBlank() ? o.alert : String.join(", ", o.inputs);
        String report = ReportFormatter.markdown(outcome.report(), title, settings.model(), now);
        System.out.println(report);

        Path outDir = Path.of(o.outDir);
        Files.createDirectories(outDir);
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(now);
        Path reportFile = outDir.resolve("triage_" + stamp + ".md");
        Path traceFile = outDir.resolve("triage_" + stamp + "_trace.md");
        Files.writeString(reportFile, report);
        Files.writeString(traceFile, trace(title, settings.model(), outcome.steps()));
        System.err.println("Saved " + reportFile + " and " + traceFile);
        return outcome.report().complete() ? 0 : 3;
    }

    /** Every step the model took, with its thinking, so you can see how it got to its answer. */
    static String trace(String title, String model, List<Step> steps) {
        ObjectMapper json = new ObjectMapper();
        StringBuilder sb = new StringBuilder("# Trace: " + title + "\n\nModel: `" + model + "`\n\n");
        for (Step s : steps) {
            sb.append("## Step ").append(s.number()).append(s.tool() == null ? "" : ": " + s.tool()).append("\n\n");
            if (!s.thinking().isBlank()) {
                sb.append("**Thinking**\n\n").append(quote(s.thinking())).append("\n\n");
            }
            if (!s.text().isBlank()) {
                sb.append("**Wrote**\n\n").append(quote(s.text())).append("\n\n");
            }
            if (s.args() != null) {
                try {
                    sb.append("**Called** `").append(s.tool()).append("` with\n\n```json\n")
                            .append(json.writerWithDefaultPrettyPrinter().writeValueAsString(s.args())).append("\n```\n\n");
                } catch (IOException e) {
                    sb.append("**Called** `").append(s.tool()).append("` with ").append(s.args()).append("\n\n");
                }
            }
            if (s.result() != null) {
                String result = s.result().length() > 3000 ? s.result().substring(0, 3000) + "\n[...]" : s.result();
                sb.append("**Tool answered**\n\n```\n").append(result.replace("```", "'''")).append("\n```\n\n");
            }
        }
        return sb.toString();
    }

    private static String quote(String text) {
        return "> " + text.strip().replace("\n", "\n> ");
    }

    private static String sourceName(Path path) {
        String name = path.getFileName().toString();
        return name.replaceFirst("\\.(log|txt|out|json|jsonl)$", "");
    }

    /** The command line, read once. */
    static final class Options {
        final List<String> inputs = new ArrayList<>();
        String alert;
        Instant since;
        Instant until;
        Duration last;
        String model;
        boolean showThinking;
        boolean overview;
        boolean help;
        String outDir = "reports";

        private static final Pattern DURATION = Pattern.compile("^(\\d+)([smhd])$");

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                switch (a) {
                    case "--alert" -> o.alert = value(args, ++i, a);
                    case "--since" -> o.since = time(value(args, ++i, a), a);
                    case "--until" -> o.until = time(value(args, ++i, a), a);
                    case "--last" -> o.last = duration(value(args, ++i, a));
                    case "--model" -> o.model = value(args, ++i, a);
                    case "--out" -> o.outDir = value(args, ++i, a);
                    case "--show-thinking" -> o.showThinking = true;
                    case "--overview" -> o.overview = true;
                    case "-h", "--help" -> o.help = true;
                    default -> {
                        if (a.startsWith("--")) {
                            throw new IllegalArgumentException("Unknown option " + a);
                        }
                        o.inputs.add(a);
                    }
                }
            }
            if (o.inputs.isEmpty() && !o.help) {
                throw new IllegalArgumentException("Give at least one log file, or - to read from standard input.");
            }
            return o;
        }

        private static String value(String[] args, int i, String flag) {
            if (i >= args.length) {
                throw new IllegalArgumentException(flag + " needs a value.");
            }
            return args[i];
        }

        private static Instant time(String s, String flag) {
            Instant t = TimeArgs.parse(s);
            if (t == null) {
                throw new IllegalArgumentException(flag + " should be a time like 2026-12-21T03:00:00Z, not \"" + s + "\".");
            }
            return t;
        }

        static Duration duration(String s) {
            Matcher m = DURATION.matcher(s.trim());
            if (!m.matches()) {
                throw new IllegalArgumentException("--last should look like 30m, 2h or 1d, not \"" + s + "\".");
            }
            long n = Long.parseLong(m.group(1));
            return switch (m.group(2)) {
                case "s" -> Duration.ofSeconds(n);
                case "m" -> Duration.ofMinutes(n);
                case "h" -> Duration.ofHours(n);
                default -> Duration.ofDays(n);
            };
        }
    }
}
