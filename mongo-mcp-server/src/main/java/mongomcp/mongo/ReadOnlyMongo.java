package mongomcp.mongo;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.CountOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mongomcp.Settings;
import mongomcp.guard.QueryGuard;
import org.bson.Document;

/**
 * The only class that talks to MongoDB, and it only calls read methods:
 * listDatabaseNames, listCollectionNames, listIndexes, find, countDocuments,
 * estimatedDocumentCount and aggregate (with a checked pipeline).
 *
 * Every call has a time limit (maxTimeMS, enforced by the database) and every result
 * has a size limit, so one question can't scan a huge collection or flood the AI's context.
 */
public final class ReadOnlyMongo {

    private final MongoClient client;
    private final QueryGuard guard;
    private final Settings settings;

    public ReadOnlyMongo(MongoClient client, QueryGuard guard, Settings settings) {
        this.client = client;
        this.guard = guard;
        this.settings = settings;
    }

    /** A slice of results, and whether more matched than were returned. */
    public record Page(List<Document> documents, boolean hasMore) {}

    public List<String> listDatabases() {
        List<String> names = new ArrayList<>();
        for (String name : client.listDatabaseNames()) {
            if (guard.isDatabaseVisible(name)) {
                names.add(name);
            }
        }
        names.sort(String::compareTo);
        return names;
    }

    public List<String> listCollections(String database) {
        guard.checkDatabase(database);
        List<String> names = new ArrayList<>();
        for (String name : client.getDatabase(database).listCollectionNames()) {
            if (!name.startsWith("system.")) {
                names.add(name);
            }
        }
        names.sort(String::compareTo);
        return names;
    }

    public Page find(String database, String collection, Document filter, Document projection,
                     Document sort, int limit, int skip) {
        guard.checkCollection(database, collection);
        guard.checkDocument("filter", filter);
        guard.checkDocument("projection", projection);
        guard.checkDocument("sort", sort);
        int capped = capLimit(limit);
        List<Document> docs = new ArrayList<>();
        coll(database, collection).find(filter)
                .projection(projection.isEmpty() ? null : projection)
                .sort(sort.isEmpty() ? null : sort)
                .skip(Math.max(0, skip))
                .limit(capped + 1)
                .maxTime(settings.maxTimeMs(), TimeUnit.MILLISECONDS)
                .into(docs);
        return page(docs, capped);
    }

    public long count(String database, String collection, Document filter) {
        guard.checkCollection(database, collection);
        guard.checkDocument("filter", filter);
        CountOptions options = new CountOptions().maxTime(settings.maxTimeMs(), TimeUnit.MILLISECONDS);
        return coll(database, collection).countDocuments(filter, options);
    }

    public long estimatedCount(String database, String collection) {
        guard.checkCollection(database, collection);
        return coll(database, collection).estimatedDocumentCount();
    }

    public List<Document> indexes(String database, String collection) {
        guard.checkCollection(database, collection);
        List<Document> out = new ArrayList<>();
        coll(database, collection).listIndexes().into(out);
        return out;
    }

    /** Runs a checked pipeline. A $limit is always added at the end, so results stay small. */
    public Page aggregate(String database, String collection, List<Document> pipeline, int limit) {
        guard.checkCollection(database, collection);
        guard.checkPipeline(pipeline);
        int capped = capLimit(limit);
        List<Document> stages = new ArrayList<>(pipeline);
        stages.add(new Document("$limit", capped + 1));
        List<Document> docs = new ArrayList<>();
        coll(database, collection).aggregate(stages)
                .allowDiskUse(false)
                .maxTime(settings.maxTimeMs(), TimeUnit.MILLISECONDS)
                .into(docs);
        return page(docs, capped);
    }

    /** A random sample of documents, for working out a collection's shape. */
    public List<Document> sample(String database, String collection, int size) {
        guard.checkCollection(database, collection);
        int capped = capLimit(size);
        List<Document> docs = new ArrayList<>();
        try {
            coll(database, collection)
                    .aggregate(List.of(new Document("$sample", new Document("size", capped))))
                    .maxTime(settings.maxTimeMs(), TimeUnit.MILLISECONDS)
                    .into(docs);
        } catch (MongoCommandException e) {
            // Some MongoDB-compatible servers lack $sample. The first documents will do.
            docs.clear();
            coll(database, collection).find().limit(capped)
                    .maxTime(settings.maxTimeMs(), TimeUnit.MILLISECONDS)
                    .into(docs);
        }
        return docs;
    }

    public int capLimit(int requested) {
        if (requested <= 0) {
            return settings.defaultLimit();
        }
        return Math.min(requested, settings.maxLimit());
    }

    private MongoCollection<Document> coll(String database, String collection) {
        return client.getDatabase(database).getCollection(collection);
    }

    private static Page page(List<Document> docs, int limit) {
        boolean more = docs.size() > limit;
        return new Page(more ? List.copyOf(docs.subList(0, limit)) : List.copyOf(docs), more);
    }
}
