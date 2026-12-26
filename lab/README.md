# lab

Runs every agent in this repo on local models, one agent and one model at a time, and keeps
everything each run produced: the answers, the models' thinking, step-by-step traces and real
timings. The results feed the AI lab on my site (a model leaderboard, run replays and a swarm
graph), so every number there comes from a run on my own Mac.

| File | What it is |
|---|---|
| `run-all.sh` | Checks the setup, then runs each agent on each model and saves the results |
| `agents.conf` | The runs: agent, input, which sitting, and whether it needs tool calling |
| `scrub-check.sh` | Looks for tokens, keys, home folder paths, emails and IP addresses before you push |

## Before the first run

You need what the agents need (Java 21+, Maven, git, Ollama), plus:

```bash
ollama pull qwen3.8:27b
ollama pull qwen3.5:9b
ollama pull lfm2.5:8b
ollama pull nomic-embed-text                       # codebase-qa's search
# Cascade 3 isn't in Ollama's library; import a GGUF build and name it nemotron-cascade3:
ollama pull hf.co/Xylolabs/Nemotron-Labs-Cascade-3-30B-A3B-GGUF:IQ4_NL
ollama cp hf.co/Xylolabs/Nemotron-Labs-Cascade-3-30B-A3B-GGUF:IQ4_NL nemotron-cascade3
git clone https://github.com/sanath-upadhya/churn-of-ages ~/code/churn-of-ages   # codebase-qa's input
```

The research swarm also needs SearXNG running in Docker with JSON turned on (see
[company-research-swarm](../company-research-swarm/README.md)). Then:

```bash
./lab/run-all.sh --check
```

It calls no model for real work. It lists anything missing, compiles every agent once (so Maven
has its downloads before you leave it), and sends each model two tiny smoke-test requests: one
that must come back as a tool call and one that must come back as JSON.

## Run

```bash
caffeinate -i ./lab/run-all.sh --stage eval      # model-eval: 3 runs per model, plus Qwen 27B with thinking off
export GITHUB_TOKEN=github_pat_...                # read-only token; raises GitHub's rate limit
caffeinate -i ./lab/run-all.sh --stage agents    # every other agent
```

The script restarts itself under `caffeinate -i` if you forget, so the Mac doesn't sleep, but
the lid must stay open unless an external display is connected.

| Option | What it does |
|---|---|
| `--stage eval` / `--stage agents` | Which sitting to run |
| `--only NAME` | One run from `agents.conf`, on every model |
| `--models a,b` | Only these models (default: `qwen3.8:27b,nemotron-cascade3,qwen3.5:9b,lfm2.5:8b`) |
| `--resume` | Same as running the command again: finished runs are skipped |
| `--redo` | Run again even what already finished |
| `--new` | Start a new results folder instead of adding to the current one |
| `--check` | Setup check and smoke test only |

Settings come from the environment: `OLLAMA_URL`, `SEARXNG_URL`, `CODEBASE_QA_REPO` (default
`~/code/churn-of-ages`), `LAB_MODELS`, and each agent's own variables, such as `GITHUB_TOKEN`.

What it does, per model:

1. The smoke test. A model that can't call tools skips the three agents that need them
   (incident-triage, test-writer, codebase-qa); one that can't answer JSON is skipped entirely.
   `SUMMARY.md` says why.
2. Each run from `agents.conf`, in order. A failed run doesn't stop the others.
3. Unloads the model before the next one, so two 19 GB models never share 32 GB.

It starts the SearXNG container just before each research swarm run and stops it after, never
sets `--parallel` or `OLLAMA_NUM_PARALLEL`, never writes your token to a file, and never posts to
GitHub (no `--post-comment`, `--open-pr` or `--draft-release`).

## What you get

```text
lab-runs/2026-12-27/
  machine.json                       chip, memory, macOS, Ollama version, ai-agents commit
  SUMMARY.md                         one row per run: result, minutes, why it failed or was skipped
  models/qwen3.8_27b.txt             ollama show: size and quantization
  models/qwen3.8_27b-smoke.json      what the smoke test found
  model-eval/qwen3.8_27b/            run.json, command.txt, progress.log, stdout.txt, report.md, results.json, answers/
  pr-review-swarm/qwen3.8_27b/       ... plus the review and every agent's thinking
  incident-triage/qwen3.8_27b/       ... plus the triage report and its step-by-step trace
  ...
```

Every run folder has `run.json` (start and end time, seconds, exit code, the command) and
`progress.log`, the agent's progress lines with a millisecond timestamp on each, which is how
the swarm graph knows when each agent started and finished. Copies of projects, git repos and
build output are left out.

Later runs add to the same folder (its name is kept in `lab-runs/.current`), so both sittings
end up together even across midnight.

## Before you push

```bash
./lab/scrub-check.sh lab-runs/2026-12-27
./lab/scrub-check.sh lab-runs/2026-12-27 --fix-paths    # turns /Users/<you>/... into ~/...
```

Tokens and keys must never be pushed: if one shows up, delete that run's folder, revoke the
token and run it again. Emails and IP addresses are listed for you to look over; most come from
public pages or version numbers.
