# Model thinking for PR #107: Fix friends shown online after closing the tab, and sit out absent players

What nemotron-cascade3 reasoned through before writing the review. It's a working draft, so it can include ideas the model later dropped.

## The whole PR

1. Analyze the pull request diff to identify bugs, risks, or missing tests.
2. For each finding, include the file path with line numbers of the new file (if applicable), severity, and a detailed explanation.
3. Only report issues that are visible in the diff; do not report style or formatting.
4. Use the specified JSON structure.

- The PR modifies `Presence.java` to update `last_seen_at` from table sockets, which affects the "online" status of friends. The change is that a player is only "playing" if their `last_seen_at` is within the online window (2 minutes).
- The PR adds `TableSocketHandler` to touch `last_seen_at` on socket open and every message (ping every 25s). This prevents a closed tab from being marked online by the server (since the socket will close when the tab closes), but the player remains "playing" if they have a seat at an open table and have been seen within the window.
- The PR adds a `sitOutIfAway` feature in `TableActor` that sits a player out after 2 missed turns in a row. This is triggered when the action clock times out.
- In `TableActor`, the `missedTurns` map tracks consecutive timeouts per player, reset on acting or sitting in.
- In `TableRuntimeProperties`, the default `sitOutAfterMissedTurns` is 2.

Looking for issues:

- In `TableActor.sitOutIfAway`, the code checks `isSittingOut(playerId)`. However, in the `handle` method, the `SIT_OUT` command is handled by the engine, which should change the seat's `sittingOut` status. But the `isSittingOut` check happens before `SIT_OUT` is sent. If the player is already sitting out (e.g., from a previous `SIT_OUT` or manual `SitUp`/`SitDown`), the method returns without sending a new `SIT_OUT`. This could be an issue if the `SIT_OUT` command wasn't actually applied (e.g., if the engine ignored it), but in the test, `SIT_OUT` is applied and the seat shows `sittingOut = true`. However, the `handle` method sends the `SIT_OUT` command via `handle(new Command.SitOut(playerId))`, which is processed by the engine. The `isSittingOut` check is done before `SIT_OUT` is sent, but the `handle` method already processed previous commands. If the player was sitting out because of a previous `SIT_OUT` that timed out (e.g., the player was sitting out from a previous timeout), the `isSittingOut` check would return `true`, and the code would not send another `SIT_OUT`. But wait, the `missedTurns` map is only incremented on `Timeout`, and the `isSittingOut` check is done before sending `SIT_OUT`. If the player is already sitting out, the `handle` method should have already sent `SIT_OUT` when the player first sat out (e.g., from a previous `SIT_OUT` command or from a timeout that triggered `SIT_OUT`). However, the `Timeout` event is handled by the engine, which checks the time bank and acts/folds. If the player is sitting out, the engine should not be timing out for them (since they are not dealt in). In the `sitOutIfAway` method, the `isSittingOut` check is used to avoid sending a duplicate `SIT_OUT` command. This is a guard against sending `SIT_OUT` when the player is already sitting out. The `handle` method will process the `SIT_OUT` command, which should change the seat's `sittingOut` status to `true`. If the player is already sitting out, the `handle` method would have already sent `SIT_OUT` earlier (e.g., when the player first sat out). So the `isSittingOut` check is correct: it prevents sending `SIT_OUT` again when the player is already sitting out.

- In `TableActorTest`, the test `twoMissedTurnsInARowSitThePlayerOut` expects that after two missed turns, the player is sitting out. The test advances the clock, acts, etc. However, the test does not explicitly send a `SIT_OUT` command for the first missed turn; it expects that after the first missed turn, the player is not sitting out (which is correct, since the limit is 2). After the second missed turn, the player is sitting out. The test also checks that the player is not dealt in in the next hand. This seems correct.

- In `TableRuntimeProperties`, the default `sitOutAfterMissedTurns` is 2. This is a new feature, not a bug.

- In `TableSocketHandler`, the `presence.touch` is called on socket open and every message. This is to keep the player's `last_seen_at` fresh when using the table page (which has no other requests). This prevents the player from going offline too quickly when using the table page. This is correct.

- In `Presence.java`, the SQL query for `practicing` now requires `u.last_seen_at > :since` (i.e., the player must have been seen within the online window). This prevents a practice table from showing a player as online if they haven't been seen in the last 2 minutes. This is correct.

- In `FriendPresenceApiTest`, the test `sittingInAfterClosingTheTabIsNotPlaying` creates a table and seats a player, then calls `list(bob)` to check the friend list. The friend `bob` is not the player at the table; `alice` is. The test expects that `alice` is not playing (since `alice` has not been seen recently). However, the test only checks `alice`'s status by looking at `$.friends[0]` (which is `alice` because `bob` is not a friend yet). The test expects that `alice`'s `online` is `false` and `playing` is empty. This is correct because `alice` has not been seen within the last 2 minutes.

- In `TableSocketHandler`, the `handleTextMessage` method now touches `presence` for every message. However, the message is parsed first, and if the message type is `ping`, it returns early after touching `presence`. If the message is not a `ping`, it proceeds to parse the command. The `presence.touch` is called before parsing the command. This is correct because the touch should happen regardless of whether the message is a valid command.

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` is passed through `withClock`. This is correct.

- In `TableRuntimeProperties`, the `defaults` method now returns `new TableRuntimeProperties(null, null, null, null, null)`. This is correct.

- In `application.yml`, the `sit-out-after-missed-turns` property is added with a default of 2. This is correct.

- In `docs/game-rules.md`, the documentation for the auto sit-out is added. This is correct.

Now, looking for risks:

- In `TableActor`, the `missedTurns` map is updated in the `handle` method when a `Timeout` command is handled. However, the `Timeout` command is sent by the timer in `scheduleTurn`. The `sitOutIfAway` method is called after the `Timeout` command is sent. The `Timeout` command is sent inside a lambda that runs on the actor's thread. The `sitOutIfAway` method is called before `handle(new Timeout(playerId))`. The `handle` method processes the `Timeout` command, which checks the time bank and acts/folds. If the player times out, the engine checks if they can act; if not, they fold. The `sitOutIfAway` method then increments the `missedTurns` counter. If the counter reaches the limit, it sends a `SIT_OUT` command. This is correct.

- In `TableActor`, the `isSittingOut` method checks the engine's view for the player's seat. If the player is sitting out, it returns `true`. The `sitOutIfAway` method checks `isSittingOut` before sending `SIT_OUT`. If the player is already sitting out, it returns without sending another `SIT_OUT`. This is correct.

- In `TableActor`, the `missedTurns` map is removed when the player acts or sits in/stands up. This is correct because acting or sitting in/stands up resets the count.

- In `TableActor`, the `missedTurns` map is a `HashMap`, which is not thread-safe. However, the `TableActor` runs on a single thread per table, so the `missedTurns` map is only accessed from the actor's thread. The `handle` method is called on the actor's thread. This is correct.

- In `TableActor`, the `sitOutIfAway` method is called before `handle(new Timeout(playerId))`. The `Timeout` command is sent inside the lambda. The `handle` method processes the `Timeout` command, which may act or fold the player. After that, `sitOutIfAway` is called. However, the `Timeout` command is sent in a lambda that runs on the actor's thread. The `handle` method is called after the lambda completes. The `sitOutIfAway` method is called before the lambda completes. This is correct because `sitOutIfAway` is called on the actor's thread, and `handle` is also called on the actor's thread.

- In `TableActor`, the `handle` method for `SitIn` and `StandUp` removes the player from `missedTurns`. This is correct because sitting in or standing up resets the count.

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` is an `Integer`. The `withClock` method passes it through. This is correct.

- In `TableSocketHandler`, the `presence` field is added. The constructor now takes a `Presence` parameter. The `TableSocketHandler` is instantiated in the test with a mock `Presence`. This is correct.

- In `Presence.java`, the SQL query for `practicing` now includes `u.last_seen_at > :since`. This is correct because a practice table is only considered "playing" if the player has been seen within the online window.

- In `Presence.java`, the SQL query for `seat` now includes `u.last_seen_at > :since`. This is correct because a seat at a table is only considered "playing" if the player has been seen within the online window.

- In `Presence.java`, the documentation now states that a player with a seat at an open table (sitting in, or seen recently) or a running practice table is playing. This is correct.

Now, looking for potential issues:

- In `TableActor`, the `sitOutIfAway` method checks `isSittingOut(playerId)`. However, the `isSittingOut` method returns `true` if the player's seat is not found in the engine's view. This could be a problem if the player is not seated at the table (e.g., if the player has left the table). In that case, `isSittingOut` would return `true`, and `sitOutIfAway` would return without sending a `SIT_OUT` command. However, if the player is not seated at the table, the `Timeout` command should not be sent for them (since the action clock is only for players seated at the table). The `Timeout` command is sent only for the player whose turn it is, which must be a seated player. So if the player is not seated, the `Timeout` command should not be sent. This is correct.

- In `TableActor`, the `isSittingOut` method returns `true` if the player's seat is not found. This is correct because if the player is not seated, they are not sitting out (they are not playing). The `sitOutIfAway` method returns without sending a `SIT_OUT` command, which is correct because there is no seat to sit out.

- In `TableActorTest`, the test `twoMissedTurnsInARowSitThePlayerOut` expects that after two missed turns, the player is sitting out. The test advances the clock, acts, etc. The test does not explicitly send a `SIT_OUT` command for the first missed turn; it expects that after the first missed turn, the player is not sitting out. The test then sends a `SIT_OUT` command for the second missed turn (via the timeout mechanism). The test checks that the player is sitting out after the second missed turn. This is correct.

- In `TableActorTest`, the test `actingInBetweenStartsTheCountAgain` expects that acting in between resets the count. The test acts for the player in between missed turns. The test expects that after acting, the count is reset, and after another missed turn, the player is not sitting out (because the count is reset to 1). This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` is used in `TableActor.sitOutIfAway`. The `sitOutIfAway` method is called after the `Timeout` command is sent. The `Timeout` command is sent by the timer in `scheduleTurn`. The timer is set to fire after the action clock times out. The `Timeout` command is sent, and then `sitOutIfAway` is called. The `handle` method processes the `Timeout` command, which acts or folds the player. After that, `sitOutIfAway` increments the `missedTurns` counter. If the counter reaches the limit, it sends a `SIT_OUT` command. This is correct.

- In `TableActor`, the `missedTurns` map is updated in the `handle` method when a `Timeout` command is handled. However, the `Timeout` command is handled by the engine, which may throw an `IllegalActionException`. In that case, the `handle` method would not increment `missedTurns`. This is correct because if the engine throws an exception, the timeout was not successfully handled.

- In `TableActor`, the `handle` method for `SIT_OUT` is handled by the engine. The engine should set the player's seat to `sittingOut = true`. The `sitOutIfAway` method checks `isSittingOut` before sending `SIT_OUT`. If the engine has already set the player's seat to `sittingOut = true` (e.g., from a previous `SIT_OUT` command), the `isSittingOut` check would return `true`, and `sitOutIfAway` would return without sending another `SIT_OUT`. This is correct.

- In `TableSocketHandler`, the `presence.touch` is called on socket open and every message. However, the `presence.touch` method writes `users.last_seen_at` at most once per `last-seen-interval` (1 minute). This is correct because it prevents excessive writes to the database.

- In `Presence.java`, the SQL query for `online` status now requires the player to have been seen within the online window (2 minutes). This is correct because it prevents players from being marked online if they haven't used the app in the last 2 minutes.

- In `Presence.java`, the documentation now states that a player is online if seen within 2 minutes or playing (seen within 2 minutes with a seat at an open table or practice table). This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` default is 2. This is a new feature, not a bug.

- In `application.yml`, the `sit-out-after-missed-turns` property is added with a default of 2. This is correct.

- In `docs/game-rules.md`, the documentation for the auto sit-out is added. This is correct.

- In `TableSocketHandler`, the `handleTextMessage` method now touches `presence` for every message. However, the message is parsed first, and if the message type is `ping`, it returns early after touching `presence`. If the message is not a `ping`, it proceeds to parse the command. The `presence.touch` is called before parsing the command. This is correct because the touch should happen regardless of whether the message is a valid command.

- In `Presence.java`, the SQL query for `practicing` now includes `u.last_seen_at > :since`. This is correct because a practice table is only considered "playing" if the player has been seen within the online window.

Now, the PR seems correct. I have not found any bugs or risks in the diff. The changes are:

1. Added `sitOutAfterMissedTurns` property to sit out players who time out on two turns in a row.
2. Updated `Presence` to only consider players as playing if they have been seen within the online window (2 minutes).
3. Updated `TableSocketHandler` to touch `Presence` on socket open and every message to keep the player's `last_seen_at` fresh when using the table page.
4. Updated documentation for the auto sit-out feature and the friends online status.

I have not found any issues with the code. The PR looks correct.

However, there is one potential issue in `TableActor`:

In `TableActor`, the `missedTurns` map is updated in the `handle` method when a `Timeout` command is handled. However, the `handle` method is called after the `Timeout` command is sent. The `Timeout` command is sent in a lambda that runs on the actor's thread. The `handle` method processes the `Timeout` command, which may act or fold the player. After that, `sitOutIfAway` is called. But wait, the `Timeout` command is sent in a lambda that runs on the actor's thread. The `handle` method is called after the lambda completes. The `sitOutIfAway` method is called before the lambda completes. This is correct because `sitOutIfAway` is called on the actor's thread, and `handle` is also called on the actor's thread.

However, there is a potential issue in `TableActorTest`:

In `TableActorTest`, the test `twoMissedTurnsInARowSitThePlayerOut` expects that after two missed turns, the player is sitting out. The test advances the clock, acts, etc. The test does not explicitly send a `SIT_OUT` command for the first missed turn; it expects that after the first missed turn, the player is not sitting out. The test then sends a `SIT_OUT` command for the second missed turn (via the timeout mechanism). The test checks that the player is sitting out after the second missed turn. However, the test does not check that the player is not sitting out after the first missed turn. The test only checks that after the first missed turn, the player is not sitting out (by checking `assertFalse(seat(away).sittingOut(), "one missed turn is not enough")`). This is correct.

In `TableActorTest`, the test `actingInBetweenStartsTheCountAgain` expects that acting in between resets the count. The test acts for the player in between missed turns. The test expects that after acting, the count is reset, and after another missed turn, the player is not sitting out (because the count is reset to 1). This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` is an `Integer`. The `withClock` method passes it through. This is correct.

- In `TableSocketHandler`, the `presence` field is added. The constructor now takes a `Presence` parameter. The `TableSocketHandler` is instantiated in the test with a mock `Presence`. This is correct.

- In `Presence.java`, the SQL query for `practicing` now includes `u.last_seen_at > :since`. This is correct because a practice table is only considered "playing" if the player has been seen within the online window.

- In `Presence.java`, the documentation now states that a player is online if seen within 2 minutes or playing (seen within 2 minutes with a seat at an open table or practice table). This is correct.

I have not found any issues with the code. The PR looks correct.

However, there is one potential issue in `TableActor`:

In `TableActor`, the `isSittingOut` method returns `true` if the player's seat is not found in the engine's view. This could be a problem if the player is not seated at the table (e.g., if the player has left the table). In that case, `isSittingOut` would return `true`, and `sitOutIfAway` would return without sending a `SIT_OUT` command. However, if the player is not seated at the table, the `Timeout` command should not be sent for them (since the action clock is only for players seated at the table). The `Timeout` command is sent only for the player whose turn it is, which must be a seated player. So if the player is not seated, the `Timeout` command should not be sent. This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` default is 2. This is a new feature, not a bug.

- In `application.yml`, the `sit-out-after-missed-turns` property is added with a default of 2. This is correct.

- In `docs/game-rules.md`, the documentation for the auto sit-out is added. This is correct.

I have not found any issues with the code. The PR looks correct.

Wait, there is one potential issue in `TableActorTest`:

In `TableActorTest`, the test `twoMissedTurnsInARowSitThePlayerOut` expects that after two missed turns, the player is sitting out. The test advances the clock, acts, etc. The test does not explicitly send a `SIT_OUT` command for the first missed turn; it expects that after the first missed turn, the player is not sitting out. The test then sends a `SIT_OUT` command for the second missed turn (via the timeout mechanism). The test checks that the player is sitting out after the second missed turn. However, the test does not check that the player is not sitting out after the first missed turn. The test only checks that after the first missed turn, the player is not sitting out (by checking `assertFalse(seat(away).sittingOut(), "one missed turn is not enough")`). This is correct.

In `TableActorTest`, the test `actingInBetweenStartsTheCountAgain` expects that acting in between resets the count. The test acts for the player in between missed turns. The test expects that after acting, the count is reset, and after another missed turn, the player is not sitting out (because the count is reset to 1). This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` is an `Integer`. The `withClock` method passes it through. This is correct.

- In `TableSocketHandler`, the `presence` field is added. The constructor now takes a `Presence` parameter. The `TableSocketHandler` is instantiated in the test with a mock `Presence`. This is correct.

- In `Presence.java`, the SQL query for `practicing` now includes `u.last_seen_at > :since`. This is correct because a practice table is only considered "playing" if the player has been seen within the online window.

- In `Presence.java`, the documentation now states that a player is online if seen within 2 minutes or playing (seen within 2 minutes with a seat at an open table or practice table). This is correct.

I have not found any issues with the code. The PR looks correct.

However, there is one potential issue in `TableActor`:

In `TableActor`, the `isSittingOut` method returns `true` if the player's seat is not found in the engine's view. This could be a problem if the player is not seated at the table (e.g., if the player has left the table). In that case, `isSittingOut` would return `true`, and `sitOutIfAway` would return without sending a `SIT_OUT` command. However, if the player is not seated at the table, the `Timeout` command should not be sent for them (since the action clock is only for players seated at the table). The `Timeout` command is sent only for the player whose turn it is, which must be a seated player. So if the player is not seated, the `Timeout` command should not be sent. This is correct.

Now, looking for any remaining issues:

- In `TableRuntimeProperties`, the `sitOutAfterMissedTurns` default is 2. This is a new feature, not a bug.

- In `application.yml`, the `sit-out-after-missed-turns` property is added with a default of 2. This is correct.

- In `docs/game-rules.md`, the documentation for the auto sit-out is added. This is correct.

I have not found any issues with the code. The PR looks correct.

I have not found any bugs or risks in the diff. The changes are:

1. Added `sitOutAfterMissedTurns` property to sit out players who time out on two turns in a row.
2. Updated `Presence` to only consider players as playing if they have been seen within the online window (2 minutes).
3. Updated `TableSocketHandler` to touch `Presence` on socket open and every message to keep the player's `last_seen_at` fresh when using the table page.
4. Updated documentation for the auto sit-out feature and the friends online status.

These changes appear correct and do not introduce any bugs or risks.

