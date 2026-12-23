package docsync.find;

import java.util.Locale;

/**
 * Removes comments from source code, so "is this name still used?" looks at code and not at
 * a comment that still mentions the old name. (That comment is exactly what the agent wants to find.)
 *
 * C-style languages lose {@code //} and slash-star comments, with string and character literals left
 * alone. Languages that comment with {@code #} lose whole comment lines. Anything else is kept as is.
 */
public final class Comments {

    private Comments() {
    }

    public static String strip(String path, String text) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.matches(".*\\.(java|kt|kts|scala|groovy|gradle|js|jsx|ts|tsx|go|c|h|cc|cpp|hpp|cs|swift|rs|dart)$")) {
            return stripCStyle(text);
        }
        if (p.matches(".*\\.(py|sh|bash|zsh|rb|ya?ml|toml|properties|conf|cfg|ini|r|pl)$") || p.endsWith("dockerfile")) {
            return stripHashLines(text);
        }
        return text;
    }

    static String stripCStyle(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            char next = i + 1 < n ? text.charAt(i + 1) : 0;
            if (c == '/' && next == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i < n && !(text.charAt(i) == '*' && i + 1 < n && text.charAt(i + 1) == '/')) {
                    if (text.charAt(i) == '\n') {
                        out.append('\n'); // keep line numbers
                    }
                    i++;
                }
                i = Math.min(n, i + 2);
            } else if (c == '"' && text.startsWith("\"\"\"", i)) {
                int end = text.indexOf("\"\"\"", i + 3);
                end = end < 0 ? n : end + 3;
                out.append(text, i, end);
                i = end;
            } else if (c == '"' || c == '\'' || c == '`') {
                int j = i + 1;
                while (j < n && text.charAt(j) != c && text.charAt(j) != '\n') {
                    if (text.charAt(j) == '\\') {
                        j++;
                    }
                    j++;
                }
                j = Math.min(n, j + 1);
                out.append(text, i, j);
                i = j;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    static String stripHashLines(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (String line : text.split("\n", -1)) {
            out.append(line.stripLeading().startsWith("#") ? "" : line).append('\n');
        }
        return out.substring(0, Math.max(0, out.length() - 1));
    }
}
