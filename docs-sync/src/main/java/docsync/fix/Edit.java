package docsync.fix;

/**
 * One change the model asked for: replace this exact text in the doc block with that text.
 *
 * Find-and-replace rather than line numbers or a whole new block: the model copies the words
 * it wants to change, the program checks they're really there exactly once, and everything
 * else in the block stays byte for byte as it was.
 */
public record Edit(String find, String replace) {

    public Edit {
        find = find == null ? "" : find;
        replace = replace == null ? "" : replace;
    }
}
