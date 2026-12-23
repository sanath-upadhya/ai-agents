package triage.logs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw log text into {@link LogLine}s: who wrote each line, when, and how serious it is.
 *
 * It understands the shapes a small self-hosted stack produces:
 * <ul>
 *   <li>{@code docker compose logs} output, where each line starts with "service-1  | "</li>
 *   <li>Spring Boot and most Java loggers: {@code 2026-12-21T03:12:04.120Z ERROR 1 --- [...] ...}</li>
 *   <li>Postgres: {@code 2026-12-21 03:12:04.120 UTC [57] FATAL:  ...}</li>
 *   <li>JSON lines, like Caddy's ({@code "level","ts","msg"}) and MongoDB's ({@code "t","s","msg"})</li>
 *   <li>Java stack traces: the lines under an exception join the line that started it</li>
 * </ul>
 * A timestamp with no zone is read as UTC. Anything it can't read is still kept, with no time
 * and level UNKNOWN, so the model can search it.
 */
public class LogParser {

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;]*[A-Za-z]");
    /** "holdem-app-1  | rest of line". The name must not be a level word, so "INFO | x" isn't mistaken for one. */
    private static final Pattern COMPOSE_PREFIX = Pattern.compile("^([A-Za-z0-9][A-Za-z0-9_.-]*)\\s+\\|\\s?(.*)$");
    private static final Pattern TIMESTAMP = Pattern.compile(
            "^\\[?(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2}:\\d{2})(?:[.,](\\d{1,9}))?\\s?(Z|[+-]\\d{2}:?\\d{2}|UTC|GMT)?\\]?\\s*");
    private static final Pattern LEVEL = Pattern.compile(
            "\\b(TRACE|DEBUG|INFO|NOTICE|WARN|WARNING|ERROR|SEVERE|FATAL|PANIC|CRITICAL)\\b:?");
    /** Postgres writes "LOG:" for ordinary lines. */
    private static final Pattern PG_LOG = Pattern.compile("^\\[\\d+\\]\\s+LOG:");
    /** Spring Boot's "1 --- [app] [thread] logger : message" part after the level. */
    private static final Pattern SPRING_PREFIX = Pattern.compile("^\\d+\\s+---\\s+(?:\\[[^\\]]*\\]\\s*)+(\\S+)\\s*:\\s(.*)$");
    private static final Pattern STACK_LINE = Pattern.compile(
            "^(\\s+\\S|\\s*Caused by:|\\s*\\.\\.\\.\\s*\\d+\\s+(more|common frames omitted)|\\s*Suppressed:|\\t)");

    private final ObjectMapper json = new ObjectMapper();
    private final Redactor redactor;
    private int nextId = 1;
    /** The last line with a timestamp, per source, so stack-trace lines can join it. */
    private final Map<String, LogLine> lastParent = new HashMap<>();

    public LogParser(Redactor redactor) {
        this.redactor = redactor;
    }

    /**
     * Reads every line from {@code in}.
     *
     * @param defaultSource the name to use when a line doesn't say which service wrote it
     *                      (usually the file's name)
     */
    public List<LogLine> parse(Reader in, String defaultSource) throws IOException {
        List<LogLine> out = new ArrayList<>();
        BufferedReader reader = new BufferedReader(in);
        String raw;
        while ((raw = reader.readLine()) != null) {
            if (raw.isBlank()) {
                continue;
            }
            out.add(parseLine(raw, defaultSource));
        }
        return out;
    }

    LogLine parseLine(String raw, String defaultSource) {
        String line = ANSI.matcher(raw).replaceAll("");
        String source = defaultSource;

        Matcher compose = COMPOSE_PREFIX.matcher(line);
        if (compose.matches() && Level.parse(compose.group(1)) == Level.UNKNOWN) {
            source = compose.group(1).replaceAll("-\\d+$", "");
            line = compose.group(2);
        }
        line = redactor.redact(line);
        int id = nextId++;

        if (line.stripLeading().startsWith("{")) {
            LogLine fromJson = parseJson(id, source, line);
            if (fromJson != null) {
                lastParent.put(source, fromJson);
                return fromJson;
            }
        }

        Instant time = null;
        String rest = line;
        Matcher ts = TIMESTAMP.matcher(line);
        if (ts.find()) {
            time = toInstant(ts.group(1), ts.group(2), ts.group(3), ts.group(4));
            rest = line.substring(ts.end());
        }

        LogLine parent = lastParent.get(source);
        if (time == null && parent != null && looksLikeContinuation(line)) {
            return new LogLine(id, source, parent.time(), parent.level(), line, line.strip(), true);
        }

        Level level = Level.UNKNOWN;
        String message = rest;
        Matcher lv = LEVEL.matcher(rest);
        if (lv.find() && lv.start() < 80) {
            level = Level.parse(lv.group(1));
            message = rest.substring(lv.end()).strip();
            Matcher spring = SPRING_PREFIX.matcher(message);
            if (spring.matches()) {
                message = spring.group(1) + ": " + spring.group(2);
            }
        } else if (PG_LOG.matcher(rest).find()) {
            level = Level.INFO;
        }
        LogLine parsed = new LogLine(id, source, time, level, line, message.strip(), false);
        if (time != null) {
            lastParent.put(source, parsed);
        }
        return parsed;
    }

    /**
     * A line with no timestamp right after a timestamped one is part of it when it is an
     * "at ..." frame, a "Caused by:", or the exception's own first line (which has no level).
     */
    private static boolean looksLikeContinuation(String line) {
        if (STACK_LINE.matcher(line).find()) {
            return true;
        }
        return !LEVEL.matcher(line).find() && line.matches("^[a-zA-Z_$][\\w$.]*(Exception|Error|Throwable)\\b.*");
    }

    private LogLine parseJson(int id, String source, String line) {
        JsonNode node;
        try {
            node = json.readTree(line);
        } catch (IOException e) {
            return null;
        }
        if (node == null || !node.isObject()) {
            return null;
        }
        Instant time = jsonTime(node);
        Level level = Level.parse(firstText(node, "level", "severity", "s", "lvl"));
        String message = firstText(node, "msg", "message", "error");
        if (message == null) {
            message = line;
        }
        // Caddy puts the useful parts of a failed request beside "msg".
        JsonNode status = node.get("status");
        if (status != null && status.isNumber()) {
            message = message + " status=" + (status.asInt() / 100) + "xx";
        }
        return new LogLine(id, source, time, level, line, message.strip(), false);
    }

    private static Instant jsonTime(JsonNode node) {
        for (String key : List.of("ts", "time", "timestamp", "@timestamp", "t")) {
            JsonNode v = node.get(key);
            if (v == null) {
                continue;
            }
            if (v.isObject() && v.has("$date")) {
                v = v.get("$date");
            }
            if (v.isNumber()) {
                double seconds = v.asDouble();
                if (seconds > 1e12) {
                    seconds /= 1000.0; // milliseconds
                }
                return Instant.ofEpochMilli(Math.round(seconds * 1000));
            }
            if (v.isTextual()) {
                Matcher ts = TIMESTAMP.matcher(v.asText());
                if (ts.find()) {
                    return toInstant(ts.group(1), ts.group(2), ts.group(3), ts.group(4));
                }
            }
        }
        return null;
    }

    private static String firstText(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode v = node.get(key);
            if (v != null && v.isValueNode() && !v.asText().isBlank()) {
                return v.asText();
            }
        }
        return null;
    }

    static Instant toInstant(String date, String time, String fraction, String zone) {
        try {
            String nanos = fraction == null ? "0" : (fraction + "000000000").substring(0, 9);
            LocalDateTime local = LocalDateTime.parse(date + "T" + time).withNano(Integer.parseInt(nanos));
            ZoneOffset offset = ZoneOffset.UTC;
            if (zone != null && !zone.equals("Z") && !zone.equals("UTC") && !zone.equals("GMT")) {
                String z = zone.length() == 5 ? zone.substring(0, 3) + ":" + zone.substring(3) : zone;
                offset = ZoneOffset.of(z);
            }
            return local.toInstant(offset);
        } catch (DateTimeParseException | NumberFormatException e) {
            return null;
        }
    }
}
