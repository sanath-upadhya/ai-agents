package research.model;

/**
 * A fact a search agent offered that the program threw away, kept for the research log.
 *
 * @param text   what the agent claimed
 * @param source which source it named (as the agent wrote it)
 * @param reason why it was dropped
 */
public record DroppedFact(String text, String source, String reason) {
}
