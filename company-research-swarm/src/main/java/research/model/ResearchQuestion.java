package research.model;

import java.util.List;

/**
 * One piece of the research the planner hands to a search agent.
 *
 * @param number   1, 2, 3... in the planner's order
 * @param topic    a short label, such as "Products" or "Recent news"
 * @param question what to find out, in a sentence
 * @param queries  the web searches to run for it (each mentions the company)
 */
public record ResearchQuestion(int number, String topic, String question, List<String> queries) {
}
