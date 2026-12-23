package releasenotes.notes;

import java.util.List;

/**
 * The finished notes, before they're turned into Markdown.
 *
 * @param summary  one or two sentences on what the release is about ("" if there's none)
 * @param entries  one line per PR, oldest merge first
 * @param checks   things a person should look at before publishing; never part of the notes themselves
 * @param thinking the model's reasoning, one section per request ("" without a model or with thinking off)
 * @param model    the model that wrote the lines, or null with --no-model
 */
public record ReleaseNotes(String summary, List<Entry> entries, List<String> checks, String thinking, String model) {
}
