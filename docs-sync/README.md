# docs-sync

An AI agent that reads a code change and fixes the README sections and Javadoc it made out of date. It runs on a model on your own Mac through Ollama, like the other agents in this repo.

You rename `--max-retries` to `--retries`, change a method's parameters, or switch a setting from seconds to milliseconds. The code compiles and the tests pass, but the README still shows the old flag and the Javadoc still documents a parameter that no longer exists. docs-sync finds those spots, asks the model whether each one is now wrong, and writes the fixes as a patch you can read before applying.

Run it on your branch before you open a PR. Nothing in your repo changes unless you pass `--apply`.

## How it works

```mermaid
flowchart TD
    G[git diff: your branch vs main,<br/>uncommitted edits included] --> A[What changed<br/>names removed, signatures changed,<br/>flags and settings added]
    A --> F[Find doc blocks to check<br/>Javadoc + Markdown sections]
    F --> P[Proven mistakes<br/>@param for a parameter that's gone]
    F --> M{Model, one block at a time:<br/>out of date? edits?}
    P --> M
    M -->|still right| OK[Listed as checked]
    M -->|stale, no fix| H[Check by hand]
    M -->|edits| C{Program checks<br/>every edit}
    C -->|refused: reasons| M
    C -->|passed| OUT[report.md + docs-sync.patch<br/>--apply writes them]
```

The work is split on purpose. **The program decides where to look and whether a fix is safe. The model decides whether a block is wrong and how to word the fix.**

1. **What changed.** The agent compares your repo with a starting point (by default, where your branch left `main`) up to the files on disk now, so uncommitted edits and new files count. From the diff and the files it works out, without the model:
   - **Removed names**: flags (`--max-retries`), settings named like environment variables (`INVOICE_TIMEOUT_SECONDS`), and Java classes, methods and fields that existed before and now appear in **no** code file. A name that moved to another file isn't removed. Comments don't count as code here, since a comment still mentioning the old name is exactly what it's looking for.
   - **Changed members**: Java methods, constructors and fields whose code or signature changed, read with [JavaParser](https://javaparser.org/).
   - **Added flags and settings.**
2. **Which docs to check.** These are the doc blocks it picks:

| What | Why it's picked |
|---|---|
| Javadoc of a method, constructor or field whose code changed | The comment describes code that's now different |
| Javadoc anywhere in the repo that mentions a removed name | It points at something that no longer exists |
| A Markdown section, anywhere in the repo, that mentions a removed name | Same, in a README or docs page |
| A Markdown section in the same folder or above that mentions a method whose signature changed, or a constant whose value changed | Usage examples and defaults go stale this way |
| A Markdown section in the same folder or above that lists other flags (or settings) from a file where the change added a new one | An options table that's missing the new option |

   A Markdown "section" runs from one heading to the next (headings inside code blocks don't count). Sections over 100 lines are cut into pieces.

3. **Proven mistakes.** For each changed method, the program compares the `@param` tags with the real parameters, and flags `@return` on a method that returns nothing. These are facts, not opinions, so they're reported even if the model says the comment is fine.
4. **The model, one block at a time.** It gets the block, why it was picked, the proven mistakes, and the part of the code change that matters (the method's code before and after, or the diff lines where the removed name was). It answers with JSON: is the block out of date, why, and a list of find-and-replace edits.
5. **The checks.** Every edit goes through the guard below. If some are refused, the model gets one more try with the reasons.
6. **The output.** `runs/<repo>_<time>/` gets `report.md`, `docs-sync.patch` (made by git, so `git apply` takes it) and `thinking.md` (the model's reasoning for each block). With `--apply`, the fixes go straight into your files.

### The checks on every edit

A prompt can be ignored, so the rules that matter live in code:

| Check | What it stops |
|---|---|
| The text to replace must appear **exactly once** in the doc block | Edits outside the block, or to the wrong copy of a repeated sentence |
| After a Javadoc edit, the Java file must parse, and its code with all comments removed must be **identical** to before | A "doc fix" that changes code |
| The new text can't mention a name the change **removed** | Writing the stale name back in, which models do surprisingly often |
| No `/*` or `*/` in Javadoc edits, no added or removed ``` in Markdown edits | A broken comment or a broken page |
| An edit can't replace a short phrase with more than 4 times as much text (2,000 characters at least) | Rewriting a section when one line was wrong |
| With `--apply`, a file that changed on disk since the agent read it isn't written | Overwriting an edit you made while it was working |

Models also often drop the ` * ` at the start of new Javadoc lines, or indent it wrong. The program puts it back to match the line above.

### Design choices

**A pipeline, not a free-roaming agent.** [test-writer](../test-writer/) gives the model tools and lets it drive, because writing tests needs trial and error. Here, the hard part of "where could the docs be wrong?" is answerable with plain code: names that vanished, signatures that changed. Doing that part in code makes it fast, repeatable and testable, and spends the model's time where judgement is needed: is this sentence still true, and what should it say instead? The model still gets feedback: a refused edit goes back to it with the reason.

**Find-and-replace edits, not rewritten blocks.** The model copies the exact words it wants to change. Everything else in the block stays byte for byte the same, so the patch is small and easy to review, and an edit the model got wrong fails the "exactly once" check instead of quietly mangling the text.

**Compared with what's on disk.** The diff, the doc blocks and the edits all describe the same version of each file, so line numbers always line up, and you can run it before you commit.

**Plain words don't count as mentions.** If a method called `send` is removed, Javadoc that says "send the invoice" isn't stale. A plain lowercase name only counts as a mention in code-like places: `` `send` ``, `send(`, `#send`, `.send`, `{@code send}`, `{@link ...send}`. Names that look like code (`sendAll`, `InvoiceSender`, `--max-retries`, `INVOICE_FROM`) count wherever they appear.

**The same model settings as the other agents.** It reads `REVIEW_MODEL`, `REVIEW_THINK`, `REVIEW_CONTEXT_TOKENS` and the rest, so one set of exports works for every agent here. `DOCS_SYNC_MODEL` overrides the model for this agent only.

| File | What it is |
|---|---|
| `DocsSync.java` | The command line and the run from start to finish |
| `Settings.java` | Every setting, read from environment variables |
| `SampleRepo.java` | Builds the sample repo from `sample/before` and `sample/after` |
| `git/ChangeSet.java` | Picks the starting point and loads the change, new files included |
| `git/DiffParser.java` | Reads `git diff` output |
| `find/ChangeAnalysis.java` | Removed names, changed members, added flags and settings |
| `find/JavaSource.java` | JavaParser: members, their Javadoc, "same code apart from comments?" |
| `find/CandidateFinder.java` | Picks the doc blocks to check, and the proven `@param` mistakes |
| `find/MarkdownSections.java` | Splits Markdown at headings |
| `find/Mentions.java`, `Symbols.java`, `Comments.java` | What counts as a mention, flags and settings, stripping comments from code |
| `fix/Fixer.java` | Asks the model about each block, checks its edits, retries once |
| `fix/EditGuard.java` | The checks on every edit |
| `fix/Prompts.java` | The model's instructions and the question for each block |
| `fix/ReplyParser.java` | Reads the model's JSON, forgiving about wrapping |
| `llm/OllamaClient.java` | Ollama's `/api/chat` |
| `report/Fixes.java`, `ReportWriter.java` | The patch, `--apply`, `report.md` and `thinking.md` |

## Run it

You need Java 21+, Maven, git, and Ollama with a model pulled. The repo you point it at must be a git repository.

```bash
cd docs-sync
ollama pull qwen3.8:27b          # if you haven't already

# Try it on the sample repo (it's built under runs/):
mvn -q compile exec:java -Dexec.args="--sample"

# On your own branch, before opening a PR:
mvn -q compile exec:java -Dexec.args="/path/to/your-repo"

# Happy with report.md? Apply the patch it wrote:
cd /path/to/your-repo && git apply /path/to/ai-agents/docs-sync/runs/<repo>_<time>/docs-sync.patch
```

### Options

| Option | What it does |
|---|---|
| `--base REF` | Compare with this branch, tag or commit instead of picking one |
| `--apply` | Write the fixes into your files (they're also in the patch) |
| `--check` | Exit with code 1 if anything is out of date, for scripts and git hooks |
| `--model NAME` | Use this Ollama model, for example `nemotron-cascade3` (faster) |
| `--max N` | Check at most N doc blocks (default 25). The rest are listed in the report as skipped. |
| `--no-think` | Turn the model's thinking off: faster, usually a little worse |
| `--show-thinking` | Print the model's thinking after each block (it's always saved to `thinking.md`) |
| `--sample` | Build the sample repo under `runs/` and run on it |
| `--out DIR` | Where to write reports (default `runs/`) |

**The starting point**, if you don't pass `--base`: where your branch left `main` (or `master`). On `main` itself: the last commit if you have uncommitted changes, else the commit before it.

### The sample repo

`sample/before/` is a tiny invoice sender: a CLI with `--customer` and `--max-retries`, an `INVOICE_TIMEOUT_SECONDS` setting, an `InvoiceSender.send(String customerId)` method, and a README documenting all of it. `sample/after/` is the same project after a code change that didn't touch the docs:

- `--max-retries` renamed to `--retries`, and a new `--dry-run` flag
- `INVOICE_TIMEOUT_SECONDS` replaced by `INVOICE_TIMEOUT_MS`, in milliseconds
- `send(String customerId)` became `send(String accountId, boolean dryRun)`
- `DEFAULT_RETRIES` went from 3 to 5

`--sample` commits "before" on `main` and "after" on a branch, then runs on that branch. A good run finds 6 stale blocks: the `send` Javadoc, the `Main` class Javadoc, and the README's Usage, Options, Configuration and "Using it from code" sections. It should also say that two more blocks it checked are still right: the Javadoc of `DEFAULT_RETRIES` (it gives no number) and of `sendAll` (its behaviour didn't change).

### A sample run

This is a real run of the program on the sample, from the end-to-end test, **with a scripted fake in place of the model**: the model's answers are canned, everything else (git, finding the blocks, the checks, the retries, the patch) is real. A run with Qwen writes its own answers and takes much longer per block.

```text
Compared repo with where this branch left main: 2 files changed.
Checking 8 doc blocks with scripted-model:
  [1/8] InvoiceSender.send(String, boolean)
        -> out of date, fixed with 1 edit (0 s)
  [2/8] README.md, "Usage" (lines 5-10)
        -> out of date, fixed with 1 edit (0 s)
  [3/8] README.md, "Options" (lines 11-17)
        -> out of date, fixed with 1 edit (0 s)
  [4/8] README.md, "Configuration" (lines 18-24)
        -> out of date, fixed with 1 edit (0 s)
  [5/8] Javadoc in src/main/java/com/example/invoice/Main.java at line 3
        -> out of date, fixed with 2 edits (0 s)
  [6/8] InvoiceSender.DEFAULT_RETRIES
        -> still right (0 s)
  [7/8] InvoiceSender.sendAll(List<String>)
        -> still right (0 s)
  [8/8] README.md, "Using it from code" (lines 25-31)
        -> out of date, fixed with 1 edit (0 s)

6 doc blocks are out of date: 6 fixed in docs-sync.patch.
```

The scripted answers include two of the mistakes a real model makes, to show the program catching them: for the Options section, the first answer quotes text that isn't in the README exactly as written, so the edit is refused and the model is asked again with the reason; for the Configuration section, the first answer is prose instead of JSON, so it's asked again for JSON.

Part of the `report.md` it wrote:

````markdown
#### InvoiceSender.send(String, boolean)

The parameter was renamed to accountId and dryRun was added.

- Found by the program: `@param customerId` names a parameter that send(String, boolean) doesn't have.
- Found by the program: Parameter `accountId` has no `@param` tag, though the others do.
- Found by the program: Parameter `dryRun` has no `@param` tag, though the others do.

```diff
-     * @param customerId the customer's id, for example "C-1042"
+     * @param accountId the account's id, for example "C-1042"
+     * @param dryRun if true, print the invoice instead of sending it
```

#### README.md, "Options" (lines 11-17)

--max-retries became --retries (default now 5), and --dry-run is new.

```diff
-| `--max-retries N` | How many times to retry a failed send (default 3) |
+| `--retries N` | How many times to retry a failed send (default 5) |
+| `--dry-run` | Print the invoices instead of sending them |
```

Refused along the way: "| `--max-retries` | retries |" isn't in the block exactly as written.

### What the change did, as the program sees it

- Removed from all code: `--max-retries` (flag), `INVOICE_TIMEOUT_SECONDS` (setting)
- Added: `--retries` (flag), `--dry-run` (flag), `INVOICE_TIMEOUT_MS` (setting)
- Definition changed: `DEFAULT_RETRIES` in src/main/java/com/example/invoice/InvoiceSender.java
- Signature changed: `send(String)` → `send(String, boolean)` in src/main/java/com/example/invoice/InvoiceSender.java

### Checked and still right

- InvoiceSender.DEFAULT_RETRIES: It gives no number, so it's still right.
- InvoiceSender.sendAll(List<String>): It still sends to every customer and returns the count.
````

### How long it takes

Finding the blocks takes a second or two. The rest is one model reply per block (two if it needs a retry). With thinking on, a 27B model on a 32 GB Mac can take from under a minute to a couple of minutes per reply, so the sample's 8 blocks would be roughly 5 to 15 minutes. That's an estimate, not a measurement: time a run on the sample to see. To go faster, use `--model nemotron-cascade3` or `--no-think`, or lower `--max`.

## Settings

| Variable | Default | What it does |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `DOCS_SYNC_MODEL` | (unset) | The model for this agent only. Falls back to `REVIEW_MODEL`, then `qwen3.8:27b` |
| `REVIEW_MODEL` | `qwen3.8:27b` | The model shared by the agents in this repo |
| `REVIEW_CONTEXT_TOKENS` | `32768` | Ollama's `num_ctx`: how much the model reads at once |
| `REVIEW_THINK` | `true` | Let the model reason before answering. Models that can't think are asked again with it off, automatically. |
| `REVIEW_TEMPERATURE`, `REVIEW_TOP_P`, `REVIEW_TOP_K` | `1.0`, `0.95`, `20` | Qwen's suggested values with thinking on |
| `REVIEW_TIMEOUT_SECONDS` | `900` | How long to wait for one reply |
| `DOCS_SYNC_MAX_CANDIDATES` | `25` | The most doc blocks checked per run (same as `--max`) |
| `DOCS_SYNC_MAX_EVIDENCE_CHARS` | `12000` | How much of the code change goes with each Markdown section |

## Tests

```bash
mvn test
```

39 tests, no model and no network needed. The end-to-end tests build the sample repo with real git in a temporary folder and run the whole agent with a scripted model: they check which blocks are found, that the proven `@param` mistakes come first, that refused and unreadable answers are retried, that `git apply` accepts the patch, that `--apply` changes only doc text (the Java files' code is compared with comments removed), and that uncommitted edits and new untracked files are picked up. Other tests cover the diff parser, JavaParser reading, the edit checks one by one, the JSON reader, Markdown sections, what counts as a mention, and the Ollama client against a fake server.

## Limits

- **Java and Markdown only.** Javadoc is read with JavaParser. Other languages still count for removed flags and settings (it reads any text file), but their own doc comments aren't checked.
- **It finds what's tied to a name.** A README sentence that's wrong without naming anything that changed ("retries happen instantly", when the change added a delay) won't be picked. The Javadoc of a method whose code changed is always checked, so that kind of drift is caught there.
- **Renames show up as "removed" plus "added".** The model sees both lists, so it can usually tell `--max-retries` became `--retries`, but the program doesn't pair them up itself.
- **The model can still be wrong about wording.** The checks guarantee where an edit lands and that code doesn't change, not that the new sentence is true. That's why the default is a patch for you to read.
