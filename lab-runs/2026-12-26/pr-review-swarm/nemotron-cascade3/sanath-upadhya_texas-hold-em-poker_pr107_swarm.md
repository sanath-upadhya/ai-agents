## Swarm review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

**Verdict: Needs changes** (the lead agent's call)

### Summary

The PR makes the table WebSocket the sole freshness source for online table presence and adds a sit-out-after-missed-turns auto sit-out, while adding Presence SQL, a socket touch handler, and a new property. The main risks are an unchecked reset of missedTurns on Act/SitIn/StandUp that could let an authenticated client reset another player's count if the command deserialization is client-controlled, and several untested edge cases: sit-out-after-missed-turns values of 0 and 1, reset via StandUp or SitIn, re-entry after sit-out, and non-ping socket messages touching presence. These issues warrant fixing before merge because they affect player availability and the reliability of the new auto sit-out behavior.

### Findings

#### Medium

- **sit-out-after-missed-turns values 0 and 1 not tested**, `backend/src/test/java/com/poker/holdem/table/TableActorTest.java:167`, found by tests
  The property defaults to 2 and tests only cover the default and acting reset; add test cases for sit-out-after-missed-turns=0 and 1 to verify the documented 0=never and 1-turn behavior.
- **StandUp and SitIn reset of missedTurns not tested**, `backend/src/test/java/com/poker/holdem/table/TableActorTest.java:199`, found by tests
  The new code clears missedTurns on SitIn and StandUp to restart the count, but only acting is tested; add tests verifying these resets restart the missed-turn count.

#### Low

- **missedTurns reset on Act/SitIn/StandUp without authorization check**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:293`, found by security
  In the new handle switch, missedTurns.remove(command.playerId()) runs without verifying the sender is the seated player; if command deserialization allows client-set playerId, an authenticated participant could reset another player's missed-turn counter and bypass auto sit-out. Confirm whether playerId is server-set or client-controlled and enforce authorization before resetting.
- **Non-ping socket messages not tested to touch the user**, `backend/src/test/java/com/poker/holdem/table/api/TableSocketPresenceTest.java:39`, found by tests
  Only socket opening and ping messages are verified to update last seen, yet the PR states all socket messages touch the user; add tests for non-ping message types such as chat and commands to confirm presence is touched.

### How the swarm worked

| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |
|---|---|---|---|---|---|
| Security | 1 | 1 | 0 | 0 | 4 min 33 s |
| Performance (1 piece failed) | 0 | 0 | 0 | 0 | 9 min 05 s |
| Test coverage | 3 | 3 | 0 | 0 | 3 min 41 s |
| Correctness | 0 | 0 | 0 | 0 | 11 min 14 s |

### Problems while reviewing

- The Performance agent, the whole PR answered in an unexpected format. Its raw answer:
  The diff does not introduce any obvious performance problems:
  
  - The new `Presence.of` conditions filter on `last_seen_at` (already written at most once/min) for at most ~200 friends; the `IN` clause uses the primary key, so no full‑table scan.
  - The `touch` call in `TableSocketHandler` is throttled to once per minute per user, so database writes are bounded.
  - The `missedTurns` map and `sitOutIfAway` logic are in‑memory and O(1) on at most 9 players per table.
  - No loops with database calls are added, and no missing indexes are introduced by the change (the queries already existed with similar correlation and cardinality).
  
  No performance issues are present in the provided diff.

---
_Reviewed locally by 4 specialist agents and a lead agent on nemotron-cascade3 (246 changed lines, 1 piece, 4 specialist requests). Small models can miss things and get things wrong; treat this as a second pair of eyes._
