package mongomcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SettingsTest {

    @Test
    void needsAConnectionString() {
        assertThrows(IllegalStateException.class, () -> Settings.fromMap(Map.of()));
    }

    @Test
    void envCanLowerLimitsButNotRaiseThemPastTheHardCeiling() {
        Settings s = Settings.fromMap(Map.of(
                "MONGODB_URI", "mongodb://localhost",
                "MONGO_MCP_MAX_DOCS", "100000",
                "MONGO_MCP_MAX_TIME_MS", "999999"));
        assertEquals(Settings.HARD_MAX_LIMIT, s.maxLimit());
        assertEquals(Settings.HARD_MAX_TIME_MS, s.maxTimeMs());

        Settings low = Settings.fromMap(Map.of("MONGODB_URI", "mongodb://localhost", "MONGO_MCP_MAX_DOCS", "5"));
        assertEquals(5, low.maxLimit());
        assertEquals(5, low.defaultLimit());
    }

    @Test
    void readsTheDatabaseAllowList() {
        Settings s = Settings.fromMap(Map.of("MONGODB_URI", "mongodb://localhost",
                "MONGO_MCP_DATABASES", " holdem, churn ,,"));
        assertEquals(Set.of("holdem", "churn"), s.allowedDatabases());
    }

    @Test
    void hidesThePasswordInLogs() {
        Settings s = Settings.fromMap(Map.of("MONGODB_URI", "mongodb://reader:s3cret@db.example.com:27017/holdem"));
        assertEquals("mongodb://reader:****@db.example.com:27017/holdem", s.redactedUri());
    }
}
