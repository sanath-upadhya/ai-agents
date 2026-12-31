package controlplane.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Optional OTLP/JSON trace export to a collector (Jaeger, Grafana Alloy, …).
 *
 * <p>Disabled by default: with no endpoint configured this class does
 * nothing and traces never leave the machine. Set
 * {@code CONTROL_PLANE_OTLP_ENDPOINT} (e.g.
 * {@code http://127.0.0.1:4318/v1/traces}) to enable; export is then
 * best-effort on run finish and a failed export never fails a run.
 */
public final class OtlpExporter {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String endpoint;
    private final HttpClient http;

    public OtlpExporter(String endpoint) {
        this.endpoint = endpoint == null || endpoint.isBlank() ? null : endpoint.strip();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    public boolean enabled() {
        return endpoint != null;
    }

    /** Send one run's spans. No-op when disabled; failures are swallowed by design. */
    public void export(List<Span> spans) {
        if (!enabled() || spans.isEmpty()) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(toOtlpJson(spans)))
                    .build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        } catch (RuntimeException ignored) {
            // Export is observability about observability; never break a run for it.
        }
    }

    /** OTLP/JSON {@code ExportTraceServiceRequest} for one trace. */
    public static String toOtlpJson(List<Span> spans) {
        try {
            ObjectNode root = JSON.createObjectNode();
            ArrayNode resourceSpans = root.putArray("resourceSpans");
            ObjectNode resource = resourceSpans.addObject();
            ArrayNode resourceAttrs = resource.putObject("resource").putArray("attributes");
            resourceAttrs.addObject().put("key", "service.name")
                    .putObject("value").put("stringValue", "agent-control-plane");
            ObjectNode scope = resource.putArray("scopeSpans").addObject();
            scope.putObject("scope").put("name", "control-plane");
            ArrayNode out = scope.putArray("spans");
            for (Span span : spans) {
                ObjectNode node = out.addObject();
                node.put("traceId", span.traceId());
                node.put("spanId", span.spanId());
                if (span.parentSpanId() != null) {
                    node.put("parentSpanId", span.parentSpanId());
                }
                node.put("name", span.name());
                node.put("kind", span.kind() == Span.Kind.CLIENT ? 3 : 1);
                node.put("startTimeUnixNano", String.valueOf(span.startAt().toEpochMilli() * 1_000_000L));
                InstantEnd end = new InstantEnd(span);
                node.put("endTimeUnixNano", String.valueOf(end.nanos()));
                node.putObject("status").put("code", switch (span.status()) {
                    case OK -> 1;
                    case ERROR -> 2;
                    case UNSET -> 0;
                });
                ArrayNode attrs = node.putArray("attributes");
                for (Map.Entry<String, Object> entry : span.attributes().entrySet()) {
                    ObjectNode attr = attrs.addObject().put("key", entry.getKey());
                    ObjectNode value = attr.putObject("value");
                    Object v = entry.getValue();
                    if (v instanceof Number number) {
                        if (number instanceof Double || number instanceof Float) {
                            value.put("doubleValue", number.doubleValue());
                        } else {
                            value.put("intValue", String.valueOf(number.longValue()));
                        }
                    } else if (v instanceof Boolean bool) {
                        value.put("boolValue", bool);
                    } else {
                        value.put("stringValue", String.valueOf(v));
                    }
                }
            }
            return JSON.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("cannot encode OTLP export", e);
        }
    }

    private record InstantEnd(Span span) {
        long nanos() {
            long millis = span.endAt() == null ? span.startAt().toEpochMilli()
                    : span.endAt().toEpochMilli();
            return millis * 1_000_000L;
        }
    }
}
