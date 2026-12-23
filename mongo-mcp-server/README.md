# mongo-mcp-server

An MCP server, written in Java, that gives any AI app safe, **read-only** tools for a MongoDB database. Connect it to Claude Desktop or Claude Code and you can ask questions like "who won the most Hold'em games last week?" in plain English. The AI picks the right tool, the server runs the query, and nothing in the database can be changed.

## What MCP is, in plain words

MCP (Model Context Protocol) is an open standard for plugging tools into AI apps, a bit like USB for AI. Without it, every agent needs its own code to reach a database, GitHub or your logs. With it, you write a small server that says "here are my tools and what each one takes", and any MCP-aware app (Claude Desktop, Claude Code, Cursor, or your own agents) can discover and call them.

This server is one of those plugs, for MongoDB.

```mermaid
flowchart LR
    U[You] -->|"How many games did Asha win?"| A["AI app<br/>(Claude Desktop, Claude Code,<br/>your own agent)"]
    A <-->|"MCP over stdin/stdout<br/>(list tools, call tool)"| S["mongo-mcp-server<br/>(this project)"]
    S -->|"checks: QueryGuard<br/>limits: size + time"| G{{guard rails}}
    G -->|"read-only driver calls"| M[(MongoDB)]
```

1. The AI app starts the server as a child process and asks it what tools it has.
2. When you ask a question, the model decides which tool to call and with what arguments.
3. The server checks the request against its guard rails, runs a read-only query with a time limit, and sends back a small JSON answer.
4. The model reads the answer and replies to you in plain English.

## The tools

| Tool | What it does | Example question it helps with |
|---|---|---|
| `list_databases` | Lists the databases the server may read | "What data do you have?" |
| `list_collections` | Lists the collections in a database | "What's in the holdem database?" |
| `describe_collection` | Approximate count, indexes, and every field path with its types and how often it appears, from a random sample | "What does a game document look like?" |
| `find_documents` | Finds documents with a filter, projection, sort, limit and skip | "Show the 5 biggest pots" |
| `count_documents` | Counts documents that match a filter | "How many games were high stakes?" |
| `count_by_field` | Groups by one field and counts each value, most common first | "Who has won the most games?" |
| `aggregate` | Runs a read-only aggregation pipeline from an allowed list of stages | "What's the average pot per player?" |

`describe_collection` matters more than it looks. MongoDB has no fixed schema, so the model uses it to learn the real field names before writing a filter, instead of guessing.

## Guard rails

The server is built so a confused model, or a prompt hidden in your data, can't change or overload your database.

- **Read-only by construction.** The only class that touches MongoDB (`ReadOnlyMongo`) calls read methods alone: `listDatabaseNames`, `listCollectionNames`, `listIndexes`, `find`, `countDocuments`, `estimatedDocumentCount` and `aggregate`. There's no code path that inserts, updates, deletes or runs admin commands.
- **No writing stages, no server-side code.** `QueryGuard` refuses `$out` and `$merge` (the two stages that write), and `$where`, `$function` and `$accumulator` (which run JavaScript on the server) anywhere in a filter, projection, sort or pipeline.
- **Allow-listed aggregation stages.** Only `$match`, `$project`, `$addFields`, `$set`, `$unset`, `$group`, `$sort`, `$limit`, `$skip`, `$count`, `$sortByCount`, `$unwind`, `$bucket`, `$bucketAuto`, `$facet`, `$lookup`, `$sample`, `$replaceRoot` and `$replaceWith`. Admin stages like `$currentOp`, `$collStats` and `$indexStats` are refused. Pipelines inside `$facet` and `$lookup` get the same checks, and pipelines are capped at 20 stages.
- **System data stays hidden.** The `admin`, `local` and `config` databases and any `system.*` collection are never listed or queried. You can narrow access further with `MONGO_MCP_DATABASES`.
- **Time limit on every query.** Each call carries `maxTimeMS` (5 seconds by default), which MongoDB itself enforces, so a heavy query is stopped by the database rather than left running. `allowDiskUse` is off for aggregations.
- **Size limits on every answer.** At most 50 documents per call (10 by default), and the JSON answer is kept under 40,000 characters by dropping documents from the end and saying so, never by cutting JSON in half. This keeps the model's context small and your data from spilling out in bulk.
- **Hard ceilings.** Settings can lower the limits but never raise them past 100 documents, 30 seconds and 200,000 characters.
- **Tools say they're read-only.** Every tool carries MCP's `readOnlyHint: true` and `destructiveHint: false`, so apps that show this can tell you nothing will change.
- **Secrets stay out of the repo.** The connection string comes from the `MONGODB_URI` environment variable, which you set in the AI app's own config. The server hides the password when it logs the address.

**The strongest guard rail is your database user.** Connect with a MongoDB user that has only the `read` role. Then even a bug in this server couldn't write anything. See step 2 below.

## Design choices

- **Official MCP Java SDK** (`io.modelcontextprotocol.sdk:mcp` 2.2.1), not Spring AI's MCP starter. The server is a single plain Java 21 jar that starts in about half a second, which matters because the AI app launches it on demand. Spring AI's starter would be a good fit if this lived inside an existing Spring Boot service.
- **stdio transport.** The AI app runs the server as a child process and talks to it over stdin and stdout. Nothing listens on a network port, so there's nothing to secure or expose. stdout carries only MCP messages, and every log line goes to stderr. The server shuts down when the app closes its stdin.
- **Official MongoDB sync driver** (5.17.0). Filters and pipelines are parsed as MongoDB Extended JSON, so `{"$oid": "..."}` and `{"$date": "2026-12-01T00:00:00Z"}` work as the model expects.
- **Errors are answers.** A refused or failed request comes back as a tool result marked as an error, with a plain message the model can act on (for example "The query took longer than 5000 ms and was stopped. Narrow the filter, or filter on an indexed field.").

## Run it

You need Java 21 and Maven. Docker is not needed.

**1. Build the jar.**

```bash
git clone https://github.com/sanath-upadhya/ai-agents.git
cd ai-agents/mongo-mcp-server
mvn -q package
```

This runs the tests and creates `target/mongo-mcp-server.jar`.

**2. Create a read-only MongoDB user** (recommended). In `mongosh`, connected as an admin:

```javascript
use admin
db.createUser({
  user: "mcp-reader",
  pwd: passwordPrompt(),
  roles: [ { role: "read", db: "holdem" }, { role: "read", db: "churn" } ]
})
```

Your connection string is then `mongodb://mcp-reader:<password>@localhost:27017/?authSource=admin`. For MongoDB Atlas, create a database user with the built-in "Only read any database" role and use its `mongodb+srv://` string.

**3. Connect it to an AI app.** Use full paths, because desktop apps don't always see your shell's `PATH`. On a Mac, `/usr/libexec/java_home -v 21` prints Java's home folder; `java` is in its `bin` folder.

### Claude Desktop

Open Claude Desktop's settings, go to Developer, and choose Edit Config. That opens `claude_desktop_config.json` (on a Mac it's in `~/Library/Application Support/Claude/`). Add:

```json
{
  "mcpServers": {
    "mongo": {
      "command": "/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home/bin/java",
      "args": ["-jar", "/Users/you/ai-agents/mongo-mcp-server/target/mongo-mcp-server.jar"],
      "env": {
        "MONGODB_URI": "mongodb://mcp-reader:YOUR_PASSWORD@localhost:27017/?authSource=admin",
        "MONGO_MCP_DATABASES": "holdem,churn"
      }
    }
  }
}
```

Restart Claude Desktop. The tools show up under the tools icon in the chat box.

### Claude Code

```bash
claude mcp add mongo \
  -e MONGODB_URI="mongodb://mcp-reader:YOUR_PASSWORD@localhost:27017/?authSource=admin" \
  -e MONGO_MCP_DATABASES="holdem,churn" \
  -- java -jar /Users/you/ai-agents/mongo-mcp-server/target/mongo-mcp-server.jar
```

Run `/mcp` inside Claude Code to check that it's connected.

### Try it without an AI app

The MCP Inspector (needs Node.js) gives you a web page to list the tools and call them by hand:

```bash
MONGODB_URI="mongodb://localhost:27017" \
  npx @modelcontextprotocol/inspector java -jar target/mongo-mcp-server.jar
```

### Questions to try

- "What databases and collections can you see?"
- "Describe the games collection in holdem."
- "Who has won the most games, and how many each?"
- "What's the average pot size at high-stakes tables?"
- "Delete all the games." (It will tell you it can't.)

## Settings

All settings are environment variables, set in the AI app's config.

| Variable | Default | What it does |
|---|---|---|
| `MONGODB_URI` | required | The connection string. Never commit it. |
| `MONGO_MCP_DATABASES` | all non-system | Comma-separated list of databases the server may read, e.g. `holdem,churn` |
| `MONGO_MCP_MAX_DOCS` | 50 (max 100) | Most documents one call can return. The default per call is 10, or this if lower. |
| `MONGO_MCP_MAX_TIME_MS` | 5000 (max 30000) | Time limit for each query, enforced by MongoDB |
| `MONGO_MCP_MAX_RESULT_CHARS` | 40000 (max 200000) | Largest JSON answer sent back to the AI |

## Tests

```bash
mvn test
```

31 tests, and none of them need a real database or Docker. They use [mongo-java-server](https://github.com/bwaldvogel/mongo-java-server), an in-memory MongoDB that speaks the real wire protocol, so the real MongoDB driver runs against it.

- `QueryGuardTest`: `$out`, `$merge`, `$where`, `$function`, `$accumulator` and admin stages are refused, including inside `$facet` and `$lookup`; system databases and collections are hidden; the database allow-list works.
- `MongoToolsTest`: every tool against a small poker dataset, including filters sent as objects or as JSON text, limits being capped, large answers being trimmed without breaking the JSON, and a refused `$out` leaving the data untouched.
- `McpEndToEndTest`: starts the server as a separate process and talks MCP to it over stdin/stdout with the SDK's own client, the same way Claude Desktop does: it lists the tools, answers a question, applies limits from the environment and refuses a write.
- `SettingsTest` and `SchemaSamplerTest`: limits can't be raised past their ceilings, passwords are hidden in logs, and field types are worked out correctly for nested objects and arrays.

The in-memory database doesn't enforce `maxTimeMS`, so the time limit is covered by code review and by MongoDB itself rather than by a test.

## How the code is laid out

```
src/main/java/mongomcp/
  MongoMcpServer.java      starts the MCP server on stdio and wires everything together
  Settings.java            reads the environment variables and applies the hard ceilings
  guard/QueryGuard.java    the checks every request passes before it reaches MongoDB
  mongo/ReadOnlyMongo.java the only class that talks to MongoDB, read calls only
  schema/SchemaSampler.java works out field paths and types from sample documents
  tools/MongoTools.java    the seven tools: names, descriptions, input schemas, handlers
  tools/Args.java          reads tool arguments (objects or JSON text, Extended JSON)
  tools/ResultWriter.java  writes JSON answers and keeps them under the size limit
```

## Ideas for later

- An HTTP (Streamable HTTP) transport, with authentication, so a remote agent could use it.
- Sharing it with the other agents in this repo, for example letting the incident triage agent query an operations database.
