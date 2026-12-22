package reviewer.diff;

import reviewer.github.ChangedFile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides how much of the PR the model reads at once.
 *
 * Small local models review carefully up to a few hundred changed lines and start
 * missing things somewhere past 1,000. So:
 * <ul>
 *   <li>PR at or under {@code maxLinesWhole} changed lines: one piece, the whole PR.</li>
 *   <li>Bigger: pieces of about {@code maxLinesPerChunk} lines, keeping each file together
 *       where it fits, and splitting a huge file between its hunks.</li>
 * </ul>
 * Lock files, minified files and files GitHub sends without a diff are left out and
 * listed in the review as "not reviewed".
 */
public class DiffChunker {

    /** Files that are generated, not written, and only drown out the real changes. */
    private static final List<String> SKIP_SUFFIXES = List.of(
            "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "Cargo.lock", "poetry.lock",
            "go.sum", ".min.js", ".min.css", ".map", ".snap");

    /** What the chunker produced: the pieces, plus the files it left out and why. */
    public record Plan(List<Chunk> chunks, List<String> skipped, int reviewedLines) {
    }

    private final int maxLinesWhole;
    private final int maxLinesPerChunk;

    public DiffChunker(int maxLinesWhole, int maxLinesPerChunk) {
        if (maxLinesPerChunk <= 0 || maxLinesWhole <= 0) {
            throw new IllegalArgumentException("line limits must be positive");
        }
        this.maxLinesWhole = maxLinesWhole;
        this.maxLinesPerChunk = maxLinesPerChunk;
    }

    public Plan plan(List<ChangedFile> files) {
        List<String> skipped = new ArrayList<>();
        List<ChangedFile> reviewable = new ArrayList<>();
        for (ChangedFile f : files) {
            if (isGenerated(f.filename())) {
                skipped.add(f.filename() + " (generated file)");
            } else if (!f.hasPatch()) {
                skipped.add(f.filename() + " (no diff from GitHub: binary, renamed only, or too large)");
            } else {
                reviewable.add(f);
            }
        }

        int total = reviewable.stream().mapToInt(ChangedFile::changedLines).sum();

        // Small PR: everything in one request, so the model sees how the files fit together.
        if (total <= maxLinesWhole) {
            List<FilePart> parts = new ArrayList<>();
            for (ChangedFile f : reviewable) {
                parts.addAll(partsOf(f, Integer.MAX_VALUE));
            }
            List<Chunk> chunks = parts.isEmpty() ? List.of() : List.of(new Chunk(1, 1, parts));
            return new Plan(chunks, skipped, total);
        }

        // Big PR: cut huge files between hunks, then pack the pieces in order.
        List<FilePart> pieces = new ArrayList<>();
        for (ChangedFile f : reviewable) {
            pieces.addAll(partsOf(f, maxLinesPerChunk));
        }
        List<List<FilePart>> groups = new ArrayList<>();
        List<FilePart> current = new ArrayList<>();
        int currentLines = 0;
        for (FilePart piece : pieces) {
            if (!current.isEmpty() && currentLines + piece.changedLines() > maxLinesPerChunk) {
                groups.add(current);
                current = new ArrayList<>();
                currentLines = 0;
            }
            current.add(piece);
            currentLines += piece.changedLines();
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }

        List<Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            chunks.add(new Chunk(i + 1, groups.size(), groups.get(i)));
        }
        return new Plan(chunks, skipped, total);
    }

    /** One part for a normal file; several for a file bigger than {@code limit} lines. */
    private List<FilePart> partsOf(ChangedFile f, int limit) {
        List<NumberedPatch.Hunk> hunks = NumberedPatch.hunks(f.patch());
        if (f.changedLines() <= limit || hunks.size() <= 1) {
            return List.of(part(f, hunks, 0, hunks.size(), ""));
        }
        List<FilePart> parts = new ArrayList<>();
        int start = 0;
        int lines = 0;
        for (int i = 0; i < hunks.size(); i++) {
            int size = hunks.get(i).changedLines();
            if (i > start && lines + size > limit) {
                parts.add(part(f, hunks, start, i, null));
                start = i;
                lines = 0;
            }
            lines += size;
        }
        parts.add(part(f, hunks, start, hunks.size(), null));

        // Now that we know how many parts there are, label them.
        List<FilePart> labelled = new ArrayList<>();
        int from = 1;
        for (FilePart p : parts) {
            int count = (int) p.numberedDiff().lines().filter(l -> l.startsWith("@@")).count();
            String note = "hunks " + from + "-" + (from + count - 1) + " of " + hunks.size();
            labelled.add(new FilePart(p.filename(), p.status(), p.numberedDiff(), p.changedLines(), p.lines(), note));
            from += count;
        }
        return labelled;
    }

    private static FilePart part(ChangedFile f, List<NumberedPatch.Hunk> hunks, int from, int to, String note) {
        StringBuilder text = new StringBuilder();
        Set<Integer> lines = new HashSet<>();
        int changed = 0;
        for (int i = from; i < to; i++) {
            text.append(hunks.get(i).text());
            lines.addAll(hunks.get(i).newLines());
            changed += hunks.get(i).changedLines();
        }
        return new FilePart(f.filename(), f.status(), text.toString(), changed, Set.copyOf(lines),
                note == null ? "" : note);
    }

    static boolean isGenerated(String filename) {
        return SKIP_SUFFIXES.stream().anyMatch(filename::endsWith);
    }
}
