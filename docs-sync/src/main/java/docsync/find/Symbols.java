package docsync.find;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks out the kinds of names that docs quote and that break silently when they change:
 * command-line flags ({@code --max-retries}) and settings named like environment variables
 * ({@code INVOICE_TIMEOUT_SECONDS}). Works on any text, so it catches them in Java, YAML,
 * shell scripts or a pom alike.
 */
public final class Symbols {

    /** --flag-name, not part of a longer word or a "---" separator. */
    private static final Pattern FLAG = Pattern.compile("(?<![\\w-])--[a-z][a-z0-9]*(?:-[a-z0-9]+)*(?![\\w-])");
    /** UPPER_SNAKE with at least one underscore, so plain acronyms like HTTP or JSON don't count. */
    private static final Pattern SETTING = Pattern.compile("(?<![\\w])[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+(?![\\w])");

    private Symbols() {
    }

    public static Set<String> flags(String text) {
        return all(FLAG, text);
    }

    public static Set<String> settings(String text) {
        return all(SETTING, text);
    }

    /** Flags and settings together. */
    public static Set<String> quotable(String text) {
        Set<String> out = new LinkedHashSet<>(flags(text));
        out.addAll(settings(text));
        return out;
    }

    /** True if {@code text} contains {@code symbol} as a whole name, not inside a longer one. */
    public static boolean mentions(String text, String symbol) {
        return Pattern.compile("(?<![\\w-])" + Pattern.quote(symbol) + "(?![\\w-])").matcher(text).find();
    }

    private static Set<String> all(Pattern p, String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = p.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }
}
