package docsync.find;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A piece of documentation the change may have made wrong: one Javadoc comment, or one
 * section of a Markdown file. This is what the model is asked about, and the only text an
 * answer about it may edit.
 *
 * @param kind      Javadoc or Markdown
 * @param path      the file, relative to the repository's top folder
 * @param startLine first line of the block (1-based)
 * @param endLine   last line of the block
 * @param where     a readable name: "InvoiceSender.send(String, boolean)" or "README.md, Configuration"
 * @param reasons   why the program picked it, sent to the model and shown in the report
 * @param facts     mistakes the program can prove on its own (an @param for a parameter that
 *                  doesn't exist), reported whatever the model says
 * @param evidence  the part of the code change that matters for this block
 * @param priority  0 = proven mistake, 1 = mentions something removed, 2 = documents changed code, 3 = may need a mention
 */
public record Candidate(Kind kind, String path, int startLine, int endLine, String where,
                        List<String> reasons, List<String> facts, String evidence, int priority) {

    public enum Kind { JAVADOC, MARKDOWN }

    public Candidate {
        reasons = List.copyOf(reasons);
        facts = List.copyOf(facts);
    }

    public String key() {
        return path + ":" + startLine + "-" + endLine;
    }

    /** Two findings about the same block become one, with every reason kept. */
    public Candidate mergedWith(Candidate other) {
        LinkedHashSet<String> r = new LinkedHashSet<>(reasons);
        r.addAll(other.reasons);
        LinkedHashSet<String> f = new LinkedHashSet<>(facts);
        f.addAll(other.facts);
        String ev = evidence;
        if (!other.evidence.isBlank() && !evidence.contains(other.evidence)) {
            ev = evidence.isBlank() ? other.evidence : evidence + "\n\n" + other.evidence;
        }
        return new Candidate(kind, path, startLine, endLine, where, new ArrayList<>(r), new ArrayList<>(f), ev,
                Math.min(priority, other.priority));
    }
}
