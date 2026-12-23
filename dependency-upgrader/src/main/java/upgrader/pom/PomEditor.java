package upgrader.pom;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds where a library's version is written in a Maven project and changes it.
 *
 * It edits the text, not a parsed copy, so the rest of each pom.xml (comments, spacing,
 * the order of things) stays exactly as it was and the diff shows only the version.
 * It understands the two usual ways of writing a version:
 * <pre>
 *   &lt;version&gt;17.0&lt;/version&gt;                 written on the dependency itself
 *   &lt;version&gt;${guava.version}&lt;/version&gt;     a property, set in &lt;properties&gt;
 * </pre>
 * in &lt;dependencies&gt;, &lt;dependencyManagement&gt; and plugin dependencies, in every
 * pom.xml of a multi-module project. A version that comes from a parent POM or a BOM
 * outside the project can't be changed here, and it says so.
 */
public final class PomEditor {

    private static final Pattern DEPENDENCY = Pattern.compile("(?s)<dependency>(.*?)</dependency>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern PROPERTY_REF = Pattern.compile("\\$\\{([^}]+)}");

    private PomEditor() {
    }

    /** Every place the library's version is written, across all the project's pom.xml files. */
    public static List<VersionSpot> find(Path project, Coordinates lib) throws IOException {
        List<Path> poms = poms(project);
        List<VersionSpot> spots = new ArrayList<>();
        Set<String> properties = new LinkedHashSet<>();

        for (Path pom : poms) {
            String text = read(pom);
            String visible = blankComments(text);
            Matcher dep = DEPENDENCY.matcher(visible);
            while (dep.find()) {
                String body = dep.group(1);
                if (!lib.groupId().equals(tag(body, "groupId")) || !lib.artifactId().equals(tag(body, "artifactId"))) {
                    continue;
                }
                Matcher v = Pattern.compile("<version>\\s*([^<]*?)\\s*</version>").matcher(body);
                if (!v.find()) {
                    continue; // version managed somewhere else
                }
                String value = v.group(1);
                Matcher ref = PROPERTY_REF.matcher(value);
                if (ref.matches()) {
                    properties.add(ref.group(1));
                } else {
                    int start = dep.start(1) + v.start(1);
                    spots.add(new VersionSpot(project.relativize(pom), null, value, start, start + value.length()));
                }
            }
        }
        for (String property : properties) {
            boolean found = false;
            for (Path pom : poms) {
                String visible = blankComments(read(pom));
                Matcher props = Pattern.compile("(?s)<properties>(.*?)</properties>").matcher(visible);
                while (props.find()) {
                    Matcher p = Pattern.compile("<" + Pattern.quote(property) + ">\\s*([^<]*?)\\s*</"
                            + Pattern.quote(property) + ">").matcher(props.group(1));
                    if (p.find()) {
                        int start = props.start(1) + p.start(1);
                        spots.add(new VersionSpot(project.relativize(pom), property, p.group(1), start,
                                start + p.group(1).length()));
                        found = true;
                    }
                }
            }
            if (!found) {
                throw new IOException("The version of " + lib + " is the property ${" + property
                        + "}, but no pom.xml in this project sets it. It probably comes from a parent POM "
                        + "outside the project; change it there.");
            }
        }
        if (spots.isEmpty()) {
            throw new IOException("Couldn't find a version for " + lib + " in any pom.xml under " + project
                    + ". Check the groupId:artifactId, or whether the version comes from a parent POM or a BOM.");
        }
        return spots;
    }

    /** Writes {@code newVersion} into every spot. Spots in one file are changed back to front. */
    public static void setVersion(Path project, List<VersionSpot> spots, String newVersion) throws IOException {
        List<VersionSpot> ordered = new ArrayList<>(spots);
        ordered.sort((a, b) -> a.pom().equals(b.pom())
                ? Integer.compare(b.start(), a.start())
                : a.pom().compareTo(b.pom()));
        for (VersionSpot spot : ordered) {
            Path pom = project.resolve(spot.pom());
            String text = read(pom);
            Files.writeString(pom, text.substring(0, spot.start()) + newVersion + text.substring(spot.end()),
                    StandardCharsets.UTF_8);
        }
    }

    /** The versions written for the library now, one per spot (used to check the model didn't change them). */
    public static Set<String> currentVersions(Path project, Coordinates lib) throws IOException {
        Set<String> versions = new LinkedHashSet<>();
        for (VersionSpot spot : find(project, lib)) {
            versions.add(spot.version());
        }
        return versions;
    }

    static List<Path> poms(Path project) throws IOException {
        try (Stream<Path> files = Files.walk(project)) {
            return files.filter(p -> p.getFileName().toString().equals("pom.xml"))
                    .filter(p -> !project.relativize(p).toString().matches("(^|.*/)(target|\\.git|node_modules)/.*"))
                    .sorted()
                    .toList();
        }
    }

    private static String tag(String body, String name) {
        Matcher m = Pattern.compile("<" + name + ">\\s*([^<]*?)\\s*</" + name + ">").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    /** Replaces comments with spaces of the same length, so positions still line up with the file. */
    private static String blankComments(String text) {
        Matcher m = COMMENT.matcher(text);
        StringBuilder out = new StringBuilder(text);
        while (m.find()) {
            for (int i = m.start(); i < m.end(); i++) {
                if (out.charAt(i) != '\n') {
                    out.setCharAt(i, ' ');
                }
            }
        }
        return out.toString();
    }

    private static String read(Path pom) throws IOException {
        return Files.readString(pom, StandardCharsets.UTF_8);
    }
}
