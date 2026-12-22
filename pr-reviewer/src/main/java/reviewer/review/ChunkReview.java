package reviewer.review;

import java.util.List;

/** What the model said about one piece of the PR. */
public record ChunkReview(String summary, List<Finding> findings, boolean parsed, String rawAnswer) {
}
