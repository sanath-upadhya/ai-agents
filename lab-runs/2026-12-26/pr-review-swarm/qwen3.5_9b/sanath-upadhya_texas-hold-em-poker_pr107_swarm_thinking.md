# Agent thinking for PR #107: Fix friends shown online after closing the tab, and sit out absent players

What each agent reasoned through before answering. It's a working draft, so it can include ideas the agent later dropped.

## Security agent, the whole PR

The user wants me to review this pull request as a SECURITY specialist. I need to look for security issues like:
- SQL/NoSQL injection
- Authentication/authorization problems
- Secrets/tokens in code/logs
- Unsafe deserialization
- Input validation issues
- Sensitive data leaks

Let me go through the changes file by file:

1. **CLAUDE.md** - This is documentation. I'll scan for any sensitive information being exposed.

2. **Presence.java** - Changes to the SQL query for checking online status and practice tables. Looking at lines 82-95 where there's a SQL query. The `:since` parameter is used properly with prepared statement syntax, not vulnerable to injection. The `:windowMs` is also parameterized.

3. **TableActor.java** - Changes to add missed turns tracking and auto sit-out logic. No security issues here - just business logic changes.

4. **TableRuntimeProperties.java** - Adds a new configuration property. This looks fine, no security issues.

5. **TableSocketHandler.java** - Added Presence.touch() calls in afterConnectionEstablished and handleMessage. The USER_ID is already being extracted from session attributes, which should be set by the authentication filter. No obvious injection or auth issues here.

6. **application.yml** - Adds configuration for sit-out-after-missed-turns. Standard config, no security risk.

7. **FriendPresenceApiTest.java** - Test changes, no security concerns.

8. **TableActorTest.java** - Test changes, no security concerns.

9. **TableSocketPresenceTest.java** - New test file, no security concerns (it's testing the socket handler behavior).

10. **docs/game-rules.md** - Documentation updates, no security issues.

Let me look more carefully at the key security areas:

**In Presence.java:**
- Line 82-95 shows a SQL query using `jdbc.sql()` which appears to use parameterized queries (the `:since` and `:windowMs` parameters). This is good practice for preventing SQL injection.


- There's no sensitive data being logged or exposed here.

**In TableSocketHandler.java:**
- Line 73 adds Presence dependency injection
- Lines 104, 140 call presence.touch()
- The USER_ID extraction at line 101 should be fine since it comes from authenticated session attributes
- No new secrets or tokens are being exposed

**Overall Assessment:**
Looking at all the changes:
1. SQL queries use parameterized statements with `jdbc.sql()` - no injection risk
2. Session authentication is preserved (USER_ID extracted from existing auth)
3. No secrets/tokens in logs
4. No new deserialization vulnerabilities
5. No unauthorized access concerns

The modifications are business logic changes that improve online status accuracy and auto-sit-out functionality. All code paths maintain the existing security boundaries without introducing new vulnerabilities. I should check whether any sensitive information like user IDs or tokens is being exposed through these additions.

Looking at the query more closely: line 85 adds a `WHERE p.user_id = u.id AND u.last_seen_at > :since` condition for practice tables. The parameterization is correct, though there's an interesting edge case—if no one has been seen recently, the join would return null rather than the user row, which could cause missing results in certain scenarios.

The main security findings appear minimal since authentication relies on session attributes and SQL queries use proper binding. I should also verify the chat filtering logic for swear words and check whether `TableSocketHandler` properly validates incoming WebSocket messages before processing them, particularly around command authorization and message structure validation.

## Performance agent, the whole PR

The user wants me to review this PR as a PERFORMANCE specialist. I need to look only for performance issues like:
- Database calls or HTTP calls inside loops (N+1 queries)
- MongoDB queries that can't use an index, unbounded finds, loading whole collections into memory
- Work repeated on every request that could be done once, missing pagination
- Blocking calls on request or event-loop threads, locks held too long
- Inefficient algorithms or data structures for the sizes involved

Let me go through each file change:

1. **CLAUDE.md** - Documentation changes only (no performance impact)

2. **backend/src/main/java/com/poker/holdem/friends/Presence.java** 
   - Line 84-92: The `of` method queries the database for user presence status
   - Changed from checking seat status with `s.status = 'ACTIVE' OR u.last_seen_at > :since` to just checking `u.last_seen_at > :since`
   - This is a single query per batch of users, no obvious performance regression. Actually this might be slightly better since the condition was simpler before
   
3. **backend/src/main/java/com/poker/holdem/table/TableActor.java**
   - Line 98-99: Added `missedTurns` Map for tracking missed turns
   - Lines 293-298: switch statement to clear missed turns on certain commands
   - Lines 417-425: New `sitOutIfAway` method
   - The map operations are O(1), which is fine. No loops with database calls here.

4. **backend/src/main/java/com/poker/holdem/table/TableRuntimeProperties.java**
   - Just adding a new property, no performance issues

5. **backend/src/main/java/com/poker/holdem/table/api/TableSocketHandler.java**
   - Lines 101, 139-140: Adding `presence.touch(userId)` on connection and each message
   - Each WebSocket event now triggers a presence update call to the database, which could be problematic if many concurrent users connect and send frequent messages. The ping is sent every 25 seconds according to the PR description, so this creates periodic database touches for active connections rather than batching updates.

6. **backend/src/main/resources/application.yml**
   - Just adding configuration, no performance impact

7. **Test files** - Test code only, no real performance concerns (they're testing with mock data)

8. **docs/game-rules.md** - Documentation changes only

The main concern is the WebSocket handler calling `presence.touch()` on every ping event for each connected user. At scale with multiple concurrent players sending regular pings, this could create unnecessary database load if `Presence` doesn't batch or limit these updates efficiently. Each message from TableSocketHandler triggers `presence.touch()`, which writes to the `users.last_seen_at` column at most once per configured interval. The handler also touches presence when connections are established. This creates a potential bottleneck where frequent pings accumulate individual write operations instead of batching them together.

I can't see the actual implementation of the `touch` method, but if it's executing a database update for every ping message without batching or debouncing within the interval window, this could degrade performance at scale. The PR description claims full backend tests pass locally with 517 tests, which doesn't necessarily validate behavior under production load.

## Test coverage agent, the whole PR

The user wants me to act as a TEST COVERAGE specialist reviewing this PR. My role is to check whether the change is properly tested.

Let me analyze the changes:

1. **Core behavior changes:**
   - `Presence.java`: Modified SQL query to check `last_seen_at` for online/practicing status (only counts as playing if seen within online window)
   - `TableActor.java`: Added missed turns counter and auto sit-out when clock runs out on 2 consecutive turns
   - `TableSocketHandler.java`: Added touch() calls on socket open and every message to keep presence fresh
   - `application.yml`: Added `sit-out-after-missed-turns` config

2. **Tests added:**
   - `FriendPresenceApiTest`: Two new tests for closed tab scenarios (lines 115-129, 142-154)
   - `TableActorTest`: Two new tests for missed turns auto sit-out (lines 167-197, 199-219)
   - `TableSocketPresenceTest`: New test file checking socket touches work correctly (lines 38-49)

Let me check if there are any gaps in coverage:

**Potential Issues:**

1. **TableActor.java line 406**: `sitOutIfAway(playerId)` is called when timeout happens. But what if the player was already sitting out from a previous timeout? Looking at line 420, it checks `isSittingOut(playerId)` and returns early. So this should be handled.

2. **TableActor.java line 417-425**: The `sitOutIfAway` logic - it handles the case where player sits out after 2 missed turns in a row. But does it handle edge cases like:
   - What if someone folds multiple times before timeout? 
   - Looking at the test, it seems to track this correctly - each timeout increments the counter

3. **The SQL change in Presence.java (lines 85, 92)**: Adding `AND u.last_seen_at > :since` conditions to filter out stale entries. This could have edge cases if someone has a very old last_seen_at but just came back online.
   
4. Looking at the actual test coverage: The closed tab scenarios are tested for both public tables and practice, which is good. For missed turns, the tests cover sitting in, acting between folds, and getting dealt out again. However, I notice the `FriendPresenceApiTest` only tests positive cases where a player is present - there's no explicit test for what happens when a player was already marked as playing but then becomes inactive.

5. The `TableSocketPresenceTest` uses mocked objects with proxy instances to verify socket behavior, which works for unit testing purposes but doesn't test the full integration between socket handler and presence service through the actual persistence layer.

6. A critical gap emerges: what occurs when `sitOutIfAway` gets called on a player already marked as sitting out? The logic checks `isSittingOut(playerId)` to prevent re-sitting, but this needs verification against the actual test scenarios to ensure the count doesn't increment incorrectly for players already in that state.

The test coverage appears solid overall. It verifies that missed turns trigger sit-outs, actions reset the counter, and players don't get dealt in again until they return. The core functionality is properly exercised through these test cases.

However, there's a potential gap: when `sitOutIfAway` checks if someone is already sitting out via `isSittingOut`, it uses the in-memory engine view rather than persisting that state to disk. If the system restarts or loses state, a player could theoretically be double-sat-out since the persistent seat data would still show `sittingOut: false`. The test doesn't validate this edge case where state gets lost between checks and persistence layers.

Actually, looking more closely at the flow: `handle` processes commands and applies them to the engine before returning events, which then get persisted. Once a `SitOut` event fires and is handled, subsequent attempts should be blocked by the database-level `sitting_out` flag. But there's a gap here—the code doesn't actually verify that state is correctly preserved after persistence. The test only validates the in-memory behavior, not whether the database truly enforces the sit-out state across system boundaries.

The core issue is that if someone gets sat out but then sits back in before persisting, they could be dealt into multiple consecutive hands without proper validation. While the event flow should prevent this since each hand's events get processed sequentially, there's no explicit test ensuring the `SitOut` state persists correctly between hands and prevents re-entry.

Actually, reviewing the logic more carefully: a player can't act while sitting out, and `scheduleTurn` only schedules for players not already sitting out. The real safeguard is that once sat out, they can't participate until calling "I'm back," which should be validated somewhere in the flow.

The tests do verify this behavior—one test confirms the player gets sat out after consecutive missed turns and remains folded without being dealt in for subsequent hands. This suggests the core constraint is properly enforced, though a dedicated test for the "I'm back" re-entry path would strengthen confidence that the state transition works end-to-end. The logic flow shows that once a player gets sat out via `handle(new Command.SitOut(playerId))`, they become marked as sitting out and can't be dealt into subsequent hands without calling "I'm back". Since `scheduleTurn` won't schedule them again, this prevents multiple consecutive sit-outs.

One thing to verify: the comment on line 98 describes `missedTurns` but doesn't explicitly mention that it persists between hands or gets reset somehow. I should check if there's a clear mechanism for how this state is maintained or cleared across different scenarios. The tests do cover several critical scenarios around missed turns and auto sit-outs: consecutive timeout failures, the counter resetting when players act in sequence, and exclusion from subsequent hands once sat out. These address most of the core edge cases I'm concerned about.

However, there's a significant gap here—the "I'm back" functionality isn't explicitly tested at all. The PR mentions this command resets the missed turn count, but without verifying that calling it actually clears the counter and allows re-entry into gameplay, this behavior remains unverified in the test suite. This could mean a player stuck in the sat-out state if "I'm back" fails to properly reset their status.

Looking at how `handle` processes commands, I notice it tracks which seat is currently up for action using `seatToAction`. When processing an "I'm back" command, this needs to identify the correct seat and update its state. The implementation appears to assume the player's presence is tracked somewhere in the seat data structure.

The PR documentation confirms that calling "I'm back" should reset the missed turn counter and allow the player to be dealt into another hand. Since there's no dedicated test validating this critical re-entry flow, this represents a potential vulnerability where the mechanism for recovering from a sit-out state might not work as intended.

## Correctness agent, the whole PR

The user is asking me to review a pull request as a "Correctness" specialist. My job is to look for bugs, wrong logic/conditions, off-by-one errors, null handling issues, broken error handling, resource leaks, race conditions, wrong queries/API usage, and unexpected behavior changes.

Let me analyze the diff for correctness issues:

**TableActor.java:**
- Line 98-99: Added `missedTurns` HashMap to track consecutive missed turns
- Lines 293-298: The switch case resets `missedTurns` for Act, SitIn, StandUp commands
- Lines 417-425: `sitOutIfAway()` method logic
  - Line 418: `missedTurns.merge(playerId, 1, Integer::sum)` - this counts consecutive missed turns by incrementing
  - Line 420: Check if limit <= 0 or missed < limit or isSittingOut - this seems wrong! If `limit` is 2 (default), and we've had 1 miss so far, then `missed=1`, so `missed < limit` would be true and return early without sitting out. But the logic should trigger when `missed >= limit`.
  
Wait, let me re-read this. The merge adds 1 to the existing count. So:
- First timeout: missed becomes 1
- Second timeout: missed becomes 2 (which equals limit of 2)

But condition is `miss < limit`, not `<= limit`. So when missed=2 and limit=2, the condition `missed < limit` is false, so we proceed to sit out. That seems correct.

Actually wait - line 420:
```java
if (limit <= 0 || missed < limit || isSittingOut(playerId)) {
```

If limit = 2 and missed = 1: `missed < limit` is true, so return early (don't sit out)


If limit = 2 and missed = 2: `missed < limit` is false, so proceed to sit out

That looks correct for "sit out after 2 missed turns in a row".

However, there's a potential issue with how `missedTurns.remove()` works. The `merge` operation only removes existing entries if the value matches the merge function's initial behavior. When we sum values, removing should work as intended since we're just clearing the count when someone acts or comes back.

The real concern is that `TableActor` stores `missedTurns` in memory per table instance, which could become stale if the actor gets garbage collected or reinitialized. The `Presence.java` logic for counting playing sessions looks correct—it checks the last seen timestamp against the since parameter, and the condition properly handles cases where a player's seat exists but they haven't been seen recently enough to still count as active.

For the `TableSocketHandler`, calling `presence.touch()` at connection establishment and message handling should trigger the `@PrePersist`/`@PostLoad` lifecycle methods that update `last_seen_at`. The only concern is whether those lifecycle methods actually execute when the WebSocket handler runs outside of typical Spring persistence boundaries—Spring's JPA infrastructure should handle this if the session management is properly configured.

There's a potential issue with the query condition itself. When checking for seated players, it uses `t.status = 'OPEN'`, but once a player times out after missing consecutive turns and gets sat out, their seat status changes to INACTIVE rather than remaining ACTIVE. This means the presence check might not correctly identify players who have already been removed from play due to timeout rules.

However, this isn't strictly a correctness bug since `OPEN` tables can still contain inactive seats—the query just needs to filter those out separately. The real logic is in `Presence.java` where it verifies whether a player was seen recently enough to still be considered active at that table.

In `TableActorTest.java`, the test properly checks both that a PlayerSatOut event occurs and that the seat is marked as sittingOut in the saved hand record. For `TableSocketPresenceTest.java`, the test validates that opening the socket and receiving ping messages correctly triggers presence touches for each user. I should check whether there are any null pointer exceptions or incomplete validations across the remaining files.

Looking at `TableRuntimeProperties.java`, the default values appear correct: a missing `actionTimeout` uses 30 seconds, `timeBank` uses 45 seconds, and `nextHandDelay` uses 4 seconds—these all align with their intended defaults.

However, there's a potential issue in `Presence.java`. The condition checks whether `last_seen_at > :since`, but I need to verify this logic handles the comparison correctly when `:since` is being evaluated as a timestamp threshold.

Looking at `TableActor.java`, I see that `sitOutIfAway()` calls `handle(new Command.SitOut(playerId))` to process the sit-out command. This means the player gets checked and folded for their current action, then removed from the hand—exactly what we'd expect when they timeout due to consecutive missed turns. The sequence of operations aligns with the intended behavior described in the PR.

The key detail is that `sitOutIfAway()` executes before `handle(new Timeout(playerId))`, ensuring the sit-out state is recorded within the current hand rather than the next one. This prevents the player from being dealt back in after their timeout expires, which would be incorrect if they were supposed to remain sat out until explicitly returning.

## Lead agent

The user wants me to act as a LEAD reviewer and merge findings from specialist agents into one clean review. I need to:

1. Merge findings that describe the same underlying problem
2. Drop findings only when clearly wrong or duplicates (with reasons)
3. Set severity for kept problems
4. Write a 3-5 sentence summary and verdict
5. Use findings numbers exactly once in keep or drop
6. Return JSON only, no other text

Let me look at the two findings:

[1] tests | medium - Missing test for 'I'm back' command resetting missed-turn counter
- This is about test coverage, missing a test case for the I'm Back command

[2] correctness | medium - Sit-out happens after timeout action already applied
- This is about logic/flow issue where sit-out happens before timeout is processed

These appear to be two different problems:
1. One is about missing test coverage for existing functionality
2. The other is about incorrect ordering in the auto-sit-out logic

They don't seem to be duplicates - they're addressing different aspects of the code. However, I need to judge whether both should be kept or if one should be dropped.

Looking at the PR description: "Fix friends shown online after closing the tab, and sit out absent players"

The findings are:
- [1] Missing test for I'm back command (test coverage issue)
- [2] Logic bug where sit-out happens before timeout is processed (correctness issue)

These are genuinely different problems - one is missing tests, one is incorrect behavior. Both should potentially be kept as they address real issues.

However, finding [2] is about the correctness of the auto-sit-out logic ordering. Finding [1] is about test coverage for a related but separate feature (the I'm back command).

Since these are different problems (one is a bug in logic flow, one is missing test coverage), I should keep both.

Wait, let me re-read finding [2] more carefully:
- The concern is that `handle(new Command.SitOut(playerId))` is called before `handle(new Timeout(playerId))`


- This causes the player to be sat out with 'playing' status even though they've already timed out
- The suggested fix would be to process timeout first, then sit out for NEXT hand

Finding [1]:
- Missing test coverage for I'm back command that should reset missed turn counter
- There IS code in lines 420-430 mentioned as the logic, but no test verifies it works

These are definitely separate issues - one is a bug in behavior, one is missing test coverage. Both should be kept.

Verdict: Since there's at least one medium severity issue that needs fixing before merge, verdict should be "request_changes" or "comment". The correctness issue [2] is a real bug affecting functionality, so this should probably be request_changes.

