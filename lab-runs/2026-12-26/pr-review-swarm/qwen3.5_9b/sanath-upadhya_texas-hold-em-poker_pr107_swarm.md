## Swarm review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

**Verdict: Needs changes** (the lead agent's call)

### Summary

This PR adds auto-sit-out logic for absent players and fixes online status after tab closure. Two medium severity issues were identified: one concerning test coverage for the I'm back command that resets missed-turn counters, and another where the sit-out is called before timeout action is processed, potentially causing incorrect player states.

### Findings

#### Medium

- **Sit-out before timeout action processed**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:424`, found by correctness
  The auto-sit-out logic calls sitOutIfAway which sends a SitOut command before the Timeout action is handled, causing the player to be marked as sat out while their timeout hasn't been processed yet.
- **Missing test for I'm back command**, `backend/src/test/java/com/poker/holdem/table/TableActorTest.java:167`, found by tests
  The PR includes logic to reset missedTurns counter on 'I'm back' command (lines 420-430) but no test verifies this functionality works correctly.

### How the swarm worked

| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |
|---|---|---|---|---|---|
| Security | 0 | 0 | 0 | 0 | 41 s |
| Performance | 0 | 0 | 0 | 0 | 29 s |
| Test coverage | 1 | 1 | 0 | 0 | 53 s |
| Correctness | 1 | 1 | 0 | 0 | 41 s |

---
_Reviewed locally by 4 specialist agents and a lead agent on qwen3.5:9b (246 changed lines, 1 piece, 4 specialist requests). Small models can miss things and get things wrong; treat this as a second pair of eyes._
