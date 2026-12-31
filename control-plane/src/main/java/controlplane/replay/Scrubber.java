package controlplane.replay;

import controlplane.policy.Redactor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Second, stricter redaction pass for anything leaving the machine in a
 * public replay bundle. The M2 {@link Redactor} already removed injected
 * secret values and secret-shaped tokens before text was persisted; this
 * pass additionally removes what is merely private rather than secret:
 * home-directory and other absolute local paths, email addresses, IP
 * addresses, bearer/assignment-style credentials, and the operator's own
 * username/hostname when known.
 *
 * <p>Scrubbing is fail-closed at export time: {@link #check(String)} scans
 * the finished bundle and the exporter refuses to emit it if anything
 * leak-shaped survives, so a pattern this class forgets to rewrite still
 * cannot be published silently — it blocks the export instead.
 */
public final class Scrubber {

    /** Bump when scrub rules change, so a bundle records what cleaned it. */
    public static final int SCRUB_VERSION = 1;

    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern IPV4 = Pattern.compile(
            "\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b");
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)\\b(api[_-]?key|access[_-]?token|auth[_-]?token|password|passwd|secret|token)"
                    + "\\s*[:=]\\s*[^\\s\"',}]+");
    private static final Pattern HOME_PATH = Pattern.compile(
            "(?:/Users/|/home/)[^/\\s\"']+(?:/[^\\s\"']*)?");
    private static final Pattern WINDOWS_HOME = Pattern.compile(
            "(?i)[A-Z]:\\\\Users\\\\[^\\\\\\s\"']+(?:\\\\[^\\s\"']*)?");
    private static final Pattern LOCAL_PATH = Pattern.compile(
            "(?:/opt/|/var/|/tmp/|/private/|/etc/|/usr/local/)[^\\s\"']*");
    private static final Pattern TILDE_PATH = Pattern.compile("~[A-Za-z0-9._-]*(?:/[^\\s\"']*)");
    private static final Pattern SECRET_SHAPED = Pattern.compile(
            "(?i)(ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9]{20,}"
                    + "|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}"
                    + "|-----BEGIN [A-Z ]*PRIVATE KEY-----)");

    private final Redactor redactor;
    private final List<String> privateNames;

    /**
     * @param redactor     the run's M2 redactor (holds injected secret values)
     * @param privateNames operator username/hostname strings to strip verbatim
     */
    public Scrubber(Redactor redactor, Collection<String> privateNames) {
        this.redactor = redactor == null ? new Redactor(List.of()) : redactor;
        // "operator" is the exporter's normalized actor label, never a leak.
        this.privateNames = privateNames == null ? List.of()
                : privateNames.stream()
                        .filter(n -> n != null && n.length() >= 3
                                && !n.equalsIgnoreCase("operator"))
                        .distinct().toList();
    }

    /** Scrub one string. Null becomes empty; numbers/booleans pass through elsewhere. */
    public String scrub(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        String out = redactor.redact(text);
        out = BEARER.matcher(out).replaceAll("Bearer [redacted]");
        out = ASSIGNMENT.matcher(out).replaceAll("$1=[redacted]");
        out = EMAIL.matcher(out).replaceAll("[email]");
        out = HOME_PATH.matcher(out).replaceAll("[path]");
        out = WINDOWS_HOME.matcher(out).replaceAll("[path]");
        out = LOCAL_PATH.matcher(out).replaceAll("[path]");
        out = TILDE_PATH.matcher(out).replaceAll("[path]");
        out = IPV4.matcher(out).replaceAll("[ip]");
        for (String name : privateNames) {
            out = out.replace(name, "[redacted]");
        }
        return out;
    }

    /** Scrub any JSON-ish value: strings recursively, other scalars unchanged. */
    public Object scrubValue(Object value) {
        if (value instanceof String s) {
            return scrub(s);
        }
        if (value instanceof java.util.Map<?, ?> map) {
            java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), scrubValue(v)));
            return out;
        }
        if (value instanceof Collection<?> items) {
            return items.stream().map(this::scrubValue).toList();
        }
        return value;
    }

    /**
     * Scan a finished bundle for anything leak-shaped. Returns the list of
     * findings (empty = clean). This is the deterministic scrub-check: it
     * runs on the serialized JSON, independent of how the bundle was built.
     */
    public List<String> check(String serializedBundle) {
        List<String> findings = new ArrayList<>();
        if (serializedBundle == null) {
            return List.of("bundle is null");
        }
        checkPattern(findings, "secret-shaped token", SECRET_SHAPED, serializedBundle);
        checkPattern(findings, "email address", EMAIL, serializedBundle);
        checkPattern(findings, "IP address", IPV4, serializedBundle);
        checkPattern(findings, "bearer credential", BEARER, serializedBundle);
        checkPattern(findings, "home-directory path", HOME_PATH, serializedBundle);
        checkPattern(findings, "windows home path", WINDOWS_HOME, serializedBundle);
        checkPattern(findings, "absolute local path", LOCAL_PATH, serializedBundle);
        for (String name : privateNames) {
            if (serializedBundle.contains(name)) {
                findings.add("private name present: " + name);
            }
        }
        return findings;
    }

    private static void checkPattern(List<String> findings, String label,
                                     Pattern pattern, String text) {
        var matcher = pattern.matcher(text);
        if (matcher.find()) {
            findings.add(label + ": " + matcher.group());
        }
    }
}
