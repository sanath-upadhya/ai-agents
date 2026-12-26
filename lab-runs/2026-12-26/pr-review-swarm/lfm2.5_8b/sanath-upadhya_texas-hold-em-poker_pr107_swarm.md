## Swarm review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

**Verdict: Worth a careful look** (the lead agent's call)

### Summary

The PR resolves the issue of friends remaining online after tab closure by adding automatic sit‑out behavior, but introduces two separate problems: an O(N) iteration in TableActor.cancelNextHandTimer that could cause high CPU usage under concurrent load, and a missing propagation of the new sitOutAfterMissedTurns parameter in withClock which may lead to incorrect auto‑sit‑out thresholds. The performance concern is medium severity, while the configuration oversight is low severity. Because these issues remain after the changes, a careful review before merging is required.

### Findings

#### Medium

- **Performance issue in TableActor.cancelNextHandTimer**, `backend/src/main/java/com/poker/holdem/table/TableRuntimeProperties.java:33`, found by correctness, performance
  The method iterates over all users for each timer expiration, leading to O(N) complexity and potential high CPU usage under concurrent load.
  Also reported at: `backend/src/main/java/com/poker/holdem/table/TableActor.java`

### How the swarm worked

| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |
|---|---|---|---|---|---|
| Security | 0 | 0 | 0 | 0 | 35 s |
| Performance | 1 | 0 | 1 | 0 | 27 s |
| Test coverage | 0 | 0 | 0 | 0 | 46 s |
| Correctness | 1 | 1 | 0 | 0 | 2 min 36 s |

- The lead agent referred to 1 finding number that didn't exist or was already used; it was ignored.

---
_Reviewed locally by 4 specialist agents and a lead agent on lfm2.5:8b (246 changed lines, 1 piece, 4 specialist requests). Small models can miss things and get things wrong; treat this as a second pair of eyes._
