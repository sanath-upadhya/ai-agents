package research;

import org.junit.jupiter.api.Test;
import research.web.Page;
import research.web.PageText;

import static org.junit.jupiter.api.Assertions.*;

class PageTextTest {

    static final String HTML = """
            <html><head><title>About Acme Ledger</title><script>var tracking = "do not keep this script text at all";</script></head>
            <body>
              <nav><a href="/">Home</a> <a href="/products">Products and pricing for every team size</a></nav>
              <main>
                <h1>About us</h1>
                <p>Acme Ledger builds accounting software for small restaurants across Europe.</p>
                <div><p>Our engineering team writes most services in Java and runs them on Kubernetes.</p></div>
                <ul><li>We were founded in 2015 by two former chefs in Lisbon.</li><li>Short item</li></ul>
                <p>Acme Ledger builds accounting software for small restaurants across Europe.</p>
              </main>
              <footer>Copyright Acme Ledger, all rights reserved, privacy policy and terms</footer>
            </body></html>
            """;

    @Test
    void keepsRealParagraphsAndDropsMenusScriptsAndFooters() {
        Page page = PageText.fromHtml("https://acme.example/about", HTML);
        assertEquals("About Acme Ledger", page.title());
        assertEquals(3, page.paragraphs().size(), page.paragraphs().toString());
        assertTrue(page.fullText().contains("founded in 2015 by two former chefs"));
        assertFalse(page.fullText().contains("tracking"));
        assertFalse(page.fullText().contains("pricing for every team"));
        assertFalse(page.fullText().contains("Copyright"));
        assertFalse(page.fullText().contains("Short item"));
    }

    @Test
    void picksTheParagraphsThatMatchTheQuestionAndKeepsPageOrder() {
        Page page = PageText.fromHtml("https://acme.example/about", HTML);
        String text = PageText.relevant(page, "What technology does the engineering team use?", "Acme Ledger", 90);
        assertTrue(text.contains("Java"), text);
        assertFalse(text.contains("chefs"), text);

        String all = PageText.relevant(page, "anything", "Acme Ledger", 10_000);
        assertTrue(all.indexOf("restaurants") < all.indexOf("Kubernetes"));
        assertTrue(all.indexOf("Kubernetes") < all.indexOf("chefs"));
    }
}
