package releasenotes.github;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks "the last release" from a repo's tags.
 *
 * GitHub doesn't promise to list tags newest first, so the agent reads the version numbers
 * instead: v1.10.0 comes after v1.9.3. Pre-releases like v2.0.0-rc1 are skipped, so notes for
 * 2.0.0 cover everything since the last full release. If no tag looks like a version, the
 * first tag GitHub lists is used. Pass --since to choose the tag yourself.
 */
public final class TagPicker {

    private static final Pattern VERSION = Pattern.compile("^(?:[A-Za-z][\\w.-]*?[-_/])?v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(-[0-9A-Za-z.-]+)?$");

    private TagPicker() {
    }

    record Version(String tag, int major, int minor, int patch) {
    }

    public static Optional<String> lastRelease(List<String> tags) {
        Optional<String> newest = tags.stream()
                .map(TagPicker::parse)
                .flatMap(Optional::stream)
                .max(Comparator.comparingInt(Version::major)
                        .thenComparingInt(Version::minor)
                        .thenComparingInt(Version::patch))
                .map(Version::tag);
        return newest.isPresent() ? newest : tags.stream().findFirst();
    }

    /** A full-release version, or empty for anything else (including pre-releases). */
    static Optional<Version> parse(String tag) {
        Matcher m = VERSION.matcher(tag);
        if (!m.matches() || m.group(4) != null) {
            return Optional.empty();
        }
        return Optional.of(new Version(tag, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                m.group(3) == null ? 0 : Integer.parseInt(m.group(3))));
    }
}
