# test-writer

An AI agent that writes JUnit 5 tests for a Java class, runs them with Maven, reads the failures and fixes its tests until they pass. It runs on a model on your own Mac through Ollama, like the other agents in this repo.

What makes it an agent rather than a prompt: it works in a loop and acts on feedback. It decides what to read, writes a test file, runs it, looks at what failed and at which lines no test reached, and tries again. The program around it keeps it honest: it can only write the test file, it can't weaken tests to get a green build, and it has a fixed number of test runs.

When a test fails because the class itself is wrong (it contradicts its own Javadoc), the agent is meant to say so instead of bending the test to match the bug. Those tests are set aside and listed at the top of the report for you to check.

## How it works

```mermaid
flowchart TD
    S[Your Maven project] -->|copied| C[Sandbox copy]
    C --> M{Model picks a tool}
    M -->|read_file / list_files| R[Read source<br/>only src/ and pom.xml]
    M -->|write_test_file| G{Guard checks<br/>the whole file}
    G -->|refused: reasons| M
    G -->|saved| F[FooGeneratedTest.java]
    M -->|run_tests| T[mvn test + JaCoCo<br/>in the copy]
    T -->|failures, compile errors,<br/>lines never run| M
    M -->|report_bug| B[Test set aside<br/>@Disabled with reason]
    M -->|finish| D{Latest version<br/>passed?}
    D -->|no: keep going| M
    D -->|yes| OUT[Report + test file<br/>--apply copies it back]
    R --> M
    F --> M
    B --> M
```

1. **Copy the project.** Your project folder is copied to `runs/<Class>_<time>/project`. The agent works only in the copy. Your project is never touched, unless you pass `--apply` at the end.
2. **First message.** The model gets the class under test, the list of other source files, what libraries the tests can use (JUnit 5, plus Mockito if your pom has it), and its limits.
3. **The loop.** Each reply from the model is either text or one or more tool calls. The program runs each tool and sends the result back, and round it goes:

| Tool | What the model can do with it | What the program enforces |
|---|---|---|
| `read_file`, `list_files` | Look at the classes the class under test uses | Only files under `src/` and `pom.xml`, inside the copy. `../` and `target/` are refused. |
| `write_test_file` | Save the whole test file | Exactly one file, `src/test/java/<package>/<Class>GeneratedTest.java`. Every version goes through the guard first (below). |
| `run_tests` | Compile and run that test class | At most 6 runs by default. Running an unchanged file again is refused and doesn't use up a run. |
| `report_bug` | Say "the class is wrong here, not my test" | Only for a test that failed in the latest run, at most 2 by default. The program adds `@Disabled("Suspected bug in Foo: <reason>")` to that test. |
| `finish` | Say it's done | Refused unless the latest version of the file was run and passed. |

4. **Each test run** is `mvn test -Dtest=FooGeneratedTest` with JaCoCo added on the command line, so your pom doesn't need it. The agent gets back each failure with its message and the useful part of the stack trace (its own frames, not JUnit's), compile errors with file and line, and the coverage of the class under test, including the source text of every line no test ran. That last part is what lets it add tests for the branches it missed.
5. **The report.** `runs/<Class>_<time>/` gets `report.md` (outcome, coverage, suspected bugs, tests it deleted along the way, each run), `transcript.md` (every step, with the model's thinking), and the final test file. With `--apply`, a passing test file is copied into your project, and only if no file of that name is there yet.

### The guard: no weakening tests to make them pass

Under pressure to get a green build, models take shortcuts. Every version of the file is checked before it's saved, and a version that breaks a rule is refused with the reasons, so the model has to write it again:

- **No skipping:** no `@Disabled`, `@Ignore`, `@EnabledIf...`, or assumptions (`assumeTrue`), which turn a failure into a skip.
- **No hiding failures:** no `catch (AssertionError ...)`, `catch (Throwable ...)` or `catch (Error ...)`.
- **Every test checks something:** each test method needs an assertion, and `assertTrue(true)` or `assertEquals(x, x)` doesn't count.
- **Test the real class:** no mocking or spying the class under test, no reflection into its private parts.
- **Nothing risky:** no starting programs, network, writing or deleting files, `System.exit` or `Thread.sleep`.
- **The right file:** the right package and class name, and at least 3 tests.

Comments and string literals are blanked out before the checks, so a comment that says "don't use @Disabled" doesn't trip them.

Three more things keep it honest beyond the guard:

- **The class under test can't change.** No tool writes anything but the test file. At the end the program compares a fingerprint of every file outside `src/test` with the one it took at the start, and the report warns if anything changed.
- **Deleted tests are listed.** Dropping a wrong test is fine, but dropping a correct test that keeps failing is the same as weakening. Every test that was in an earlier version but not the final one is listed in the report.
- **Bug reports are capped and visible.** Setting a failing test aside is only allowed for a test that just failed, at most twice per run. Each one stays in the file, disabled with the model's reason, and is at the top of the report under "Check these by hand".

These are simple text checks. They catch the usual shortcuts, not someone trying hard to get around them.

### Design choices

**A real tool-calling loop.** [pr-review-swarm](../pr-review-swarm/) is a fixed pipeline because a review needs nothing the program can't fetch up front. Writing tests is different. The model needs to see what failed, decide whether its test or the class is wrong, and decide what to read next. So here the model drives, through Ollama's tool calling, and the program decides what each tool is allowed to do.

**The program checks, the model decides.** The model can ask for anything. The limits live in code: which paths are readable, which single file is writable, how many runs, when `finish` is accepted. A prompt can be ignored, but these can't.

**A sandbox copy, not your folder.** Maven writes into `target/`, the tests are model-written code, and a half-finished test file shouldn't break your build. Working in a copy keeps your project clean whatever happens. The copy is not a security sandbox: the tests run as you, on your Mac. The guard refuses the obvious risky calls. A container would be the stronger option if you point this at code you don't trust.

**Its own file name.** The test is always `<Class>GeneratedTest`, so it never overwrites a test you wrote. If you already have `<Class>Test`, the agent is told about it and may read it.

**Coverage as feedback, not as a target.** The model sees the lines it missed, with their source, and is asked to cover *important* untested behaviour if it has runs left. It isn't told to hit a percentage, which tends to produce tests that run code without checking it. The guard's "every test has an assertion" rule is there to back that up.

**Keeping the conversation small.** Every version and every run stays in the conversation, which grows each round. While it fits in half the model's context, it's sent unchanged, so Ollama can reuse what it has already read. Past that, older copies of the test file and older run results are cut to one line. Only the latest version and run matter for the next step.

**The same model settings as the other agents.** It reads `REVIEW_MODEL`, `REVIEW_THINK`, `REVIEW_CONTEXT_TOKENS` and the rest, so one set of exports works for every agent here. `TEST_WRITER_MODEL` overrides the model for this agent only.

| File | What it is |
|---|---|
| `TestWriter.java` | The command line: checks the project, makes the copy, runs the agent, writes the report |
| `Settings.java` | Every setting, read from environment variables |
| `agent/TestWriterAgent.java` | The loop: ask the model, run its tool calls, send back the results, stop at a limit |
| `agent/Toolbox.java` | The six tools and the rules on each |
| `agent/TestFileGuard.java` | The checks on every version of the test file, and the `@Disabled` marker for suspected bugs |
| `agent/Prompts.java` | The agent's instructions and its first message |
| `agent/RunFormatter.java` | Turns a test run into what the model reads |
| `agent/Conversation.java` | Shortens old messages when the conversation gets long |
| `llm/OllamaClient.java` | Ollama's `/api/chat` with tools |
| `run/MavenTestRunner.java` | Runs Maven with JaCoCo, and reads Surefire's and JaCoCo's XML reports |
| `project/Sandbox.java` | The copy of your project, what may be read, and the fingerprint check |
| `report/ReportWriter.java` | `report.md` |

## Run it

You need Java 21+, Maven, and Ollama with a model that can call tools. The default, Qwen 3.8 27B, can, as can Nemotron Cascade 3. The project you point it at must be a Maven project (or one module of one) that uses JUnit 5.

```bash
cd test-writer
ollama pull qwen3.8:27b          # if you haven't already

# Try it on the sample project in this folder:
mvn -q compile exec:java -Dexec.args="sample-project com.example.shop.PriceCalculator"

# On one of your own classes, copying the passing test into your project at the end:
mvn -q compile exec:java -Dexec.args="/path/to/your-service com.yourcompany.orders.OrderValidator --apply"
```

The class can also be given as a path: `src/main/java/com/example/shop/PriceCalculator.java`.

### Options

| Option | What it does |
|---|---|
| `--apply` | Copy the finished test into your project, if it passed and no file of that name exists |
| `--model NAME` | Use this Ollama model, for example `nemotron-cascade3` (faster) |
| `--max-runs N` | Let the agent run the tests at most N times (default 6) |
| `--no-coverage` | Skip JaCoCo. Use this if your build already configures JaCoCo or surefire's `argLine` in a way that clashes. |
| `--show-thinking` | Print the model's thinking after each step (it's always saved to `transcript.md`) |

### The sample project

`sample-project/` is a tiny shop: `PriceCalculator` works out subtotals, coupon discounts, shipping and order totals, with `LineItem`, `Coupon` and `Region` beside it. It has no tests.

It has **one bug on purpose**. The Javadoc says domestic orders "at or above" $50.00 ship free, but the code uses `>` instead of `>=`, so an order of exactly $50.00 pays shipping. A good run finds it: a boundary test at 50.00 fails, and the agent should report it with `report_bug` rather than change the test to expect the wrong fee.

### A sample run

This is what a run looks like, from the end-to-end test. The model's replies are scripted there: a fake Ollama plays the model, so the tests and the reasoning are canned. Maven, the test results and the coverage are real. A run with Qwen writes its own tests, and each step takes the model a while.

```text
Writing tests for com.example.shop.PriceCalculator with qwen3.8:27b (up to 6 test runs).
Working in a copy of your project: runs/PriceCalculator_20261223-050305/project
  Turn 1: read src/main/java/com/example/shop/LineItem.java → 32 lines
  Turn 2: wrote the test file → Saved version 1 with 9 tests: subtotalOfEmptyOrderIsZero, subtotalAddsEveryLine, ...
  Turn 3: ran the tests → Run 1 of 6: 2 of 9 tests failed: freeShippingAtThreshold, couponTakesItsPercentOff.
  Turn 4: reported a suspected bug in freeShippingAtThreshold → Set aside freeShippingAtThreshold as a suspected bug in PriceCalculator. ...
  Turn 4: wrote the test file → Saved version 3 with 13 tests: subtotalOfEmptyOrderIsZero, ...
  Turn 5: ran the tests → Run 2 of 6: all 12 tests passed (1 set aside as suspected bugs).
  Turn 6: finish → Finished. Thank you.
```

After run 1, the model was sent Maven's real failures and coverage, exactly as below:

```text
Run 1 of 6: 2 of 9 tests failed: freeShippingAtThreshold, couponTakesItsPercentOff.

FAILED freeShippingAtThreshold
  expected: <0.00> but was: <5.99>
  at com.example.shop.PriceCalculatorGeneratedTest.freeShippingAtThreshold(PriceCalculatorGeneratedTest.java:54)

FAILED couponTakesItsPercentOff
  expected: <70.00> but was: <72.00>
  at com.example.shop.PriceCalculatorGeneratedTest.couponTakesItsPercentOff(PriceCalculatorGeneratedTest.java:38)

Coverage of PriceCalculator: lines 95% (20/21), branches 92% (11/12).
Lines no test ran:
  62: return cents(BigDecimal.ZERO);
Lines where only some branches ran:
  61: if (region == Region.DOMESTIC && subtotal.compareTo(FREE_SHIPPING_THRESHOLD) > 0) {

Next: for each failure, fix the test if it expected the wrong thing. If the class contradicts its own documentation, call report_bug instead of changing the test to match the bug. Then write the whole file and run again.
```

The coverage points at the bug too: no test ever reached the free-shipping line (62), because the one test that should have, at exactly $50.00, didn't get past the `>` on line 61.

One failure is the model's own arithmetic mistake (10% off $80.00 is $72.00), so it fixes the test. The other is the sample's bug, so it reports it. The report it ends with:

```markdown
## Tests for PriceCalculator

**Result: passing, all 12 tests passed (1 set aside as suspected bugs)**

Coverage of PriceCalculator: lines 100% (21/21), branches 100% (12/12).

### Check these by hand: suspected bugs in PriceCalculator

- **freeShippingAtThreshold**: The Javadoc says domestic orders at or above FREE_SHIPPING_THRESHOLD (50.00)
  ship free, but 50.00 was charged 5.99. The check looks like > where it should be >=.

### How it went

| Run | Result | Maven time |
|---|---|---|
| 1 | 2 of 9 tests failed: freeShippingAtThreshold, couponTakesItsPercentOff | 4 s |
| 2 | all 12 tests passed (1 set aside as suspected bugs) | 4 s |
```

### How long it takes

Most of the time is the model. A typical run is 5 to 10 model replies, and with thinking on, a 27B model can take from under a minute to a few minutes per reply on a 32 GB Mac. Each Maven run adds a few seconds to half a minute, depending on the project. So expect roughly 5 to 20 minutes per class. That's an estimate, not a measurement: time a run on the sample project to see. To go faster, use `--model nemotron-cascade3` or `REVIEW_THINK=false`.

## Settings

| Variable | Default | What it does |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `TEST_WRITER_MODEL` | `REVIEW_MODEL`, else `qwen3.8:27b` | Ollama model for this agent. It must support tool calling. |
| `REVIEW_CONTEXT_TOKENS` | `32768` | How much the model may read at once (Ollama's `num_ctx`). Raise it for big classes. |
| `REVIEW_THINK` | `true` | Let the model reason before each step: slower, usually better |
| `REVIEW_TEMPERATURE` / `REVIEW_TOP_P` / `REVIEW_TOP_K` | `1.0` / `0.95` / `20` | Qwen's suggested values with thinking on |
| `REVIEW_TIMEOUT_SECONDS` | `900` | Give up on one model reply after this long |
| `TEST_WRITER_MAX_RUNS` | `6` | The most test runs per class |
| `TEST_WRITER_MAX_TURNS` | `30` | The most model replies per class, tool calls included |
| `TEST_WRITER_MAX_BUG_REPORTS` | `2` | The most tests the agent may set aside as suspected bugs |
| `TEST_WRITER_MIN_TESTS` | `3` | A test file needs at least this many tests |
| `TEST_WRITER_MVN` | `mvn` | How to start Maven (a full path, or `mvn.cmd` on Windows) |
| `TEST_WRITER_RUN_TIMEOUT_SECONDS` | `300` | Stop a Maven run that takes longer than this (a test stuck in a loop) |
| `TEST_WRITER_COVERAGE` | `true` | Measure coverage with JaCoCo on each run |

## Tests

```bash
mvn test
```

30 tests, no model needed. Two of them run real Maven on a copy of the sample project, so they need Maven and, the first time, internet to download JUnit and JaCoCo. They're skipped if `mvn` isn't on your PATH.

- **The whole program** (`EndToEndTest`): a fake Ollama answers in Ollama's real tool-calling format, and real Maven compiles and runs what it writes. It checks that the model is sent Maven's real failure messages and coverage, that the bug report ends up as `@Disabled` in the file and in the report, that `--apply` copies the test in, and that the class under test is unchanged.
- **The loop** (`TestWriterAgentTest`, with a scripted model and a pretend test runner): fixing a failure, `finish` refused until the latest version passed, refused versions not saved, bug reports only for failing tests and capped, stopping when runs are used up, re-running an unchanged file not costing a run, reads staying inside `src/`, a file pasted as text taken as a tool call, a model error, and shortening long conversations.
- **The guard** (`TestFileGuardTest`): each rule above, and that comments and strings don't trip it.
- **Reading results** (`ReportParsingTest`, `MavenTestRunnerTest`): real Surefire and JaCoCo reports, compile errors from Maven's output, and a real compile error from Maven.
- **Ollama** (`OllamaClientTest`): tools and tool results sent in the right shape, tool calls read back (arguments as an object or as a string), and clear errors for a missing model or one that can't call tools.

They can't tell you how good the model's tests are. Only a run on your Mac can, so try the sample project first.

## Limits

- Maven and JUnit 5 only. No Gradle, no JUnit 4. For a multi-module project, point it at the module folder; that module's dependencies on its siblings need to be installed (`mvn install`) first.
- One class per run.
- Tests that need files, a database or the network are refused by the guard. It's built for plain logic classes: validators, calculators, mappers, services with their collaborators passed in.

## Ideas to try next

- Run it on a whole package, one class after another, and add the passing tests in one PR.
- Mutation testing (PIT) as a second check: change the class slightly and see whether the tests notice. That catches tests that run code without really checking it, better than coverage does.
- Let it use Testcontainers for MongoDB-backed classes, with the guard allowing that one kind of network access.
- Score it with [model-eval](../model-eval/)-style runs: does Qwen or Nemotron find the sample's bug more often?
