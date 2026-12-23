package qa.search;

import qa.index.Chunk;

/**
 * One search result.
 *
 * @param chunk     the piece of code
 * @param score     the combined score (higher is better); only useful for ordering
 * @param byKeyword found by keyword search
 * @param byMeaning found by meaning (vector) search
 */
public record Hit(Chunk chunk, double score, boolean byKeyword, boolean byMeaning) {

    public String foundBy() {
        return byKeyword && byMeaning ? "keywords + meaning" : byKeyword ? "keywords" : "meaning";
    }
}
