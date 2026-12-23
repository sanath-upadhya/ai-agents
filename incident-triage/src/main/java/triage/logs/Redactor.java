package triage.logs;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks secrets and personal details in log lines before anything else sees them.
 *
 * The model runs on your own Mac, so nothing leaves the computer either way. This is for
 * the report: you may paste it into a ticket or a chat, and a log line quoted as evidence
 * shouldn't carry a database password or a player's email with it.
 *
 * These are patterns, so they catch the common shapes, not every secret. Read a report
 * before you share it.
 */
public final class Redactor {

    public static final String MASK = "[REDACTED]";

    private record Rule(Pattern pattern, String replacement) {
    }

    private static final List<Rule> RULES = List.of(
            // A whole private key line.
            new Rule(Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----.*"), MASK),
            // user:password@ inside a URL, like postgres://app:hunter2@db:5432/holdem
            new Rule(Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]*://[^/\\s:@]+:)[^@\\s/]+@"), "$1" + MASK + "@"),
            // Authorization headers and bearer tokens.
            new Rule(Pattern.compile("(?i)(authorization\"?\\s*[:=]\\s*\"?(?:bearer|basic|token)\\s+)[^\\s\",]+"), "$1" + MASK),
            new Rule(Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/-]{8,}=*"), "$1" + MASK),
            // key=value or "key": "value" where the key names a secret.
            new Rule(Pattern.compile("(?i)((?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|client[_-]?secret|private[_-]?key)\"?\\s*[:=]\\s*\"?)(?!\\[REDACTED\\])([^\\s\"',;&}]+)"), "$1" + MASK),
            // Well-known token shapes.
            new Rule(Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"), MASK),
            new Rule(Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"), MASK),
            new Rule(Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{20,}\\b"), MASK),
            new Rule(Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{20,}\\b"), MASK),
            new Rule(Pattern.compile("\\bsk-[A-Za-z0-9_-]{20,}\\b"), MASK),
            // Email addresses (players, users): not secret, but personal.
            new Rule(Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"), "[EMAIL]"));

    private int masked;

    /** Returns the line with secrets masked, and counts how many were found. */
    public String redact(String line) {
        String out = line;
        for (Rule rule : RULES) {
            Matcher m = rule.pattern().matcher(out);
            StringBuilder sb = new StringBuilder();
            int found = 0;
            while (m.find()) {
                found++;
                m.appendReplacement(sb, rule.replacement());
            }
            if (found > 0) {
                m.appendTail(sb);
                out = sb.toString();
                masked += found;
            }
        }
        return out;
    }

    /** How many secrets or emails were masked so far. */
    public int maskedCount() {
        return masked;
    }
}
