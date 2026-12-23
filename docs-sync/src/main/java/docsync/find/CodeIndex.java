package docsync.find;

import docsync.git.ChangeSet;
import docsync.git.FileDiff;
import docsync.git.Git;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every text file in the repository as it is on disk now, split into code and docs.
 *
 * The code side answers "does this name still exist anywhere?", which is what turns "a line
 * mentioning X was removed" into "X is gone". A name that moved to another file isn't gone.
 * The docs side is the Markdown the agent may fix.
 */
public class CodeIndex {

    private static final List<String> SKIP_DIRS = List.of("target/", "build/", "node_modules/", "dist/", ".git/",
            "vendor/", ".idea/", ".gradle/");

    private final Map<String, String> code;
    private final Map<String, String> codeNoComments;
    private final Map<String, String> docs;

    public CodeIndex(Map<String, String> code, Map<String, String> docs) {
        this.code = Map.copyOf(code);
        this.docs = Map.copyOf(docs);
        Map<String, String> stripped = new LinkedHashMap<>();
        code.forEach((path, text) -> stripped.put(path, Comments.strip(path, text)));
        this.codeNoComments = Map.copyOf(stripped);
    }

    public static CodeIndex load(Git git, Path root) throws IOException {
        Map<String, String> code = new LinkedHashMap<>();
        Map<String, String> docs = new LinkedHashMap<>();
        for (String path : git.listFiles()) {
            if (skipped(path)) {
                continue;
            }
            Optional<String> text = ChangeSet.readText(root.resolve(path));
            if (text.isEmpty()) {
                continue;
            }
            if (isMarkdown(path)) {
                docs.put(path, text.get());
            } else if (!FileDiff.isDoc(path)) {
                code.put(path, text.get());
            }
        }
        return new CodeIndex(code, docs);
    }

    static boolean skipped(String path) {
        String p = "/" + path;
        for (String dir : SKIP_DIRS) {
            if (p.contains("/" + dir)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isMarkdown(String path) {
        String p = path.toLowerCase();
        return p.endsWith(".md") || p.endsWith(".markdown");
    }

    /** True if some code file still uses this name as a whole word, comments not counted. */
    public boolean codeMentions(String symbol) {
        for (String text : codeNoComments.values()) {
            if (text.contains(symbol) && Symbols.mentions(text, symbol)) {
                return true;
            }
        }
        return false;
    }

    public Map<String, String> code() {
        return code;
    }

    public Map<String, String> docs() {
        return docs;
    }

    public Map<String, String> javaFiles() {
        Map<String, String> out = new LinkedHashMap<>();
        code.forEach((path, text) -> {
            if (FileDiff.isJava(path)) {
                out.put(path, text);
            }
        });
        return out;
    }
}
