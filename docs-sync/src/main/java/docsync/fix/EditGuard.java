package docsync.fix;

import docsync.find.Candidate;
import docsync.find.JavaSource;
import docsync.find.MarkdownSections;
import docsync.find.Mentions;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks every edit the model proposes before anything is written. A prompt can be ignored;
 * these rules can't:
 * <ul>
 *   <li>The text to replace must appear <b>exactly once</b> in the doc block. Nothing outside
 *       the block can change.</li>
 *   <li>A Javadoc edit must leave the file's <b>code identical</b>: the program parses the file
 *       before and after and compares them with all comments removed.</li>
 *   <li>The new text can't mention a name the change <b>removed</b>: that's the mistake being fixed.</li>
 *   <li>No opening or closing a comment, no breaking a Markdown code fence, no rewriting a whole
 *       file in place of a small edit.</li>
 * </ul>
 */
public final class EditGuard {

    /** What survived the checks: the new block text, the edits used, and why the others were refused. */
    public record Result(String newBlock, List<Edit> applied, List<String> refused) {
        public boolean changed() {
            return !applied.isEmpty();
        }
    }

    private EditGuard() {
    }

    /**
     * @param c        the block the edits are for
     * @param fileText the whole file as it is now (LF line endings)
     * @param edits    what the model proposed
     * @param gone     names the change removed from the code
     */
    public static Result check(Candidate c, String fileText, List<Edit> edits, List<String> gone) {
        String original = MarkdownSections.slice(fileText, c.startLine(), c.endLine());
        String block = original;
        List<Edit> applied = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        boolean javadoc = c.kind() == Candidate.Kind.JAVADOC;
        for (Edit e : edits) {
            String why = problem(e, block, javadoc, gone);
            if (why != null) {
                refused.add(why);
                continue;
            }
            String replacement = javadoc ? tidyJavadoc(e.replace(), block, e.find()) : e.replace();
            block = block.replace(e.find(), replacement);
            applied.add(new Edit(e.find(), replacement));
        }
        if (applied.isEmpty()) {
            return new Result(original, List.of(), refused);
        }
        if (javadoc) {
            String newFile = replaceLines(fileText, c.startLine(), c.endLine(), block);
            if (!JavaSource.parse(newFile).isPresent()) {
                refused.add("After the edits the Java file no longer parses, so none were used.");
                return new Result(original, List.of(), refused);
            }
            if (!JavaSource.sameCode(fileText, newFile)) {
                refused.add("The edits would change the file's code, not only its comments, so none were used.");
                return new Result(original, List.of(), refused);
            }
        }
        return new Result(block, applied, refused);
    }

    /** Why an edit can't be used, or null if it's fine. */
    static String problem(Edit e, String block, boolean javadoc, List<String> gone) {
        String find = e.find();
        if (find.isBlank()) {
            return "An edit had nothing to find.";
        }
        if (find.equals(e.replace())) {
            return "An edit replaced \"" + shorten(find) + "\" with the same text.";
        }
        int count = occurrences(block, find);
        if (count == 0) {
            return "\"" + shorten(find) + "\" isn't in the block exactly as written.";
        }
        if (count > 1) {
            return "\"" + shorten(find) + "\" appears " + count + " times in the block, so it's not clear which to change.";
        }
        for (String name : gone) {
            if (Mentions.mentions(e.replace(), name)) {
                return "The new text still mentions `" + name + "`, which the change removed.";
            }
        }
        if (e.replace().length() > Math.max(2000, find.length() * 4)) {
            return "An edit replaced " + find.length() + " characters with " + e.replace().length()
                    + ", which is a rewrite, not a fix.";
        }
        if (javadoc && (e.replace().contains("*/") || e.replace().contains("/*"))) {
            return "An edit would open or close a comment inside the Javadoc.";
        }
        if (!javadoc && fences(find) != fences(e.replace())) {
            return "An edit would add or remove a code fence (```), which would break the page.";
        }
        return null;
    }

    /**
     * Models often drop the " * " at the start of new Javadoc lines, or indent it differently.
     * Put it back with the same indentation as the line the edit starts on, so the comment stays well formed.
     */
    static String tidyJavadoc(String replace, String block, String find) {
        if (!replace.contains("\n")) {
            return replace;
        }
        int at = block.indexOf(find);
        int lineStart = block.lastIndexOf('\n', at) + 1;
        int lineEnd = block.indexOf('\n', at);
        String startLine = block.substring(lineStart, lineEnd < 0 ? block.length() : lineEnd);
        Matcher m = Pattern.compile("^(\\s*)\\*").matcher(startLine);
        String indent = m.find() ? m.group(1) : " ".repeat(leadingSpaces(startLine));
        String[] lines = replace.split("\n", -1);
        StringBuilder sb = new StringBuilder(lines[0]);
        for (int i = 1; i < lines.length; i++) {
            sb.append('\n');
            String line = lines[i].stripLeading();
            if (line.startsWith("*")) {
                sb.append(indent).append(line);
            } else {
                sb.append(indent).append(line.isEmpty() ? "*" : "* " + line);
            }
        }
        return sb.toString();
    }

    private static int leadingSpaces(String s) {
        int n = 0;
        while (n < s.length() && s.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    /** The file with lines {@code start..end} (1-based, inclusive) replaced by {@code block}. */
    public static String replaceLines(String fileText, int start, int end, String block) {
        List<String> lines = MarkdownSections.lines(fileText);
        List<String> out = new ArrayList<>(lines.subList(0, start - 1));
        out.addAll(List.of(block.split("\n", -1)));
        out.addAll(lines.subList(Math.min(end, lines.size()), lines.size()));
        return String.join("\n", out) + (fileText.endsWith("\n") ? "\n" : "");
    }

    static int occurrences(String text, String part) {
        int n = 0;
        int from = 0;
        while ((from = text.indexOf(part, from)) >= 0) {
            n++;
            from += Math.max(1, part.length());
        }
        return n;
    }

    private static int fences(String s) {
        return occurrences(s, "```") + occurrences(s, "~~~");
    }

    private static String shorten(String s) {
        String one = s.replace("\n", "\\n");
        return one.length() <= 60 ? one : one.substring(0, 57) + "...";
    }
}
