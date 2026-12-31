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

The two swarms are wrapped too (M4):
[pr-review-swarm](../pr-review-swarm/) and
[company-research-swarm](../company-research-swarm/) fan out to specialist /
researcher **child runs** with attenuated grants and a shared tree budget.
The remaining modules are registered as disabled stubs, so the registry
shows the whole repo; [model-eval](../model-eval/) is enabled as the eval
suite. A read-only public replay is M5.
Nothing here is a chatbot, a new agent framework, or a hosted service:
agents keep their own loops and pipelines, and the plane wraps them as
subprocesses.

Milestones: M1 registry + durable run state. M2 policy, identity,
approvals, budgets, scoped secrets, hash-chained audit, Tier-1 events.
M3 traces, metrics, and the model-eval gate.
**M4 (this) multiagent orchestration: child runs, attenuated grants,
shared tree budget, cascade kill, single-owner artifacts.**

## Run it

You need Java 21 and Maven, the same as every other module here.

```sh
cd control-plane
mvn -q test                 # the test suite; no model or network needed
mvn -q spring-boot:run      # UI and API on http://127.0.0.1:8090
```

Then open <http://127.0.0.1:8090>: the registry, a launch form, the
approval queue, the run list with live usage, a run detail view (grants,
budget, usage, trace timeline, audit trail), metrics, the eval gate, and a
live log tail per run.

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

# pr-review-swarm on a PR (needs Ollama; GITHUB_TOKEN only if you inject it).
# Each specialist and the lead spawn as child runs — watch the tree in the
# run detail, or GET /api/runs/<id>/tree. --post-comment additionally pauses
# for approval before anything is written to GitHub.
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"pr-review-swarm","args":["sanath-upadhya/ai-agents#20"],
       "secretEnv":["GITHUB_TOKEN"]}'

# company-research-swarm (needs Ollama plus your search provider, e.g.
# SearXNG on localhost:8080; inject BRAVE_API_KEY instead for Brave).
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"company-research-swarm","args":["\"Acme Corp\"","--role","\"backend engineer\""]}'

curl -s http://127.0.0.1:8090/api/approvals                 # pending approvals
curl -s -X POST http://127.0.0.1:8090/api/approvals/<id>/decide \
  -H 'Content-Type: application/json' -d '{"decision":"approve"}'
curl -s http://127.0.0.1:8090/api/runs                      # recent runs, newest first
curl -s http://127.0.0.1:8090/api/runs/<id>                 # one run: grants, budget, usage
curl -s http://127.0.0.1:8090/api/runs/<id>/audit           # its hash-chained audit trail
curl -s http://127.0.0.1:8090/api/audit/verify              # recompute the whole chain
curl -s http://127.0.0.1:8090/api/runs/<id>/trace           # trace timeline spans, redacted
curl -s http://127.0.0.1:8090/api/runs/<id>/tree            # child tree + combined usage + artifacts
curl -s http://127.0.0.1:8090/api/metrics                   # success/tokens/cost/wait/denial rates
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
survives restarts; an M1/M2/M3 database migrates in place. If the control plane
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
CP_EVENT {"type":"turn","turns":1,"tokens":1234,"model":"qwen3.8:27b","promptTokens":1000,"completionTokens":234,"durationMs":4200}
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

## Orchestration: child runs (M4)

Swarms fan out inside one process — specialists are threads, not
subprocesses — so the plane does not re-implement their merge logic.
Instead the parent swarm asks the plane to spawn each job as a **child
run** and executes it under that child's identity:

```json
CP_EVENT {"type":"spawn_child","spawnId":"…","agentId":"pr-review-specialist","role":"specialist:security:piece 1/3","grants":["review_diff","report_findings"]}
CP_EVENT {"type":"tool_call","childRunId":"…","tool":"review_diff","scope":"diff/chunk-1"}
CP_EVENT {"type":"turn","childRunId":"…","tokens":1234,"model":"qwen3.8:27b","promptTokens":1000,"completionTokens":234,"durationMs":4200}
CP_EVENT {"type":"child_done","childRunId":"…","outcome":"succeeded"}
CP_EVENT {"type":"claim_artifact","claimId":"…","childRunId":"…","artifact":"facts:question-2"}
```

Admission is **attenuation**: a child grant must be declared in the child
manifest *and* covered by a grant the parent run actually holds (same
tool, parent scope covering the child scope). Asking for more is denied
and audited, never silently trimmed; with no explicit request the child
gets the attenuated intersection. Approval gating is inherited — a tool
the parent may use only with approval stays approval-gated for the child,
and the approval binds to the child run with the initiator chain recorded
(`operator via agent:pr-review-swarm run <id>`). Depth is capped at 2
(root 0, swarm children 1, one nested level), so recursion stays bounded.
Child-only agents (`pr-review-specialist`, `pr-review-lead`,
`company-research-planner/-search/-writer`) have no standalone command and
cannot be launched directly.

Honest limit: a child has no process of its own — it executes in the
parent process. What the plane owns is its identity, grants, budget,
trace, audit and lifecycle. That shapes the semantics:

- **Shared tree budget.** Each run meters its own usage; the root's caps
  are checked against root + all descendants on every usage event,
  atomically, so concurrent children cannot lose each other's increments
  (overshoot is bounded by the one event that crosses the cap). A tree
  breach kills the root process and records the root and its still-active
  descendants `BUDGET_EXCEEDED`; finished children keep their outcome. A
  child breaching only its own tighter caps is stopped alone and the
  swarm records a failed job.
- **Cascade kill.** Killing a parent kills the whole subtree (process
  tree TERM→grace→KILL, descendants marked `KILLED`). Killing one child
  marks it `KILLED` and drops a flag file the adapter checks — its result
  is discarded, parent and siblings keep running, and the swarm treats it
  as a failed job. A parent that finishes with children still active
  leaves them `FAILED`, never `RUNNING` forever.
- **Single-owner artifacts.** `claim_artifact` (or
  `POST /api/runs/<id>/artifacts`) claims a name inside the tree; a second
  run claiming it is denied and audited. The review file, each question's
  facts and the notes file are claimed this way, so two runs in one tree
  cannot overwrite each other's output.
- **Traces/metrics.** Each child keeps its own trace (one trace per run),
  its root span links back to the parent trace/span, and the parent trace
  carries a `spawn <role>` span per child. Metrics overall counts root
  runs with tree-rollup usage, so tokens are never double-counted;
  per-agent rows include child agents.
- **Secrets.** A child may request only secrets its manifest declares
  *and* that were already injected for the parent — spawning never widens
  secret access, and nothing new is injected for an in-process child.
  Specialist children do not declare `GITHUB_TOKEN` at all.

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

## Traces and metrics

Every run is one trace in an embedded SQLite span store, rendered as a
timeline in the run detail view (`GET /api/runs/<id>/trace`). Spans cover
admission/policy, model turns (CLIENT spans with GenAI semantic-convention
attributes: `gen_ai.request.model`, input/output/total tokens, adapter-
reported latency), tool calls (with the policy decision), approvals (with
wait time and decision), budget breaches, and the run root. Attributes go
through the same redaction as logs and audit; raw prompts are never
recorded.

The span model is OpenTelemetry-shaped (trace/span/parent ids, kind,
status, attributes) but the plane does not depend on the OTel SDK: for a
localhost tool with an embedded store, the SDK plus exporter would be its
heaviest dependency and the timeline is read from SQLite either way.
Export is available when you want it: set
`CONTROL_PLANE_OTLP_ENDPOINT=http://127.0.0.1:4318/v1/traces` (a local
collector, Jaeger or Grafana Alloy) and each finished run's spans are
POSTed as OTLP/JSON, best-effort. Unset — the default — traces never leave
the machine. No collector, Grafana or Jaeger is required to use the plane.

`GET /api/metrics` (and the Metrics table in the UI) aggregates the durable
records per agent and overall: run success rate, tokens/run, cost/run
(honestly $0 for local Ollama), average duration, approval wait, and tool
denial rate from the audit log. A rate with no denominator is null, not an
invented number.

## Eval gate

[model-eval](../model-eval/) — 13 planted-bug PR cases scored against a
model, primary score F1 — is the regression gate per agent/model version:

```sh
# Launch an eval (needs Ollama with the model pulled; --runs 3 for numbers
# worth trusting takes a while — see model-eval's README for estimates).
curl -s -X POST http://127.0.0.1:8090/api/evals/launch \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"test-writer","model":"qwen3.8:27b","runsPerCase":3}'

curl -s http://127.0.0.1:8090/api/evals                 # scores, delta, gate
curl -s -X POST http://127.0.0.1:8090/api/evals/<id>/promote \
  -H 'Content-Type: application/json' -d '{}'
curl -s http://127.0.0.1:8090/api/evals/approved        # approved default per agent
```

The plane launches model-eval through the normal run machinery and ingests
its `results.json` when the run finishes. Existing standalone results can
be imported (`POST /api/evals/import` with a `resultsPath` inside the repo
or data dir), and scores can be recorded directly
(`POST /api/evals/record`); the source — `launch`, `import` or `manual` —
is stored and shown, never disguised.

Each finished eval gets a delta against a baseline (the eval that earned
the agent's approved model, else the previous finished eval) and a gate:
F1 dropping more than `CONTROL_PLANE_EVAL_MAX_F1_DROP` (default 0.05) is
**BLOCKED**, a smaller drop **WARN**, otherwise **PASS**; no baseline is
PASS with the reason recorded. Honest label: the suite measures pr-review
skill (pr-reviewer's exact prompt), so gating test-writer/docs-sync on it
is a proxy for general model quality, not a direct measure of those agents.

**Promote** means the model becomes that agent's approved default in
registry state: on future launches the plane sets the manifest's
`modelEnv` (`TEST_WRITER_MODEL` / `DOCS_SYNC_MODEL`) to it, unless your
environment already sets that variable — operator env always wins. A
BLOCKED eval can only be promoted with `{"force":true,"reason":"…"}`;
either way the decision lands in the hash-chained audit log. There is no
public deployment to promote to; this is a local system.

**Trace → eval case:** `POST /api/runs/<id>/promote-to-eval-case` (or the
button in run detail) stores a scrubbed draft case and exports
`data/eval-cases/<id>/{case.json,diff.patch,trace.json}` in model-eval's
case format. A trace carries no diff and no answer key, so `expected`
starts empty and `diff.patch` is a TODO: add both by hand, then copy the
folder into `model-eval/cases/`. Until then it is a recorded regression
candidate, not a runnable case.

## Public replay export (M5)

A finished run can be exported as a self-contained, scrubbed JSON bundle
that the website renders read-only (sanathupadhya.com/agent-control-plane/).
This bundle is the only artifact that crosses from the localhost console to
the public site, so it is built by allowlist and fails closed:

```sh
# After a real run finishes (see the launch commands above), export it:
curl -s http://127.0.0.1:8090/api/runs/<id>/replay -o replay.json
# …or use "Export replay (scrubbed JSON)" in the run detail view.
# Demo data must be labelled in the bundle itself:
curl -s "http://127.0.0.1:8090/api/runs/<id>/replay?sample=true" -o replay.json
```

Bundle schema version 1: `schemaVersion`, `kind`
(`agent-control-plane-replay`), `sample` (bool), `label`, `exportedAt`,
`run` (recursive tree: `ref`, `agentId`, `displayName`, honest `shape`,
`role`, `depth`, `state`, `exitCode`, `failureReason`, timing as offsets
from the root run, `grants`, `budget`, `usage`, `treeUsage`, `spans`,
`approvals`, `events`, `children`), `artifacts`, `totals`, and a `scrub`
record of what was excluded and checked.

Never included: command argv, working directory, log path, raw log text,
raw prompts (never recorded), secret names or values, operator identity
(actors become `operator`; agent principals stay), and run/span/trace UUIDs
(runs are renumbered `run-1`, `run-2`, …). Every string passes a second
scrub pass (secret-shaped tokens, authorization headers, emails, IPs, home
and absolute local paths, operator username/hostname), and the serialized
bundle must then pass a deterministic scrub-check or the export is refused
with the findings — a leak blocks publication instead of slipping through.
The same checks run in CI as unit tests with planted secrets/paths/tokens,
and the website repo carries `design/check-replay.py` for the committed
bundle. [`replay/sample-replay.json`](replay/sample-replay.json) is a
labelled sample generated through this exporter from a fake swarm tree —
demo data, not a real run. To publish a real one: export as above, replace
`public/agent-control-plane/replay.json` in the personal-website repo, run
`python3 design/check-replay.py` there, and open a PR.

Whether the plane itself should ever run on the VPS is decided in
[`docs/vps-deploy-decision.md`](docs/vps-deploy-decision.md): not yet —
the public surface is the static replay only, execution stays on the Mac.

## How it works

| Piece | What it does |
|---|---|
| `registry/*.yaml` | One manifest per agent: id, honest shape, tier, command, working directory, env allowlist, `secretEnv` names, tool grants with scopes/risk/approval flags, termination condition, budget caps. |
| `RegistryLoader` | Parses and validates every manifest at startup and fails fast on a bad one. |
| `PolicyEngine` | Admission, tool-call/egress policy, budget-breach checks. Default-deny. |
| `RunManager` | Admission, state machine, Tier-1 event ingestion, approval queue, budget monitor, kill switch, redaction. |
| `ProcessRunner` | Subprocess wrapper: scoped environment, line-streamed output, kill the whole tree (SIGTERM, grace, SIGKILL). |
| `RunStore` | Runs, approvals and the audit chain in SQLite through plain JDBC; orphan recovery; M1/M2 databases migrate in place. |
| `ObservabilityStore` | Trace spans, eval runs, approved models and promoted eval cases in the same SQLite file. |
| `EvalService` | Eval launch/import/record, delta + gate, promotion, trace-to-case export. |
| `OtlpExporter` | Optional OTLP/JSON export; disabled unless an endpoint is configured. |
| `ReplayExporter` + `Scrubber` | M5 public replay bundle: allowlisted, scrubbed, fail-closed export of a finished run tree. |
| `ApiController` + static UI | Agents, runs, approvals, audit, trace, metrics, evals, replay export, log and SSE log tail on localhost. |

Run states: `QUEUED → RUNNING → (WAITING_APPROVAL ⇄ RUNNING) →
SUCCEEDED | FAILED | KILLED | BUDGET_EXCEEDED`. Every transition is
persisted before its side effect.

### Safety posture

Localhost only (`127.0.0.1:8090`), single operator, no authentication —
because there is no network exposure to authenticate against. That changes
before any move off the Mac, not after. The control plane can launch
processes, so treat it like a shell you own: do not port-forward it.
Public showcase (M5) is read-only replay of scrubbed traces, never
public execution; the VPS decision and its preconditions are in
[`docs/vps-deploy-decision.md`](docs/vps-deploy-decision.md).

## CI

[`ci-workflow.yml`](ci-workflow.yml) is the template the owner copied to
`.github/workflows/ci.yml`: `mvn -q test` for every module on pushes to
`main` and on pull requests. No secrets are needed; tests use fake
models/scripts and never call Ollama or the network.
