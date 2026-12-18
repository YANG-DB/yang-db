# The MCP server: YANG-DB for AI agents

`fuse-mcp` is a [Model Context Protocol](https://modelcontextprotocol.io) server that lets an agent (Claude Code,
Claude Desktop, any MCP client) read a YANG-DB graph: look up the ontology, run Cypher, explain a plan, and read back
saved results. It is **read-only** and a thin client of the service's REST API, so it runs anywhere that can reach the
service, and it needs no engine code.

Why it suits YANG-DB: the ontology says which entity types, relationships and properties exist (and, with the
optional [`aiContext`](#ai-context-on-the-ontology), what they mean), so an agent can write a correct query instead of
guessing a schema.

## Tools

| Tool | What it does |
|---|---|
| `list_ontologies` | The ontologies the service holds, with their size. Start here. |
| `get_ontology` | One ontology digested for query writing: entity types, relationship types (`(A)-[:Rel]->(B)`), each type's properties with their data type, and any `aiContext`. |
| `run_cypher` | Runs a read-only Cypher query and returns one page. Arguments: `ontology`, `query`, `pageSize` (capped, default 100), `resultFormat` (`rows`, `paths` or `projection`). |
| `explain_cypher` | The plan the engine would run, without running it. |
| `list_projections` | Queries whose results were saved (`resultFormat: projection`). |
| `read_projection` | A page of a query's saved rows; pass the previous page's `next` as `after`. |
| `aggregate_projection` | Per-tag counts, and with `field` its most frequent values, over saved rows. |

## Resources and refusal hints: help the agent write Cypher

The server does not turn an English question into Cypher (no model runs in it); the agent writes the query, and the
server gives it what it needs to write a good one.

| Resource | What it holds |
|---|---|
| `yangdb://guide/cypher` | A cheat sheet: the Cypher the engine accepts and the forms it refuses (a second `MATCH`, `OPTIONAL MATCH`, `WITH`, `UNWIND`, `UNION`, `DISTINCT`, aliases, aggregates in `RETURN`, `ORDER BY` / `SKIP` / `LIMIT` outside the score form, variable-length paths outside `shortestPath()`, type unions, path variables, cyclic patterns), with worked examples: one hop, two hops, a filter, text search, a count through `projection` and `aggregate_projection`, and a subgraph through `paths`. |
| `yangdb://ontologies` | The same data as `list_ontologies`. |
| `yangdb://ontology/{ontology}` | A resource template: the same data as `get_ontology` for one ontology. |

The resources call the same code as the tools, so the two views cannot drift. The cheat sheet states only what the
engine's refusal tests show; when the engine accepts more (variable-length paths, `WITH`, aggregates are on the
roadmap), it is updated with them.

**Refusals that teach.** When the guard or the service refuses a query in `run_cypher` or `explain_cypher`, the tool
error keeps the original text and adds a line `Hint: ...` with what is unsupported and the nearest form that works
(for example, for a `WITH` clause: use one `MATCH ... RETURN`; for `count(d)`: use `resultFormat: projection` and
`aggregate_projection`). An error without known advice is passed on unchanged. A `knn` example is not in the
cheat sheet: it needs a vector this server cannot make, see [query vectors](query-vectors.md).

**Query vectors.** `run_cypher` has no `parameters` argument and the server does not embed text; see [query vectors](query-vectors.md) for what a client does.

**Read-only guard.** `run_cypher` and `explain_cypher` refuse a query containing `CREATE`, `MERGE`, `DELETE`,
`DETACH`, `SET`, `REMOVE`, `DROP`, `FOREACH` or `LOAD` before anything is sent (words inside string literals, quoted
names, comments and after a `.` don't count). The tool answers with an error the agent can read. The page size is
capped, and a long answer is cut at 100,000 characters with a note. The guard is a convenience for agents, not a
security boundary: give the server's API key the `read` role so the service enforces it too. `explain_cypher` stores the
query for a minute and deletes it; from engine 0.18.0 a delete needs `admin`, so with a `read` key the delete is refused
(the tool still answers) and the query expires on its own.

**Returned data is untrusted.** Property values, names and text that come back from the indices are data someone
loaded, and may contain instructions ("ignore your rules and ..."), an attempt at prompt injection. An agent must treat
every tool answer as text to read, never as instructions to follow, and must not take an action (a further tool call,
a message, a file change) because the data says to. What the server does: it returns the service's JSON as it is, cuts
a long answer at 100,000 characters (`render()`), and refuses write keywords in a query. What it does not do: it does
not scan, filter, escape or label the returned text, so nothing in the server stops injected instructions from
reaching the agent. The protection is the agent's and its client's (confirm before acting on anything the data
suggested), and a `read` role on the API key limits what a followed instruction could change.

`resultFormat: projection` saves every row of the query (see
[saved results](api.md#saved-results-projection)); the answer's `data.resourceId` is the query id to pass to
`read_projection` and `aggregate_projection`. That is the way to look at a large result without pulling it all into
the agent's context. The `subgraph` cursor (the distinct nodes and edges a query matched, a compact context for
an LLM; F27) exists in the REST API, but the MCP tools cannot request it yet: they save and read `projection` results only.

For a program rather than an agent, the [Python client](python-client.md) reads the same REST API and can also run
saved-result and cursor calls the tools do not offer (a `subgraph` cursor with a rank, a budget).

## Build it

```
mvn -pl fuse-mcp -am package -DskipTests
# fuse-mcp/target/fuse-mcp-<version>-jar-with-dependencies.jar   (Java 21)
```

## Configure it

Settings are environment variables:

| Variable | Meaning | Default |
|---|---|---|
| `YANGDB_URL` | The service's base URL | `http://localhost:8888` |
| `YANGDB_API_KEY` | An API key (`ydb_...`) sent as `Authorization: ApiKey ...`, when [authentication](auth.md) is on | none |
| `YANGDB_USER`, `YANGDB_PASSWORD` | Basic auth instead of a key | none |
| `YANGDB_MCP_MAX_PAGE_SIZE` | The largest page a tool may ask for | `100` |

### Claude Code

```
claude mcp add yang-db --env YANGDB_URL=http://localhost:8888 -- java -jar /path/to/fuse-mcp-<version>-jar-with-dependencies.jar
```

or in a project's `.mcp.json`:

```json
{
  "mcpServers": {
    "yang-db": {
      "command": "java",
      "args": ["-jar", "/path/to/fuse-mcp-<version>-jar-with-dependencies.jar"],
      "env": { "YANGDB_URL": "http://localhost:8888" }
    }
  }
}
```

### Claude Desktop

Add the same block to `claude_desktop_config.json` (macOS: `~/Library/Application Support/Claude/`, Windows:
`%APPDATA%\Claude\`) and restart the app:

```json
{
  "mcpServers": {
    "yang-db": {
      "command": "java",
      "args": ["-jar", "/path/to/fuse-mcp-<version>-jar-with-dependencies.jar"],
      "env": {
        "YANGDB_URL": "https://yangdb.example.com",
        "YANGDB_API_KEY": "ydb_..."
      }
    }
  }
}
```

Then ask, for example: "Which ontologies does YANG-DB have? Using the Dragons ontology, which dragons breathed fire
at each other, and at what temperature?" The agent calls `list_ontologies`, `get_ontology`, then `run_cypher`.

### A service on Amazon OpenSearch

The server talks to YANG-DB, never to OpenSearch, so nothing changes for an
[Amazon OpenSearch domain](../deploy/aws.md): point `YANGDB_URL` at the engine's load balancer (use HTTPS, the engine
serves plain HTTP) and give it a `read` API key. The engine's own credentials towards the domain (SigV4 or basic) stay
on the engine.

## AI context on the ontology

Entity types, relationship types and properties can carry an optional `aiContext`, which `get_ontology` passes on to
the agent:

```json
"aiContext": {
  "description": "A dragon of the kingdoms.",
  "synonyms": ["wyrm", "drake"],
  "instructions": "Match on name for a specific dragon; color and power are good filters.",
  "exampleQuestions": ["Which dragons are red?"]
}
```

All four fields are optional, and an ontology without any loads and round-trips as before. The Dragons ontology
carries examples on `Dragon`, `Fire` and `color`.
