# pr-reviewer

A Java program that reviews a GitHub pull request with a model running on your own Mac, through Ollama. Nothing goes to a cloud model: the diff is read from GitHub and sent to `localhost`.

It prints a review with a summary, likely bugs and risky spots, each with a file and line, and saves a copy in `reviews/`, with the model's thinking in a second file next to it. It only writes to GitHub if you add `--post-comment`.

## How it works

```
GitHub PR ──> changed files ──> split into pieces ──> model reviews each piece ──> check findings ──> review
```

1. `GitHubClient` reads the PR and its changed files (a page of 100 at a time).
2. `DiffChunker` decides how much the model reads at once. Up to 1,000 changed lines, the whole PR goes in one request. Above that, it makes pieces of about 600 lines, keeping files together and splitting a huge file between its hunks. Lock files and minified files are left out.
3. `NumberedPatch` writes the new-file line number next to every diff line, so the model copies line numbers instead of working them out.
4. `OllamaClient` sends each piece to Ollama's `/api/chat` and asks for JSON.
5. `ReviewParser` reads the JSON and checks every finding: a file that isn't in the piece is dropped, and a line that isn't in the diff is flagged "check by hand".
6. For a split PR, one more request writes a single summary of all the pieces.

This is a fixed pipeline, not a tool-calling loop like the first agent. The program already knows everything the model needs, so it fetches it up front and asks one focused question per piece. With a 30B model on a laptop that's faster, more predictable, and doesn't depend on perfect tool calls.

| File | What it is |
|---|---|
| `PrReviewerAgent.java` | Reads the command line and runs everything |
| `Settings.java` | Every setting, read from environment variables |
| `github/GitHubClient.java` | Reads the PR; posts the comment only with `--post-comment` |
| `diff/NumberedPatch.java` | Numbers diff lines |
| `diff/DiffChunker.java` | Splits big PRs |
| `llm/OllamaClient.java` | Talks to Ollama on your Mac, and streams the thinking with `--show-thinking` |
| `review/ReviewPrompt.java` | The model's instructions |
| `review/ReviewParser.java` | Reads and checks the model's answer |
| `review/PrReviewer.java` | The pipeline |
| `review/ReviewFormatter.java` | Writes the review as Markdown |

## Run it

You need Java 21+, Maven, Ollama with a model pulled (see the setup guide), and a GitHub token that can read the repo.

```bash
export GITHUB_TOKEN=github_pat_...        # fine-grained token: Pull requests (read) on the repos you review
# The default model is qwen3.8:27b (ollama pull qwen3.8:27b). To use another:
# export REVIEW_MODEL=nemotron-cascade3

mvn -q compile exec:java -Dexec.args="sanath-upadhya/churn-of-ages#42"
mvn -q compile exec:java -Dexec.args="https://github.com/owner/repo/pull/42"
```

## See the model's thinking

Qwen (and Cascade 3) reason before they answer. Ollama returns that reasoning separately from the review, and the reviewer keeps it:

- **Always saved:** each run writes `reviews/<owner>_<repo>_pr<N>_thinking.md`, with one section per piece reviewed (and one for the overall summary on a split PR).
- **Live, if you ask:** add `--show-thinking` and the thinking scrolls by in Terminal while the model works, so you can see it's making progress.

```bash
mvn -q compile exec:java -Dexec.args="owner/repo#42 --show-thinking"
```

The thinking goes to stderr like the progress lines, so the review itself on stdout stays clean. It's a working draft and can include ideas the model later dropped. It is never posted to GitHub, even with `--post-comment`. With `REVIEW_THINK=false` there is no thinking, and no thinking file.

## Post the review on the PR

To also post the review as a comment on the PR (this writes to GitHub, and the token then needs Pull requests: read and write):

```bash
mvn -q compile exec:java -Dexec.args="owner/repo#42 --post-comment"
```

## Settings

| Variable | Default | What it does |
|---|---|---|
| `GITHUB_TOKEN` | (none) | Needed for private repos and to avoid GitHub's low anonymous rate limit |
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `REVIEW_MODEL` | `qwen3.8:27b` | Ollama model name (`--model` overrides it for one run) |
| `REVIEW_CONTEXT_TOKENS` | `32768` | How much the model may read at once (Ollama's `num_ctx`) |
| `REVIEW_THINK` | `true` | Let the model reason first: slower, usually better |
| `REVIEW_TEMPERATURE` | `1.0` | Qwen's suggested value with thinking on |
| `REVIEW_TOP_P` | `0.95` | Qwen's suggested value with thinking on |
| `REVIEW_TOP_K` | `20` | Qwen's suggested value with thinking on |
| `REVIEW_MAX_LINES_WHOLE` | `1000` | Review in one go up to this many changed lines |
| `REVIEW_MAX_LINES_PER_CHUNK` | `600` | Piece size for bigger PRs |
| `REVIEW_TIMEOUT_SECONDS` | `900` | Give up on a piece after this long |

The line limits are estimates, not measured values for any model. Tune them on your own PRs: if reviews of big pieces feel thin, lower them.

## Which model

The default is Qwen 3.8 27B (`qwen3.8:27b`, about 19 GB at 4-bit), published in Ollama's own library. It scores a little higher than Nemotron Cascade 3 on coding tests and reasons through every word with all 27B parameters, at the cost of speed.

Nemotron Cascade 3 is the faster alternative: also about 19 GB, but only 3B of its parameters work per step. See the setup guide for how to install it, then run with `--model nemotron-cascade3`.

Both models were picked from coding-agent benchmarks, not code-review tests, so compare them on a few of your own PRs.

## Tests

```bash
mvn test
```

The tests run without the model and without the internet. They use a fake GitHub and a fake Ollama (`FakeServer.java`) to check the GitHub calls, the requests sent to Ollama, splitting, line checking, and that nothing is posted without `--post-comment`. They can't tell you how good the real model's reviews are; only a run on your Mac can.

## Ideas to try next

- Post findings as inline comments on the exact lines (GitHub's pull request review API) instead of one comment.
- Add a `--focus security` option that swaps in a security-only prompt.
- Make it a two-agent swarm: one model finds problems, a second one double-checks each finding and drops the weak ones.
- Run it from a GitHub Action on a self-hosted runner on your Mac, so every new PR gets reviewed.
