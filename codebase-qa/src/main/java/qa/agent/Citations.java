package qa.agent;

import qa.index.Chunk;
import qa.index.CodeIndex;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks every "file:lines" reference in the model's answer against the index.
 *
 * A small local model can misremember a path or a line number. So before the answer is shown,
 * each reference is looked up: the file must be indexed and the lines must exist in it. A
 * path the model shortened ("GitHubClient.java:40") is matched to the one indexed file that
 * ends with it. Good references are rewritten with the full path (and get a GitHub link when
 * the folder is a GitHub clone); bad ones are marked "(not found)" in the answer and listed
 * separately, so you know which parts to check by hand.
 */
public final class Citations {

    /** path:12, path:12-30, path#L12, path#L12-L30, optionally in backticks. */
    private static final Pattern REF = Pattern.compile(
            "(`?)(?<![\\w/:.\\-])([A-Za-z0-9_.\\-]+(?:/[A-Za-z0-9_.\\-]+)*\\.[A-Za-z0-9]+)"
                    + "(?::(\\d+)(?:\\s*-\\s*(\\d+))?|#L(\\d+)(?:-L(\\d+))?)(`?)");

    public record Checked(String text, List<Citation> citations) {

        public List<Citation> verified() {
            return citations.stream().filter(Citation::verified).toList();
        }

        public List<Citation> unverified() {
            return citations.stream().filter(c -> !c.verified()).toList();
        }
    }

    private Citations() {
    }

    /**
     * @param resolver maps a path as written to an indexed path (or null if none matches)
     */
    public static Checked check(String answer, CodeIndex index, Function<String, String> resolver,
                                Optional<RepoLinks> links) {
        Map<String, Citation> seen = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder();
        Matcher m = REF.matcher(answer);
        while (m.find()) {
            String written = m.group(2);
            if (written.substring(written.lastIndexOf('.') + 1).matches("\\d+")) {
                m.appendReplacement(out, Matcher.quoteReplacement(m.group(0))); // an address like 127.0.0.1:11434, not a file
                continue;
            }
            int start = Integer.parseInt(m.group(3) != null ? m.group(3) : m.group(5));
            String endText = m.group(3) != null ? m.group(4) : m.group(6);
            int end = endText == null ? start : Integer.parseInt(endText);
            String cited = m.group(0).replace("`", "");

            String path = resolver.apply(written);
            Citation c;
            if (path == null) {
                c = new Citation(cited, written, start, end, false, "no indexed file matches this path", "", "");
            } else {
                int lines = index.files().get(path).lineCount();
                if (start < 1 || end < start || end > lines) {
                    c = new Citation(cited, path, start, end, false,
                            "the file has " + lines + " lines", "", "");
                } else {
                    c = new Citation(cited, path, start, end, true, "", symbolAt(index, path, start),
                            links.map(l -> l.link(path, start, end)).orElse(""));
                }
            }
            seen.putIfAbsent(c.location(), c);
            String replacement = c.verified() ? "`" + c.location() + "`" : "`" + cited + "` (not found)";
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return new Checked(out.toString(), new ArrayList<>(seen.values()));
    }

    private static String symbolAt(CodeIndex index, String path, int line) {
        for (Chunk c : index.chunks()) {
            if (c.path().equals(path) && c.startLine() <= line && line <= c.endLine()) {
                return c.symbol();
            }
        }
        return "";
    }
}
