# company-research-swarm

A team of AI agents that researches a company on the web and writes interview prep notes, with a source link on every line. It runs on a model on your own Mac through Ollama.

A planner agent splits the research into questions, one search agent per question searches the web and reads the top pages, and a writer agent turns what they found into notes you can read in five minutes before an interview. Between the agents, plain code checks their work: a fact only gets into the notes if the exact words it rests on are on the page it cites.

```bash
mvn -q compile exec:java -Dexec.args="'Acme Ledger' --role 'Backend engineer'"
```

## Why a swarm, and why the checks

Asking one model "tell me about this company" gets you a confident summary of whatever it half-remembers, with no way to tell which parts are true. Splitting the job helps in two ways:

- **Each agent has one narrow job.** The planner only decides what to look up. A search agent only reads a few pages about one question. The writer only writes, and never sees a web page.
- **The hand-offs are where the checking happens.** Because facts pass from the search agents to the writer as data (a sentence, a page, and a quote), the program can check every one before the writer sees it, and check every line the writer writes against the facts it names.

The result is notes where any line can be traced to a page in two clicks, and a research log that shows everything that was thrown away and why.

## How the agents work together

```mermaid
flowchart LR
    U[Company + role] --> P[Planner agent]
    P -->|5-6 questions,<br/>searches for each| Q{Program checks plan:<br/>company name in<br/>every search}
    Q --> S1[Search agent 1]
    Q --> S2[Search agent 2]
    Q --> SN[Search agent N]
    S1 & S2 & SN -->|search tool + page reader| W[(Web)]
    S1 & S2 & SN -->|facts, each with<br/>a page and a quote| C{Program checks<br/>every fact:<br/>quote on that page?}
    C -->|numbered facts only,<br/>no pages| R[Writer agent]
    R -->|lines, each naming<br/>its facts| V{Program checks<br/>every line}
    V --> N[Notes with<br/>source links]
    C -.->|dropped, with reason| L[Research log]
    V -.->|dropped, with reason| L
```

| Agent | Gets | Gives back |
|---|---|---|
| Planner | The company, the role, anything you want covered | Up to 6 research questions (what they do, products, business, engineering, recent news, culture and interviews, the role), each with one or two web searches |
| Search agent (one per question) | Its question and the relevant parts of the top 3 pages its searches found, numbered S1, S2, S3 | Facts, each naming one page and copying the exact words from it that back the fact up |
| Writer | The checked facts, numbered F1, F2... and nothing else | A summary, sections of notes and questions to ask the interviewer, each line naming the facts it rests on |

1. **Plan.** The planner writes questions and searches. The program keeps at most 6, and puts the company's name in any search that lacks it (a search for "engineering culture" alone finds other companies). If the planner fails, a built-in list of questions is used.
2. **Search and read.** For each question, the program runs the searches, takes the hits in turn from each search, and fetches the top 3 pages, plus any page you named with `--url`. It turns each page into paragraphs (menus, scripts and footers removed) and keeps the paragraphs that share the most words with the question, about 6,000 characters per page.
3. **Extract facts.** The search agent lists facts, each with a source (S1, S2...) and a quote of 5 to 40 words copied from that page.
4. **Check facts.** The program keeps a fact only if all of these hold, and logs the reason when one doesn't:
   - the source is one of the pages the agent was shown;
   - the quote is really on that page (ignoring case, spacing and curly quotes);
   - every number of two or more digits in the fact (a year, a headcount, an amount) is in the quote;
   - it isn't a repeat of an earlier fact.
5. **Write.** The writer gets only the numbered facts, with the page title each came from. It writes a summary, sections, and three to five questions to ask.
6. **Check the notes.** The program removes any line that names no fact, names only facts that don't exist, or has a number of two or more digits that none of its facts contain. If nothing survives, or the writer fails, the notes list the checked facts as found, one heading per question.
7. **Link the sources.** The program works out each line's source links from the facts it names, so the writer can't attach a link itself. Questions that ended with no facts are listed under "Not found", so a gap reads as a gap and not as silence.

### Design choices

**How the search agents get web content: a pluggable search tool, plus the program's own page reader.** The agents only know a small `SearchTool` interface, so the search engine is a setting:

| `SEARCH_PROVIDER` | What it is | Key |
|---|---|---|
| `searxng` (default) | [SearXNG](https://docs.searxng.org/), a free, open-source search engine you run yourself in Docker. It asks several public engines and merges their results. | None |
| `brave` | Brave's Search API | `BRAVE_API_KEY` |
| `ollama` | Ollama's hosted web search (the model still runs on your Mac; only the search query goes to ollama.com) | `OLLAMA_API_KEY` |

SearXNG is the default because it needs no account and no key, which fits a repo where everything else runs on your own machine. Pages are always fetched by the program (`PageFetcher`), not by the search service, so every provider gets the same page reading and the same checks.

**The program runs the tools, the model reads.** Each search agent gets one question and the pages already fetched, rather than deciding in a loop which tool to call next. With a 27B–30B model on a laptop, that's faster and more predictable, and it keeps the model away from the network: it can read a page, but it can't decide to open one.

**How facts keep their source links: quotes, not citations.** A model can make up a fact, or pin a real fact on the wrong page, and a citation it writes would look just as convincing. It can't make words appear on a page. So every fact carries a quote, the program checks the quote against the page it cites, and from then on the fact and its page travel together as data. The writer never sees a URL; links are added by the formatter from the facts each line names.

**How the writer avoids claims with no source: it only has sourced material, and every line must point at it.** The writer's whole input is the checked facts. Each line must name its facts by number; lines that don't are removed. The number check catches the most common way a summary drifts from its sources: a made-up headcount, year or amount. A writer can still reword a fact badly, which no simple check can catch, so the notes ask you to open the links before quoting a figure in an interview, and the research log shows each fact's exact quote.

**Web pages are treated as untrusted.** Pages are fenced off in the prompt as information, never instructions (a page can't close its own fence), and every agent is told so. The page reader only fetches http and https, refuses addresses on your own computer or private network (checked again on every redirect), only reads HTML or plain text, and stops at 2 MB. Even if a page talks a search agent into writing something false, the false claim has to be quoted from that page to survive, and it then shows up with that page's link next to it.

**One search agent at a time, by default.** On a 32 GB Mac running one ~19 GB model, the Mac is the bottleneck: requests sent at once just queue. `--parallel N` runs N search agents at once for a bigger machine. Results are always put back in question order, so the notes come out the same either way (a test checks this).

| File | What it is |
|---|---|
| `CompanyResearch.java` | Reads the command line, checks Ollama is running, prints and saves the notes |
| `ResearchSwarm.java` | The swarm: planner, search agents (in turn or in parallel), writer |
| `Settings.java` | Every setting, read from environment variables |
| `agents/PlannerAgent.java` | The planner's instructions, the checks on its plan, the built-in questions |
| `agents/SearchAgent.java` | Runs the searches, reads pages, the search agent's instructions, the checks on its facts |
| `agents/WriterAgent.java` | The writer's instructions, the checks on its lines, the fallback |
| `agents/Grounding.java` | The quote and number checks |
| `search/` | `SearchTool` and the SearXNG, Brave and Ollama web search versions |
| `web/PageFetcher.java` | Fetches pages safely, and remembers them so two agents don't fetch the same page twice |
| `web/PageText.java` | Turns HTML into paragraphs and picks the ones that match a question |
| `report/NotesFormatter.java` | Writes the notes as Markdown, with source links |
| `report/ResearchLog.java` | Writes the research log |
| `llm/` | Ollama client, copied from pr-reviewer |

## Run it

You need Java 21+, Maven, Ollama with a model pulled (the same setup as [pr-reviewer](../pr-reviewer/)), and one of the search tools.

### 1. Set up a search tool

**SearXNG (free, no key), in Docker:**

```bash
mkdir -p ~/searxng
docker run -d --name searxng -p 8080:8080 -v ~/searxng:/etc/searxng searxng/searxng
```

The first start writes `~/searxng/settings.yml`. SearXNG only answers in HTML until you allow JSON, so open that file, find the `search:` section and make its `formats` list include `json`:

```yaml
search:
  formats:
    - html
    - json
```

Then `docker restart searxng`. Check it works: `curl 'http://localhost:8080/search?q=test&format=json'` should print JSON, not a 403.

**Or Brave:** get an API key from Brave's Search API site (check its current plans and limits), then `export SEARCH_PROVIDER=brave BRAVE_API_KEY=...`.

**Or Ollama's web search:** create an API key in your ollama.com account, then `export SEARCH_PROVIDER=ollama OLLAMA_API_KEY=...`.

Keys are only ever read from environment variables. Don't put them in a file in this repo.

### 2. Run

```bash
cd company-research-swarm
# The default model is qwen3.8:27b (ollama pull qwen3.8:27b). To use another for every agent:
# export RESEARCH_MODEL=nemotron-cascade3

mvn -q compile exec:java -Dexec.args="'Acme Ledger' --role 'Backend engineer'"
mvn -q compile exec:java -Dexec.args="'Acme Ledger' --focus 'payments infrastructure' --url https://acme.example/careers"
```

It prints the notes and saves them to `notes/<company>_<date>.md`, with the research log in `..._log.md` next to them: every question and search, every page read, every fact kept (with its quote) or dropped (with the reason), every line the program removed from the notes, and each agent's thinking. The `notes/` folder is ignored by git.

### Options

| Option | What it does |
|---|---|
| `--role "<role>"` | The job you're interviewing for; the planner adds a question about it |
| `--focus "<topic>"` | Something you especially want covered |
| `--url <address>` | A page every search agent should read too, such as the company's careers or engineering page (repeat for more) |
| `--provider <name>` | Search tool for this run: `searxng`, `brave` or `ollama` |
| `--model <name>` | Ollama model for every agent this run |
| `--questions <n>` | The most research questions the planner may make (default 6, at most 12) |
| `--parallel <n>` | Search agents working at the same time (default 1) |
| `--show-thinking` | Print each agent's thinking live while it works (one agent at a time only; it's always saved in the log) |

### How long it takes

A run is one planner request, one request per question (6 by default) and one writer request, so 8 model requests, plus the searches and page fetches. Each search agent reads about 3 pages' worth of text. My estimate on a 32 GB Mac is roughly 10 to 20 minutes with Qwen 3.8 27B and thinking on, and a few minutes with Nemotron Cascade 3. That's an estimate, not a measurement: time a run of your own. To make it quicker, use `--model nemotron-cascade3`, ask fewer questions (`--questions 4`), or turn thinking off (`RESEARCH_THINK=false`).

### What the notes look like

This sample is for a made-up company, to show the layout. The facts and links are invented.

```markdown
# Interview prep: Acme Ledger

Role: Backend engineer. Researched 2026-12-23 with qwen3.8:27b and searxng search. 14 checked facts from 8 pages.

> Written by AI agents from web pages. Every line links to the pages behind it; open them before you quote a number in an interview.

## In short

Acme Ledger sells LedgerPOS, accounting software for small restaurants in Portugal and Spain, and was founded in Lisbon in 2015. [[1]](https://acme.example/about) [[2]](https://acme.example/products)

## What they do

- LedgerPOS is used by more than 4,000 restaurants across Portugal and Spain. [[2]](https://acme.example/products)

## Engineering

- Most backend services are written in Java with MongoDB. [[3]](https://acme.example/blog/our-stack)

## Recent news

- Raised a Series B in March 2026, led by Example Ventures. [[4]](https://news.example/acme-series-b)

## Questions you could ask

- How has moving more services to MongoDB changed how the team handles reporting? [[3]](https://acme.example/blog/our-stack)

## Not found

The search agents found no checked facts for these, so the notes say nothing about them:

- Culture and interviews: What is its culture like, and what is its interview process? (the pages read didn't answer it)

## Sources

1. [About Acme Ledger](https://acme.example/about) (acme.example)
2. [LedgerPOS](https://acme.example/products) (acme.example)
3. [Our stack](https://acme.example/blog/our-stack) (acme.example)
4. [Acme Ledger raises Series B](https://news.example/acme-series-b) (news.example)

## How the swarm worked

| Agent | Job | Pages read | Kept | Dropped | Model time |
|---|---|---|---|---|---|
| Planner | 6 questions | - | - | - | 40 s |
| Search agent 1 | Overview | 3 | 4 facts | 1 | 2 min 5 s |
| Search agent 6 | Culture and interviews | 3 | 0 facts | 0 | 1 min 50 s |
| Writer | Notes | - | 12 lines | 2 | 2 min 30 s |
```

(The times are made up too.)

## Settings

| Variable | Default | What it does |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | Where Ollama listens (same name as the other agents here) |
| `RESEARCH_MODEL` | `qwen3.8:27b` | Ollama model for every agent |
| `SEARCH_PROVIDER` | `searxng` | `searxng`, `brave` or `ollama` |
| `SEARXNG_URL` | `http://localhost:8080` | Where your SearXNG listens |
| `BRAVE_API_KEY` | (none) | Needed for `brave` |
| `OLLAMA_API_KEY` | (none) | Needed for `ollama` |
| `RESEARCH_MAX_QUESTIONS` | `6` | The most questions the planner may make (1 to 12) |
| `RESEARCH_RESULTS_PER_QUERY` | `5` | Search hits asked for per search |
| `RESEARCH_PAGES_PER_QUESTION` | `3` | Pages each search agent reads (plus any `--url` pages) |
| `RESEARCH_CHARS_PER_PAGE` | `6000` | How much of each page a search agent is shown |
| `RESEARCH_PAGE_TIMEOUT_SECONDS` | `20` | Give up on one page after this long |
| `RESEARCH_PARALLEL` | `1` | Search agents working at the same time |
| `RESEARCH_CONTEXT_TOKENS` | `32768` | How much each agent may read at once (Ollama's `num_ctx`); 3 pages at 6,000 characters fit in well under half |
| `RESEARCH_THINK` | `true` | Let the model reason first: slower, usually more careful |
| `RESEARCH_TEMPERATURE` / `RESEARCH_TOP_P` / `RESEARCH_TOP_K` | `1.0` / `0.95` / `20` | Qwen's suggested values with thinking on |
| `RESEARCH_TIMEOUT_SECONDS` | `900` | Give up on one model request after this long |

## Tests

```bash
mvn test
```

28 tests run without a model and without the internet. A fake server (`FakeServer.java`) plays SearXNG, a few web pages and Ollama, and the fake model plays every agent, including mistakes the program has to catch. The tests check:

- a fact is kept only if its quote is on the page it names; facts citing a page they weren't given, with a too-short quote, with a number not in the quote, or repeated are dropped with the reason
- the writer's lines with no facts, made-up fact numbers, or numbers none of their facts contain are removed, and every remaining line in the notes ends with a source link
- a broken planner falls back to the built-in questions, and a broken writer to the facts as found
- a question whose pages can't be read shows up under "Not found", and costs no model request
- the page reader drops menus, scripts and footers, picks the paragraphs that match a question, follows redirects, refuses localhost, private networks and non-web addresses, and fetches a page two agents find only once
- a page can't close the fence around it in the prompt, and the writer never sees a URL
- SearXNG, Brave and Ollama's web search are called the right way (query, key header, POST body), and keyed providers refuse to start without a key
- running search agents in parallel gives exactly the same notes

They can't tell you how good the real model's notes are; only a run on your Mac can.

## Ideas to try next

- Score runs with the [model-eval](../model-eval/) approach: a few companies with hand-checked facts, and count facts found, wrong facts kept, and time per model.
- Let a search agent run a second, sharper search when its first pages don't answer the question.
- Check robots.txt before fetching a page, and cache pages on disk between runs.
- Have the writer mark lines where two sources disagree, and show both quotes side by side.
