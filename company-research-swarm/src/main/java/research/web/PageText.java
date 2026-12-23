package research.web;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Turns HTML into paragraphs, and picks the paragraphs that matter for a question.
 *
 * A company page is mostly menus, cookie banners and footers. Sending all of it to a local
 * model wastes its small context and buries the facts, so we keep only blocks of real text
 * and then pick the ones that share the most words with the question.
 */
public final class PageText {

    private static final String BLOCKS = "p, li, h1, h2, h3, h4, h5, h6, blockquote, dd, dt, td, th, figcaption, pre, div, section, article, tr";
    private static final Set<String> STOP_WORDS = Set.of(
            "what", "which", "when", "where", "does", "about", "with", "from", "that", "this", "their", "they",
            "have", "will", "would", "into", "there", "these", "those", "your", "company", "companies", "were",
            "been", "being", "also", "than", "then", "them", "over", "most", "more", "much", "many", "some");

    private PageText() {
    }

    /** Readable paragraphs of an HTML page, and its title. */
    public static Page fromHtml(String url, String html) {
        Document doc = Jsoup.parse(html, url);
        String title = doc.title();
        doc.select("script, style, noscript, nav, footer, header, aside, form, svg, iframe, button, select, template").remove();
        Element root = doc.selectFirst("article");
        if (root == null) {
            root = doc.selectFirst("main");
        }
        if (root == null) {
            root = doc.body();
        }
        if (root == null) {
            return new Page(url, title, List.of(), false);
        }
        for (Element br : root.select("br")) {
            br.replaceWith(new TextNode("\n"));
        }
        for (Element block : root.select(BLOCKS)) {
            block.prependChild(new TextNode("\n"));
            block.appendChild(new TextNode("\n"));
        }
        if (title.isBlank()) {
            Element h1 = root.selectFirst("h1");
            title = h1 == null ? url : h1.text();
        }
        return new Page(url, title.strip(), paragraphs(root.wholeText()), false);
    }

    /** Paragraphs of a plain-text page. */
    public static Page fromPlainText(String url, String text) {
        return new Page(url, url, paragraphs(text), false);
    }

    /**
     * Splits text into lines, tidies spaces and keeps lines with at least five words:
     * short lines are almost always menu items, buttons or labels.
     */
    static List<String> paragraphs(String text) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String line : text.split("\\n")) {
            String clean = line.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            if (clean.split(" ").length >= 5 && seen.add(clean)) {
                out.add(clean.length() > 1500 ? clean.substring(0, 1500) + " ..." : clean);
            }
        }
        return out;
    }

    /**
     * The paragraphs most related to the question, up to {@code budgetChars}, kept in the
     * page's own order so they still read naturally. A paragraph scores two points for each
     * distinct question word it contains and one for each word of the company's name (which
     * most paragraphs on its own site contain, so it only breaks ties). If nothing matches,
     * the start of the page is used.
     */
    public static String relevant(Page page, String question, String company, int budgetChars) {
        List<String> paras = page.paragraphs();
        if (paras.isEmpty()) {
            return "";
        }
        Set<String> companyWords = keywords(company);
        Set<String> questionWords = keywords(question);
        questionWords.removeAll(companyWords);
        int[] scores = paras.stream().mapToInt(p -> 2 * score(p, questionWords) + score(p, companyWords)).toArray();
        List<Integer> order = IntStream.range(0, paras.size()).boxed()
                .sorted(Comparator.<Integer>comparingInt(i -> -scores[i]).thenComparingInt(i -> i))
                .toList();
        Set<Integer> picked = new HashSet<>();
        int used = 0;
        for (int i : order) {
            int len = paras.get(i).length() + 2;
            if (used + len > budgetChars && !picked.isEmpty()) {
                continue;
            }
            picked.add(i);
            used += len;
            if (used >= budgetChars) {
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < paras.size(); i++) {
            if (picked.contains(i)) {
                if (!sb.isEmpty()) {
                    sb.append("\n\n");
                }
                sb.append(paras.get(i));
            }
        }
        String text = sb.toString();
        return text.length() > budgetChars ? text.substring(0, budgetChars) : text;
    }

    static Set<String> keywords(String text) {
        Set<String> out = new HashSet<>();
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 4 && !STOP_WORDS.contains(w)) {
                out.add(w);
            }
        }
        return out;
    }

    private static int score(String paragraph, Set<String> words) {
        Set<String> present = keywords(paragraph);
        int s = 0;
        for (String w : words) {
            if (present.contains(w)) {
                s++;
            }
        }
        return s;
    }
}
