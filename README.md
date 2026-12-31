# ai-agents

AI agents I'm building, one folder each.

| Agent | What it does | Runs on |
|---|---|---|
| [pr-reviewer](pr-reviewer/) | Reviews a GitHub pull request and prints a summary, likely bugs and risky spots, each with a file and line | A model on my own Mac, through Ollama |
| [pr-review-swarm](pr-review-swarm/) | A team of agents reviews a PR: security, performance, test coverage and correctness specialists, then a lead agent that merges their findings, drops weak ones and writes the verdict | A model on my own Mac, through Ollama |
| [model-eval](model-eval/) | Runs the same test PRs through several local models and scores their reviews: bugs caught, false alarms, speed | Models on my own Mac, through Ollama |
| [mongo-mcp-server](mongo-mcp-server/) | An MCP server in Java that gives any AI app (Claude Desktop, Claude Code, your own agents) safe, read-only tools for a MongoDB database | Launched by the AI app on your own machine, over stdio |
| [test-writer](test-writer/) | Writes JUnit tests for a Java class, runs them with Maven and fixes them until they pass, never weakening a test to get there; flags the class as buggy when it contradicts its own Javadoc | A model on my own Mac, through Ollama |
| [dependency-upgrader](dependency-upgrader/) | Moves a library to a new version in a Maven project, builds it, fixes what breaks round by round, and writes up the change (optionally as a draft PR) | A model on my own Mac, through Ollama |
| [control-plane](control-plane/) | Not an agent: a local control plane that registers the agents above, launches and watches their runs, can kill them, pauses them for approval before consequential actions, caps their budgets, and keeps a durable, hash-chained audit of every run, with traces, metrics and a model-eval gate (wrapping test-writer, docs-sync and model-eval) | Your own Mac, localhost only |

Each folder has its own README with setup steps and tests.

[lab](lab/) runs every agent on several local models in one go (one at a time, unattended) and keeps the answers, thinking, traces and timings, for comparing models on real runs.
