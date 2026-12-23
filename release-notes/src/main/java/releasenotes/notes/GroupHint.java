package releasenotes.notes;

import releasenotes.github.MergedPr;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The program's own guess at a PR's group, from its labels and title, before the model reads it.
 *
 * The model sees the guess and may change it, since it reads the whole description. The guess
 * is also the fallback when the model leaves a PR out or names a group that doesn't exist,
 * and the only grouping with --no-model.
 *
 * Breaking changes are decided the other way round: if the PR says it's breaking (a
 * "breaking" label, "feat!:" in the title, or "BREAKING CHANGE" in the description), it is,
 * whatever the model says.
 */
public final class GroupHint {

    /** "feat(scope)!: text" and friends, from the Conventional Commits style. */
    private static final Pattern PREFIX = Pattern.compile("^\\s*([A-Za-z]+)(?:\\([^)]*\\))?(!)?:\\s*(.*)$");

    private GroupHint() {
    }

    public static Group guess(MergedPr pr) {
        for (String label : pr.labels()) {
            String l = label.toLowerCase(Locale.ROOT);
            if (l.contains("bug") || l.equals("fix")) {
                return Group.FIXED;
            }
            if (l.equals("doc") || l.equals("docs") || l.equals("documentation")) {
                return Group.DOCS;
            }
            if (l.contains("feature") || l.equals("new") || l.equals("feat")) {
                return Group.NEW;
            }
            if (l.contains("enhancement") || l.contains("improvement") || l.contains("performance")) {
                return Group.IMPROVED;
            }
            if (l.contains("dependenc") || l.contains("chore") || l.equals("ci") || l.equals("tests") || l.equals("test")
                    || l.contains("refactor") || l.contains("maintenance")) {
                return Group.UNDER_THE_HOOD;
            }
        }
        Matcher m = PREFIX.matcher(pr.title());
        if (m.matches()) {
            switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "feat", "feature", "add" -> {
                    return Group.NEW;
                }
                case "fix", "bugfix", "hotfix" -> {
                    return Group.FIXED;
                }
                case "docs", "doc" -> {
                    return Group.DOCS;
                }
                case "perf", "improve", "enhance" -> {
                    return Group.IMPROVED;
                }
                case "chore", "ci", "build", "test", "tests", "refactor", "style", "deps" -> {
                    return Group.UNDER_THE_HOOD;
                }
                default -> {
                }
            }
        }
        // The first word says the most ("Add model-eval: ... planted bugs" is new, not a fix),
        // so it's checked before words further along the title.
        String t = pr.title().toLowerCase(Locale.ROOT);
        if (pr.byBot() || t.startsWith("bump ")) {
            return Group.UNDER_THE_HOOD;
        }
        if (t.startsWith("fix")) {
            return Group.FIXED;
        }
        if (t.startsWith("add ") || t.startsWith("new ") || t.startsWith("introduce")) {
            return Group.NEW;
        }
        if (t.contains("dependency") || t.contains("dependencies")) {
            return Group.UNDER_THE_HOOD;
        }
        if (t.contains(" bug")) {
            return Group.FIXED;
        }
        if (t.contains("readme") || t.startsWith("doc")) {
            return Group.DOCS;
        }
        return Group.IMPROVED;
    }

    public static boolean saysBreaking(MergedPr pr) {
        if (pr.labels().stream().anyMatch(l -> l.toLowerCase(Locale.ROOT).contains("breaking"))) {
            return true;
        }
        Matcher m = PREFIX.matcher(pr.title());
        if (m.matches() && m.group(2) != null) {
            return true;
        }
        return pr.body().contains("BREAKING CHANGE");
    }

    /** The title without a "feat(x): " prefix, starting with a capital: the --no-model line. */
    public static String plainTitle(MergedPr pr) {
        String t = pr.title().strip();
        Matcher m = PREFIX.matcher(t);
        if (m.matches() && !m.group(3).isBlank()) {
            t = m.group(3).strip();
        }
        if (t.isEmpty()) {
            return "PR #" + pr.number();
        }
        return capitalize(t);
    }

    /** "add x" becomes "Add x", but a name like "pr-reviewer: ..." or "macOS" keeps its case. */
    public static String capitalize(String text) {
        if (text.isEmpty()) {
            return text;
        }
        String firstWord = text.split("[\\s:,.]", 2)[0];
        return firstWord.matches("[a-z]+") ? Character.toUpperCase(text.charAt(0)) + text.substring(1) : text;
    }
}
