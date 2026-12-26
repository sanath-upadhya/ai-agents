# Model thinking for PR #107: Fix friends shown online after closing the tab, and sit out absent players

What qwen3.8:27b reasoned through before writing the review. It's a working draft, so it can include ideas the model later dropped.

## The whole PR

Let me carefully review this PR diff. The change addresses two issues:
1. Players shown as online after closing their tab (by requiring recent `last_seen_at` for "playing" status)
2. Auto sit-out of players who miss consecutive turns (timeout-based)

Let me analyze each file for bugs and risks.

**Presence.java changes:**
- The SQL query now requires `u.last_seen_at > :since` for both the practice table check and the table seat check.
- For the seat check: `AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)` was changed to `AND u.last_seen_at > :since`. This means even if a seat is ACTIVE (sitting in), the player must have been seen recently. This is the fix for the "closed tab" issue.
- For the practice check: `WHERE p.user_id = u.id` was changed to `WHERE p.user_id = u.id AND u.last_seen_at > :since`. This adds the recency check for practice tables too.

This looks correct for the stated purpose.

**TableActor.java changes:**
- Added `missedTurns` map to track consecutive timeouts.
- In `handle()`, for `Act`, `SitIn`, `StandUp` commands, the missedTurns for that player is removed.
- In `scheduleTurn()`, when the timeout fires, `sitOutIfAway(playerId)` is called before `handle(new Timeout(playerId))`.
- `sitOutIfAway` merges (increment) the missed turn count for the player, checks if it reaches the limit, and if so, calls `handle(new Command.SitOut(playerId))`.

Let me look for potential issues:

1. **Thread safety of `missedTurns`**: The comment says "Turns in a row each person's clock ran out; reset when they act or come back." The `missedTurns` map is a `HashMap` (not concurrent). But looking at the context, `TableActor` operates on a single thread (one thread per table). The `handle` method and `scheduleTurn` are called on the actor's thread. So this should be fine.

2. **Ordering of `sitOutIfAway` and `handle(new Timeout(playerId))`**: The `sitOutIfAway` is called BEFORE `handle(new Timeout(playerId))`. This means the SitOut command is processed before the Timeout. The comment says "Before the timeout, so it's logged within the hand and saved with its end." This seems intentional - the SitOut changes the seat state to "sitting out" but the Timeout still processes (checks or folds). This is the design.

3. **`missedTurns.remove` in `handle` for Act/SitIn/StandUp**: The switch statement at the top of `handle()` resets the missed turns counter. This is called for every command on the actor thread. The question is: does the `SitOut` command itself go through this switch? Let's check - the switch handles `Act`, `SitIn`, `StandUp`, and `default`. `SitOut` falls through to `default`, which does nothing. So when `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, the missedTurns for that player are NOT reset. That's correct - the player was sat out, so they don't need their counter reset. But wait, the player is already sitting out, so they won't be scheduled for turns anyway.

Actually, wait. Let me re-read the flow:
- `sitOutIfAway` increments the counter and if it reaches the limit, calls `handle(new Command.SitOut(playerId))`.
- Inside `handle`, the switch for SitOut falls to `default -> { }`, so missedTurns is NOT removed.
- Then `engine.apply(command)` is called with SitOut, which should mark the seat as sitting out.
- After that, `handle(new Timeout(playerId))` is called, which processes the timeout (check or fold).

This seems correct.

4. **`isSittingOut` method**: It checks the engine's view to see if the player is already sitting out. If the seat is not found, it returns `true` (default). This means if a player somehow isn't in the engine's view, they won't be sat out again. That seems reasonable.

5. **The `missedTurns` map is never cleaned up**: If a player leaves the table (stands up), their entry in `missedTurns` is removed via the `StandUp` case. If they're sat out, they stay in the map. If they come back (SitIn), the entry is removed. This seems fine.

6. **Race condition in `handle` switch**: The switch at line 293-298 removes missedTurns for Act/SitIn/StandUp commands. But what about the case where a timeout fires and the player acts between the timer being scheduled and the timer firing? Let me think... The timer is scheduled in `scheduleTurn`. If the player acts, the `handle(Act)` is called which removes the entry from `missedTurns`. But the timer is still pending. When the timer fires, it calls `sitOutIfAway` which does `missedTurns.merge(playerId, 1, Integer::sum)`. But since the entry was already removed by the Act, `merge` would create a new entry with value 1. Then it checks if `missed < limit` (1 < 2), so it returns without sitting out. That's correct behavior - the player acted, so the count starts fresh.

Wait, but there's a subtlety. The timer callback in `scheduleTurn` (line 403-407):
```java
timeBanks.put(playerId, Duration.ZERO);
turnPlayer = null;
AppMetrics.actionTimeout();
sitOutIfAway(playerId);
handle(new Timeout(playerId));
```

But what if the player already acted? The timer should have been cancelled. Let me look at how timers work... The `onTimer` method checks if the hand number and turn are still current. Let me look more carefully at the timer mechanism.

Actually, looking at the code structure, `scheduleTurn` schedules a timer that will fire after the action timeout. If the player acts, presumably the timer is cancelled. But if not, the timer fires and tries to process a Timeout for a player who already acted. The `handle(new Timeout(playerId))` would likely throw `IllegalActionException` since the turn is no longer for that player. But `sitOutIfAway` is called before that...

Hmm, but `onTimer` has a guard: "Runs a timer's work on the actor thread, unless the turn it was set for is over." So if the player acted, the timer wouldn't fire its work. So this is fine.

7. **Presence.java SQL change - the seat condition**: The original was `AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)`. The new one is `AND u.last_seen_at > :since`. 

The old condition meant: a seat counts as "playing" if the seat is ACTIVE (sitting in) OR the player was recently seen. So even if you were "sitting out" at a table, if you had a seat there and were recently seen, you were "playing."

The new condition means: a seat counts as "playing" only if the player was recently seen. The seat status doesn't matter for the "playing" determination anymore - only the recency of last_seen matters.

Wait, but what about a player who is sitting out (not ACTIVE) but recently seen? Under the old logic, the `OR u.last_seen_at > :since` would catch them. Under the new logic, `u.last_seen_at > :since` also catches them. So that's the same.

What about a player who is ACTIVE (sitting in) but NOT recently seen? Under the old logic, they'd be "playing" because of `s.status = 'ACTIVE'`. Under the new logic, they wouldn't be "playing" because `u.last_seen_at > :since` fails. This is the intended fix.

8. **Practice table check**: Added `AND u.last_seen_at > :since` to the EXISTS subquery. This means a practice table only shows "playing" if the user was recently seen. Correct for the fix.

9. **TableSocketHandler**: `presence.touch(userId)` is called on connection and on every message. This is a new dependency injected. The `touch` method presumably writes to `users.last_seen_at` at most once per interval. This seems fine.

10. **Potential issue: `presence.touch` on every message including pings**: The 25s ping means `touch` is called every 25 seconds. But `touch` is rate-limited to once per `last-seen-interval` (1 min). So this should be fine - it won't write to the DB every 25s.

11. **Let me check the `handle` method more carefully**: 

```java
private List<TableEvent> handle(Command command) {
    switch (command) {
        case Act a -> missedTurns.remove(a.playerId());
        case Command.SitIn c -> missedTurns.remove(c.playerId());
        case Command.StandUp c -> missedTurns.remove(c.playerId());
        default -> { }
    }
    ...
}
```

Wait, there's a potential issue here. The `sitOutIfAway` method calls `handle(new Command.SitOut(playerId))`. Inside `handle`, the switch runs first. Since `SitOut` falls to `default`, the missedTurns entry is NOT removed. Then `engine.apply(command)` processes the SitOut. But then, after the SitOut is processed, the original caller continues to `handle(new Timeout(playerId))`. 

The Timeout command - what happens when a player is already sitting out and a Timeout is sent? The engine should handle this gracefully (the player was sitting out, so the timeout doesn't apply, or it's a no-op). Actually, looking at the flow: `sitOutIfAway` is called in the timer callback BEFORE `handle(new Timeout(playerId))`. The SitOut marks the player as sitting out. Then `handle(new Timeout(playerId))` is called. If the engine rejects the Timeout because the player is sitting out, it would throw `IllegalActionException`. But looking at the comment: "They're still checked or folded that hand, then dealt out." So the timeout should still be processed (to check/fold) even after being sat out. The SitOut just means they won't be dealt into the NEXT hand.

Actually, I need to think about this more carefully. If `SitOut` is processed before `Timeout`, does the engine still allow the `Timeout` to process? The engine might see the player as sitting out and reject the timeout. This could be a bug - the SitOut might prevent the Timeout from processing, leaving the player's blind/commit unhandled.

But the test `twoMissedTurnsInARowSitThePlayerOut` seems to pass, and it checks that the player is "still folded" after being sat out. So presumably the engine handles this correctly.

Actually, re-reading the comment: "Before the timeout, so it's logged within the hand and saved with its end." The ordering is: SitOut first (logged in hand), then Timeout (checks or folds). The engine presumably allows both.

12. **The `missedTurns` map and the `handle` method's switch**: There's a subtle issue. When `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, this goes through the switch. The switch doesn't remove the missedTurns entry for SitOut. Then the original timer callback calls `handle(new Timeout(playerId))`. The Timeout also falls to `default`, so missedTurns is not removed. The missedTurns entry persists. 

But after being sat out, the player won't be scheduled for turns (they're not dealt into the next hand). So the entry in `missedTurns` just sits there. When the player comes back (SitIn), the switch removes it. This is fine, just a minor memory leak that's bounded.

13. **Potential issue with `missedTurns` and the `handle` method's switch placement**: The switch is at the very beginning of `handle`, before `engine.apply`. This means the missedTurns removal happens BEFORE the engine processes the command. If the engine rejects the command (throws `IllegalActionException`), the missedTurns entry has already been removed. For `Act`, this is fine - the player was attempting to act, so resetting the counter is correct even if the act fails. For `SitIn`, if the SitIn fails (e.g., table is full), the counter is still reset. For `StandUp`, if the StandUp fails, the counter is reset. These seem acceptable.

14. **One concern**: The `handle` method is called from multiple places. The `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. But `handle` is also called from the main actor thread for incoming commands. Is there a re-entrancy issue? The `handle` is called synchronously on the actor thread, so `sitOutIfAway` → `handle(SitOut)` → (back in timer callback) → `handle(Timeout)`. These are sequential on the same thread, so no re-entrancy issue.

15. **The `TableSocketPresenceTest`**: It creates a `Presence` with `null` as the first argument (probably a JDBC template). The `touch` method is overridden. This is a unit test, so it's fine.

16. **Let me look at the SQL change more carefully**:

Old:
```sql
EXISTS (SELECT 1 FROM practice_tables p JOIN server_nodes n ON n.node_id = p.owner_node
        WHERE p.user_id = u.id
           AND n.last_seen > now() - :windowMs * interval '1 millisecond') AS practicing
```

New:
```sql
EXISTS (SELECT 1 FROM practice_tables p JOIN server_nodes n ON n.node_id = p.owner_node
        WHERE p.user_id = u.id AND u.last_seen_at > :since
           AND n.last_seen > now() - :windowMs * interval '1 millisecond') AS practicing
```

The `u.last_seen_at > :since` is added to the EXISTS subquery. Since this is a correlated subquery referencing `u` from the outer query, this should work correctly. The `:since` parameter is already bound in the outer query.

17. **Potential concern with the seat condition change**: The old condition was:
```sql
AND (s.status = 'ACTIVE' OR u.last_seen_at > :since)
```
The new condition is:
```sql
AND u.last_seen_at > :since
```

But wait - what about a player who is sitting out (status != ACTIVE) but was recently seen? Under the old logic, they'd be "playing" because of `OR u.last_seen_at > :since`. Under the new logic, they'd also be "playing" because `u.last_seen_at > :since` is true. So no change there.

What about a player who is ACTIVE (sitting in) but was NOT recently seen? Old: "playing" (because of `s.status = 'ACTIVE'`). New: NOT "playing" (because `u.last_seen_at > :since` is false). This is the fix.

This is correct.

18. **One more thing to check**: The `handle` method's switch adds `missedTurns.remove` for `Act`, `SitIn`, `StandUp`. But what about `BuyIn` or `CashOut`? If a player times out and is about to be sat out, but then buys in... Actually, `BuyIn` would mean joining the table, which is different from `SitIn`. A player who is sitting out would use `SitIn` (I'm back) to rejoin. So `BuyIn` wouldn't typically happen for a sitting-out player. This seems fine.

19. **Let me check if there's a potential issue with the `sitOutIfAway` being called on the timer callback thread vs the actor thread**: The `onTimer` method says "Runs a timer's work on the actor thread, unless the turn it was set for is over." So the timer work (including `sitOutIfAway`) runs on the actor thread. This is safe for the `missedTurns` HashMap.

20. **The `withClock` method in `TableRuntimeProperties`**: It now passes `sitOutAfterMissedTurns` through. This is correct - the table's own clock settings don't affect the sit-out threshold.

Overall, this looks like a well-considered change. Let me think about what could actually be bugs or risks...

One thing I notice: in the `handle` method, the switch statement for resetting `missedTurns` is placed BEFORE `engine.apply(command)`. If `engine.apply(command)` throws an `IllegalActionException`, the method returns early (the exception propagates). But the `missedTurns` entry has already been removed. For `Act`, this is fine - the player tried to act, so resetting the counter is reasonable. But for `SitIn` or `StandUp`, if they fail, the counter is still reset. This is a minor issue but probably not a real bug since these commands should rarely fail.

Another thought: the `sitOutIfAway` method uses `handle(new Command.SitOut(playerId))` which will generate events. These events will be published to watchers. Is this the desired behavior? The PR description says "The SitOut is applied just before the timeout, so it's logged within the hand and saved with the seat when the hand ends." This seems intentional.

Let me think about whether there's a risk with the `isSittingOut` check. If the player's seat was removed from the engine (e.g., they cashed out), `isSittingOut` returns `true` (the `orElse(true)`). This means the player won't be sat out again. But they're no longer at the table, so this is correct.

Actually, I want to look more carefully at one thing. The `missedTurns` map uses `playerId` as the key. Is this a String? Looking at line 99: `private final Map<String, Integer> missedTurns = new HashMap<>();`. And in `scheduleTurn`, `playerId` is a String parameter. This seems consistent.

Let me also check: when a player is sat out and then the hand ends, does the `missedTurns` entry get cleaned up? Looking at the flow:
- Player misses turn 1: `missedTurns` gets entry for player with value 1.
- Player misses turn 2 (next hand): `missedTurns` gets value 2, reaches limit, `SitOut` is sent.
- Player is now sitting out, won't be dealt into next hand.
- Player presses "I'm back" (SitIn): `handle(SitIn)` removes the `missedTurns` entry.

What if the player never comes back? The `missedTurns` entry persists. But the player is sitting out, so they won't miss more turns. The entry is just a small memory leak that gets cleaned up when the player eventually sits in or stands up. Not a real issue.

What about a player who times out in hand 1 (value 1), then in hand 2 they're not dealt in because... wait, they ARE dealt in. The sit-out only happens after 2 consecutive misses. So in hand 2, they're dealt in and can act. If they act, the counter is reset. If they miss again, they're sat out.

Actually, I realize there might be an issue with the `missedTurns` counter and the `handle` method being called recursively. When `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, the `handle` method runs the switch (SitOut → default, no removal), then calls `engine.apply(SitOut)`, then processes events. After `handle(SitOut)` returns, the timer callback continues to `handle(new Timeout(playerId))`. This is fine - sequential calls on the same thread.

But wait - inside `handle`, after `engine.apply(command)`, there might be further processing. Let me look at the full `handle` method... I only see the beginning (lines 292-301). The rest is cut off. But the test passes, so the logic seems correct.

One more thing: the `missedTurns.remove` in the switch is done for EVERY `Act` command, even if it's not the player's turn. But that's fine - it just means the counter is reset for any player who acts, which is the desired behavior.

Actually, I want to reconsider one thing. The `handle` method's switch is:
```java
case Act a -> missedTurns.remove(a.playerId());
case Command.SitIn c -> missedTurns.remove(c.playerId());
case Command.StandUp c -> missedTurns.remove(c.playerId());
default -> { }
```

This runs at the BEGINNING of `handle`, before `engine.apply`. So even if the `Act` command is for a different player (not the one whose turn it is), it still removes their entry. But that's correct - any action by a player resets their missed turn counter.

I think this code is well-written and the tests are comprehensive. Let me look for any remaining issues...

One potential risk: the `presence.touch(userId)` call in `handleTextMessage` happens BEFORE the message is processed (line 140, before line 141). If the message processing fails (e.g., invalid JSON), the touch still happened. This is fine - the touch is just updating last_seen, and it should happen regardless of message content.

Actually, wait. Let me re-read the `handleTextMessage` flow:

```java
protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    ...
    presence.touch(viewer.userId());  // line 140
    long tableId = msg.path("tableId").asLong(-1);  // line 141
    ...
}
```

The `presence.touch` is called for every message, including pings. The ping handling is presumably in the try-catch block below. If the JSON parsing fails, the touch still happened. This is fine.

But what if `viewer.userId()` is null? Let me check... The `Viewer` record is created in `afterConnectionEstablished` with `userId = (UUID) session.getAttributes().get(USER_ID)`. If `USER_ID` is not set in the session attributes, `userId` would be null. Then `presence.touch(null)` would be called. This could be a NPE. But this is a pre-existing issue (the session would have been established without authentication), and it's not introduced by this PR. The PR just adds a new call to `presence.touch` on the same code path.

Actually, looking more carefully, the `afterConnectionEstablished` method already accesses `session.getAttributes().get(USER_ID)` and casts to UUID. If it's null, the cast would succeed (null is a valid UUID reference). So `viewer.userId()` could be null. Then `presence.touch(null)` would be called. Whether this is a problem depends on the `touch` implementation. If it does `users.findById(userId)`, a null UUID might cause issues. But again, this is a pre-existing concern, not introduced by this PR.

Let me also check: is there a potential issue with the `missedTurns` map not being thread-safe? The `TableActor` documentation says "one thread per table." The `handle` method is called on the actor's thread. The timer callbacks are dispatched to the actor's thread via `onTimer`. So all access to `missedTurns` is on a single thread. This is safe.

I think the main findings are:
1. The `missedTurns` map is a plain `HashMap` accessed on the actor thread - this is fine but worth noting.
2. The `handle` method's switch resets `missedTurns` before `engine.apply`, so a failed command still resets the counter - minor, probably fine.
3. No major bugs found.

Actually, let me reconsider one thing. The `sitOutIfAway` is called in the timer callback:

```java
timeBanks.put(playerId, Duration.ZERO);
turnPlayer = null;
AppMetrics.actionTimeout();
sitOutIfAway(playerId);
handle(new Timeout(playerId));
```

If `sitOutIfAway` calls `handle(new Command.SitOut(playerId))`, and `handle` processes the SitOut through the engine, this changes the engine state. Then `handle(new Timeout(playerId))` is called. The engine now sees the player as sitting out. Does the engine still process the Timeout correctly (check/fold)?

The test `twoMissedTurnsInARowSitThePlayerOut` verifies this: after the player is sat out, they're "still folded" in that hand. So the engine does handle this correctly.

But what if the engine's `apply(Timeout)` throws because the player is sitting out? Then the exception would propagate up through the timer callback. The `onTimer` method might catch it or not. If it's not caught, it could crash the actor thread. But the tests pass, so presumably this doesn't happen.

Actually, I just realized something. The `sitOutIfAway` method checks `isSittingOut(playerId)` and returns early if the player is already sitting out. This prevents double-sit-out. Good.

Let me also think about the `missedTurns` counter and hand transitions. The counter persists across hands. So:
- Hand 1: Player A times out → missedTurns[A] = 1
- Hand 2: Player A times out → missedTurns[A] = 2 → SitOut
- Hand 3: Player A is not dealt in (sitting out)

What if Player A acts in hand 2? → missedTurns[A] is removed. Counter resets. This is correct.

What about the `handle` method being called for commands from other players? If Player B acts, `missedTurns.remove(B)` is called, which doesn't affect Player A's entry. Correct.

I think the code is correct. Let me formulate my findings.

Actually, one more thing: the `missedTurns` map uses `String` keys (playerId). But the `handle` method's switch uses `a.playerId()` for Act. Is this the same type? Looking at the code, `scheduleTurn` takes a `String playerId`. The `Act` command presumably also has a `String playerId()`. This should be consistent.

Let me also check: is there a scenario where a player times out, the timer fires, `sitOutIfAway` is called, and then the player acts? The `onTimer` method checks if the turn is still current. If the player already acted, the timer's work won't run. So this race condition is handled.

One thing I notice: the `missedTurns` map is never cleaned up for players who leave the table through means other than SitIn/StandUp (e.g., admin removal, table closure). But these are edge cases and the entry is small. Not a real bug.

Let me look at the test `TableSocketPresenceTest` more carefully. It creates a `Presence` with `null` as the first arg. The `FriendProperties` is created with all nulls. The `touch` method is overridden to just add to a list. This is a proper unit test.

I think the PR is well-constructed. The main risks are minor:
1. The `missedTurns` HashMap is not concurrent, but it's accessed on a single thread (the actor thread), so it's safe.
2. The `handle` method resets `missedTurns` before processing the command, so a rejected command still resets the counter. This is a minor semantic issue but probably not a problem in practice.

Let me think if there are any other issues...

The SQL change in Presence.java: the `u.last_seen_at > :since` is now required for BOTH the seat check and the practice check. This is the core fix. The `:since` parameter is bound in the outer query. In the EXISTS subquery, `u` refers to the outer query's `u`. This is standard SQL correlated subquery behavior. No issue.

The `LEFT JOIN LATERAL` for the seat: the condition `AND u.last_seen_at > :since` is now inside the LATERAL subquery. This means if the player wasn't recently seen, the LATERAL subquery returns no rows, and the LEFT JOIN gives NULL for the seat columns. The "playing" status would then be false. Correct.

I'm fairly confident this PR is correct. Let me write up my findings.

Actually, one more thing I want to check. In the `handle` method:

```java
case Act a -> missedTurns.remove(a.playerId());
```

This removes the missedTurns entry for ANY Act command. But what if the Act is for a player who is NOT the current `turnPlayer`? For example, if there's a race condition where a player's act arrives after their turn was already handled (timeout). The `handle` would process the Act, remove the missedTurns entry, and then `engine.apply` would reject it (wrong turn). But the missedTurns entry is already removed. This means the player's missed turn counter is reset even though their action was rejected. 

But wait, this would only happen if the player's action arrives after the timer fired. The `onTimer` checks if the turn is still current. If the player acted, the timer wouldn't fire. So this scenario is unlikely. And even if it happens, it's a minor issue - the player acted (even if rejected), so resetting their counter is arguably correct.

I'll note this as a low-severity observation.

Let me finalize my review. I think the PR is well-constructed with good tests. The main things I'd flag:

1. The `handle` method's switch resets `missedTurns` for Act/SitIn/StandUp BEFORE `engine.apply` is called. If the engine rejects the command, the counter is still reset. Low severity.
2. The `missedTurns` map is a plain `HashMap` - safe because of single-threaded actor model, but worth noting.
3. No significant bugs found.

Actually, I want to reconsider one more time. Is there a bug with the `handle` method's switch and the `sitOutIfAway` flow?

`sitOutIfAway` calls `handle(new Command.SitOut(playerId))`. Inside `handle`, the switch runs first. `SitOut` falls to `default`, so no removal. Then `engine.apply(SitOut)` processes the sit-out. Events are generated. Then back in the timer callback, `handle(new Timeout(playerId))` is called. Inside `handle`, `Timeout` falls to `default`, no removal. Then `engine.apply(Timeout)` processes the timeout (check or fold).

But what about the `wasRunning` check in `handle`?
```java
boolean wasRunning = engine.isHandRunning();
TableEngine.Snapshot before = command instanceof StartHand && !wasRunning ? engine.snapshot() : null;
```

This is for logging purposes. For `SitOut`, `wasRunning` would be true (we're in the middle of a hand). For `Timeout`, same. No issue.

OK, I'm satisfied. The PR looks correct. Let me write the JSON response.

Wait, one more thing. Let me check if `props.sitOutAfterMissedTurns()` could return a value that's different from the configured value. In `TableRuntimeProperties`, the constructor sets the default to 2 if null. The `withClock` method passes it through. The `defaults()` method passes null, which becomes 2. So the default is 2 missed turns. This is configured in `application.yml` as `sit-out-after-missed-turns: 2`. Consistent.

The `sitOutIfAway` checks `if (limit <= 0 || missed < limit || isSittingOut(playerId))`. So with limit=2, the player is sat out when `missed >= 2`, i.e., after 2 consecutive missed turns. This matches the description "two turns in a row."

I'm confident now. Let me write the final response.

Hmm, actually let me reconsider one more potential issue. The `missedTurns` map and the `handle` method:

When a new hand starts (`StartHand` command), the `handle` method processes it. The switch falls to `default` (StartHand is not Act/SitIn/StandUp). So `missedTurns` is not affected by StartHand. This is correct - the counter should persist across hands.

But what about `BuyIn`? If a player times out and is sat out, then buys in... Actually, `BuyIn` is for joining a table, not for re-joining after being sat out. A sat-out player uses `SitIn` to come back. So `BuyIn` wouldn't apply here.

What about `StartHand` and the `missedTurns` counter? The counter persists across hands. A player who misses in hand 1 (count=1) and misses in hand 2 (count=2) gets sat out. If they act in hand 2, the counter is reset. This is correct.

OK, I'm truly satisfied now. Let me write the response.

Let me also check if there's a potential issue with the `missedTurns` counter and the `TurnTimeout` event vs the `Timeout` command. The timer callback does:
1. `sitOutIfAway(playerId)` - may call `handle(SitOut)`
2. `handle(new Timeout(playerId))` - processes the timeout

The `SitOut` is processed first, then the `Timeout`. The `SitOut` changes the seat state to "sitting out." Then the `Timeout` checks or folds the player. This means the player is marked as sitting out but still acts (checks/folds) in the current hand. This is the intended behavior per the PR description.

But what if the `Timeout` throws because the player is sitting out? The test verifies this doesn't happen. And the engine presumably allows a sitting-out player to check/fold in the current hand.

One last thing: the `missedTurns` map entry for a sat-out player persists until they SitIn. If the table is closed before they SitIn, the `TableActor` is destroyed, and the map is garbage collected. No issue.

I'll report the findings now. I think there are no high-severity bugs. There might be a couple of low-severity observations.

Actually, I want to flag one thing: the `handle` method's switch runs the `missedTurns.remove` for `Act`/`SitIn`/`StandUp` BEFORE `engine.apply`. If `engine.apply` throws `IllegalActionException` (which it can for `Act` if it's not the player's turn, or for `SitIn`/`StandUp` for various reasons), the `missedTurns` entry has already been removed. This means a failed/rejected command still resets the counter. For `Act`, this is probably fine (the player attempted to act). For `SitIn`/`StandUp`, it's less clear, but these are edge cases.

Actually, I realize there's a more subtle issue. The `handle` method is called from the timer callback with `SitOut`. Inside `handle`, the switch runs (SitOut → default, no removal). Then `engine.apply(SitOut)` is called. But what if `engine.apply(SitOut)` throws because the player is not at the table? The `isSittingOut` check uses `orElse(true)`, so if the player's seat is not found, it returns true and `sitOutIfAway` returns early. So this case is handled.

OK, I'll finalize my review. The PR is well-constructed. I'll note the minor issue with `missedTurns.remove` before `engine.apply` as a low-severity observation, and maybe the thread-safety comment.

