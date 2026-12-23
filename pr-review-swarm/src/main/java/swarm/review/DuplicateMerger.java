package swarm.review;

import swarm.agents.Specialist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Merges duplicate findings with plain code, no model.
 *
 * The lead agent normally does this job, because it can tell that "missing index on
 * userId" and "full collection scan in findByUser" are the same problem. This is the
 * fallback for when the lead can't run (Ollama failed, its answer wasn't JSON, or you
 * passed --no-lead), and for findings beyond what the lead is given to read.
 *
 * Two findings count as the same when they're in the same file, within two lines of each
 * other, and their titles share at least half their words.
 */
public final class DuplicateMerger {

    private static final int NEARBY_LINES = 2;
    private static final double TITLE_OVERLAP = 0.5;
    private static final Set<String> FILLER = Set.of("the", "and", "for", "not", "with", "into", "from", "this", "that");

    private DuplicateMerger() {
    }

    public static List<MergedFinding> merge(List<Finding> findings) {
        int n = findings.size();
        int[] group = new int[n];
        Arrays.setAll(group, i -> i);
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (same(findings.get(i), findings.get(j))) {
                    join(group, i, j);
                }
            }
        }
        Map<Integer, List<Finding>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(root(group, i), k -> new ArrayList<>()).add(findings.get(i));
        }
        return sortWorstFirst(groups.values().stream().map(DuplicateMerger::combine).toList());
    }

    /** Builds one merged finding from a group, with the strongest finding as the main one. */
    static MergedFinding combine(List<Finding> group) {
        List<Finding> ordered = new ArrayList<>(group);
        ordered.sort(Comparator.comparingInt((Finding f) -> Finding.severityRank(f.severity()))
                .thenComparing(f -> !f.lineChecked())
                .thenComparingInt(Finding::id));
        Finding main = ordered.get(0);
        return toMerged(main, ordered, main.severity(), main.title(), main.detail());
    }

    /** A merged finding whose file and line come from {@code main}, the rest from the group. */
    public static MergedFinding toMerged(Finding main, List<Finding> group, String severity, String title, String detail) {
        Set<Specialist> agents = new LinkedHashSet<>();
        agents.add(main.agent());
        group.forEach(f -> agents.add(f.agent()));
        List<Integer> ids = new ArrayList<>();
        ids.add(main.id());
        group.stream().map(Finding::id).filter(id -> id != main.id()).forEach(ids::add);
        List<String> alsoAt = group.stream().map(Finding::location)
                .filter(loc -> !loc.equals(main.location())).distinct().toList();
        return new MergedFinding(severity, main.file(), main.line(), main.lineChecked(), title, detail,
                List.copyOf(agents), List.copyOf(ids), alsoAt);
    }

    public static List<MergedFinding> sortWorstFirst(List<MergedFinding> merged) {
        return merged.stream()
                .sorted(Comparator.comparingInt((MergedFinding f) -> Finding.severityRank(f.severity()))
                        .thenComparing(f -> -f.foundBy().size())
                        .thenComparing(MergedFinding::file)
                        .thenComparing(f -> f.line() == null ? Integer.MAX_VALUE : f.line()))
                .toList();
    }

    static boolean same(Finding a, Finding b) {
        if (!a.file().equals(b.file())) {
            return false;
        }
        boolean near = (a.line() == null && b.line() == null)
                || (a.line() != null && b.line() != null && Math.abs(a.line() - b.line()) <= NEARBY_LINES);
        return near && overlap(words(a.title()), words(b.title())) >= TITLE_OVERLAP;
    }

    private static Set<String> words(String title) {
        return Arrays.stream(title.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(w -> w.length() > 2 && !FILLER.contains(w))
                .collect(Collectors.toSet());
    }

    /** Shared words divided by the smaller title's word count. */
    private static double overlap(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return a.equals(b) ? 1 : 0;
        }
        long shared = a.stream().filter(b::contains).count();
        return (double) shared / Math.min(a.size(), b.size());
    }

    private static int root(int[] group, int i) {
        while (group[i] != i) {
            group[i] = group[group[i]];
            i = group[i];
        }
        return i;
    }

    private static void join(int[] group, int a, int b) {
        int ra = root(group, a);
        int rb = root(group, b);
        if (ra != rb) {
            group[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }
}
