package qa.search;

import qa.index.Chunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Keyword search with BM25, the scoring that most search engines start from. A piece scores
 * higher when it contains the question's words often, when those words are rare across the
 * repo (so "asura" counts for more than "get"), and when the piece is short.
 *
 * The file path and symbol name are indexed with the code (counted twice), so "where is the
 * GitHub client" finds {@code github/GitHubClient.java} even if the body never says "client".
 */
public final class Bm25 {

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private final List<Map<String, Integer>> termCounts = new ArrayList<>();
    private final int[] lengths;
    private final Map<String, Integer> docFreq = new HashMap<>();
    private final double avgLength;

    public Bm25(List<Chunk> chunks) {
        lengths = new int[chunks.size()];
        long total = 0;
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            // The path and symbol count twice: a name in the path is strong evidence of what the code is about.
            String names = c.path() + " " + c.symbol();
            List<String> tokens = Tokens.of(names + " " + names + " " + c.text());
            Map<String, Integer> counts = new HashMap<>();
            for (String t : tokens) {
                counts.merge(t, 1, Integer::sum);
            }
            for (String t : counts.keySet()) {
                docFreq.merge(t, 1, Integer::sum);
            }
            termCounts.add(counts);
            lengths[i] = tokens.size();
            total += tokens.size();
        }
        avgLength = chunks.isEmpty() ? 1 : Math.max(1, (double) total / chunks.size());
    }

    /** Positions of the best pieces, best first; pieces with no matching word are left out. */
    public List<Integer> search(String query, int limit) {
        List<String> words = new ArrayList<>(new HashSet<>(Tokens.of(query)));
        double[] scores = new double[lengths.length];
        int n = lengths.length;
        for (String w : words) {
            Integer df = docFreq.get(w);
            if (df == null) {
                continue;
            }
            double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
            for (int i = 0; i < n; i++) {
                Integer tf = termCounts.get(i).get(w);
                if (tf != null) {
                    scores[i] += idf * (tf * (K1 + 1)) / (tf + K1 * (1 - B + B * lengths[i] / avgLength));
                }
            }
        }
        List<Integer> ranked = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (scores[i] > 0) {
                ranked.add(i);
            }
        }
        ranked.sort(Comparator.comparingDouble((Integer i) -> -scores[i]).thenComparingInt(i -> i));
        return ranked.size() > limit ? ranked.subList(0, limit) : ranked;
    }
}
