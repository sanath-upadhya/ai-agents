package controlplane.runs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Durable run state in one SQLite file, through plain JDBC.
 *
 * <p>Single operator, localhost only: one connection, every method
 * synchronized. That is deliberately boring — the schema is plain SQL that
 * would move to Postgres unchanged if the control plane ever leaves the Mac.
 * State transitions are persisted before the side effect they describe
 * (a run is RUNNING in the database before its process starts), so a crash
 * leaves evidence, never a run that silently never happened.
 */
public final class RunStore implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final Connection connection;

    public RunStore(Path databaseFile) {
        try {
            if (databaseFile.getParent() != null) {
                Files.createDirectories(databaseFile.getParent());
            }
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS runs (
                            id TEXT PRIMARY KEY,
                            agent_id TEXT NOT NULL,
                            state TEXT NOT NULL,
                            command_json TEXT NOT NULL,
                            working_directory TEXT NOT NULL,
                            log_path TEXT NOT NULL,
                            exit_code INTEGER,
                            failure_reason TEXT,
                            created_at TEXT NOT NULL,
                            started_at TEXT,
                            finished_at TEXT
                        )""");
                statement.execute("CREATE INDEX IF NOT EXISTS runs_created_at ON runs (created_at DESC)");
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("cannot open run store at " + databaseFile, e);
        }
    }

    public synchronized void insert(Run run) {
        String sql = """
                INSERT INTO runs (id, agent_id, state, command_json, working_directory, log_path,
                                  exit_code, failure_reason, created_at, started_at, finished_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            bind(ps, run);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot insert run " + run.id(), e);
        }
    }

    public synchronized void update(Run run) {
        String sql = """
                UPDATE runs SET agent_id = ?, state = ?, command_json = ?, working_directory = ?,
                                log_path = ?, exit_code = ?, failure_reason = ?, created_at = ?,
                                started_at = ?, finished_at = ?
                WHERE id = ?""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            // bind() writes id first; the UPDATE needs it last, so bind by hand here.
            ps.setString(1, run.agentId());
            ps.setString(2, run.state().name());
            ps.setString(3, toJson(run.command()));
            ps.setString(4, run.workingDirectory());
            ps.setString(5, run.logPath());
            if (run.exitCode() == null) {
                ps.setObject(6, null);
            } else {
                ps.setInt(6, run.exitCode());
            }
            ps.setString(7, run.failureReason());
            ps.setString(8, run.createdAt().toString());
            ps.setString(9, run.startedAt() == null ? null : run.startedAt().toString());
            ps.setString(10, run.finishedAt() == null ? null : run.finishedAt().toString());
            ps.setString(11, run.id());
            if (ps.executeUpdate() != 1) {
                throw new IllegalStateException("run not found for update: " + run.id());
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot update run " + run.id(), e);
        }
    }

    public synchronized Optional<Run> findById(String id) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM runs WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read run " + id, e);
        }
    }

    /** Most recent first. */
    public synchronized List<Run> list(int limit) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM runs ORDER BY created_at DESC, id DESC LIMIT ?")) {
            ps.setInt(1, limit);
            List<Run> runs = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    runs.add(read(rs));
                }
            }
            return runs;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot list runs", e);
        }
    }

    /**
     * Runs left active by a previous control-plane process are orphans: their
     * process is gone or unowned, so they are recovered as FAILED with the
     * reason recorded, never left RUNNING forever. Returns how many.
     */
    public synchronized int recoverOrphans(Instant now) {
        int recovered = 0;
        for (Run run : list(Integer.MAX_VALUE)) {
            if (run.state().isActive()) {
                update(run.finished(RunState.FAILED, run.exitCode(),
                        "orphaned: control plane restarted while this run was " + run.state(), now));
                recovered++;
            }
        }
        return recovered;
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new UncheckedIOException(new IOException("cannot close run store", e));
        }
    }

    private void bind(PreparedStatement ps, Run run) throws SQLException {
        ps.setString(1, run.id());
        ps.setString(2, run.agentId());
        ps.setString(3, run.state().name());
        ps.setString(4, toJson(run.command()));
        ps.setString(5, run.workingDirectory());
        ps.setString(6, run.logPath());
        if (run.exitCode() == null) {
            ps.setObject(7, null);
        } else {
            ps.setInt(7, run.exitCode());
        }
        ps.setString(8, run.failureReason());
        ps.setString(9, run.createdAt().toString());
        ps.setString(10, run.startedAt() == null ? null : run.startedAt().toString());
        ps.setString(11, run.finishedAt() == null ? null : run.finishedAt().toString());
    }

    private Run read(ResultSet rs) throws SQLException {
        int exitCode = rs.getInt("exit_code");
        return new Run(
                rs.getString("id"),
                rs.getString("agent_id"),
                RunState.valueOf(rs.getString("state")),
                fromJson(rs.getString("command_json")),
                rs.getString("working_directory"),
                rs.getString("log_path"),
                rs.wasNull() ? null : exitCode,
                rs.getString("failure_reason"),
                Instant.parse(rs.getString("created_at")),
                parseOrNull(rs.getString("started_at")),
                parseOrNull(rs.getString("finished_at")));
    }

    private static Instant parseOrNull(String value) {
        return value == null ? null : Instant.parse(value);
    }

    private static String toJson(List<String> command) {
        try {
            return JSON.writeValueAsString(command);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize command " + command, e);
        }
    }

    private static List<String> fromJson(String json) {
        try {
            return JSON.readValue(json, STRING_LIST);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot parse stored command: " + json, e);
        }
    }
}
