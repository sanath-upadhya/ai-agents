package upgrader.fix;

/**
 * One change the model wants: replace {@code find} with {@code replace} in {@code file}.
 * Find-and-replace with exact text, rather than line numbers or a diff, because a small
 * model copies text far more reliably than it counts lines or writes a valid patch.
 *
 * @param file    path relative to the project folder
 * @param find    text copied exactly from the file, long enough to appear only once
 * @param replace what to put there instead
 * @param why     one line on why, for the report
 */
public record Edit(String file, String find, String replace, String why) {
}
