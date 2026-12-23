package triage.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import triage.logs.Level;
import triage.logs.LogLine;
import triage.logs.LogStore;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The tools the model may call, and the code that answers them.
 *
 * Every tool only reads the logs that were loaded into memory. There is no tool that runs a
 * command, opens a file, calls the network or changes a server, so however the model is
 * steered (including by text planted in a log line), the worst it can do is read logs.
 *
 * Answers are plain text, kept short ({@code maxChars}), because a small model reads best
 * when it isn't flooded.
 */
public class Tools {

    public static final String SUBMIT_REPORT = "submit_report";
    private static final int LINE_CHARS = 300;
    /** The line's own timestamp, dropped from what the model sees because the normalized time is shown first. */
    private static final java.util.regex.Pattern LEADING_TIME = java.util.regex.Pattern.compile(
            "^\\[?\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?\\s?(?:Z|[+-]\\d{2}:?\\d{2}|UTC|GMT)?\\]?\\s*");

    private final ObjectMapper json = new ObjectMapper();
    private final LogStore store;
    private final int maxChars;
    /** Every line number the model has been shown, so the report can tell checked evidence from guesses. */
    private final Set<Integer> seen = new HashSet<>();

    public Tools(LogStore store, int maxChars) {
        this.store = store;
        this.maxChars = maxChars;
    }

    public Set<Integer> seenLineIds() {
        return seen;
    }

    /** Marks lines as shown to the model (the overview shows some before any tool runs). */
    public void markSeen(List<LogLine> lines) {
        lines.forEach(l -> seen.add(l.id()));
    }

    /** All tools, as the JSON schemas Ollama passes to the model. */
    public ArrayNode definitions() {
        ArrayNode tools = json.createArrayNode();
        tools.add(tool("list_services",
                "List each service or log file with its line, warning and error counts and the time range it covers.",
                props()));
        tools.add(tool("error_summary",
                "Group warning-or-worse lines that say the same thing (numbers and ids blanked out), most common first, "
                        + "with counts, first and last time seen, and an example line number.",
                props()
                        .<ObjectNode>set("service", str("Only this service (optional)."))
                        .<ObjectNode>set("min_level", enumOf("Least serious level to include. Default WARN.", "WARN", "ERROR", "FATAL"))
                        .<ObjectNode>set("limit", num("How many groups to return. Default 15."))));
        tools.add(tool("search_logs",
                "Find log lines matching a regular expression (case-insensitive). Returns line numbers you can cite and "
                        + "pass to get_context.",
                props()
                        .<ObjectNode>set("pattern", str("Regular expression, for example \"timeout|refused\"."))
                        .<ObjectNode>set("service", str("Only this service (optional)."))
                        .<ObjectNode>set("min_level", enumOf("Only lines at least this serious (optional).", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"))
                        .<ObjectNode>set("from", str("Only lines at or after this time, ISO-8601 like 2026-12-21T03:10:00Z (optional)."))
                        .<ObjectNode>set("to", str("Only lines at or before this time (optional)."))
                        .<ObjectNode>set("limit", num("Most lines to return. Default 30.")),
                "pattern"));
        tools.add(tool("get_context",
                "Show the lines just before and after one line, from the same service. Use it to see what led up to an "
                        + "error, or the whole stack trace under it.",
                props()
                        .<ObjectNode>set("line", num("The line number, from search_logs or error_summary."))
                        .<ObjectNode>set("before", num("Lines before. Default 10."))
                        .<ObjectNode>set("after", num("Lines after. Default 10.")),
                "line"));
        tools.add(tool("timeline",
                "Count lines, warnings and errors per slice of time, to see when trouble started and whether a service "
                        + "went quiet. Optionally also count lines matching a pattern.",
                props()
                        .<ObjectNode>set("service", str("Only this service (optional)."))
                        .<ObjectNode>set("pattern", str("Also count lines matching this regular expression (optional)."))));
        tools.add(submitReportDefinition());
        return tools;
    }

    /** Only the report tool: offered when the model is out of steps and has to finish. */
    public ArrayNode reportOnly() {
        ArrayNode tools = json.createArrayNode();
        tools.add(submitReportDefinition());
        return tools;
    }

    private ObjectNode submitReportDefinition() {
        ObjectNode evidenceItem = json.createObjectNode();
        evidenceItem.put("type", "object");
        evidenceItem.putObject("properties")
                .<ObjectNode>set("line", num("Line number of a log line you read."))
                .set("why", str("What this line shows, in one sentence."));
        evidenceItem.putArray("required").add("line").add("why");
        ObjectNode evidence = json.createObjectNode().put("type", "array")
                .put("description", "The log lines that support the root cause. Cite only lines you have read.");
        evidence.set("items", evidenceItem);

        return tool(SUBMIT_REPORT,
                "Finish the investigation and hand in your report. Call this once, at the end.",
                props()
                        .<ObjectNode>set("summary", str("What happened, in two or three plain sentences."))
                        .<ObjectNode>set("root_cause", str("The most likely root cause, as specifically as the logs allow."))
                        .<ObjectNode>set("confidence", enumOf("How sure you are, given the evidence.", "high", "medium", "low"))
                        .<ObjectNode>set("evidence", evidence)
                        .<ObjectNode>set("timeline", strArray("Key moments in order, each starting with its time."))
                        .<ObjectNode>set("fix_steps", strArray("Steps a person should take to fix it, in order. You do not run them."))
                        .<ObjectNode>set("next_checks", strArray("What to check that the logs couldn't answer.")),
                "summary", "root_cause", "confidence", "evidence", "fix_steps");
    }

    /**
     * Runs one tool call and returns its answer as text for the model. Mistakes (a missing
     * argument, an unknown tool) come back as text too, so the model can correct itself.
     */
    public String run(String name, JsonNode args) {
        try {
            String out = switch (name) {
                case "list_services" -> listServices();
                case "error_summary" -> errorSummary(text(args, "service"),
                        levelOr(text(args, "min_level"), Level.WARN), intOr(args, "limit", 15, 50));
                case "search_logs" -> search(args);
                case "get_context" -> context(args);
                case "timeline" -> timeline(text(args, "service"), text(args, "pattern"));
                default -> "Error: there is no tool named \"" + name + "\". The tools are list_services, error_summary, "
                        + "search_logs, get_context, timeline and submit_report.";
            };
            return cap(out);
        } catch (IllegalArgumentException e) {
            return "Error: " + e.getMessage();
        }
    }

    /** Short text shown before the first step: what was loaded, and the biggest error groups. */
    public String overview(String alert, Instant from, Instant to) {
        StringBuilder sb = new StringBuilder();
        sb.append("Alert: ").append(alert == null || alert.isBlank() ? "(none given; find what went wrong)" : alert).append("\n");
        sb.append("Logs loaded: ").append(store.size()).append(" lines, ")
                .append(time(store.firstTime())).append(" to ").append(time(store.lastTime())).append(" (UTC)");
        if (from != null || to != null) {
            sb.append(", limited to ").append(from == null ? "start" : time(from)).append(" .. ").append(to == null ? "end" : time(to));
        }
        sb.append("\n\n").append(listServices()).append("\n");
        sb.append(errorSummary(null, Level.WARN, 10));
        List<LogLine> first = store.earliest(Level.ERROR, 5);
        if (!first.isEmpty()) {
            sb.append("\nEarliest ERROR-or-worse lines:\n");
            appendLines(sb, first);
        }
        return cap(sb.toString());
    }

    private String listServices() {
        StringBuilder sb = new StringBuilder("Services (lines / warnings / errors, time range):\n");
        for (LogStore.ServiceStats s : store.services()) {
            sb.append("- ").append(s.source()).append(": ").append(s.lines()).append(" / ").append(s.warnings())
                    .append(" / ").append(s.errors()).append(", ").append(time(s.first())).append(" to ").append(time(s.last()))
                    .append("\n");
        }
        return sb.toString();
    }

    private String errorSummary(String service, Level minLevel, int limit) {
        List<LogStore.ErrorGroup> groups = store.errorGroups(service, minLevel, limit);
        if (groups.isEmpty()) {
            return "No " + minLevel + "-or-worse lines" + (service == null ? "" : " for " + service) + ".\n";
        }
        StringBuilder sb = new StringBuilder("Most common " + minLevel + "-or-worse messages"
                + (service == null ? "" : " in " + service) + ":\n");
        for (LogStore.ErrorGroup g : groups) {
            sb.append("- ").append(g.count()).append("x ").append(g.level()).append(" [").append(String.join(", ", g.sources()))
                    .append("] first ").append(time(g.first())).append(", last ").append(time(g.last()))
                    .append(", e.g. line #").append(g.exampleId()).append(": ").append(g.signature());
            if (g.exception() != null) {
                sb.append(" -> ").append(g.exception());
            }
            sb.append("\n");
            store.byId(g.exampleId()).ifPresent(l -> seen.add(l.id()));
        }
        return sb.toString();
    }

    private String search(JsonNode args) {
        String pattern = text(args, "pattern");
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("search_logs needs a \"pattern\".");
        }
        String minLevel = text(args, "min_level");
        LogStore.SearchResult r = store.search(pattern, text(args, "service"),
                minLevel == null ? null : levelOr(minLevel, null), instant(args, "from"), instant(args, "to"),
                intOr(args, "limit", 30, 100));
        StringBuilder sb = new StringBuilder();
        if (!r.note().isEmpty()) {
            sb.append(r.note()).append("\n");
        }
        sb.append(r.total()).append(r.total() == 1 ? " line matches" : " lines match");
        if (r.total() > r.lines().size()) {
            sb.append("; showing the first ").append(r.lines().size()).append(". Narrow the search to see others");
        }
        sb.append(".\n");
        appendLines(sb, r.lines());
        return sb.toString();
    }

    private String context(JsonNode args) {
        JsonNode line = args.get("line");
        if (line == null || !line.canConvertToInt() && !line.isTextual()) {
            throw new IllegalArgumentException("get_context needs a \"line\" number.");
        }
        int id = line.isTextual() ? parseLineNumber(line.asText()) : line.asInt();
        if (store.byId(id).isEmpty()) {
            return "There is no line #" + id + ". Line numbers come from search_logs or error_summary.";
        }
        List<LogLine> lines = store.context(id, intOr(args, "before", 10, 60), intOr(args, "after", 10, 60));
        StringBuilder sb = new StringBuilder("Around line #" + id + " (" + store.byId(id).get().source() + " only):\n");
        appendLines(sb, lines);
        return sb.toString();
    }

    private String timeline(String service, String pattern) {
        List<LogStore.Bucket> buckets = store.timeline(service, pattern, 40);
        if (buckets.isEmpty()) {
            return "No timestamped lines" + (service == null ? "" : " for " + service) + ".";
        }
        boolean counting = pattern != null && !pattern.isBlank();
        StringBuilder sb = new StringBuilder("Time (UTC) | lines | warnings | errors" + (counting ? " | matching \"" + pattern + "\"" : "") + "\n");
        for (LogStore.Bucket b : buckets) {
            sb.append(time(b.start())).append(" | ").append(b.lines()).append(" | ").append(b.warnings()).append(" | ").append(b.errors());
            if (counting) {
                sb.append(" | ").append(b.matches());
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private void appendLines(StringBuilder sb, List<LogLine> lines) {
        for (LogLine l : lines) {
            sb.append(format(l)).append("\n");
            seen.add(l.id());
        }
    }

    /** How a line looks to the model: "#812 2026-12-21T03:12:04Z holdem-app ERROR ...". */
    public static String format(LogLine l) {
        String text = l.text().strip();
        if (l.time() != null && !l.continuation()) {
            text = LEADING_TIME.matcher(text).replaceFirst("");
            if (text.startsWith(l.level().name() + " ")) {
                text = text.substring(l.level().name().length() + 1);
            }
        }
        text = text.replaceAll(" {2,}", " ");
        if (text.length() > LINE_CHARS) {
            text = text.substring(0, LINE_CHARS) + "...";
        }
        return "#" + l.id() + " " + time(l.time()) + " " + l.source() + " " + l.level() + (l.continuation() ? " (cont.)" : "")
                + " " + text;
    }

    public static String time(Instant t) {
        return t == null ? "-" : t.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private String cap(String out) {
        if (out.length() <= maxChars) {
            return out;
        }
        return out.substring(0, maxChars) + "\n[Answer cut at " + maxChars + " characters. Narrow the request to see more.]";
    }

    // --- argument helpers -------------------------------------------------------------

    private static String text(JsonNode args, String key) {
        JsonNode v = args == null ? null : args.get(key);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText();
    }

    private static int intOr(JsonNode args, String key, int fallback, int max) {
        JsonNode v = args == null ? null : args.get(key);
        if (v == null || v.isNull()) {
            return fallback;
        }
        int n = v.isTextual() ? parseLineNumber(v.asText()) : v.asInt(fallback);
        return Math.max(0, Math.min(n, max));
    }

    /** Models sometimes write "#812" or "812" as text; both mean line 812. */
    static int parseLineNumber(String s) {
        try {
            return Integer.parseInt(s.trim().replaceFirst("^#", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("\"" + s + "\" isn't a number.");
        }
    }

    private static Level levelOr(String s, Level fallback) {
        if (s == null) {
            return fallback;
        }
        Level l = Level.parse(s);
        return l == Level.UNKNOWN ? fallback : l;
    }

    private static Instant instant(JsonNode args, String key) {
        String s = text(args, key);
        if (s == null) {
            return null;
        }
        Instant t = TimeArgs.parse(s);
        if (t == null) {
            throw new IllegalArgumentException("\"" + key + "\" should be a time like 2026-12-21T03:10:00Z, not \"" + s + "\".");
        }
        return t;
    }

    // --- schema helpers ---------------------------------------------------------------

    private ObjectNode tool(String name, String description, ObjectNode properties, String... required) {
        ObjectNode t = json.createObjectNode().put("type", "function");
        ObjectNode fn = t.putObject("function").put("name", name).put("description", description);
        ObjectNode params = fn.putObject("parameters").put("type", "object");
        params.set("properties", properties);
        ArrayNode req = params.putArray("required");
        for (String r : required) {
            req.add(r);
        }
        return t;
    }

    private ObjectNode props() {
        return json.createObjectNode();
    }

    private ObjectNode str(String description) {
        return json.createObjectNode().put("type", "string").put("description", description);
    }

    private ObjectNode num(String description) {
        return json.createObjectNode().put("type", "integer").put("description", description);
    }

    private ObjectNode strArray(String description) {
        ObjectNode a = json.createObjectNode().put("type", "array").put("description", description);
        a.putObject("items").put("type", "string");
        return a;
    }

    private ObjectNode enumOf(String description, String... values) {
        ObjectNode e = str(description);
        ArrayNode vals = e.putArray("enum");
        for (String v : values) {
            vals.add(v);
        }
        return e;
    }
}
