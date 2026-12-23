package triage.report;

import java.util.List;

/**
 * The finished triage report, after the program has checked the model's answer.
 *
 * @param summary    what happened, in a few sentences
 * @param rootCause  the most likely root cause
 * @param confidence high, medium or low (lowered to low when no cited line could be checked)
 * @param evidence   cited log lines that exist, quoted from the logs themselves
 * @param timeline   key moments, in order
 * @param fixSteps   steps for a person to take; the agent never runs them
 * @param nextChecks what the logs couldn't answer
 * @param notes      what the program noticed: dropped citations, steps used, secrets masked
 * @param complete   false if the model never handed in a proper report
 */
public record Report(String summary, String rootCause, String confidence, List<Evidence> evidence,
                     List<String> timeline, List<String> fixSteps, List<String> nextChecks,
                     List<String> notes, boolean complete) {
}
