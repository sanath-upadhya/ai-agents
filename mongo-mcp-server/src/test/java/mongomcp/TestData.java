package mongomcp;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;

/** A small poker-flavoured dataset, loaded into the in-memory MongoDB for each test. */
final class TestData {

    private TestData() {}

    static void load(MongoClient client) {
        MongoDatabase holdem = client.getDatabase("holdem");
        holdem.getCollection("players").insertMany(List.of(
                Document.parse("{\"_id\": \"asha\", \"name\": \"Asha\", \"country\": \"IN\", \"chips\": 1200}"),
                Document.parse("{\"_id\": \"ravi\", \"name\": \"Ravi\", \"country\": \"IN\", \"chips\": 300}"),
                Document.parse("{\"_id\": \"maya\", \"name\": \"Maya\", \"country\": \"US\", \"chips\": 800}")));

        List<Document> games = new ArrayList<>();
        String[] winners = {"asha", "asha", "asha", "ravi", "maya", "asha", "maya"};
        for (int i = 0; i < winners.length; i++) {
            games.add(new Document("_id", i + 1)
                    .append("winner", winners[i])
                    .append("pot", 100 * (i + 1))
                    .append("table", new Document("stakes", i % 2 == 0 ? "low" : "high")));
        }
        holdem.getCollection("games").insertMany(games);

        client.getDatabase("churn").getCollection("realms")
                .insertOne(Document.parse("{\"name\": \"Patala\", \"asuras\": 7}"));
    }
}
