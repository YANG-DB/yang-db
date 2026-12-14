# Ranked neighbourhoods: order what a query reached by how strongly it connects to the start

The [`subgraph` cursor](subgraph-cursor.md) returns the distinct nodes and edges a query matched, nearest first. With
a **`rank`** field on its request, it also gives each node a **`score`**: how strongly the node connects to the
pattern's start nodes through the edges the query read. Nodes then come back best first, and `topK` keeps only the
best. This is the ranking step of a GraphRAG retrieval: find start nodes (for example with `knn`, F16), expand them
with a pattern, and send the strongest neighbours to the model first. (ROADMAP F25, release 0.17.0.)

## Run it

`rank` goes on the cursor request of `POST /fuse/query` or `POST /fuse/query/cypher`:

```bash
curl -s -X POST localhost:8888/fuse/query/cypher -H 'Content-Type: application/json' -d '{
  "id": "ranked", "name": "ranked", "ontology": "Dragons",
  "query": "MATCH (p:Person)-[o:Own]->(d:Dragon)-[f:Fire]->(t:Dragon) WHERE p.name STARTS WITH '\''N'\'' RETURN *",
  "createCursorRequest": {"cursorType": "subgraph", "createPageRequest": {"pageSize": 100000},
                          "rank": {"decay": 0.5, "weightProperty": "temperature", "topK": 20}}}'
```

| Field | Meaning | Default |
|---|---|---|
| `decay` | what one hop multiplies the score by: a number above 0 and at most 1 | 0.5 |
| `weightProperty` | an edge property whose number also multiplies the score along that edge; the query must return it (`RETURN *` does) | none: every edge weighs 1 |
| `topK` | keep only the best `topK` new nodes of each page, and the edges between nodes that are kept | none: keep all |

`"rank": {}` ranks with the defaults. Without `rank`, the cursor's output is exactly as before: no `score`, nearest
first. A bad value (a `decay` of 0, below 0 or above 1; a `topK` below 1; an empty `weightProperty`) is refused with
HTTP 400 and a message naming the field, before the query runs.

## How the score is computed

**Spreading activation over the subgraph the query reached, and nothing else:**

1. Each start node (hop 0: the pattern's first node) has score 1.
2. Activation flows outward along each edge the query read, from the end nearer the start to the farther end (by
   `hop`). Crossing an edge multiplies it by `decay` and by the edge's weight.
3. A node's score is the sum over every path that reaches it that way: two edges between the same pair of nodes are
   two paths, and a node reached from two start nodes adds both.

So a node one hop from one start node, over an edge of weight 1, scores `decay`; a node two hops away over weights
`w1` and `w2` scores `decay² × w1 × w2`; a node that two start nodes reach in one hop scores `2 × decay`.

Worked example, with `decay` 0.5 and `weightProperty` `strength`:

```
p1 (start) --strength 2--> d1 --strength 1--> t1
p2 (start) --strength 1--> d1
p1 (start) --strength 1--> d2 --strength 4--> t1
```

- `p1`, `p2`: 1 each.
- `d1`: 0.5 × 2 × 1 (from `p1`) + 0.5 × 1 × 1 (from `p2`) = 1.5.
- `d2`: 0.5 × 1 × 1 = 0.5.
- `t1`: 0.5 × 1 × 1.5 (from `d1`) + 0.5 × 4 × 0.5 (from `d2`) = 1.75.

Order: `t1` (1.75), `d1` (1.5), `p1`, `p2` (1), `d2` (0.5).

Details:
- **Order:** by `score`, highest first; ties by `hop`, then `type`, then `id`, as without `rank`. Edges keep their
  usual order and have no score.
- **Weights:** a numeric value, or a string that reads as a number, is the weight. An edge without the property, or
  with a value that is not a number, weighs 1. A negative weight counts as 0.
- **Edges that carry nothing:** an edge between two nodes at the same hop (for example a dragon reached as both `d`
  and `t`: it keeps the smaller hop) does not pass activation. A node no activation reaches scores 0.
- **Pages:** scores count everything the cursor has read so far, and each page orders only its new nodes. A node
  sent on an early page keeps the score it had then. For one complete ranking, read the neighbourhood in one page
  (a `pageSize` at least the number of matches). `topK` applies to each page.
- **topK:** a node left out is never sent later, and an edge is left out when one of its ends is, so the pages put
  together are still a subgraph with no dangling edge.

## Cost and limits

- **No extra requests:** the score is computed in the engine from the rows the traversal already read. It adds no
  OpenSearch request and keeps no state beyond the cursor.
- **Budgets (F26) still apply:** they are counted below the cursor. Over budget with `onBreach: fail` the call is
  refused as without `rank`; with `truncate` the scores cover what was read before the cut, and the page says
  `truncated`.
- **Memory:** a ranked cursor keeps the node hops and the edges it has read (ids and weights), for the cursor's life.
  The budgets bound it.
- **One `MATCH` pattern** (Q35): the hops, and so the direction activation flows, come from the pattern's shape.
- **Not in this release:** personalized PageRank over the reached subgraph (the other option F25 names); seeding the
  start nodes with their `knn` score instead of 1 (F34.4b); a `rank` parameter on the `GET .../run` routes and on the
  MCP server (F28). These scores rank structure only; whether they improve GraphRAG answers has not been measured.
- **Difference from F11:** F11 is a global score computed in a batch job; this score is per query, over what the query
  reached.
