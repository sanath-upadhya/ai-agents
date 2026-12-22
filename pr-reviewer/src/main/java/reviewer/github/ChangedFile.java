package reviewer.github;

/**
 * One file the pull request touches.
 *
 * @param patch the file's diff in unified format, or null when GitHub leaves it out
 *              (binary files, and very large diffs that GitHub won't show)
 */
public record ChangedFile(String filename, String status, int additions, int deletions, String patch) {

    /** Lines added plus lines removed: the size measure the reviewer uses everywhere. */
    public int changedLines() {
        return additions + deletions;
    }

    public boolean hasPatch() {
        return patch != null && !patch.isBlank();
    }
}
