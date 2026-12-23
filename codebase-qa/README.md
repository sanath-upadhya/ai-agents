# codebase-qa

A Java agent that answers questions about a codebase, like "where is login handled?", with file and line references it has checked. It runs entirely on your own Mac: the code is indexed with a local embedding model and the questions are answered by a local model, both through Ollama. Nothing is sent to a cloud model, and the agent only reads the folder you point it at.

```
$ mvn -q compile exec:java -Dexec.args="ask ../pr-reviewer 'Where does it decide to split a big PR into pieces?'"
Indexing /Users/me/ai-agents/pr-reviewer with nomic-embed-text...
  28 files, 52 pieces (no changes)
Asking qwen3.8:27b...
  searched: 6 pieces to start from
  step 1: find_text("maxLinesWhole")
  step 2: read_file(src/main/java/reviewer/diff/DiffChunker.java:45-130)

DiffChunker.plan decides. A PR that changes at most maxLinesWhole lines (1,000 by default) is
reviewed in one piece; a bigger one is packed into pieces of about maxLinesPerChunk lines.

- `src/main/java/reviewer/diff/DiffChunker.java:60-61`: the one-piece-or-split check
- `src/main/java/reviewer/diff/DiffChunker.java:99-128`: splits one huge file between its hunks
- `src/main/java/reviewer/review/PrReviewer.java:44`: where the reviewer asks for the plan

Sources (checked: the files and lines exist)
- src/main/java/reviewer/diff/DiffChunker.java:60-61  DiffChunker.plan
  https://github.com/sanath-upadhya/ai-agents/blob/<commit>/pr-reviewer/src/main/java/reviewer/diff/DiffChunker.java#L60-L61
- ...
```

That transcript shows the format; I wrote the answer by hand from the real code, so a model's wording will differ. The progress lines, the checking and the Sources list are what the program prints.

## How it works

```mermaid
flowchart LR
    subgraph Index["1. Index (once, then only changed files)"]
        A[Folder on disk] --> B[FileScanner<br/>skips build output, binaries,<br/>lock files, secrets]
        B --> C[Chunker<br/>cuts at methods, classes,<br/>headings]
        C --> D[Embedding model<br/>nomic-embed-text]
        D --> E[(indexes/<br/>chunks.json + vectors.f32)]
    end
    subgraph Ask["2. Ask"]
        Q[Question] --> S[HybridSearch<br/>keywords + meaning]
        E --> S
        S --> M[Answering model<br/>qwen3.8:27b]
        M -- tool call --> T[search_code / find_text /<br/>read_file / list_files]
        T -- result --> M
        M -- answer --> V[Citations<br/>check every file:line]
        V --> R[Answer + Sources<br/>with GitHub links]
    end
```

### 1. Indexing: turning a repo into something searchable

- **Which files.** `FileScanner` walks the folder and leaves out build output and tool folders (`.git`, `target`, `node_modules`, ...), binaries, lock files, minified files, files over 512 KB, simple `.gitignore` patterns, and anything that usually holds secrets (`.env`, private keys, keystores). Symbolic links are not followed, so it can't wander outside the folder.
- **Pieces that make sense on their own.** `Chunker` cuts each file where a person would: for Java, Kotlin, TypeScript, Go, C# and other brace languages it tracks how deep each line sits inside braces (ignoring braces in strings and comments) and cuts where a class-level declaration starts, keeping a method's comment and annotations with it. Python is cut at `def` and `class`, Markdown at headings. Small neighbours (fields, imports) are joined up to about 60 lines, and anything over 120 lines is split into overlapping windows. Each piece records its file, its line range, and the class or method it's about, such as `DiffChunker.plan`.
- **Vectors.** Each piece, with its path and symbol name in front, goes to a local embedding model (default `nomic-embed-text`) through Ollama's `/api/embed`. The model turns it into a list of 768 numbers that captures what the code is about, so pieces with similar meaning get similar vectors.
- **On disk, outside your repo.** The pieces go in `indexes/<folder>-<hash>/chunks.json` and the vectors in a raw float file next to it. For a laptop-sized repo, a flat file searched by brute force is faster to load than any database, and there's nothing to install.
- **Only what changed.** Each run hashes every file (SHA-256). Unchanged files keep their pieces and vectors; only new and changed files are embedded again. The first run on a repo takes a while, and later runs take seconds.

### 2. Retrieval: finding the right code

`HybridSearch` runs two searches and combines them:

| Search | Good at | Example |
|---|---|---|
| Keywords (BM25) | Exact names | "where is `retryPolicy` set?" |
| Meaning (vectors) | Questions that share no words with the code | "how do we stop someone logging in twice?" |

The keyword search understands how code is written: `handleLoginRequest` is also indexed as "handle", "login" and "request", and the file path and symbol name count extra, so "GitHub client" finds `github/GitHubClient.java`. The two ranked lists are merged with reciprocal rank fusion (each piece scores 1/(60 + its rank) in each list), which needs no tuning and lifts pieces that both searches like.

### 3. The agent loop: letting the model look around

The program runs the first search itself and gives the model the top 6 pieces, with line numbers, before it does anything. From there the model decides what to read next, using four read-only tools:

| Tool | What it does |
|---|---|
| `search_code` | Hybrid search with the model's own words |
| `find_text` | Every line containing an exact text, like grep |
| `read_file` | Up to 200 lines of one file, numbered |
| `list_files` | File paths, optionally matching a glob like `**/*Controller.java` |

The tools can only open files that are in the index, so the model can't read secrets, build output or anything outside the folder, and each result is capped in size. After at most 6 tool calls the model is told to answer with what it has.

This is a different shape from [pr-reviewer](../pr-reviewer/), which is a fixed pipeline because the program already knows everything the model needs. Here it doesn't: the first search rarely holds the whole answer, and following a call into another file is exactly what a person does with this kind of question.

### 4. Checking the answer

A local model can misremember a path or a line number. Before the answer is printed, `Citations` looks up every `path:line` reference: the file must be indexed and the lines must exist. A path the model shortened (`DiffChunker.java:61`) is matched to the one indexed file that ends with it. Good references are rewritten with the full path and listed under Sources, with a GitHub permalink when the folder is a GitHub clone (read from `.git/config` and `.git/HEAD`, pinned to the current commit). Bad ones are marked "(not found)" in the answer and listed under "Couldn't verify", so you know what to check by hand.

## Design choices

- **Local models only, through Ollama**, like pr-reviewer: private code never leaves the Mac.
- **Hybrid search instead of vectors alone.** Embedding models are weak on exact identifiers, and code questions are full of them. Keywords cover that, and vectors cover the questions that don't name anything.
- **Code-aware chunks instead of fixed windows.** A hit that is "the `plan` method" is easier for the model to use, and to cite, than "lines 40 to 100".
- **The program seeds the first search.** Even a model that is weak at calling tools starts with the right code in front of it. If the model can't call tools at all, the agent says so and answers from that first search.
- **Checked references.** The agent's output is only useful if you can trust where it points, so every reference is verified before you see it.
- **Chat remembers answers, not tool results.** In `chat` mode the last 4 questions and answers are kept, so follow-ups like "and where is that tested?" work, without filling the model's context with old file contents.

## Models to download

```bash
ollama pull nomic-embed-text    # the embedding model, about 270 MB
ollama pull qwen3.8:27b         # the answering model (already there if you set up pr-reviewer)
```

Any Ollama chat model that supports tool calling works as the answering model (`--model` or `QA_MODEL`). Nemotron Cascade 3 is a faster alternative, as for pr-reviewer. Any Ollama embedding model works too (`QA_EMBED_MODEL`); changing it re-indexes, because vectors from two models can't be compared. With `QA_EMBED_MODEL=none` the agent uses keyword search only and needs no embedding model.

## Run it

You need Java 21+, Maven, and Ollama running with the two models above.

```bash
cd codebase-qa

# Build or update the index (ask and chat do this for you too)
mvn -q compile exec:java -Dexec.args="index ~/code/churn-of-ages"

# One question
mvn -q compile exec:java -Dexec.args="ask ~/code/churn-of-ages 'Where is the asura wave timer handled?'"

# Several questions in a row, with follow-ups
mvn -q compile exec:java -Dexec.args="chat ~/code/churn-of-ages"

# See what retrieval finds, without the answering model
mvn -q compile exec:java -Dexec.args="search ~/code/churn-of-ages 'wave timer' --top 5"
```

Progress goes to stderr and the answer to stdout, so `... ask ... > answer.md` saves just the answer. Add `--model nemotron-cascade3` to use another answering model for one run, and `--rebuild` to index from scratch.

The `search` command is handy for seeing what the model starts from. This is real output (only the folder path changed), keyword-only, on this repo's pr-reviewer folder:

```
$ QA_EMBED_MODEL=none mvn -q compile exec:java -Dexec.args="search ../pr-reviewer 'how is the model thinking streamed' --top 5"
Indexing /Users/me/ai-agents/pr-reviewer (keywords only)...
  28 files, 52 pieces (no changes)
src/main/java/reviewer/llm/OllamaClient.java:104-162  OllamaClient.streamed  [keywords]
src/main/java/reviewer/llm/OllamaClient.java:53-103  OllamaClient.OllamaClient  [keywords]
src/main/java/reviewer/llm/ModelReply.java:1-15  ModelReply  [keywords]
README.md:1-60  pr-reviewer  [keywords]
src/main/java/reviewer/PrReviewerAgent.java:76-117  PrReviewerAgent.run  [keywords]
```

### Questions to try

- "Where is X handled?" / "Where is X configured?"
- "What happens when a user does Y?" (the model follows the calls across files)
- "Which tests cover Z?"
- "Where do we call the GitHub API, and with what token?"
- "What would I need to change to add a new setting?"

## Settings

| Variable | Default | What it does |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens |
| `QA_MODEL` | `qwen3.8:27b` | Answering model (`--model` overrides it for one run) |
| `QA_EMBED_MODEL` | `nomic-embed-text` | Embedding model, or `none` for keyword search only |
| `QA_CONTEXT_TOKENS` | `32768` | How much the answering model may read at once (Ollama's `num_ctx`) |
| `QA_THINK` | `false` | Let the model reason before each step: better on hard questions, much slower |
| `QA_TEMPERATURE` / `QA_TOP_P` / `QA_TOP_K` | `0.7` / `0.8` / `20` | Sampling; starting points, not measured values |
| `QA_MAX_STEPS` | `6` | Most tool calls before the model must answer |
| `QA_SEED_RESULTS` | `6` | Search results the model gets up front |
| `QA_INDEX_DIR` | `indexes` | Where indexes are kept |
| `QA_MAX_FILE_KB` | `512` | Bigger files are left out |
| `QA_EMBED_BATCH` | `16` | Pieces per embedding request |
| `QA_TIMEOUT_SECONDS` | `600` | How long to wait for one model reply |

## Tests

```bash
mvn test
```

35 tests, and none needs a model or the internet: a small fake Ollama server (the same idea as pr-reviewer's tests) answers embedding requests with word-count vectors and plays a scripted model that calls tools. They cover chunking (Java, Python, Markdown, long methods), what the scanner leaves out (secrets, binaries, `.gitignore`, links out of the folder), re-embedding only changed files, keyword and meaning search, every tool including refusing paths outside the index, reference checking, GitHub links from a subfolder, a full question with two tool calls, a model that can't call tools, a model that never stops calling tools, and clear errors when Ollama or the embedding model is missing. The tests also check that the agent never writes into the folder it reads.

## Files

| File | What it is |
|---|---|
| `CodebaseQaAgent.java` | Reads the command line and runs everything |
| `Settings.java` | Every setting, read from environment variables |
| `index/FileScanner.java` | Decides which files to index |
| `index/Chunker.java` | Cuts files into pieces at methods, classes and headings |
| `index/Indexer.java` | Builds the index, re-embedding only changed files |
| `index/IndexStore.java` | Saves and loads the index |
| `search/Tokens.java`, `search/Bm25.java` | Keyword search that understands code names |
| `search/HybridSearch.java` | Keywords + meaning, merged |
| `llm/OllamaClient.java` | Embeddings and chat with tools, through Ollama |
| `agent/QaAgent.java` | The agent loop |
| `agent/CodeTools.java` | The four read-only tools |
| `agent/Prompt.java` | The model's instructions |
| `agent/Citations.java` | Checks every file:line in the answer |
| `agent/RepoLinks.java` | GitHub permalinks from `.git` |

## Limits

- The chunker is a heuristic, not a parser: on unusual code it cuts less neatly, but it never fails.
- `.gitignore` support covers simple patterns only, and exception lines (`!keep.log`) are skipped, so a few files git keeps may be left out.
- GitHub links point at your current commit. With changes you haven't committed, the line numbers match your files on disk, which may differ from that commit.
- A reference that passes the check exists; it isn't proof the model described it correctly. The links make that quick to see.
