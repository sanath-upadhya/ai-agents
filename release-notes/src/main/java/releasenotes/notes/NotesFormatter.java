package releasenotes.notes;

import releasenotes.github.MergedPr;
import releasenotes.github.PrCollector;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Writes the notes as Markdown, ready to paste into a GitHub release.
 *
 * Breaking changes come first, then each group in a fixed order; empty groups are left out.
 * Every line ends with a link to its PR. The "check by hand" list is kept apart from the notes
 * (see {@link #checks}), so it never ends up in a published release by accident.
 */
public final class NotesFormatter {

    private NotesFormatter() {
    }

    public static String notes(PrCollector.Range range, ReleaseNotes notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("## What's changed")
                .append(range.fromTag() == null ? "" : " since " + range.fromTag())
                .append("\n\n");

        if (notes.entries().isEmpty()) {
            sb.append("No pull requests were merged into ").append(range.base())
                    .append(range.fromTag() == null ? "" : " since " + range.fromTag()).append(".\n");
            return sb.toString();
        }
        if (!notes.summary().isBlank()) {
            sb.append(notes.summary().strip()).append("\n\n");
        }

        List<Entry> breaking = notes.entries().stream().filter(Entry::breaking).toList();
        if (!breaking.isEmpty()) {
            sb.append("### Breaking changes\n\n");
            breaking.forEach(e -> sb.append(line(e)));
            sb.append('\n');
        }
        for (Group g : Group.values()) {
            List<Entry> in = notes.entries().stream().filter(e -> e.group() == g && !e.breaking()).toList();
            if (!in.isEmpty()) {
                sb.append("### ").append(g.heading).append("\n\n");
                in.forEach(e -> sb.append(line(e)));
                sb.append('\n');
            }
        }

        Set<String> people = new LinkedHashSet<>();
        notes.entries().stream().map(Entry::pr).filter(pr -> !pr.byBot() && !pr.author().isBlank())
                .forEach(pr -> people.add(pr.author()));
        if (!people.isEmpty()) {
            sb.append("Contributors: ").append(String.join(", ", people)).append("\n\n");
        }
        if (range.fromTag() != null && !range.repoUrl().isBlank()) {
            sb.append("Full list of changes: ").append(range.repoUrl()).append("/compare/")
                    .append(range.fromTag()).append("...").append(range.base()).append('\n');
        }
        return sb.toString().strip() + "\n";
    }

    /** The "check by hand" list, or "" when there's nothing to check. */
    public static String checks(ReleaseNotes notes) {
        if (notes.checks().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("## Check before publishing\n\n");
        notes.checks().forEach(c -> sb.append("- ").append(c).append('\n'));
        return sb.toString();
    }

    /** The line printed under the notes in the terminal, saying who wrote them. */
    public static String footer(ReleaseNotes notes) {
        return notes.model() == null
                ? "Written from PR titles (--no-model)."
                : "Lines written by " + notes.model() + " on your Mac. A small model can get things wrong; read them before you publish.";
    }

    private static String line(Entry e) {
        MergedPr pr = e.pr();
        String link = pr.url().isBlank() ? "#" + pr.number() : "[#" + pr.number() + "](" + pr.url() + ")";
        return "- " + e.text() + " (" + link + ")\n";
    }
}
