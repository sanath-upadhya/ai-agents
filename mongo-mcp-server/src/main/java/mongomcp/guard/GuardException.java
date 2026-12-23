package mongomcp.guard;

/** A request the server refuses. The message goes back to the AI app as the tool's answer. */
public class GuardException extends RuntimeException {
    public GuardException(String message) {
        super(message);
    }
}
