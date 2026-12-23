package research.model;

/**
 * A web page a fact came from.
 *
 * @param url         its address, as the search tool gave it
 * @param title       its title
 * @param fromSnippet true when the page couldn't be fetched and only the search snippet was read
 */
public record Source(String url, String title, boolean fromSnippet) {
}
