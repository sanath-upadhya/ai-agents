package mongomcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The whole path an AI app takes: start the server as a separate process, talk MCP to it over
 * stdin/stdout with the SDK's own client, list the tools and call them. MongoDB is the
 * in-memory mongo-java-server, so this runs anywhere Java runs.
 */
class McpEndToEndTest {

    private static MongoServer mongo;
    private static McpSyncClient client;

    @BeforeAll
    static void start() {
        mongo = new MongoServer(new MemoryBackend());
        int port = mongo.bind().getPort();
        try (MongoClient seed = MongoClients.create("mongodb://localhost:" + port)) {
            TestData.load(seed);
        }

        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ServerParameters params = ServerParameters.builder(java)
                .args("-cp", System.getProperty("java.class.path"), "mongomcp.MongoMcpServer")
                .addEnvVar("MONGODB_URI", "mongodb://localhost:" + port)
                .addEnvVar("MONGO_MCP_MAX_DOCS", "5")
                .build();
        client = McpClient.sync(new StdioClientTransport(params, McpJsonDefaults.getMapper()))
                .requestTimeout(Duration.ofSeconds(30))
                .initializationTimeout(Duration.ofSeconds(30))
                .build();
        client.initialize();
    }

    @AfterAll
    static void stop() {
        if (client != null) {
            client.closeGracefully();
        }
        mongo.shutdownNow();
    }

    @Test
    void introducesItselfAndListsItsTools() {
        assertEquals("mongo-mcp-server", client.getServerInfo().name());
        assertTrue(client.getServerInstructions().contains("list_databases"));
        List<String> names = client.listTools().tools().stream().map(Tool::name).sorted().toList();
        assertEquals(List.of("aggregate", "count_by_field", "count_documents", "describe_collection",
                "find_documents", "list_collections", "list_databases"), names);
    }

    @Test
    void answersAQuestionOverTheWire() {
        CallToolResult result = client.callTool(new CallToolRequest("count_by_field",
                Map.of("database", "holdem", "collection", "games", "field", "winner")));
        Document out = Document.parse(((TextContent) result.content().get(0)).text());
        Document top = out.getList("groups", Document.class).get(0);
        assertEquals("asha", top.getString("value"));
        assertEquals(4, top.getInteger("count"));
    }

    @Test
    void enforcesLimitsFromTheEnvironment() {
        CallToolResult result = client.callTool(new CallToolRequest("find_documents",
                Map.of("database", "holdem", "collection", "games", "limit", 100)));
        Document out = Document.parse(((TextContent) result.content().get(0)).text());
        assertEquals(5, out.getInteger("returned"));
    }

    @Test
    void refusesAWriteOverTheWire() {
        CallToolResult result = client.callTool(new CallToolRequest("aggregate",
                Map.of("database", "holdem", "collection", "games",
                        "pipeline", List.of(Map.of("$merge", Map.of("into", "copy"))))));
        assertTrue(result.isError());
    }
}
