package upgrader;

import org.junit.jupiter.api.Test;
import upgrader.notes.ReleaseNotes;
import upgrader.notes.ReleaseNotesFetcher;
import upgrader.notes.Versions;
import upgrader.pom.Coordinates;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReleaseNotesTest {

    @Test
    void comparesVersionsTheWayPeopleMeanThem() {
        assertTrue(Versions.compare("2.10", "2.9") > 0);
        assertTrue(Versions.compare("3.0-rc1", "3.0") < 0);
        assertTrue(Versions.compare("3.0-beta", "3.0-rc1") < 0);
        assertEquals(0, Versions.compare("33.4.0-jre", "33.4"));
        assertEquals(0, Versions.compare("5.2.0.Final", "5.2"));
        assertTrue(Versions.compare("33.8.0-jre", "17.0") > 0);
        assertEquals("33.4.0", Versions.fromTag("v33.4.0"));
        assertEquals("2.1", Versions.fromTag("guava-2.1"));
        assertNull(Versions.fromTag("latest"));
        assertEquals(33, Versions.major("33.4.0-jre"));
    }

    @Test
    void putsLinesAboutTheErrorsFirstThenMajorVersions() {
        ReleaseNotes notes = new ReleaseNotes("test", List.of(
                new ReleaseNotes.Release("v20.0", "20.0", "Lots of things.\nRemoved Objects.toStringHelper; use MoreObjects.toStringHelper."),
                new ReleaseNotes.Release("v20.1", "20.1", "Small fixes."),
                new ReleaseNotes.Release("v21.0", "21.0", "Removed Objects.firstNonNull; use MoreObjects.firstNonNull.")), null);

        String text = notes.forPrompt(List.of("cannot find symbol | symbol:   method firstNonNull(java.lang.String,java.lang.String)"), 10000);
        assertTrue(text.startsWith("Lines that mention names from the build errors:\n- [v21.0] Removed Objects.firstNonNull"), text);
        assertTrue(text.indexOf("## v21.0") < text.indexOf("## v20.1"), "major versions come before minor ones");

        String tiny = notes.forPrompt(List.of("firstNonNull"), 120);
        assertTrue(tiny.contains("MoreObjects.firstNonNull"), "the matching line survives a small budget");
        assertTrue(tiny.endsWith("cut short)\n"), tiny);
    }

    @Test
    void findsGitHubReleasesThroughTheParentPom() throws Exception {
        try (FakeServer maven = new FakeServer(req -> switch (req.pathAndQuery()) {
            case "/com/google/guava/guava/33.8.0-jre/guava-33.8.0-jre.pom" -> FakeServer.Response.ok("""
                    <project><parent><groupId>com.google.guava</groupId><artifactId>guava-parent</artifactId>
                    <version>33.8.0-jre</version></parent><artifactId>guava</artifactId></project>""");
            case "/com/google/guava/guava-parent/33.8.0-jre/guava-parent-33.8.0-jre.pom" -> FakeServer.Response.ok("""
                    <project><scm><url>https://github.com/google/guava</url></scm></project>""");
            case "/com/google/guava/guava/maven-metadata.xml" -> FakeServer.Response.ok(
                    "<metadata><versioning><latest>34.0-rc1</latest><release>33.8.0-jre</release></versioning></metadata>");
            default -> new FakeServer.Response(404, "not found");
        });
             FakeServer github = new FakeServer(req -> FakeServer.Response.ok("""
                     [{"tag_name":"v16.0","name":"16.0","body":"too old"},
                      {"tag_name":"v21.0","name":"21.0","body":"Removed firstNonNull."},
                      {"tag_name":"v20.0","name":"","body":"Removed toStringHelper."},
                      {"tag_name":"v34.0","name":"34.0","body":"too new"},
                      {"tag_name":"v33.8.0","name":"33.8.0","body":"draft","draft":true}]"""))) {

            Settings settings = Settings.from(Map.of("MAVEN_REPO_URL", maven.url(), "GITHUB_API_URL", github.url(),
                    "GITHUB_TOKEN", "secret"));
            ReleaseNotesFetcher fetcher = new ReleaseNotesFetcher(settings);
            Coordinates guava = new Coordinates("com.google.guava", "guava");

            ReleaseNotes notes = fetcher.find(guava, "17.0", "33.8.0-jre");
            assertEquals("GitHub releases of github.com/google/guava", notes.source());
            assertEquals(List.of("v20.0", "21.0"), notes.releases().stream().map(ReleaseNotes.Release::name).toList(),
                    "only releases after 17.0 and up to 33.8.0, oldest first, no drafts");
            assertEquals("/repos/google/guava/releases?per_page=100", github.requests.get(0).pathAndQuery());

            assertEquals("33.8.0-jre", fetcher.latestRelease(guava), "the release, not a pre-release");
        }
    }

    @Test
    void carriesOnWithoutNotesWhenThereAreNone() throws Exception {
        try (FakeServer maven = new FakeServer(req -> new FakeServer.Response(404, "nope"))) {
            ReleaseNotes notes = new ReleaseNotesFetcher(Settings.from(Map.of("MAVEN_REPO_URL", maven.url())))
                    .find(new Coordinates("a", "b"), "1", "2");
            assertTrue(notes.isEmpty());
            assertTrue(notes.problem().contains("HTTP 404"), notes.problem());
            assertEquals("", notes.forPrompt(List.of("x"), 1000));
        }
    }
}
