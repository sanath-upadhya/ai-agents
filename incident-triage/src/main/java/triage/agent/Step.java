package triage.agent;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One thing that happened during the investigation, kept for the trace file.
 *
 * @param number   which model call this was (1, 2, ...)
 * @param thinking the model's reasoning before it acted, if any
 * @param text     anything it wrote as plain text
 * @param tool     the tool it called, or null
 * @param args     the tool's arguments, or null
 * @param result   what the tool answered, or null
 */
public record Step(int number, String thinking, String text, String tool, JsonNode args, String result) {
}
