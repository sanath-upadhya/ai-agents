package swarm.review;

import java.util.List;

/** What one specialist said about one piece of the PR. */
public record SpecialistResult(String summary, List<Finding> findings, boolean parsed, String rawAnswer) {
}
