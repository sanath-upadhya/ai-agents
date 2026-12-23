package research.search;

import java.io.IOException;
import java.util.List;

/**
 * Anything that can search the web. The search agents only know this interface, so the
 * search engine is a setting: SearXNG on your own Mac (no key), Brave's API, or Ollama's
 * web search. The tests plug in a fake.
 */
public interface SearchTool {

    /** A short name for the research log, such as "searxng". */
    String name();

    /** Returns up to {@code maxResults} hits for {@code query}, best first. */
    List<SearchResult> search(String query, int maxResults) throws IOException, InterruptedException;
}
