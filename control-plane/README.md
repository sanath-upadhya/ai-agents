# control-plane

A local-first control plane for the agents in this repo: it registers them,
launches runs, watches them, can kill them, and keeps a durable record of
every run — so an agent run is something you operate, not a terminal you
babysit. It runs on your own Mac, on localhost only, against the same local
models through Ollama that the agents already use.

**M1 is registry + run state only.** It wraps two agents that prove both
shapes in this repo:

- [test-writer](../test-writer/) — a true agent **loop**: the model picks
  tools, and `finish` is gated in code on the latest saved tests passing.
- [docs-sync](../docs-sync/) — a **pipeline**, not an agent: the program
  decides where to look and whether a fix is safe, and the model has no tools.
  The registry labels it `pipeline`, because that is what it is.

The other nine modules are registered as disabled stubs, so the registry
shows the whole repo. Approvals, policy/grants, budgets and audit are M2;
traces and eval gates are M3. Nothing here is a chatbot, a new agent
framework, or a hosted service: agents keep their own loops and pipelines,
and the plane wraps them as subprocesses (Tier 0 — the same contract
[lab/](../lab/) already uses, made live and durable).

## Run it

You need Java 21 and Maven, the same as every other module here.

```sh
cd control-plane
mvn -q test                 # the test suite; no model or network needed
mvn -q spring-boot:run      # UI and API on http://127.0.0.1:8090
```

Then open <http://127.0.0.1:8090>: the registry, a launch form, the run
list, and a live log tail per run. To try the two M1 agents from the API:

```sh
# docs-sync on its built-in sample (needs Ollama running, like docs-sync itself)
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"docs-sync","args":["--sample"]}'

# test-writer on its sample project
curl -s -X POST http://127.0.0.1:8090/api/runs \
  -H 'Content-Type: application/json' \
  -d '{"agentId":"test-writer","args":["sample-project","com.example.shop.PriceCalculator"]}'

curl -s http://127.0.0.1:8090/api/runs            # recent runs, newest first
curl -s http://127.0.0.1:8090/api/runs/<id>       # one run
curl -s http://127.0.0.1:8090/api/runs/<id>/log   # captured stdout/stderr
curl -s -X POST http://127.0.0.1:8090/api/runs/<id>/kill
# Live tail: GET /api/runs/<id>/log/stream (server-sent events)
```

State lives in `control-plane/data/` (SQLite plus one log file per run) and
survives restarts. If the control plane dies mid-run, the next start recovers
the orphaned run as `FAILED` with the reason recorded, instead of leaving it
`RUNNING` forever. Delete `data/` to start clean.

Paths default to running from `control-plane/`; override with
`CONTROL_PLANE_REGISTRY_DIR`, `CONTROL_PLANE_REPO_ROOT` and
`CONTROL_PLANE_DATA_DIR`.

## How it works

| Piece | What it does |
|---|---|
| `registry/*.yaml` | One manifest per agent: id, honest shape (`loop`/`pipeline`/`swarm`/`mcp-server`/`eval`), tier, launch command, working directory, environment allowlist, declared tools with risk classes, termination condition, declared limits. Seeded from `lab/agents.conf`. |
| `RegistryLoader` | Parses and validates every manifest at startup and fails fast on a bad one (duplicate id, unknown shape, enabled agent with no command, …). |
| `RunManager` | Admission (registered + enabled), the run state machine, and the kill switch. Every transition is persisted before its side effect. |
| `ProcessRunner` | Tier-0 wrapper: launches the agent CLI in its module folder, captures stdout/stderr to the run log, and kills the whole process tree (SIGTERM, grace, SIGKILL). |
| `RunStore` | Durable runs in SQLite through plain JDBC, including orphan recovery on startup. |
| `ApiController` + static UI | `GET /api/agents`, `POST /api/runs`, `GET /api/runs`, `GET /api/runs/{id}`, `POST /api/runs/{id}/kill`, log and SSE log tail. |

Run states: `QUEUED → RUNNING → SUCCEEDED | FAILED | KILLED`, with
`WAITING_APPROVAL` and `BUDGET_EXCEEDED` defined now for M2 so stored runs
need no migration then.

### The scoped environment

A run does **not** inherit the control plane's environment. It gets `PATH`,
`HOME`, `JAVA_HOME`, `LANG`, plus exactly the variables its manifest
allowlists (the `OLLAMA_URL` / `REVIEW_MODEL` family the agents already read).
Ambient secrets such as `GITHUB_TOKEN` never reach a run by accident.
Per-run scoped secret injection, grants and approval gates are M2.

### Safety posture

Localhost only (`127.0.0.1:8090`), single operator, no authentication —
because there is no network exposure to authenticate against. That changes
before any move off the Mac, not after. The control plane can launch
processes, so treat it like a shell you own: do not port-forward it.

## CI

This repo has no GitHub Actions workflow yet, and workflow files are an
owner step. [`ci-workflow.yml`](ci-workflow.yml) in this folder is a ready
template: copy it to `.github/workflows/ci.yml` on GitHub (or locally and
push) to run `mvn -q test` for every module on pushes and pull requests.
Until then, `mvn -q test` in each module is the check.
