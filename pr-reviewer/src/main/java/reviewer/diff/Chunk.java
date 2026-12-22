package reviewer.diff;

import java.util.List;

/** One piece of the PR that goes to the model in a single request. */
public record Chunk(int index, int total, List<FilePart> parts) {

    public int changedLines() {
        return parts.stream().mapToInt(FilePart::changedLines).sum();
    }

    public String label() {
        return total == 1 ? "the whole PR" : "part " + index + " of " + total;
    }
}
