package mongomcp.tools;

import com.mongodb.MongoException;
import com.mongodb.MongoExecutionTimeoutException;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import mongomcp.Settings;
import mongomcp.guard.GuardException;
import mongomcp.guard.QueryGuard;
import mongomcp.mongo.ReadOnlyMongo;
import mongomcp.schema.SchemaSampler;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The seven tools this server offers. Each one has a name, a plain description the AI reads
 * to decide when to use it, a JSON Schema for its arguments, and a handler.
 */
public final class MongoTools {

    private static final Logger LOG = LoggerFactory.getLogger(MongoTools.class);

    private static final String DB = """
            "database": {"type": "string", "description": "Database name, from list_databases."}""";
    private static final String COLL = """
            "collection": {"type": "string", "description": "Collection name, from list_collections."}""";
    private static final String FILTER = """
            "filter": {"type": "object", "description": "MongoDB query filter, e.g. {\\"status\\": \\"active\\", \\"score\\": {\\"$gt\\": 10}}. Extended JSON like {\\"$oid\\": \\"...\\"} and {\\"$date\\": \\"...\\"} works. Omit to match everything."}""";

    private final ReadOnlyMongo mongo;
    private final QueryGuard guard;
    private final Settings settings;
    private final ResultWriter writer;

    public MongoTools(ReadOnlyMongo mongo, QueryGuard guard, Settings settings) {
        this.mongo = mongo;
        this.guard = guard;
        this.settings = settings;
        this.writer = new ResultWriter(settings.maxResultChars());
    }

    public List<SyncToolSpecification> all() {
        return List.of(
                tool("list_databases",
                        "List the MongoDB databases this server can read. Start here.",
                        "", this::listDatabases),
                tool("list_collections",
                        "List the collections in a database.",
                        DB, this::listCollections, "database"),
                tool("describe_collection",
                        "Show a collection's shape: approximate document count, indexes, and every field path "
                                + "with the types seen and how often it appears, from a random sample. "
                                + "Use this before writing a filter on a collection you haven't seen.",
                        DB + "," + COLL + """
                                ,"sample_size": {"type": "integer", "description": "How many documents to sample (default 20, max %d)."}"""
                                .formatted(settings.maxLimit()),
                        this::describeCollection, "database", "collection"),
                tool("find_documents",
                        "Find documents matching a filter. Returns at most %d documents per call; use skip to page."
                                .formatted(settings.maxLimit()),
                        DB + "," + COLL + "," + FILTER + """
                                ,"projection": {"type": "object", "description": "Fields to include or exclude, e.g. {\\"name\\": 1, \\"_id\\": 0}. Use it to keep answers small."}
                                ,"sort": {"type": "object", "description": "Sort order, e.g. {\\"createdAt\\": -1}."}
                                ,"limit": {"type": "integer", "description": "Max documents to return (default %d, max %d)."}
                                ,"skip": {"type": "integer", "description": "Documents to skip, for paging."}"""
                                .formatted(settings.defaultLimit(), settings.maxLimit()),
                        this::findDocuments, "database", "collection"),
                tool("count_documents",
                        "Count the documents matching a filter.",
                        DB + "," + COLL + "," + FILTER,
                        this::countDocuments, "database", "collection"),
                tool("count_by_field",
                        "Group documents by one field and count each value, most common first. "
                                + "Good for questions like 'how many games per player' or 'orders by status'.",
                        DB + "," + COLL + """
                                ,"field": {"type": "string", "description": "Field path to group by, e.g. status or player.country."}
                                """ + "," + FILTER + """
                                ,"limit": {"type": "integer", "description": "Max groups to return (default %d, max %d)."}"""
                                .formatted(settings.defaultLimit(), settings.maxLimit()),
                        this::countByField, "database", "collection", "field"),
                tool("aggregate",
                        "Run a read-only aggregation pipeline for questions the other tools can't answer, "
                                + "like averages or joins. Allowed stages: $match, $project, $addFields, $set, $unset, "
                                + "$group, $sort, $limit, $skip, $count, $sortByCount, $unwind, $bucket, $bucketAuto, "
                                + "$facet, $lookup, $sample, $replaceRoot, $replaceWith. Writing stages and server-side "
                                + "JavaScript are refused.",
                        DB + "," + COLL + """
                                ,"pipeline": {"type": "array", "items": {"type": "object"}, "description": "The stages, e.g. [{\\"$group\\": {\\"_id\\": \\"$status\\", \\"avg\\": {\\"$avg\\": \\"$total\\"}}}]."}
                                ,"limit": {"type": "integer", "description": "Max result documents (default %d, max %d)."}"""
                                .formatted(settings.defaultLimit(), settings.maxLimit()),
                        this::aggregate, "database", "collection", "pipeline"));
    }

    // ---- handlers -------------------------------------------------------------------------

    private String listDatabases(Args args) {
        return writer.write(new Document("databases", mongo.listDatabases()));
    }

    private String listCollections(Args args) {
        String db = args.requireString("database");
        return writer.write(new Document("database", db).append("collections", mongo.listCollections(db)));
    }

    private String describeCollection(Args args) {
        String db = args.requireString("database");
        String coll = args.requireString("collection");
        int size = mongo.capLimit(args.intOr("sample_size", 20));
        List<Document> sample = mongo.sample(db, coll, size);
        List<Document> fields = SchemaSampler.describe(sample).stream()
                .map(f -> new Document("path", f.path())
                        .append("types", f.types())
                        .append("percentOfSample", f.percent()))
                .toList();
        List<Document> indexes = mongo.indexes(db, coll).stream()
                .map(i -> new Document("name", i.get("name")).append("keys", i.get("key")))
                .toList();
        return writer.write(new Document("database", db)
                .append("collection", coll)
                .append("approximateCount", mongo.estimatedCount(db, coll))
                .append("sampled", sample.size())
                .append("indexes", indexes)
                .append("fields", fields));
    }

    private String findDocuments(Args args) {
        String db = args.requireString("database");
        String coll = args.requireString("collection");
        ReadOnlyMongo.Page page = mongo.find(db, coll, args.document("filter"), args.document("projection"),
                args.document("sort"), args.intOr("limit", 0), args.intOr("skip", 0));
        Document header = new Document("database", db).append("collection", coll)
                .append("hasMore", page.hasMore());
        return writer.writeWithDocuments(header, page.documents());
    }

    private String countDocuments(Args args) {
        String db = args.requireString("database");
        String coll = args.requireString("collection");
        long count = mongo.count(db, coll, args.document("filter"));
        return writer.write(new Document("database", db).append("collection", coll).append("count", count));
    }

    private String countByField(Args args) {
        String db = args.requireString("database");
        String coll = args.requireString("collection");
        String field = args.requireString("field");
        guard.checkFieldPath(field);
        List<Document> pipeline = List.of(
                new Document("$match", args.document("filter")),
                new Document("$group", new Document("_id", "$" + field).append("count", new Document("$sum", 1))),
                new Document("$sort", new Document("count", -1).append("_id", 1)));
        ReadOnlyMongo.Page page = mongo.aggregate(db, coll, pipeline, args.intOr("limit", 0));
        List<Document> groups = page.documents().stream()
                .map(d -> new Document("value", d.get("_id")).append("count", d.get("count")))
                .toList();
        return writer.write(new Document("database", db).append("collection", coll)
                .append("field", field).append("groups", groups).append("moreGroups", page.hasMore()));
    }

    private String aggregate(Args args) {
        String db = args.requireString("database");
        String coll = args.requireString("collection");
        ReadOnlyMongo.Page page = mongo.aggregate(db, coll, args.pipeline("pipeline"), args.intOr("limit", 0));
        Document header = new Document("database", db).append("collection", coll)
                .append("hasMore", page.hasMore());
        return writer.writeWithDocuments(header, page.documents());
    }

    // ---- plumbing -------------------------------------------------------------------------

    private SyncToolSpecification tool(String name, String description, String properties,
                                       Function<Args, String> handler, String... required) {
        String schema = """
                {"type": "object", "properties": {%s}, "required": [%s], "additionalProperties": false}"""
                .formatted(properties, String.join(",", java.util.Arrays.stream(required).map(r -> "\"" + r + "\"").toList()));
        Tool tool = Tool.builder()
                .name(name)
                .description(description)
                .inputSchema(McpJsonDefaults.getMapper(), schema)
                .annotations(ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();
        return SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> call(name, handler, request.arguments()))
                .build();
    }

    /** Runs a handler and turns any failure into a clear message the AI can act on. */
    CallToolResult call(String name, Function<Args, String> handler, Map<String, Object> arguments) {
        try {
            return CallToolResult.builder().addTextContent(handler.apply(new Args(arguments))).build();
        } catch (GuardException e) {
            return error(e.getMessage());
        } catch (MongoExecutionTimeoutException e) {
            return error("The query took longer than " + settings.maxTimeMs()
                    + " ms and was stopped. Narrow the filter, or filter on an indexed field.");
        } catch (MongoException e) {
            LOG.warn("Tool {} failed", name, e);
            return error("MongoDB refused the request: " + e.getMessage());
        } catch (RuntimeException e) {
            LOG.error("Tool {} failed unexpectedly", name, e);
            return error("The tool failed: " + e.getMessage());
        }
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().addTextContent(message).isError(true).build();
    }
}
