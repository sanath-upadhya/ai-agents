package research.agents;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks that keep the notes tied to their sources. They are plain code, not a model,
 * so a model can't talk its way past them.
 */
public final class Grounding {

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,.]*\\d|\\d");

    private Grounding() {
    }

    /**
     * Text made comparable: lower case, curly quotes and dashes made plain, spaces collapsed,
     * and punctuation at the ends trimmed. "The  “Ledger” API—" becomes "the "ledger" api-".
     */
    public static String normalize(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[\u2018\u2019\u201b\u2032]", "'")
                .replaceAll("[\u201c\u201d\u201f\u2033]", "\"")
                .replaceAll("[\u2010-\u2015\u2212]", "-")
                .replaceAll("\u2026", "...")
                .replaceAll("\\s+", " ")
                .strip();
        return t.replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "");
    }

    /** True when {@code quote} appears in {@code pageText}, ignoring case, spacing and quote styles. */
    public static boolean quoteFound(String quote, String pageText) {
        String q = normalize(quote);
        return !q.isEmpty() && normalize(pageText).contains(q);
    }

    public static int words(String s) {
        String t = s.strip();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    /**
     * The numbers in a sentence with two or more digits ("2019", "$1.2", "8,000"), commas
     * removed. Single digits are left out: "three" in a fact and "3" in a note mean the same,
     * and checking them would throw away good lines.
     */
    public static Set<String> numbers(String s) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = NUMBER.matcher(s);
        while (m.find()) {
            String n = m.group().replace(",", "").replaceAll("\\.$", "");
            if (n.replace(".", "").length() >= 2) {
                out.add(n);
            }
        }
        return out;
    }

    /** The first number of two or more digits in {@code sentence} that {@code evidence} doesn't contain, or null. */
    public static String firstMissingNumber(String sentence, String evidence) {
        Set<String> have = numbers(evidence);
        for (String n : numbers(sentence)) {
            if (!have.contains(n)) {
                return n;
            }
        }
        return null;
    }
}
