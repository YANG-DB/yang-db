# F3: per-query profiling with `?profile=true` (design note)

Status: **agreed**, 2026-12-07: the user chose all four recommended options below. Target release **0.15.0**. See
[ROADMAP F3](ROADMAP.md), [Phase 7 / 7.12](ROADMAP.md), [the benchmark](../benchmark.md) and
[week plan A2/A5](agents/WEEK_PLAN.md).

## The problem

Phase 7 learned where a query's time goes from the outside: the OpenSearch search slow log, `GET /_stats` around a run,
the response's `elapsed` and `renderElapsed`, and Java Flight Recorder (7.12). A user can't do that per query. F3
puts the same numbers into the response, per step, as Gremlin's `profile()` does: how many OpenSearch requests each
step made, the hits, the time, and the planner's estimate against the actual count.

What exists today (2026-12-07):
- **Response timing:** `ContentResponse.elapsed` (set in `LoggingControllerBase`) and `renderElapsed`
  (`LoggingJacksonRenderer`, patched into the bytes after rendering).
- **The OpenSearch client chain:** every search, scroll and multi-search goes through the `Client` bound in
  `ExecutorModule` (`TimeoutClientAdvisor`, then `LoggingClient` with dropwizard timers). These are process-wide
  metrics, not per query. Unipop's `SearchBuilder`, `SearchHitScrollIterable` and `DerivedVertexSearch` call that
  client; so do the projection and resource stores.
- **Step identity:** each unipop search carries a `StepDescriptor` (unipop-core): the TinkerPop step, its labels
  (the ASG tags the M1 plan translator sets) and an optional `MutableMetrics`. Unipop also has a `Profiler`
  (`Noop` / real). The engine doesn't use either today.
- **Planner estimates:** the chosen `PlanWithCost<Plan, PlanDetailedCost>` is kept on the `QueryResource`
  (`getExecutionPlan()`). `PlanDetailedCost.planStepCosts` holds, per plan op, a `CountEstimatesCost`: the `cost` and
  a stack of `countEstimates`.
- **`PlanTraceOptions`** on `CreateQueryRequest` trace the planner's search into the log. They are not a response
  feature and stay as they are.
- **The benchmark** counts shard-level operations from `/_stats`. That is not the same unit as requests: one search
  on a 5-shard index counts 5 query ops plus fetch ops. F3 counts **requests sent** and reports OpenSearch's own
  `took` next to the client-side time.

## Decisions

### 1. The contract

- **`profile=true`** is a query parameter on `GET` and `POST`, defaulting to `false`, on:
  - every `/fuse/query/{cypher,v1,sparql}/run` route (and the GraphQL run route, under the same rule);
  - `GET /fuse/query/{queryId}/{cursorId}/nextPageData`.
- **Each call profiles only its own work.** `/run` covers translation, rewrite, planning, the first page and its
  rows. `nextPageData` covers that page's searches and rows. Nothing is kept on the query resource, so a profile
  costs no memory after its response.
- The resource-style create calls (`POST /fuse/query`, cursor and page creation) don't take the parameter in F3.
  Their `/run` equivalents do (decision 3).
- **The rows are the same** with the parameter on or off, byte for byte, except for the added `profile` field.
- **On an error,** the error response still carries the profile collected up to the failure (a timeout shows which
  step was running).
- Unknown values (`profile=yes`) are a 400, like other bad parameters.

### 2. What is counted, per step

A **step** is one plan op of the chosen plan (`EntityOp`, `RelationOp`, a filter op), named by its ASG element. Per
step:

| Field | Meaning | Source |
|---|---|---|
| `step` | the op's position in the plan (1-based) | the plan |
| `asg` | `{eNum, tag, kind, label}`, e.g. `{3, "d", "ETyped", "Dragon"}` | the plan op's ASG element |
| `planOp` | the op's plan text, e.g. `EntityOp(Asg(ETyped(3)))` | `PlanDescriptor` |
| `requests` | OpenSearch requests sent, by kind: `search`, `scroll`, `clearScroll`, `msearch`, `count`, `pit` | the client hook |
| `hits` | documents OpenSearch returned to this step (sum of `hits.length`) | the client hook |
| `totalHits` | sum of `hits.total` of its searches (what matched, before `size`) | the client hook |
| `ms` | client-side wall time in this step's requests (send to parsed response) | the client hook |
| `opensearchMs` | sum of OpenSearch's `took` for those requests | the response |
| `estimate` | the planner's count estimate for the op: the top of `countEstimates` | `PlanDetailedCost` |
| `actual` | elements the step produced for the rows (distinct ids) | the step's search results |
| `ratio` | `actual / estimate`, or `null` when the estimate is 0 | computed |

At the query level:
- `translateMs`, `rewriteMs`, `planMs`, `executeMs` and `rowsMs` (assembling rows from the traversal);
- `planner`: the count requests the planner sent, and their `ms`;
- `totals`: the sums over steps plus planner plus `unattributed`, so the e2e check can match them;
- `unattributed`: requests that could not be tied to a step (store reads, PIT open and close). It must be 0 for the
  standard Cypher queries; the e2e check asserts it.

Render time is not in the profile, because the profile is part of what is rendered. `renderElapsed` stays where it is.

### 3. Where the counters hook in, and zero overhead when off

- **A `ProfileScope`** holds the profile of one call. The service opens it in the route when `profile=true`; it is
  absent otherwise. It is found through a static `ThreadLocal` set around the call (A5 checks that unipop runs a
  page's searches on the calling thread. If any run elsewhere, the scope travels on the `StepDescriptor` /
  controller context instead).
- **A `ProfilingClient`** decorator is added to the `Client` chain in `ExecutorModule`, outside `TimeoutClientAdvisor`.
  Each search, scroll, multi-search, count and clear does one thing first: `ProfileScope.current()`. If that is
  `null`, it calls the delegate directly. When on, it times the request and reads `took`, `hits` and `hits.total`
  from the response. With async listeners, it records when the response arrives.
- **Step attribution:** the unipop controllers that search (`DiscreteElementVertexController`, the edge and promise
  controllers, `DerivedVertexSearch`) set the scope's current step from `searchQuery.getStepDescriptor()` labels
  around their search, only when a scope exists. Labels map to ASG tags, and tags to plan ops.
- **Planner requests** are attributed to `planner`, because they are sent while the scope's phase is `plan`.
- **Estimates** are joined at the end of the call from `QueryResource.getExecutionPlan()`, so the planner itself is
  not touched.
- **`actual`** is counted in the same controllers as distinct element ids, only when a scope exists.
- **Off means:** one `ThreadLocal` read per OpenSearch request and per controller search, no allocation, no
  timing calls. The benchmark's OpenSearch ops and latency must be unchanged (A5 acceptance). The dropwizard metrics
  in `LoggingClient` are not touched (F15 is lane C).

### 4. Response shape

The profile is a new top-level field `profile` of `ContentResponse`, omitted when null (the class is
`NON_DEFAULT` already), so existing clients see no change. Example, `MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE
p.name = 'Ned' RETURN *` on `/fuse/query/cypher/run?profile=true` (illustrative numbers):

```json
{
  "requestId": "…", "elapsed": 61, "renderElapsed": 4,
  "data": { "…": "the usual rows, unchanged" },
  "profile": {
    "version": 1,
    "call": "run",
    "queryId": "q-…", "cursorId": "1", "pageId": "1",
    "translateMs": 2.1, "rewriteMs": 0.6, "planMs": 3.4, "executeMs": 38.0, "rowsMs": 9.2,
    "planner": { "requests": { "count": 3 }, "ms": 2.2 },
    "steps": [
      { "step": 1, "asg": { "eNum": 1, "tag": "p", "kind": "ETyped", "label": "Person" },
        "planOp": "EntityOp(Asg(ETyped(1)))",
        "requests": { "search": 1 }, "hits": 1, "totalHits": 1, "ms": 4.1, "opensearchMs": 1,
        "estimate": 1.0, "actual": 1, "ratio": 1.0 },
      { "step": 2, "asg": { "eNum": 2, "tag": "o", "kind": "Rel", "label": "Own" },
        "planOp": "RelationOp(Asg(Rel(2)))",
        "requests": { "search": 1 }, "hits": 7, "totalHits": 7, "ms": 5.0, "opensearchMs": 2,
        "estimate": 12.0, "actual": 7, "ratio": 0.58 },
      { "step": 3, "asg": { "eNum": 3, "tag": "d", "kind": "ETyped", "label": "Dragon" },
        "planOp": "EntityOp(Asg(ETyped(3)))",
        "requests": { "search": 1 }, "hits": 7, "totalHits": 7, "ms": 4.8, "opensearchMs": 1,
        "estimate": 12.0, "actual": 7, "ratio": 0.58 }
    ],
    "unattributed": { "requests": {}, "ms": 0 },
    "totals": { "requests": 6, "hits": 15, "ms": 16.1, "opensearchMs": 4 }
  }
}
```

On `nextPageData`, `call` is `"page"`, and `translateMs`, `rewriteMs`, `planMs` and `planner` are absent. A
composite or parameterized query has one `profile` per inner query, in `profile.inner[]`, with the same shape.

### 5. JSON Schema

A5 commits this as `docs/spec/profile.schema.json` and validates the e2e responses against it.

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://yang-db.github.io/yang-db/spec/profile.schema.json",
  "title": "YANG-DB query profile",
  "type": "object",
  "required": ["version", "call", "queryId", "executeMs", "steps", "unattributed", "totals"],
  "properties": {
    "version": { "const": 1 },
    "call": { "enum": ["run", "page"] },
    "queryId": { "type": "string" }, "cursorId": { "type": "string" }, "pageId": { "type": "string" },
    "translateMs": { "$ref": "#/$defs/ms" }, "rewriteMs": { "$ref": "#/$defs/ms" },
    "planMs": { "$ref": "#/$defs/ms" }, "executeMs": { "$ref": "#/$defs/ms" }, "rowsMs": { "$ref": "#/$defs/ms" },
    "planner": { "type": "object", "required": ["requests", "ms"],
      "properties": { "requests": { "$ref": "#/$defs/requests" }, "ms": { "$ref": "#/$defs/ms" } } },
    "steps": { "type": "array", "items": { "$ref": "#/$defs/step" } },
    "unattributed": { "type": "object", "required": ["requests", "ms"],
      "properties": { "requests": { "$ref": "#/$defs/requests" }, "ms": { "$ref": "#/$defs/ms" } } },
    "totals": { "type": "object", "required": ["requests", "hits", "ms", "opensearchMs"],
      "properties": { "requests": { "type": "integer", "minimum": 0 }, "hits": { "type": "integer", "minimum": 0 },
        "ms": { "$ref": "#/$defs/ms" }, "opensearchMs": { "$ref": "#/$defs/ms" } } },
    "inner": { "type": "array", "items": { "$ref": "#" } }
  },
  "$defs": {
    "ms": { "type": "number", "minimum": 0 },
    "requests": { "type": "object", "propertyNames": { "enum": ["search", "scroll", "clearScroll", "msearch", "count", "pit"] },
      "additionalProperties": { "type": "integer", "minimum": 0 } },
    "step": { "type": "object",
      "required": ["step", "asg", "planOp", "requests", "hits", "totalHits", "ms", "opensearchMs", "estimate", "actual", "ratio"],
      "properties": {
        "step": { "type": "integer", "minimum": 1 },
        "asg": { "type": "object", "required": ["eNum", "kind"],
          "properties": { "eNum": { "type": "integer" }, "tag": { "type": "string" },
            "kind": { "type": "string" }, "label": { "type": "string" } } },
        "planOp": { "type": "string" },
        "requests": { "$ref": "#/$defs/requests" },
        "hits": { "type": "integer", "minimum": 0 }, "totalHits": { "type": "integer", "minimum": 0 },
        "ms": { "$ref": "#/$defs/ms" }, "opensearchMs": { "$ref": "#/$defs/ms" },
        "estimate": { "type": ["number", "null"] }, "actual": { "type": "integer", "minimum": 0 },
        "ratio": { "type": ["number", "null"] } } }
  }
}
```

### 6. Interaction with other work

- **F2.1 `shortestPath()`** (the ladder in `docs/revival/F2_PATHS.md`, PR #302): each rung is one inner query, so the
  profile shows `inner[]`, one per length tried. This is how A3 measures the cost per length.
- **F35 durable cursors:** the profile is not stored, so it doesn't change F35's pages.
- **Metrics (F15, lane C):** independent. F3 neither reads nor writes the dropwizard registry.

## Tests (A5)

- **Same rows:** for every e2e query, the response with `profile=true` minus `profile` equals the response without it.
- **Request count:** a test-double `Client` counts what is actually sent. The profile's `totals.requests` must equal
  it, for a Cypher run, a V1 run and a `nextPageData`.
- **Attribution:** on the Dragons IT, each step's `hits` equals what that step's searches returned. `unattributed` is
  0 for the playground's Cypher queries.
- **Off:**
  - a unit test that `ProfilingClient` with no scope calls the delegate with the same request object and allocates
    nothing (checked with a recording delegate);
  - the benchmark ops unchanged;
  - latency within the ±8% run noise.
- **e2e:** `docker/e2e/doc_queries.py` checks, on a few queries:
  - the schema;
  - `totals` = steps + planner + unattributed;
  - the `/_stats` search-op delta is consistent with `totals.requests`: at least one shard op per search request.
- Diff coverage ≥ 80%.

## Decisions (agreed 2026-12-07: all recommended)

1. **The unit is requests sent, with OpenSearch's `took` beside the client time (recommended).** The alternative is
   shard-level ops as in the benchmark, which needs `/_stats` deltas per call: racy under concurrent queries.
2. **`actual` is distinct elements per step (recommended).** The alternative, hits only, is cheaper (about -$1) but
   compares the planner's estimate to documents fetched, not to elements kept.
3. **Scope: the `/run` routes and `nextPageData` only (recommended).** The resource-style create, cursor and page
   calls would come later.
4. **The profile is not stored (recommended).** The alternative keeps the last profile on the query resource for
   `GET /fuse/query/{id}/profile`: more memory, F35 interaction, about +$3.

## A5 estimate

**$11 ($9–14), 2.5 u, Opus, about 0.8 h**: 22% over the plan's $9. The extra half unit is step attribution in four
unipop controllers and the `inner[]` for composite queries. Cheaper: attribute only in
`DiscreteElementVertexController` and the edge controller (the service's M1/M2 path), and report the rest as
`unattributed` ($9, as planned, with weaker coverage of derived vertices and promise controllers).

## As built (A5, 2026-12-07: the cheaper variant)

The user chose the cheaper variant of the A5 estimate: per-step attribution on the M1/M2 path only, and `inner[]`
deferred. Both deferred parts are ROADMAP F3.2. Where the build differs from the sections above:

- **Where the client hook sits.** `ProfilingClient` wraps the client that sends, under `LoggingClient` and
  `TimeoutClientAdvisor`, not outside them. A request builder is bound to the client that made it, so a hook outside
  the decorators would miss every `prepareSearch(...).get()`; at the bottom, every request passes once. It is not
  installed on the mock client (`fuse.opensearch.mock`).
- **What is counted.** search, scroll, clearScroll, msearch and PIT open or close; `count` is a search of size 0 (the
  planner's estimates). Get, index, bulk and admin requests are not counted.
- **Attributed controllers.** `DiscreteElementVertexController` (an entity's search, including a derived entity it
  reads through `DerivedVertexSearch`), `DiscreteVertexController` (a relationship's search) and
  `DiscreteVertexFilterController` (the entity filter after a relationship; its traversal step has no label, so it
  takes the label of the vertex step after it, the entity's tag).
- **Phases.** `executeMs` is creating the cursor and the page: the traversal, its searches and building the rows.
  `rowsMs` is reading the page's data for the response. `translateMs` also counts the `shortestPath()` rungs'
  translations.
- **`ratio`** is `null` also when the step sent no request of its own (an entity read off its relationship's
  documents), since `actual` is then 0 by construction.
- **Errors.** The controller turns a failed query into an error response, which carries the profile. An exception that
  escapes the controller gives the usual error and no profile.

### What is unattributed

`unattributed` holds every counted request that is not the planner's and not sent while an attributed controller's
search runs, and anything counted under a label no plan op has:

- the promise controllers' searches (`PromiseElementVertexController`, `PromiseVertexController`,
  `PromiseVertexFilterController`), and the reduce (count) steps (`DiscreteElementReduceController`, including its
  `DerivedVertexSearch` calls);
- requests sent outside a controller search during the call: resource store reads and writes on `fuse_system` (with
  `fuse.resources.durable`), saved-results and projection reads, PIT open and close;
- searches whose traversal step and the step after it have no label;
- labels that match no `EntityOp` or `RelationOp` of the plan (an op the step list does not show, such as a join or
  go-to);
- everything, when the query has no plan of its own: parameterized and composite queries (their per-inner-query
  profiles are F3.2's `inner[]`).

On the playground's standard Cypher queries (one pattern, typed entities) `unattributed` is expected to be 0; the e2e
check prints it per query rather than asserting it, until F3.2.

## Steps (A5)

1. `ProfileScope`, then `ProfilingClient`, with the off-path test first.
2. Step attribution in the controllers; the planner phase; joining the estimates.
3. The route parameter and the response field; the schema file.
4. The tests above; the e2e checks; a docs section ("Profiling a query") in the Cypher tutorial and `docs/info/api.md`.

**Added by F51.3 (2026-12-31).** `materialized[]`: the last run of each materialized entity of the query's ontology, read from
OpenSearch when the page's rows are read, outside the timed phases. Absent when the feature is off or the ontology has none. A failed look-up gives
the status `unknown` and never fails the query. The published schema has it; the copy in section 5 is the original design.
