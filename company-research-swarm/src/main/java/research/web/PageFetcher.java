package research.web;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches web pages for the search agents.
 *
 * Search results are written by strangers, so the fetcher is careful about what it opens:
 * <ul>
 *   <li>only http and https addresses;</li>
 *   <li>never your own computer or your home or office network (localhost, 192.168.x.x and
 *       the like), checked again on every redirect, so a page can't point the agent at a
 *       router or a service running on your Mac;</li>
 *   <li>only HTML or plain text, at most 2 MB, with a time limit.</li>
 * </ul>
 * Pages are kept in memory, so two agents that find the same page only fetch it once.
 */
public class PageFetcher {

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final Duration timeout;
    private final boolean allowPrivateHosts;
    private final Map<String, Page> cache = new ConcurrentHashMap<>();

    public PageFetcher(int timeoutSec, boolean allowPrivateHosts) {
        this.timeout = Duration.ofSeconds(timeoutSec);
        this.allowPrivateHosts = allowPrivateHosts;
    }

    /** The page at {@code url}, from memory if an agent already fetched it. */
    public Page fetch(String url) throws IOException, InterruptedException {
        Page cached = cache.get(url);
        if (cached != null) {
            return cached;
        }
        Page page = download(url);
        cache.put(url, page);
        return page;
    }

    private Page download(String url) throws IOException, InterruptedException {
        URI uri = parse(url);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            checkAllowed(uri);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(timeout)
                    .header("User-Agent", "company-research-swarm/0.1 (personal interview prep tool)")
                    .header("Accept", "text/html,text/plain;q=0.9")
                    .GET().build();
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse(null);
                response.body().close();
                if (location == null) {
                    throw new IOException("redirect with no address");
                }
                uri = uri.resolve(location);
                continue;
            }
            try (InputStream body = response.body()) {
                if (status != 200) {
                    throw new IOException("the site answered " + status);
                }
                String type = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
                boolean html = type.contains("html");
                if (!html && !type.startsWith("text/plain")) {
                    throw new IOException("not a web page (" + (type.isBlank() ? "unknown type" : type) + ")");
                }
                byte[] bytes = body.readNBytes(MAX_BYTES);
                String text = new String(bytes, charset(type));
                return html ? PageText.fromHtml(url, text) : PageText.fromPlainText(url, text);
            }
        }
        throw new IOException("too many redirects");
    }

    private static URI parse(String url) throws IOException {
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            throw new IOException("not a valid address");
        }
        return uri;
    }

    private void checkAllowed(URI uri) throws IOException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IOException("only http and https pages are fetched");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IOException("address has no host");
        }
        if (allowPrivateHosts) {
            return;
        }
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (isPrivate(address)) {
                throw new IOException("refused: " + host + " is on your own computer or a private network");
            }
        }
    }

    static boolean isPrivate(InetAddress a) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                || a.isAnyLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet6Address) {
            return (b[0] & 0xfe) == 0xfc; // fc00::/7, private IPv6
        }
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        return first == 0 || (first == 100 && second >= 64 && second <= 127); // 0.0.0.0/8, carrier-grade NAT
    }

    private static Charset charset(String contentType) {
        int i = contentType.indexOf("charset=");
        if (i >= 0) {
            String name = contentType.substring(i + 8).replaceAll("[\";].*$", "").strip();
            try {
                return Charset.forName(name);
            } catch (RuntimeException ignored) {
                // fall through to UTF-8
            }
        }
        return StandardCharsets.UTF_8;
    }
}
