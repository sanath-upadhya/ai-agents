package triage.logs;

import java.util.Locale;

/** How serious a log line is. Ordered from least to most serious. */
public enum Level {
    UNKNOWN, TRACE, DEBUG, INFO, WARN, ERROR, FATAL;

    /** True if this level is at least as serious as {@code other}. */
    public boolean atLeast(Level other) {
        return compareTo(other) >= 0;
    }

    /**
     * Turns the many spellings that logging libraries use into one level.
     * Covers Java (SEVERE), Postgres (LOG, PANIC), syslog (CRIT, NOTICE) and MongoDB's
     * one-letter codes (E, W, I, F, D).
     */
    public static Level parse(String word) {
        if (word == null || word.isBlank()) {
            return UNKNOWN;
        }
        return switch (word.trim().toUpperCase(Locale.ROOT)) {
            case "TRACE" -> TRACE;
            case "DEBUG", "D", "D1", "D2", "D3", "D4", "D5" -> DEBUG;
            case "INFO", "I", "LOG", "NOTICE" -> INFO;
            case "WARN", "WARNING", "W" -> WARN;
            case "ERROR", "ERR", "SEVERE", "E" -> ERROR;
            case "FATAL", "PANIC", "CRITICAL", "CRIT", "EMERG", "ALERT", "F" -> FATAL;
            default -> UNKNOWN;
        };
    }
}
