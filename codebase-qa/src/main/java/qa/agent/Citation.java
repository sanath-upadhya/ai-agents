package qa.agent;

/**
 * One "file:lines" reference in an answer, after checking.
 *
 * @param cited     the text as the model wrote it
 * @param path      the indexed file it points to, or the path as written if no file matched
 * @param startLine first line
 * @param endLine   last line
 * @param verified  true when the file is in the index and the lines exist
 * @param problem   why it couldn't be verified, or "" when it was
 * @param symbol    the class or method at those lines, if known
 * @param link      a GitHub permalink, or "" when the folder isn't a GitHub clone
 */
public record Citation(String cited, String path, int startLine, int endLine, boolean verified,
                       String problem, String symbol, String link) {

    public String location() {
        return startLine == endLine ? path + ":" + startLine : path + ":" + startLine + "-" + endLine;
    }
}
