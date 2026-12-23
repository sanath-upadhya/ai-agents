package swarm.review;

import swarm.agents.Specialist;
import swarm.github.PullRequest;

import java.util.List;
import java.util.Map;

/**
 * The finished review of a whole PR by the swarm.
 *
 * @param leadDecided true when the lead agent merged and judged the findings; false when
 *                    code did it (--no-lead, or the lead couldn't finish)
 * @param notes       things worth knowing about how the review was put together
 * @param problems    things that went wrong while reviewing
 * @param thinking    each agent's reasoning, labelled ("Security agent, the whole PR", "Lead agent")
 */
public record SwarmReview(
        PullRequest pr,
        String specialistModel,
        String leadModel,
        List<Specialist> agents,
        String summary,
        Verdict verdict,
        boolean leadDecided,
        List<MergedFinding> findings,
        List<DroppedFinding> dropped,
        List<AgentStats> stats,
        int pieces,
        int reviewedLines,
        int requests,
        int failedRequests,
        List<String> skippedFiles,
        List<String> notes,
        List<String> problems,
        Map<String, String> thinking) {

    /** True when no specialist managed to review anything, so there is nothing worth posting. */
    public boolean nothingReviewed() {
        return requests == 0 || failedRequests >= requests;
    }
}
