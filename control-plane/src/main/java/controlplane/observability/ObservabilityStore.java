package controlplane.observability;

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
import java.util.Map;
import java.util.Optional;

/**
 * M3 tables in the same SQLite file as {@code RunStore}: trace spans, eval
 * runs, promoted eval cases and approved (promoted) models. Own connection,
 * every method synchronized — same deliberately boring shape as RunStore.
 * Tables are {@code CREATE TABLE IF NOT EXISTS}, so an M2 database migrates
 * in place on open and nothing existing is touched.
 *
 * <p>Everything stored here arrives already redacted by the caller.
 */
public final class ObservabilityStore implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> ATTRS = new TypeReference<>() {
    };

    private final Connection connection;

    public ObservabilityStore(Path databaseFile) {
        try {
            if (databaseFile.getParent() != null) {
                Files.createDirectories(databaseFile.getParent());
            }
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA busy_timeout=5000");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS spans (
                            span_id TEXT PRIMARY KEY,
                            trace_id TEXT NOT NULL,
                            parent_span_id TEXT,
                            run_id TEXT NOT NULL,
                            name TEXT NOT NULL,
                            kind TEXT NOT NULL,
                            start_at TEXT NOT NULL,
                            end_at TEXT,
                            status TEXT NOT NULL,
                            attributes_json TEXT NOT NULL
                        )""");
                statement.execute("CREATE INDEX IF NOT EXISTS spans_run ON spans (run_id, start_at)");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS eval_runs (
                            id TEXT PRIMARY KEY,
                            agent_id TEXT NOT NULL,
                            model TEXT NOT NULL,
                            suite TEXT NOT NULL,
                            source TEXT NOT NULL,
                            status TEXT NOT NULL,
                            run_id TEXT,
                            results_path TEXT,
                            f1 REAL, recall REAL, precision REAL, named_recall REAL,
                            high_severity_recall REAL, false_alarms_per_clean REAL,
                            reviews INTEGER, failed_reviews INTEGER,
                            baseline_eval_id TEXT, delta_f1 REAL,
                            gate TEXT, gate_reason TEXT,
                            summary_json TEXT,
                            created_at TEXT NOT NULL,
                            finished_at TEXT
                        )""");
                statement.execute("CREATE INDEX IF NOT EXISTS eval_agent ON eval_runs (agent_id, created_at DESC)");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS approved_models (
                            agent_id TEXT PRIMARY KEY,
                            model TEXT NOT NULL,
                            eval_id TEXT,
                            promoted_by TEXT NOT NULL,
                            promoted_at TEXT NOT NULL
                        )""");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS eval_cases (
                            id TEXT PRIMARY KEY,
                            source_run_id TEXT NOT NULL,
                            agent_id TEXT NOT NULL,
                            title TEXT NOT NULL,
                            description TEXT NOT NULL,
                            case_json TEXT NOT NULL,
                            trace_json TEXT NOT NULL,
                            export_dir TEXT,
                            created_at TEXT NOT NULL,
                            created_by TEXT NOT NULL
                        )""");
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("cannot open observability store at " + databaseFile, e);
        }
    }

    // ---- Spans ----

    public synchronized void insertSpan(Span span) {
        String sql = """
                INSERT INTO spans (span_id, trace_id, parent_span_id, run_id, name, kind,
                                   start_at, end_at, status, attributes_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, span.spanId());
            ps.setString(2, span.traceId());
            ps.setString(3, span.parentSpanId());
            ps.setString(4, span.runId());
            ps.setString(5, span.name());
            ps.setString(6, span.kind().name());
            ps.setString(7, span.startAt().toString());
            ps.setString(8, span.endAt() == null ? null : span.endAt().toString());
            ps.setString(9, span.status().name());
            ps.setString(10, toJson(span.attributes()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot insert span " + span.spanId(), e);
        }
    }

    /** Close (or otherwise update) a span previously inserted open. */
    public synchronized void updateSpan(Span span) {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE spans SET end_at = ?, status = ?, attributes_json = ? WHERE span_id = ?")) {
            ps.setString(1, span.endAt() == null ? null : span.endAt().toString());
            ps.setString(2, span.status().name());
            ps.setString(3, toJson(span.attributes()));
            ps.setString(4, span.spanId());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot update span " + span.spanId(), e);
        }
    }

    /** A run's trace, oldest span first: the timeline. */
    public synchronized List<Span> spansForRun(String runId) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM spans WHERE run_id = ? ORDER BY start_at ASC, span_id ASC")) {
            ps.setString(1, runId);
            List<Span> spans = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    spans.add(new Span(
                            rs.getString("trace_id"), rs.getString("span_id"),
                            rs.getString("parent_span_id"), rs.getString("run_id"),
                            rs.getString("name"), Span.Kind.valueOf(rs.getString("kind")),
                            Instant.parse(rs.getString("start_at")),
                            rs.getString("end_at") == null ? null : Instant.parse(rs.getString("end_at")),
                            Span.Status.valueOf(rs.getString("status")),
                            JSON.readValue(rs.getString("attributes_json"), ATTRS)));
                }
            }
            return spans;
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("cannot read spans for run " + runId, e);
        }
    }

    /** Close spans a previous process left open (orphaned runs). Returns how many. */
    public synchronized int closeOpenSpans(Instant now, String reason) {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE spans SET end_at = ?, status = 'ERROR' WHERE end_at IS NULL")) {
            ps.setString(1, now.toString());
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot close open spans (" + reason + ")", e);
        }
    }

    // ---- Eval runs ----

    /**
     * One eval of one model for one agent. {@code source} is how the scores
     * arrived: {@code launch} (plane ran model-eval), {@code import} (an
     * existing results.json) or {@code manual} (scores recorded directly).
     * {@code gate} is PASS, WARN, BLOCKED or null while pending.
     */
    public record EvalRun(
            String id, String agentId, String model, String suite, String source, String status,
            String runId, String resultsPath,
            Double f1, Double recall, Double precision, Double namedRecall,
            Double highSeverityRecall, Double falseAlarmsPerClean,
            Integer reviews, Integer failedReviews,
            String baselineEvalId, Double deltaF1, String gate, String gateReason,
            String summaryJson, Instant createdAt, Instant finishedAt) {
    }

    public synchronized void insertEval(EvalRun eval) {
        String sql = """
                INSERT INTO eval_runs (id, agent_id, model, suite, source, status, run_id, results_path,
                    f1, recall, precision, named_recall, high_severity_recall, false_alarms_per_clean,
                    reviews, failed_reviews, baseline_eval_id, delta_f1, gate, gate_reason,
                    summary_json, created_at, finished_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            bindEval(ps, eval);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot insert eval " + eval.id(), e);
        }
    }

    public synchronized void updateEval(EvalRun eval) {
        String sql = """
                UPDATE eval_runs SET agent_id = ?, model = ?, suite = ?, source = ?, status = ?,
                    run_id = ?, results_path = ?, f1 = ?, recall = ?, precision = ?, named_recall = ?,
                    high_severity_recall = ?, false_alarms_per_clean = ?, reviews = ?, failed_reviews = ?,
                    baseline_eval_id = ?, delta_f1 = ?, gate = ?, gate_reason = ?, summary_json = ?,
                    created_at = ?, finished_at = ?
                WHERE id = ?""";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            bindEvalFields(ps, eval, 1);
            ps.setString(23, eval.id());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot update eval " + eval.id(), e);
        }
    }

    private void bindEval(PreparedStatement ps, EvalRun e) throws SQLException {
        ps.setString(1, e.id());
        bindEvalFields(ps, e, 2);
    }

    private void bindEvalFields(PreparedStatement ps, EvalRun e, int i) throws SQLException {
        ps.setString(i++, e.agentId());
        ps.setString(i++, e.model());
        ps.setString(i++, e.suite());
        ps.setString(i++, e.source());
        ps.setString(i++, e.status());
        ps.setString(i++, e.runId());
        ps.setString(i++, e.resultsPath());
        setDouble(ps, i++, e.f1());
        setDouble(ps, i++, e.recall());
        setDouble(ps, i++, e.precision());
        setDouble(ps, i++, e.namedRecall());
        setDouble(ps, i++, e.highSeverityRecall());
        setDouble(ps, i++, e.falseAlarmsPerClean());
        setInt(ps, i++, e.reviews());
        setInt(ps, i++, e.failedReviews());
        ps.setString(i++, e.baselineEvalId());
        setDouble(ps, i++, e.deltaF1());
        ps.setString(i++, e.gate());
        ps.setString(i++, e.gateReason());
        ps.setString(i++, e.summaryJson());
        ps.setString(i++, e.createdAt().toString());
        ps.setString(i, e.finishedAt() == null ? null : e.finishedAt().toString());
    }

    public synchronized Optional<EvalRun> findEval(String id) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM eval_runs WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readEval(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read eval " + id, e);
        }
    }

    public synchronized Optional<EvalRun> findEvalByRunId(String runId) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM eval_runs WHERE run_id = ? ORDER BY created_at DESC LIMIT 1")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readEval(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read eval for run " + runId, e);
        }
    }

    /** Most recent first; {@code agentId} null means all agents. */
    public synchronized List<EvalRun> listEvals(String agentId, int limit) {
        String sql = agentId == null
                ? "SELECT * FROM eval_runs ORDER BY created_at DESC, id DESC LIMIT ?"
                : "SELECT * FROM eval_runs WHERE agent_id = ? ORDER BY created_at DESC, id DESC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (agentId == null) {
                ps.setInt(1, limit);
            } else {
                ps.setString(1, agentId);
                ps.setInt(2, limit);
            }
            List<EvalRun> evals = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    evals.add(readEval(rs));
                }
            }
            return evals;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot list evals", e);
        }
    }

    private EvalRun readEval(ResultSet rs) throws SQLException {
        return new EvalRun(
                rs.getString("id"), rs.getString("agent_id"), rs.getString("model"),
                rs.getString("suite"), rs.getString("source"), rs.getString("status"),
                rs.getString("run_id"), rs.getString("results_path"),
                getDouble(rs, "f1"), getDouble(rs, "recall"), getDouble(rs, "precision"),
                getDouble(rs, "named_recall"), getDouble(rs, "high_severity_recall"),
                getDouble(rs, "false_alarms_per_clean"),
                getInt(rs, "reviews"), getInt(rs, "failed_reviews"),
                rs.getString("baseline_eval_id"), getDouble(rs, "delta_f1"),
                rs.getString("gate"), rs.getString("gate_reason"), rs.getString("summary_json"),
                Instant.parse(rs.getString("created_at")),
                rs.getString("finished_at") == null ? null : Instant.parse(rs.getString("finished_at")));
    }

    // ---- Approved (promoted) models ----

    /** The model version approved as an agent's default, and the eval that earned it. */
    public record ApprovedModel(String agentId, String model, String evalId,
                                String promotedBy, Instant promotedAt) {
    }

    public synchronized void approveModel(ApprovedModel approved) {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO approved_models (agent_id, model, eval_id, promoted_by, promoted_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(agent_id) DO UPDATE SET model = excluded.model, eval_id = excluded.eval_id,
                    promoted_by = excluded.promoted_by, promoted_at = excluded.promoted_at""")) {
            ps.setString(1, approved.agentId());
            ps.setString(2, approved.model());
            ps.setString(3, approved.evalId());
            ps.setString(4, approved.promotedBy());
            ps.setString(5, approved.promotedAt().toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot approve model for " + approved.agentId(), e);
        }
    }

    public synchronized Optional<ApprovedModel> approvedModel(String agentId) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM approved_models WHERE agent_id = ?")) {
            ps.setString(1, agentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readApproved(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read approved model for " + agentId, e);
        }
    }

    public synchronized List<ApprovedModel> approvedModels() {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM approved_models ORDER BY agent_id")) {
            List<ApprovedModel> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(readApproved(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot list approved models", e);
        }
    }

    private ApprovedModel readApproved(ResultSet rs) throws SQLException {
        return new ApprovedModel(rs.getString("agent_id"), rs.getString("model"),
                rs.getString("eval_id"), rs.getString("promoted_by"),
                Instant.parse(rs.getString("promoted_at")));
    }

    // ---- Promoted eval cases ----

    /** A run/trace promoted to a draft eval case, scrubbed before storing. */
    public record EvalCase(String id, String sourceRunId, String agentId, String title,
                           String description, String caseJson, String traceJson,
                           String exportDir, Instant createdAt, String createdBy) {
    }

    public synchronized void insertEvalCase(EvalCase evalCase) {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO eval_cases (id, source_run_id, agent_id, title, description,
                                        case_json, trace_json, export_dir, created_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, evalCase.id());
            ps.setString(2, evalCase.sourceRunId());
            ps.setString(3, evalCase.agentId());
            ps.setString(4, evalCase.title());
            ps.setString(5, evalCase.description());
            ps.setString(6, evalCase.caseJson());
            ps.setString(7, evalCase.traceJson());
            ps.setString(8, evalCase.exportDir());
            ps.setString(9, evalCase.createdAt().toString());
            ps.setString(10, evalCase.createdBy());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("cannot insert eval case " + evalCase.id(), e);
        }
    }

    public synchronized Optional<EvalCase> findEvalCase(String id) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM eval_cases WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(readEvalCase(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot read eval case " + id, e);
        }
    }

    public synchronized List<EvalCase> listEvalCases(int limit) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM eval_cases ORDER BY created_at DESC, id DESC LIMIT ?")) {
            ps.setInt(1, limit);
            List<EvalCase> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(readEvalCase(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("cannot list eval cases", e);
        }
    }

    private EvalCase readEvalCase(ResultSet rs) throws SQLException {
        return new EvalCase(rs.getString("id"), rs.getString("source_run_id"), rs.getString("agent_id"),
                rs.getString("title"), rs.getString("description"), rs.getString("case_json"),
                rs.getString("trace_json"), rs.getString("export_dir"),
                Instant.parse(rs.getString("created_at")), rs.getString("created_by"));
    }

    private static void setDouble(PreparedStatement ps, int i, Double value) throws SQLException {
        if (value == null) {
            ps.setObject(i, null);
        } else {
            ps.setDouble(i, value);
        }
    }

    private static void setInt(PreparedStatement ps, int i, Integer value) throws SQLException {
        if (value == null) {
            ps.setObject(i, null);
        } else {
            ps.setInt(i, value);
        }
    }

    private static Double getDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer getInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException("cannot serialize " + value, e);
        }
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new UncheckedIOException(new IOException("cannot close observability store", e));
        }
    }
}
