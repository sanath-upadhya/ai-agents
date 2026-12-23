package upgrader.build;

/**
 * One thing that went wrong in a build.
 *
 * @param file    the source file, relative to the project folder, or null if the log didn't say
 * @param line    the line in that file, or 0
 * @param message what the compiler or the test said, first line only
 */
public record BuildError(String file, int line, String message) {

    /** A short, stable form used to notice when two builds failed the same way. */
    public String key() {
        return (file == null ? "?" : file) + ":" + line + ":" + message;
    }

    @Override
    public String toString() {
        return file == null ? message : file + ":" + line + ": " + message;
    }
}
