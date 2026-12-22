# MCP quickstart: from a fresh machine to a first question in Claude Desktop

This page takes you from nothing installed to asking an agent a question about the Dragons sample graph, through the
[MCP server](mcp.md) (`fuse-mcp`). It uses only commands and behaviour that other pages of this repository document
or that `fuse-mcp`'s tests check. For what each tool and setting means, see the [reference](mcp.md).

> **What was and was not tried**
>
> - Tried: `fuse-mcp` started over stdio (`java -jar <jar>`) next to the engine in the AWS smoke step
>   (`.github/workflows/aws-smoke.yml`) and in the CI smoke rehearsal (`.github/workflows/ci.yml`); the tools, the
>   resources, the hints and the page cap are checked in `fuse-mcp`'s unit tests against a fake API.
> - **Not tried**: the Claude Desktop steps and the `claude mcp add` step below, in a real Claude Desktop or Claude Code
>   session, by the author of this page. The config blocks and the command are copied from [mcp.md](mcp.md). The
>   troubleshooting table lists what the code does, not what Claude Desktop shows on screen.
> - Not shown: any real answer. Where an output appears below it is the shape only.

## 1. Prerequisites

- **Docker** with the `docker compose` plugin, and at least 6 GB of memory for Docker
  ([Dragons tutorial](../tutorial/sample/dragons/README.md)).
- **JDK 21** (the MCP server needs Java 21) and **Maven 3.6+**, to build the engine image and the MCP jar.
- `git`, to get the source: `git clone https://github.com/YANG-DB/yang-db.git`.
- Claude Desktop, or Claude Code (`claude`), as the MCP host.

## 2. Start the engine and load Dragons

From the `docker/` folder of the clone ([docker/README.md](https://github.com/YANG-DB/yang-db/blob/main/docker/README.md)):

```bash
./buildDocker.sh Dragons                         # Maven build (skips tests) + the image yangdb/yang.db:Dragons
docker compose -f docker-compose-os.yml up -d    # OpenSearch, Dashboards, YANG-DB
curl http://localhost:8888/fuse/health           # answers once the engine is up (about a minute)
```

To skip the build, the same README shows the prebuilt image `ghcr.io/yang-db/yang.db` with `YANGDB_IMAGE` and
`YANGDB_TAG`; pick a tag from the [releases](https://github.com/YANG-DB/yang-db/releases).

Load the ontology and the data, from the repository root, with one command
([Dragons tutorial, step 2](../tutorial/sample/dragons/README.md)):

```bash
python3 docker/e2e/load_tutorial.py --reset
```

Alternatively open http://localhost:8888/dragons/swagger and execute `POST /dragons/tutorial/load`. The engine's
authentication is off in this setup, so the MCP server needs no key.

## 3. Get the MCP jar

The jar is built from source; the [0.17.0 release notes](../releases/v0.17.0.md) say it is not published as a release
artifact. From the repository root:

```bash
mvn -pl fuse-mcp -am package -DskipTests
ls fuse-mcp/target/fuse-mcp-*-jar-with-dependencies.jar
```

Note the absolute path of that jar; the examples call it `/path/to/fuse-mcp-<version>-jar-with-dependencies.jar`.

## 4. Connect a host

`YANGDB_URL` defaults to `http://localhost:8888`, which is where step 2 put the engine; the examples set it anyway.

**Claude Desktop.** Add this to `claude_desktop_config.json` (macOS: `~/Library/Application Support/Claude/`,
Windows: `%APPDATA%\Claude\`) and restart the app:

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

On Windows write the jar path with forward slashes or doubled backslashes (`C:/tools/fuse-mcp-....jar`), as any JSON
string needs. If `java` is not on the PATH the app sees, give its full path as `command`.

**Claude Code.**

```bash
claude mcp add yang-db --env YANGDB_URL=http://localhost:8888 -- java -jar /path/to/fuse-mcp-<version>-jar-with-dependencies.jar
```

or put the same block in a project's `.mcp.json`.

## 5. What the agent sees

- **Tools:** `list_ontologies`, `get_ontology`, `run_cypher`, `explain_cypher`, `list_projections`, `read_projection`,
  `aggregate_projection`. `search_by_text` appears only when `YANGDB_EMBED_PROVIDER` is set, which this quickstart does
  not do. See the [tool table](mcp.md#tools).
- **Resources:** `yangdb://guide/cypher` (the cheat sheet: what Cypher the engine accepts and refuses, with worked
  examples), `yangdb://ontologies` and `yangdb://ontology/{ontology}`.

The server does not turn English into Cypher; the agent writes it, usually after `get_ontology` (and, if it reads it,
the cheat sheet).

## 6. First questions

Ask in plain words, for example "Which ontologies does YANG-DB have?" and then the questions below. The agent should
call `list_ontologies`, then `get_ontology` with `ontology: Dragons`, then `run_cypher`. The queries are the ones the
cheat sheet lists as accepted, on the Dragons ontology:

| Ask | Cypher the agent might write |
|---|---|
| Who owns which dragon? | `MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p.name, d.name` |
| Which dragons are red, leaving out names containing "rax"? | `MATCH (d:Dragon) WHERE d.color = 'RED' AND NOT d.name CONTAINS 'rax' RETURN d.name` |
| Which dragons breathed fire above 600 degrees, at whom? | `MATCH (d1:Dragon)-[f:Fire]->(d2:Dragon) WHERE f.temperature > 600 RETURN d1.name, d2.name, f.temperature` |
| How many red dragons are there? | `MATCH (d:Dragon) WHERE d.color = 'RED' RETURN d` with `resultFormat: projection`, then `aggregate_projection` on the returned query id |

The last row is how a count works: `RETURN count(...)` is refused, see [mcp.md](mcp.md#resources-and-refusal-hints-help-the-agent-write-cypher).
The answer of `run_cypher` is the service's page as JSON (rows, with `next` when there is more); it is returned as it
is and cut at 100,000 characters with a note. More Dragons queries are in the
[Dragons tutorial](../tutorial/sample/dragons/query-the-data.md).

## 7. A refusal with a Hint

When the engine or the guard refuses a query, the tool error keeps the original text and adds a line. The shape:

```
<the engine's or the guard's original message>
Hint: <what is unsupported and the nearest form that works>
```

For example a query with `WITH` is refused with a hint to use one `MATCH ... [WHERE ...] RETURN`; a second `MATCH`
with a hint to put the patterns in one `MATCH` separated by commas. An error with no known advice is passed on
unchanged. The agent can then rewrite the query and try again.

## 8. Budgets and caps

- **Page size:** `pageSize` defaults to 100 and is capped by `YANGDB_MCP_MAX_PAGE_SIZE` (default 100); a larger value
  is lowered to the cap, not refused. Page through a result with `read_projection` and `after`.
- **Traversal budget:** `run_cypher` takes an optional `budget` (`maxNodes`, `maxFrontier`, `maxEdgesPerNode`,
  `maxPaths`, `timeoutMs`, `onBreach`: `fail` or `truncate`). The engine's own caps stay the ceiling. Details:
  [traversal budgets in mcp.md](mcp.md#traversal-budgets) and the
  [budgets tutorial](../tutorial/sample/dragons/traversal-budgets.md).
- **Read-only:** a query with `CREATE`, `MERGE`, `DELETE`, `SET` and the other write words is refused before it is sent.

## 9. Troubleshooting

| Symptom | What is behind it | What to do |
|---|---|---|
| The server is not shown in the host | The host could not start the process: wrong jar path, no Java 21, or `java` not on the PATH the host uses; or Claude Desktop was not restarted after editing the config | Run `java -jar /path/to/fuse-mcp-<version>-jar-with-dependencies.jar` in a terminal (it waits on stdio; stop it with Ctrl-C), check `java -version` is 21, use absolute paths, restart the app. Claude Code: `claude mcp list` |
| Connection refused / the tool errors with a connection failure | `YANGDB_URL` does not point at a running engine (the default is `http://localhost:8888`) | `curl http://localhost:8888/fuse/health`; start the engine (step 2) or fix `YANGDB_URL`. A remote engine behind a load balancer needs HTTPS |
| `YANG-DB answered HTTP 401` or `403` | The engine has [authentication](auth.md) on and the server has no key, a wrong key, or a `read` key on a call that needs `admin` (for example the delete `explain_cypher` makes, from 0.18.0; the tool still answers and the query expires on its own) | Set `YANGDB_API_KEY` (`ydb_...`) or `YANGDB_USER` and `YANGDB_PASSWORD` in the `env` block; give the key the `read` role |
| Fewer rows than asked, or a note "truncated at 100000 characters" | The page size is capped (`YANGDB_MCP_MAX_PAGE_SIZE`) and a long answer is cut | Page with `read_projection` / `after`, ask for a narrower `RETURN`, or raise the cap in `env` |
| `Refused: this server is read-only` | The query held a write word | Rewrite it as `MATCH ... RETURN`; there is no write form |
| `Hint:` lines on a refusal | The Cypher used a form the engine does not accept | Follow the hint; read `yangdb://guide/cypher` |
| `search_by_text` is missing | It is offered only with `YANGDB_EMBED_PROVIDER=bedrock` | Expected here; see [search by text](mcp.md#search-by-text-amazon-bedrock) |

## Next

- [The MCP server](mcp.md): all tools, settings, the guard, search by text.
- [OpenAlex questions through MCP](mcp-openalex.md): a second sample.
- [Authentication](auth.md): keys and roles for a shared engine.
