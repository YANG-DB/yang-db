# fuse-mcp

`fuse-mcp` is YANG-DB's [Model Context Protocol](https://modelcontextprotocol.io) server. It lets an agent (Claude
Code, Claude Desktop, any MCP client) read a graph: look up the ontology, run read-only Cypher, explain a plan and
read saved results. It runs next to the agent (stdio) or as its own process (streamable HTTP, `YANGDB_MCP_TRANSPORT=http`),
and calls the service over HTTP.

Maven artifact: `com.yangdb:fuse-mcp`.
Architecture layer: outside the engine's layers; it depends on no other module in this repository.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md); the user guide is
[docs/info/mcp.md](../docs/info/mcp.md).

## What it's responsible for

- The MCP tools (`list_ontologies`, `get_ontology`, `run_cypher`, `explain_cypher`, the projection tools and,
  when an embedding provider is configured, `search_by_text`) and resources.
- Keeping agents read-only: `CypherGuard` refuses writing clauses before a query reaches the service.
- Capping what an agent can pull in one call (page size, traversal budgets).
- Serving MCP over HTTP to remote clients, only when configured (off by default, localhost by default).
- Embedding text for `search_by_text` (Amazon Bedrock). This is the only part that calls AWS.

## How it fits the architecture

```
agent --stdio or streamable HTTP--> fuse-mcp --HTTP (YangDbApi)--> fuse-service REST API --> engine
```

Keep this boundary: `fuse-mcp` must not depend on engine modules (`fuse-core`, `fuse-dv-*`, `fuse-service`). A
capability an agent needs belongs in the REST API first, then in a tool here.

## Inside

| Class | Role |
|---|---|
| `YangDbMcpServer` | Entry point (`main`): reads the environment (`YANGDB_URL`, `YANGDB_API_KEY` or `YANGDB_USER` + `YANGDB_PASSWORD`, `YANGDB_MCP_MAX_PAGE_SIZE`, `YANGDB_EMBED_PROVIDER`) and starts the stdio or HTTP server; `configure` builds the same server for both |
| `McpHttpServer`, `McpHttpGate` | Streamable HTTP: the SDK's servlet transport in an embedded Jetty (`YANGDB_MCP_HTTP_*` settings), behind a filter that checks Origin and Host, `MCP-Protocol-Version` and the caller's credential with the engine (`GET /fuse/auth/whoami`) |
| `YangDbTools`, `TextSearchTool` | The tool definitions and their argument handling |
| `YangDbMcpResources`, `AgentGuidance` | Resources and the guidance text an agent reads first |
| `CypherGuard` | Read-only check on Cypher text |
| `YangDbApi`, `HttpYangDbApi`, `YangDbApiException` | The REST client interface and its HTTP implementation |
| `EmbeddingClient`, `EmbeddingClients`, `BedrockEmbeddingClient` | Embedding providers for `search_by_text` |

## Working on it

```bash
mvn -pl fuse-mcp test
```

Tests run against `FakeApi` and `FakeEmbeddingClient` instead of a live service; reuse them for new tools.
