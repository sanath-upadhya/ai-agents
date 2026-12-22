package reviewer.review;

/**
 * One thing the model thinks is wrong or risky.
 *
 * @param kind        "bug" (likely wrong behaviour) or "risk" (might break, worth a careful look)
 * @param severity    "high", "medium" or "low"
 * @param line        line number in the new file, or null if the model didn't give one
 * @param lineChecked true when that line really appears in the diff the model was shown;
 *                    false means the model may have made the number up, so check by hand
 */
public record Finding(String kind, String severity, String file, Integer line, boolean lineChecked,
                      String title, String detail) {

    int severityRank() {
        return switch (severity) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }
}
