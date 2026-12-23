package docsync.fix;

import docsync.find.Candidate;
import docsync.find.ChangeAnalysis;

import java.util.List;
import java.util.stream.Collectors;

/** What the model is told, and what it's asked about each doc block. */
public final class Prompts {

    private Prompts() {
    }

    public static final String SYSTEM = """
            You keep a project's documentation in step with its code. You are shown one piece of
            documentation (a Javadoc comment or a section of a Markdown file), why it was picked,
            and the part of a code change that may have made it wrong.

            Decide one thing: does this block now say something false, or leave out something a
            reader needs because of this change (for example a parameter that was added, a flag
            that was renamed, a default that changed)? If yes, fix it with the smallest edits that
            make it true again.

            Rules:
            - Judge only against the code change you are shown. Don't guess at behaviour you can't see.
            - If the block is still correct, say so. Old wording that is still true is not stale.
            - Keep the author's wording, tone and format. Change only what is wrong. No rewording
              for style, no new sections, no marketing language.
            - Each edit replaces text that you copy exactly from the block, character for character,
              including spaces and the leading " * " of Javadoc lines. The text you copy must appear
              only once in the block: include a few neighbouring words if needed.
            - Javadoc edits change comment text only. Keep each line's leading " * ". Don't add or
              remove code, and don't open or close a comment.
            - Markdown edits must keep code fences (```) balanced.
            - Never mention a name the change removed, except to say it was replaced.
            - If something is wrong but you can't tell what the right text is, set "stale": true,
              explain in "reason", and give no edits. A person will fix it.

            Answer with only this JSON object, nothing before or after it:
            {"stale": true or false,
             "reason": "one or two sentences: what is wrong and why, or why it is still right",
             "edits": [{"find": "exact text from the block", "replace": "new text"}]}
            Use "edits": [] when "stale" is false.
            """;

    public static String user(Candidate c, String block, ChangeAnalysis analysis, String compared, List<String> changedFiles) {
        StringBuilder sb = new StringBuilder();
        sb.append("## The change\n");
        sb.append("Compared ").append(compared).append(" with the files as they are now.\n");
        sb.append("Files changed: ").append(String.join(", ", changedFiles.stream().limit(30).toList()));
        if (changedFiles.size() > 30) {
            sb.append(" and ").append(changedFiles.size() - 30).append(" more");
        }
        sb.append('\n');
        if (!analysis.gone().isEmpty()) {
            sb.append("Names removed from all code: ").append(analysis.gone().stream().limit(30)
                    .map(g -> "`" + g.name() + "` (" + g.what() + ", " + g.path() + ")")
                    .collect(Collectors.joining(", "))).append('\n');
        }
        if (!analysis.added().isEmpty()) {
            sb.append("Flags and settings added: ").append(analysis.added().stream().limit(30)
                    .map(a -> "`" + a.name() + "` (" + a.path() + ")")
                    .collect(Collectors.joining(", "))).append('\n');
        }
        sb.append("\n## Why this block was picked\n");
        for (String r : c.reasons()) {
            sb.append("- ").append(r).append('\n');
        }
        if (!c.facts().isEmpty()) {
            sb.append("\nThe program checked these against the code, and they are certainly true:\n");
            for (String f : c.facts()) {
                sb.append("- ").append(f).append('\n');
            }
        }
        if (!c.evidence().isBlank()) {
            sb.append("\n## The relevant code change\n").append(c.evidence()).append('\n');
        }
        sb.append("\n## The documentation block (").append(c.where()).append(")\n");
        sb.append(c.kind() == Candidate.Kind.JAVADOC ? "```java\n" : "````markdown\n");
        sb.append(block).append('\n');
        sb.append(c.kind() == Candidate.Kind.JAVADOC ? "```\n" : "````\n");
        sb.append("\nIs this block out of date because of the change? Answer with only the JSON object.");
        return sb.toString();
    }

    public static String retryUnreadable(String user, String reply) {
        return user + "\n\n## Your last answer\n" + reply.strip()
                + "\n\nThat answer wasn't a JSON object with \"stale\", \"reason\" and \"edits\". "
                + "Answer again with only the JSON object.";
    }

    public static String retryRefused(String user, String reply, List<String> refused) {
        return user + "\n\n## Your last answer\n" + reply.strip()
                + "\n\n## The program refused some of your edits\n"
                + refused.stream().map(r -> "- " + r).collect(Collectors.joining("\n"))
                + "\n\nAnswer again with the complete set of edits you want (not only the refused ones). "
                + "Copy the text to find exactly from the block. Answer with only the JSON object.";
    }
}
