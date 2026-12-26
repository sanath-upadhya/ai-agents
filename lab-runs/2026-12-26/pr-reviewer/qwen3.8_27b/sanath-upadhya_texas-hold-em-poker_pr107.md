## Review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

### Summary

This PR fixes two related issues: (1) players who closed their tab still showed as 'online/playing' to friends because a seat at an open table was counted as playing without a last-seen check, and (2) absent players were never sat out, so they kept paying blinds. The fix adds a last-seen recency requirement to the 'playing' status query in Presence, touches last_seen on every WebSocket message (including the 25 s ping), and auto-sits-out a player after two consecutive action timeouts. The change is well-scoped, backed by new and updated tests, and low risk overall.

### Likely bugs

- **[low] missedTurns reset happens before engine.apply validates the command**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:293`
  The switch at the top of handle() removes the missedTurns entry for Act/SitIn/StandUp before engine.apply(command) is called. If the engine rejects the command (e.g. an Act that arrives after the turn already passed, or a SitIn on a full table), the counter is still cleared. For Act this is arguably fine (the player did attempt to act), but for SitIn/StandUp a rejected command silently resetting the counter could let a player accumulate one fewer missed turn than intended. In practice these rejections are rare and the counter would be reset on the next successful act anyway, so the impact is minimal.
- **[low] isSittingOut returns true when the player's seat is absent from the engine view**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:429`
  The orElse(true) default means that if a player's seat cannot be found in the engine (e.g. the seat was removed by a cash-out or an admin action but the timer for that player is still pending), sitOutIfAway will skip the sit-out. This is safe in the current design because a missing seat means the player is no longer participating, but if the engine view can transiently exclude a seat that still exists (e.g. a view cache lag), a player could avoid being sat out. Given the single-threaded actor model this is unlikely, but the default is worth a comment.

### Risky spots

- **[low] missedTurns is a plain HashMap, relying on the single-threaded actor invariant**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:99`
  The map is a non-concurrent HashMap. It is safe today because all mutations and reads happen on the actor's thread (handle, sitOutIfAway, and the timer callback dispatched via onTimer). If a future change ever calls handle or sitOutIfAway from another thread, this would be a data race. Worth a brief comment or switching to a ConcurrentHashMap to make the invariant explicit, but not a bug as written.

---
_Reviewed locally by qwen3.8:27b (246 changed lines, 1 piece). A small model can miss things and get things wrong; treat this as a second pair of eyes._
