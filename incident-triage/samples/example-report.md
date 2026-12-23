> **About this example.** The program, the sample logs and this report format are real: this is the exact output of `incident-triage` run on `samples/holdem-db-disk-full.log`. The model was a scripted stand-in (a small fake Ollama server that plays back a fixed investigation), so the wording of the findings was written by hand, not by Qwen. Run it with a real model to see its own wording. The two "check by hand" marks are real: the scripted model cited lines its tool calls never showed it, and the program caught that.

# Incident triage: holdem 5xx rate above 5%

_Written by incident-triage with `scripted-demo` on 2026-12-23T04:52:58Z. It only read logs: nothing was changed on any server. The fix steps are suggestions for you to check and run._

**Likely root cause** (confidence: high): The Postgres data volume filled up while HandHistoryArchiveJob wrote large batches into hand_history_archive. With no space for WAL files, Postgres panicked and its restarts keep failing for the same reason.

## What happened

At 03:00 the nightly HandHistoryArchiveJob began copying old hands into Postgres. About four minutes in, the Postgres data volume ran out of space. Postgres crashed while writing its WAL and kept failing to restart, so the app couldn't get database connections and Caddy returned 5xx to players from 03:05 on.

## Evidence

Each line below is quoted from the logs by its number, not copied from the model's answer.

- **#55** The archive job starts at 03:00, copying hands in batches of 5000.
  ```
  #55 2026-12-21T03:00:00Z holdem-app INFO 1 --- [holdem] [scheduling-1] c.s.holdem.jobs.HandHistoryArchiveJob : HandHistoryArchiveJob started: copying hands older than 30 days to hand_history_archive (batch size 5000)
  ```
- **#69** Postgres warns that checkpoints are too frequent, a sign of very heavy writes.
  ```
  #69 2026-12-21T03:01:50Z postgres INFO [61] LOG: checkpoints are occurring too frequently (24 seconds apart)
  ```
- **#94** First error: Postgres can't extend a table file because the disk is full.
  ```
  #94 2026-12-21T03:04:41Z postgres ERROR [73] ERROR: could not extend file "base/16384/24611": No space left on device
  ```
- **#100** The archive job's failure is caused by the same 'No space left on device' error.
  ```
  #100 2026-12-21T03:04:41Z holdem-app ERROR (cont.) Caused by: org.postgresql.util.PSQLException: ERROR: could not extend file "base/16384/24611": No space left on device
  ```
- **#106** Postgres panics writing a WAL file, also out of space, and crashes.
  ```
  #106 2026-12-21T03:05:05Z postgres FATAL [61] PANIC: could not write to file "pg_wal/xlogtemp.61": No space left on device
  ```
- **#117** Postgres's automatic recovery fails for the same reason, so it can't come back on its own. _(Check by hand: the model cited this line without having read it.)_
  ```
  #117 2026-12-21T03:05:07Z postgres FATAL [88] FATAL: could not write to file "pg_wal/xlogtemp.88": No space left on device
  ```
- **#172** The app's connection pool has no connections, so requests fail (the 5xx are a symptom). _(Check by hand: the model cited this line without having read it.)_
  ```
  #172 2026-12-21T03:07:00Z holdem-app ERROR 1 --- [holdem] [HikariPool-1 housekeeper] com.zaxxer.hikari.pool.HikariPool : HikariPool-1 - Connection is not available, request timed out after 30000ms (total=10, active=0, idle=0, waiting=12)
  ```

## Timeline

- 03:00:00 HandHistoryArchiveJob starts (line #55)
- 03:01:50 Postgres: checkpoints too frequent (line #69)
- 03:04:41 Postgres: no space left on device; archive job stops (lines #94, #95)
- 03:05:05 Postgres panics on WAL write and restarts (line #106)
- 03:05:06 onward: app errors and Caddy 5xx
- 03:05 to 03:08 Postgres recovery fails on each restart (line #117)

## Suggested fix steps

1. On the server, check free space before changing anything: df -h, and docker system df to see what is using the disk.
2. Free space safely: remove unused Docker images and build cache (docker image prune, docker builder prune), or grow the volume. Don't delete files in Postgres's pg_wal folder by hand; that can corrupt the database.
3. Restart Postgres (docker compose restart postgres) and watch its log until it says 'database system is ready to accept connections'.
4. Confirm the app recovered: the HikariPool errors stop and Caddy shows 200s again.
5. Keep HandHistoryArchiveJob paused until you know how much space it needs; then run it with smaller batches, or move archived hands out of Postgres.
6. Add an alert for disk usage above 80% on the Postgres volume, so this is caught before it fills.

## What to check next

- How large is hand_history_archive now, and how much did the job add?
- Is max_wal_size set low enough that WAL can't grow large during big jobs?
- Did anything else (Docker logs, backups) also grow on the same disk?

## Notes from the program

- Read 246 log lines from samples/holdem-db-disk-full.log.
- Masked 2 secrets or email addresses before the model saw the logs.
- Used 6 of 12 steps.

