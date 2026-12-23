package triage.logs;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Every loaded log line, held in memory, with the read-only questions the agent's tools ask.
 *
 * Nothing in here writes anywhere. The agent can only ever look at what was loaded.
 */
public class LogStore {

    /** One service or file: how much it logged, and how much of that was bad. */
    public record ServiceStats(String source, int lines, int warnings, int errors, Instant first, Instant last) {
    }

    /** Lines that say "the same thing" once numbers, ids and names are blanked out. */
    public record ErrorGroup(String signature, String exception, Level level, int count, Instant first, Instant last,
                             int exampleId, List<String> sources) {
    }

    /** What a search found: the first few lines, and how many matched in all. */
    public record SearchResult(List<LogLine> lines, int total, String note) {
    }

    /** One slice of the timeline. */
    public record Bucket(Instant start, int lines, int warnings, int errors, int matches) {
    }

    private static final Pattern UUID = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");
    private static final Pattern HEX = Pattern.compile("\\b(0x)?[0-9a-fA-F]{8,}\\b");
    private static final Pattern IP = Pattern.compile("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b");
    private static final Pattern QUOTED = Pattern.compile("(\"[^\"]{1,80}\"|'[^']{1,80}')");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?!xx)");

    private static final Pattern EXCEPTION = Pattern.compile(
            "^\\s*(?:Caused by:\\s*)?([a-zA-Z_$][\\w$.]*(?:Exception|Error|Throwable))(?::\\s*(.*))?$");

    private final List<LogLine> lines;
    private final Map<Integer, Integer> indexById = new LinkedHashMap<>();
    /** For a line with a stack trace under it: the deepest exception ("Caused by:" wins), e.g. "java.lang.OutOfMemoryError: Java heap space". */
    private final Map<Integer, String> exceptionOf = new LinkedHashMap<>();

    public LogStore(List<LogLine> lines) {
        this.lines = List.copyOf(lines);
        Map<String, Integer> parent = new LinkedHashMap<>();
        for (int i = 0; i < this.lines.size(); i++) {
            LogLine l = this.lines.get(i);
            indexById.put(l.id(), i);
            if (!l.continuation()) {
                parent.put(l.source(), l.id());
                continue;
            }
            Integer p = parent.get(l.source());
            java.util.regex.Matcher m = EXCEPTION.matcher(l.text());
            if (p != null && m.matches()) {
                String ex = m.group(1) + (m.group(2) == null ? "" : ": " + m.group(2).strip());
                exceptionOf.put(p, ex.length() > 160 ? ex.substring(0, 160) + "..." : ex);
            }
        }
    }

    /** The exception under a line's stack trace, if it has one. */
    public Optional<String> exceptionOf(int id) {
        return Optional.ofNullable(exceptionOf.get(id));
    }

    /**
     * Keeps only lines inside [from, to]. Lines with no timestamp are kept, because we can't
     * tell, and they are usually part of something nearby. Line numbers don't change.
     */
    public LogStore window(Instant from, Instant to) {
        if (from == null && to == null) {
            return this;
        }
        return new LogStore(lines.stream()
                .filter(l -> l.time() == null
                        || ((from == null || !l.time().isBefore(from)) && (to == null || !l.time().isAfter(to))))
                .toList());
    }

    public List<LogLine> all() {
        return lines;
    }

    public int size() {
        return lines.size();
    }

    public Optional<LogLine> byId(int id) {
        Integer i = indexById.get(id);
        return i == null ? Optional.empty() : Optional.of(lines.get(i));
    }

    public Instant firstTime() {
        return lines.stream().map(LogLine::time).filter(t -> t != null).min(Comparator.naturalOrder()).orElse(null);
    }

    public Instant lastTime() {
        return lines.stream().map(LogLine::time).filter(t -> t != null).max(Comparator.naturalOrder()).orElse(null);
    }

    /**
     * The earliest lines at or above a level, by time. The first error is often closer to the
     * cause than the most common one.
     */
    public List<LogLine> earliest(Level minLevel, int limit) {
        return lines.stream()
                .filter(l -> !l.continuation() && l.time() != null && l.level().atLeast(minLevel))
                .sorted(Comparator.comparing(LogLine::time))
                .limit(limit)
                .toList();
    }

    /** Each service with its line, warning and error counts, busiest with errors first. */
    public List<ServiceStats> services() {
        Map<String, int[]> counts = new TreeMap<>();
        Map<String, Instant[]> times = new TreeMap<>();
        for (LogLine l : lines) {
            int[] c = counts.computeIfAbsent(l.source(), k -> new int[3]);
            if (!l.continuation()) {
                c[0]++;
                if (l.level() == Level.WARN) {
                    c[1]++;
                } else if (l.level().atLeast(Level.ERROR)) {
                    c[2]++;
                }
            }
            if (l.time() != null) {
                Instant[] t = times.computeIfAbsent(l.source(), k -> new Instant[2]);
                if (t[0] == null || l.time().isBefore(t[0])) {
                    t[0] = l.time();
                }
                if (t[1] == null || l.time().isAfter(t[1])) {
                    t[1] = l.time();
                }
            }
        }
        List<ServiceStats> out = new ArrayList<>();
        counts.forEach((source, c) -> {
            Instant[] t = times.getOrDefault(source, new Instant[2]);
            out.add(new ServiceStats(source, c[0], c[1], c[2], t[0], t[1]));
        });
        out.sort(Comparator.comparingInt(ServiceStats::errors).reversed()
                .thenComparing(Comparator.comparingInt(ServiceStats::warnings).reversed()));
        return out;
    }

    /**
     * Groups warning-or-worse lines by what they say, most common first. This is how a person
     * skims a log: "ah, 300 of these, and 2 of those".
     *
     * @param source   only this service, or null for all
     * @param minLevel the least serious level to count (usually WARN)
     */
    public List<ErrorGroup> errorGroups(String source, Level minLevel, int limit) {
        record Acc(String signature, String exception, Level level, int[] count, Instant[] span, int exampleId,
                   List<String> sources) {
        }
        Map<String, Acc> groups = new LinkedHashMap<>();
        for (LogLine l : lines) {
            if (l.continuation() || !l.level().atLeast(minLevel) || !matchesSource(l, source)) {
                continue;
            }
            String sig = signature(l.message());
            String ex = exceptionOf.containsKey(l.id()) ? signature(exceptionOf.get(l.id())) : null;
            Acc acc = groups.computeIfAbsent(sig + "\u0000" + ex,
                    k -> new Acc(sig, ex, l.level(), new int[1], new Instant[2], l.id(), new ArrayList<>()));
            acc.count()[0]++;
            if (!acc.sources().contains(l.source())) {
                acc.sources().add(l.source());
            }
            if (l.time() != null) {
                if (acc.span()[0] == null || l.time().isBefore(acc.span()[0])) {
                    acc.span()[0] = l.time();
                }
                if (acc.span()[1] == null || l.time().isAfter(acc.span()[1])) {
                    acc.span()[1] = l.time();
                }
            }
        }
        return groups.values().stream()
                .map(a -> new ErrorGroup(a.signature(), a.exception(), a.level(), a.count()[0], a.span()[0], a.span()[1],
                        a.exampleId(), List.copyOf(a.sources())))
                .sorted(Comparator.comparingInt(ErrorGroup::count).reversed()
                        .thenComparing(ErrorGroup::first, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(limit)
                .toList();
    }

    /**
     * Finds lines that match a regular expression (case doesn't matter). A pattern that
     * isn't valid regex is searched as plain text instead, and the note says so.
     */
    public SearchResult search(String pattern, String source, Level minLevel, Instant from, Instant to, int limit) {
        String note = "";
        Pattern p;
        try {
            p = Pattern.compile(pattern == null ? "" : pattern, Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            p = Pattern.compile(Pattern.quote(pattern), Pattern.CASE_INSENSITIVE);
            note = "The pattern wasn't valid regex, so it was searched as plain text.";
        }
        List<LogLine> found = new ArrayList<>();
        int total = 0;
        for (LogLine l : lines) {
            if (!matchesSource(l, source)
                    || (minLevel != null && !l.level().atLeast(minLevel))
                    || (from != null && l.time() != null && l.time().isBefore(from))
                    || (to != null && l.time() != null && l.time().isAfter(to))
                    || !matches(p, l)) {
                continue;
            }
            total++;
            if (found.size() < limit) {
                found.add(l);
            }
        }
        return new SearchResult(found, total, note);
    }

    /**
     * The lines just before and after one line, from the same service. Other services'
     * lines are left out: in {@code docker compose logs} they're interleaved and only add noise.
     */
    public List<LogLine> context(int id, int before, int after) {
        Integer at = indexById.get(id);
        if (at == null) {
            return List.of();
        }
        String source = lines.get(at).source();
        List<LogLine> earlier = new ArrayList<>();
        for (int i = at - 1; i >= 0 && earlier.size() < before; i--) {
            if (lines.get(i).source().equals(source)) {
                earlier.add(0, lines.get(i));
            }
        }
        List<LogLine> out = new ArrayList<>(earlier);
        out.add(lines.get(at));
        for (int i = at + 1; i < lines.size() && out.size() < earlier.size() + 1 + after; i++) {
            if (lines.get(i).source().equals(source)) {
                out.add(lines.get(i));
            }
        }
        return out;
    }

    /**
     * Counts lines per slice of time, so the model can see when things started going wrong.
     * The slice size is picked so there are at most {@code maxBuckets} slices.
     *
     * @param pattern if not blank, also counts the lines matching it in each slice
     */
    public List<Bucket> timeline(String source, String pattern, int maxBuckets) {
        Instant first = firstTime();
        Instant last = lastTime();
        if (first == null) {
            return List.of();
        }
        long spanSec = Math.max(1, Duration.between(first, last).toSeconds() + 1);
        long[] steps = {10, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 21600, 86400};
        long step = steps[steps.length - 1];
        for (long s : steps) {
            if (spanSec / s < maxBuckets) {
                step = s;
                break;
            }
        }
        Pattern p = null;
        if (pattern != null && !pattern.isBlank()) {
            try {
                p = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                p = Pattern.compile(Pattern.quote(pattern), Pattern.CASE_INSENSITIVE);
            }
        }
        long start = first.getEpochSecond() / step * step;
        TreeMap<Long, int[]> buckets = new TreeMap<>();
        for (LogLine l : lines) {
            if (l.time() == null || l.continuation() || !matchesSource(l, source)) {
                continue;
            }
            long key = (l.time().getEpochSecond() - start) / step;
            int[] c = buckets.computeIfAbsent(key, k -> new int[4]);
            c[0]++;
            if (l.level() == Level.WARN) {
                c[1]++;
            } else if (l.level().atLeast(Level.ERROR)) {
                c[2]++;
            }
            if (p != null && matches(p, l)) {
                c[3]++;
            }
        }
        // Empty slices are kept: a service that stops logging is often the clue.
        List<Bucket> out = new ArrayList<>();
        if (buckets.isEmpty()) {
            return out;
        }
        for (long k = buckets.firstKey(); k <= buckets.lastKey(); k++) {
            int[] c = buckets.getOrDefault(k, new int[4]);
            out.add(new Bucket(Instant.ofEpochSecond(start + k * step), c[0], c[1], c[2], c[3]));
        }
        return out;
    }

    /** Blanks out the parts of a message that change every time (numbers, ids, addresses). */
    public static String signature(String message) {
        String s = message == null ? "" : message;
        s = UUID.matcher(s).replaceAll("<id>");
        s = HEX.matcher(s).replaceAll("<hex>");
        s = IP.matcher(s).replaceAll("<ip>");
        s = QUOTED.matcher(s).replaceAll("<str>");
        s = NUMBER.matcher(s).replaceAll("<n>");
        s = s.replaceAll("\\s+", " ").strip();
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }

    /** Searches the line as written and its cleaned-up message (so "status=5xx" finds Caddy's JSON lines). */
    private static boolean matches(Pattern p, LogLine l) {
        return p.matcher(l.text()).find() || p.matcher(l.message()).find();
    }

    private static boolean matchesSource(LogLine l, String source) {
        return source == null || source.isBlank() || l.source().equalsIgnoreCase(source.trim());
    }
}
