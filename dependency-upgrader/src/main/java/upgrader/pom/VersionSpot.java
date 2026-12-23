package upgrader.pom;

import java.nio.file.Path;

/**
 * One place in one pom.xml where the library's version is written.
 *
 * @param pom          the pom.xml, relative to the project folder
 * @param property     the property name when the version is written as ${name}, else null
 * @param version      the version written there now
 * @param start        where the version text starts in the file
 * @param end          where it ends
 */
public record VersionSpot(Path pom, String property, String version, int start, int end) {

    public String describe() {
        return property == null
                ? pom + ": <version> of the dependency"
                : pom + ": property <" + property + ">";
    }
}
