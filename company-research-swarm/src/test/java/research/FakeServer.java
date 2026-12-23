package research;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * A tiny web server for tests. It stands in for a search API, for web pages and for Ollama,
 * so the tests run without the internet and without a 20 GB model. It records every request
 * it gets, and answers on several threads, so tests can send it requests at the same time.
 */
public class FakeServer implements AutoCloseable {

    public record Request(String method, String pathAndQuery, String body, Map<String, List<String>> headers) {
        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    public record Response(int status, String body, String contentType, String location) {
        public static Response ok(String body) {
            return new Response(200, body, "application/json", null);
        }

        public static Response html(String body) {
            return new Response(200, body, "text/html; charset=utf-8", null);
        }

        public static Response redirect(String location) {
            return new Response(302, "", "text/plain", location);
        }

        public static Response status(int status, String body) {
            return new Response(status, body, "application/json", null);
        }
    }

    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    public final List<Request> requests = new CopyOnWriteArrayList<>();

    public FakeServer(Function<Request, Response> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> handle(exchange, handler));
        server.setExecutor(threads);
        server.start();
    }

    private void handle(HttpExchange exchange, Function<Request, Response> handler) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(), body,
                exchange.getRequestHeaders());
        requests.add(request);
        Response response;
        try {
            response = handler.apply(request);
        } catch (RuntimeException e) {
            response = Response.status(500, "{\"error\":\"fake server failed\"}");
        }
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", response.contentType());
        if (response.location() != null) {
            exchange.getResponseHeaders().add("Location", response.location());
        }
        exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
