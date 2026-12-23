package qa.index;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuts a file into pieces that each make sense on their own, so a search hit is "the
 * {@code login} method" rather than "lines 120 to 180, whatever they happen to be".
 *
 * <ul>
 *   <li><b>Brace languages</b> (Java, Kotlin, TypeScript, Go, C#, Rust, ...): it tracks how
 *       deep each line is inside braces, ignoring braces in strings and comments, and cuts
 *       where a new top-level or class-level declaration starts. Comments and annotations
 *       stay with the declaration below them.</li>
 *   <li><b>Python</b>: cuts at {@code def} and {@code class}, with decorators kept on top.</li>
 *   <li><b>Markdown</b>: cuts at headings.</li>
 *   <li><b>Anything else</b>: kept whole up to 120 lines, otherwise windows of 80 lines that overlap by 10.</li>
 * </ul>
 * Small neighbouring pieces (fields, imports, one-line methods) are joined up to about 60
 * lines. A piece longer than 120 lines is split into overlapping windows. This is a
 * heuristic, not a full parser: it never fails, it just cuts less neatly on odd code.
 */
public final class Chunker {

    static final int TARGET_LINES = 60;
    static final int MAX_LINES = 120;
    static final int WINDOW_LINES = 80;
    static final int OVERLAP_LINES = 10;
    static final int MAX_CHARS = 6000;

    private static final Set<String> BRACE = Set.of("java", "kt", "kts", "scala", "groovy", "gradle", "js", "jsx",
            "mjs", "cjs", "ts", "tsx", "c", "h", "cc", "cpp", "hpp", "cxx", "cs", "go", "rs", "swift", "php", "dart");
    private static final Set<String> SINGLE_QUOTE_IS_CHAR = Set.of("java", "kt", "kts", "scala", "c", "h", "cc",
            "cpp", "hpp", "cxx", "cs", "go", "rs", "swift", "dart");

    private static final Pattern TYPE_DECL = Pattern.compile(
            "\\b(?:class|interface|enum|record|struct|trait|object|impl|namespace)\\s+([A-Za-z_]\\w*)");
    private static final Pattern FUNC_KEYWORD = Pattern.compile(
            "\\b(?:fun|def|func|function|fn)\\s+(?:\\([^)]*\\)\\s*)?([A-Za-z_]\\w*)");
    private static final Pattern TYPED_METHOD = Pattern.compile(
            "^\\s*(?:[\\w<>\\[\\],.?@]+\\s+)+([A-Za-z_]\\w*)\\s*\\(");
    private static final Pattern BARE_METHOD = Pattern.compile(
            "^\\s*(?:async\\s+|static\\s+|get\\s+|set\\s+)*([A-Za-z_]\\w*)\\s*\\([^;]*\\)\\s*(?::\\s*[\\w<>\\[\\]|, ]+)?\\s*\\{\\s*$");
    private static final Pattern ARROW_FN = Pattern.compile(
            "\\b(?:const|let|var)\\s+([A-Za-z_]\\w*)\\s*=\\s*(?:async\\s*)?(?:\\([^)]*\\)|[A-Za-z_]\\w*)\\s*(?::[^=]+)?=>");
    private static final Set<String> NOT_NAMES = Set.of("if", "for", "while", "switch", "catch", "return", "new",
            "else", "do", "try", "synchronized", "throw", "super", "this", "sizeof", "assert");
    private static final Pattern PY_BOUNDARY = Pattern.compile("^( {0,4}|\\t?)(@|def |async def |class )");
    private static final Pattern PY_NAME = Pattern.compile("^(\\s*)(?:async\\s+)?(?:def|class)\\s+([A-Za-z_]\\w*)");

    private Chunker() {
    }

    public static List<Chunk> chunk(String path, String content) {
        String[] lines = content.split("\\R", -1);
        if (lines.length > 0 && lines[lines.length - 1].isEmpty()) {
            lines = java.util.Arrays.copyOf(lines, lines.length - 1); // trailing newline
        }
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        String ext = FileScanner.extension(name);

        List<int[]> segments;
        String[] symbols;
        if (BRACE.contains(ext)) {
            int[] depth = braceDepths(lines, SINGLE_QUOTE_IS_CHAR.contains(ext));
            segments = braceSegments(lines, depth);
            symbols = braceSymbols(lines, depth);
        } else if (ext.equals("py")) {
            segments = pythonSegments(lines);
            symbols = pythonSymbols(lines);
        } else if (ext.equals("md") || ext.equals("markdown")) {
            segments = markdownSegments(lines);
            symbols = markdownSymbols(lines);
        } else {
            segments = List.of(new int[]{0, lines.length - 1});
            symbols = new String[lines.length];
        }

        List<Chunk> chunks = new ArrayList<>();
        for (int[] range : windows(lines, merge(segments))) {
            String text = String.join("\n", java.util.Arrays.copyOfRange(lines, range[0], range[1] + 1));
            if (text.isBlank()) {
                continue;
            }
            chunks.add(new Chunk(path, range[0] + 1, range[1] + 1, symbolFor(symbols, range), text));
        }
        return chunks;
    }

    // ---------------------------------------------------------------- brace languages

    /** How many braces are open at the start of each line, skipping strings and comments. */
    static int[] braceDepths(String[] lines, boolean singleQuoteIsChar) {
        int[] depthAtStart = new int[lines.length];
        int depth = 0;
        boolean inBlockComment = false;
        boolean inTextBlock = false;
        for (int i = 0; i < lines.length; i++) {
            depthAtStart[i] = Math.max(depth, 0);
            String s = lines[i];
            for (int j = 0; j < s.length(); j++) {
                char c = s.charAt(j);
                if (inBlockComment) {
                    if (c == '*' && j + 1 < s.length() && s.charAt(j + 1) == '/') {
                        inBlockComment = false;
                        j++;
                    }
                } else if (inTextBlock) {
                    if (s.startsWith("\"\"\"", j)) {
                        inTextBlock = false;
                        j += 2;
                    }
                } else if (c == '/' && j + 1 < s.length() && s.charAt(j + 1) == '/') {
                    break;
                } else if (c == '/' && j + 1 < s.length() && s.charAt(j + 1) == '*') {
                    inBlockComment = true;
                    j++;
                } else if (s.startsWith("\"\"\"", j)) {
                    inTextBlock = true;
                    j += 2;
                } else if (c == '"' || c == '`' || (c == '\'' && !singleQuoteIsChar)) {
                    j = closingQuote(s, j, c);
                } else if (c == '\'') {
                    int close = closingQuote(s, j, c);
                    if (close < s.length() && close - j <= 8) {
                        j = close; // a char literal like 'x' or '\n'; otherwise it's a Rust lifetime
                    }
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
            }
        }
        return depthAtStart;
    }

    private static int closingQuote(String s, int open, char quote) {
        for (int k = open + 1; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '\\') {
                k++;
            } else if (c == quote) {
                return k;
            }
        }
        return s.length(); // unclosed on this line: treat the rest as string
    }

    /** Cut before a declaration at depth 0 or 1 that follows the end of something else. */
    static List<int[]> braceSegments(String[] lines, int[] depth) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 1; i < lines.length; i++) {
            String t = lines[i].strip();
            if (depth[i] > 1 || t.isEmpty() || t.startsWith("}") || t.startsWith(")") || t.startsWith("]")) {
                continue;
            }
            String prev = lines[i - 1].strip();
            if (prev.isEmpty() || prev.endsWith("}") || prev.endsWith(";") || prev.endsWith("{")) {
                starts.add(i);
            }
        }
        return toRanges(starts, lines.length);
    }

    private static String[] braceSymbols(String[] lines, int[] depth) {
        String[] symbols = new String[lines.length];
        String enclosingType = "";
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].strip();
            if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.startsWith("@")
                    || t.startsWith("import ") || t.startsWith("package ")) {
                continue;
            }
            Matcher type = TYPE_DECL.matcher(lines[i]);
            if (type.find() && depth[i] <= 1 && !t.startsWith("return") && !t.contains("new ")) {
                if (depth[i] == 0) {
                    enclosingType = type.group(1);
                    symbols[i] = enclosingType;
                } else {
                    symbols[i] = enclosingType.isEmpty() ? type.group(1) : enclosingType + "." + type.group(1);
                }
                continue;
            }
            if (depth[i] > 1) {
                continue;
            }
            String method = methodName(lines[i]);
            if (method != null) {
                symbols[i] = depth[i] == 1 && !enclosingType.isEmpty() ? enclosingType + "." + method : method;
            }
        }
        return symbols;
    }

    private static String methodName(String line) {
        for (Pattern p : new Pattern[]{FUNC_KEYWORD, ARROW_FN, TYPED_METHOD, BARE_METHOD}) {
            Matcher m = p.matcher(line);
            if (m.find() && !NOT_NAMES.contains(m.group(1))) {
                if (p == TYPED_METHOD && (line.strip().endsWith(";") && !line.contains("{"))) {
                    continue; // a call or an abstract declaration, not a body
                }
                return m.group(1);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- python

    private static List<int[]> pythonSegments(String[] lines) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 1; i < lines.length; i++) {
            if (PY_BOUNDARY.matcher(lines[i]).find() && !lines[i - 1].strip().startsWith("@")) {
                starts.add(i);
            }
        }
        return toRanges(starts, lines.length);
    }

    private static String[] pythonSymbols(String[] lines) {
        String[] symbols = new String[lines.length];
        String enclosingClass = "";
        for (int i = 0; i < lines.length; i++) {
            Matcher m = PY_NAME.matcher(lines[i]);
            if (!m.find()) {
                continue;
            }
            boolean topLevel = m.group(1).isEmpty();
            boolean isClass = lines[i].strip().startsWith("class ");
            if (topLevel) {
                enclosingClass = isClass ? m.group(2) : "";
                symbols[i] = m.group(2);
            } else if (m.group(1).length() <= 4) {
                symbols[i] = enclosingClass.isEmpty() ? m.group(2) : enclosingClass + "." + m.group(2);
            }
        }
        return symbols;
    }

    // ---------------------------------------------------------------- markdown

    private static List<int[]> markdownSegments(String[] lines) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        boolean inFence = false;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].strip();
            if (t.startsWith("```")) {
                inFence = !inFence;
            } else if (!inFence && i > 0 && t.startsWith("#")) {
                starts.add(i);
            }
        }
        return toRanges(starts, lines.length);
    }

    private static String[] markdownSymbols(String[] lines) {
        String[] symbols = new String[lines.length];
        boolean inFence = false;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].strip();
            if (t.startsWith("```")) {
                inFence = !inFence;
            } else if (!inFence && t.startsWith("#")) {
                symbols[i] = t.replaceFirst("^#+\\s*", "");
            }
        }
        return symbols;
    }

    // ---------------------------------------------------------------- shared

    private static List<int[]> toRanges(List<Integer> starts, int lineCount) {
        List<int[]> ranges = new ArrayList<>();
        for (int k = 0; k < starts.size(); k++) {
            int end = k + 1 < starts.size() ? starts.get(k + 1) - 1 : lineCount - 1;
            if (end >= starts.get(k)) {
                ranges.add(new int[]{starts.get(k), end});
            }
        }
        return ranges;
    }

    /** Joins small neighbours until a piece would pass TARGET_LINES. */
    static List<int[]> merge(List<int[]> segments) {
        List<int[]> merged = new ArrayList<>();
        int[] current = null;
        for (int[] seg : segments) {
            if (current == null) {
                current = seg.clone();
            } else if (seg[1] - current[0] + 1 <= TARGET_LINES) {
                current[1] = seg[1];
            } else {
                merged.add(current);
                current = seg.clone();
            }
        }
        if (current != null) {
            merged.add(current);
        }
        return merged;
    }

    /** Splits anything longer than MAX_LINES (or MAX_CHARS) into overlapping windows. */
    static List<int[]> windows(String[] lines, List<int[]> ranges) {
        List<int[]> out = new ArrayList<>();
        for (int[] r : ranges) {
            if (r[1] - r[0] + 1 <= MAX_LINES && chars(lines, r[0], r[1]) <= MAX_CHARS) {
                out.add(r);
                continue;
            }
            int start = r[0];
            while (start <= r[1]) {
                int end = start;
                int size = lines[start].length();
                while (end + 1 <= r[1] && end + 1 - start < WINDOW_LINES && size + lines[end + 1].length() + 1 <= MAX_CHARS) {
                    end++;
                    size += lines[end].length() + 1;
                }
                out.add(new int[]{start, end});
                if (end >= r[1]) {
                    break;
                }
                start = Math.max(end + 1 - OVERLAP_LINES, start + 1);
            }
        }
        return out;
    }

    private static int chars(String[] lines, int from, int to) {
        int n = 0;
        for (int i = from; i <= to; i++) {
            n += lines[i].length() + 1;
        }
        return n;
    }

    /** The first declaration inside the range; failing that, the nearest one above it. */
    private static String symbolFor(String[] symbols, int[] range) {
        for (int i = range[0]; i <= range[1]; i++) {
            if (symbols[i] != null) {
                return symbols[i];
            }
        }
        for (int i = range[0] - 1; i >= 0; i--) {
            if (symbols[i] != null) {
                return symbols[i];
            }
        }
        return "";
    }
}
