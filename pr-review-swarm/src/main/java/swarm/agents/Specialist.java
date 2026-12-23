package swarm.agents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The specialist agents in the swarm. Each one reads the same diff but looks for one kind
 * of problem only, with its own instructions.
 *
 * Why split the job? A single "review everything" prompt makes a small model spread its
 * attention thin: it tends to report the two most obvious things and stop. Giving each
 * agent one narrow question ("is anything here slow?") gets more careful answers, and the
 * lead agent then cleans up the overlap.
 */
public enum Specialist {

    SECURITY("security", "Security", """
            You are the SECURITY specialist. Look only for security problems:
            - injection of any kind (SQL, NoSQL/MongoDB queries built from input, shell, path traversal)
            - missing or wrong authentication and authorisation checks
            - secrets, tokens or passwords in code, logs or error messages
            - unsafe deserialisation, unvalidated redirects, weak crypto, missing input validation
              at a trust boundary (HTTP handlers, message consumers, file uploads)
            - personal or sensitive data written to logs or sent where it shouldn't go
            Ignore performance, style and test coverage: other agents cover those."""),

    PERFORMANCE("performance", "Performance", """
            You are the PERFORMANCE specialist. Look only for things that will be slow or
            use too much memory, CPU, network or database time:
            - database calls or HTTP calls inside loops (N+1 queries)
            - MongoDB queries that can't use an index, unbounded finds, loading whole
              collections or files into memory
            - work repeated on every request that could be done once, missing pagination
            - blocking calls on request or event-loop threads, locks held too long
            - inefficient algorithms or data structures for the sizes involved
            Only report what will matter at realistic data sizes. Ignore security, style and
            test coverage: other agents cover those."""),

    TESTS("tests", "Test coverage", """
            You are the TEST COVERAGE specialist. Look only at whether the change is tested:
            - new or changed behaviour (branches, error paths, edge cases) with no test change
              in this PR that exercises it
            - tests in the PR that don't really check anything (no assertions, assertions that
              always pass, mocking the very thing under test)
            - tests that will be flaky (timing, ordering, shared state, real network or clock)
            You get the list of every file the PR changes, so you can see whether tests were
            added elsewhere in the PR. Name the specific case that is untested.
            Ignore security, performance and style: other agents cover those."""),

    CORRECTNESS("correctness", "Correctness", """
            You are the CORRECTNESS specialist. Look only for bugs: code that will do the
            wrong thing.
            - wrong logic or conditions, off-by-one, null or undefined handling
            - broken error handling, swallowed exceptions, resource leaks
            - race conditions and data that can be lost or corrupted
            - wrong MongoDB queries or updates, missing awaits, wrong API use
            - behaviour that changed in a way callers won't expect
            Ignore security, performance and test coverage: other agents cover those.""");

    private final String key;
    private final String displayName;
    private final String focus;

    Specialist(String key, String displayName, String focus) {
        this.key = key;
        this.displayName = displayName;
        this.focus = focus;
    }

    /** The short name used on the command line and in the review, e.g. "security". */
    public String key() {
        return key;
    }

    /** The name shown in the review's table, e.g. "Test coverage". */
    public String displayName() {
        return displayName;
    }

    /** The part of the instructions that makes this agent a specialist. */
    public String focus() {
        return focus;
    }

    /** Reads "security,tests" from --agents. */
    public static List<Specialist> parseList(String text) {
        List<Specialist> chosen = new ArrayList<>();
        for (String part : text.split(",")) {
            String want = part.strip().toLowerCase(Locale.ROOT);
            if (want.isEmpty()) {
                continue;
            }
            Specialist match = null;
            for (Specialist s : values()) {
                if (s.key.equals(want)) {
                    match = s;
                }
            }
            if (match == null) {
                throw new IllegalArgumentException("Unknown agent \"" + want + "\". Choose from: " + keys() + ".");
            }
            if (!chosen.contains(match)) {
                chosen.add(match);
            }
        }
        if (chosen.isEmpty()) {
            throw new IllegalArgumentException("--agents needs at least one of: " + keys() + ".");
        }
        return chosen;
    }

    private static String keys() {
        return String.join(", ", java.util.Arrays.stream(values()).map(Specialist::key).toList());
    }
}
