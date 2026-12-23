package swarm.review;

/** A specialist's finding that the lead agent decided not to keep, and why. */
public record DroppedFinding(Finding finding, String reason) {
}
