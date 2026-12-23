package swarm.review;

import swarm.agents.Specialist;

/**
 * One problem a specialist agent reported, after the program has checked it.
 *
 * @param id          a number for this finding, unique in the run, so the lead agent can
 *                    refer to it ("merge 3 and 7") without copying files and lines around
 * @param agent       which specialist found it
 * @param severity    "high", "medium" or "low"
 * @param line        line number in the new file, or null if the model didn't give one
 * @param lineChecked true when that line really appears in the diff the agent was shown;
 *                    false means the model may have made the number up, so check by hand
 * @param snippet     the numbered diff lines around that line, shown to the lead agent so
 *                    it can judge the finding without reading the whole diff again
 */
public record Finding(int id, Specialist agent, String severity, String file, Integer line, boolean lineChecked,
                      String title, String detail, String snippet) {

    public Finding withId(int newId) {
        return new Finding(newId, agent, severity, file, line, lineChecked, title, detail, snippet);
    }

    /** "src/A.java:42", or just the file when there's no line. */
    public String location() {
        return line == null ? file : file + ":" + line;
    }

    public static int severityRank(String severity) {
        return switch (severity) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }
}
