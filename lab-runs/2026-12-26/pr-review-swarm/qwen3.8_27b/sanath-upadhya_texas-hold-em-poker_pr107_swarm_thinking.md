# Agent thinking for PR #107: Fix friends shown online after closing the tab, and sit out absent players

What each agent reasoned through before answering. It's a working draft, so it can include ideas the agent later dropped.

## Security agent, the whole PR

Let me analyze this PR from a security perspective. The PR is about fixing online status display for friends when tabs are closed, and implementing auto sit-out for absent players.

Let me look through the diff for security issues:

1. **SQL Injection**: Looking at the `Presence.java` changes, the SQL query uses parameterized queries (`:since`, `:ids`, `:windowMs`). The changes add `AND u.last_seen_at > :since` to the practice table subquery and change the seat subquery condition. These are parameterized, so no SQL injection risk.

2. **Authentication/Authorization**: The `TableSocketHandler` now calls `presence.touch(userId)` on connection establishment and on every message. The `userId` comes from `session.getAttributes().get(USER_ID)` which is set during the WebSocket handshake/authentication. This seems fine - it's using the authenticated user's ID.

3. **Secrets/tokens in logs**: Looking at `TableActor.java`, line 423: `log.info("Player sat out after missed turns: table={} player={} missed={}", tableId, playerId, missed);` - this logs the player ID (which is a UUID) and table ID. This is standard logging and doesn't seem to expose sensitive information. UUIDs are not sensitive data in this context.

4. **Unsafe deserialization**: No deserialization issues visible.

5. **Input validation at trust boundaries**: The `presence.touch(userId)` is called with the userId from the session attributes, which is set during authentication. This seems safe.

6. **The `sitOutAfterMissedTurns` configuration**: This is a new configuration parameter. It's an Integer that defaults to 2. The `withClock` method properly passes it through. No security issue here.

7. **Looking at the `TableSocketHandler` changes more carefully**: The `presence.touch(viewer.userId())` is called on every text message including pings. The `viewer` is retrieved from `bySessionId` map. Let me check if there's any issue with the viewer being null... Actually, looking at the code, `viewer` is retrieved before the ping handling, and if it's null, the method returns early (line 136-138 area). So the presence touch is only called when a valid viewer exists. This is fine.

8. **Looking at the `TableActor` changes**: The `sitOutIfAway` method calls `handle(new Command.SitOut(playerId))`. This is an internal command that goes through the same `handle` method. The `missedTurns` map is an internal state. No security issue here.

9. **The `isSittingOut` method**: It checks the engine's view for the player's seat status. No security concern.

10. **Practice table SQL query change**: The addition of `AND u.last_seen_at > :since` to the practice table EXISTS subquery is a parameterized query change. No injection risk.

11. **The `TableSocketPresenceTest`**: This is a test file. It creates a mock `Presence` that just records touches. No security concern.

Let me think about whether there are any subtle security issues:

- The `presence.touch()` is now called on every WebSocket message, including pings. This is a DoS consideration but not a security vulnerability per se. However, if an attacker could open many WebSocket connections, they could trigger many `touch()` calls. But this is already handled by the WebSocket authentication mechanism - you need a valid session to connect.

- The `sitOutAfterMissedTurns` is a server-side configuration. No client can control it.

- The `missedTurns` map in `TableActor` is internal state, not exposed to clients.

- One thing I notice: in `TableSocketHandler`, the `presence.touch(viewer.userId())` is called BEFORE the message is parsed (line 140 is before line 141 where `tableId` is extracted). But wait, looking more carefully at the diff structure:

```
          }
          return;
      }
+     // The table page has no other requests to keep "last seen" fresh, so the ping does it.
+     presence.touch(viewer.userId());
      long tableId = msg.path("tableId").asLong(-1);
```

So the `presence.touch` is called after the early-return for pings (the `return` on line 138), meaning it's only reached for non-ping messages. Wait, let me re-read...

Actually, looking at the context more carefully:
- Lines 136-138 show the end of a block that returns early (probably the ping handling)
- Then line 139-140 adds the `presence.touch` call
- Then line 141 continues with parsing the message

So the `presence.touch` is called for ALL messages that aren't pings (since pings return early). But wait, the comment says "the ping does it" - but the code shows it's after the ping return. Let me re-read...

Actually, looking at the structure:
```java
          }
          return;
      }
+     // The table page has no other requests to keep "last seen" fresh, so the ping does it.
+     presence.touch(viewer.userId());
      long tableId = msg.path("tableId").asLong(-1);
```

The `return;` at line 138 is inside a block (probably `if (type.equals("ping"))` block). So after that block, for non-ping messages, `presence.touch` is called. But the test `TableSocketPresenceTest` shows that pings DO trigger `touch`:

```java
handler.handleMessage(session, new TextMessage("{\"type\":\"ping\"}"));
```

And the test expects `touched` to contain the user. So either:
1. The ping handling doesn't return early (the `return` is for something else)
2. Or the `touch` is called before the ping check

Looking at the diff context again:
```
  136               }
  137               return;
  138           }
  139 +         // The table page has no other requests to keep "last seen" fresh, so the ping does it.
  140 +         presence.touch(viewer.userId());
  141           long tableId = msg.path("tableId").asLong(-1);
```

Line 138 `}` closes an if block. Line 137 `return;` is inside that if block. So the `presence.touch` at line 140 is OUTSIDE that if block, meaning it's called for ALL messages including pings. The comment says "the ping does it" meaning the ping message triggers this touch. This makes sense.

But wait - in the test, pings are handled and `touch` is called. The test sends a ping and expects `touch` to be called. So the flow is:
1. Parse message
2. Check if it's a ping → if so, send pong (but don't return early? or the return is for something else)
3. Call `presence.touch`
4. Continue processing

Actually, re-reading the test:
```java
handler.handleMessage(session, new TextMessage("{\"type\":\"ping\"}"));
handler.handleMessage(session, new TextMessage("{\"type\":\"ping\"}"));
assertThat(touched).containsExactly(user, user, user);
assertThat(sent).containsExactly("{\"type\":\"pong\"}", "{\"type\":\"pong\"}");
```

So pings DO trigger both touch AND pong. The `return` at line 137 might be for a different case (like an unknown message type or a disconnect). The `presence.touch` at line 140 is after that return block, so it's reached for all messages that don't hit that early return.

From a security perspective, this is fine. The `touch` call just updates a timestamp, and it uses the authenticated user ID from the session.

I don't see any significant security issues in this PR. The changes are:
- Adding a `last_seen_at` check to SQL queries (parameterized, safe)
- Adding a configuration property (server-side, not user-controllable)
- Calling `presence.touch` on socket messages (uses authenticated user ID)
- Auto sit-out logic (internal state, no user input)

The only minor thing I could flag is the logging of player ID in `sitOutIfAway`, but UUIDs are not sensitive data in this context, and it's an `info` level log which is standard for operational monitoring.

I'll report no findings or perhaps one very low-severity observation about the logging.

## Performance agent, the whole PR

Let me analyze this PR from a performance perspective. The PR is about:
1. Fixing friends showing online after closing the tab
2. Auto sit-out for absent players

Let me look at each change for performance implications:

1. **Presence.java** - The SQL query change:
   - Added `AND u.last_seen_at > :since` to the practice tables EXISTS subquery
   - Changed the LEFT JOIN LATERAL condition from `(s.status = 'ACTIVE' OR u.last_seen_at > :since)` to just `u.last_seen_at > :since`
   
   This is actually a performance improvement - the new query is more selective (requires last_seen_at check for all seats, not just non-ACTIVE ones). The old query had an OR condition that could prevent index usage. The new query requires `u.last_seen_at > :since` for all seats, which should be more index-friendly.

2. **TableActor.java** - The sit-out logic:
   - `missedTurns` is a `HashMap<String, Integer>` - this is per-actor (one thread per table), so it's bounded by the number of players at a table (max ~9). No performance concern.
   - `isSittingOut` calls `engine.view(null).seats().stream().filter(...)` - this is called on the actor thread only when a timeout occurs, which is infrequent. Not a performance issue.
   - The `handle` method now has a switch that calls `missedTurns.remove()` for Act, SitIn, StandUp commands. This is O(1) HashMap operation. No concern.

3. **TableSocketHandler.java** - `presence.touch()` is called on socket open and every message:
   - The `touch` method writes to `users.last_seen_at` at most once per `last-seen-interval` (1 min). So even though pings come every 25s, the actual DB write only happens once per minute per user. This is fine.
   - However, let me think about this more carefully. The `presence.touch(userId)` is called on every message including the 25s ping. If there are many concurrent websocket connections, this could add load. But since the actual DB write is throttled to once per minute per user, this is just a memory comparison (checking if enough time has passed) on the hot path. That's negligible.

4. **TableRuntimeProperties.java** - Just adds a new field. No performance impact.

5. **application.yml** - Just adds a config value. No performance impact.

Let me look more carefully at the `Presence.of()` method's SQL query. The `of(Collection<UUID> userIds)` method is called with a collection of user IDs. The query uses `WHERE u.id IN (:ids)`. This is a batch query, which is fine.

The LEFT JOIN LATERAL with the new condition `AND u.last_seen_at > :since` - this is actually more restrictive than before (previously it was `s.status = 'ACTIVE' OR u.last_seen_at > :since`). So the new query returns fewer rows from the lateral join, which is better for performance.

The EXISTS subquery for practice tables now also has `AND u.last_seen_at > :since` added. This is also more selective, so it's a performance improvement, not a regression.

One thing I notice: `presence.touch(viewer.userId())` is called on every text message in `handleTextMessage`. The `touch` method presumably checks if the last write was more than `last-seen-interval` ago before writing to the DB. If this check involves reading from a map or comparing timestamps in memory, it's fine. But if it involves a DB read every time, that could be an issue. Looking at the code, it seems like `touch` is described as writing "at most once per last-seen-interval (1 min)", suggesting there's an in-memory throttle. This should be fine.

Actually, let me reconsider the `presence.touch()` call in the socket handler. Every WebSocket message (including pings every 25s) triggers a `touch()`. If `touch()` does a DB write without an in-memory throttle, this could be a lot of writes. But the description says "at most once per last-seen-interval (1 min)", so there should be a throttle. The performance impact is minimal.

I don't see any significant performance issues in this PR. The changes are actually performance-neutral or slightly positive (more selective queries). The `missedTurns` map is bounded and thread-confined. The `presence.touch` calls are throttled.

Let me check one more thing - the `isSittingOut` method:
```java
private boolean isSittingOut(String playerId) {
    return engine.view(null).seats().stream().filter(s -> playerId.equals(s.playerId()))
            .findFirst().map(TableView.SeatView::sittingOut).orElse(true);
}
```

This is called inside `sitOutIfAway`, which is called on the actor thread when a timeout fires. It calls `engine.view(null)` which likely constructs a full table view. For a table with up to 9 players, this is negligible. But it's worth noting that `engine.view(null)` might be doing more work than necessary just to check one player's sitting-out status. However, at table sizes of 2-9, this is completely negligible.

I don't think there are any meaningful performance issues to report here. The changes are well-contained and the new code paths are either infrequent (timeout-driven) or throttled (presence.touch).

Wait, let me reconsider one thing. In `handleTextMessage`, `presence.touch(viewer.userId())` is called for EVERY message. If there's no in-memory throttle and it does a DB UPDATE on every call, that could be a problem under high message volume. But the PR description says "at most once per last-seen-interval (1 min)" and the existing `LastSeenFilter` presumably implements this throttle. So the `touch` method likely has an in-memory check. This is fine.

I'll report nothing significant, or maybe a very low-severity note about the `isSittingOut` calling `engine.view(null)` just to check one field, but even that is negligible at table sizes.

Actually, I'll just report nothing since nothing rises to the level of being a real performance concern at realistic data sizes.

## Test coverage agent, the whole PR

Let me analyze the PR from a test coverage perspective. I need to check:
1. Whether new/changed behavior is tested
2. Whether tests actually check meaningful things
3. Whether tests might be flaky

Let me go through the changes:

**Presence.java changes:**
- The SQL query changed: `AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)` became `AND u.last_seen_at > :since` for the seat LATERAL join. This means a seat (whether ACTIVE or sitting out) now requires the player to be seen within the window.
- The practice table check now also requires `u.last_seen_at > :since` in the EXISTS subquery.
- Tests added: `sittingInAfterClosingTheTabIsNotPlaying` and `practisingAfterClosingTheTabIsNotPlaying` cover these cases. Existing tests were updated to call `list(bob)` to touch the player first.

**TableActor.java changes:**
- New `missedTurns` map tracks consecutive timeouts per player.
- `sitOutIfAway` method: after N consecutive missed turns, calls `handle(new Command.SitOut(playerId))`.
- `missedTurns.remove` is called on `Act`, `SitIn`, `StandUp` commands.
- Tests added: `twoMissedTurnsInARowSitThePlayerOut` and `actingInBetweenStartsTheCountAgain`.

**TableSocketHandler.java changes:**
- `presence.touch(userId)` called on connection established and on every message.
- Test added: `TableSocketPresenceTest` tests this.

**TableRuntimeProperties.java changes:**
- New `sitOutAfterMissedTurns` parameter with default of 2.
- `withClock` method updated to pass it through.

Let me look for gaps:

1. **`sitOutIfAway` when `isSittingOut` returns true (already sitting out):** The `isSittingOut` check prevents double-sitting-out. Is there a test for this? Looking at `twoMissedTurnsInARowSitThePlayerOut`, it tests the happy path of sitting out after 2 misses. But what about a player who is already sitting out (manually) and then times out? The `isSittingOut` check would prevent a redundant SitOut command. This edge case isn't explicitly tested, but it's a defensive check. Low severity.

2. **`sitOutIfAway` when `limit <= 0` (disabled):** The `sit-out-after-missed-turns: 0` means never sit out. Is there a test that verifies the feature is disabled when set to 0? I don't see one. This is a configuration toggle, so it's somewhat expected that the default behavior is tested but the disabled behavior isn't. Low severity.

3. **`missedTurns.remove` on `Act`:** The test `actingInBetweenStartsTheCountAgain` covers this - a player times out once, then acts in the next hand, then times out again, and is NOT sat out. Good.

4. **`missedTurns.remove` on `SitIn`:** A player who was missed and then sits in (comes back). The `actingInBetweenStartsTheCountAgain` test uses `callOrCheck` which is an Act. But what about SitIn specifically? If a player is sat out (sitting out status) and then presses "I'm back" (SitIn), does the missedTurns map get cleaned? Yes, `case Command.SitIn c -> missedTurns.remove(c.playerId());` handles it. But is there a test? I don't see one. Low-medium severity.

5. **`missedTurns.remove` on `StandUp`:** Similar - a player who stands up. Not explicitly tested. Low severity.

6. **The `isSittingOut` method with `orElse(true)`:** If the player isn't found in the seats (e.g., they've already been removed), it returns `true` (assumed sitting out), which means `sitOutIfAway` will return early. This is a defensive check. No test needed per se.

7. **TableSocketPresenceTest:** The test overrides `touch` to record calls. It checks that `afterConnectionEstablished` and `handleMessage` call `touch`. The assertions look correct. The proxy for `WebSocketSession` handles the needed methods. This seems fine.

8. **`TableRuntimeProperties.withClock` passes `sitOutAfterMissedTurns`:** Is there a test that verifies the `withClock` method correctly passes the new parameter? I don't see one, but this is a simple pass-through. Low severity.

9. **The `sitOutIfAway` is called BEFORE `handle(new Timeout(playerId))`:** The test verifies this with `assertTrue(seat(away).sittingOut())` after the second timeout and checking that the event `PlayerSatOut` exists. Good.

10. **What about the case where a player times out in the same hand twice?** Can a player time out multiple times in one hand? In poker, a player acts once per betting round, but there could be multiple betting rounds. If a player times out in the pre-flop and again on the flop, that's two consecutive missed turns in the same hand. Is this tested? Looking at the test, it tests across hands (advance nextHandDelay between hands). But within a hand, if a player is the only one still in after a fold, they wouldn't need to act again. Actually, in multi-bet streets, a player could time out on the flop and then on the turn. The `missedTurns` counter would increment. Is this scenario tested? I don't see a specific test for multiple timeouts within the same hand. Medium severity.

11. **The `missedTurns` map is per-table (instance field in the inner class):** This means it's per-table, which is correct. But what about when a player leaves and re-enters a table? The `missedTurns` map would persist. If a player sits in a new seat (StandUp then SitIn), the `SitIn` case removes the entry. But what about `StandUp`? Yes, `case Command.StandUp c -> missedTurns.remove(c.playerId());` handles it. This seems fine.

12. **The `sitOutIfAway` calls `handle(new Command.SitOut(playerId))` which is on the actor thread:** The `handle` method is the same one that processes commands. The `SitOut` command will go through the `switch` at the top of `handle`, but `SitOut` doesn't match any of the cases (`Act`, `SitIn`, `StandUp`), so it falls through to `default -> {}`. This means `missedTurns` is NOT reset when the auto-sit-out fires. This is correct behavior - the counter should remain. But is this intentional and tested? The test verifies the player is sat out, so this works.

13. **Flakiness concerns:** The tests use `MutableClock` and `ManualTimers`, so they're deterministic. No real timing. Good.

14. **The `TableSocketPresenceTest` uses a proxy:** The proxy handles `sendMessage` by recording the payload. It checks that pongs are sent. This is fine - it's testing the integration of the handler with the presence service.

Let me also check: is there a test that verifies that when `sitOutAfterMissedTurns` is 0, the player is NOT sat out even after many timeouts? No such test exists. This is a meaningful configuration branch.

Let me also check: the `handle` method's switch at line 293-298 runs for EVERY command. The `default` case does nothing. But what about commands that don't have a `playerId()`? Like `StartHand`, `Deal`, etc. These fall through to `default` which is fine. But what about `Timeout`? A `Timeout` command - does it match any case? Looking at the switch: `Act a`, `SitIn c`, `StandUp c`, `default`. A `Timeout` would fall to `default`, so `missedTurns` is not cleared on timeout. This is correct - we want missedTurns to accumulate on timeouts.

Wait, actually I need to re-examine the flow. `sitOutIfAway` is called in the timer callback (line 406), BEFORE `handle(new Timeout(playerId))`. So when `handle(new Timeout(playerId))` is called, the switch sees `Timeout` which falls to `default`. Good, missedTurns isn't cleared.

But wait - `sitOutIfAway` itself calls `handle(new Command.SitOut(playerId))`. This recursive call to `handle` will hit the switch again. `SitOut` doesn't match `Act`, `SitIn`, or `StandUp`, so it falls to `default`. Good.

Now, one thing I notice: the `sitOutIfAway` method calls `handle(new Command.SitOut(playerId))`. This `handle` call will execute the switch at the top (line 293), and since `SitOut` doesn't match any case, it goes to `default -> {}`. Then it continues to process the command through the engine. But `handle` also does other things after the switch (line 299+): it checks `wasRunning`, calls `engine.apply(command)`, etc. So the `SitOut` is properly processed through the engine. Good.

But there's a subtle issue: `sitOutIfAway` calls `handle(new Command.SitOut(playerId))` which processes the SitOut. Then the original timer callback calls `handle(new Timeout(playerId))` which processes the timeout. So the player is first sat out, then the timeout (check/fold) is processed. This ordering is correct per the description.

Now for test coverage gaps:

1. **No test for `sitOutAfterMissedTurns = 0` (disabled):** The feature is disabled when set to 0. No test verifies this branch.

2. **No test for `SitIn` resetting the counter:** The `actingInBetweenStartsTheCountAgain` test uses `callOrCheck` (an Act), not a SitIn. A player who was sat out and then presses "I'm back" should have their counter reset. But the `SitIn` case in the switch handles this. Is there a test? No explicit test.

3. **No test for `StandUp` resetting the counter:** Similar to above.

4. **No test for multiple timeouts within the same hand:** A player could time out on the flop and again on the turn (or river). The `missedTurns` counter would reach 2 within one hand. Is this tested? The existing tests only test across hands.

5. **The `isSittingOut` defensive check (already sitting out):** Not tested.

Let me assess severity:
- Gap 1 (disabled case): medium - it's a configuration branch that's not tested
- Gap 2 (SitIn reset): medium - it's a specific code path
- Gap 3 (StandUp reset): low - similar to SitIn but less likely to be a bug
- Gap 4 (multiple timeouts in same hand): low-medium - the logic should work but isn't explicitly tested
- Gap 5: low - defensive code

Actually, let me reconsider. The `sitOutAfterMissedTurns = 0` case is a configuration setting. If someone sets it to 0, the `if (limit <= 0 || ...)` check returns early. This is a simple guard. Testing it would be good but it's a very simple branch. I'll call it low.

The `SitIn` case is more interesting because it's the "I'm back" path. After being sat out, the player presses "I'm back" which sends a `SitIn` command. The `missedTurns.remove(c.playerId())` clears the counter. Without this, the next timeout would immediately sit them out again. This is a meaningful behavior. But is it tested? Let me check the test more carefully.

In `twoMissedTurnsInARowSitThePlayerOut`, after the player is sat out, the test advances to the next hand and verifies the player is not dealt in. It doesn't test that pressing "I'm back" resets the counter and the player can play again. This is a gap.

In `actingInBetweenStartsTheCountAgain`, the player acts (callOrCheck) between timeouts, which resets the counter via the `Act` case. But the `SitIn` case is not tested.

I think the most notable gaps are:
1. No test that a player who is sat out can come back (SitIn resets missedTurns) - medium
2. No test for the disabled case (sitOutAfterMissedTurns = 0) - low
3. No test for multiple timeouts within the same hand - low

Let me also check if the tests have any issues:

`TableSocketPresenceTest`: The test creates a `Presence` with `null` for the first parameter (jdbc) and overrides `touch`. This is fine for testing the handler's call to `touch`. The proxy for `WebSocketSession` is well-formed. The assertions check both the order and content of calls. This looks correct.

`FriendPresenceApiTest.sittingInAfterClosingTheTabIsNotPlaying`: This tests that without a recent `list(bob)` call (which touches the player), the player is not shown as playing even though they have an ACTIVE seat. Then after `list(bob)` (touching), they are shown as playing. Then after advancing the clock by 121 seconds (beyond the 2-minute window), they're not playing again. This is a good test.

`FriendPresenceApiTest.practisingAfterClosingTheTabIsNotPlaying`: Similar for practice tables. Good.

The tests look well-structured and not flaky. They use `MutableClock` and `ManualTimers` for deterministic timing.

Let me finalize my findings.

## Correctness agent, the whole PR

Let me carefully review the diff for correctness issues - bugs, wrong logic, race conditions, etc.

Let me go through each file:

1. **Presence.java** - The SQL query change:
   - Before: `AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)` - this meant a seat with ACTIVE status would count as playing regardless of last_seen
   - After: `AND u.last_seen_at > :since` - now requires last_seen_at to be recent regardless of seat status
   - Also for practice tables: `WHERE p.user_id = u.id AND u.last_seen_at > :since` - now requires last_seen check
   - This seems correct for the stated purpose.

2. **TableActor.java** - Auto sit-out logic:
   - `missedTurns` is a `HashMap<String, Integer>` tracking consecutive missed turns
   - In `handle(Command command)`, at the top, it removes from `missedTurns` for `Act`, `SitIn`, `StandUp` commands
   - `sitOutIfAway` is called from the timeout handler before `handle(new Timeout(playerId))`
   
   Let me look at the timing carefully:
   ```java
   // In scheduleTurn's timeout callback:
   timeBanks.put(playerId, Duration.ZERO);
   turnPlayer = null;
   AppMetrics.actionTimeout();
   sitOutIfAway(playerId);        // This may call handle(new Command.SitOut(playerId))
   handle(new Timeout(playerId)); // This processes the timeout
   ```
   
   Wait - `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. But then immediately after, `handle(new Timeout(playerId))` is called. Let me check if `SitOut` before `Timeout` makes sense.
   
   Actually, looking at the comment: "The `SitOut` is applied just before the timeout, so it's logged within the hand and saved with the seat when the hand ends." This seems intentional - sit out first, then the timeout processes (check/fold).
   
   But wait - in `handle(Command command)`, the switch at the top removes from `missedTurns` for `Act`, `SitIn`, `StandUp`. `SitOut` is not in that list. So when `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, the missedTurns entry for that player is NOT removed. Then `handle(new Timeout(playerId))` is called - `Timeout` is also not in the switch, so it doesn't remove either. That's fine since the player is now sitting out.
   
   But wait - there's a subtle issue. `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. Inside `handle`, the switch checks for `Act`, `SitIn`, `StandUp` - `SitOut` falls through to `default -> {}`. Then `engine.apply(command)` is called with `SitOut`. Then after that, back in the timeout callback, `handle(new Timeout(playerId))` is called. Inside that `handle` call, the switch checks again - `Timeout` falls through to default. Then `engine.apply(new Timeout(playerId))` is called.
   
   Hmm, but there's a potential issue: `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. This `handle` call processes the command through the engine. But does the engine's `SitOut` command work correctly when called before `Timeout`? The comment says the player is "still checked or folded this hand" - so the timeout after SitOut would do the check/fold. This seems intentional.
   
   Now let me look at `isSittingOut`:
   ```java
   private boolean isSittingOut(String playerId) {
       return engine.view(null).seats().stream().filter(s -> playerId.equals(s.playerId()))
               .findFirst().map(TableView.SeatView::sittingOut).orElse(true);
   }
   ```
   
   If the player is NOT found in seats, it returns `true` (via `orElse(true)`). This means if a player isn't at the table, they're considered "sitting out" and won't trigger another SitOut. That seems reasonable.
   
   Now let me look at the `missedTurns` reset logic more carefully:
   ```java
   switch (command) {
       case Act a -> missedTurns.remove(a.playerId());
       case Command.SitIn c -> missedTurns.remove(c.playerId());
       case Command.StandUp c -> missedTurns.remove(c.playerId());
       default -> { }
   }
   ```
   
   This removes the missed turns count when a player acts, sits in, or stands up. But what about `SitOut`? If a player sits out manually, their missed turns aren't cleared. But that's probably fine since if they're sitting out, they won't be acted upon. And when they sit back in, `SitIn` clears it.
   
   What about `Timeout`? A `Timeout` command doesn't clear the counter. That's by design - the counter accumulates on consecutive timeouts.
   
   But wait - what about `StartHand`? When a new hand starts, the `missedTurns` map is NOT cleared. This means the counter persists across hands. Is that correct? The description says "two turns in a row" - does that mean two turns within the same hand, or two consecutive hands?
   
   Looking at the test `twoMissedTurnsInARowSitThePlayerOut`:
   - Hand 1: player times out (1 missed turn), then others fold
   - Hand 2: player times out again (2 missed turns = sit out)
   
   So it's two consecutive hands where the player misses their turn. The `missedTurns` map persists across hands, which is correct for this behavior.
   
   But wait - what about a player who acts in hand 1, then times out in hand 2, then times out in hand 3? In hand 1, they act, so `missedTurns` is cleared. In hand 2, they time out → `missedTurns` = 1. In hand 3, they time out → `missedTurns` = 2 → sit out. That's correct.
   
   What about a player who times out in hand 1, then the hand ends, then in hand 2 they time out again? That's the test case. Correct.
   
   Now, there's a subtle issue I want to check. The `handle` method is called from the actor thread. But `sitOutIfAway` is called from within a timer callback:
   ```java
   scheduleTurn(String playerId) {
       // ...
       call(ctx -> {
           timeBanks.put(playerId, Duration.ZERO);
           turnPlayer = null;
           AppMetrics.actionTimeout();
           sitOutIfAway(playerId);
           handle(new Timeout(playerId));
       });
   }
   ```
   
   `call` runs on the actor thread. So `sitOutIfAway` and the subsequent `handle` are both on the actor thread. That should be safe.
   
   But wait - `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. Inside `handle`, after the switch, it does:
   ```java
   boolean wasRunning = engine.isHandRunning();
   TableEngine.Snapshot before = command instanceof StartHand && !wasRunning ? engine.snapshot() : null;
   List<TableEvent> events = engine.apply(command);
   ```
   
   So `SitOut` is processed by the engine. Then back in the timeout callback, `handle(new Timeout(playerId))` is called. Inside that `handle` call, `wasRunning` is checked again, `engine.apply(new Timeout(playerId))` is called. This seems fine - the timeout processes after the sit out.
   
   Actually, let me re-examine the `handle` method more carefully. The switch at the top of `handle` removes from `missedTurns`. But `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. The `SitOut` command goes through the switch, hits `default`, doesn't remove from `missedTurns`. Then the engine processes it. Then back in the timeout callback, `handle(new Timeout(playerId))` is called. `Timeout` also hits `default`. Fine.
   
   But there's another issue: `sitOutIfAway` calls `handle()`, which internally might call `onHandEnded` or other hooks if the hand ends. Let me check... Actually, `SitOut` probably doesn't end the hand. And `Timeout` (check/fold) might not end the hand either. So that should be fine.
   
   Wait, actually there's a more subtle issue. `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. But `handle` is also the method that's called for ALL commands. The `handle` method at line 292 now has the switch at the top. But `sitOutIfAway` is called from within the timer callback, and it calls `handle` which is the same method used for all commands. This should be fine since it's all on the actor thread.
   
   Let me look at another potential issue: the `missedTurns` map is never cleaned up for players who leave the table. If a player stands up, `StandUp` removes their entry. If they're sat out and then the table closes... the map entry just stays. But since `TableActor` is per-table, when the table is closed, the actor is presumably discarded. So this isn't a real issue.
   
   Now let me look at the `TableSocketHandler` changes:
   ```java
   presence.touch(userId);
   ```
   on connection established, and:
   ```java
   presence.touch(viewer.userId());
   ```
   on every text message.
   
   The `presence.touch` is called with `viewer.userId()`. What if `viewer` is null? Let me check... In `handleTextMessage`, it seems to get the viewer first and check if it's null. Let me look at the context:
   
   ```java
   protected void handleTextMessage(WebSocketSession session, TextMessage message) {
       // ... some code ...
       return;  // early return for some cases
   }
   // The table page has no other requests to keep "last seen" fresh, so the ping does it.
   presence.touch(viewer.userId());
   ```
   
   Wait, I need to see the full context. The `presence.touch(viewer.userId())` is at line 140. Looking at the diff context, there's a `return` at line 138, and then the presence touch at line 140. So it seems like if we reach line 140, `viewer` should be non-null. But I can't see the full method. Let me look at what's around it.
   
   Actually, looking at the diff more carefully:
   ```
   @@ -131,6 +136,8 @@ protected void handleTextMessage(WebSocketSession session, TextMessage message)
   136               }
   137               return;
   138           }
   139 +         // The table page has no other requests to keep "last seen" fresh, so the ping does it.
   140 +         presence.touch(viewer.userId());
   141           long tableId = msg.path("tableId").asLong(-1);
   ```
   
   So after the early return block (lines 131-138), `presence.touch` is called. The `viewer` variable must be available at this point. If it was null, we'd have NPE. But presumably the code before (not shown in the diff) handles the null case with the early return. This seems okay.
   
   Actually wait - I need to think about whether `presence.touch` could throw. If it throws, it would be caught by the try-catch below (or not, since it's before the try). Let me look... The `presence.touch(viewer.userId())` is at line 140, before the `try` block that starts at line 142 (approximately). If `presence.touch` throws, it would propagate up. But `presence.touch` is presumably a simple database update that shouldn't throw in normal operation. If it does throw (e.g., DB connection issue), it would break the message processing. But that's a design choice, not really a bug in this PR.
   
   Let me look at the `Presence.of` query more carefully:
   
   Before:
   ```sql
   WHERE p.user_id = u.id
      AND n.last_seen > now() - :windowMs * interval '1 millisecond'
   ```
   
   After:
   ```sql
   WHERE p.user_id = u.id AND u.last_seen_at > :since
      AND n.last_seen > now() - :windowMs * interval '1 millisecond'
   ```
   
   This adds `u.last_seen_at > :since` to the practice tables check. This means a player is only "practicing" if they were seen recently AND have a practice table on a live server. This seems correct for the fix.
   
   For the seat query:
   Before: `AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)`
   After: `AND u.last_seen_at > :since`
   
   Before, a player with an ACTIVE seat would always count as playing regardless of last_seen. After, they need to be seen recently. This is the core fix.
   
   But wait - what about a player who is sitting out (`s.status = 'SITTING_OUT'`)? Before, the condition `s.status = 'ACTIVE' OR u.last_seen_at > :since` meant:
   - If ACTIVE: always playing (regardless of last_seen)
   - If SITTING_OUT: playing only if recently seen
   
   After: `u.last_seen_at > :since` means:
   - Regardless of seat status: playing only if recently seen
   
   This seems correct - a sitting-out player who hasn't been seen recently shouldn't show as playing. And an active player who hasn't been seen recently (closed tab) shouldn't show as playing either.
   
   Now let me think about the `TableActor.java` changes more carefully for race conditions:
   
   The `missedTurns` map is a regular `HashMap`. It's accessed from:
   1. `handle(Command command)` - called from the actor thread
   2. `sitOutIfAway(String playerId)` - called from the actor thread (via `call(ctx -> {...})`)
   
   Since `TableActor` uses one thread per table, and all access is on that thread, the `HashMap` should be safe. No race condition here.
   
   Let me think about another potential issue: in `sitOutIfAway`, `handle(new Command.SitOut(playerId))` is called. This processes the SitOut through the engine. But what if the engine throws `IllegalActionException`? The comment says `// throws IllegalActionException: nothing changed`. If the SitOut is illegal (e.g., player already sitting out, or no hand running), it would throw. But `sitOutIfAway` checks `isSittingOut(playerId)` first, so the player shouldn't already be sitting out. And if no hand is running... hmm, can a timeout happen when no hand is running?
   
   Actually, looking at the code flow: the timeout is scheduled in `scheduleTurn`, which is called when it's a player's turn to act. So a hand should be running. But what if between scheduling the timer and the timer firing, the hand ends? The `onTimer` method has a check:
   ```java
   private void onTimer(int token, int handNumber, Runnable work) {
       call(ctx -> {
           // ...
       });
   }
   ```
   
   And looking at the timer callback in `scheduleTurn`:
   ```java
   call(ctx -> {
       timeBanks.put(playerId, Duration.ZERO);
       turnPlayer = null;
       AppMetrics.actionTimeout();
       sitOutIfAway(playerId);
       handle(new Timeout(playerId));
   });
   ```
   
   This is a `call` without a hand number check (unlike `onTimer`). So if the hand has already ended, this would still execute. But the engine's `apply` would throw `IllegalActionException` for a Timeout on a non-running hand. That would be caught by... let me check. Actually, the `call` method probably has some error handling. But this is pre-existing behavior, not introduced by this PR.
   
   Actually wait, let me re-read. `scheduleTurn` uses `timers.schedule` which eventually calls the callback via `call`. The pre-existing code already has `handle(new Timeout(playerId))` in this callback. The PR just adds `sitOutIfAway(playerId)` before it. If the hand has already ended, both would throw. So the new code doesn't introduce a new failure mode.
   
   But there's a subtle issue: `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. If this throws (e.g., because the hand ended between timer scheduling and firing), then `handle(new Timeout(playerId))` would never be called. But in the pre-existing code, `handle(new Timeout(playerId))` would also throw. So the net effect is the same - an exception is thrown. But now instead of a Timeout exception, you get a SitOut exception. This might change error handling behavior slightly, but it's not really a bug.
   
   Actually, I realize there might be a more important issue. Let me look at `sitOutIfAway` again:
   
   ```java
   private void sitOutIfAway(String playerId) {
       int missed = missedTurns.merge(playerId, 1, Integer::sum);
       int limit = props.sitOutAfterMissedTurns();
       if (limit <= 0 || missed < limit || isSittingOut(playerId)) {
           return;
       }
       log.info("Player sat out after missed turns: table={} player={} missed={}", tableId, playerId, missed);
       handle(new Command.SitOut(playerId));
   }
   ```
   
   `handle(new Command.SitOut(playerId))` goes through the `handle` method. Inside `handle`, the switch at the top checks for `Act`, `SitIn`, `StandUp`. `SitOut` is none of these, so it falls to default. Then `engine.apply(new Command.SitOut(playerId))` is called. This should process the sit out.
   
   But wait - after `sitOutIfAway` returns, the code continues with `handle(new Timeout(playerId))`. Inside that `handle` call, the switch checks for `Act`, `SitIn`, `StandUp`. `Timeout` is none, so default. Then `engine.apply(new Timeout(playerId))` is called.
   
   But the player is now sitting out (from the SitOut in `sitOutIfAway`). Can the engine process a Timeout for a sitting-out player? This depends on the engine's implementation. The comment says "they're still checked or folded this hand" - so the engine should handle a Timeout for a sitting-out player (it would check or fold them). This seems to be the intended behavior.
   
   Now, one thing I notice: after `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, the `missedTurns` entry for the player is still in the map (since `SitOut` doesn't clear it in the switch). But since the player is now sitting out, they won't be scheduled for turns, so the entry will just sit there. When they sit back in, `SitIn` clears it. This is fine.
   
   Let me look at another potential issue: the `isSittingOut` method:
   ```java
   private boolean isSittingOut(String playerId) {
       return engine.view(null).seats().stream().filter(s -> playerId.equals(s.playerId()))
               .findFirst().map(TableView.SeatView::sittingOut).orElse(true);
   }
   ```
   
   If the player is not found in the seats, `orElse(true)` returns true. This means "if we can't find the player, treat them as sitting out." This prevents a SitOut for a player who isn't at the table. But could this mask a bug where the player should be at the table but isn't found? In normal operation, if a player has a turn, they should be at the table. So this seems like a reasonable defensive check.
   
   Let me think about whether there's an issue with the `missedTurns` counter and the `SitOut` command. When `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, this processes the SitOut through the engine. But the `missedTurns` counter was already incremented (via `merge` at the top of `sitOutIfAway`). The counter is not decremented or cleared. But since the player is now sitting out, they won't get more turns, so the counter won't be incremented again. When they sit back in, `SitIn` clears the counter. This seems correct.
   
   Now let me think about the `TableRuntimeProperties` change:
   ```java
   sitOutAfterMissedTurns = sitOutAfterMissedTurns == null ? 2 : sitOutAfterMissedTurns;
   ```
   
   The default is 2 (two missed turns). The `withClock` method passes it through:
   ```java
   return new TableRuntimeProperties(
       actionTimeoutMs == null ? actionTimeout : Duration.ofMillis(actionTimeoutMs),
       timeBankMs == null ? timeBank : Duration.ofMillis(timeBankMs), nextHandDelay, botThinkTime,
       sitOutAfterMissedTurns);
   ```
   
   This preserves the `sitOutAfterMissedTurns` value when creating a per-table override. That seems correct.
   
   `defaults()` now passes 5 nulls:
   ```java
   return new TableRuntimeProperties(null, null, null, null, null);
   ```
   
   Which will default to 2. Correct.
   
   Let me look at the test in `TableActorTest`:
   ```java
   private static final TableRuntimeProperties PROPS = new TableRuntimeProperties(
       Duration.ofSeconds(30), Duration.ofSeconds(45), Duration.ofSeconds(4), Duration.ofSeconds(1), 2);
   ```
   
   This creates properties with `sitOutAfterMissedTurns = 2`. The test `twoMissedTurnsInARowSitThePlayerOut` expects the player to be sat out after 2 missed turns. Let me trace through:
   
   - Hand 1: player times out → `sitOutIfAway` → `missedTurns.merge` → 1. `missed < limit` (1 < 2) → return. No sit out.
   - Hand 2: player times out → `sitOutIfAway` → `missedTurns.merge` → 2. `missed >= limit` (2 >= 2) → `handle(new SitOut)`. Player is sat out.
   
   That matches the test. Good.
   
   Now, one thing I want to check: does the `missedTurns` counter reset between hands? Looking at the code, `StartHand` is not in the switch, so the counter is NOT reset between hands. This is the intended behavior (two missed turns across two hands). But what about `EndHand`? Also not in the switch. So the counter persists. Good.
   
   But wait - what about a player who misses a turn, then the hand ends (everyone folds), then in the next hand they're dealt in and miss again? The counter would be 1 → 2 → sit out. But what if they missed the turn in hand 1, then in hand 2 they're not dealt in (e.g., sitting out manually)? The `SitOut` command doesn't clear the counter. Then when they sit back in, `SitIn` clears it. So the counter persists through manual sit-out. Is this a problem? If they sat out manually and then sat back in, the counter should probably be cleared. And it is - `SitIn` clears it. So this is fine.
   
   Actually, wait. Let me re-read the switch:
   ```java
   case Act a -> missedTurns.remove(a.playerId());
   case Command.SitIn c -> missedTurns.remove(c.playerId());
   case Command.StandUp c -> missedTurns.remove(c.playerId());
   ```
   
   What about `SitOut`? It's not in the switch. So if a player sits out manually (via UI), the counter isn't cleared. But when they sit back in, `SitIn` clears it. So the counter is effectively cleared when they rejoin. This seems fine.
   
   But there's a subtle issue: if a player sits out manually (counter not cleared), and then the table auto-sits them out (but they're already sitting out), the `isSittingOut` check would catch this and return early. So no double-sit-out. Good.
   
   Let me look at one more thing: the `handle` method's switch. It's at the top of `handle`, before `engine.apply`. So for every command, the switch runs first. For `Act`, `SitIn`, `StandUp`, it removes from `missedTurns`. For everything else, it does nothing. This is correct.
   
   But wait - there's a potential issue with the order of operations. The switch removes from `missedTurns` BEFORE the engine processes the command. So if `Act` is processed, the counter is removed before the engine acts on it. This is fine since the counter is only used for missed turns, not for successful actions.
   
   Now, one more thing: the `handle` method is called from multiple places. The switch at the top runs for EVERY command, including commands dispatched from `sitOutIfAway` (which calls `handle(new Command.SitOut(playerId))`). For `SitOut`, the switch does nothing (default case). For `Timeout` (also dispatched from the timer callback), the switch does nothing. This is all correct.
   
   Let me think about whether there's a correctness issue with the `Presence` SQL change. The old query had:
   ```sql
   AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)
   ```
   
   The new query has:
   ```sql
   AND u.last_seen_at > :since
   ```
   
   This means a player who is sitting out (`s.status = 'SITTING_OUT'`) and was seen recently would now show as "playing". Before, a sitting-out player who was seen recently would also show as playing (since `u.last_seen_at > :since` was part of the OR). So the behavior for sitting-out players is the same. The change only affects ACTIVE players who haven't been seen recently - they no longer show as playing. This is the intended fix.
   
   Actually wait, let me re-read the old condition: `s.status = 'ACTIVE' OR u.last_seen_at > :since`. This means:
   - ACTIVE seat → always playing (regardless of last_seen)
   - Non-ACTIVE seat → playing if recently seen
   
   New condition: `u.last_seen_at > :since`. This means:
   - Any seat → playing only if recently seen
   
   So the change is: ACTIVE players who haven't been seen recently no longer show as playing. This is correct for the fix.
   
   But what about a player who is actively playing but their `last_seen_at` isn't being updated? That's the whole point of the `TableSocketHandler` change - to update `last_seen_at` on every message (including pings). So as long as the socket is open and sending pings, `last_seen_at` will be fresh.
   
   But what if the `presence.touch` call fails or is throttled? The `LastSeenFilter` and `Presence.touch` write at most once per `last-seen-interval` (1 min). So `last_seen_at` is updated at most every minute. The `online-window` is 2 minutes. So a player who is actively playing but whose socket isn't sending messages for 2 minutes would go offline. But the ping is every 25 seconds, so this shouldn't happen in normal operation.
   
   Let me check if there's an issue with the `presence.touch` being called on every message but the throttle being per `last-seen-interval`. If the throttle is in `Presence.touch`, then calling it on every message is fine - it just won't write more often than once per interval. The test `TableSocketPresenceTest` overrides `touch` to record calls, so it shows that `touch` is called on every message. But the actual `touch` method (in the real `Presence` class) presumably throttles the write. This is fine.
   
   I think the main correctness concerns are:
   
   1. **`sitOutIfAway` calling `handle` which might throw**: If `SitOut` is illegal (e.g., no hand running), `handle` would throw `IllegalActionException`. But since the timeout only fires during a hand, this shouldn't happen in practice. However, there could be a race where the hand ends between timer scheduling and firing. The pre-existing code already has this issue with `handle(new Timeout(playerId))`, so the PR doesn't make it worse.
   
   2. **`missedTurns` map not being cleared for players who leave**: If a player stands up, `StandUp` clears it. If a player is sat out and the table is later closed, the map entry persists but the actor is discarded. Not a real issue.
   
   3. **The `isSittingOut` method returns `true` for unknown players**: This is defensive but could mask bugs. Low severity.
   
   Actually, let me look more carefully at one thing. In the `scheduleTurn` timeout callback:
   ```java
   timeBanks.put(playerId, Duration.ZERO);
   turnPlayer = null;
   AppMetrics.actionTimeout();
   sitOutIfAway(playerId);
   handle(new Timeout(playerId));
   ```
   
   `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. Inside `handle`, after the switch, it does:
   ```java
   boolean wasRunning = engine.isHandRunning();
   TableEngine.Snapshot before = command instanceof StartHand && !wasRunning ? engine.snapshot() : null;
   List<TableEvent> events = engine.apply(command);
   ```
   
   For `SitOut`, `wasRunning` would be true (we're in a hand). `before` would be null (not StartHand). `engine.apply(new SitOut)` processes the sit out. Then back in the timeout callback, `handle(new Timeout(playerId))` is called. For `Timeout`, `wasRunning` is... still true? The engine should still be running the hand. `engine.apply(new Timeout)` processes the check/fold.
   
   But wait - does `handle` do anything after `engine.apply`? Let me look at the full `handle` method... I only see part of it in the diff. The diff shows lines 292-301 (the beginning of `handle`), and the new `sitOutIfAway` method. The rest of `handle` isn't shown. But based on the structure, `handle` probably processes events, checks for hand end, etc.
   
   One concern: `sitOutIfAway` calls `handle(SitOut)`, which might trigger `onHandEnded` if the SitOut causes the hand to end. Then `handle(Timeout)` would try to process a Timeout on a hand that has already ended. But SitOut shouldn't end the hand - it just marks the player as sitting out for future hands.
   
   Actually, I think the code is correct as written. The SitOut is applied before the Timeout, so the player is marked as sitting out, then the Timeout processes the check/fold for the current hand. The SitOut event is "logged within the hand" as the comment says.
   
   Let me think about one more potential issue: the `missedTurns` counter is per-player per-table. But what if a player has multiple seats? The comment says `table_seats` has one row per player per table. So `missedTurns` keyed by `playerId` is fine within a single table's actor.
   
   I think the main things to report are:
   
   1. Potential issue with `sitOutIfAway` calling `handle` which could throw and prevent the subsequent `handle(Timeout)` from executing. But this is a pre-existing concern.
   
   2. The `missedTurns` counter persists across hands, which is intentional but could be surprising. Not a bug.
   
   3. Actually, let me look at one more thing. In `handle`, the switch is at the very top. But `sitOutIfAway` is called from within a timer callback that also calls `handle`. So the sequence is:
   - Timer fires → `sitOutIfAway` → `handle(SitOut)` → switch (does nothing for SitOut) → `engine.apply(SitOut)` → ... 
   - Back in timer callback → `handle(Timeout)` → switch (does nothing for Timeout) → `engine.apply(Timeout)` → ...
   
   This seems correct. The switch in `handle` is designed to clear the counter on successful actions, not on timeouts or sit-outs.
   
   Actually, I just realized something. Let me look at the `handle` method signature and the `missedTurns` removal more carefully:
   
   ```java
   private List<TableEvent> handle(Command command) {
       switch (command) {
           case Act a -> missedTurns.remove(a.playerId());
           case Command.SitIn c -> missedTurns.remove(c.playerId());
           case Command.StandUp c -> missedTurns.remove(c.playerId());
           default -> { }
       }
       boolean wasRunning = engine.isHandRunning();
       ...
   }
   ```
   
   The `switch` uses pattern matching. `Act`, `SitIn`, `StandUp` are specific command types. `SitOut` and `Timeout` fall to `default`. This is correct.
   
   But wait - what about `StartHand`? When a new hand starts, the `missedTurns` counter is NOT reset. This is intentional (the counter tracks across hands). But what about a player who was dealt out (e.g., busted)? They wouldn't get a turn, so the counter wouldn't be incremented. And when they rebuy and sit in, `SitIn` clears the counter. Fine.
   
   I think the code is mostly correct. Let me look for any subtle bugs...
   
   One thing: in `sitOutIfAway`, after `handle(new Command.SitOut(playerId))`, the `missedTurns` entry for the player is still there (with value 2, the limit). If the player is then checked/folded (via the subsequent `handle(Timeout)`), and the hand ends, and a new hand starts, the player is sitting out so they won't get a turn. The counter stays at 2. When they sit back in, `SitIn` clears it. Fine.
   
   But what if the player is sitting out and a new hand starts? They're not dealt in. No turn is scheduled. No timer fires. No issue.
   
   What if the player sits back in (`SitIn` clears counter), then in the same hand (or next hand) they miss a turn? Counter goes to 1. Next missed turn → 2 → sit out. Correct.
   
   I think the code is correct. Let me check for any null safety issues...
   
   `props.sitOutAfterMissedTurns()` - the `TableRuntimeProperties` constructor ensures this is never null (defaults to 2). And `withClock` preserves it. So `limit` is never null. Good.
   
   `missedTurns.merge(playerId, 1, Integer::sum)` - `playerId` is a String from the timer callback. It's the same `playerId` used in `scheduleTurn`, which is the player's ID. Should never be null.
   
   `engine.view(null)` in `isSittingOut` - passing null for the viewer. This is presumably to get the full view without filtering. Should be fine.
   
   Let me look at one more potential issue: the `handle` method is now called recursively (from `sitOutIfAway` which is called from the timer callback, which is called from `onTimer` or similar). Is there a risk of infinite recursion? No - `sitOutIfAway` calls `handle(SitOut)`, which doesn't call `sitOutIfAway`. And `handle(Timeout)` doesn't call `sitOutIfAway` either. So no recursion.
   
   I think the code is correct. The main things I'd flag:
   
   1. The `missedTurns` map grows unbounded for players who time out but never act, sit in, or stand up. But since it's per-table-actor, it's bounded by the number of players who've been at the table. Not a real issue.
   
   2. Actually, I want to check one more thing. The `handle` method's switch removes from `missedTurns` for `Act`, `SitIn`, `StandUp`. But what about `Rebuy`? If a busted player rebuys, does that clear the counter? Looking at the switch, `Rebuy` would fall to `default`. But a rebuy is followed by a `SitIn` (presumably), which would clear the counter. Or maybe not - maybe rebuy auto-sits-in. Let me think...
   
   Actually, I don't have enough context to know the exact flow of rebuy. But the description says "Acting, I'm back or standing up start the count again." "I'm back" is presumably `SitIn`. So if rebuy doesn't auto-sit-in, the player would need to press "I'm back" to clear the counter. If rebuy does auto-sit-in, `SitIn` would clear it. Either way, the counter is cleared when the player becomes active again.
   
   I think the code is correct. Let me finalize my findings.
   
   Actually, one more thing. Let me look at the test `TableSocketPresenceTest`:
   ```java
   private final Presence presence = new Presence(null, Clock.systemUTC(),
           new FriendProperties(null, null, null, null, null)) {
       @Override
       public void touch(UUID userId) {
           touched.add(userId);
       }
   };
   ```
   
   This creates a `Presence` with null dependencies (null JDBC, system clock, null FriendProperties). The `touch` method is overridden to just record the call. The `TableSocketHandler` is created with `null` for most dependencies:
   ```java
   private final TableSocketHandler handler = new TableSocketHandler(null, null, null, null, presence);
   ```
   
   This should work for the test since only `presence.touch` is called, and `presence` is the mocked version. The other nulls shouldn't matter since they're not used in the code paths being tested.
   
   But wait - `afterConnectionEstablished` does:
   ```java
   UUID userId = (UUID) session.getAttributes().get(USER_ID);
   WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, BUFFER_LIMIT_BYTES);
   bySessionId.put(session.getId(), new Viewer(safe, userId));
   presence.touch(userId);
   ```
   
   This uses `bySessionId` which is a field on `TableSocketHandler`. It's initialized in the constructor. Since the constructor is called with nulls for other params but the `bySessionId` is created in the constructor (presumably as a field initializer), it should be fine.
   
   And `handleTextMessage` (called via `handleMessage`):
   ```java
   presence.touch(viewer.userId());
   ```
   
   This accesses `viewer` which is looked up from `bySessionId`. Since the session was registered in `afterConnectionEstablished`, it should be found.
   
   But wait - `handleMessage` might do other things before reaching `presence.touch`. Let me look at the flow. The test sends `{"type":"ping"}`. The handler probably processes pings specially. Looking at the diff context, the `presence.touch` is at line 140, after some early-return logic. For a ping, the code might handle it before or after the `presence.touch` line.
   
   Actually, looking at the test:
   ```java
   handler.handleMessage(session, new TextMessage("{\"type\":\"ping\"}"));
   ```
   
   And the assertion:
   ```java
   assertThat(touched).containsExactly(user, user, user);
   assertThat(sent).containsExactly("{\"type\":\"pong\"}", "{\"type\":\"pong\"}");
   ```
   
   So each ping results in one `touch` and one `pong` sent. The `presence.touch` is called before the ping is processed (since it's at line 140, before the `try` block that handles the message). And the pong is sent as part of the ping handling. This seems correct.
   
   But wait - `handleMessage` is `AfterConnectionEstablished` + 2 pings = 3 touches. The first touch is from `afterConnectionEstablished`, the next two from the two pings. That matches `containsExactly(user, user, user)`. Good.
   
   I don't see any clear bugs. Let me think about edge cases one more time...
   
   Actually, I want to look at one thing more carefully. In `TableActor.handle`:
   ```java
   switch (command) {
       case Act a -> missedTurns.remove(a.playerId());
       case Command.SitIn c -> missedTurns.remove(c.playerId());
       case Command.StandUp c -> missedTurns.remove(c.playerId());
       default -> { }
   }
   ```
   
   What if `a.playerId()` returns null? Then `missedTurns.remove(null)` would be called. `HashMap.remove(null)` is valid in Java (it removes the null key or does nothing). So no NPE. But if `playerId` is null, the `merge` in `sitOutIfAway` would also use null as a key, which is fine for HashMap. But it would mean all null-playerId commands share the same counter. This is unlikely to happen in practice since player IDs should never be null.
   
   I think the code is correct overall. Let me report my findings.
   
   Actually, one more thing I want to check. The `missedTurns` counter is incremented in `sitOutIfAway` via `merge`. But `sitOutIfAway` is only called from the timeout callback. So the counter is only incremented when a player's time runs out. It's cleared when they act, sit in, or stand up. This seems correct.
   
   But what about a player who is sitting out (manually) and then a new hand starts? They're not dealt in, so no turn is scheduled, no timer fires, no counter increment. The counter stays at whatever it was. When they sit back in, it's cleared. Fine.
   
   What about a player who times out, gets checked/folded, and the hand ends? The counter is 1. Next hand, they time out again, counter is 2, sit out. Correct.
   
   What about a player who times out, gets checked/folded, and then the next player also times out? Both players' counters are incremented independently. Correct.
   
   I'm satisfied the code is correct. Let me write my findings.
   
   Actually, wait. Let me re-examine one thing. The `handle` method is called for EVERY command. The switch at the top removes from `missedTurns` for `Act`, `SitIn`, `StandUp`. But what about commands like `Bet`, `Raise`, `Check`, `Fold`? Are these separate command types or are they all `Act`?
   
   Looking at the import and usage, `Act` seems to be a single command type that wraps an action (call, check, bet, raise, fold). So `case Act a` covers all these actions. Good.
   
   What about `AllIn`? If it's a separate command type, it wouldn't be caught by `case Act a`. But looking at the engine, `AllIn` is probably an `ActionType` within an `Act` command. So it should be fine.
   
   What about `StartHand`? When a new hand starts, the counter is NOT reset. This is intentional.
   
   What about `EndHand`? Not in the switch, so counter persists. Correct.
   
   I'm now confident the code is correct. Let me finalize.

   Actually, let me reconsider one thing. The `handle` method processes `SitOut` called from `sitOutIfAway`. Inside `handle`, after the switch, it does:
   ```java
   boolean wasRunning = engine.isHandRunning();
   TableEngine.Snapshot before = command instanceof StartHand && !wasRunning ? engine.snapshot() : null;
   List<TableEvent> events = engine.apply(command);
   ```
   
   For `SitOut`, `wasRunning` is true (we're in a hand). `before` is null. `engine.apply(SitOut)` processes the sit out. Then the rest of `handle` processes the events.
   
   But what does the rest of `handle` do? I can't see it in the diff. It probably publishes events, checks for hand end, etc. If `SitOut` triggers `onHandEnded` (unlikely), it could cause issues. But `SitOut` shouldn't end a hand.
   
   After `handle(SitOut)` returns, the timer callback continues with `handle(Timeout)`. This processes the check/fold for the sitting-out player. This should work correctly.
   
   OK, I'm satisfied. Let me write my final findings.
   
   Hmm, actually one more thing. Let me look at whether `missedTurns` could have a concurrency issue. The `TableActor` uses a single thread per table. All access to `missedTurns` is on that thread. The `call` method ensures callbacks run on the actor thread. So no concurrency issue.
   
   But wait - `missedTurns` is declared as `private final Map<String, Integer> missedTurns = new HashMap<>();`. It's a regular `HashMap`, not a `ConcurrentHashMap`. But since all access is on the actor thread, this is fine.
   
   Let me also check: is `missedTurns` ever accessed from outside the actor thread? Looking at the code, it's only accessed in `handle` (actor thread) and `sitOutIfAway` (called from actor thread via timer callback). So no issue.
   
   One final check: the `handle` method is now longer (with the switch at the top). Does this affect any performance? The switch is O(1) for the common cases. No performance issue.
   
   I think the code is correct. I'll report a few minor observations.
   
   Actually, I just thought of something. In `sitOutIfAway`:
   ```java
   int missed = missedTurns.merge(playerId, 1, Integer::sum);
   int limit = props.sitOutAfterMissedTurns();
   if (limit <= 0 || missed < limit || isSittingOut(playerId)) {
       return;
   }
   ```
   
   The order of checks is: `limit <= 0` first (fast path for "never"), then `missed < limit`, then `isSittingOut`. The `isSittingOut` check is the most expensive (it queries the engine). So the order is optimized for the common case. Good.
   
   But there's a subtle issue: `isSittingOut` is checked AFTER `missedTurns.merge`. So even if the player is already sitting out, the counter is incremented. This means the counter could grow beyond the limit for a sitting-out player. But since the player is sitting out, they won't get more turns, so the counter won't grow further. And when they sit back in, `SitIn` clears it. So this is not a real issue, just a minor inefficiency.
   
   Wait, actually, can a sitting-out player get a turn? If they're sitting out, they shouldn't be dealt in, so no turn should be scheduled. So `sitOutIfAway` shouldn't be called for a sitting-out player. The `isSittingOut` check is a defensive measure. The counter increment before the check is harmless.
   
   OK, I'm truly done now. Let me write my findings.

## Lead agent

Let me analyze the findings from the specialist agents and make decisions about which to keep, merge, drop, and what severity to assign.

Findings:
1. [1] security | low | Player identifier in log message - UUIDs in logs. This is very minor. UUIDs are not personally identifying. This is borderline style vs substance. I'll drop it as it's not a real security concern - UUIDs in logs are standard practice and not sensitive.

2. [2] tests | medium | SitIn resetting the missed-turn counter is untested - This is a genuine gap. The SitIn path is the "I'm back" recovery mechanism after auto-sit-out. Without a test, a regression could silently break the recovery path. Medium severity seems right.

3. [3] tests | medium | sitOutAfterMissedTurns = 0 (disabled) is untested - The guard for disabling the feature is untested. A regression changing `<= 0` to `< 0` would go unnoticed. This is a real gap. Medium severity seems appropriate, though it could be low since it's a configuration edge case.

4. [4] tests | low | Multiple timeouts within a single hand are untested - The counter accumulating across streets within one hand is untested. Low severity, it's a reasonable test gap but the behavior is straightforward.

5. [5] tests | low | StandUp resetting the missed-turn counter is untested - Similar to SitIn but for StandUp. Low severity since it mirrors the already-tested Act reset.

6. [6] correctness | low | SitOut before Timeout can suppress the Timeout on SitOut failure - This is a real concern. If SitOut throws, Timeout never executes. This could leave a turn unhandled. Low severity because it's an edge case (SitOut throwing is unlikely), but it's a genuine correctness issue.

7. [7] correctness | low | missedTurns counter incremented before isSittingOut check - The counter grows for sitting-out players. Harmless in practice but slightly unclean. Low severity.

Now let me decide:

- [1]: Drop. UUIDs in application logs are standard practice and not a security concern. This is style/best-practice rather than a real issue.
- [2]: Keep. Medium. Real test gap for a critical recovery path.
- [3]: Keep. Could merge with [2] as "untested branches of auto-sit-out logic"? They're different enough - one is about the SitIn recovery path, the other about the disabled configuration. I'll keep them separate but maybe group [2] and [3] together? Actually, they test different things: [2] is about the recovery mechanism, [3] is about the feature being disabled. They're genuinely different problems. Keep separate.
- [4]: Keep. Low. Genuine gap but low risk.
- [5]: Keep. Low. Similar to [2] but for a different command. Could I merge [2] and [5]? They're both about the missedTurns.remove() in the switch statement, but for different commands. The SitIn one is more important (it's the recovery path after auto-sit-out), while StandUp is less critical. I'll keep them separate since they're distinct branches with different importance.
- [6]: Keep. Low/Medium. This is a real correctness concern - if SitOut throws, Timeout is skipped. I'll rate it low since SitOut throwing is unlikely but it's a valid concern.
- [7]: Keep. Low. The counter increment before the guard is slightly unclean but practically harmless.

Actually, let me reconsider [4] and [5]. [4] is about multiple timeouts within a single hand - this tests that the counter accumulates correctly across streets. [5] is about StandUp clearing the counter. These are genuinely different test scenarios.

Could I merge [2] and [5]? They're both about the switch statement at line 292-297. But [2] is specifically about the SitIn recovery path (most important), and [5] is about StandUp (less important, mirrors Act which is tested). They're on adjacent lines but test different scenarios. I'll keep them separate.

Actually, let me reconsider whether to drop [5]. The StandUp case at line 296 mirrors the Act case at line 294, which IS tested. The risk of regression is lower because if someone removes the StandUp case, it's a simple one-liner that's visually parallel. But it's still a distinct branch. I'll keep it at low severity since the specialist flagged it and it's a genuine gap, even if low risk.

Let me also reconsider [1]. The security agent itself says "Low severity because UUIDs are not personally identifying on their own." This is really a style/operational concern, not a security vulnerability. I'll drop it.

For [7], the specialist says "In practice this is harmless." But it's still a code cleanliness issue that could become a problem if the timer logic changes. I'll keep it at low.

Verdict: The PR is generally solid. The main risks are untested branches (especially the SitIn recovery path) and the SitOut-before-Timeout ordering. These are worth a careful look but not necessarily blockers. I'd say "comment" - worth a careful look but not necessarily blocking.

Actually, finding [6] is a real correctness issue that could cause a turn to be unhandled. That's a potential bug. But it's an edge case. And the test gaps are real but not blockers. I'll go with "comment" since there's nothing that would cause immediate harm in production, but several things are worth addressing.

Wait, let me reconsider [6]. If SitOut throws and Timeout is skipped, the turn is unhandled. This could leave a hand stuck. That's potentially "high" in terms of impact (stuck hand = outage for that table). But the probability is low (SitOut would need to throw). I'll keep it as "low" since the specialist rated it low and the probability is low.

Final decision:
- Drop [1]: UUIDs in logs are standard, not a security issue.
- Keep [2], [3], [4], [5], [6], [7].
- Verdict: "comment" - the PR is solid but has untested branches and a minor ordering concern worth addressing.

