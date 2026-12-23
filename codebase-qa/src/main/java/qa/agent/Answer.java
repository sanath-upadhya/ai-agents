package qa.agent;

import java.util.List;

/**
 * What the agent found.
 *
 * @param question  the question asked
 * @param text      the answer, with every file reference checked and written in full
 * @param citations every file reference in the answer, checked
 * @param steps     the tool calls the model made, in order
 * @param usedTools false if the model couldn't call tools and answered from the first search only
 */
public record Answer(String question, String text, List<Citation> citations, List<String> steps, boolean usedTools) {

    /** The answer as printed: text, then a Sources list with links, then anything unverified. */
    public String render() {
        StringBuilder sb = new StringBuilder(text.strip()).append("\n");
        List<Citation> good = citations.stream().filter(Citation::verified).toList();
        List<Citation> bad = citations.stream().filter(c -> !c.verified()).toList();
        if (!good.isEmpty()) {
            sb.append("\nSources (checked: the files and lines exist)\n");
            for (Citation c : good) {
                sb.append("- ").append(c.location());
                if (!c.symbol().isEmpty()) {
                    sb.append("  ").append(c.symbol());
                }
                if (!c.link().isEmpty()) {
                    sb.append("\n  ").append(c.link());
                }
                sb.append("\n");
            }
        }
        if (!bad.isEmpty()) {
            sb.append("\nCouldn't verify (check these by hand)\n");
            for (Citation c : bad) {
                sb.append("- ").append(c.cited()).append(": ").append(c.problem()).append("\n");
            }
        }
        if (good.isEmpty() && bad.isEmpty()) {
            sb.append("\n(The answer cites no files, so nothing could be checked.)\n");
        }
        return sb.toString();
    }
}
