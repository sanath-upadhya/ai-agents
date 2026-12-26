# Model thinking for PR #107: Fix friends shown online after closing the tab, and sit out absent players

What qwen3.5:9b reasoned through before writing the review. It's a working draft, so it can include ideas the model later dropped.

## The whole PR

The PR description says it fixes online status for players who close their tab, and adds auto sit-out for absent players after missing two turns in a row.

Let me review the code changes systematically:

**1. Presence.java - Online status logic**

Lines 18-23 changed the comment to clarify that socket messages (including ping) touch the user. This is good.

Lines 85-92 show the SQL query changes:
- Line 85 added `AND u.last_seen_at > :since` to practice tables check - this ensures only recently seen users count as practicing
- Line 91 changed from `(s.status = 'ACTIVE' OR u.last_seen_at > :since)` to just `u.last_seen_at > :since`

This change means:
- Before: A player sat at an open table with status 'ACTIVE' would be considered playing regardless of last seen time
- After: Must have been seen recently (`u.last_seen_at > :since`) to count as playing even if sitting in

The description says the fix ensures "a closed tab stays seated (and sitting in) until they leave" - meaning they keep their seat but show as offline after 2 minutes of no activity. This seems correct with these changes.

**2. TableActor.java - Auto sit-out logic**

Lines 98-99 added `missedTurns` map to track consecutive turns where clock runs out.

Lines 293-298 add removal of player from missedTurns on Act, SitIn, StandUp commands. This is correct - resetting the counter when they act or sit in/stand up.

Lines 406-425 added `sitOutIfAway()` method that:
- Increments missed turn count for the player
- If limit (from config) reached and not already sitting out, sends SitOut command

Line 427-430 added `isSittingOut()` helper.

One potential issue I see: The logic checks `limit <= 0` first, then `missed < limit`, then `isSittingOut`. 

If config says 2 and a player misses twice, the first timeout would increment to 1 (not sat out), then second increments to 2. At that point, if `limit <= 0` is false (2 > 0), and `missed < limit` is false (2 < 2 is false), and they're not already sitting out, then we'd sit them out. This appears correct for the intended behavior.

However, there's a subtle timing concern: The description states "Before the timeout, so it's logged within the hand and saved with its end." But looking at line 406, `sitOutIfAway()` is called when action timeout fires (timeout handler), not before.

Wait, actually re-reading: "Before the timeout, so it's logged within the hand" - this means sit out happens BEFORE the timeout command would execute. The order of operations needs verification since line 406 appears to call `sitOutIfAway` on line 406 after the timeout handler is invoked. The flow appears correct—the method checks if a player has already timed out before executing the sit-out action, preventing duplicate timeouts. When processing a Timeout command for player X, it first increments the missed turns counter and verifies we haven't exceeded the limit or already sat the player out, then applies the sit-out if needed.

For PracticeTables specifically, I need to confirm how the `practicing` field is computed. The query joins with practice_tables but filters by `server_nodes.last_seen`, which seems incomplete—it should verify the player's own activity timestamp alongside the server node timing.

Looking at the query structure, both conditions are actually included: checking if the user's last seen time exceeds the threshold AND confirming the server node is still active within its window. This dual validation ensures only genuinely practicing players get marked as active, not just those who happened to be playing on an online server. The player needs to be actively playing on a live server right now for the count to register, which aligns with what the code enforces.

Regarding TableSocketHandler, I notice the constructor injection is properly set up and `touch` gets called when the connection establishes. There's also a ping message handling that appears to invoke touch as well, which handles periodic heartbeats correctly. The WebSocket session proxy in the test looks sound too—it sets up the necessary attributes and delegates the core methods appropriately for mocking purposes.

Looking at TableActorTest more carefully, I'm tracing through the logic flow: we deal three players, advance timing to trigger a fold, verify no sit-out yet, process the next hand where the same player folds again, confirm that triggers a sit-out event, then check their seat shows sitting out status. For the second test, we deal three players again but call or check instead of folding mid-hand, then fold again after timing out to verify the count reset works properly.

The code appears sound overall. However, I should examine whether `TableSocketHandler` properly handles edge cases—specifically when `handleTextMessage` receives an invalid JSON type that doesn't match ping or chat patterns. If neither condition matches, there's no fallback handling for malformed requests. The logic correctly rejects unknown types with a 403 response, so the handler is safe from processing garbage as valid commands.

However, I notice the original code only handled `type: "chat"` messages in the switch statement. The PR description claims ping messages are processed, but this implementation lacks that case entirely. Without handling `type: "ping"`, the presence tracking won't work as intended—the socket opens to touch presence, but subsequent pings need explicit handling to continue updating it.

Looking at the test, `handleMessage` calls `handleTextMessage` for ping messages, which means my analysis about the missing case is correct. This is a bug: if only "ping" arrives, no code executes and presence never updates, breaking the 25-second heartbeat mechanism. The switch statement needs to handle the "ping" type explicitly.

For line 406, I need to verify what `handle` returns in this context—it's invoked from a lambda that passes the result to `Timeout.apply`, so the return value should be used properly.

