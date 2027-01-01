## Profiling a query: `?profile=true`

Add `profile=true` to a run or to `nextPageData` and the response carries a top-level `profile` field: for each step of
the chosen plan, the OpenSearch requests it sent, the hits, the time, and the planner's estimate against the number of
elements the step really produced. It answers "where did this query spend its requests?" without the slow log or
`/_stats`. Available from 0.15.0 (ROADMAP F3.1). Design: [F3_PROFILE.md](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/F3_PROFILE.md).
Schema: [profile.schema.json](../spec/profile.schema.json).

### Where it works

- `GET` and `POST` `/fuse/query/cypher/run`, `/fuse/query/v1/run`, `/fuse/query/sparql/run`,
  `/fuse/query/graphQL/run` and `/fuse/query/{lang}/run`;
- `GET /fuse/query/{queryId}/cursor/{cursorId}/nextPageData`.

The resource-style calls (`POST /fuse/query`, cursor and page creation) do not take it. `profile` defaults to `false`.
Any value other than `true` or `false` is a **400**. The rows are the same with the parameter on or off; the only
difference is the added `profile` field. Each call profiles only its own work (`/run`: translation, planning, the first
page; `nextPageData`: that page), and nothing is kept on the query resource. With the parameter off the cost is one
thread-local read per OpenSearch request. If the query fails, the error response still carries the profile collected
up to the failure.

```
curl -s -H 'Accept: application/json' -G 'http://localhost:8888/fuse/query/cypher/run' \
  --data-urlencode 'cypher=MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *' \
  --data-urlencode 'ontology=Dragons' --data-urlencode 'pageSize=100000' --data-urlencode 'profile=true'
```

### The fields

| Field | Meaning |
|---|---|
| `call` | `run` or `page` (`nextPageData`); a page has no `translateMs`, `rewriteMs`, `planMs` or `planner` |
| `translateMs`, `rewriteMs`, `planMs` | translating the query (for `shortestPath()` also its rungs), rewriting the AST, planning |
| `executeMs` | creating the cursor and the page: the traversal, its searches and building the rows |
| `rowsMs` | reading the page's data for the response (render time is not included; `renderElapsed` has it) |
| `planner` | the planner's own count requests (`requests` by kind, `ms`) |
| `steps[]` | one per plan op, in plan order: `step`, `asg` (`eNum`, `tag`, `kind`, `label`), `planOp`, `requests` (by kind), `hits`, `totalHits`, `ms`, `opensearchMs`, `estimate`, `actual`, `ratio` |
| `unattributed` | requests that could not be tied to a step (see below) |
| `materialized[]` | only with `fuse.materialized.enabled`: for each [materialized entity](components/IndexProvider.md#materialized-entities) of the ontology, also one the query doesn't name, the `index` that is read, its `status` and, when `finished`, `lastRun` (ISO 8601, UTC): the end of that run, so how old its data is, but for documents written during it. A failure's reason is on the admin's status call only. Looking it up is not counted in the requests or the times |
| `totals` | `requests`, `hits`, `ms`, `opensearchMs`: the sums over steps, planner and unattributed |

Request kinds are `search`, `scroll`, `clearScroll`, `msearch`, `count` (a search of size 0, the planner's estimates)
and `pit`. Get, index, bulk and admin requests are not counted. The unit is **requests sent**, not the shard-level
operations in `/_stats`: one search on a 5-shard index is 1 request here and 5 query operations there. `ms` is the
client-side time from send to parsed response; `opensearchMs` is OpenSearch's own `took`. `hits` is what OpenSearch
returned to the step, `totalHits` what matched before `size`, `actual` the distinct elements the step produced for the
rows, and `ratio` is `actual / estimate` (`null` when the estimate is 0 or when the step sent no request of its own,
such as an entity read off its relationship's documents).

### A real example

The query `MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *` on the Dragons sample, run by the
Docker e2e suite in CI (the `profile_check` in `docker/e2e/doc_queries.py`, pull request #314, 2026-12-08). The suite
prints a summary per query rather than the whole JSON, so only these values are measured; the timings and the planner's
estimates were not printed and are not shown:

| step | `asg` tag | plan op | requests | `actual` |
|---|---|---|---:|---:|
| 1 | `p` (Person) | entity | 1 `search` | 100 |
| 2 | `o` (Own) | relationship | 1 `search` | 195 |
| 3 | `d` (Dragon) | entity | 1 `search` | 65 |

`totals`: 3 requests, 360 hits (100 + 195 + 65), `opensearchMs` 4; `unattributed` is empty. OpenSearch counted 9 shard-level
query operations for those 3 requests, which is why `/_stats` alone cannot tell you the request count.
The other two checked queries, `Match (d:Dragon) return *` (1 request, 1,000 hits) and
`MATCH (p:Person)-[k:Know]->(f:Person) WHERE p.name = 'Ned' RETURN *` (1 request on the `p` step, 0 hits: nothing matched, so
the relationship and the second person send no request), read the same way.

The shape of one step, with the types in place of values (the full example, with timings, is in the
[design note](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/F3_PROFILE.md), where its numbers are marked illustrative):

```json
{ "step": 2,
  "asg": { "eNum": 2, "tag": "o", "kind": "Rel", "label": "Own" },
  "planOp": "RelationOp(Asg(Rel(2)))",
  "requests": { "search": 1 },
  "hits": "<number>", "totalHits": "<number>", "ms": "<number>", "opensearchMs": "<number>",
  "estimate": "<number>", "actual": 195, "ratio": "<number or null>" }
```

A [count, sum, avg, min or max over one node](../tutorial/sample/dragons/cypher-count.md#who-counts-opensearch-or-the-engine) that OpenSearch computes is one `count`
request on the node's step: `totalHits` is the nodes counted, and `hits` and `actual` are 0 because no document is read.

### What is `unattributed` today

`unattributed` holds every counted request that is not the planner's and was not sent while an attributed controller's
search ran. In 0.15.0, per-step attribution covers the discrete controllers of the standard path: an entity's search
(including a derived entity read through `DerivedVertexSearch`), a relationship's search, and the entity filter after a
relationship. Everything else lands in `unattributed`:

- the **reduce (count) steps** (`DiscreteElementReduceController`), including their `DerivedVertexSearch` calls;
- **requests sent outside a controller search**: resource store reads and writes on `fuse_system`
  (`fuse.resources.durable`), saved-results and projection reads, PIT open and close, and the
  search for no rows that keeps a PIT open (Q170; its kind is `count`);
- searches whose traversal step and the step after it have no label, and labels that match no entity or relationship
  op of the plan (such as a join or go-to);
- **everything**, when the query has no plan of its own: **parameterized and composite queries**.

`totals` still adds up in every case, because `unattributed` is part of it. On the playground's standard Cypher
queries (one pattern, typed entities) it is expected to be empty. **F3.2** (ROADMAP) extends the attribution to the
derived-vertex and reduce steps, and adds `inner[]`, one profile per inner query of composite
and parameterized queries and per `shortestPath()` rung.

### Reading it

The [benchmark page](../benchmark.md#where-a-query-spends-its-requests-profiletrue) shows how to use it to find where a
query spends its requests.
