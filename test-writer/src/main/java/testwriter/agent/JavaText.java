package testwriter.agent;

/** Small helpers for looking at Java source as text. */
final class JavaText {

    private JavaText() {
    }

    /**
     * The same source with comments and the insides of string and char literals blanked out
     * (replaced by spaces, newlines kept), so every index still points at the same place.
     * Checks run on this, so "don't use @Disabled" in a comment or a string can't trip them.
     */
    static String codeOnly(String src) {
        char[] out = src.toCharArray();
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    out[i++] = ' ';
                }
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (; i < end; i++) {
                    if (out[i] != '\n') {
                        out[i] = ' ';
                    }
                }
            } else if (c == '"' && src.startsWith("\"\"\"", i)) {
                int end = src.indexOf("\"\"\"", i + 3);
                end = end < 0 ? n : end;
                for (i += 3; i < end; i++) {
                    if (out[i] != '\n') {
                        out[i] = ' ';
                    }
                }
                i += 3;
            } else if (c == '"' || c == '\'') {
                i++;
                while (i < n && src.charAt(i) != c && src.charAt(i) != '\n') {
                    if (src.charAt(i) == '\\' && i + 1 < n) {
                        out[i++] = ' ';
                    }
                    out[i++] = ' ';
                }
                i++;
            } else {
                i++;
            }
        }
        return new String(out);
    }

    /**
     * Pulls the Java code out of a reply that wraps it in a Markdown code fence, or returns
     * the text unchanged if there's no fence. Models sometimes fence the file even inside a
     * tool call.
     */
    static String unfence(String text) {
        String t = text.strip();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?s)```(?:java)?\\s*\\n(.*?)\\n?```").matcher(t);
        String best = null;
        while (m.find()) {
            String block = m.group(1);
            if (block.contains("class ") && (best == null || block.length() > best.length())) {
                best = block;
            }
        }
        return best == null ? text : best.strip() + "\n";
    }

    /** True if a plain-text reply contains a fenced Java class (the model "wrote" the file instead of calling the tool). */
    static boolean hasFencedClass(String text) {
        return text.contains("```") && !unfence(text).equals(text) && unfence(text).contains("class ");
    }
}
