package releasenotes.notes;

import java.util.Locale;
import java.util.Optional;

/**
 * The sections of the notes, in the order they're printed. Breaking changes aren't a group:
 * any entry can be marked breaking, and those go in their own section at the top.
 */
public enum Group {
    NEW("new", "New"),
    IMPROVED("improved", "Improved"),
    FIXED("fixed", "Fixed"),
    DOCS("docs", "Docs"),
    UNDER_THE_HOOD("under-the-hood", "Under the hood");

    /** The word the model answers with. */
    public final String key;
    /** The heading in the notes. */
    public final String heading;

    Group(String key, String heading) {
        this.key = key;
        this.heading = heading;
    }

    /** Reads the model's group, forgiving common variants ("Bug fixes", "features", "chore"). */
    public static Optional<Group> fromModel(String text) {
        String t = text == null ? "" : text.strip().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
        for (Group g : values()) {
            if (g.key.equals(t) || g.heading.toLowerCase(Locale.ROOT).replace(' ', '-').equals(t)) {
                return Optional.of(g);
            }
        }
        return switch (t) {
            case "feature", "features", "added", "feat", "new-features" -> Optional.of(NEW);
            case "improvement", "improvements", "changed", "enhancement", "enhancements", "perf", "performance" ->
                    Optional.of(IMPROVED);
            case "fix", "fixes", "bug-fixes", "bugfix", "bugfixes", "bugs" -> Optional.of(FIXED);
            case "doc", "documentation" -> Optional.of(DOCS);
            case "maintenance", "chore", "chores", "internal", "dependencies", "ci", "tests", "refactor" ->
                    Optional.of(UNDER_THE_HOOD);
            default -> Optional.empty();
        };
    }
}
