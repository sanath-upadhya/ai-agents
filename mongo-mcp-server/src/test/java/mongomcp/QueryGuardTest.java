package mongomcp;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import mongomcp.guard.GuardException;
import mongomcp.guard.QueryGuard;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QueryGuardTest {

    private final QueryGuard guard = new QueryGuard(Set.of());

    @ParameterizedTest
    @ValueSource(strings = {"$out", "$merge"})
    void refusesWritingStages(String stage) {
        List<Document> pipeline = List.of(
                Document.parse("{\"$match\": {}}"),
                new Document(stage, "copy"));
        assertThrows(GuardException.class, () -> guard.checkPipeline(pipeline));
    }

    @Test
    void refusesAdminStages() {
        assertThrows(GuardException.class,
                () -> guard.checkPipeline(List.of(Document.parse("{\"$currentOp\": {}}"))));
        assertThrows(GuardException.class,
                () -> guard.checkPipeline(List.of(Document.parse("{\"$collStats\": {\"count\": {}}}"))));
    }

    @Test
    void refusesServerSideJavaScriptAnywhere() {
        assertThrows(GuardException.class,
                () -> guard.checkDocument("filter", Document.parse("{\"$where\": \"sleep(10000)\"}")));
        assertThrows(GuardException.class,
                () -> guard.checkDocument("filter", Document.parse(
                        "{\"$expr\": {\"$function\": {\"body\": \"x\", \"args\": [], \"lang\": \"js\"}}}")));
        assertThrows(GuardException.class,
                () -> guard.checkPipeline(List.of(Document.parse(
                        "{\"$group\": {\"_id\": null, \"x\": {\"$accumulator\": {}}}}"))));
    }

    @Test
    void checksPipelinesInsideFacetAndLookup() {
        assertThrows(GuardException.class, () -> guard.checkPipeline(List.of(Document.parse(
                "{\"$facet\": {\"a\": [{\"$indexStats\": {}}]}}"))));
        assertThrows(GuardException.class, () -> guard.checkPipeline(List.of(Document.parse(
                "{\"$lookup\": {\"from\": \"system.profile\", \"as\": \"p\", \"pipeline\": []}}"))));
        assertThrows(GuardException.class, () -> guard.checkPipeline(List.of(Document.parse(
                "{\"$lookup\": {\"from\": \"games\", \"as\": \"g\", \"pipeline\": [{\"$out\": \"x\"}]}}"))));
    }

    @Test
    void allowsOrdinaryReadPipelines() {
        assertDoesNotThrow(() -> guard.checkPipeline(List.of(
                Document.parse("{\"$match\": {\"status\": \"done\"}}"),
                Document.parse("{\"$group\": {\"_id\": \"$player\", \"wins\": {\"$sum\": 1}}}"),
                Document.parse("{\"$sort\": {\"wins\": -1}}"),
                Document.parse("{\"$lookup\": {\"from\": \"players\", \"localField\": \"_id\", "
                        + "\"foreignField\": \"_id\", \"as\": \"player\"}}"))));
    }

    @Test
    void hidesSystemDatabasesAndCollections() {
        assertFalse(guard.isDatabaseVisible("admin"));
        assertFalse(guard.isDatabaseVisible("local"));
        assertFalse(guard.isDatabaseVisible("config"));
        assertTrue(guard.isDatabaseVisible("holdem"));
        assertThrows(GuardException.class, () -> guard.checkCollection("holdem", "system.profile"));
    }

    @Test
    void honoursTheDatabaseAllowList() {
        QueryGuard onlyHoldem = new QueryGuard(Set.of("holdem"));
        assertDoesNotThrow(() -> onlyHoldem.checkDatabase("holdem"));
        assertThrows(GuardException.class, () -> onlyHoldem.checkDatabase("churn"));
    }

    @Test
    void refusesOddNames() {
        assertThrows(GuardException.class, () -> guard.checkCollection("holdem", "games$x"));
        assertThrows(GuardException.class, () -> guard.checkDatabase(""));
        assertThrows(GuardException.class, () -> guard.checkFieldPath("$where"));
    }
}
