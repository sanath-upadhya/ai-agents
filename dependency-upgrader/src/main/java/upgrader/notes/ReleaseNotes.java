package upgrader.notes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The release notes between the old and the new version, and the logic for choosing
 * which parts the model gets to read.
 *
 * Jumping many versions (Guava 17 to 33 is sixteen major releases) gives far more notes
 * than fit in a local model's context. So the model gets, in this order, until the space
 * runs out:
 * <ol>
 *   <li>every line that mentions a name from the build errors (if the compiler says
 *       {@code firstNonNull} is missing, the line saying it moved to {@code MoreObjects}),</li>
 *   <li>the notes of each new major version, where breaking changes usually are,</li>
 *   <li>the rest, newest first.</li>
 * </ol>
 *
 * @param source  where the notes came from, for the report
 * @param releases one entry per release, oldest first
 * @param problem why there are no notes, if there aren't any
 */
public record ReleaseNotes(String source, List<Release> releases, String problem) {

    public record Release(String name, String version, String body) {
    }

    private static final Pattern WORD = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]{3,}");
    private static final Set<String> COMMON = Set.of("java", "lang", "string", "object", "method", "symbol",
            "location", "class", "cannot", "find", "test", "tests", "failed", "error", "found", "required",
            "variable", "interface", "package", "does", "exist", "incompatible", "types", "with", "from", "this",
            "that", "nosuchmethod", "nosuchmethoderror", "util", "list", "void", "static", "public", "type",
            "integer", "boolean", "override", "should", "expected", "actual", "assertion", "assertionfailederror");

    public static ReleaseNotes none(String problem) {
        return new ReleaseNotes(null, List.of(), problem);
    }

    public boolean isEmpty() {
        return releases.isEmpty();
    }

    /** The notes to show the model, chosen as described above and cut to {@code maxChars}. */
    public String forPrompt(List<String> errorMessages, int maxChars) {
        if (releases.isEmpty() || maxChars <= 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        Set<String> used = new LinkedHashSet<>();

        Set<String> words = wordsFrom(errorMessages);
        if (!words.isEmpty()) {
            StringBuilder hits = new StringBuilder();
            for (Release r : releases) {
                for (String line : r.body().lines().toList()) {
                    String lower = line.toLowerCase(Locale.ROOT);
                    if (words.stream().anyMatch(lower::contains) && used.add(r.name() + "|" + line)) {
                        hits.append("- [").append(r.name()).append("] ").append(line.strip()).append('\n');
                    }
                }
            }
            if (!hits.isEmpty()) {
                out.append("Lines that mention names from the build errors:\n").append(hits).append('\n');
            }
        }

        List<Release> majorsFirst = new ArrayList<>();
        long previousMajor = Long.MIN_VALUE;
        List<Release> rest = new ArrayList<>();
        for (Release r : releases) {
            long major = Versions.major(r.version());
            if (major != previousMajor) {
                majorsFirst.add(r);
                previousMajor = major;
            } else {
                rest.add(r);
            }
        }
        rest.sort(Comparator.comparing(Release::version, Versions::compare).reversed());
        for (List<Release> group : List.of(majorsFirst, rest)) {
            for (Release r : group) {
                if (out.length() >= maxChars) {
                    break;
                }
                out.append("## ").append(r.name()).append('\n').append(r.body().strip()).append("\n\n");
            }
        }
        if (out.length() > maxChars) {
            return out.substring(0, maxChars) + "\n... (release notes cut short)\n";
        }
        return out.toString();
    }

    static Set<String> wordsFrom(List<String> messages) {
        Set<String> words = new LinkedHashSet<>();
        for (String message : messages) {
            Matcher m = WORD.matcher(message);
            while (m.find()) {
                String w = m.group().toLowerCase(Locale.ROOT);
                // Skip package parts like "google" in com.google.common, keep class and method names.
                if (!COMMON.contains(w) && !w.equals("google") && !w.equals("common") && !w.equals("example")) {
                    words.add(w);
                }
            }
        }
        return words;
    }
}
