package swarm.review;

import swarm.agents.Specialist;

/**
 * What one specialist contributed, for the "How the swarm worked" table.
 *
 * @param raised     findings it reported
 * @param kept       findings that became the main entry of a problem in the final review
 * @param mergedAway findings folded into another agent's (or its own) entry as duplicates
 * @param dropped    findings the lead agent dropped
 * @param seconds    time the model spent on this agent's requests
 * @param failed     pieces this agent couldn't review (Ollama error or unreadable answer)
 */
public record AgentStats(Specialist agent, int raised, int kept, int mergedAway, int dropped,
                         double seconds, int failed) {
}
