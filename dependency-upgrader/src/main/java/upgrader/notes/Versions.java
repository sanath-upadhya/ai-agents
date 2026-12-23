package upgrader.notes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares version numbers the way people mean them: 2.10 is newer than 2.9, and 3.0-rc1
 * comes before 3.0. Flavour suffixes like Guava's "-jre" or "-android", or ".Final" and
 * ".RELEASE", don't change the order. It's a simpler cousin of Maven's own rules, enough to
 * pick which release notes fall between two versions.
 */
public final class Versions {

    private static final Pattern FIRST_DIGIT = Pattern.compile("\\d");
    private static final List<String> PRE_RELEASE = List.of("snapshot", "alpha", "a", "beta", "b", "milestone", "m", "rc", "cr");
    private static final List<String> SAME_AS_RELEASE = List.of("jre", "android", "final", "release", "ga", "jdk8", "jdk11");

    private Versions() {
    }

    public static int compare(String a, String b) {
        List<Object> x = parts(a);
        List<Object> y = parts(b);
        int n = Math.max(x.size(), y.size());
        for (int i = 0; i < n; i++) {
            Object p = i < x.size() ? x.get(i) : 0L;
            Object q = i < y.size() ? y.get(i) : 0L;
            int c = comparePart(p, q);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    /** The version inside a git tag like "v33.4.0", "guava-33.0" or "release/2.1", or null if none. */
    public static String fromTag(String tag) {
        Matcher m = FIRST_DIGIT.matcher(tag);
        return m.find() ? tag.substring(m.start()) : null;
    }

    /** The first number, e.g. 33 for "33.4.0-jre", or -1. */
    public static long major(String version) {
        List<Object> p = parts(version);
        return !p.isEmpty() && p.get(0) instanceof Long l ? l : -1;
    }

    /**
     * Splits into numbers and words. Pre-release words become negative ranks so they sort
     * below the release; flavour words are dropped.
     */
    private static List<Object> parts(String version) {
        List<Object> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\d+|[A-Za-z]+").matcher(version);
        while (m.find()) {
            String token = m.group().toLowerCase(Locale.ROOT);
            if (Character.isDigit(token.charAt(0))) {
                out.add(Long.parseLong(token.length() > 18 ? token.substring(0, 18) : token));
            } else if (SAME_AS_RELEASE.contains(token)) {
                // ignore
            } else {
                int rank = PRE_RELEASE.indexOf(token);
                out.add(rank >= 0 ? (long) (rank - PRE_RELEASE.size()) : token);
            }
        }
        // Trailing zeros don't matter: 2.0 == 2.0.0
        while (!out.isEmpty() && out.get(out.size() - 1) instanceof Long l && l == 0) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    private static int comparePart(Object p, Object q) {
        if (p instanceof Long a && q instanceof Long b) {
            return Long.compare(a, b);
        }
        if (p instanceof String a && q instanceof String b) {
            return a.compareTo(b);
        }
        // A number against an unknown word (like "sp"): the word counts as newer.
        return p instanceof Long ? -1 : 1;
    }
}
