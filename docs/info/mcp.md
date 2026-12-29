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
| `yangdb://guide/cypher` | A cheat sheet: the Cypher the engine accepts and the forms it refuses (a second `MATCH`, `OPTIONAL MATCH`, `WITH`, `UNWIND`, `UNION`, `RETURN DISTINCT`, aggregates other than `count`, `sum`, `avg`, `min` and `max`, aliases and `ORDER BY` / `SKIP` / `LIMIT` in a `RETURN` without an aggregate, variable-length paths with no upper bound, no label and filter, or a type union, and the `projection`, `subgraph` and `neighbourhood` cursors on them, type unions, path variables, cyclic patterns), with worked examples: one hop, two hops, a filter, text search, a [count per group](../tutorial/sample/dragons/cypher-count.md), statistics through `projection` and `aggregate_projection`, and a subgraph through `paths`. It also says that `[:T*n..m]` runs (all paths, one row per path, an upper bound, a label and a filter on a node) and that the bound is refused above `maxHops` and the traversal budgets (`maxPaths` and others) can stop a deep or wide pattern. |
| `yangdb://ontologies` | The same data as `list_ontologies`. |
| `yangdb://ontology/{ontology}` | A resource template: the same data as `get_ontology` for one ontology. |

The resources call the same code as the tools, so the two views cannot drift. The cheat sheet states only what the
engine's refusal tests show; when the engine accepts more (`WITH` and `collect` are on the
roadmap), it is updated with them.

**Refusals that teach.** When the guard or the service refuses a query in `run_cypher` or `explain_cypher`, the tool
error keeps the original text and adds a line `Hint: ...` with what is unsupported and the nearest form that works
(for example, for a `WITH` clause: use one `MATCH ... RETURN`; for `collect(d.name)`: the aggregates that
work). An error without known advice is passed on unchanged. A `knn` example is not in the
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
(the budget, its limit and the hop); with `truncate` the page holds what was found, flagged `truncated`. A query with a [count or another aggregate](../tutorial/sample/dragons/cypher-count.md) is
flagged by default; ask for `onBreach: fail` to have an incomplete count refused. A call with a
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

## MCP over HTTP (streamable HTTP, 0.19.0)

By default the server speaks stdio: the agent starts it as a subprocess. With `YANGDB_MCP_TRANSPORT=http` it runs as
its own process and serves the **Streamable HTTP** transport of MCP revision
[2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports#streamable-http) at one
endpoint, `/mcp`. The tools, resources and limits are the same as over stdio.

| Variable | Meaning | Default |
|---|---|---|
| `YANGDB_MCP_TRANSPORT` | `stdio` or `http` | `stdio` |
| `YANGDB_MCP_HTTP_HOST` | The interface to listen on | `127.0.0.1` (localhost only) |
| `YANGDB_MCP_HTTP_PORT` | The port | `8899` |
| `YANGDB_MCP_HTTP_AUTH` | `engine`: each request's `Authorization` header is checked by the engine; `none`: no check, allowed only on a loopback host | `engine` |
| `YANGDB_MCP_HTTP_ALLOWED_HOSTS` | `Host` values accepted, comma-separated; `name:*` allows any port. Required when the host is not loopback | `localhost:*,127.0.0.1:*,[::1]:*` |
| `YANGDB_MCP_HTTP_ALLOWED_ORIGINS` | Browser `Origin` values accepted, comma-separated (`https://app.example.com`, `http://localhost:*`) | none: a request with an `Origin` header is refused |

What the endpoint does, by the specification:

- **POST** carries one JSON-RPC message. `initialize` answers JSON with an `Mcp-Session-Id` header; later requests
  carry that header and are answered as a short SSE stream (`text/event-stream`) that ends with the response;
  notifications are answered `202`. A request without the session header is `400`, an unknown or expired session
  `404` (the client then initializes again). A session without an open GET stream is closed 30 to 60 minutes
  after its last request.
- **GET** with the session header opens the server-to-client SSE stream; **DELETE** ends the session.
- **`MCP-Protocol-Version`** on a request inside a session must be one the server speaks (`2024-11-05` to
  `2025-11-25`), else `400`.
- **Origin and Host** (DNS rebinding protection) are checked first: a bad `Origin` is `403`, a `Host` not in
  `YANGDB_MCP_HTTP_ALLOWED_HOSTS` is `421`. Neither reaches the engine.
- Malformed JSON is `400` (this, the missing-session `400` and the unknown-session `404` come from the SDK transport; the body is a short JSON-RPC error with a null id, no stack trace), an unknown JSON-RPC method is error `-32601`, another HTTP method is `405`, a message over
  1 MB is `413`.

**Authentication.** The HTTP endpoint adds no user database of its own: a client sends the **same credential the
REST routes take** ([API authentication](auth.md)), `Authorization: ApiKey ydb_...` or basic auth, and the server
asks the engine whether it is valid (`GET /fuse/auth/whoami`) before it handles the request. A missing or refused
credential is `401`; so is any request while the engine has authentication off, because then nothing can be checked
(turn on `fuse.auth.enabled`, or use `YANGDB_MCP_HTTP_AUTH=none` on localhost only). If the engine cannot be reached
the answer is `502`. The tools then call the engine with the server's own credential (`YANGDB_API_KEY`): give it a
`read` key. The caller's credential is checked, not forwarded. The check costs one engine round trip per request
(latency not measured).

Start it:

```
YANGDB_MCP_TRANSPORT=http YANGDB_URL=http://localhost:8888 YANGDB_API_KEY=ydb_<server-read-key> \
  java -jar fuse-mcp-<version>-jar-with-dependencies.jar
```

Claude Code:

```
claude mcp add --transport http yang-db http://127.0.0.1:8899/mcp --header "Authorization: ApiKey ydb_<your-key>"
```

or in `.mcp.json` (the key comes from your environment, not the file):

```json
{
  "mcpServers": {
    "yang-db": {
      "type": "http",
      "url": "http://127.0.0.1:8899/mcp",
      "headers": { "Authorization": "ApiKey ${YANGDB_API_KEY}" }
    }
  }
}
```

**A newer revision exists.** MCP
[2026-07-28](https://modelcontextprotocol.io/specification/2026-07-28/basic/transports/streamable-http) removes
sessions and the GET stream and adds request headers (`Mcp-Method`, `Mcp-Name`). The Java SDK this server is built on
(1.1.5, and 2.2.1, the latest on 2026-12-22) speaks up to 2025-11-25, so this server does too. A 2026-07-28 client
falls back to `initialize` when its first request is refused with a `400` that is not a 2026-07-28 error, which is
what this server answers. (Observed for clients that probe with `server/discover`, below; one that pins 2026-07-28 and sends a request with no session fails.)

**Tried with real clients (2026-12-23).** The server (fuse-mcp 0.20.0-SNAPSHOT, built from `main`) ran on loopback
against an engine and OpenSearch 2.19.7 in throwaway Docker containers with the Dragons tutorial data, first with
`YANGDB_MCP_HTTP_AUTH=none`, then with `engine` against an engine with API authentication on and two `read` keys. The
Python SDK listed the 7 tools and called `list_ontologies` and a read-only `run_cypher` (`MATCH (d:Dragon) RETURN d`) on
Dragons, with and without a key. The Inspector CLI listed the tools and called `list_ontologies` (and `run_cypher` once),
with and without a key. Claude Code listed the tools and called `list_ontologies`, with and without a key. A logging proxy between client and server recorded the wire.

| Client | Version | Result |
|---|---|---|
| Python SDK, `mcp.client.client.Client`, `mode="auto"` | `mcp` 2.3.0 (Python 3.10) | Works, auth none and auth engine with a key. It first POSTs `server/discover` with `MCP-Protocol-Version: 2026-07-28` and `Mcp-Method: server/discover`, gets `400`, then falls back to `initialize` (offering 2025-11-25) and runs on **2025-11-25** with a session. `mode="legacy"` goes straight to `initialize` and works. It opens the GET stream and sends DELETE at the end. **Pinned to `2026-07-28`** (no discovery) it fails: its first request, `tools/list`, gets the `400` and the SDK raises "Server returned an error response" (the `400` now has a JSON-RPC error body, Q74) |
| MCP Inspector CLI (`npx @modelcontextprotocol/inspector --cli ... --transport http`) | 2.13.0 and 2.20.0 | Works with both versions, auth none and auth engine with a key. It sends `initialize` offering 2025-11-25 straight away (no `server/discover` probe), negotiates **2025-11-25**, then `notifications/initialized`, `logging/setLevel`, `tools/list`, `tools/call`; 2.20.0 also opens the GET stream and sends DELETE at the end. 2.20.0 asks for Node 22.23 or later and warns on Node 24.1.0, but ran |
| Claude Code, `claude -p` with `--mcp-config` (`"type": "http"`) | 2.1.337 | Works with the key in `headers`, auth none and auth engine. It probes `server/discover` (2026-07-28), gets `400`, falls back to `initialize` and runs on **2025-11-25**; it lists tools and resources and called `list_ontologies` (model: Haiku) |

**A client that offers a newer revision, by raw HTTP** (`curl`, auth none):

| Request | Answer |
|---|---|
| `initialize` offering `2026-07-28` | `200`, `protocolVersion` **`2025-11-25`** (the newest the server has), a session id |
| `initialize` offering `2025-06-18` | `200`, `2025-06-18` |
| `initialize` offering `1999-01-01` or an empty string | `200`, `2025-11-25` |
| A first request with no session, `MCP-Protocol-Version: 2026-07-28`, `Mcp-Method: tools/list` | `400`, `Content-Type: application/json`, a JSON-RPC error with a null id (Q74 fixed; it was a serialized Java exception) |
| `tools/list` inside a session with `MCP-Protocol-Version: 2026-07-28` | `400`, `{"error":{"code":-32600,"message":"Unsupported MCP-Protocol-Version 2026-07-28; supported: [2024-11-05, 2025-03-26, 2025-06-18, 2025-11-25]"}}` |

**Credentials, Host and Origin** (curl; `YANGDB_MCP_HTTP_AUTH=engine` except the Origin row, run with `none`):

| Request | Answer |
|---|---|
| No `Authorization` header (POST or GET) | `401`, `WWW-Authenticate: ApiKey realm="yang-db", Basic realm="yang-db"`, JSON-RPC error "Authorization required: send the engine's credential (Authorization: ApiKey ydb_... or Basic)" |
| A wrong API key, or a wrong basic password | `401`, same header, "The engine refused the credential (401)" |
| A valid `read` API key, or the admin's basic credential | `200`, a session |
| `Host: evil.example.com`, with or without a credential | `421`, "Invalid Host header" |
| `Origin: https://evil.example.com` (auth none) | `403`, "Invalid Origin header" |

With **no credential**, the real clients do not show a "401, missing key" message: Claude Code answered that the server
"asks for a sign-in" and that it could not finish an OAuth flow, and the Inspector CLI stopped with `auth_required`
("Interactive OAuth requires a TTY"), because both treat a `401` as the start of OAuth and this server publishes no OAuth
metadata. The Python SDK raised "Server returned an error response". So a missing `Authorization` header looks like an
OAuth problem: check the header first.

**Found:** Q74 in [KNOWN_ISSUES](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/KNOWN_ISSUES.md): the SDK
transport's own errors (no session id, unknown session `404`, malformed JSON, GET with no session) had a body that was a
serialized Java exception with a 31-frame stack trace, not a JSON-RPC error (fixed, see Q74). The two clients that probe with `server/discover` fell back to `initialize` anyway; the Inspector never sends that probe.

**Not tried:** Claude Desktop, Cursor, VS Code Copilot, the OpenAI and Gemini MCP clients, the TypeScript and Java SDK
clients (no accounts or installs for them here); a client over HTTPS or behind a load balancer (loopback only: this
is the separate 0.20.0 "MCP HTTP behind a real balancer" check); a client that sends `Origin` (a browser); the GET stream
beyond its open and close by the Python SDK and Inspector 2.20.0; latency; sessions left idle. A real 2026-07-28 *server*
exchange (the Java SDK does not speak it) is not part of this check.

**Open follow-ups** (not built):

- Forward the caller's credential to the engine for the tool calls, instead of calling with the server's own key.
- Bind a session to the caller that created it, so another credential can't use its session id.
- Cache the engine `whoami` check, which today costs one engine round trip per request.
- A load balancer's health check of the MCP endpoint is answered `421` today; make it pass.
- Support MCP revision 2026-07-28, once the Java SDK speaks it.

To serve it beyond localhost (behind a load balancer), see [the AWS guide](../deploy/aws.md).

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

Not built: planned for 0.19.0, it moved to 0.20.0 (S7 with vectors) and 0.19.0 did not include it. In 0.18.0 the engine never embeds text and the S7 OpenAlex sample cannot be searched by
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
