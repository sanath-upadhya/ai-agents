# control-plane

A local-first control plane for the agents in this repo: it registers them,
launches runs, watches them, can kill them, pauses them for your approval
before consequential actions, caps their budgets, and keeps a durable,
tamper-evident record of everything — so an agent run is something you
operate, not a terminal you babysit. It runs on your own Mac, on localhost
only, against the same local models through Ollama that the agents already use.

It wraps two agents that prove both shapes in this repo:

- [test-writer](../test-writer/) — a true agent **loop**: the model picks
  tools, and `finish` is gated in code on the latest saved tests passing.
- [docs-sync](../docs-sync/) — a **pipeline**, not an agent: the program
  decides where to look and whether a fix is safe, and the model has no tools.
  The registry labels it `pipeline`, because that is what it is.

The other nine modules are registered as disabled stubs, so the registry
shows the whole repo. Traces and eval gates are M3, multiagent orchestration
M4, a read-only public replay M5. Nothing here is a chatbot, a new agent
framework, or a hosted service: agents keep their own loops and pipelines,
and the plane wraps them as subprocesses.

Milestones: M1 registry + durable run state. **M2 (this) policy, identity,
approvals, budgets, scoped secrets, hash-chained audit, Tier-1 events.**

## Run it

You need Java 21 and Maven, the same as every other module here.

```sh
cd control-plane
mvn -q test                 # the test suite; no model or network needed
mvn -q spring-boot:run      # UI and API on http://127.0.0.1:8090
```

Then open <http://127.0.0.1:8090>: the registry, a launch form, the
approval queue, the run list with live usage, a run detail view (grants,
budget, usage, audit trail), and a live log tail per run.

```sh
# docs-sync on its built-in sample (needs Ollama running, like docs-sync itself).
# When it finds fixes, the run pauses in WAITING_APPROVAL before applying
# them — approve or deny in the UI, or via the API below.
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"docs-sync","args":["--sample"]}'

# test-writer on its sample project. When the tests pass, the run pauses
# before keeping the generated tests; deny discards them.
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"test-writer","args":["sample-project","com.example.shop.PriceCalculator"]}'

curl -s http://127.0.0.1:8090/api/approvals                 # pending approvals
curl -s -X POST http://127.0.0.1:8090/api/approvals/<id>/decide \
  -H 'Content-Type: application/json' -d '{"decision":"approve"}'
curl -s http://127.0.0.1:8090/api/runs                      # recent runs, newest first
curl -s http://127.0.0.1:8090/api/runs/<id>                 # one run: grants, budget, usage
curl -s http://127.0.0.1:8090/api/runs/<id>/audit           # its hash-chained audit trail
curl -s http://127.0.0.1:8090/api/audit/verify              # recompute the whole chain
curl -s http://127.0.0.1:8090/api/runs/<id>/log             # captured stdout/stderr, redacted
curl -s -X POST http://127.0.0.1:8090/api/runs/<id>/kill
# Live tail: GET /api/runs/<id>/log/stream (server-sent events)
```

A launch may also carry `initiatedBy`, a `grants` subset, a tighter
`budget`, and `secretEnv` names to inject (see below):

```sh
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"docs-sync","args":["--sample"],"initiatedBy":"operator",
       "budget":{"maxTurns":10,"maxWallClockSeconds":600}}'
```

State lives in `control-plane/data/` (SQLite plus one directory per run) and
survives restarts; an M1 database migrates in place. If the control plane
dies mid-run, the next start recovers the orphaned run as `FAILED` with the
reason recorded. Delete `data/` to start clean.

Paths default to running from `control-plane/`; override with
`CONTROL_PLANE_REGISTRY_DIR`, `CONTROL_PLANE_REPO_ROOT` and
`CONTROL_PLANE_DATA_DIR`.

## Policy: grants, approvals, budgets

**Grants are default-deny.** Each manifest declares tools as
tool + scope + risk (`read|write|external|destructive`), e.g.
`read_file:src/**`. A run is admitted with all of them or a requested
subset; anything else — an undeclared tool, a tool not granted to this run,
a scope outside the grant — is denied, audited as `tool.denied`, and returned
to the model as the tool result so the loop can recover. The agent-side
adapter enforces the same grant list before executing, so a denied tool
never actually runs.

**Approvals gate consequential actions.** A grant flagged `approval: true`,
and anything `external` or `destructive`, pauses the run in
`WAITING_APPROVAL` until you approve or deny in the UI/API. Two gates ship
in M2: test-writer asks before *keeping* generated tests (deny discards the
test file and blocks `--apply`), docs-sync asks before *applying* edits
(deny writes no patch and applies nothing; the report is still written).
Decisions bind to the run and to whoever initiated it, and land in the audit.

**Budgets cap turns, tokens, tool calls, wall clock and estimated USD.**
Manifest limits are the ceiling; a launch may tighten, never loosen.
Usage is metered from Tier-1 events and the clock. Tokens are real only
when the model reports them — Ollama does (`prompt_eval_count` +
`eval_count`), and both agents now surface those counts — otherwise they
stay 0 rather than being estimated. Estimated USD is 0 for local runs.
A breach stops the process and records `BUDGET_EXCEEDED` with the reason.

**Identity.** Each agent is a principal (`agent:test-writer`); each run has
its own run identity and records `initiatedBy` (operator by default).
Approvals and audit events carry both.

## Tier-1 event protocol

Agents stay CLIs. When the plane launches one it sets
`CONTROL_PLANE_EVENTS=stdout`, `CONTROL_PLANE_RUN_ID`,
`CONTROL_PLANE_PRINCIPAL`, `CONTROL_PLANE_INITIATED_BY`,
`CONTROL_PLANE_APPROVALS_DIR` and `CONTROL_PLANE_GRANTS`. The agent's
adapter (a small `ControlPlaneEvents` class in each wrapped module) then
emits one JSON object per stdout line, prefixed `CP_EVENT `:

```json
CP_EVENT {"type":"turn","turns":1,"tokens":1234}
CP_EVENT {"type":"tool_call","tool":"read_file","scope":"src/Main.java"}
CP_EVENT {"type":"tool_result","tool":"read_file","outcome":"42 lines"}
CP_EVENT {"type":"needs_approval","approvalId":"…","action":"apply_edits","summary":"…","details":"…"}
CP_EVENT {"type":"done","outcome":"PASSED"}
```

Event lines are stripped from the run log, policy-checked, metered and
audited live. For `needs_approval` the agent blocks polling
`<approvalsDir>/<approvalId>.json`; the plane writes the decision there
atomically when you decide. A file handshake is deliberately the simplest
robust channel: no port, no auth surface, and it works through the
`mvn exec:java` launch shape both agents already use. The wait is bounded
by the kill switch and the wall-clock budget (`CONTROL_PLANE_APPROVAL_TIMEOUT_SECONDS`
can add a hard timeout; timeout means deny).

Standalone, none of these variables are set, the adapter is a no-op, and
both CLIs behave exactly as they did before the control plane.

## Secrets and redaction

A run does **not** inherit the control plane's environment. It gets `PATH`,
`HOME`, `JAVA_HOME`, `LANG`, exactly the variables its manifest allowlists,
the Tier-1 variables above, and any secrets the launch requested by name
from the manifest's `secretEnv` list. Secret values come from the control
plane's own environment, go only to that one child process, are held in
memory only so output can be redacted, and are never written to the
database, audit log, run log or UI — output lines are redacted *before*
they reach the log file, and secret-shaped text (GitHub/OpenAI/Slack/AWS
token shapes, private-key headers) is redacted even if the plane was never
handed the value. The audit records secret *names* injected, never values.
Ambient secrets such as `GITHUB_TOKEN` never reach a run by accident.

## Audit log

Append-only and hash-chained in SQLite: admission (and admission denials),
run start/finish, tool allowed/denied/result, approval requested/decided,
budget breaches, secrets injected (names only), kills. Each event hashes
its predecessor, so editing history breaks the chain —
`GET /api/audit/verify` recomputes it, and a test proves tampering is
detected.

## How it works

| Piece | What it does |
|---|---|
| `registry/*.yaml` | One manifest per agent: id, honest shape, tier, command, working directory, env allowlist, `secretEnv` names, tool grants with scopes/risk/approval flags, termination condition, budget caps. |
| `RegistryLoader` | Parses and validates every manifest at startup and fails fast on a bad one. |
| `PolicyEngine` | Admission, tool-call/egress policy, budget-breach checks. Default-deny. |
| `RunManager` | Admission, state machine, Tier-1 event ingestion, approval queue, budget monitor, kill switch, redaction. |
| `ProcessRunner` | Subprocess wrapper: scoped environment, line-streamed output, kill the whole tree (SIGTERM, grace, SIGKILL). |
| `RunStore` | Runs, approvals and the audit chain in SQLite through plain JDBC; orphan recovery; M1 databases migrate in place. |
| `ApiController` + static UI | Agents, runs, approvals, audit, log and SSE log tail on localhost. |

Run states: `QUEUED → RUNNING → (WAITING_APPROVAL ⇄ RUNNING) →
SUCCEEDED | FAILED | KILLED | BUDGET_EXCEEDED`. Every transition is
persisted before its side effect.

### Safety posture

Localhost only (`127.0.0.1:8090`), single operator, no authentication —
because there is no network exposure to authenticate against. That changes
before any move off the Mac, not after. The control plane can launch
processes, so treat it like a shell you own: do not port-forward it.
Public showcase, when it comes (M5), is read-only replay of scrubbed
traces, never public execution.

## CI

[`ci-workflow.yml`](ci-workflow.yml) is the template the owner copied to
`.github/workflows/ci.yml`: `mvn -q test` for every module on pushes to
`main` and on pull requests. No secrets are needed; tests use fake
models/scripts and never call Ollama or the network.
