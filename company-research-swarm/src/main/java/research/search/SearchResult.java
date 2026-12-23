package research.search;

/**
 * One hit from a search tool.
 *
 * @param title   the page title the search tool reported
 * @param url     the page's address
 * @param snippet the few lines the search tool showed under the title (may be empty)
 */
public record SearchResult(String title, String url, String snippet) {
}
