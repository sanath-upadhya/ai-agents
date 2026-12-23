package research.model;

import java.util.List;

/** A heading of the notes and its lines. */
public record NoteSection(String title, List<NoteBullet> bullets) {
}
