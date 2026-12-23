package qa.search;

import qa.index.CodeIndex;
import qa.llm.Embedder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Finds the pieces of code that best match a question, two ways at once:
 * <ul>
 *   <li><b>Keywords</b> (BM25): exact names win. Best for "where is {@code retryPolicy} set?".</li>
 *   <li><b>Meaning</b> (vectors): the question and every piece are turned into vectors by the
 *       embedding model, and pieces whose vectors point the same way are close in meaning.
 *       Best for "where do we stop a user logging in twice?", where no name matches.</li>
 * </ul>
 * The two ranked lists are combined with reciprocal rank fusion: each piece scores
 * 1/(60 + its rank) in each list, added up. It needs no tuning of how the two kinds of score
 * compare, and a piece both searches like rises to the top.
 */
public final class HybridSearch {

    private static final int RRF_K = 60;
    private static final int CANDIDATES = 50;

    private final CodeIndex index;
    private final Bm25 bm25;
    private final Embedder embedder; // null: keywords only
    private final String queryPrefix;
    private final Consumer<String> warnings;
    private final double[] norms;
    private boolean warnedEmbedFailure;

    public HybridSearch(CodeIndex index, Embedder embedder, String queryPrefix, Consumer<String> warnings) {
        this.index = index;
        this.bm25 = new Bm25(index.chunks());
        this.embedder = index.hasVectors() ? embedder : null;
        this.queryPrefix = queryPrefix;
        this.warnings = warnings;
        this.norms = new double[index.chunks().size()];
        if (index.hasVectors()) {
            for (int i = 0; i < norms.length; i++) {
                norms[i] = norm(index.vectors().get(i));
            }
        }
    }

    public List<Hit> search(String query, int limit) throws InterruptedException {
        List<Integer> keyword = bm25.search(query, CANDIDATES);
        List<Integer> meaning = meaningSearch(query);

        Map<Integer, Double> fused = new HashMap<>();
        for (int r = 0; r < keyword.size(); r++) {
            fused.merge(keyword.get(r), 1.0 / (RRF_K + r + 1), Double::sum);
        }
        for (int r = 0; r < meaning.size(); r++) {
            fused.merge(meaning.get(r), 1.0 / (RRF_K + r + 1), Double::sum);
        }
        List<Integer> order = new ArrayList<>(fused.keySet());
        order.sort(Comparator.comparingDouble((Integer i) -> -fused.get(i)).thenComparingInt(i -> i));

        List<Hit> hits = new ArrayList<>();
        for (int i : order.subList(0, Math.min(limit, order.size()))) {
            hits.add(new Hit(index.chunks().get(i), fused.get(i), keyword.contains(i), meaning.contains(i)));
        }
        return hits;
    }

    private List<Integer> meaningSearch(String query) throws InterruptedException {
        if (embedder == null) {
            return List.of();
        }
        float[] q;
        try {
            q = embedder.embed(List.of(queryPrefix + query)).get(0);
        } catch (IOException e) {
            if (!warnedEmbedFailure) {
                warnings.accept("  Meaning search is off for now (" + e.getMessage() + "); using keywords only.");
                warnedEmbedFailure = true;
            }
            return List.of();
        }
        double qNorm = norm(q);
        double[] scores = new double[norms.length];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < norms.length; i++) {
            float[] v = index.vectors().get(i);
            if (v.length != q.length || norms[i] == 0 || qNorm == 0) {
                continue;
            }
            double dot = 0;
            for (int d = 0; d < q.length; d++) {
                dot += q[d] * v[d];
            }
            scores[i] = dot / (qNorm * norms[i]);
            order.add(i);
        }
        order.sort(Comparator.comparingDouble((Integer i) -> -scores[i]).thenComparingInt(i -> i));
        return order.size() > CANDIDATES ? order.subList(0, CANDIDATES) : order;
    }

    private static double norm(float[] v) {
        double s = 0;
        for (float f : v) {
            s += f * f;
        }
        return Math.sqrt(s);
    }
}
