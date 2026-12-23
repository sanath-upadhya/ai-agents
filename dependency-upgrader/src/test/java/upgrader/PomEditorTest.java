package upgrader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import upgrader.pom.Coordinates;
import upgrader.pom.PomEditor;
import upgrader.pom.VersionSpot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PomEditorTest {

    @TempDir
    Path project;

    static final Coordinates GUAVA = new Coordinates("com.google.guava", "guava");

    private void pom(String path, String text) throws IOException {
        Files.createDirectories(project.resolve(path).getParent());
        Files.writeString(project.resolve(path), text);
    }

    @Test
    void changesAVersionWrittenOnTheDependencyAndNothingElse() throws IOException {
        String before = """
                <project>
                  <!-- <dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId><version>1.0</version></dependency> -->
                  <dependencies>
                    <dependency>
                      <groupId>com.google.guava</groupId>
                      <artifactId>guava</artifactId>
                      <version>17.0</version>
                    </dependency>
                    <dependency>
                      <groupId>other</groupId>
                      <artifactId>guava</artifactId>
                      <version>17.0</version>
                    </dependency>
                  </dependencies>
                </project>
                """;
        pom("pom.xml", before);

        List<VersionSpot> spots = PomEditor.find(project, GUAVA);
        assertEquals(1, spots.size(), "the commented-out dependency and the other group are ignored");
        assertEquals("17.0", spots.get(0).version());
        assertNull(spots.get(0).property());

        PomEditor.setVersion(project, spots, "33.8.0-jre");
        String after = Files.readString(project.resolve("pom.xml"));
        assertEquals(before.replaceFirst("(?s)(<artifactId>guava</artifactId>\\s*)<version>17.0", "$1<version>33.8.0-jre"),
                after, "only that one version changes; comments and spacing stay");
        assertTrue(after.contains("<version>1.0</version>"), "the comment is untouched");
        assertEquals(Set.of("33.8.0-jre"), PomEditor.currentVersions(project, GUAVA));
    }

    @Test
    void followsAPropertyEvenInAnotherModulesPom() throws IOException {
        pom("pom.xml", """
                <project>
                  <properties>
                    <guava.version>17.0</guava.version>
                  </properties>
                  <dependencyManagement><dependencies>
                    <dependency>
                      <groupId>com.google.guava</groupId><artifactId>guava</artifactId><version>${guava.version}</version>
                    </dependency>
                  </dependencies></dependencyManagement>
                </project>
                """);
        pom("service/pom.xml", """
                <project><dependencies>
                  <dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId></dependency>
                </dependencies></project>
                """);
        pom("service/target/pom.xml", "<project><properties><guava.version>1</guava.version></properties></project>");

        List<VersionSpot> spots = PomEditor.find(project, GUAVA);
        assertEquals(1, spots.size());
        assertEquals("guava.version", spots.get(0).property());
        assertEquals(Path.of("pom.xml"), spots.get(0).pom());

        PomEditor.setVersion(project, spots, "33.8.0-jre");
        assertTrue(Files.readString(project.resolve("pom.xml")).contains("<guava.version>33.8.0-jre</guava.version>"));
    }

    @Test
    void saysSoWhenTheVersionComesFromOutsideTheProject() throws IOException {
        pom("pom.xml", """
                <project><dependencies>
                  <dependency><groupId>com.google.guava</groupId><artifactId>guava</artifactId>
                    <version>${guava.version}</version></dependency>
                </dependencies></project>
                """);
        IOException e = assertThrows(IOException.class, () -> PomEditor.find(project, GUAVA));
        assertTrue(e.getMessage().contains("parent POM"), e.getMessage());
    }

    @Test
    void saysSoWhenTheLibraryIsntThere() throws IOException {
        pom("pom.xml", "<project><dependencies></dependencies></project>");
        IOException e = assertThrows(IOException.class, () -> PomEditor.find(project, GUAVA));
        assertTrue(e.getMessage().contains("Couldn't find"), e.getMessage());
    }

    @Test
    void parsesCoordinates() {
        assertEquals(GUAVA, Coordinates.parse(" com.google.guava:guava "));
        assertThrows(IllegalArgumentException.class, () -> Coordinates.parse("guava"));
    }
}
