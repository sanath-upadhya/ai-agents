package triage.report;

import triage.logs.LogLine;

/**
 * One log line the model cited, and what it says the line shows.
 *
 * @param line         the real line, looked up by its number (never the model's copy of it)
 * @param why          the model's reason for citing it
 * @param seenByModel  false if the number exists but the model was never shown that line,
 *                     so the citation may be a lucky guess: check it by hand
 */
public record Evidence(LogLine line, String why, boolean seenByModel) {
}
