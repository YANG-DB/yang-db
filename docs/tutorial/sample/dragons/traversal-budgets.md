# Traversal budgets: stop a query before it overloads the cluster

A hop through a node with millions of relationships can read millions of documents. A **traversal budget** caps
what one cursor's traversal may read. When the traversal passes a cap it either fails at once with an error naming
the cap and the hop, or stops and returns what it found, flagged `truncated`. (ROADMAP F26, release 0.17.0.)

## The four budgets

| Budget | What is counted | Counted over |
|---|---|---|
| `maxNodes` | the nodes the traversal reaches: the starting nodes, plus the far end of every relationship it follows (a node reached twice counts twice) | the cursor (all its pages) |
| `maxFrontier` | the nodes one hop expands (the hop's frontier) | the cursor, per hop |
| `maxEdgesPerNode` | the relationships one hop follows from a single node | the cursor, per hop and node |
| `timeoutMs` | the time one page call spends in the traversal | each page call |

They are counted where a hop reads from OpenSearch, on the results as they are read: a hop that passes a cap stops
reading (no further scroll pages are fetched), and counting adds no request.

## Defaults: the engine's caps

The engine's configuration (`application.conf`) sets the caps. A cap that is unset, or 0, is not checked.

```hocon
fuse.traversal.budget.maxNodes = 5000000
fuse.traversal.budget.maxFrontier = 1000000
fuse.traversal.budget.maxEdgesPerNode = 100000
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
| `maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `timeoutMs` | as in the table above; left out = the engine's cap |
| `onBreach` | `fail` (the default, unless the engine sets `truncate`): refuse the call. `truncate`: stop the traversal and return what was found |

Every cursor type takes a budget: `paths`, `forwardPaths`, `graph`, `count`, `csv`, `projection` and
the others.

## When a budget runs out

With `onBreach: fail` the call is refused. On `POST /fuse/query/{id}/cursor/{id}/page` the status is
**422** and the error names the budget, its limit and the hop; on the `/run` routes and `POST /fuse/query` the same
text is in the response's error:

```
traversal budget exceeded: maxNodes=3 at hop 'A'. Narrow the pattern, raise the budget up to the engine's cap
(fuse.traversal.budget.maxNodes), or ask for a truncated result with createCursorRequest.budget.onBreach=truncate
```

The hop is the pattern tag of the step that ran out: the relationship's tag for a hop, the node's tag for the
starting nodes.

With `onBreach: truncate` the page holds the rows found before the budget ran out, and the result says which budget
cut it short:

```json
{"resultType": "assignments", "truncated": {"budget": "maxNodes", "limit": 3, "hop": "A"}, "assignments": [ ... ]}
```

A truncated cursor is finished: its later pages are empty, and they carry the same `truncated` field.

## Good to know

- The planner's count requests (to choose a plan) are not counted; only the traversal is.
- A `projection` cursor with `"async": true` saves its rows on a background thread, which the budget does not follow
  yet; a blocking projection is counted.
- The budget is checked by the discrete controllers the service uses (`M1ElasticUniGraphProvider`); the older
  promise controllers are not counted.
