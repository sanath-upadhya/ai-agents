package swarm.review;

import java.util.List;
import java.util.Locale;

/** The lead agent's overall call. It's advice in the review text, never a GitHub approval. */
public enum Verdict {
    LOOKS_GOOD("Looks good"),
    WORTH_A_LOOK("Worth a careful look"),
    NEEDS_CHANGES("Needs changes");

    private final String label;

    Verdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Reads the lead's "approve" / "comment" / "request_changes", or null if it's none of those. */
    public static Verdict fromLead(String text) {
        String v = text == null ? "" : text.strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        return switch (v) {
            case "approve", "looks_good" -> LOOKS_GOOD;
            case "comment", "worth_a_look" -> WORTH_A_LOOK;
            case "request_changes", "needs_changes" -> NEEDS_CHANGES;
            default -> null;
        };
    }

    /** The rule the program uses when the lead agent gives no verdict: worst severity decides. */
    public static Verdict fromFindings(List<MergedFinding> findings) {
        if (findings.stream().anyMatch(f -> f.severity().equals("high"))) {
            return NEEDS_CHANGES;
        }
        if (findings.stream().anyMatch(f -> f.severity().equals("medium"))) {
            return WORTH_A_LOOK;
        }
        return LOOKS_GOOD;
    }
}
