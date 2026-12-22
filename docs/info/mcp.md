# The MCP server: YANG-DB for AI agents

New here? Start with the [MCP quickstart](mcp-quickstart.md): a fresh machine to a first question in Claude Desktop.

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
| `run_cypher` | Runs a read-only Cypher query and returns one page. Arguments: `ontology`, `query`, `pageSize` (capped, default 100), `resultFormat` (`rows`, `paths` or `projection`), `budget` (optional, see [budgets](#traversal-budgets)). |
| `explain_cypher` | The plan the engine would run, without running it. |
| `list_projections` | Queries whose results were saved (`resultFormat: projection`). |
| `read_projection` | A page of a query's saved rows; pass the previous page's `next` as `after`. |
| `aggregate_projection` | Per-tag counts, and with `field` its most frequent values, over saved rows. |
| `search_by_text` | Only when an [embedding provider](#search-by-text-amazon-bedrock) is configured. Embeds `text` on the server and runs a read-only Cypher query whose `knn(<var>.<field>, $v, <k>)` gets that vector as `$v`. Arguments: `ontology`, `text`, `query`, `pageSize`, `resultFormat`. The vector is never returned to the agent. |

## Resources and refusal hints: help the agent write Cypher

The server does not turn an English question into Cypher (no model runs in it); the agent writes the query, and the
server gives it what it needs to write a good one.

| Resource | What it holds |
|---|---|
| `yangdb://guide/cypher` | A cheat sheet: the Cypher the engine accepts and the forms it refuses (a second `MATCH`, `OPTIONAL MATCH`, `WITH`, `UNWIND`, `UNION`, `DISTINCT`, aliases, aggregates in `RETURN`, `ORDER BY` / `SKIP` / `LIMIT` outside the score form, variable-length paths with no upper bound, no label and filter, or a type union, and the `projection`, `subgraph` and `neighbourhood` cursors on them, type unions, path variables, cyclic patterns), with worked examples: one hop, two hops, a filter, text search, a count through `projection` and `aggregate_projection`, and a subgraph through `paths`. It also says that `[:T*n..m]` runs (all paths, one row per path, an upper bound, a label and a filter on a node) and that the bound is refused above `maxHops` and the traversal budgets (`maxPaths` and others) can stop a deep or wide pattern. |
| `yangdb://ontologies` | The same data as `list_ontologies`. |
| `yangdb://ontology/{ontology}` | A resource template: the same data as `get_ontology` for one ontology. |

The resources call the same code as the tools, so the two views cannot drift. The cheat sheet states only what the
engine's refusal tests show; when the engine accepts more (`WITH` and aggregates are on the
roadmap), it is updated with them.

**Refusals that teach.** When the guard or the service refuses a query in `run_cypher` or `explain_cypher`, the tool
error keeps the original text and adds a line `Hint: ...` with what is unsupported and the nearest form that works
(for example, for a `WITH` clause: use one `MATCH ... RETURN`; for `count(d)`: use `resultFormat: projection` and
`aggregate_projection`). An error without known advice is passed on unchanged. A `knn` example is not in the
cheat sheet: use `search_by_text`, or see [query vectors](query-vectors.md).

**Query vectors.** `run_cypher` has no `parameters` argument. To search by meaning, use `search_by_text` (below); the
engine itself never embeds text. See [query vectors](query-vectors.md) for what any client does.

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

### Traversal budgets

`run_cypher` takes an optional `budget` object, the cursor's
[traversal budget](../tutorial/sample/dragons/traversal-budgets.md): `maxNodes`, `maxFrontier`, `maxEdgesPerNode`,
`maxPaths` (partial paths a variable-length relationship holds at one level), `timeoutMs` (positive integers) and `onBreach` (`fail` or `truncate`). Without it the call is the same as before and the
engine's configured caps apply. A call may ask for a limit higher or lower than another call's, but the engine's caps
(`fuse.traversal.budget.*`) stay the ceiling: the engine runs with the lower of its cap and the value asked, so a value
above a cap runs at the cap, without a warning. A zero, negative, fractional or unknown limit is refused before
anything is sent. With `onBreach: fail` a run over the budget is a tool error carrying the engine's HTTP 422 answer
(the budget, its limit and the hop); with `truncate` the page holds what was found, flagged `truncated`. A call with a
budget is sent as `POST /fuse/query/cypher` with a cursor request (the `GET .../cypher/run` route takes no budget), so
the answer has the same shape and the query is kept, as with the run route. `timeoutMs` above the server's own HTTP
timeout (120 s) ends with that timeout first.

### OpenAlex questions

Five questions on the S7 OpenAlex sample that need no vector, as an agent session: [the OpenAlex questions through the MCP server](mcp-openalex.md).

### Python client

For a program rather than an agent, the [Python client](python-client.md) reads the same REST API and can also run
saved-result and cursor calls the tools do not offer (a `subgraph` cursor with a rank, a budget on any cursor).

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
| `YANGDB_EMBED_PROVIDER` | `bedrock` turns on `search_by_text`; unset, the tool is not offered | none |
| `YANGDB_EMBED_MODEL` | The Bedrock model id | `amazon.titan-embed-text-v2:0` |
| `YANGDB_EMBED_DIMENSIONS` | The vector length to ask for (Titan v2: 256, 512 or 1024; Titan v1: 1536) | `1024` |
| `YANGDB_EMBED_REGION` | The Bedrock region; else `AWS_REGION` | none |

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

## Search by text (Amazon Bedrock)

`search_by_text` turns a question into a vector next to the server, so the agent never handles hundreds of numbers
and the engine still never embeds. The agent writes the query; the tool does the rest:

```
search_by_text  ontology: Papers
                text:     "graph neural networks for drug discovery"
                query:    MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN p.title, a.name
```

1. It refuses empty text, text over 8,000 characters and a write query (the same guard as `run_cypher`).
2. The query must hold exactly one `knn(<var>.<field>, $v, <k>)`, and `<var>` must have its label in the pattern
   (`(p:Paper)`), so the tool can read the field's `knn_vector(dim, ...)` from the ontology.
3. It embeds the text with the configured model and **refuses a vector whose length is not the field's dimension**,
   before anything is sent to the engine.
4. It sends the query to `POST /fuse/query/cypher` with the vector as the parameter `v` and the first page requested
   (stored for 5 minutes, then it expires), and answers the engine's page with `embeddedWith` (the model),
   `knnField` and `dimensions`. `resultFormat: projection` saves the rows as with `run_cypher`.
5. A provider failure (no credentials, access denied, throttled, unreachable) is a tool error. ARNs, account ids and
   access key ids are removed from the message.

**The model.** Amazon Titan Text Embeddings V2 (`amazon.titan-embed-text-v2:0`), normalised, 1024 dimensions by
default (256 or 512 on request); Titan V1 (`amazon.titan-embed-text-v1`, 1536) also works. Other Bedrock models (for
example Cohere Embed) take another request body and are refused.

**It does not match the OpenAlex sample.** The [S7 sample](../tutorial/openalex-graphrag.md) stores
`all-MiniLM-L6-v2` vectors, `knn_vector(384, cosinesimil, lucene)`. No Titan model makes 384 numbers, and a vector
from another model lands in another space even at the same length, so on that sample the tool refuses with a
dimension mismatch. To use it, embed the documents with the same Titan model and dimension and declare the field as
`knn_vector(1024, ...)` (or 256 or 512); this repository does not ship such a sample yet.

**Credentials** come only from the AWS SDK's default chain: environment variables, the shared profile file, an ECS
task role or an EC2 instance profile. The server never logs or returns them. Only the SDK's auth modules are bundled,
not its SSO or STS clients, so a profile that needs SSO or assumes a role does not resolve: export the credentials to
the environment, or run where a task role or instance profile applies. The role needs `bedrock:InvokeModel` on the
model (see the [AWS guide](../deploy/aws.md)), and the model must be enabled in the account's Bedrock console.

```json
"env": {
  "YANGDB_URL": "http://localhost:8888",
  "YANGDB_EMBED_PROVIDER": "bedrock",
  "AWS_REGION": "us-east-1"
}
```

Not tested against Bedrock itself: the tests use a fake provider, and the request, its signing and the answer
parsing follow AWS's documented `InvokeModel` format for Titan.

**Another provider.** `EmbeddingClient` (in `fuse-mcp`) is the extension point: a provider is one class with
`model()` and `embed(text)`, plus one `case` in `EmbeddingClients.fromEnvironment`. The tool, its checks and its
tests stay as they are. Only Bedrock is built.

## Next release: embedding

Planned for 0.19.0, not built. In 0.18.0 the engine never embeds text and the S7 OpenAlex sample cannot be searched by
meaning through this server: `search_by_text` refuses it with a dimension mismatch (the sample is 384 numbers, no
Titan model makes 384). What 0.18.0 offers on that sample is the [filter and traversal questions](mcp-openalex.md).
The design, the options and the open questions are in the
[design note](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/MCP_EMBEDDING_NEXT.md); the short version is
that documents and questions must be embedded by the same model at the same dimension, and which side does it for an
agent is the decision still to take.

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
