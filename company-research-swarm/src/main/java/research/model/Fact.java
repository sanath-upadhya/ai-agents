package research.model;

/**
 * A fact a search agent found, and checked by the program.
 *
 * @param text     the fact in the agent's words
 * @param quote    the exact words from the page that back it up (found in the page by the program)
 * @param source   the page it came from
 * @param question the research question it answers
 */
public record Fact(String text, String quote, Source source, ResearchQuestion question) {
}
