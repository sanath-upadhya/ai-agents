# dependency-upgrader

An AI agent that upgrades a library in a Maven project. It moves the library to the new version, builds the project, reads what broke, fixes the code, and builds again, round after round, until the build and the tests pass. Then it writes up what it changed and why, and can open a draft pull request.

It runs on a model on your own Mac through Ollama. Your project folder is never changed: the agent works in a copy. It only writes to GitHub if you add `--open-pr`.

## Why this is an agent and not a script

A script can bump a version number. The hard part of an upgrade is what comes after: the method that moved, the class that was renamed, the test that now fails. This agent acts, looks at the result, and acts again. The compiler and the tests are its feedback, and the program, not the model, decides whether a round made things better or worse.

## How it works

```mermaid
flowchart TD
    A[Copy your project] --> B{Build it as it is}
    B -->|fails| X[Stop: fix the project first]
    B -->|passes| C[Change the version in pom.xml]
    C --> D[Build and test]
    D -->|passes| R[Summary, report, patch<br/>and a draft PR if asked]
    D -->|fails| E[Model reads the errors, the files<br/>they point at, release notes<br/>and earlier rounds]
    E --> F[Program checks each edit<br/>against the guard rails]
    F --> G[Apply, save the round, build]
    G --> H{Better than the best so far?}
    H -->|yes| D
    H -->|worse| U[Undo the round] --> D
    G -.->|same errors 3 builds running,<br/>or 5 rounds used| S[Stop and report<br/>the best attempt]
```

1. **Copy the project.** If it's in a git repository, the copy is a `git clone` with a new branch, `upgrade/<artifact>-<version>`. If not, the files are copied and a git repository is started in the copy, only so each round can be saved and undone.
2. **Build it as it is.** If the project doesn't build before the upgrade, the agent stops, because it couldn't tell the upgrade's errors from the ones already there.
3. **Change the version.** `PomEditor` finds the library in every `pom.xml`, whether the version is written on the dependency or as a property like `${guava.version}`, and changes only that text, so the diff shows nothing else.
4. **Build and read the result.** `BuildOutputParser` reads Maven's log: how far the build got (compiling the code, compiling the tests, running the tests), each compiler error with its file and line, each failing test, and the lines of the stack trace that are in your own code. Maven's boilerplate and its repeated errors are dropped.
5. **Ask the model for a fix.** It gets the errors, each file they point at with line numbers, the `pom.xml`, the release notes that matter, and what earlier rounds tried and what happened. It answers with exact find-and-replace edits and one line on why for each.
6. **Check and apply.** The guard rails below decide which edits go in. Each round is saved as a commit.
7. **Judge the round.** A build that gets further is better, even with more errors: fixing the main code often uncovers errors in the tests, and that is progress. Within the same step, fewer errors is better. A round that makes things worse is undone with `git reset`, and the model is told so.
8. **Finish.** When the build passes, the model writes a short summary of the whole change, and the agent writes `report.md`, `upgrade.patch` and `thinking.md`. With `--open-pr`, it pushes the branch and opens a draft PR with the report as its description.

### Guard rails

The model is good at reading a compiler error and suggesting a fix. It is also capable of "fixing" a build by deleting the failing test or putting the old version back. The program checks every edit, so the only way to a passing build is a real fix:

- **Only existing files under a `src/` folder, or a `pom.xml`, can change.** Nothing outside the copy, nothing in `target/` or `.git/`, and no new files.
- **The find text must appear exactly once.** If it doesn't, the edit is refused and the model is told why. (Two forgiving matches help small models: the line-number prefix from the prompt is ignored, and so are indentation and trailing spaces.)
- **The library stays on the new version.** An edit that changes it back is undone.
- **No test may be removed, disabled or skipped**, and the build may not be told to ignore failures (`@Disabled`, `skipTests`, `testFailureIgnore` and the like).
- **A person checks the rest.** Allowed changes to a test, or to a `pom.xml` beyond the version, go on a "Check by hand" list at the top of the report.
- Everything the model reads (build output, your files, release notes) is marked as information, not instructions.

### Design choices

**Work on a copy, never in your folder.** The worst a confused model can do is make a mess of a folder you can delete. You bring the result in when you're happy with it (see "What you get").

**Build before upgrading, and build clean.** The default build is `mvn -B -q clean test`. Without `clean`, Maven can reuse classes compiled against the old library and report a pass that isn't real. This happened while building the sample project.

**Find-and-replace edits, not line numbers or diffs.** A small model copies text far more reliably than it counts lines or writes a patch that applies.

**One model request per round, not a tool-calling loop.** The program already knows what the model needs (the errors, the files they name, the notes), so it gathers them and asks one focused question. With a 27B–30B model on a laptop that's faster and more predictable than letting the model choose tools.

**A cap on rounds, and a stop when stuck.** At most 5 rounds by default (`--max-rounds`). If three builds in a row fail with exactly the same errors, more rounds won't help, so it stops early and reports.

**Release notes, chosen to fit.** Unless you pass `--notes FILE|URL`, the agent reads the new version's POM on Maven Central, finds the library's GitHub repo in its `<scm>` section (following up to two parent POMs, which is where Guava keeps it), and reads its GitHub releases between the old and the new version. A big jump has far more notes than fit, so the model gets, in this order: every line that mentions a name from the build errors (if the compiler says `firstNonNull` is missing, the line saying it moved), then each new major version's notes, then the rest. If no notes are found it carries on with the errors alone, which is often enough.

**Draft PRs only, never a force-push.** `--open-pr` pushes a new branch with your own git login, refuses if that branch already exists, and opens the PR as a draft so nothing is merged and no one is pinged until you've looked.

| File | What it is |
|---|---|
| `DependencyUpgrader.java` | Reads the command line and starts the agent |
| `UpgradeAgent.java` | The loop: baseline build, bump, build, fix, judge, undo, stop |
| `Settings.java` | Every setting, read from environment variables |
| `pom/PomEditor.java` | Finds and changes the library's version in every pom.xml |
| `build/BuildOutputParser.java` | Reads Maven's log into errors, files and lines |
| `build/CommandBuildRunner.java` | Runs the build command in the copy |
| `fix/FixPrompt.java` | What the model reads each round |
| `fix/EditApplier.java` | Applies the model's edits, with the guard rails |
| `notes/ReleaseNotesFetcher.java`, `notes/ReleaseNotes.java` | Finds release notes and picks the parts that matter |
| `git/WorkCopy.java` | The copy, its branch, and a commit per round |
| `git/PullRequestOpener.java` | `--open-pr`: push the branch, open a draft PR |
| `report/ReportWriter.java` | Writes report.md (also the PR description) |
| `llm/` | Copied from pr-reviewer: the Ollama client |
| `sample-project/` | A small project on Guava 17.0 to practise on |

## Run it

You need Java 21+, Maven, git, and Ollama with a model pulled (the same setup as [pr-reviewer](../pr-reviewer/)).

```bash
cd dependency-upgrader
# The default model is qwen3.8:27b (ollama pull qwen3.8:27b). For the faster one:
# export UPGRADE_MODEL=nemotron-cascade3

# Try it on the sample project: Guava 17.0 to 33.8.0-jre breaks two things
mvn -q compile exec:java -Dexec.args="--project sample-project --library com.google.guava:guava --to 33.8.0-jre"

# On your own project; leave out --to for the newest release on Maven Central
mvn -q compile exec:java -Dexec.args="--project ~/code/my-service --library org.mongodb:mongodb-driver-sync"
```

If your project is in a git repository, the agent clones your last commit, so commit what you want included (it warns you about uncommitted changes).

### Options

| Option | What it does |
|---|---|
| `--project DIR` | Your Maven project (required) |
| `--library G:A` | The library, as `groupId:artifactId` (required) |
| `--to VERSION` | The version to move to (default: the newest release on Maven Central) |
| `--max-rounds N` | Most fix rounds before stopping (default 5) |
| `--model NAME` | Use this Ollama model for this run |
| `--build "COMMAND"` | How to build and test (default `mvn -B -q clean test`; try `mvn -B -q clean verify` if your integration tests run there) |
| `--notes FILE\|URL` | Release notes to use instead of looking for them |
| `--no-notes` | Don't use release notes |
| `--out DIR` | Where the run's folder goes (default `upgrades/`) |
| `--show-thinking` | Print the model's thinking live (it's always saved to thinking.md) |
| `--open-pr` | When the build passes, push the branch and open a draft PR. Needs `GITHUB_TOKEN` with Contents and Pull requests: read and write. |
| `--pr-repo OWNER/NAME` | The repo for `--open-pr`, if `origin` isn't a github.com address |

### What you get

Each run gets a folder, `upgrades/<artifact>-<version>-<time>/`:

| File | What's in it |
|---|---|
| `report.md` | The result, a summary of the change, what to check by hand, each round's diagnosis and edits, the release notes used, and the diff |
| `upgrade.patch` | The whole change, ready for `git apply` |
| `thinking.md` | The model's reasoning for each round |
| `work/` | The copy, with the change on branch `upgrade/<artifact>-<version>`, one commit per round |

To bring the change into your project, either apply the patch from the top of your repository, or pull the branch:

```bash
cd ~/code/my-service
git pull <run folder>/work upgrade/guava-33.8.0-jre
```

### A sample run

This is the agent on `sample-project`, with the model's answers scripted by a stand-in for Ollama so the run is repeatable (the same answers the end-to-end test uses). The builds are real Maven builds. A real model words things differently and may take more rounds.

```
Copying sample-project to .../upgrades/guava-33.8.0-jre-20261223-050600/work
Found com.google.guava:guava 17.0 in pom.xml: property <guava.version>
Building the project as it is, before changing anything...
  build passed (2 s)
Changed the version to 33.8.0-jre. Building...
  No release notes (turned off with --no-notes)
  failed while compiling the main code (2 errors) (2 s)
Round 1: asking qwen3.8:27b for a fix...
  Guava 21 removed Objects.firstNonNull and Objects.toStringHelper; both moved to MoreObjects.
  Applied 3 edits, rejected 0
  failed while compiling the tests (1 error) (2 s)
Round 2: asking qwen3.8:27b for a fix...
  The test's data setup uses the removed Objects.firstNonNull too.
  Applied 2 edits, rejected 0
  build passed (2 s)
Asking the model to summarise the change...

Result: The project builds and its tests pass on 33.8.0-jre.
```

The top of the report it wrote:

```markdown
# Upgrade com.google.guava:guava from 17.0 to 33.8.0-jre

**Result: builds and tests pass after 2 fix rounds**

## What changed
- Guava 21 removed `Objects.firstNonNull` and `Objects.toStringHelper`; `Order` now calls them
  on `MoreObjects`, where they moved.
- `OrderBookTest` used `Objects.firstNonNull` for its test data too, so it now uses
  `MoreObjects.firstNonNull`. The test checks the same thing as before.
- `Objects.equal` and `Objects.hashCode` still exist in Guava 33, so those calls are unchanged.

## Version changed in
- `pom.xml: property <guava.version>`: 17.0 → 33.8.0-jre

## Check by hand
- src/test/java/com/example/orders/OrderBookTest.java is a test and was changed: make sure it
  still checks what it used to.

## How the agent got there
| Round | What the model changed | Build after | Model time |
|---|---|---|---|
| 1 | 3 edits | failed while compiling the tests (1 error) | ... |
| 2 | 2 edits | build passed | ... |
...
```

### How long it takes

Each round is one model request plus one build. The prompt is the errors, a few files and some release notes, usually a few thousand words. On a 32 GB Mac, expect roughly 1 to 4 minutes per round with Qwen 3.8 27B and thinking on, and well under that with Nemotron Cascade 3, plus however long your build takes. That's an estimate, not a measurement: time a run on your own project. To make it quicker, use `--model nemotron-cascade3` or turn thinking off with `UPGRADE_THINK=false`.

## Settings

The Ollama ones work like pr-reviewer's. If `UPGRADE_MODEL` isn't set, `REVIEW_MODEL` is used, so one set of exports works for every agent in this repo.

| Variable | Default | What it does |
|---|---|---|
| `UPGRADE_MODEL` | `REVIEW_MODEL`, else `qwen3.8:27b` | Ollama model that writes the fixes |
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `UPGRADE_CONTEXT_TOKENS` | `32768` | How much text the model may read at once |
| `UPGRADE_THINK` | `true` | Let the model reason before answering |
| `UPGRADE_TEMPERATURE` / `UPGRADE_TOP_P` / `UPGRADE_TOP_K` | `1.0` / `0.95` / `20` | Qwen's suggested values with thinking on |
| `UPGRADE_TIMEOUT_SECONDS` | `900` | How long to wait for one model answer |
| `UPGRADE_BUILD` | `mvn -B -q clean test` | The build command |
| `UPGRADE_BUILD_TIMEOUT_SECONDS` | `900` | How long one build may take |
| `UPGRADE_MAX_ROUNDS` | `5` | Most fix rounds |
| `UPGRADE_MAX_NOTES_CHARS` | `12000` | How much of the release notes the model reads |
| `UPGRADE_MAX_FILE_CHARS` | `16000` | How much of one file the model reads (longer files are cut to the parts around the errors) |
| `GITHUB_TOKEN` | (none) | Raises GitHub's rate limit for release notes; needed for `--open-pr` |

## Tests

```bash
mvn test
```

45 tests, none of which need a real model:

- **The loop** (`UpgradeAgentTest`) uses a fake model and a fake build to script exactly what happens: a build that gets better, one that gets worse and is undone, one stuck on the same errors, a model that gives up, Ollama not running, a project that didn't build to begin with, a version that doesn't exist.
- **The guard rails** (`EditApplierTest`) try to delete a test, disable one, skip tests in the pom, put the old version back, and edit files outside the project.
- **The whole agent on the real sample project** (`SampleProjectEndToEndTest`) runs real Maven builds, with a fake Ollama server giving the fix a good model would. It checks the real compiler output reaches the model and that the patch applies. It needs `mvn` on your PATH and, the first time, the internet to download Guava 33.8.0. Skip it with `mvn test -Dsample.run=false`.
- The rest cover reading Maven logs, editing pom.xml files, comparing versions, finding release notes (with fake Maven Central and GitHub servers), and `--open-pr` against a local git repository.

## Limits

- Maven only, one library per run.
- A version set in a parent POM or BOM outside the project can't be changed here; the agent says so.
- Edits can change files but not create or delete them.
- It only knows what your build command checks. If your integration tests don't run in `mvn test`, pass `--build` with the command that runs them.
