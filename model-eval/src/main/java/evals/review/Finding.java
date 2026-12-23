package evals.review;

/**
 * One problem a model reported.
 *
 * @param line        line in the new file, or null if the model gave none
 * @param lineChecked true when that line really is in the diff the model was shown
 */
public record Finding(String kind, String severity, String file, Integer line, boolean lineChecked,
                      String title, String detail) {

    /** Title and detail together, which is what the keyword check reads. */
    public String text() {
        return title + " " + detail;
    }
}
