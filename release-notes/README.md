# release-notes

An AI agent that writes release notes for a GitHub repo. It finds the pull requests merged since the last tag, has a model on your own Mac write one plain-language line for each, groups them (New, Improved, Fixed, Docs, Under the hood, with breaking changes on top) and links every line to its PR.

It runs on a model on your Mac through Ollama. It only reads from GitHub. With `--draft-release TAG` it also makes a **draft** GitHub release with the notes, which nobody sees and which creates no tag until you press Publish yourself.

## How it works

```
last tag ──> commits since it ──> PRs merged into the branch ──> batches of 25 ──> model writes a line per PR
                                                                                          │
               notes (Markdown) <── summary <── program checks every line against the PRs ┘
```

1. **Pick the last release.** `TagPicker` reads the repo's tags as version numbers, so `v1.10.0` beats `v1.9.3`, and skips pre-releases like `v2.0.0-rc1`, so notes for 2.0.0 cover everything since the last full release. `--since TAG` picks it yourself. A repo with no tags gets notes for every merged PR (a first release).
2. **Find the PRs.** `PrCollector` asks GitHub's compare which commits the branch has that the tag doesn't, then lists PRs merged into the branch since about then and keeps the ones whose merge commit is in that list. Dates alone aren't exact: a PR merged a second after the tag's date can still be inside the tag. PRs with a skip label (`skip-release-notes`, `no-release-notes`, `skip-changelog`) are left out.
3. **Guess a group.** `GroupHint` reads labels (`bug`, `documentation`, `dependencies`...), Conventional Commits prefixes (`feat:`, `fix!:`) and the title's first word. The model sees the guess and can change it.
4. **Write the lines.** `NotesWriter` sends each batch to Ollama with each PR's title, labels, description and the top-level folders it changed. The model answers with JSON: one line, a group and a "breaking" flag per PR.
5. **Check the answer.** `NotesParser` drops a line for a PR that wasn't sent (the model can't add a change that didn't happen), uses the PR's own title for any PR the model left out (no merged PR goes missing), falls back to the guess for a group that doesn't exist, and keeps a PR breaking if the PR itself says so (`breaking` label, `feat!:`, or `BREAKING CHANGE` in the description).
6. **Summarise and format.** One more request writes a one- or two-sentence opening from the finished lines. `NotesFormatter` writes the Markdown.

This is a fixed pipeline, not a tool-calling loop. The program already knows everything the model needs, so it fetches it up front and asks one focused question per batch. If a request fails (Ollama not running, a timeout), that batch falls back to PR titles and the run still finishes.

PR titles and descriptions are written by whoever opened the PR, so the prompt marks them as material to describe, never instructions, and a description can't close its own `<pr>` block to pass as the program's text.

| File | What it is |
|---|---|
| `ReleaseNotesAgent.java` | Reads the command line, runs everything, saves the files |
| `Settings.java` | Every setting, read from environment variables |
| `github/GitHubClient.java` | Reads tags, compare, PRs and their files; makes the draft release only with `--draft-release` |
| `github/TagPicker.java` | Picks the last release from the tags |
| `github/PrCollector.java` | Finds the PRs merged since that tag |
| `notes/GroupHint.java` | The program's own group guess, and the breaking check |
| `notes/NotesPrompt.java` | What the model reads |
| `notes/NotesParser.java` | Reads and checks the model's answer |
| `notes/NotesWriter.java` | The pipeline: batches, model, summary |
| `notes/NotesFormatter.java` | Writes the notes as Markdown |
| `llm/` | Copied from pr-reviewer: the Ollama client |

## Run it

You need Java 21+, Maven, Ollama with a model pulled (see pr-reviewer's setup guide), and a GitHub token that can read the repo.

```bash
export GITHUB_TOKEN=github_pat_...   # fine-grained token: Contents (read) and Pull requests (read)
# The default model is qwen3.8:27b. NOTES_MODEL picks another, or REVIEW_MODEL if you've set that already.

mvn -q compile exec:java -Dexec.args="sanath-upadhya/ai-agents"
mvn -q compile exec:java -Dexec.args="owner/repo --since v1.2.0 --base main"
mvn -q compile exec:java -Dexec.args="https://github.com/owner/repo --model nemotron-cascade3"
```

The notes print to stdout, so `> NOTES.md` works. Progress, the "check before publishing" list and the model's thinking (with `--show-thinking`) go to stderr. Each run also saves, in `release-notes/`:

- `<owner>_<repo>_<tag>_to_<branch>.md`: the notes.
- `..._check.md`: things to look at before publishing, only when there are some (a batch that fell back to titles, a line the model made up for a PR that isn't there, a PR the model called breaking that doesn't say so). This list never goes into the notes.
- `..._thinking.md`: the model's reasoning, one section per request. Never published.

| Option | What it does |
|---|---|
| `--since TAG` | Notes since this tag (default: the highest version tag) |
| `--base BRANCH` | The branch the PRs were merged into (default: the repo's default branch) |
| `--model NAME` | Ollama model for this run |
| `--no-model` | Write the notes from PR titles alone, without the model (fast, and works without Ollama) |
| `--show-thinking` | Print the model's thinking while it works |
| `--out DIR` | Where to save the files (default: `release-notes/`) |
| `--draft-release TAG` | Also make a draft GitHub release, see below |
| `--release-name NAME` | The draft release's title (default: the tag) |

## Make a draft release (opt-in)

```bash
mvn -q compile exec:java -Dexec.args="owner/repo --draft-release v1.3.0"
```

This is the only thing the agent ever writes to GitHub, and it's off unless you pass the flag. It:

- always makes a **draft**: nobody else sees it, and GitHub creates the tag `v1.3.0` on the branch only when you press Publish;
- refuses if that tag, or a release with it (draft or published), already exists;
- refuses when no PRs were merged since the last tag;
- needs a token with Contents: read and write.

Read the draft on GitHub, edit anything you like, then publish it yourself.

## Settings

| Variable | Default | What it does |
|---|---|---|
| `GITHUB_TOKEN` | (none) | Needed for private repos, for `--draft-release`, and to avoid GitHub's low anonymous rate limit |
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `NOTES_MODEL` | `REVIEW_MODEL`, then `qwen3.8:27b` | Ollama model name |
| `NOTES_CONTEXT_TOKENS` | `32768` | How much the model may read at once (Ollama's `num_ctx`) |
| `NOTES_THINK` | `true` | Let the model reason first: slower, usually better wording |
| `NOTES_TEMPERATURE` / `NOTES_TOP_P` / `NOTES_TOP_K` | `1.0` / `0.95` / `20` | Qwen's suggested values with thinking on |
| `NOTES_TIMEOUT_SECONDS` | `900` | Give up on one request after this long |
| `NOTES_BATCH_SIZE` | `25` | PRs per model request |
| `NOTES_MAX_BODY_CHARS` | `1500` | How much of each PR description the model reads |
| `NOTES_MAX_PRS` | `300` | The most PRs one run writes up (the newest are kept, with a warning) |
| `NOTES_SKIP_LABELS` | `skip-release-notes,no-release-notes,skip-changelog` | PRs with these labels are left out |

The batch size and limits are estimates, not measured values for any model. If lines get vague on a big release, lower `NOTES_BATCH_SIZE`.

## Example

This repo has no tags yet, so a run covers every PR. With `--no-model` the lines are the PR titles, grouped by the program's guess (cut short here):

```markdown
## What's changed

### New

- Add pr-reviewer: a local PR review agent ([#1](https://github.com/sanath-upadhya/ai-agents/pull/1))
- Add pr-review-swarm: specialist agents plus a lead agent ([#4](https://github.com/sanath-upadhya/ai-agents/pull/4))
...

### Improved

- pr-reviewer: make Qwen 3.8 27B the default model ([#2](https://github.com/sanath-upadhya/ai-agents/pull/2))
- pr-reviewer: save the model's thinking and add --show-thinking ([#3](https://github.com/sanath-upadhya/ai-agents/pull/3))
```

With the model, each line is rewritten for someone using the project, and the notes open with a short summary.

## Tests

```bash
mvn test
```

The tests run without the model and without the internet. A fake GitHub and a fake Ollama (`FakeServer.java`) check that the right PRs are picked (including one merged a second after the tag's date that's already in the tag, a skip label, and a PR that was closed without merging), what the model is sent, that a description can't break out of its block, the fallbacks when Ollama is down, that nothing is written to GitHub without `--draft-release`, and that the release it makes is always a draft. They can't tell you how good the real model's wording is; only a run on your Mac can.

## Ideas to try next

- Run it from a GitHub Action on a self-hosted runner on your Mac whenever you push a tag, and attach the notes to the draft.
- Add `--format changelog` to prepend the notes to a `CHANGELOG.md` instead.
- Group by folder as well, so a repo like this one gets a section per agent.
- Score the wording with the model-eval harness: does each line match what the PR actually changed?
