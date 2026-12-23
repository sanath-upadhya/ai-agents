package qa.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import qa.index.CodeIndex;
import qa.llm.ToolCall;
import qa.search.Hit;
import qa.search.HybridSearch;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.List;
import java.util.Locale;

/**
 * The tools the model may call. All of them only read, and only files that are in the index,
 * so the model can't open anything the scanner left out (secrets, build output, files outside
 * the folder).
 *
 * <ul>
 *   <li>{@code search_code}: keyword + meaning search, returns the best pieces with line numbers</li>
 *   <li>{@code find_text}: every line containing an exact text, like grep</li>
 *   <li>{@code read_file}: a range of lines from one file, with line numbers</li>
 *   <li>{@code list_files}: indexed file paths, optionally matching a pattern</li>
 * </ul>
 * Every result is capped in size, so one tool call can't flood the model's context.
 */
public final class CodeTools {

    static final int MAX_OUTPUT_CHARS = 12_000;
    static final int MAX_READ_LINES = 200;
    private static final int MAX_SEARCH_RESULTS = 10;
    private static final int MAX_FIND_RESULTS = 40;
    private static final int MAX_LIST = 300;

    private final ObjectMapper json = new ObjectMapper();
    private final Path root;
    private final CodeIndex index;
    private final HybridSearch search;

    public CodeTools(CodeIndex index, HybridSearch search) {
        this.root = Path.of(index.root());
        this.index = index;
        this.search = search;
    }

    /** The tool definitions, in the JSON shape Ollama's /api/chat expects. */
    public ArrayNode definitions() {
        ArrayNode tools = json.createArrayNode();
        tools.add(tool("search_code",
                "Search the codebase by keywords and meaning. Returns the best-matching pieces of code with their file paths and line numbers.",
                param("query", "string", "What to look for: a description, or names of classes, methods or variables", true),
                param("max_results", "integer", "How many pieces to return (1-10, default 6)", false)));
        tools.add(tool("find_text",
                "Find every line that contains an exact piece of text (case-insensitive), like grep. Best for a known name, string or config key.",
                param("text", "string", "The exact text to find", true)));
        tools.add(tool("read_file",
                "Read lines from one file, with line numbers. At most " + MAX_READ_LINES + " lines per call.",
                param("path", "string", "File path relative to the repo root, as shown in search results", true),
                param("start_line", "integer", "First line to read (default 1)", false),
                param("end_line", "integer", "Last line to read (default start_line + 149)", false)));
        tools.add(tool("list_files",
                "List the repo's files, optionally only those matching a glob pattern such as '**/*Controller.java' or 'src/main/**'.",
                param("pattern", "string", "Glob pattern (optional)", false)));
        return tools;
    }

    /** Runs one tool call. Never throws: problems come back as text the model can react to. */
    public String run(ToolCall call) throws InterruptedException {
        JsonNode a = call.arguments();
        try {
            String out = switch (call.name()) {
                case "search_code" -> searchCode(a.path("query").asText(""), a.path("max_results").asInt(6));
                case "find_text" -> findText(a.path("text").asText(""));
                case "read_file" -> readFile(a.path("path").asText(""), a.path("start_line").asInt(1),
                        a.has("end_line") ? a.path("end_line").asInt() : -1);
                case "list_files" -> listFiles(a.path("pattern").asText(""));
                default -> "Unknown tool '" + call.name() + "'. The tools are search_code, find_text, read_file and list_files.";
            };
            return cap(out);
        } catch (IOException e) {
            return "Error: " + e.getMessage();
        }
    }

    /** A short description of a call, for the progress lines. */
    public static String describe(ToolCall call) {
        JsonNode a = call.arguments();
        return switch (call.name()) {
            case "search_code" -> "search_code(\"" + a.path("query").asText() + "\")";
            case "find_text" -> "find_text(\"" + a.path("text").asText() + "\")";
            case "read_file" -> "read_file(" + a.path("path").asText()
                    + (a.has("start_line") ? ":" + a.path("start_line").asText() + "-" + a.path("end_line").asText("") : "") + ")";
            case "list_files" -> "list_files(" + a.path("pattern").asText("") + ")";
            default -> call.name() + "(" + a + ")";
        };
    }

    // ---------------------------------------------------------------- the tools

    String searchCode(String query, int maxResults) throws InterruptedException {
        if (query.isBlank()) {
            return "Error: search_code needs a query.";
        }
        List<Hit> hits = search.search(query, Math.max(1, Math.min(maxResults, MAX_SEARCH_RESULTS)));
        return hits.isEmpty() ? "No matches for \"" + query + "\". Try other words, or find_text with an exact name."
                : formatHits(hits);
    }

    /** Search results as the model sees them: a header per piece, then numbered lines. */
    public static String formatHits(List<Hit> hits) {
        StringBuilder sb = new StringBuilder();
        for (Hit h : hits) {
            var c = h.chunk();
            sb.append("### ").append(c.location());
            if (!c.symbol().isEmpty()) {
                sb.append("  (").append(c.symbol()).append(")");
            }
            sb.append("\n").append(numbered(c.text(), c.startLine())).append("\n\n");
        }
        return sb.toString().stripTrailing();
    }

    String findText(String text) throws IOException {
        if (text.isBlank()) {
            return "Error: find_text needs some text.";
        }
        String needle = text.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int found = 0;
        for (String path : index.files().keySet()) {
            List<String> lines = readLines(path);
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).toLowerCase(Locale.ROOT).contains(needle)) {
                    found++;
                    if (found <= MAX_FIND_RESULTS) {
                        String line = lines.get(i).strip();
                        sb.append(path).append(':').append(i + 1).append(": ")
                                .append(line.length() > 200 ? line.substring(0, 200) + "..." : line).append('\n');
                    }
                }
            }
        }
        if (found == 0) {
            return "\"" + text + "\" doesn't appear in any indexed file.";
        }
        if (found > MAX_FIND_RESULTS) {
            sb.append("... and ").append(found - MAX_FIND_RESULTS).append(" more. Narrow the text to see them.\n");
        }
        return sb.toString().stripTrailing();
    }

    String readFile(String rawPath, int start, int end) throws IOException {
        String path = resolve(rawPath);
        if (path == null) {
            return "Error: '" + rawPath + "' isn't an indexed file. Use list_files or search_code to find the right path.";
        }
        List<String> lines = readLines(path);
        if (lines.isEmpty()) {
            return path + " is empty.";
        }
        int from = Math.max(1, start);
        if (from > lines.size()) {
            return "Error: " + path + " has only " + lines.size() + " lines.";
        }
        int to = end < from ? from + 149 : end;
        to = Math.min(Math.min(to, from + MAX_READ_LINES - 1), lines.size());
        String body = String.join("\n", lines.subList(from - 1, to));
        String header = "### " + path + ":" + from + "-" + to + " (of " + lines.size() + " lines)\n";
        String more = to < lines.size() ? "\n(more below: read from line " + (to + 1) + ")" : "";
        return header + numbered(body, from) + more;
    }

    String listFiles(String pattern) {
        PathMatcher matcher = pattern.isBlank() ? null : FileSystems.getDefault().getPathMatcher("glob:" + pattern);
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        int total = 0;
        for (var e : index.files().entrySet()) {
            if (matcher != null && !matcher.matches(Path.of(e.getKey())) && !matcher.matches(Path.of(e.getKey()).getFileName())) {
                continue;
            }
            total++;
            if (shown < MAX_LIST) {
                sb.append(e.getKey()).append("  (").append(e.getValue().lineCount()).append(" lines)\n");
                shown++;
            }
        }
        if (total == 0) {
            return "No indexed files match '" + pattern + "'.";
        }
        if (total > shown) {
            sb.append("... and ").append(total - shown).append(" more. Use a pattern to narrow the list.\n");
        }
        return sb.toString().stripTrailing();
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Maps a path the model gave to an indexed file: exact match, or a unique file whose path
     * ends with it (models often drop the leading folders). Returns null if there is no single match.
     */
    String resolve(String raw) {
        String p = raw.strip().replace('\\', '/').replaceFirst("^\\./", "").replaceFirst("^/+", "");
        if (index.files().containsKey(p)) {
            return p;
        }
        String match = null;
        for (String candidate : index.files().keySet()) {
            if (candidate.endsWith("/" + p)) {
                if (match != null) {
                    return null; // ambiguous
                }
                match = candidate;
            }
        }
        return match;
    }

    /** Reads an indexed file from disk, refusing anything that resolves outside the folder. */
    private List<String> readLines(String path) throws IOException {
        Path realRoot = root.toRealPath();
        Path file = root.resolve(path).normalize();
        if (!file.toRealPath().startsWith(realRoot)) {
            throw new IOException(path + " is outside the folder.");
        }
        return Files.readAllLines(file);
    }

    static String numbered(String text, int firstLine) {
        String[] lines = text.split("\n", -1);
        int width = String.valueOf(firstLine + lines.length - 1).length();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            sb.append(String.format("%" + width + "d | ", firstLine + i)).append(lines[i]);
            if (i + 1 < lines.length) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static String cap(String out) {
        return out.length() <= MAX_OUTPUT_CHARS ? out
                : out.substring(0, MAX_OUTPUT_CHARS) + "\n... (cut here: ask for less, e.g. a smaller line range)";
    }

    private ObjectNode tool(String name, String description, ObjectNode... params) {
        ObjectNode t = json.createObjectNode().put("type", "function");
        ObjectNode fn = t.putObject("function").put("name", name).put("description", description);
        ObjectNode schema = fn.putObject("parameters").put("type", "object");
        ObjectNode props = schema.putObject("properties");
        ArrayNode required = schema.putArray("required");
        for (ObjectNode p : params) {
            String pName = p.remove("_name").asText();
            boolean req = p.remove("_required").asBoolean();
            props.set(pName, p);
            if (req) {
                required.add(pName);
            }
        }
        return t;
    }

    private ObjectNode param(String name, String type, String description, boolean required) {
        return json.createObjectNode().put("_name", name).put("_required", required)
                .put("type", type).put("description", description);
    }
}
