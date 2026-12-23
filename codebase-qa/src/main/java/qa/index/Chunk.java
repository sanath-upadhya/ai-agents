package qa.index;

/**
 * One searchable piece of a file: usually a method, a class header with its fields, or a
 * section of a document.
 *
 * @param path      file path relative to the folder, with forward slashes
 * @param startLine first line, counting from 1
 * @param endLine   last line, inclusive
 * @param symbol    the class, method or heading this piece is about, or "" if none was found
 * @param text      the lines themselves
 */
public record Chunk(String path, int startLine, int endLine, String symbol, String text) {

    /** "src/Foo.java:10-42" */
    public String location() {
        return path + ":" + startLine + "-" + endLine;
    }

    /** What the embedding model sees: where the piece lives, then the code. */
    public String embeddingText() {
        return "File: " + path + (symbol.isEmpty() ? "" : "\nSymbol: " + symbol) + "\n\n" + text;
    }
}
