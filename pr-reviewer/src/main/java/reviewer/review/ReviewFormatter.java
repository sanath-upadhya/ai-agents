package reviewer.review;

import java.util.List;

/** Writes the review as Markdown: readable in the terminal, and ready to post on GitHub. */
public final class ReviewFormatter {

    private ReviewFormatter() {
    }

    public static String markdown(Review r) {
        StringBuilder m = new StringBuilder();
        m.append("## Review of PR #").append(r.pr().number()).append(": ").append(r.pr().title()).append("\n\n");
        m.append("### Summary\n\n").append(r.summary()).append("\n\n");

        List<Finding> bugs = r.findings().stream().filter(f -> f.kind().equals("bug")).toList();
        List<Finding> risks = r.findings().stream().filter(f -> f.kind().equals("risk")).toList();
        section(m, "Likely bugs", bugs);
        section(m, "Risky spots", risks);

        if (!r.skippedFiles().isEmpty()) {
            m.append("### Not reviewed\n\n");
            r.skippedFiles().forEach(s -> m.append("- ").append(s).append('\n'));
            m.append('\n');
        }
        if (!r.problems().isEmpty()) {
            m.append("### Problems while reviewing\n\n");
            r.problems().forEach(p -> m.append("- ").append(p.replace("\n", "\n  ")).append('\n'));
            m.append('\n');
        }
        m.append("---\n_Reviewed locally by ").append(r.model()).append(" (")
                .append(r.reviewedLines()).append(" changed lines, ")
                .append(r.pieces()).append(r.pieces() == 1 ? " piece" : " pieces")
                .append("). A small model can miss things and get things wrong; treat this as a second pair of eyes._\n");
        return m.toString();
    }

    /**
     * The model's thinking as its own Markdown file, one section per piece it reviewed.
     * Returns null when there is no thinking to save.
     */
    public static String thinkingMarkdown(Review r) {
        if (r.thinking().isEmpty()) {
            return null;
        }
        StringBuilder m = new StringBuilder();
        m.append("# Model thinking for PR #").append(r.pr().number()).append(": ").append(r.pr().title()).append("\n\n");
        m.append("What ").append(r.model()).append(" reasoned through before writing the review. ")
                .append("It's a working draft, so it can include ideas the model later dropped.\n\n");
        r.thinking().forEach((label, text) -> m.append("## ").append(label).append("\n\n").append(text.strip()).append("\n\n"));
        return m.toString();
    }

    private static void section(StringBuilder m, String heading, List<Finding> findings) {
        m.append("### ").append(heading).append("\n\n");
        if (findings.isEmpty()) {
            m.append("None found.\n\n");
            return;
        }
        for (Finding f : findings) {
            m.append("- **[").append(f.severity()).append("] ").append(f.title()).append("**, `")
                    .append(f.file());
            if (f.line() != null) {
                m.append(':').append(f.line());
            }
            m.append('`');
            if (f.line() != null && !f.lineChecked()) {
                m.append(" (that line isn't in the diff, so check where it means)");
            }
            m.append("\n  ").append(f.detail()).append('\n');
        }
        m.append('\n');
    }
}
