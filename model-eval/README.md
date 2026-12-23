# model-eval

Runs the same pull requests through several local models and scores their reviews, so I can compare models with numbers instead of impressions.

It uses [pr-reviewer](../pr-reviewer/)'s exact prompt and diff format, so the scores describe the reviewer I actually run. Everything happens on my Mac through Ollama. Nothing is posted to GitHub.

## What it measures

The harness ships with 13 small test PRs written in the style of a Spring Boot + MongoDB order system, plus a TypeScript front end. 11 of them have a problem planted on purpose, and 2 are clean refactors with nothing wrong. Each planted problem has an answer key: the file, the lines, a category, a severity and a few words a good review would use.

| Test PR | Planted problem | Category |
|---|---|---|
| allocation-n-plus-one | One database query per order inside a loop | performance |
| boxed-long-compare | `==` on two `Long` objects | logic |
| cancel-endpoint-no-auth | New DELETE endpoint skips the access check the others make | security |
| csv-reader-leak | File reader not closed when the header check throws | resource-leak |
| foreach-async-cancel | `forEach(async ...)` reports success before anything finishes | async |
| mongo-query-injection | User text concatenated into a MongoDB query | security |
| mongo-save-overwrites | `save()` of a half-filled object wipes the stored document | data-loss |
| optional-get-missing-fund | `Optional.get()` on a lookup that can be empty | null-handling |
| pagination-off-by-one | 1-based page number used as 0-based, skipping page one | logic |
| price-cache-race | Plain `HashMap` shared by request threads | concurrency |
| pricing-key-in-code | API key in the source, and the same key written to the logs | security (2 problems) |
| clean-extract-validation | Nothing: a pure refactor | clean |
| clean-notional-format | Nothing: a small, tested formatter | clean |

For each model it reports:

- **Caught (recall):** the share of planted problems the model found.
- **Named it:** the share it found *and* described correctly.
- **High severity caught:** recall on the high-severity problems alone.
- **Precision:** the share of the model's findings that hit a real (planted) problem.
- **F1:** one number that balances recall and precision. Flagging everything or flagging nothing both score low.
- **False alarms per clean PR:** how noisy the model is when there's nothing to find.
- **Unreadable or failed:** answers that weren't valid JSON, timeouts and Ollama errors.
- **Speed:** load time, median and slowest review time, output tokens per review and writing speed (tokens per second, from Ollama's own timings).
- **Lines on real diff lines:** the share of findings whose line number exists in the diff. The rest point at lines the model made up.

It also breaks results down problem by problem and by category, and lists every false alarm so I can read them.

## How scoring works

A finding **catches** a planted problem when it's on the same file and its line is inside the problem's lines, or within 3 lines of them (`--tolerance` changes this). The slack allows for a model pointing at the method signature or the line above.

- A finding with no line number can still catch a problem on its file, but only if its wording names the problem.
- Each problem is caught at most once, and each finding catches at most one problem. When several pairings are possible, the finding whose words name the problem wins, then the closest line.
- Extra findings on a problem that's already caught are **duplicates**. They're reported but don't count for or against the model.
- Everything else is a **false alarm**, including findings on files that aren't in the PR.

Location decides "caught", and wording decides "named". Wording is checked with keywords (for example "leak", "close", "try-with-resources"), which is crude, so it's reported as its own column instead of being mixed into the main score.

A false alarm only means "not in the answer key". A model may find a real problem I didn't plant. The report lists every false alarm, and every raw answer is saved, so I can check. If one turns out to be real, I add it to that case's `case.json` and it counts from the next run.

Rates are totals over all reviews (a PR with two problems counts twice), not averages of averages. With `--runs 3`, every PR is reviewed three times per model, which smooths out the randomness of sampling at temperature 1.0.

## Run it

You need Java 21+, Maven, and Ollama with the models you want to compare, set up the same way as for [pr-reviewer](../pr-reviewer/README.md). `nemotron-cascade3` is the name pr-reviewer's setup gives Cascade 3; use whatever `ollama list` shows on your Mac.

```bash
cd model-eval

# Quick check: every test PR once with the two default models (qwen3.8:27b and nemotron-cascade3)
mvn -q compile exec:java

# Numbers worth sharing: three runs each
mvn -q compile exec:java -Dexec.args="--runs 3"

# Other models, or only some test PRs
mvn -q compile exec:java -Dexec.args="--models qwen3.8:27b,nemotron-cascade3,gemma3:27b --runs 3"
mvn -q compile exec:java -Dexec.args="--case price-cache-race,csv-reader-leak"
```

| Option | What it does |
|---|---|
| `--models a,b` | Ollama models to compare (default: `EVAL_MODELS`, else `qwen3.8:27b,nemotron-cascade3`) |
| `--runs N` | Reviews per test PR per model (default 1) |
| `--case id,id` | Only these test PRs |
| `--cases DIR` | Folder of test PRs (default `cases`) |
| `--out DIR` | Where results go (default `results/<date-time>`) |
| `--tolerance N` | Lines a finding may be off and still catch a problem (default 3) |
| `--seed N` | Fixed random seed, so a run can be repeated |
| `--no-think` | Turn the models' thinking off, to measure what it's worth |
| `--keep-loaded` | Don't unload each model after its reviews |

The model settings come from environment variables, with the same defaults as pr-reviewer, so every model is asked the same way: `OLLAMA_URL`, `EVAL_THINK` (true), `EVAL_TEMPERATURE` (1.0), `EVAL_TOP_P` (0.95), `EVAL_TOP_K` (20), `EVAL_CONTEXT_TOKENS` (32768), `EVAL_SEED`, `EVAL_TIMEOUT_SECONDS` (900).

A few things the harness takes care of:

- **Models are run one at a time.** Each is loaded first, with its load time measured apart from review time, and unloaded at the end. Two 20 GB models can't share a 32 GB Mac.
- **Missing models are skipped.** If a model isn't in `ollama list`, the report says so and the rest still run.
- **Models that can't think** are asked again with thinking off, and the report notes it.

How long it takes depends on the model. My rough estimate for these small PRs, with thinking on, is about 1 to 3 minutes per review for Qwen 3.8 27B and well under a minute for Cascade 3. So `--runs 3` (39 reviews per model) is roughly an hour or two for Qwen and under half an hour for Cascade 3. These are estimates, not measurements.

## What you get

```
results/20261223-091500/
  report.md                                  the tables below
  results.json                               the same numbers, for scripts or charts
  answers/qwen3.8_27b/price-cache-race-run1.json   each raw answer, its thinking, and how it was scored
```

### Sample report

This sample comes from the test suite, where two scripted fake models stand in for real ones, so the numbers only show the report's shape. They are **not** results for any real model.

| Model | Caught | Named it | High severity caught | Precision | F1 | False alarms | False alarms per clean PR | Unreadable or failed |
|---|---|---|---|---|---|---|---|---|
| `good-model:7b` | 83% (20/24) | 83% (20/24) | 88% (14/16) | 91% | 0.87 | 2 | 0.50 | 0 of 26 |
| `noisy-model:3b` | 33% (8/24) | 0% (0/24) | 50% (8/16) | 25% | 0.29 | 24 | 1.00 | 2 of 26 |

| Problem | Test PR | Category | Severity | `good-model:7b` | `noisy-model:3b` |
|---|---|---|---|---|---|
| n-plus-one | allocation-n-plus-one | performance | medium | 2/2 | 0/2 |
| boxed-compare | boxed-long-compare | logic | high | 0/2 | 0/2 |
| missing-auth | cancel-endpoint-no-auth | security | high | 2/2 | 2/2 |
| ... | | | | | |

The full report also has the speed table, recall by category, every false alarm, failed reviews and skipped models.

## Add a test PR

Each test PR is a folder in `cases/` with two files:

- `diff.patch`: the change as a git diff, which is what `git diff` prints.
- `case.json`: the title and description an author would write, and the answer key:

```json
{
  "title": "Cache instrument prices in memory",
  "description": "The booking screen calls the price feed on every keystroke...",
  "expected": [
    {
      "id": "unsafe-map",
      "file": "src/main/java/com/acme/oms/pricing/PriceCache.java",
      "lines": [12, 23],
      "category": "concurrency",
      "severity": "high",
      "summary": "A plain HashMap in a singleton service is shared by request threads...",
      "keywords": ["thread", "concurrent", "race", "synchroniz", "computeifabsent"]
    }
  ]
}
```

Line numbers are lines in the new version of the file. Leave `expected` empty for a clean PR. The loader refuses a case whose answer key points at a file or line that isn't in the diff, and `mvn test` loads every case, so a broken answer key fails the build.

A real PR from one of my repos works too: `git diff main...my-branch > diff.patch`, then write the answer key.

## How the code is laid out

| File | What it is |
|---|---|
| `EvalHarness.java` | Reads the command line and runs everything |
| `EvalRunner.java` | Loads each model, runs every case, unloads it |
| `cases/CaseLoader.java` | Reads the test PRs and checks each answer key against its diff |
| `diff/NumberedPatch.java` | Numbers diff lines (copied from pr-reviewer) |
| `llm/OllamaClient.java` | Talks to Ollama: list, load, review, unload, with Ollama's token counts and timings |
| `review/ReviewPrompt.java` | pr-reviewer's prompt, word for word |
| `review/ReviewParser.java` | Reads a model's JSON review |
| `score/Scorer.java` | Matches findings to planted problems |
| `score/ModelSummary.java` | Adds up one model's numbers |
| `report/ReportWriter.java` | Writes report.md, results.json and the raw answers |

pr-reviewer's prompt and diff numbering are copied rather than shared, so the two folders stay independent. If I change the reviewer's prompt, I copy it into `ReviewPrompt.java` and rerun the eval to see whether the change helped.

## Tests

```bash
mvn test
```

24 tests run without Ollama or a model. A small fake server stands in for Ollama, with two scripted models whose answers are known, so every number in the report can be checked by hand. The tests also confirm that the harness only ever calls Ollama's own endpoints on localhost.

## Ideas for later

- Have a stronger model act as a judge of whether each finding describes the problem, instead of keywords.
- Run real PRs from my repos, with answer keys written from the bugs that were later fixed.
- Compare prompt versions, not just models, by making the prompt a setting.
