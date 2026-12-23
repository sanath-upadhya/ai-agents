package upgrader.build;

/**
 * How far a Maven build got before it failed, in order. A build that fails at a later
 * phase got further, which is how the agent tells progress from going backwards: fixing
 * the main code often uncovers errors in the tests, and that is still progress.
 */
public enum Phase {
    /** Maven couldn't even download the libraries (often a version that doesn't exist). */
    RESOLVE("downloading libraries"),
    /** Failed somewhere this tool doesn't recognise. */
    OTHER("an unrecognised step"),
    COMPILE("compiling the main code"),
    TEST_COMPILE("compiling the tests"),
    TESTS("running the tests"),
    PASSED("passed");

    private final String label;

    Phase(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
