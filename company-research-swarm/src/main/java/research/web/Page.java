package research.web;

import java.util.List;

/**
 * A web page, read and turned into plain paragraphs.
 *
 * @param url         the address the search tool gave (what the notes cite)
 * @param title       the page's title
 * @param paragraphs  its readable text, one paragraph per entry, menus and scripts removed
 * @param fromSnippet true when the page couldn't be fetched and only the search tool's snippet is known
 */
public record Page(String url, String title, List<String> paragraphs, boolean fromSnippet) {

    public String fullText() {
        return String.join("\n\n", paragraphs);
    }
}
