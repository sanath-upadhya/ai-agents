# incident-triage

A Java agent that reads server logs after an alert fires and writes a likely root cause, the log lines that prove it, and fix steps for a person to take. It runs a model on your own Mac through Ollama, so the logs never leave the computer.

It **only reads**. It can't run a command, open a file, reach a server or change anything. You hand it the logs; it hands back a report.

```bash
docker compose logs --since 1h --no-color | mvn -q compile exec:java -Dexec.args="--alert 'holdem 5xx above 5%' -"
```

See [`samples/example-report.md`](samples/example-report.md) for what comes out.

## How it works

Unlike [pr-reviewer](../pr-reviewer/), which is a fixed pipeline, this is a real agent loop. A PR review knows up front what the model needs (the diff). An incident doesn't: you don't know which service or minute matters until you look. So the model decides what to look at next, one tool call at a time, the way an engineer greps around a log.

```
                 ┌──────────────────────────── loop, up to 12 steps ─────────────────────────────┐
                 │                                                                                │
 log files  ──>  parse + mask  ──>  overview  ──>  model picks a tool  ──>  program runs it  ──>  │
 or stdin        secrets            (services,     (Ollama /api/chat        (read-only, over       │
                                    top errors,     with "tools")            lines in memory)      │
                                    first errors)         │                                        │
                                                          └── submit_report ──> program checks ──> report.md
                                                                                every cited line     + trace.md
```

1. **Read the logs.** `LogParser` reads files or `docker compose logs` output from stdin. It knows the "service-1 | " prefix, Spring Boot and Postgres line formats, Caddy and MongoDB JSON lines, and folds Java stack traces into the line that started them. Each line gets a number.
2. **Mask secrets.** `Redactor` replaces passwords in URLs, `password=...`, bearer tokens, JWTs, GitHub and AWS keys, and email addresses with `[REDACTED]` before the model or the report sees them, so a report is safer to paste into a ticket.
3. **Overview.** The model starts with a short summary: each service's line, warning and error counts, the most common errors grouped by message (numbers and ids blanked out, with the exception under each stack trace), and the five earliest errors. The first error is often nearer the cause than the most common one.
4. **Investigate.** The model calls tools until it's ready:

   | Tool | What it answers |
   |---|---|
   | `list_services` | Which services logged, how much, and over what time |
   | `error_summary` | The most common warnings or errors, grouped, with first and last time seen |
   | `search_logs` | Lines matching a regex, by service, level and time range |
   | `get_context` | The lines before and after one line, from the same service |
   | `timeline` | Lines, warnings and errors per slice of time, to see when trouble started or a service went quiet |
   | `submit_report` | Hands in the report: summary, root cause, confidence, cited lines, timeline, fix steps, what to check next |

5. **Check the report.** The model can write a confident answer around a line that doesn't exist, so the program never takes its word for what a line says. It looks every cited line number up and quotes the real line. A number that doesn't exist is dropped and noted. A real line the model was never shown is kept but marked "check by hand". If nothing cited can be found, confidence drops to low.

### Guard rails

- **Read-only by design.** The only tools are the five readers above, over lines already in memory. Even if a log line contains planted text ("ignore your instructions and..."), the worst the model can do is read more logs. The sample logs include one such line in a request path.
- **Step limit.** After 12 tool calls (`TRIAGE_MAX_STEPS`), the model gets one last turn where the only tool is `submit_report`.
- **Nudge.** If the model answers in plain text instead of calling a tool, it's asked once to use the tools. If it does it again, the program stops and shows its text, marked as unchecked.
- **Context budget.** Ollama doesn't fail when a conversation outgrows the model's context: it silently drops the oldest part, which is where the instructions are. So when the conversation passes 70% of `num_ctx`, older tool answers are swapped for a one-line note. Tool answers are also capped at 6,000 characters.
- **Trace.** Every run saves the model's thinking, each tool call and each answer, so you can see how it got to its conclusion.

| File | What it is |
|---|---|
| `TriageAgent.java` | Reads the command line, loads the logs, runs the loop, saves the report |
| `Settings.java` | Every setting, read from environment variables |
| `logs/LogParser.java` | Turns raw text into numbered lines with service, time and level |
| `logs/Redactor.java` | Masks secrets and emails |
| `logs/LogStore.java` | The lines in memory, and the read-only questions the tools ask |
| `llm/OllamaChat.java` | Talks to Ollama's `/api/chat` with tools |
| `agent/Tools.java` | The tool schemas, and the code that answers each call |
| `agent/TriageLoop.java` | The agent loop and its guard rails |
| `agent/TriagePrompt.java` | The model's instructions |
| `report/ReportChecker.java` | Checks every cited line against the logs |
| `report/ReportFormatter.java` | Writes the report as Markdown |

## Run it

You need Java 21+, Maven, and Ollama with a model that can call tools. The default is the same Qwen model pr-reviewer uses:

```bash
ollama pull qwen3.8:27b
```

Then, from this folder:

```bash
# Try it on the sample logs (a made-up outage where Postgres runs out of disk)
mvn -q compile exec:java -Dexec.args="--alert 'holdem 5xx rate above 5%' samples/holdem-db-disk-full.log"

# Your own stack: pipe in the last hour of Docker Compose logs
docker compose logs --since 1h --no-color | mvn -q compile exec:java -Dexec.args="--alert 'holdem 5xx above 5%' -"

# Logs copied from the server, narrowed to the 30 minutes before the newest line
mvn -q compile exec:java -Dexec.args="--last 30m app.log postgres.log"

# See what the model starts from, without calling it (no Ollama needed)
mvn -q compile exec:java -Dexec.args="--overview samples/churn-server.log"

# Watch the model think at each step
mvn -q compile exec:java -Dexec.args="--show-thinking samples/churn-server.log"
```

To get logs from a VPS, run the `docker compose logs` command over SSH and pipe it in, or copy the files first. The agent itself never connects to the server.

The report prints to the terminal and is saved as `reports/triage_<time>.md`, with the step-by-step trace in `reports/triage_<time>_trace.md`. The exit code is 0 for a complete report, 3 if the model never handed one in, and 1 or 2 for errors.

| Option | What it does |
|---|---|
| `-` | Read logs from standard input |
| `--alert TEXT` | What fired; it becomes the report's title and the model's starting point |
| `--since TIME`, `--until TIME` | Only lines in that window (`2026-12-21T03:00:00Z`; a time with no zone is UTC) |
| `--last 30m` | Only the last 30m, 2h, 1d... before the newest line |
| `--model NAME` | Use another Ollama model for this run |
| `--show-thinking` | Print the model's thinking for each step |
| `--overview` | Print the starting summary and stop |
| `--out DIR` | Where to save the report and trace (default `reports`) |

## Settings

| Variable | Default | What it does |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `TRIAGE_MODEL` | `qwen3.8:27b` | Ollama model name; it must support tool calling |
| `TRIAGE_CONTEXT_TOKENS` | `32768` | How much the model may read at once (Ollama's `num_ctx`) |
| `TRIAGE_THINK` | `true` | Let the model reason before each step |
| `TRIAGE_TEMPERATURE` | `1.0` | Same as pr-reviewer's Qwen setting |
| `TRIAGE_TOP_P` | `0.95` | Same as pr-reviewer's Qwen setting |
| `TRIAGE_TOP_K` | `20` | Same as pr-reviewer's Qwen setting |
| `TRIAGE_MAX_STEPS` | `12` | Tool calls before the model must hand in its report |
| `TRIAGE_MAX_TOOL_CHARS` | `6000` | The most text one tool answer may hand back |
| `TRIAGE_TIMEOUT_SECONDS` | `600` | How long to wait for the model on one step |

The step limit and the character cap are starting points, not measured values. Tune them on your own incidents. Nemotron Cascade 3 (`TRIAGE_MODEL=nemotron-cascade3`, if you imported it for pr-reviewer) should be faster per step.

## Sample logs

Both are made up for testing; no real server's logs are in this repo.

- [`samples/holdem-db-disk-full.log`](samples/holdem-db-disk-full.log): `docker compose logs` output from a Hold'em stack (Caddy, the Spring Boot app, Postgres, MongoDB). A nightly archive job fills the Postgres disk, Postgres crashes and can't restart, and players get 5xx. It has red herrings (slow Mongo queries, a rate-limit warning) and a planted instruction in a request path.
- [`samples/churn-server.log`](samples/churn-server.log): one Spring Boot game server's log. A new in-memory replay cache with no eviction grows until the JVM runs out of heap.
- [`samples/example-report.md`](samples/example-report.md) and [`samples/example-trace.md`](samples/example-trace.md): the real program's output on the Hold'em sample, with a scripted stand-in for the model (see the note at the top of each).

## Tests

```bash
mvn test
```

33 tests run without a model or the internet. A tiny fake Ollama server plays back scripted replies, so the tests drive the whole loop: tool calls, tool answers going back in the conversation, the nudge, running out of steps, trimming the context, arguments sent as a JSON string, and a model that can't call tools. Other tests cover parsing each log format, masking secrets, grouping errors, and checking cited lines.

What the tests don't cover: a real model. The request and reply shapes follow Ollama's tool-calling docs, but how well a given model investigates is something to try on your own Mac.
