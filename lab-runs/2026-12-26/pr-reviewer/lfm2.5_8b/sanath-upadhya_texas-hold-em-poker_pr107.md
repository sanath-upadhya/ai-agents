## Review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

### Summary

The changes fix the online status for players who close their tab by ensuring presence is updated on each socket message and ping, keeping friends list current. They also adjust online detection to consider only recent activity and correctly treat absent players as sat out after a short idle period.

### Likely bugs

- **[high] Missing last_seen update on socket closure**, `backend/src/main/java/com/poker/holdem/friends/Presence.java:82`
  Previously, only messages before a tab close updated last_seen; now the handler touches presence on every message and on socket open, ensuring online status is refreshed.
- **[low] Test added to verify fix for closed tab online status**, `backend/src/test/java/com/poker/holdem/friends/FriendPresenceApiTest.java:39` (that line isn't in the diff, so check where it means)
  

### Risky spots

- **[medium] Potential NPE when seat is null**, `backend/src/main/java/com/poker/holdem/friends/Presence.java:98` (that line isn't in the diff, so check where it means)
  If a player has no seat at an open table, the new query may reference t.sitting_out leading to NullPointerException.

---
_Reviewed locally by lfm2.5:8b (246 changed lines, 1 piece). A small model can miss things and get things wrong; treat this as a second pair of eyes._
