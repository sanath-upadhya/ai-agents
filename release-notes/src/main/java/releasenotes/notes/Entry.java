package releasenotes.notes;

import releasenotes.github.MergedPr;

/**
 * One line of the notes.
 *
 * @param pr        the PR it describes
 * @param group     the section it goes in
 * @param text      the plain-language line, without the PR link (the formatter adds that)
 * @param breaking  true if users have to change something when they upgrade
 * @param fromTitle true if the line is the PR's own title, because the model gave nothing usable
 */
public record Entry(MergedPr pr, Group group, String text, boolean breaking, boolean fromTitle) {

    /** The line made from the title alone, with the program's own group guess. */
    public static Entry fromTitle(MergedPr pr) {
        return new Entry(pr, GroupHint.guess(pr), GroupHint.plainTitle(pr), GroupHint.saysBreaking(pr), true);
    }
}
