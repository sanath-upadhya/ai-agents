package releasenotes;

import org.junit.jupiter.api.Test;
import releasenotes.github.TagPicker;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TagPickerTest {

    @Test
    void picksTheHighestVersionNotTheFirstListed() {
        assertEquals(Optional.of("v1.10.0"), TagPicker.lastRelease(List.of("v1.9.3", "v1.10.0", "v1.2.0")));
    }

    @Test
    void skipsPreReleases() {
        assertEquals(Optional.of("v1.9.0"), TagPicker.lastRelease(List.of("v2.0.0-rc1", "v1.9.0")));
    }

    @Test
    void readsPrefixedAndShortVersions() {
        assertEquals(Optional.of("release-2.1"), TagPicker.lastRelease(List.of("release-2.1", "release-2.0.5")));
    }

    @Test
    void fallsBackToTheFirstTagWhenNoneIsAVersion() {
        assertEquals(Optional.of("demo-day"), TagPicker.lastRelease(List.of("demo-day", "first")));
    }

    @Test
    void noTagsMeansNoRelease() {
        assertEquals(Optional.empty(), TagPicker.lastRelease(List.of()));
    }
}
