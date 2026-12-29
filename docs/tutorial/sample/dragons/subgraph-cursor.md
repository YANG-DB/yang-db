# The subgraph cursor: the nodes and edges a query matched

Most cursors return one row per match: a person who owns three dragons comes back in three rows, once in each. The
**`subgraph`** cursor returns the distinct nodes and edges the query matched instead, each edge with its two ends,
its type, its properties and the hop it was reached at. It is what a graph view draws, and a compact context for an
LLM: every fact once, with how far it is from where the pattern starts. (ROADMAP F27, release 0.17.0.)

## Run it

Any query, any route that takes a cursor type. With Cypher:

```bash
curl -s -G localhost:8888/fuse/query/cypher/run \
  --data-urlencode 'cypher=MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *' \
  --data-urlencode 'ontology=Dragons' --data-urlencode 'cursorType=subgraph' --data-urlencode 'pageSize=100'
```

or as the cursor of `POST /fuse/query`:

```json
"createCursorRequest": {"cursorType": "subgraph", "createPageRequest": {"pageSize": 100}}
```

## What it returns

The page's data is a result of type `subgraph`:

```json
{
  "resultType": "subgraph",
  "queryId": "...", "cursorId": "1", "timestamp": 0,
  "rows": 2,
  "nodes": [
    {"id": "Person_1", "type": "Person", "hop": 0, "tags": ["p"], "properties": {"name": "Brandon"}},
    {"id": "Dragon_3", "type": "Dragon", "hop": 1, "tags": ["d"], "properties": {"name": "Balerion"}},
    {"id": "Dragon_7", "type": "Dragon", "hop": 1, "tags": ["d"], "properties": {"name": "Meraxes"}}
  ],
  "edges": [
    {"id": "Own_11", "type": "Own", "hop": 1, "tag": "o",
     "source": {"id": "Person_1", "type": "Person"}, "target": {"id": "Dragon_3", "type": "Dragon"},
     "properties": {"startDate": "1980-01-01"}},
    {"id": "Own_12", "type": "Own", "hop": 1, "tag": "o",
     "source": {"id": "Person_1", "type": "Person"}, "target": {"id": "Dragon_7", "type": "Dragon"},
     "properties": {"startDate": "1985-06-01"}}
  ]
}
```

(The ids and values above are illustrative.)

| Field | Meaning |
|---|---|
| `resultType` | always `subgraph` |
| `rows` | the matches this page read; a page with fewer rows than `pageSize` is the last |
| `nodes[]` | the distinct nodes: `id`, `type` (a node is its type and id: two types can share an id), `hop`, `tags` (the pattern variables it matched), `properties` (name → value, the properties the query returns) |
| `edges[]` | the distinct edges: `id`, `type`, `hop`, `tag` (the pattern variable), `source` and `target` (`{id, type}`: the stored direction, source to target), `properties` |
| order | nearest first: nodes and edges by `hop`, then `type`, then `id` |
| `hop` | the pattern distance from the pattern's first node: 0 for it, 1 for a node one relationship away, and so on. An edge's hop is that of its farther end. A node matched by two pattern variables keeps the smaller hop |

## Pages

Each page holds only the nodes and edges that no earlier page of the cursor sent, so the whole subgraph is the
pages put together. A page can therefore have rows but few or no new nodes. Page as with any cursor:
`POST /fuse/query/{id}/cursor/{id}/page` with a `pageSize`, until `rows` is less than the size asked for.

## Good to know

- `RETURN` decides what comes back, as with the `graph` cursor: a returned relationship whose end is not returned
  brings that end as a node with its id and type only, so no edge has a dangling end.
- The `graph` cursor also returns a graph, but in the row format (one assignment with every entity and
  relationship), without hops, and each page repeats everything found so far. After its last rows it repeats the whole graph once, then
  answers a page without rows (since 0.22, KNOWN_ISSUES Q104). Use `subgraph` for new clients.
- Traversal budgets (F26) are counted below the cursor, so they apply to it as to any other cursor type.
- MCP clients (ROADMAP F28) receive this shape as is.
- To order the nodes by how strongly they connect to the start nodes, add `rank` to the cursor request:
  [ranked-neighbourhoods.md](ranked-neighbourhoods.md) (F25).
