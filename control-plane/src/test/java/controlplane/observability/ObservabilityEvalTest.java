package controlplane.observability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import controlplane.evals.EvalService;
import controlplane.observability.ObservabilityStore.EvalCase;
import controlplane.observability.ObservabilityStore.EvalRun;
import controlplane.registry.AgentManifest;
import controlplane.runs.Approval;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import controlplane.runs.RunState;
import controlplane.runs.RunStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3 acceptance: one trace per run with model/tool/approval spans (redacted),
 * metrics from durable data, eval scores stored against agent/model with
 * delta and a gate that blocks promotion, approved-model injection, eval
 * launch ingestion, trace-to-eval-case promotion, and M2 DB migration.
 */
class ObservabilityEvalTest {

    @TempDir
    Path temp;

    private static final String PLANTED = "planted-secret-value-12345";
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Fixture(RunManager manager, RunStore store, EvalService evals,
                           Path repoRoot, Path dataDir) {
    }

    private Fixture fixture() throws IOException {
        Path repoRoot = Files.createDirectories(temp.resolve("repo"));
        Path agentDir = Files.createDirectories(repoRoot.resolve("fake-agent"));
        Files.writeString(agentDir.resolve("fake.sh"), """
                #!/bin/sh
                echo "model is $FAKE_MODEL"
                echo 'CP_EVENT {"type":"turn","tokens":42,"model":"fake-model:7b","promptTokens":30,"completionTokens":12,"durationMs":250}'
                echo 'CP_EVENT {"type":"tool_call","tool":"shell","scope":"/etc"}'
                echo 'CP_EVENT {"type":"tool_result","tool":"shell","outcome":"denied: not granted"}'
                echo "CP_EVENT {\\"type\\":\\"needs_approval\\",\\"approvalId\\":\\"a1\\",\\"action\\":\\"apply_edits\\",\\"summary\\":\\"apply with $FAKE_SECRET\\",\\"details\\":\\"one file\\"}"
                while [ ! -f "$CONTROL_PLANE_APPROVALS_DIR/a1.json" ]; do sleep 0.1; done
                echo done
                """);
        AgentManifest fake = new AgentManifest(
                "fake-agent", "fake-agent", "test double", AgentManifest.Shape.PIPELINE,
                1, true, "fake-agent",
                List.of("sh", agentDir.resolve("fake.sh").toString(), "{args}"),
                List.of("FAKE_MODEL"), List.of("FAKE_SECRET"),
                List.of(new AgentManifest.Tool("apply_edits", AgentManifest.Tool.Risk.WRITE,
                        "repo/**", true)),
                "exits", new AgentManifest.Limits(100, 60, 100_000L, 100, null), "FAKE_MODEL");

        Path evalDir = Files.createDirectories(repoRoot.resolve("model-eval"));
        Files.writeString(evalDir.resolve("fake-eval.sh"), """
                #!/bin/sh
                set -- $*
                model=""; out=""
                while [ $# -gt 0 ]; do
                  case "$1" in
                    --models) model="$2"; shift 2;;
                    --out) out="$2"; shift 2;;
                    *) shift;;
                  esac
                done
                mkdir -p "$out"
                printf '{"models":[{"model":"%s","f1":0.75,"recall":0.8,"precision":0.7,"namedRecall":0.6,"highSeverityRecall":0.9,"falseAlarmsPerCleanReview":0.5,"reviews":13,"failedReviews":0}]}' "$model" > "$out/results.json"
                echo "eval done for $model"
                """);
        AgentManifest modelEval = new AgentManifest(
                "model-eval", "model-eval", "eval suite double", AgentManifest.Shape.EVAL,
                0, true, "model-eval",
                List.of("sh", evalDir.resolve("fake-eval.sh").toString(), "{args}"),
                List.of(), List.of(), List.of(), "exits",
                new AgentManifest.Limits(null, 60, null, null, null), null);

        Path dataDir = temp.resolve("data");
        RunStore store = new RunStore(dataDir.resolve("control-plane.db"));
        Map<String, String> env = Map.of("PATH", System.getenv("PATH"),
                "HOME", System.getenv("HOME"), "FAKE_SECRET", PLANTED);
        RunManager manager = new RunManager(
                Map.of("fake-agent", fake, "model-eval", modelEval), store, repoRoot, dataDir,
                new controlplane.runs.ProcessRunner(),
                java.util.concurrent.Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "test-run");
                    t.setDaemon(true);
                    return t;
                }),
                env::get);
        EvalService evals = new EvalService(manager, store, manager.observability(),
                repoRoot, dataDir, EvalService.DEFAULT_MAX_F1_DROP);
        return new Fixture(manager, store, evals, repoRoot, dataDir);
    }

    private static Run awaitTerminal(RunManager manager, String runId) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Run run = manager.find(runId).orElseThrow();
            if (run.state().isTerminal()) {
                return run;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run never finished");
    }

    private static Approval awaitApproval(RunManager manager) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            List<Approval> pending = manager.approvals(Approval.Status.PENDING);
            if (!pending.isEmpty()) {
                return pending.get(0);
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no pending approval");
    }

    private Run runFakeAgent(Fixture f) throws Exception {
        Run launched = f.manager().launch("fake-agent", List.of(),
                new RunManager.LaunchOptions("operator", null, null, List.of("FAKE_SECRET")));
        Approval approval = awaitApproval(f.manager());
        f.manager().decide(approval.id(), true, "operator", "ok");
        return awaitTerminal(f.manager(), launched.id());
    }

    @Test
    void traceHasModelToolApprovalSpansRedacted() throws Exception {
        Fixture f = fixture();
        try (RunManager manager = f.manager()) {
            Run done = runFakeAgent(f);
            assertEquals(RunState.SUCCEEDED, done.state());

            List<Span> spans = manager.trace(done.id());
            String traceId = done.id().replace("-", "");
            assertTrue(spans.stream().allMatch(s -> s.traceId().equals(traceId)),
                    "one trace per run, id derived from run id");
            Span root = spans.stream().filter(s -> s.parentSpanId() == null).findFirst().orElseThrow();
            assertEquals("run fake-agent", root.name());
            assertEquals(Span.Status.OK, root.status());
            assertNotNull(root.endAt());
            assertTrue(spans.stream().filter(s -> s != root)
                    .allMatch(s -> root.spanId().equals(s.parentSpanId())), "children parent to root");

            Span chat = spans.stream().filter(s -> s.name().startsWith("chat ")).findFirst().orElseThrow();
            assertEquals(Span.Kind.CLIENT, chat.kind());
            assertEquals("fake-model:7b", chat.attributes().get("gen_ai.request.model"));
            assertEquals(30, ((Number) chat.attributes().get("gen_ai.usage.input_tokens")).intValue());
            assertEquals(12, ((Number) chat.attributes().get("gen_ai.usage.output_tokens")).intValue());
            assertEquals(250, chat.durationMs(), "adapter-reported model latency");

            Span tool = spans.stream().filter(s -> s.name().equals("tool shell")).findFirst().orElseThrow();
            assertEquals("DENY", tool.attributes().get("policy.decision"));
            assertEquals(Span.Status.ERROR, tool.status());

            Span approval = spans.stream().filter(s -> s.name().equals("approval apply_edits"))
                    .findFirst().orElseThrow();
            assertEquals("APPROVED", approval.attributes().get("approval.decision"));
            assertTrue(((Number) approval.attributes().get("approval.wait_ms")).longValue() >= 0);
            assertFalse(String.valueOf(approval.attributes().get("approval.summary")).contains(PLANTED),
                    "planted secret redacted from span attributes");

            assertTrue(spans.stream().anyMatch(s -> s.name().equals("policy.admission")));
            for (Span span : spans) {
                assertFalse(span.attributes().toString().contains(PLANTED), span.toString());
            }
        } finally {
            f.store().close();
        }
    }

    @Test
    void metricsAggregateFromDurableData() {
        Instant t0 = Instant.parse("2026-12-31T00:00:00Z");
        Run ok = new Run("r1", "a", RunState.SUCCEEDED, List.of(), "", "", 0, null,
                t0, t0, t0.plusSeconds(10), "agent:a", "operator", List.of(),
                Run.Budget.NONE, new Run.Usage(2, 100, 3, 0));
        Run bad = new Run("r2", "a", RunState.FAILED, List.of(), "", "", 1, "boom",
                t0, t0, t0.plusSeconds(30), "agent:a", "operator", List.of(),
                Run.Budget.NONE, new Run.Usage(1, 300, 1, 0));
        Approval decided = new Approval("ap1", "r1", "a", "apply", "s", "",
                Approval.Status.APPROVED, "operator", t0, t0.plusSeconds(5), "operator", null);
        Metrics metrics = Metrics.compute(List.of(ok, bad), List.of(decided),
                Map.of("a", new long[]{3, 1}));
        Metrics.AgentMetrics a = metrics.perAgent().get("a");
        assertEquals(0.5, a.successRate());
        assertEquals(200.0, a.avgTokensPerRun());
        assertEquals(0.0, a.avgCostUsdPerRun(), "local runs cost an honest 0");
        assertEquals(20_000.0, a.avgDurationMs());
        assertEquals(5_000.0, a.avgApprovalWaitMs());
        assertEquals(0.25, a.toolDenialRate());
        assertEquals(0.5, metrics.overall().successRate());

        Metrics empty = Metrics.compute(List.of(), List.of(), Map.of());
        assertNull(empty.overall().successRate(), "no denominator, no invented rate");
        assertNull(empty.overall().toolDenialRate());
    }

    @Test
    void evalGateBlocksWorseModelAndPromoteInjectsApprovedModel() throws Exception {
        Fixture f = fixture();
        try (RunManager manager = f.manager()) {
            EvalRun baseline = f.evals().recordManual("fake-agent", "model-a:7b", 0.80, 0.8, 0.8, "operator");
            assertEquals("PASS", baseline.gate());
            assertNull(baseline.deltaF1(), "first eval has no baseline");
            f.evals().promote(baseline.id(), false, null, "operator");

            EvalRun worse = f.evals().recordManual("fake-agent", "model-b:7b", 0.70, null, null, "operator");
            assertEquals("BLOCKED", worse.gate());
            assertEquals(-0.10, worse.deltaF1(), 1e-9);
            assertEquals(baseline.id(), worse.baselineEvalId());
            assertThrows(IllegalStateException.class,
                    () -> f.evals().promote(worse.id(), false, null, "operator"));
            assertThrows(IllegalArgumentException.class,
                    () -> f.evals().promote(worse.id(), true, " ", "operator"));

            EvalRun slightlyWorse = f.evals().recordManual("fake-agent", "model-c:7b", 0.78, null, null, "operator");
            assertEquals("WARN", slightlyWorse.gate(), "small drop vs approved baseline warns");
            f.evals().promote(slightlyWorse.id(), false, null, "operator");
            assertEquals("model-c:7b", f.evals().approvedModels().get(0).model());

            // Approved model is injected via manifest modelEnv on the next run.
            Run done = runFakeAgent(f);
            String log = Files.readString(Path.of(done.logPath()));
            assertTrue(log.contains("model is model-c:7b"), log);
            assertTrue(manager.audit(done.id()).stream()
                    .anyMatch(e -> e.type().equals("model.approved_applied")));
            assertTrue(manager.verifyAudit());
        } finally {
            f.store().close();
        }
    }

    @Test
    void evalLaunchIngestsResultsJson() throws Exception {
        Fixture f = fixture();
        try (RunManager manager = f.manager()) {
            EvalRun launched = f.evals().launch("fake-agent", "candidate:7b", 1, "operator");
            assertEquals("PENDING", launched.status());
            Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
            EvalRun done = launched;
            while (Instant.now().isBefore(deadline) && "PENDING".equals(done.status())) {
                Thread.sleep(50);
                done = f.evals().eval(launched.id());
            }
            assertEquals("FINISHED", done.status());
            assertEquals(0.75, done.f1());
            assertEquals(0.8, done.recall());
            assertEquals(13, done.reviews());
            assertEquals("PASS", done.gate());
            assertEquals("launch", done.source());
        } finally {
            f.store().close();
        }
    }

    @Test
    void importResultsAndPathGuard() throws Exception {
        Fixture f = fixture();
        try (RunManager manager = f.manager()) {
            Path results = f.repoRoot().resolve("results.json");
            Files.writeString(results, """
                    {"models":[{"model":"imported:7b","f1":0.66,"recall":0.7,"precision":0.62,
                    "namedRecall":0.5,"highSeverityRecall":0.8,"falseAlarmsPerCleanReview":1.0,
                    "reviews":13,"failedReviews":1}],"skippedModels":[]}""");
            EvalRun eval = f.evals().importResults("fake-agent", "imported:7b",
                    results.toString(), "operator");
            assertEquals(0.66, eval.f1());
            assertEquals("import", eval.source());
            assertThrows(IllegalArgumentException.class, () -> f.evals().importResults(
                    "fake-agent", "imported:7b", "/etc/passwd", "operator"));
            assertThrows(IllegalArgumentException.class, () -> f.evals().importResults(
                    "fake-agent", "other:7b", results.toString(), "operator"));
        } finally {
            f.store().close();
        }
    }

    @Test
    void tracePromotionExportsScrubbedCase() throws Exception {
        Fixture f = fixture();
        try (RunManager manager = f.manager()) {
            Run done = runFakeAgent(f);
            EvalCase evalCase = f.evals().promoteTrace(done.id(),
                    "Leaked ghp_1234567890abcdefghij1234 in title", null, "operator");
            assertFalse(evalCase.title().contains("ghp_"), "secret-shaped text scrubbed");
            JsonNode caseJson = JSON.readTree(evalCase.caseJson());
            assertEquals(0, caseJson.path("expected").size(),
                    "answer key starts empty; a human fills it before model-eval use");
            Path exportDir = Path.of(evalCase.exportDir());
            assertTrue(Files.isRegularFile(exportDir.resolve("case.json")));
            assertTrue(Files.readString(exportDir.resolve("diff.patch")).contains("TODO"));
            String trace = Files.readString(exportDir.resolve("trace.json"));
            assertTrue(trace.contains("chat fake-model:7b"), trace);
            assertFalse(trace.contains(PLANTED), "planted secret scrubbed from exported trace");
            assertEquals(evalCase.id(), f.evals().evalCase(evalCase.id()).id());
            assertEquals(1, f.evals().evalCases().size());
        } finally {
            f.store().close();
        }
    }

    @Test
    void m2DatabaseMigratesInPlace() throws Exception {
        Path db = temp.resolve("old/control-plane.db");
        Files.createDirectories(db.getParent());
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE runs (id TEXT PRIMARY KEY, agent_id TEXT NOT NULL, state TEXT NOT NULL,
                        command_json TEXT NOT NULL, working_directory TEXT NOT NULL, log_path TEXT NOT NULL,
                        exit_code INTEGER, failure_reason TEXT, created_at TEXT NOT NULL,
                        started_at TEXT, finished_at TEXT)""");
            st.execute("""
                    INSERT INTO runs VALUES ('old-run', 'docs-sync', 'SUCCEEDED', '[]', '/tmp', '/tmp/log',
                        0, NULL, '2026-12-31T00:00:00Z', NULL, NULL)""");
        }
        try (RunStore store = new RunStore(db);
             ObservabilityStore observability = new ObservabilityStore(db)) {
            assertTrue(store.findById("old-run").isPresent(), "M2 rows survive migration");
            observability.insertSpan(new Span(Span.traceIdFor("old-run"), Span.newSpanId(), null,
                    "old-run", "run docs-sync", Span.Kind.INTERNAL,
                    Instant.now(), Instant.now(), Span.Status.OK, Map.of()));
            assertEquals(1, observability.spansForRun("old-run").size());
            assertTrue(observability.listEvals(null, 10).isEmpty());
        }
    }

    @Test
    void otlpExportShapeAndDisabledByDefault() {
        assertFalse(new OtlpExporter(null).enabled());
        assertFalse(new OtlpExporter("").enabled());
        Span span = new Span("a".repeat(32), "b".repeat(16), null, "run-1", "run fake-agent",
                Span.Kind.INTERNAL, Instant.parse("2026-12-31T00:00:00Z"),
                Instant.parse("2026-12-31T00:00:01Z"), Span.Status.OK,
                Map.of("gen_ai.request.model", "fake-model:7b", "gen_ai.usage.total_tokens", 42));
        String json = OtlpExporter.toOtlpJson(List.of(span));
        assertTrue(json.contains("\"traceId\":\"" + "a".repeat(32) + "\""), json);
        assertTrue(json.contains("gen_ai.request.model"), json);
        assertTrue(json.contains("\"intValue\":\"42\""), json);
        // Disabled exporter is a no-op even with spans.
        new OtlpExporter(null).export(List.of(span));
    }
}
