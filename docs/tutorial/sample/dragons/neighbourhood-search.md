# Search and aggregate inside a neighbourhood

"The dragons owned by the people Brandon knows, whose name mentions *Vermithrax*." "What colours are the dragons
around this person?" Both questions have two parts: a **traversal** that says which nodes are in the neighbourhood,
and a **search** (text, vector or aggregation) over those nodes only. The **`neighbourhood`** cursor does both: it
runs the query's pattern, collects the distinct ids of one pattern variable, and sends one ordinary OpenSearch
search on that type's index with those ids as a filter. (ROADMAP F29, release 0.17.0.)

## Run it

Use the cursor of `POST /fuse/query/cypher` (or `POST /fuse/query` for a V1 query). The `tag` is the pattern variable
whose nodes form the neighbourhood; it must be a typed node that the query returns (`RETURN *` or `RETURN d`).

```bash
curl -s -XPOST localhost:8888/fuse/query/cypher -H 'Content-Type: application/json' -d '{
  "ontology": "Dragons",
  "query": "MATCH (a:Person)-[k:Know]->(b:Person)-[o:Own]->(d:Dragon) WHERE a.name = '\''Braden Heaney'\'' RETURN d",
  "createCursorRequest": {
    "cursorType": "neighbourhood",
    "tag": "d",
    "text": {"field": "name", "query": "Vermithrax"},
    "aggregate": {"field": "color", "size": 10},
    "createPageRequest": {"pageSize": 20}}}'
```

| Field | Meaning |
|---|---|
| `tag` | required: the pattern variable whose reached nodes are the neighbourhood (a node with one type, returned by the query) |
| `text` | optional: `{"field": "name", "query": "..."}` is a `match` on that property (analysed text, scored); without `field`, `query` is a `query_string` over every field |
| `knn` | optional: `{"field": "embedding", "vector": [...], "k": 5}`, the k nearest among the neighbourhood (the field is a `knn_vector`, see F16) |
| `aggregate` | optional: `{"field": "color", "size": 10}`: the field's most frequent values (`size` 1 to 1000, default 10; a text property counts its `keyword` sub-field) and, for a number, its count, min, max, average and sum |
| `maxIds` | optional: lowers the engine's cap on the number of distinct ids put in the filter (see below) |
| `budget` | optional: the traversal budgets (F26), as for every cursor |
| `createPageRequest.pageSize` | the number of hits to return (at most 10,000); with `knn` the hits are the k nearest |

`text` and `knn` can't be combined (hybrid scoring is not done), nor `knn` and `aggregate`; `aggregate` goes with
`text`, or alone. With neither `text` nor `knn` the hits are the neighbourhood's nodes themselves, unscored.

## What it returns

```json
{
  "resultType": "neighbourhood",
  "tag": "d", "type": "Dragon",
  "reached": 7,
  "total": 1,
  "hits": [{"id": "1", "score": 2.3, "properties": {"name": "Evert Vermithrax", "color": "BLUE", "power": 12}}],
  "aggregation": {"field": "color", "values": [{"value": "BLUE", "count": 1}]}
}
```

(The ids and values above are illustrative.)

| Field | Meaning |
|---|---|
| `reached` | the distinct nodes the traversal reached under `tag`: the size of the filter. A node reached on several paths counts once |
| `total` | the nodes of the neighbourhood that match the search (all of them without `text`/`knn`); with `knn`, the hits returned |
| `hits[]` | `id`, `score` (null when unscored), `properties` (the document's fields; the knn vector is left out) |
| `aggregation` | with `aggregate`: `values[] {value, count}`, most frequent first, and `stats {count, min, max, avg, sum}` for a number field |
| `truncated` | present when a cap cut the neighbourhood short (`onBreach: truncate`), as in F26 |

The whole answer comes in the first page. Later pages of the cursor are empty.

## Bounds

- **Traversal budgets (F26)** apply to the traversal as to any cursor: `maxNodes`, `maxFrontier`,
  `maxEdgesPerNode`, `maxPaths`, `timeoutMs`, and `onBreach`.
- **The filter size**: the number of distinct ids put in the filter is capped by `fuse.neighbourhood.maxIds`
  (default **10,000**; the engine accepts at most 65,536, OpenSearch's default limit on the terms of one query). A
  request's `maxIds` lowers it, never raises it. Past the cap, with `onBreach: fail` (the default) the call is refused
  (422, on the page route and the routes that fetch a first page) naming `maxIds` and the tag; with `onBreach: truncate` the search runs on the first `maxIds`
  ids the traversal reached and the result says `truncated: {"budget": "maxIds", "limit": ..., "hop": "<tag>"}`.
- **Bad input** (no `tag`, a tag that isn't in the pattern, isn't a typed node or isn't returned, `text` with `knn`,
  `knn` with `aggregate`, a property the type doesn't have, `k`, `size` or `maxIds` out of range) is refused with 400
  when the cursor is created (`POST /fuse/query`, `POST /fuse/query/cypher`, `POST /fuse/query/{id}/cursor`).

## What it costs

One traversal (the same reads as a `paths` cursor over the pattern) and one OpenSearch search on the tag's index,
with the reached ids as an `ids` filter. A neighbourhood with no nodes sends no search. Nothing here was measured:
the traversal's cost is that of the pattern, and the search's grows with the number of ids in the filter.

## Good to know

- Text filters inside the pattern (`WHERE search.match(d.name, '...')`, F34) already restrict the rows of a pattern.
  The neighbourhood cursor adds what a pattern can't: a ranked list of the neighbourhood's nodes, the k nearest
  vectors among them (F16 `knn` only finds the pattern's starting nodes), and facets over them.
- One `MATCH` clause, as everywhere in 0.17.0 (Q35).
- The cursor reads the whole neighbourhood before it searches, so a large neighbourhood is bounded by `maxIds` and
  the budgets above, not by the page size.
