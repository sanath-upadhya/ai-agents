## Review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

### Summary

This PR adds online status tracking for players who close their browser tab by updating Presence.java and TableSocketHandler, plus auto sit-out logic when players miss consecutive turns in TableActor. The main fix changes presence checks to require recent activity (last seen within window) rather than just having a seat at a table.

### Likely bugs

- **[high] Unhandled message types in switch statement**, `backend/src/main/java/com/poker/holdem/table/api/TableSocketHandler.java:136`
  The switch on line 147 only handles 'ping' and 'chat' types. Any other message type (including malformed JSON that passes validation) reaches `handleTextMessage` without being caught, which could lead to unexpected behavior or skipped presence updates. The switch should either handle all cases or include a default case.
- **[medium] presence.touch() not called for ping messages**, `backend/src/main/java/com/poker/holdem/table/api/TableSocketHandler.java:140`
  The PR description says 'every message including the 25 s ping' touches the user, but only line 147's case handles 'type: ping'. The `presence.touch(viewer.userId())` on line 140 is inside the default block, so it won't execute for ping messages. Only chat messages will trigger presence updates, defeating the purpose of keeping presence fresh via periodic pings.
- **[low] isSittingOut() may use wrong method to check sitting out state**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:428`
  The `isSittingOut()` method checks `sittingOut()` flag on SeatView, but the sit-out logic in `sitOutIfAway` handles the count tracking separately. If the table engine's state is inconsistent or if sitting out is set via a different mechanism, this check might not align with the actual game state when deciding whether to apply another sit-out.

### Risky spots

- **[medium] Sit-out timing could miss the intended 'before timeout' behavior**, `backend/src/main/java/com/poker/holdem/table/TableActor.java:406`
  The code comment says sit-out should happen 'Before the timeout, so it's logged within the hand'. However, `sitOutIfAway(playerId)` is called on line 406 which is inside the Timeout handler's `run()` lambda. The SitOut command (line 424) will execute as part of processing this Timeout, not before it. This may cause the SitOut to be logged after the timeout action rather than before, potentially affecting how the hand is saved.

---
_Reviewed locally by qwen3.5:9b (246 changed lines, 1 piece). A small model can miss things and get things wrong; treat this as a second pair of eyes._
