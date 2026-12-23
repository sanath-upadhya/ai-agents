package research.search;

import research.Settings;

/** Picks the search tool that SEARCH_PROVIDER (or --provider) names. */
public final class SearchTools {

    private SearchTools() {
    }

    public static SearchTool fromSettings(Settings settings) {
        return switch (settings.searchProvider()) {
            case "searxng" -> new SearxngSearch(settings.searxngUrl());
            case "brave" -> new BraveSearch(settings.braveApiUrl(), settings.braveApiKey());
            case "ollama" -> new OllamaWebSearch(settings.ollamaSearchUrl(), settings.ollamaApiKey());
            default -> throw new IllegalArgumentException("Unknown SEARCH_PROVIDER '" + settings.searchProvider()
                    + "'. Use searxng, brave or ollama.");
        };
    }
}
