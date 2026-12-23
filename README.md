# ai-agents

AI agents I'm building, one folder each.

| Agent | What it does | Runs on |
|---|---|---|
| [pr-reviewer](pr-reviewer/) | Reviews a GitHub pull request and prints a summary, likely bugs and risky spots, each with a file and line | A model on my own Mac, through Ollama |
| [model-eval](model-eval/) | Runs the same test PRs through several local models and scores their reviews: bugs caught, false alarms, speed | Models on my own Mac, through Ollama |

Each folder has its own README with setup steps and tests.
