package research;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import research.search.SearchResult;
import research.search.SearchTool;
import research.search.SearchTools;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SearchToolsTest {

    private static Settings settings(Map<String, String> env) {
        return Settings.from(env);
    }

    @Test
    void searxngSendsTheQueryAndReadsResults() throws Exception {
        try (FakeServer s = new FakeServer(req -> FakeServer.Response.ok("""
                {"results":[{"url":"https://a.example","title":"A","content":"first"},
                            {"url":"","title":"no address"},
                            {"url":"https://b.example","title":"B","content":"second"},
                            {"url":"https://c.example","title":"C","content":"third"}]}"""))) {
            SearchTool tool = SearchTools.fromSettings(settings(Map.of("SEARCH_PROVIDER", "searxng", "SEARXNG_URL", s.url() + "/")));
            List<SearchResult> hits = tool.search("Acme Ledger news", 2);
            assertEquals(List.of(new SearchResult("A", "https://a.example", "first"),
                    new SearchResult("B", "https://b.example", "second")), hits);
            assertEquals("/search?format=json&q=Acme+Ledger+news", s.requests.get(0).pathAndQuery());
        }
    }

    @Test
    void braveSendsTheKeyInAHeaderAndStripsHighlighting() throws Exception {
        try (FakeServer s = new FakeServer(req -> FakeServer.Response.ok("""
                {"web":{"results":[{"url":"https://a.example","title":"<strong>Acme</strong> Ledger","description":"The <strong>Acme</strong> story"}]}}"""))) {
            SearchTool tool = SearchTools.fromSettings(settings(Map.of("SEARCH_PROVIDER", "brave",
                    "BRAVE_API_KEY", "test-key", "BRAVE_API_URL", s.url())));
            List<SearchResult> hits = tool.search("Acme", 5);
            assertEquals(new SearchResult("Acme Ledger", "https://a.example", "The Acme story"), hits.get(0));
            assertEquals("test-key", s.requests.get(0).header("X-Subscription-Token"));
            assertTrue(s.requests.get(0).pathAndQuery().startsWith("/res/v1/web/search?count=5&q=Acme"));
        }
    }

    @Test
    void ollamaWebSearchPostsTheQueryWithABearerKey() throws Exception {
        try (FakeServer s = new FakeServer(req -> FakeServer.Response.ok("""
                {"results":[{"title":"A","url":"https://a.example","content":"page text"}]}"""))) {
            SearchTool tool = SearchTools.fromSettings(settings(Map.of("SEARCH_PROVIDER", "ollama",
                    "OLLAMA_API_KEY", "k123", "OLLAMA_WEB_SEARCH_URL", s.url() + "/api/web_search")));
            assertEquals("https://a.example", tool.search("Acme", 3).get(0).url());
            FakeServer.Request r = s.requests.get(0);
            assertEquals("POST", r.method());
            assertEquals("Bearer k123", r.header("Authorization"));
            var body = new ObjectMapper().readTree(r.body());
            assertEquals("Acme", body.get("query").asText());
            assertEquals(3, body.get("max_results").asInt());
        }
    }

    @Test
    void keyedProvidersNeedTheirKeyAndUnknownProvidersAreRefused() {
        Map<String, String> env = new HashMap<>();
        env.put("SEARCH_PROVIDER", "brave");
        assertThrows(IllegalArgumentException.class, () -> SearchTools.fromSettings(settings(env)));
        env.put("SEARCH_PROVIDER", "ollama");
        assertThrows(IllegalArgumentException.class, () -> SearchTools.fromSettings(settings(env)));
        env.put("SEARCH_PROVIDER", "bing");
        assertThrows(IllegalArgumentException.class, () -> SearchTools.fromSettings(settings(env)));
    }

    @Test
    void settingsHaveSensibleDefaults() {
        Settings s = Settings.from(Map.of());
        assertEquals("qwen3.8:27b", s.model());
        assertEquals("searxng", s.searchProvider());
        assertEquals("http://localhost:8080", s.searxngUrl());
        assertEquals(1, s.parallel());
        assertEquals(6, s.maxQuestions());
        assertFalse(s.allowPrivateHosts());
        assertEquals(12, Settings.from(Map.of("RESEARCH_MAX_QUESTIONS", "40")).maxQuestions());
    }
}
