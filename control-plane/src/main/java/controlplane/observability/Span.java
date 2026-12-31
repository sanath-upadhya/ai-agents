package controlplane.observability;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One span in a run's trace, shaped after OpenTelemetry: 32-hex trace id,
 * 16-hex span id, optional parent, kind, status, timestamps and attributes.
 *
 * <p>M3 deliberately does not take the OpenTelemetry SDK as a dependency.
 * The plane is a localhost tool with an embedded SQLite store; the SDK plus
 * an exporter would be its heaviest dependency by far, and the timeline the
 * operator actually reads is rendered from this store either way. The span
 * model stays OTel-compatible — GenAI semantic-convention attribute names
 * ({@code gen_ai.request.model}, {@code gen_ai.usage.input_tokens}, …) — and
 * {@link OtlpExporter} can emit OTLP/JSON to a collector when one is
 * configured. Nothing is exported by default.
 *
 * <p>Attributes are redacted before a span is stored (see RunManager):
 * secret values and secret-shaped text never reach the trace store, and raw
 * prompts are not recorded at all.
 */
public record Span(
        String traceId, String spanId, String parentSpanId, String runId,
        String name, Kind kind, Instant startAt, Instant endAt, Status status,
        Map<String, Object> attributes) {

    public enum Kind { INTERNAL, CLIENT }

    public enum Status { UNSET, OK, ERROR }

    public Span {
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        status = status == null ? Status.UNSET : status;
        kind = kind == null ? Kind.INTERNAL : kind;
    }

    /** Trace id for a run: the run UUID as 32 hex chars, so ids correlate by eye. */
    public static String traceIdFor(String runId) {
        return runId.replace("-", "").toLowerCase();
    }

    public static String newSpanId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public Span ended(Instant when, Status nextStatus, Map<String, Object> extraAttributes) {
        Map<String, Object> merged = new LinkedHashMap<>(attributes);
        if (extraAttributes != null) {
            merged.putAll(extraAttributes);
        }
        return new Span(traceId, spanId, parentSpanId, runId, name, kind,
                startAt, when, nextStatus, merged);
    }

    public Long durationMs() {
        return endAt == null ? null : Math.max(0, endAt.toEpochMilli() - startAt.toEpochMilli());
    }
}
