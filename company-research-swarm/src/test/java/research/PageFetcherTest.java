package research;

import org.junit.jupiter.api.Test;
import research.web.Page;
import research.web.PageFetcher;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class PageFetcherTest {

    @Test
    void fetchesFollowsRedirectsAndRemembersPages() throws Exception {
        try (FakeServer site = new FakeServer(req -> switch (req.pathAndQuery()) {
            case "/old" -> FakeServer.Response.redirect("/new");
            case "/new" -> FakeServer.Response.html("<title>New page</title><p>Acme Ledger moved this page to a new address.</p>");
            case "/data.json" -> FakeServer.Response.ok("{\"a\":1}");
            default -> FakeServer.Response.status(404, "");
        })) {
            PageFetcher fetcher = new PageFetcher(5, true);
            Page page = fetcher.fetch(site.url() + "/old");
            assertEquals("New page", page.title());
            assertEquals(site.url() + "/old", page.url(), "the cited address is the one the search tool gave");
            assertTrue(page.fullText().contains("moved this page"));

            int before = site.requests.size();
            fetcher.fetch(site.url() + "/old");
            assertEquals(before, site.requests.size(), "second fetch comes from memory");

            IOException notHtml = assertThrows(IOException.class, () -> fetcher.fetch(site.url() + "/data.json"));
            assertTrue(notHtml.getMessage().contains("not a web page"));
            assertThrows(IOException.class, () -> fetcher.fetch(site.url() + "/missing"));
        }
    }

    @Test
    void refusesYourOwnComputerPrivateNetworksAndOtherSchemes() throws Exception {
        try (FakeServer site = new FakeServer(req -> FakeServer.Response.html("<p>Secret admin page on the local network.</p>"))) {
            PageFetcher fetcher = new PageFetcher(5, false);
            IOException e = assertThrows(IOException.class, () -> fetcher.fetch(site.url() + "/"));
            assertTrue(e.getMessage().contains("private network"));
            assertTrue(site.requests.isEmpty(), "nothing was requested");
            assertThrows(IOException.class, () -> fetcher.fetch("http://192.168.1.1/"));
            assertThrows(IOException.class, () -> fetcher.fetch("file:///etc/passwd"));
        }
    }
}
