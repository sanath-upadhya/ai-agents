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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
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
 *
 * <p>M2 adds approvals and the append-only hash-chained audit log to the
 * same file. Audit payloads arrive already redacted; secret values are
 * never stored here.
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
                // M2 columns, added in place so an M1 database migrates on open.
                addColumnIfMissing(statement, "runs", "principal", "TEXT");
                addColumnIfMissing(statement, "runs", "initiated_by", "TEXT");
                addColumnIfMissing(statement, "runs", "grants_json", "TEXT");
                addColumnIfMissing(statement, "runs", "budget_json", "TEXT");
                addColumnIfMissing(statement, "runs", "usage_json", "TEXT");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS approvals (
                            id TEXT PRIMARY KEY,
                            run_id TEXT NOT NULL,
                            agent_id TEXT NOT NULL,
                            action TEXT NOT NULL,
                            summary TEXT NOT NULL,
                            details TEXT,
                            status TEXT NOT NULL,
                            initiated_by TEXT,
                            created_at TEXT NOT NULL,
                            decided_at TEXT,
                            decided_by TEXT,
                            decision_reason TEXT
                        )""");
                statement.execute("CREATE INDEX IF NOT EXISTS approvals_status ON approvals (status, created_at)");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS audit_log (
                            seq INTEGER PRIMARY KEY AUTOINCREMENT,
                            run_id TEXT,
                            at TEXT NOT NULL,
                            actor TEXT NOT NULL,
                            type TEXT NOT NULL,
                            payload TEXT NOT NULL,
                            prev_hash TEXT NOT NULL,
                            hash TEXT NOT NULL
                        )""");
                statement.execute("CREATE INDEX IF NOT EXISTS audit_run ON audit_log (run_id, seq)");
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("cannot open run store at " + databaseFile, e);
        }
    }

    public synchronized void insert(Run run) {
        String sql = """
                INSERT INTO runs (id, agent_id, state, command_json, working_directory, log_path,
                                  exit_code, failure_reason, created_at, started_at, finished_at,
                                  principal, initiated_by, grants_json, budget_json, usage_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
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
                                started_at = ?, finished_at = ?, principal = ?, initiated_by = ?,
                                grants_json = ?, budget_json = ?, usage_json = ?
                WHERE id = ?""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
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
            ps.setString(11, run.principal());
            ps.setString(12, run.initiatedBy());
            ps.setString(13, toJson(run.grants()));
            ps.setString(14, toJson(run.budget()));
            ps.setString(15, toJson(run.usage()));
            ps.setString(16, run.id());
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


    // ---- Approvals ----

    public synchronized void insertApproval(Approval approval) {
        String sql = """
                INSERT INTO approvals (id, run_id, agent_id, action, summary, details, status,
                                       initiated_by, created_at, decided_at, decided_by, decision_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, approval.id());
            ps.setString(2, approval.runId());
            ps.setString(3, approval.agentId());
            ps.setString(4, approval.action());
            ps.setString(5, approval.summary());
            ps.setString(6, approval.details());
            ps.setString(7, approval.status().name());
            ps.setString(8, approval.initiatedBy());
            ps.setString(9, approval.createdAt().toString());
            ps.setString(10, approval.decidedAt() == null ? null : approval.decidedAt().toString());
            ps.setString(11, approval.decidedBy());
            ps.setString(12, approval.decisionReason());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot insert approval " + approval.id(), e);
        }
    }

    public synchronized Optional<Approval> findApproval(String id) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM approvals WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readApproval(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read approval " + id, e);
        }
    }

    /** Approvals in one status (or all when {@code status} is null), oldest first: a queue. */
    public synchronized List<Approval> listApprovals(Approval.Status status, int limit) {
        String sql = status == null
                ? "SELECT * FROM approvals ORDER BY created_at ASC, id ASC LIMIT ?"
                : "SELECT * FROM approvals WHERE status = ? ORDER BY created_at ASC, id ASC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (status == null) {
                ps.setInt(1, limit);
            } else {
                ps.setString(1, status.name());
                ps.setInt(2, limit);
            }
            List<Approval> approvals = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    approvals.add(readApproval(rs));
                }
            }
            return approvals;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot list approvals", e);
        }
    }

    /** Record a decision. Only a pending approval can be decided, exactly once. */
    public synchronized Approval decideApproval(String id, Approval.Status decision,
                                                String decidedBy, String reason, Instant now) {
        Approval current = findApproval(id)
                .orElseThrow(() -> new java.util.NoSuchElementException("unknown approval: " + id));
        if (current.status() != Approval.Status.PENDING) {
            throw new IllegalStateException("approval " + id + " was already " + current.status());
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE approvals SET status = ?, decided_at = ?, decided_by = ?, decision_reason = ? WHERE id = ?")) {
            ps.setString(1, decision.name());
            ps.setString(2, now.toString());
            ps.setString(3, decidedBy);
            ps.setString(4, reason);
            ps.setString(5, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot decide approval " + id, e);
        }
        return findApproval(id).orElseThrow();
    }

    private Approval readApproval(ResultSet rs) throws SQLException {
        return new Approval(
                rs.getString("id"), rs.getString("run_id"), rs.getString("agent_id"),
                rs.getString("action"), rs.getString("summary"), rs.getString("details"),
                Approval.Status.valueOf(rs.getString("status")), rs.getString("initiated_by"),
                Instant.parse(rs.getString("created_at")), parseOrNull(rs.getString("decided_at")),
                rs.getString("decided_by"), rs.getString("decision_reason"));
    }

    // ---- Audit log (append-only, hash-chained) ----

    private static final String GENESIS = "0".repeat(64);

    /**
     * Append one audit event, chained to the previous event's hash.
     * {@code payload} must already be redacted by the caller.
     */
    public synchronized AuditEvent appendAudit(String runId, String actor, String type, String payload) {
        Instant now = Instant.now();
        try {
            String prevHash = GENESIS;
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT hash FROM audit_log ORDER BY seq DESC LIMIT 1")) {
                if (rs.next()) {
                    prevHash = rs.getString(1);
                }
            }
            String hash = auditHash(prevHash, now, runId, actor, type, payload);
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO audit_log (run_id, at, actor, type, payload, prev_hash, hash) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, runId);
                ps.setString(2, now.toString());
                ps.setString(3, actor);
                ps.setString(4, type);
                ps.setString(5, payload);
                ps.setString(6, prevHash);
                ps.setString(7, hash);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    long seq = keys.next() ? keys.getLong(1) : -1;
                    return new AuditEvent(seq, runId, now, actor, type, payload, prevHash, hash);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot append audit event " + type, e);
        }
    }

    public synchronized List<AuditEvent> auditForRun(String runId, int limit) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM audit_log WHERE run_id = ? ORDER BY seq ASC LIMIT ?")) {
            ps.setString(1, runId);
            ps.setInt(2, limit);
            return readAudit(ps);
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read audit for run " + runId, e);
        }
    }

    /** Tool policy decisions per agent from the audit log: agentId -> [allowed, denied]. */
    public synchronized java.util.Map<String, long[]> toolDecisionsByAgent() {
        String sql = """
                SELECT r.agent_id AS agent, a.type AS type, COUNT(*) AS n
                FROM audit_log a JOIN runs r ON r.id = a.run_id
                WHERE a.type IN ('tool.allowed', 'tool.denied')
                GROUP BY r.agent_id, a.type""";
        java.util.Map<String, long[]> out = new java.util.HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long[] counts = out.computeIfAbsent(rs.getString("agent"), k -> new long[]{0, 0});
                counts["tool.denied".equals(rs.getString("type")) ? 1 : 0] = rs.getLong("n");
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot count tool decisions", e);
        }
    }

    /** Recompute the whole chain. Any edited, deleted or reordered row fails. */
    public synchronized boolean verifyAuditChain() {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM audit_log ORDER BY seq ASC")) {
            String expectedPrev = GENESIS;
            for (AuditEvent event : readAudit(ps)) {
                if (!event.prevHash().equals(expectedPrev)) {
                    return false;
                }
                if (!event.hash().equals(auditHash(event.prevHash(), event.at(), event.runId(),
                        event.actor(), event.type(), event.payload()))) {
                    return false;
                }
                expectedPrev = event.hash();
            }
            return true;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot verify audit chain", e);
        }
    }

    private List<AuditEvent> readAudit(PreparedStatement ps) throws SQLException {
        List<AuditEvent> events = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                events.add(new AuditEvent(rs.getLong("seq"), rs.getString("run_id"),
                        Instant.parse(rs.getString("at")), rs.getString("actor"),
                        rs.getString("type"), rs.getString("payload"),
                        rs.getString("prev_hash"), rs.getString("hash")));
            }
        }
        return events;
    }

    private static String auditHash(String prevHash, Instant at, String runId,
                                    String actor, String type, String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String material = prevHash + "|" + at + "|" + runId + "|" + actor + "|" + type + "|" + payload;
            return HexFormat.of().formatHex(digest.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void addColumnIfMissing(Statement statement, String table, String column, String type)
            throws SQLException {
        try (ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equals(rs.getString("name"))) {
                    return;
                }
            }
        }
        statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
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
        ps.setString(12, run.principal());
        ps.setString(13, run.initiatedBy());
        ps.setString(14, toJson(run.grants()));
        ps.setString(15, toJson(run.budget()));
        ps.setString(16, toJson(run.usage()));
    }

    private Run read(ResultSet rs) throws SQLException {
        try { return readRow(rs); } catch (JsonProcessingException e) { throw new SQLException(e); }
    }

    private Run readRow(ResultSet rs) throws SQLException, JsonProcessingException {
        int exitCode = rs.getInt("exit_code");
        boolean exitCodeNull = rs.wasNull(); // wasNull() only describes the last column read
        return new Run(
                rs.getString("id"),
                rs.getString("agent_id"),
                RunState.valueOf(rs.getString("state")),
                fromJson(rs.getString("command_json")),
                rs.getString("working_directory"),
                rs.getString("log_path"),
                exitCodeNull ? null : exitCode,
                rs.getString("failure_reason"),
                Instant.parse(rs.getString("created_at")),
                parseOrNull(rs.getString("started_at")),
                parseOrNull(rs.getString("finished_at")),
                rs.getString("principal"),
                rs.getString("initiated_by"),
                rs.getString("grants_json") == null ? List.of() : fromJson(rs.getString("grants_json")),
                rs.getString("budget_json") == null ? Run.Budget.NONE
                        : JSON.readValue(rs.getString("budget_json"), Run.Budget.class),
                rs.getString("usage_json") == null ? Run.Usage.ZERO
                        : JSON.readValue(rs.getString("usage_json"), Run.Usage.class));
    }

    private static Instant parseOrNull(String value) {
        return value == null ? null : Instant.parse(value);
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize " + value, e);
        }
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
