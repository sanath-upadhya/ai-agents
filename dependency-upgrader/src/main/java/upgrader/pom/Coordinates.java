package upgrader.pom;

/** A Maven library, written groupId:artifactId on the command line. */
public record Coordinates(String groupId, String artifactId) {

    public static Coordinates parse(String text) {
        String[] parts = text.strip().split(":");
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Give the library as groupId:artifactId, for example "
                    + "com.google.guava:guava (got \"" + text + "\")");
        }
        return new Coordinates(parts[0].strip(), parts[1].strip());
    }

    @Override
    public String toString() {
        return groupId + ":" + artifactId;
    }
}
