package mongomcp;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mongomcp.guard.QueryGuard;
import mongomcp.mongo.ReadOnlyMongo;
import mongomcp.tools.MongoTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Starts the MCP server. The AI app launches this as a child process and talks to it over
 * stdin/stdout (the "stdio" transport), so nothing is exposed on the network.
 *
 * stdout carries MCP messages only. Every log line goes to stderr.
 */
public final class MongoMcpServer {

    private static final Logger LOG = LoggerFactory.getLogger(MongoMcpServer.class);
    public static final String VERSION = "0.1.0";

    private MongoMcpServer() {}

    public static void main(String[] args) throws InterruptedException {
        Settings settings;
        try {
            settings = Settings.fromEnv();
        } catch (IllegalStateException e) {
            System.err.println("mongo-mcp-server: " + e.getMessage());
            System.exit(2);
            return;
        }

        MongoClient client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(settings.mongoUri()))
                .applicationName("mongo-mcp-server")
                .applyToClusterSettings(b -> b.serverSelectionTimeout(10, TimeUnit.SECONDS))
                .build());

        QueryGuard guard = new QueryGuard(settings.allowedDatabases());
        ReadOnlyMongo mongo = new ReadOnlyMongo(client, guard, settings);
        MongoTools tools = new MongoTools(mongo, guard, settings);

        // When the AI app closes our stdin (it quit or restarted the server), shut down.
        CountDownLatch stopped = new CountDownLatch(1);
        InputStream stdin = new EofWatchingStream(System.in, stopped::countDown);

        McpSyncServer server = McpServer.sync(
                        new StdioServerTransportProvider(McpJsonDefaults.getMapper(), stdin, System.out))
                .serverInfo("mongo-mcp-server", VERSION)
                .instructions("Read-only tools for a MongoDB database. Start with list_databases, then "
                        + "list_collections and describe_collection to learn a collection's fields before "
                        + "querying it. Results are capped at " + settings.maxLimit() + " documents per call.")
                .capabilities(ServerCapabilities.builder().tools(false).build())
                .tools(tools.all())
                .build();

        LOG.info("mongo-mcp-server {} ready on stdio, MongoDB at {}, databases: {}", VERSION,
                settings.redactedUri(),
                settings.allowedDatabases().isEmpty() ? "all non-system" : settings.allowedDatabases());

        Runtime.getRuntime().addShutdownHook(new Thread(stopped::countDown));
        stopped.await();
        LOG.info("Client disconnected, shutting down");
        server.closeGracefully();
        client.close();
        System.exit(0);
    }

    /** Passes stdin through and calls {@code onEof} once when it ends. */
    private static final class EofWatchingStream extends FilterInputStream {
        private final Runnable onEof;

        EofWatchingStream(InputStream in, Runnable onEof) {
            super(in);
            this.onEof = onEof;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b < 0) {
                onEof.run();
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n < 0) {
                onEof.run();
            }
            return n;
        }
    }
}
