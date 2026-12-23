package docsync.find;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether a doc mentions a code name, without crying wolf on ordinary words.
 *
 * Flags, settings, class names and names that look like code (camelCase, digits,
 * underscores) count wherever they appear. A plain lowercase name such as {@code send}
 * counts only where the text is clearly talking about code: {@code send(}, {@code #send},
 * {@code .send}, or inside {@code `backticks`}, {@code {@code ...}} or {@code {@link ...}}.
 * Otherwise every Javadoc that says "send" would look out of date when a method called send goes.
 */
public final class Mentions {

    private static final Pattern CODE_SPAN = Pattern.compile("`[^`\\n]+`|\\{@(?:code|link|linkplain|value|literal)\\s[^}]*}");

    private Mentions() {
    }

    public static boolean mentions(String text, String name) {
        if (!text.contains(name)) {
            return false;
        }
        if (distinctive(name)) {
            return Symbols.mentions(text, name);
        }
        String q = Pattern.quote(name);
        if (Pattern.compile("(?<![\\w-])" + q + "\\s*\\(").matcher(text).find()
                || Pattern.compile("[#.]" + q + "(?![\\w-])").matcher(text).find()) {
            return true;
        }
        Matcher m = CODE_SPAN.matcher(text);
        while (m.find()) {
            if (Symbols.mentions(m.group(), name)) {
                return true;
            }
        }
        return false;
    }

    /** Flags, settings, ClassNames, camelCase, snake_case or names with digits: unlikely to be plain English. */
    static boolean distinctive(String name) {
        if (name.startsWith("-") || name.contains("_") || name.matches(".*\\d.*")) {
            return true;
        }
        if (Character.isUpperCase(name.charAt(0))) {
            return true;
        }
        return !name.equals(name.toLowerCase());
    }
}
