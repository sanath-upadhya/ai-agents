package controlplane.policy;

import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Removes secret values from text before it is persisted or shown. The
 * control plane holds injected secret values in memory only, for exactly
 * this purpose and for handing to the one child process that requested
 * them; they are never written to the database, audit log, run log or UI.
 * Pattern redaction is a second net for secret-shaped text the plane was
 * never handed (a token an agent printed from somewhere else).
 */
public final class Redactor {

    private static final Pattern SECRET_SHAPED = Pattern.compile(
            "(?i)(ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9]{20,}"
                    + "|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}"
                    + "|-----BEGIN [A-Z ]*PRIVATE KEY-----)");

    private final java.util.List<String> values;

    public Redactor(Collection<String> secretValues) {
        this.values = secretValues == null ? java.util.List.of()
                : secretValues.stream().filter(v -> v != null && v.length() >= 4).toList();
    }

    public String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        String out = text;
        for (String value : values) {
            out = out.replace(value, "[redacted]");
        }
        return SECRET_SHAPED.matcher(out).replaceAll("[redacted]");
    }
}
