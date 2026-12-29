# Traversal budgets: stop a query before it overloads the cluster

A hop through a node with millions of relationships can read millions of documents. A **traversal budget** caps
what one cursor's traversal may read. When the traversal passes a cap it either fails at once with an error naming
the cap and the hop, or stops and returns what it found, flagged `truncated`. (ROADMAP F26, release 0.17.0.)

## The five budgets

| Budget | What is counted | Counted over |
|---|---|---|
| `maxNodes` | the nodes the traversal reaches: the starting nodes, plus the far end of every relationship it follows (a node reached twice counts twice) | the cursor (all its pages); for a plain scan, each page (since 0.20.0, see below) |
| `maxFrontier` | the nodes one hop expands (the hop's frontier); the levels of a variable-length relationship `[:T*n..m]` are one hop, so their frontiers add up | the cursor, per hop |
| `maxEdgesPerNode` | the relationships one hop follows from a single node | the cursor, per hop and node |
| `maxPaths` | the partial paths a variable-length relationship `[:T*n..m]` (F2.2, 0.19.0) holds at one level, after paths that use a relationship twice are dropped | the cursor, per hop and level |
| `timeoutMs` | the time one page call spends in the traversal | each page call |

**A plain scan** (one typed node and no relationship, filtered or not, such as `MATCH (h:Horse) RETURN h`) follows no hop,
so there is no fan-out for `maxNodes` to bound. Since 0.20.0 its nodes count per page, so a paged read of a type of any
size is not refused, and a page of more nodes than `maxNodes` still is. A projection counts each page it reads too.
Everything else adds up over the cursor as before: a pattern with a relationship, a node without a type, a `UNION`, and any
query read with a `graph` cursor, whose page is the whole graph so far. A `graphHierarchy` cursor, whose page is only the
graph of its own matches, counts a plain scan per page since 0.22.0 (KNOWN_ISSUES Q106); name the scanned node in its
`countTags`, or one page reads every row. A cursor that reads everything in one page
call (`count` when it has to read rows, `neighbourhood`) counts all of it. (KNOWN_ISSUES Q68.)

They are counted where a hop reads from OpenSearch, on the results as they are read: a hop that passes a cap stops
reading (no further scroll pages are fetched), and counting adds no request. `maxPaths` is counted as each level keeps
a path, so a long pattern stops at the level that grows too wide.

## Defaults: the engine's caps

The engine's configuration (`application.conf`) sets the caps. A cap that is unset, or 0, is not checked, except
`maxPaths`: unset, it is 100,000 (a starting value, not measured on a domain); 0 turns it off. What it costs and what it
prevents on one local node: [the measurements](../../../benchmarks/MAXPATHS_COST.md).

```hocon
fuse.traversal.budget.maxNodes = 5000000
fuse.traversal.budget.maxFrontier = 1000000
fuse.traversal.budget.maxEdgesPerNode = 100000
fuse.traversal.budget.maxPaths = 100000      # the engine's default when unset
fuse.traversal.budget.timeoutMs = 600000
fuse.traversal.budget.onBreach = fail        # or truncate
```

These are the values in the Docker image's configuration. For a managed domain, see the recommended values in the
[AWS guide](../../../deploy/aws.md#traversal-budgets).

## Lower them for one query

A cursor request takes a `budget`. Each value lowers the engine's cap; a value above the cap is ignored and the
cap applies, so a request can never raise it.

```bash
curl -s -XPOST localhost:8888/fuse/query -H 'Content-Type: application/json' -d '{
  "id": "owners", "name": "owners", "ontology": "Dragons",
  "query": {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]},
  "createCursorRequest": {
    "cursorType": "paths",
    "budget": {"maxNodes": 3, "maxEdgesPerNode": 100, "timeoutMs": 5000, "onBreach": "fail"},
    "createPageRequest": {"pageSize": 100}}}'
```

| Field | Meaning |
|---|---|
| `maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `maxPaths`, `timeoutMs` | as in the table above; left out = the engine's cap |
| `onBreach` | `fail` (the default, unless the engine sets `truncate`): refuse the call. `truncate`: stop the traversal and return what was found |

Every cursor type takes a budget: `paths`, `forwardPaths`, `graph`, `count`, `csv`, `projection` and
the others.

With the [Python client](../../../info/python-client.md) the same request is a `Budget` on a `Cursor`:

<!-- docs-test: budget_truncated_run -->
```python
from yangdb import Budget, Cursor, YangDB

db = YangDB("http://localhost:8888")
owners = {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}
cursor = Cursor.paths(budget=Budget(max_nodes=3, max_edges_per_node=100, timeout_ms=5000, on_breach="truncate"))
res = db.v1(owners, cursor=cursor, page_size=100)
print(res.first.truncated, res.first.data.get("truncated"))
```

## When a budget runs out

With `onBreach: fail` the call is refused with HTTP **422** (Unprocessable Entity) on every route that reads a page,
and the error names the budget, its limit and the hop:

| Route | Status | Where the text is |
|---|---|---|
| `POST /fuse/query`, `POST /fuse/query/cypher` (and the other `POST /fuse/query/{language}`) with a `createCursorRequest` that asks for a page | 422 | `data.error.errorDescription` |
| `GET` or `POST /fuse/query/cypher/run`, `/fuse/query/{language}/run`, `POST /fuse/query/v1/run` | 422 | `data.errorDescription` |
| `POST /fuse/query/{id}/cursor/{id}/page` | 422 | the response's `error` |
| `GET /fuse/query/{id}/cursor/{id}/nextPageData` (a later page) | 422 | `data.error.errorDescription` |

The refusal is the caller's (the request asked for less than the query needs), so it is a 4xx, not a 500; a 500 still
means the engine failed. (Until the fix of KNOWN_ISSUES Q53, during 0.17.0, the create and `/run` routes answered 500
and `POST /fuse/query/v1/run` answered 201 with the error in its body; until the fix of Q55, in 0.17.1, `nextPageData`
answered 200 with the error in its body.)

```
traversal budget exceeded: maxNodes=3 at hop 'A'. Narrow the pattern, raise the budget up to the engine's cap
(fuse.traversal.budget.maxNodes), or ask for a truncated result with createCursorRequest.budget.onBreach=truncate
```

With the Python client a refused budget is a `BudgetExceeded` with `budget`, `limit` and `hop` (read from the fields on
engine 0.18.0 and later, from the text before):

<!-- docs-test: budget_refused_run -->
```python
from yangdb import BudgetExceeded

try:
    db.v1(owners, cursor=Cursor.paths(budget=Budget(max_nodes=3, on_breach="fail")), page_size=100)
except BudgetExceeded as exc:
    print(exc.budget, exc.limit, exc.hop)       # maxNodes 3 A
```

The hop is the pattern tag of the step that ran out: the relationship's tag for a hop, the node's tag for the
starting nodes.

Next to the text, the error also names the budget, its limit and the hop as fields, so a client need not parse the
text: `"budget": "maxNodes", "limit": 3, "hop": "A"` in the object that holds `errorDescription` (on the page route,
next to the exception's `message`). A neighbourhood too large (`maxIds`) has `limit` and `hop` only.

With `onBreach: truncate` the page holds the rows found before the budget ran out, and the result says which budget
cut it short:

```json
{"resultType": "assignments", "truncated": {"budget": "maxNodes", "limit": 3, "hop": "A"}, "assignments": [ ... ]}
```

A truncated cursor is finished: its later pages are empty, and they carry the same `truncated` field. (The flag of a lowered
`LIMIT`, `limitCap` below, comes with the last page.)

## Budgets on a variable-length query

A variable-length relationship `[:T*n..m]` ([syntax](cypher-return.md#variable-length-paths)) is one hop that
repeats once per level, so all five budgets apply to it. Three points differ from a fixed pattern:

- `maxNodes` is cumulative over the cursor: the nodes of every level and every page add up. The engine ships
  `maxNodes = 5000000`, so a traversal of more nodes than that needs a raised cap (only a plain scan counts per page).
- `maxFrontier` adds up the frontiers of all the levels of the relationship (one hop), over the cursor.
- `maxPaths` counts the partial paths held at one level, after the paths that reuse a relationship are dropped, per hop
  and level; a long pattern stops at the level that grows too wide.

A `maxFrontier` breach with `onBreach: fail` is refused (422) since 0.19.0 (KNOWN_ISSUES Q67), for every query, not only variable-length ones. Older engines answered 201
with rows missing and no flag, so on an older engine treat `maxFrontier` as a silent cap.

What each cursor answers, for the query
`MATCH (a:Person)-[:Know*1..3]-(b:Person) WHERE a.name = 'Braden Heaney' RETURN *` on the tutorial data, with each budget
at 50 (the e2e's setting, run on a local engine; not run on a domain). The check names are the cases of the Docker e2e `variable_length_check` (**E**) and the tests of
`VariableLengthTraversalTest` (**IT**). **fail** is HTTP 422 naming the budget and the hop; **truncate** is HTTP 201 with
part of the paths and the `truncated` flag naming the budget.

| Cursor | maxNodes | maxFrontier | maxPaths | Paging |
|---|---|---|---|---|
| `paths` | fail 422 (E); truncate 201, part of the paths, flag `maxNodes` (E) | fail 422 (E); truncate 201, part, flag `maxFrontier` (E) | fail 422 (E, IT); truncate 201, part, flag `maxPaths` (E, IT) | Every path once across the pages (E, IT). Under `maxPaths`: fail is refused on the first page, even with a page size of 1 (E, IT); truncate flags every page and returns no path twice (E, IT). Under `maxNodes` and `maxFrontier`: not measured |
| `forwardPaths` | fail 422, truncate 201 with part and flag (E) | same (E) | same (E) | pages as for `paths` (E); the `IT` tests are on `paths` only; under `maxNodes` and `maxFrontier`: not measured |
| `graph` | fail 422 (E); truncate 201, one graph of part of the paths' relationships, flag (E) | fail 422 (E); truncate 201, part, flag (E) | fail 422 (E); truncate 201, part, flag (E) | Each page answers the graph so far, which grows to exactly the paths' elements (E). `maxPaths` fail: 422 on the first page (E). Under `maxNodes` and `maxFrontier`, and truncate paging: not measured |
| `count` | fail 422 (E); truncate 201, a count below the full one, flag (E) | fail 422 (E); truncate 201, a lower count, flag (E) | fail 422 (E); truncate 201, a lower count, flag (E) | The first page counts every path whatever the page size; later pages carry no count (E). `maxPaths` fail: 422 on the first page (E). Under `maxNodes` and `maxFrontier`, and truncate paging: not measured |
| `csv` | fail 422 (E); truncate 201, fewer lines, flag (E) | fail 422 (E); truncate 201, fewer lines, flag (E) | fail 422 (E); truncate 201, fewer lines, flag (E) | One line per path across the pages (E). Under `maxPaths`: fail is refused on the first page; truncate flags every page (E). Under `maxNodes` and `maxFrontier`: not measured |
| `projection`, `subgraph`, `neighbourhood` | refused, HTTP 400 "the projection cursor is not supported with variable-length relationships" (the cursor's name in the message), before any budget applies (E) | same | same | not applicable |

Which paths a truncated answer keeps depends on the search order, so the e2e compares them with the oracle (a subset, none
twice), not with a fixed list. The projection, subgraph and neighbourhood refusals were also measured by hand (no check named) for every
budget and `onBreach` combination: all 400.

## A count in Cypher

A [`RETURN` with an aggregate](cypher-count.md#when-a-limit-is-hit-a-partial-answer) reads all its matches in the first page call, so the
budgets apply to that one call (`maxNodes` still counts per page of 1,000 matches for a plain scan of one type). Without `onBreach` in the request it answers a partial, flagged count, even when the
engine's `fuse.traversal.budget.onBreach` is `fail`; its `truncated` also has `effect` and `alternatives`. With
`onBreach: fail` in the request it is refused with 422, like the others.

## Good to know

- The planner's count requests (to choose a plan) are not counted; only the traversal is.
- One more engine limit answers the same way: a step with no limit of its own reads at most
  `opensearch.default_search_size` rows (10,000,000 by default) per search. Past it the call is refused with 422 (`fail`)
  or cut short with `"truncated": {"budget": "scanLimit", ...}` (`truncate`); before 0.19.0 it stopped there with no
  flag (KNOWN_ISSUES Q69).
- A `LIMIT` above `opensearch.max_search_size` (1,000,000,000 by default; with `ORDER BY search.score(n)` at most 10,000)
  is lowered to it. When that leaves rows out, the cursor's last page (the one that found fewer rows than asked for; a `graph` page is one row whatever it found) is flagged
  `"truncated": {"budget": "limitCap", ...}`, whatever `onBreach` says: it is never refused. Before 0.20.0 there was no flag (KNOWN_ISSUES Q73).
- A `projection` cursor with `"async": true` saves its rows on a background thread under the same budget (since 0.20.0; before,
  no budget applied and a scan past `opensearch.default_search_size` always failed, KNOWN_ISSUES Q72). No call waits for it, so
  `timeoutMs` applies to each page it reads, not to the whole save. A breach ends the
  [progress record](../../../info/api.md) `failed`, with the text above as its `error`, or with `truncate` `done` with the
  `truncated` field.
- The budget is checked by the discrete controllers the service uses (`M1ElasticUniGraphProvider`); the older
  promise controllers are not counted.
