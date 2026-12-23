package mongomcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import mongomcp.guard.QueryGuard;
import mongomcp.mongo.ReadOnlyMongo;
import mongomcp.tools.MongoTools;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Calls each tool against an in-memory MongoDB (mongo-java-server), with the real driver,
 * so no database or Docker is needed.
 */
class MongoToolsTest {

    private MongoServer server;
    private MongoClient client;
    private Map<String, SyncToolSpecification> tools;

    @BeforeEach
    void start() {
        server = new MongoServer(new MemoryBackend());
        InetSocketAddress address = server.bind();
        client = MongoClients.create("mongodb://localhost:" + address.getPort());
        TestData.load(client);
        useSettings(Map.of());
    }

    @AfterEach
    void stop() {
        client.close();
        server.shutdownNow();
    }

    private void useSettings(Map<String, String> extra) {
        Map<String, String> env = new java.util.HashMap<>(extra);
        env.put("MONGODB_URI", "mongodb://unused");
        Settings settings = Settings.fromMap(env);
        QueryGuard guard = new QueryGuard(settings.allowedDatabases());
        MongoTools mongoTools = new MongoTools(new ReadOnlyMongo(client, guard, settings), guard, settings);
        tools = new java.util.HashMap<>();
        for (SyncToolSpecification spec : mongoTools.all()) {
            tools.put(spec.tool().name(), spec);
        }
    }

    private CallToolResult call(String name, Map<String, Object> args) {
        return tools.get(name).callHandler().apply(null, new CallToolRequest(name, args));
    }

    private Document callOk(String name, Map<String, Object> args) {
        CallToolResult result = call(name, args);
        assertFalse(Boolean.TRUE.equals(result.isError()), () -> "tool failed: " + text(result));
        return Document.parse(text(result));
    }

    private static String text(CallToolResult result) {
        return ((TextContent) result.content().get(0)).text();
    }

    @Test
    void offersSevenReadOnlyTools() {
        assertEquals(7, tools.size());
        tools.values().forEach(t -> assertTrue(t.tool().annotations().readOnlyHint()));
    }

    @Test
    void listsDatabasesAndCollections() {
        assertEquals(List.of("churn", "holdem"), callOk("list_databases", Map.of()).getList("databases", String.class));
        assertEquals(List.of("games", "players"),
                callOk("list_collections", Map.of("database", "holdem")).getList("collections", String.class));
    }

    @Test
    void theAllowListHidesOtherDatabases() {
        useSettings(Map.of("MONGO_MCP_DATABASES", "holdem"));
        assertEquals(List.of("holdem"), callOk("list_databases", Map.of()).getList("databases", String.class));
        CallToolResult refused = call("list_collections", Map.of("database", "churn"));
        assertTrue(refused.isError());
    }

    @Test
    void findsWithFilterProjectionSortAndLimit() {
        Document out = callOk("find_documents", Map.of(
                "database", "holdem", "collection", "players",
                "filter", Map.of("country", "IN"),
                "projection", Map.of("name", 1, "_id", 0),
                "sort", Map.of("chips", -1),
                "limit", 1));
        assertEquals(1, out.getInteger("returned"));
        assertTrue(out.getBoolean("hasMore"));
        assertEquals("Asha", out.getList("documents", Document.class).get(0).getString("name"));
    }

    @Test
    void acceptsAFilterSentAsJsonText() {
        Document out = callOk("count_documents", Map.of(
                "database", "holdem", "collection", "games",
                "filter", "{\"pot\": {\"$gte\": 500}}"));
        assertEquals(3, out.getInteger("count"));
    }

    @Test
    void capsTheLimit() {
        useSettings(Map.of("MONGO_MCP_MAX_DOCS", "2"));
        Document out = callOk("find_documents", Map.of("database", "holdem", "collection", "games", "limit", 50));
        assertEquals(2, out.getInteger("returned"));
        assertTrue(out.getBoolean("hasMore"));
    }

    @Test
    void trimsLargeResultsInsteadOfCuttingJson() {
        for (int i = 100; i < 140; i++) {
            client.getDatabase("holdem").getCollection("games").insertOne(
                    new Document("_id", i).append("winner", "maya").append("notes", "x".repeat(200)));
        }
        useSettings(Map.of("MONGO_MCP_MAX_RESULT_CHARS", "2000"));
        CallToolResult result = call("find_documents", Map.of("database", "holdem", "collection", "games", "limit", 50));
        assertTrue(text(result).length() <= 2000);
        Document out = Document.parse(text(result));
        assertTrue(out.getBoolean("truncated"));
        assertTrue(out.getInteger("returned") < 47);
    }

    @Test
    void countsByField() {
        Document out = callOk("count_by_field", Map.of("database", "holdem", "collection", "games", "field", "winner"));
        List<Document> groups = out.getList("groups", Document.class);
        assertEquals("asha", groups.get(0).getString("value"));
        assertEquals(4, groups.get(0).getInteger("count"));
        assertEquals(3, groups.size());
    }

    @Test
    void countsByANestedFieldWithAFilter() {
        Document out = callOk("count_by_field", Map.of("database", "holdem", "collection", "games",
                "field", "table.stakes", "filter", Map.of("winner", "asha")));
        List<Document> groups = out.getList("groups", Document.class);
        assertEquals(2, groups.size());
        assertEquals(4, groups.stream().mapToInt(g -> g.getInteger("count")).sum());
    }

    @Test
    void describesACollection() {
        Document out = callOk("describe_collection", Map.of("database", "holdem", "collection", "games"));
        assertEquals(7L, ((Number) out.get("approximateCount")).longValue());
        List<String> paths = out.getList("fields", Document.class).stream().map(f -> f.getString("path")).toList();
        assertTrue(paths.containsAll(List.of("_id", "winner", "pot", "table", "table.stakes")), paths::toString);
        assertFalse(out.getList("indexes", Document.class).isEmpty());
    }

    @Test
    void runsAReadOnlyAggregation() {
        Document out = callOk("aggregate", Map.of("database", "holdem", "collection", "games",
                "pipeline", List.of(
                        Map.of("$group", Map.of("_id", "$winner", "total", Map.of("$sum", "$pot"))),
                        Map.of("$sort", Map.of("total", -1)))));
        Document top = out.getList("documents", Document.class).get(0);
        assertEquals("asha", top.getString("_id"));
        assertEquals(100 + 200 + 300 + 600, top.getInteger("total"));
    }

    @Test
    void refusesToWriteAndLeavesTheDataAlone() {
        CallToolResult out = call("aggregate", Map.of("database", "holdem", "collection", "games",
                "pipeline", List.of(Map.of("$match", Map.of()), Map.of("$out", "stolen"))));
        assertTrue(out.isError());
        assertTrue(text(out).contains("$out"));

        CallToolResult where = call("find_documents", Map.of("database", "holdem", "collection", "games",
                "filter", Map.of("$where", "true")));
        assertTrue(where.isError());

        assertEquals(7, client.getDatabase("holdem").getCollection("games").countDocuments());
        assertFalse(client.getDatabase("holdem").listCollectionNames().into(new java.util.ArrayList<>()).contains("stolen"));
    }

    @Test
    void explainsMissingArguments() {
        CallToolResult out = call("find_documents", Map.of("database", "holdem"));
        assertTrue(out.isError());
        assertTrue(text(out).contains("collection"));
    }
}
