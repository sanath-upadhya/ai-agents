package qa.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Splits text into search words the way code is written: {@code handleLoginRequest} gives
 * "handleloginrequest", "handle", "login" and "request", and {@code MAX_RETRY_COUNT} gives
 * "max_retry_count", "max", "retry" and "count". So a question that says "login request"
 * finds code that only says {@code handleLoginRequest}.
 */
public final class Tokens {

    private static final Set<String> STOP = Set.of(
            "a", "an", "the", "is", "are", "was", "be", "of", "in", "on", "to", "and", "or", "for", "with",
            "where", "what", "which", "who", "how", "why", "when", "does", "do", "did", "it", "its", "this",
            "that", "there", "here", "i", "we", "you", "my", "our", "can", "should", "would", "me", "find",
            "show", "code", "file", "files", "about");

    private Tokens() {
    }

    public static List<String> of(String text) {
        List<String> out = new ArrayList<>();
        for (String word : text.split("[^A-Za-z0-9_]+")) {
            if (word.isEmpty()) {
                continue;
            }
            add(out, word.toLowerCase(Locale.ROOT));
            String[] parts = word.split("_|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|(?<=[A-Za-z])(?=[0-9])");
            if (parts.length > 1) {
                for (String p : parts) {
                    add(out, p.toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    private static void add(List<String> out, String token) {
        if (token.length() > 1 && !STOP.contains(token)) {
            out.add(token);
        }
    }
}
