## Swarm review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

**Verdict: Worth a careful look** (the lead agent's call)

### Summary

This PR fixes two presence-related issues: players appearing online after closing their tab (by adding a last-seen freshness check to the presence SQL query), and auto-sitting-out players who miss consecutive turns (a new counter in TableActor with a configurable limit). The SQL changes use parameterized queries and add index-friendly conditions, and the presence touch calls are throttled, so no security or performance concerns were raised. The main risks are untested branches in the auto-sit-out logic (the SitIn recovery path, the disabled-configuration guard, and multi-street accumulation within a hand) and a minor ordering concern where a SitOut that throws would skip the subsequent Timeout callback, potentially leaving a turn unhandled. Overall the change is well-structured and low-risk, but the missing tests for the recovery and disabled paths are worth closing before merge.

### Findings

#### Medium

- **SitIn recovery path untested**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:295`, found by tests
  The SitIn case that removes the player's entry from missedTurns (the 'I'm back' recovery after auto-sit-out) has no test. A regression dropping this case would silently re-sit-out a returning player on their next timeout. Add a test that sats a player out, then sends SitIn and verifies the counter is cleared.
- **Disabled sit-out (limit=0) untested**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:420`, found by tests
  The guard 'limit <= 0' that disables auto sit-out entirely when the property is 0 is not covered by any test. A regression changing it to '< 0' or removing the guard would go unnoticed. Add a test constructing a TableActor with sitOutAfterMissedTurns=0 and asserting no SitOut event is ever emitted.

#### Low

- **StandUp counter reset untested**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:296`, found by tests
  The Command.StandUp case at line 296 removes the player from missedTurns, mirroring the already-tested Act case, but no test exercises a player who stands up after missed turns and then sits back in. Low risk since the path is structurally identical to Act, but it is a distinct branch.
- **Multi-street timeout accumulation untested**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:406`, found by tests
  The missedTurns counter accumulates across betting rounds within a single hand (flop + turn = 2 missed), but existing tests only span separate hands. A future refactor that resets the counter between streets would not be caught. A test timing out a player on two consecutive streets within one hand would close this gap.
- **Counter incremented before isSittingOut guard**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:418`, found by correctness
  missedTurns.merge is called before the isSittingOut check, so a sitting-out player's counter grows if a stray timer fires. In practice this is harmless because sitting-out players are not scheduled, but moving the isSittingOut check before the merge would be cleaner and prevent unbounded growth in edge cases.
- **SitOut-then-Timeout ordering can skip Timeout**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:424`, found by correctness
  sitOutIfAway calls handle(SitOut) immediately before handle(Timeout) in the timer callback. If SitOut throws (e.g. the engine rejects it due to a state change between scheduling and firing), the Timeout is never executed and the turn is left unhandled. Wrap the SitOut in a try/catch or verify the engine treats an unexpected SitOut as a no-op.

<details>
<summary>Dropped by the lead agent (1)</summary>

- [security, low] Player identifier in log message, `backend/src/main/java/com/poker/holdem/table/TableActor.java:423`: Logging a UUID (playerId, tableId) at info level is standard operational practice and not a security concern; UUIDs are not personally identifying and the security agent itself rates this as trivial. ...

</details>

### How the swarm worked

| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |
|---|---|---|---|---|---|
| Security | 1 | 0 | 0 | 1 | 2 min 33 s |
| Performance | 0 | 0 | 0 | 0 | 1 min 38 s |
| Test coverage | 4 | 4 | 0 | 0 | 3 min 28 s |
| Correctness | 2 | 2 | 0 | 0 | 8 min 55 s |

---
_Reviewed locally by 4 specialist agents and a lead agent on qwen3.8:27b (246 changed lines, 1 piece, 4 specialist requests). Small models can miss things and get things wrong; treat this as a second pair of eyes._
