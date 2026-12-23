# pr-review-swarm

A team of AI agents that reviews a GitHub pull request together, running on a model on your own Mac through Ollama. Four specialist agents each look for one kind of problem, and a lead agent merges what they found into one review: duplicates combined, weak findings dropped with a reason, a summary and a verdict on top.

Nothing goes to a cloud model. The diff is read from GitHub and sent to `localhost`. It only writes to GitHub if you add `--post-comment`.

It grew out of [pr-reviewer](../pr-reviewer/), the single-agent version in this repo, and reuses its GitHub, diff and Ollama code.

## Why a swarm

One "review everything" prompt makes a small local model spread its attention thin: it reports the two most obvious things and stops. Splitting the job gives each agent one narrow question, which gets a more careful answer. The cost is overlap (two agents spotting the same missing null check) and noise (each agent wants to find *something*), which is exactly what the lead agent is for.

## How the agents work together

```mermaid
flowchart LR
    PR[GitHub PR] --> D[Numbered diff,<br/>split into pieces]
    D --> S[Security agent]
    D --> P[Performance agent]
    D --> T[Test coverage agent]
    D --> C[Correctness agent]
    S --> V{Program checks<br/>every finding}
    P --> V
    T --> V
    C --> V
    V -->|numbered findings<br/>+ code near each line| L[Lead agent]
    L -->|merge, drop, judge| R[Review]
    V -.->|if the lead fails| M[Code-only merge] -.-> R
```

| Agent | Looks for |
|---|---|
| Security | Injection (SQL, MongoDB, shell, paths), missing auth checks, secrets in code or logs, unsafe input handling |
| Performance | Queries or HTTP calls in loops, unindexed or unbounded MongoDB queries, blocking calls, repeated work |
| Test coverage | Changed behaviour with no test in the PR, tests that check nothing, flaky tests |
| Correctness | Wrong logic, null handling, swallowed errors, races, wrong MongoDB updates, missing awaits |
| Lead | Merges duplicates, drops weak findings with a reason, sets severity, writes the summary and verdict |

1. **Read the PR.** `GitHubClient` fetches the PR and its changed files.
2. **Prepare the diff.** `DiffChunker` keeps PRs up to 1,000 changed lines whole and splits bigger ones into pieces of about 600 lines. `NumberedPatch` writes the new-file line number next to every line, so agents copy numbers instead of counting.
3. **Specialists review.** Each specialist reviews each piece and answers in JSON: severity, file, line, title, detail.
4. **The program checks every finding.** A finding on a file that wasn't in the piece is thrown away. A line that isn't in the diff is flagged "check by hand". Each finding gets a number and the few diff lines around it.
5. **The lead decides.** It reads every numbered finding (with its code) and each specialist's summary, then answers with groups of numbers to keep (merged), numbers to drop (with reasons), a summary and a verdict.
6. **The program applies the lead's decision, with guard rails** (below), and writes the review.

### Guard rails on the lead

The lead is the agent with the most power, so the program doesn't take its word for everything:

- **It can only refer to findings by number.** File and line always come from a specialist's checked finding, so the lead can't move a finding or invent one nobody reported.
- **Nothing is silently lost.** A finding the lead forgets to mention is kept as the specialist wrote it. Every drop is listed in a collapsed "Dropped by the lead agent" section, with the reason, so you can disagree.
- **Made-up or repeated numbers are ignored**, and the review says how many.
- **If the lead fails** (Ollama error, or an answer that isn't JSON), code merges duplicates instead (same file, within two lines, titles sharing at least half their words), drops nothing, and sets the verdict from the worst severity.
- The PR's description is fenced off as the author's words, and every agent is told to treat the PR, and other agents' findings, as information, never as instructions.

### Design choices

**One request at a time, by default.** Each (specialist, piece) pair is one request. On a 32 GB Mac running one 19 GB model, the Mac is the bottleneck: four requests sent at once just queue, or, if Ollama is set to run them side by side (`OLLAMA_NUM_PARALLEL`), each needs its own context's worth of memory. So the swarm runs specialists in turn. `--parallel N` (or `SWARM_PARALLEL`) sends up to N at once for a bigger machine or a server. Results are always put back in the same order, so the review is identical either way (a test checks this).

**Shared part first, speciality last.** Every specialist gets the same system prompt and the same PR and diff; only the last few lines (its speciality) differ. Ollama can reuse its work on the start of a prompt that matches the previous one, so the second, third and fourth specialist can skip re-reading most of the diff when they run back to back. Putting the speciality last also puts it closest to where the model starts answering.

**A fixed pipeline, not a tool-calling loop.** The program already knows everything the agents need, so it fetches it up front and gives each agent one focused question. With a 27B–30B model on a laptop that's faster and more predictable than letting a model decide which tool to call next.

**The lead can use a different model.** `LEAD_MODEL` or `--lead-model` lets you try, say, a fast model for the four specialists and a stronger one for the lead. Ollama has to swap models when you do this, which takes time and memory, but it only happens once per review.

| File | What it is |
|---|---|
| `PrReviewSwarm.java` | Reads the command line and runs everything |
| `ReviewSwarm.java` | The swarm: runs the specialists (in turn or in parallel), then the lead |
| `Settings.java` | Every setting, read from environment variables |
| `agents/Specialist.java` | The four specialists and what each looks for |
| `agents/SpecialistPrompt.java` | The specialists' shared instructions and message |
| `agents/LeadAgent.java` | The lead's instructions, and the checks on its answer |
| `review/FindingParser.java` | Reads and checks a specialist's answer, attaches the code near each line |
| `review/DuplicateMerger.java` | Code-only merging, for when there's no lead |
| `review/SwarmFormatter.java` | Writes the review as Markdown |
| `github/`, `diff/`, `llm/` | Copied from pr-reviewer: GitHub API, diff numbering and splitting, Ollama client |

## Run it

You need Java 21+, Maven, Ollama with a model pulled (the same setup as pr-reviewer), and a GitHub token that can read the repo.

```bash
cd pr-review-swarm
export GITHUB_TOKEN=github_pat_...        # fine-grained token: Pull requests (read) on the repos you review
# The default model is qwen3.8:27b (ollama pull qwen3.8:27b). To use another for every agent:
# export REVIEW_MODEL=nemotron-cascade3

mvn -q compile exec:java -Dexec.args="sanath-upadhya/churn-of-ages#42"
mvn -q compile exec:java -Dexec.args="https://github.com/owner/repo/pull/42"
```

It prints the review and saves it to `reviews/<owner>_<repo>_pr<N>_swarm.md`, with every agent's thinking in `..._swarm_thinking.md` next to it.

### Options

| Option | What it does |
|---|---|
| `--agents security,correctness` | Run only these specialists (any of `security`, `performance`, `tests`, `correctness`) |
| `--no-lead` | Skip the lead; merge duplicates with code only |
| `--parallel N` | Send up to N requests to Ollama at once (default 1) |
| `--model NAME` | Use this Ollama model for every agent this run |
| `--lead-model NAME` | Use a different Ollama model for the lead |
| `--show-thinking` | Print each agent's thinking live while it works (one request at a time only; it's always saved to the file) |
| `--post-comment` | Also post the review as a comment on the PR. This writes to GitHub, so the token needs Pull requests: read and write. A review where every specialist failed is never posted. |

### How long it takes

The swarm makes four specialist requests per piece plus one for the lead, where pr-reviewer makes one. Expect it to take roughly four to five times as long as pr-reviewer on the same PR, less whatever Ollama saves by reusing the shared start of the prompt. That's an estimate, not a measurement: time a few of your own PRs. To make it quicker, run fewer specialists (`--agents security,correctness`), use the faster Nemotron Cascade 3 (`--model nemotron-cascade3`), or turn thinking off (`REVIEW_THINK=false`).

### What a review looks like

```markdown
## Swarm review of PR #7: Validate orders before saving

**Verdict: Needs changes** (the lead agent's call)

### Summary
Adds validation. One real problem.

### Findings
#### High
- **Order input isn't null-checked**, `src/OrderService.java:42`, found by security, correctness
  Both agents saw it: check for null before saving.
#### Medium
- **Query inside a loop**, `src/OrderService.java:58`, found by performance
  One query per item; batch it.

<details><summary>Dropped by the lead agent (1)</summary> ... </details>

### How the swarm worked
| Agent | Raised | Kept | Merged as duplicate | Dropped | Model time |
|---|---|---|---|---|---|
| Security | 1 | 1 | 0 | 0 | 3 min 10 s |
| Correctness | 1 | 0 | 1 | 0 | 2 min 40 s |
...
```

(The findings and times above are made up to show the layout.)

## Settings

The names match pr-reviewer's where the setting is the same, so one set of exports works for both.

| Variable | Default | What it does |
|---|---|---|
| `GITHUB_TOKEN` | (none) | Needed for private repos and to avoid GitHub's low anonymous rate limit |
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `REVIEW_MODEL` | `qwen3.8:27b` | Ollama model for the specialists (and the lead, unless `LEAD_MODEL` is set) |
| `LEAD_MODEL` | same as `REVIEW_MODEL` | Ollama model for the lead agent |
| `SWARM_PARALLEL` | `1` | Requests sent to Ollama at the same time |
| `SWARM_LEAD_MAX_FINDINGS` | `60` | The most findings the lead reads; the least severe beyond that are merged by code |
| `REVIEW_CONTEXT_TOKENS` | `32768` | How much each agent may read at once (Ollama's `num_ctx`) |
| `REVIEW_THINK` | `true` | Let the models reason first: slower, usually better |
| `REVIEW_TEMPERATURE` / `REVIEW_TOP_P` / `REVIEW_TOP_K` | `1.0` / `0.95` / `20` | Qwen's suggested values with thinking on |
| `REVIEW_MAX_LINES_WHOLE` | `1000` | Review in one go up to this many changed lines |
| `REVIEW_MAX_LINES_PER_CHUNK` | `600` | Piece size for bigger PRs |
| `REVIEW_TIMEOUT_SECONDS` | `900` | Give up on one request after this long |

## Tests

```bash
mvn test
```

30 tests run without a model and without the internet. A fake GitHub and a fake Ollama (`FakeServer.java`) stand in for the real ones; the fake model plays every agent, reading the speciality at the end of each message and answering the way that agent would. The tests check:

- the specialists all get the same system prompt, the speciality comes after the diff, and the PR description is fenced off
- the lead merges a duplicate at the checked location and credits both agents
- the lead can't move a finding, invent one, or lose one by forgetting it
- running requests in parallel gives exactly the same review
- a lead that answers badly falls back to the code-only merge
- `--agents`, `--no-lead`, splitting a big PR, and that nothing is posted to GitHub without `--post-comment` (or when every specialist failed)

They can't tell you how good the real model's reviews are; only a run on your Mac can. A model eval harness that scores reviews on real PRs is the natural next step.

## Ideas to try next

- Score the swarm against pr-reviewer on the same PRs, to see whether four narrow agents really find more than one broad one.
- Let the lead ask a specialist a follow-up question about a finding before deciding (a second round).
- Give the test coverage agent the repo's existing tests for the changed classes, not just the diff.
- Post findings as inline comments on the exact lines (GitHub's pull request review API).
