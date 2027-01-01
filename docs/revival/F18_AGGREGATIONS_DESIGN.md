# F18: aggregations in Cypher (design note)

Status: **accepted, 2026-12-28. Slices 1 (the fold, `count`), 2 (its pushdown for one node), 3 (`sum`, `avg`, `min`, `max`) and 4 (the pushdown
for a hop to a derived end) are built.** Sections 1 to 7 are the proposal
as written; where the owner decided otherwise or the code differs, [section 8](#8-the-owners-decisions) says so and wins. For [ROADMAP](ROADMAP.md) F18 and the [0.22.0 plan](RELEASE_0.22_PLAN.md).
Code references are to `main` at `4bb4b8600`. Units are **estimates** (small = 1, small-medium = 2, medium = 3).

How each claim is known: **run** = the Cypher translator was run on the query on 2026-12-28 (no server, no OpenSearch);
**read** = read in the code; **documented** = OpenSearch documentation, `latest`. No engine or OpenSearch was run for this note, and
**no speed was measured**.

Paths are shortened: `cypher/` is `fuse-asg/…/asg/translator/cypher/strategies/`, `cursor/` is
`fuse-dv/fuse-dv-core/…/executor/cursor/`, `unipop/` is `fuse-dv/fuse-dv-unipop/…/unipop/`, `driver/` is
`fuse-core/…/dispatcher/driver/`.

## Recommendation

1. **Two ways to compute, one answer.** The *fold* reads the matches in the engine and groups them, for any pattern. The
   *pushdown* sends an OpenSearch aggregation instead, only when it is proven to give the same answer. Every pushdown
   test also runs the fold and compares.
2. **First slice: `count` with grouping, by the fold** (3 units). It answers one hop and many hops from the first day.
3. **Then the pushdown for one node** (2 units), then `sum`, `avg`, `min` and `max` (2 units). Release the three together: the
   fold alone refuses large scans (section 4.1).
4. **Hops are not pushed down yet.** An aggregation over relationship documents can count matches the engine would drop
   (section 4.4).
5. **A new result type, `table`**, with columns and rows. The existing row shape holds entities and relationships, not values.

## 1. Today

Every aggregate in `RETURN` is refused with HTTP 400 (**run**; the status is **read**). The code and message are:

| Query (after `MATCH …`) | Error code | Message starts with | Where |
|---|---|---|---|
| `RETURN count(*)`; the same for `count(d)`, `count(DISTINCT d)`, `sum`, `avg`, `min`, `max`, `collect` | `Unsupported Cypher RETURN` | `the expression 'count(*)' is not supported` | `cypher/expressions/ReturnClauseNodeCypherTranslator.java:117` |
| `RETURN p.firstName, count(*)` | same | same: the key is accepted, the count refused | `:117` |
| `RETURN count(d) AS n` | same | `the alias in 'n AS n' is not supported` | `:98` |
| `RETURN DISTINCT p.firstName` | same | `RETURN DISTINCT is not supported (the result already has no duplicate rows)` | `:86` |
| `… SKIP 5` | same | `SKIP is not supported (it would be ignored)` | `:136` |
| `… LIMIT 5` | same | `LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored)` | `:139` |
| `… ORDER BY n DESC` | same | `this ORDER BY is not supported (it would be ignored)` | `:146` |
| `WITH p, count(d) AS n WHERE n > 2 RETURN p` | `Unsupported Cypher clause` | `The WITH clause is not supported: only MATCH ... [WHERE ...] RETURN is translated` | `cypher/MatchCypherTranslatorStrategy.java:112,204` |

The `RETURN` messages end with `Supported: RETURN *, whole pattern variables (RETURN p, o) and properties of pattern variables (RETURN d.name).`

**What already aggregates** (**read**):

| Existing | What it does | Use for F18 |
|---|---|---|
| `WHERE count(r) > 2` (`cypher/expressions/CountExpression.java:47`) | Non-standard: filters start nodes by their number of relationships | None. Refuse it together with aggregates |
| `count` cursor (`cursor/discrete/CountTraversalCursor.java:66-96`) | Reads every match, counts elements per **type** | The model for reading to the end; its output isn't Cypher's |
| Planner count (`unipop/controller/discrete/DiscreteElementReduceController.java:83-116`) | One search, `track_total_hits`, for one node or one node's relationships. `min`, `max`, `avg` throw "Please implement me" | Its search building (`:203-244`) |
| `neighbourhood` cursor (`cursor/discrete/NeighbourhoodCursor.java:374-408`) | Traverses, then one `terms`, plus `stats` for a number, over the reached ids | The pattern: wraps the `paths` cursor, answers once |
| Saved results (`fuse-dv/fuse-dv-core/…/executor/projection/ProjectionAggregator.java:87-175`) | `terms`, `stats`, `cardinality` over a projection | Its mapping lookup (`:245-268`). Today's workaround for agents |
| `unipop/controller/search/AggregationBuilder.java` | Builder with `terms`, `stats`, `min`, `max`, `avg`, `cardinality`; no `sum`, no `composite` | Not needed: `stats` gives the sum |
| `csv` cursor (`cursor/discrete/CsvTraversalCursor.java:111-165`) | Columns and values from the return spec | Reading a property's value out of a match |

## 2. Grammar for v1

```
MATCH pattern [WHERE …]
RETURN item [AS name], …            at least one item is an aggregate
[ORDER BY column [ASC|DESC], …] [SKIP n] [LIMIT n]
```

| Form | v1 | Meaning |
|---|---|---|
| `count(*)` | yes | matches in the group |
| `count(x)`, x a node or relationship | yes | the same as `count(*)`: without `OPTIONAL MATCH`, x is never null |
| `count(x.p)` | yes | matches where the property has a value |
| `count(DISTINCT x)`, `count(DISTINCT x.p)` | yes, exact, by the fold | different elements (type and id), or different values |
| `sum(x.p)`, `avg(x.p)` | slice 3 | numeric properties only |
| `min(x.p)`, `max(x.p)` | slice 3 | **They fit**: `stats` returns them with the sum. Numbers and dates; not strings (a metric aggregation can't take them) |
| Keys `x.p` | yes | every item that isn't an aggregate is a grouping key, as in Cypher |
| Key `x` (a whole node) | no, with a hint | the message says: group by `x.id, x.name` |
| `AS name` | yes, with an aggregate | without `AS` the column is named by its text, such as `count(*)`. Two columns with one name are refused |
| `ORDER BY` a column, by alias or by the same text | yes | nulls last ascending, first descending, as in Cypher |
| `SKIP n`, `LIMIT n`, whole numbers | yes | applied to groups, after ordering |

**Refused, each with its own message** under `Unsupported Cypher RETURN`:

- `collect`, `percentileCont`, `percentileDisc`, `stDev`, and `sum(DISTINCT …)` or `avg(DISTINCT …)`;
- arithmetic on or inside an aggregate (`count(*) + 1`, `sum(a.x * 2)`): F39;
- `sum` or `avg` of a string, date, boolean, enum, geo or vector property;
- `ORDER BY` something that isn't a returned column, and `ORDER BY search.score(…)`;
- `RETURN *` beside an aggregate, and `RETURN DISTINCT` with one;
- an aggregate with `shortestPath()`, a variable-length relationship, `WHERE count(r) > n` or the old `distinct(f)`: later, each needs its own check.

**Filtering groups** (`HAVING` in SQL) is `WITH … WHERE` in Cypher, and stays refused until F40. The error should name the
workaround: `ORDER BY n DESC LIMIT k`. Accepting one fixed `WITH` form now would create a second meaning to keep.

**No groups.** With no keys, zero matches give one row: `count` 0, `sum` 0, `avg` / `min` / `max` null. With keys, zero matches
give no rows.

**Aliases without an aggregate** (`RETURN d.name AS n`) stay with F39. F39 can reuse the `table` result.

## 3. Result and clients

```json
{"resultType": "table",
 "columns": ["p.firstName", "n"],
 "rows": [["Elinor", 12], [null, 3]]}
```

`queryId`, `cursorId` and `timestamp` come from `QueryResultBase`, as for other results. `truncated` is never set (4.1). Values keep their JSON type.
Rows are arrays, so column order is kept and a null cell is visible.

- **Which cursor.** `forwardPaths` (the default of `GET /fuse/query/cypher/run`) and `paths` answer with a table. No new cursor
  type: the query decides. Every other cursor (`graph`, `count`, `projection`, `neighbourhood`, `csv`, …) is refused with 400, in
  the place that already refuses cursors for variable-length patterns (`driver/CursorDriverBase.java:125-145`). `csv` is an easy
  later addition.
- **Compatibility.** These queries fail today, so no working query changes. But an **old client can misread the new answer**:

| Client | Today's code, given a `table` | Change |
|---|---|---|
| Python | `_rows_of` knows assignments, nodes and hits, so it would return **no rows and no error** (`clients/python/src/yangdb/results.py:11-23`) | read `rows` as dicts by column; say the minimum client version in the release note |
| Java `FuseClient` | `resultType` picks the class from a fixed list (`QueryResultBase.java:52-58`), so an older jar should fail to parse it (not tried) | comes with the new model class |
| MCP server | passes the JSON through (`YangDbTools.runCypher`) | rewrite the guidance that says `count` is refused (`AgentGuidance.java:68-70,84,132`) |
| OpenAPI, Swagger | no such type | add it, and an example |

## 4. Computing it

### 4.1 The fold: any pattern

A new cursor wraps `PathsTraversalCursor`, as `NeighbourhoodCursor` does (`:127`). It reads matches 1,000 at a time and keeps
one accumulator per group. It never holds all matches. Planning, join order, hops, `OR` and derived entities work as today,
because the traversal is the same.

- **Correct by construction.** `DistinctMatches` already gives one row per match and drops paths that use a relationship
  twice (`cursor/DistinctMatches.java:76-94`). That is Cypher's row count.
- **Fetch only what is needed.** Keys and aggregated properties go into the existing return spec, so OpenSearch sends only
  those fields. **Trap:** an empty spec means "everything" (`AsgQuery.java:137-141`), so a bare `count(*)` would fetch every
  property. The aggregation must say "nothing" explicitly.
- **Cost.** It reads every match, so the time grows with matches, not groups. Not measured.
- **Limits.** The shipped budgets apply: 5,000,000 nodes, 1,000,000 ids entering a hop, 100,000 relationships per node and 10 minutes
  (`application….conf:100-105`). Past any of them the answer is 422.
  That is why slice 2 must ship with slice 1.

**Four cases must fail instead of answering a wrong number** (**read**):

1. **`onBreach: truncate`.** A truncated list of rows is still useful; a truncated count is wrong. An aggregate always
   uses `fail`. (The `count` cursor returns a lower count with a flag: [traversal budgets](../tutorial/sample/dragons/traversal-budgets.md).)
2. **More than 1,000,000 matches.** `DistinctMatches` then stops remembering, logs a warning, and a repeated match is counted
   twice (`:86-92`). Refuse past the limit, unless the plan can't repeat a match. One node, one search can't.
3. **More than 10,000 values of a derived entity.** `DerivedVertexSearch` reads the first 10,000 and reports nothing (`:64,142`).
   Refuse when OpenSearch reports values left over (`sum_other_doc_count`).

4. **A shard that failed or a search that timed out.** OpenSearch can answer with the shards that worked. The engine's searches
   don't check for that (only `StandardCursorDriver.java:166` refuses partial results). Every search of an aggregate must
   refuse them, in both ways.

Cases 2, 3 and 4 can already affect the `count` cursor today. They are flagged at the end, not fixed here.

### 4.2 The pushdown: one node

`MATCH (d:Dragon) WHERE d.power > 50 RETURN d.color, count(*)` becomes one search with `size: 0`, on the same query the
planner's count sends:

| Cypher | OpenSearch |
|---|---|
| no keys, `count(*)` | hit total, `track_total_hits: true` |
| keys | `composite`, one `terms` source per key, `missing_bucket: true` |
| `count(*)` in a group | the bucket's `doc_count` |
| `count(x.p)` | `filter` + `exists`, not `value_count`, which counts each value of an array (documented) |
| `sum`, `avg`, `min`, `max` | one `stats` per property |

**Why `composite`, not `terms`.** A `terms` aggregation on several shards returns approximate counts and may miss groups
(documented). `composite` pages through all groups with `after_key`. It can't sort by a count, so:

- `ORDER BY` on keys, or none: `composite` returns groups in key order, so `LIMIT` can stop early. Cypher's null order needs
  `missing_order`.
- `ORDER BY` on an aggregate: read all groups, sort in the engine. A top-k from `terms` would be faster but can be wrong.

**When it is used.** All of these must hold, else the fold runs:

1. The plan is one node with its filter: no hop, no union from an `OR` (close to `StandardPageDriver.isPlainScan`; share it).
2. The type has documents of its own (not a derived entity). A Filter entity's own query must be in the search (test it).
3. The type is stored in one schema and one index. A class with subtypes (F47) folds in v1. So does a type spread over several
   indices: the fold counts a node with the same type and id in two of them once, an aggregation twice.
4. There is no `knn` or search-score condition: `knn` picks its hits per shard.
5. The key and value fields pass the checks in 4.3.

The profile and the plan print must say which way ran, and why the pushdown was refused. Otherwise a slow count can't be explained.

### 4.3 Where OpenSearch and Cypher differ

| Topic | Difference | Rule |
|---|---|---|
| **Missing or null** | `composite` drops documents without the key by default (documented); Cypher has a null group | `missing_bucket: true` |
| **Arrays** | A document with two values lands in two buckets. The ontology and the mapping don't say a field holds arrays | In the first search, compare `value_count` with the documents that have the field. If they differ, fold. In the fold an array of one value, or of equal values, is that value, because the check can't see it; any other array is one key, and `sum`, `avg`, `min` and `max` over it are refused |
| **Text** | Groups need the exact sub-field, `name.keyword`, as in `NeighbourhoodCursor.java:236-239` | No exact sub-field: fold |
| **`ignore_above`** | Our own mappings don't set it (`ElasticIndexProviderMappingFactory.java:654-698`), but an existing index mapped as a graph may. Longer values would be counted as null | Read the mapping; if it is set, fold |
| **`normalizer`, `null_value`** | On an existing index these change the indexed value, so groups differ from the rows | Read the mapping; if one is set, fold |
| **Numbers stored as text** | `"12"` and `12` in a numeric field are one bucket, but two values in the JSON | The fold converts to the property's type first |
| **`_doc_count`** | A document with this field (rollups write it) counts as many in a bucket (the field type is in the 3.10.1 jar; behaviour not tested) | If any document has it, fold |
| **Whole-number sums** | OpenSearch adds in floating point (`SumAggregator`, checked in the 3.10.1 jar): exact only up to 2^53. `min` and `max` of larger numbers are rounded too | From `stats`: if `count × max(abs(min), abs(max))` is 2^53 or more, fold, also for `min` and `max` alone. The fold adds with an overflow check and refuses past the 64-bit range |
| **`float` fields** | OpenSearch adds the stored 32-bit value; the fold reads the JSON text. `0.1` differs from the 8th digit | The fold rounds to 32 bits first (not if the index holds 64 bits: Q114), for keys, `min` and `max` too. Tests allow a small relative difference for `avg` and decimal `sum` |
| **`avg` of whole numbers** | Both return a decimal | None |
| **`sum` type** | `stats` always returns a decimal | Return a whole number for `int` and `long` |
| **Dates as keys** | Buckets hold milliseconds; rows show the stored text, in one of three formats | One function turns both into one form (question 5) |
| **`DISTINCT`** | `cardinality` is approximate (documented) | Never use it for Cypher. Fold; later, `composite` with the value as an extra source is exact |
| **Nested fields** | An aggregation on a nested field counts nested documents, not nodes | Fold in v1 |

Without `_doc_count`, `doc_count` counts root documents, and one document is one node, so it equals the number of matches. The engine has no
parent-child (`join`) mapping to consider.

### 4.4 Why hops wait

For `(p:Person)-[:Own]->(d:Dragon) RETURN p.name, count(*)`, one aggregation over the `own` index is tempting. A relationship with its
own index is stored twice, so `direction = out` gives one document per relationship. It would still differ from the matches:

- **Missing ends.** The engine looks every far node up by id and type, and drops the relationship if the node is missing
  (`DiscreteVertexFilterController.java`, `filterVertices`). An aggregation would count it.
- **Filters and keys on the nodes** only work if the relationship document has copies of those fields (redundant fields),
  and copies can be missing. The tutorial's CSV files don't fill them.
- **Repeated relationships.** Two hops over one type need "no relationship twice", which an aggregation can't check.

Two later cases are exact:

1. **Derived ends** (event data, such as flights to airports). The far node has no documents, so there is nothing to look
   up. `RETURN a.id, count(*)` is one aggregation on the event index. This suits telemetry best.
2. **Declared foreign keys** (F49). A mapping that promises both ends exist removes the first problem.

Both are 3 units or more. **Join order** doesn't change in v1: the planner picks the start with the fewest nodes, and the
result is the same from any start. [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md)'s far-side filter would speed up the fold too.

### 4.5 Limits and paging

- **Groups.** A new limit, `maxGroups`, default 10,000, at most 65,535 (OpenSearch's default limit on buckets in one answer). Past
  it: 422, naming the limit. Not a silent cut. With `LIMIT` and no
  ordering by an aggregate, the pushdown may stop early, so it can answer where the fold answers 422. That is a difference in
  reach, not in the answer.
- **Pages.** The first page computes all groups; later pages read them from memory. A page shorter than asked ends the
  cursor, as for rows (`Cursor.isExhausted`). Reading `composite` pages on demand would save memory, but not in v1.

## 5. Snapshots and several engines

- **Point in Time.** With `"consistent": true`, the fold gets the snapshot for free. The pushdown must send the Point in Time
  itself: today's planner count doesn't, it names indices.
- **More than one `composite` page** without a snapshot can mix two states of the index. Recommended: open a Point in Time before
  the first page of any aggregate with keys, and close it when the groups are read.
- **Another engine task.** The groups are in one engine's memory, so a later page asked elsewhere gets 409, as `count` does today.
  The aggregate must be kept out of `CONTINUING_CURSORS` (`CursorDriverBase.java:152-154`), which goes by request class: `paths` is
  on that list, so the check has to look at the query too. Replay on a snapshot is possible later (1 unit).
- **Mixed versions.** The saved query is JSON that ignores unknown fields (`AsgQuery.java:75`). An older engine that reads a saved
  aggregate would answer with **plain rows**. During a rolling upgrade, finish the upgrade before using aggregates. The release
  note and the [AWS guide](../deploy/aws.md) must say so.

## 6. Where each change goes

No new dependency between modules; the [layer table](../tutorial/architecture/modules.md#the-layers-are-a-contract) stays as it is.

| Layer | Module | Change | Reuses |
|---|---|---|---|
| L0 | `fuse-model` | `AsgAggregation` (keys, aggregates, order, skip, limit) as a field of `AsgQuery`; `TableQueryResult` | the way `returnSpec` and `variableLength` are carried |
| L2 | `fuse-core` | refuse other cursors; keep aggregates from continuing elsewhere | `variableLengthRefusal`, `mayContinue` |
| L3 | `fuse-asg` | translate and refuse in `ReturnClauseNodeCypherTranslator`; the selection strategies fetch nothing for `count(*)` | `checkProperty`, `element`, the return spec |
| L3 | `fuse-dv-unipop` | slice 2: one class that builds and reads the aggregation. Move `buildVertexQuery` out of `DiscreteElementReduceController` so both use it | the search appenders |
| L4 | `fuse-dv-core` | `AggregateCursor` (the fold), the choice between the two ways, `maxGroups` | `PathsTraversalCursor`, the budgets, `ProjectionAggregator.fieldType` |
| L6 | `fuse-dv-epb` | keep the new field when a query is split (`AsgUnionSplitQueryTransformer.java:56-75`); the same in `AsgQueryUtil.java:841-845` | |
| L7 and outside | `fuse-service`, `fuse-mcp`, `clients/python` | OpenAPI, guidance, `table` rows | |

`unipop-core` stays untouched. Its `ReduceQuery` controller returns a single `long`, so it can't carry groups.

**New public contracts:** `resultType: "table"` and its `rows` in the Python client; the `maxGroups` setting and its 422 budget name;
the 400 for other cursors; the way used, in the profile and plan print; the new field in saved queries.

## 7. Options and plan

| Option | Units | For | Against |
|---|--:|---|---|
| **A. Full `count` / `sum` / `avg` / `min` / `max` at once** | 7 | one release note | one large engine PR; the riskiest parts are reviewed together |
| **B. Slices, fold first (recommended)** | 3 + 2 + 2 | hops work at once; the fold checks the pushdown | slice 1 alone refuses large scans |
| **C. Pushdown first, one node only** | about 4 | fast on large indices | no hops, which is what a graph query is for; nothing to check it against |
| **D. Only improve the projection route** | 1 to 2 | no engine risk | not Cypher; writes every row first |

| Slice | Content | Units |
|---|---|--:|
| **1** | grammar, `table`, fold: `count` (also `DISTINCT`), keys, aliases, `ORDER BY` / `SKIP` / `LIMIT`, clients and docs | 3 |
| **2** | pushdown of `count` for one node, with or without keys | 2 |
| **3** | `sum`, `avg`, `min`, `max`, both ways | 2 |
| Later | hops with derived ends (3), whole nodes as keys (1), `csv` (1), continuing on another engine (1), groups filtered with `WITH` (F40) | |

Total 7 units, against 5 in the 0.22.0 plan: the difference is having both ways. At the plan's rate of about $10 a unit, slice 1 is about $30
(the plan says $25 to $35 for a count-only slice) and all three about $70. Opus for the engine, Sonnet for clients and docs.

**Risks**

| Risk | Answer |
|---|---|
| A pushdown that is wrong without an error | the checks in 4.3, and every pushdown test compared with the fold |
| Users expect all counts to be fast | the plan print names the way used; the docs say what is pushed down |
| `RETURN p.name, count(*)` merges two people with one name | correct Cypher, but surprising: put `p.id` in the docs' examples |
| A new query copy loses the aggregation, and rows come back | a test for each place that copies `AsgQuery` |

### Tests

| Use case | Test |
|---|---|
| Each accepted and refused form | `CypherReturnTranslatorTest`: code and message; its `count(d)` and alias refusals change |
| The field survives copies and saving | `AsgUnionSplitQueryTransformer`, `AsgQueryUtil`, `PlanCodecTest`-style JSON round trip |
| Fold | unit: nulls, zero matches with and without keys, `DISTINCT`, order with nulls, `SKIP` past the end, paging, `maxGroups`, 64-bit overflow, arrays |
| The four refusals in 4.1 | one test each, with low limits |
| Pushdown body | `QueryDslAssert`: `composite`, `missing_bucket`, `size: 0`, filter entity query |
| Pushdown equals fold | embedded OpenSearch, 3 shards: missing keys, arrays, `ignore_above`, sums and `max` past 2^53, `float`, dates, `normalizer`, `null_value`, `_doc_count`, numbers stored as text, more groups than one `composite` page. With `LIMIT` and no `ORDER BY` the two may pick different groups, so compare those with an order |
| Hops | 1 and 2 hops, undirected, one type twice, `OR`, derived entity, a relationship whose far node is missing |
| Snapshot and engines | write between `composite` pages; a later page on another engine gives 409 |
| End to end | `docker/e2e/doc_queries.py`: expected counts computed from the tutorial's CSV files |
| Coverage lists | `docs/spec/cypher-coverage.yml` and the TCK run: how many of the refused scenarios now pass |
| Clients | Python recorded answers; `AgentGuidanceTest` |

### What to measure

Nothing here has numbers yet. In slice 2, on the LDBC data and one large single index:

1. Fold against pushdown for one node, with 10, 1,000 and 10,000 groups: time, OpenSearch time, bytes read.
2. The fold on 1 and 2 hops against reading the same rows with `paths`, and against `projection` + aggregate.
3. Engine memory at 1,000,000 matches and 10,000 groups.
4. The cost of the array check, which adds two aggregations per field to the first search.
5. How far a `terms` top-k is from the exact answer. Only this could justify offering it.

## 8. The owner's decisions

Taken on 2026-12-28. Eight follow the recommendation; **number 4 does not**.

1. **Slices:** option B, three PRs, one release.
2. **Size:** 7 units accepted.
3. **`table`** accepted as a new result type. An old Python client shows no rows and no error for it, so the release note must
   name the minimum client version: the one released with engine **0.22**.
4. **Partial numbers: allowed, but never silent** (the note proposed always 422). This replaces the 422 of sections 4.1 and 4.5, and
   "`truncated` is never set" in section 3. When a limit is hit, the answer holds the numbers so far, and `truncated` on every page
   says what was cut (`budget`, `limit`, `hop`), what that does to the numbers (`effect`), and how to get the full answer, with
   the name of the setting (`alternatives`).
5. **Date keys:** ISO 8601 in UTC.
6. **Whole nodes as keys:** refused in v1, with a hint to use `p.id`.
7. **`count(DISTINCT)`:** exact only.
8. **`maxGroups`:** 10,000 by default, the setting `fuse.aggregate.maxGroups`, at most 65,535.
9. **After slice 3:** pushdown for hops with derived ends, then F39.

**How slice 1 does number 4:**

- The flagged partial is the default, also when the engine's `fuse.traversal.budget.onBreach` is `fail`. The strict mode is the
  request's own `createCursorRequest.budget.onBreach: "fail"`: 422 for every limit below. No engine-wide strict setting was added.
- `maxGroups`: the groups found first are counted to the end, and the others are missing.
- 1,000,000 matches (`maxMatches`): the count stops, because later matches could be repeats. It does not apply when the plan is one search
  of one concrete index (an alias of several doesn't count) by document id, and nothing is `DISTINCT`.
- 10,000 values of a derived entity (`derivedValues`): the matches of the values read are counted.
- Traversal budgets, `scanLimit` and `limitCap`: the matches read so far are counted. `maxNodes` counts per 1,000 matches for one node
  type, so it doesn't stop a plain count, as it doesn't stop paging the same rows (Q68).
- **A failed shard or a timed-out search stays an error** in both modes. It is a fault, not a limit: there is no setting to raise, and
  trying again may work.

**Left for later in slice 1:** an aggregate with `shortestPath()`, a variable-length relationship or `WHERE count(r) > n` (each needs its own
check), `csv` output, and continuing on another engine task (409 today). The fold was tested with unit tests and the Docker end-to-end
check; **its speed was not measured**.

**How slice 2 pushes down.** `AggregatePushdown` (`fuse-dv-core`) decides and `VertexGroups` (`fuse-dv-unipop`) sends the search. If
anything isn't certain, the fold counts, and the engine's log says why (`the aggregate reads the matches, OpenSearch doesn't compute it: …`).

- **One search, one page.** The `composite` page holds `maxGroups` + 1 groups, so every group is of one state of the index. No extra
  Point in Time is opened (section 5 proposed one). A consistent cursor's own snapshot is read. Reading a second page wasn't needed.
- **More groups than `maxGroups`:** the fold counts them, so the flagged partial answer is the same as in slice 1, and as slow.
- **Arrays and `_doc_count`:** one check covers both. The groups must add up to the hit total: a document in two groups, or one that
  counts as several, makes the sum larger. This replaces the `value_count` of section 4.3.
- **`_ignored` and `_routing`:** a matching document with a malformed value may lack an indexed value. One with a routing value may exist
  twice under one id, which the fold counts once. Either sends the count to the fold.
  So does a document that has the text but not its `keyword` sub-field, because the sub-field was added to the mapping later.
- **Mapping:** the field's settings are checked against a list of harmless ones, so an unknown setting means the fold. So do `copy_to`
  anywhere in the mapping, its `_source`, `_routing` or `_field_names` settings, and a date format that reads decimals (`yyyy.MM`).
- **Values:** the fold also counts when a key may be written in the documents in a way the index doesn't show: a text such as `1.10`
  (the number 1.10 is read as 1.1), a whole number of 2^53 or more, and -0.0.
- **Known limits: the index doesn't show these, so the two ways can differ.** Documents indexed before a field was mapped, or before its
  `ignore_above` was raised, and not indexed again: OpenSearch finds no value in them, and neither does a `WHERE`. A text of more than 17
  digits in an `integer` field that rounds up to the next whole number. Two texts that differ only in broken Unicode (lone surrogates).
  A default search pipeline that changes hits.
- **Errors:** a lower `search.max_buckets` on the cluster means the fold. Any other error of the search (such as a 429) is the answer's
  error: reading every document instead would add load to a cluster that is refusing it.
- **Always the fold in this slice:** `DISTINCT`; `float`, enum, geo and vector keys; `x.id` and `x.type`; renamed properties; a type
  with its own `idField`, subtypes or several indices.
- **The scan limits don't apply to a pushed count**, because no document is read. So it can answer in full where the fold flags a partial
  answer (`scanLimit`, `timeoutMs`, and a `maxNodes` below 1,000). That is the purpose of the slice.
- **Which way ran:** in the profile, the node's step has one `count` request and no `search`. The plan print doesn't say it, since the
  choice is made when the cursor runs.

**What slice 2 changed in the fold**, so that both ways give one table:

- Groups that `ORDER BY` leaves equal, or all groups without one, are ordered by their keys. Before, the order was that of the search,
  so `LIMIT` could take other groups each time.
- In a field that holds whole numbers only, `1.9` is the key `1`, as in the index and in a `WHERE`. It stays `1.9` if an index of the
  pattern holds fractions.
- An empty text in a number property is null, and `" 12 "` is 12, as OpenSearch reads them.

**Slice 2's speed was not measured.** The list under "What to measure" is open.

**How slice 3 measures.** `AggregateMeasure` (`fuse-dv-core`) is the fold's `sum`, `avg`, `min` or `max` of one group. `VertexGroups` sends one
`stats` per property, and `AggregatePushdown` (slice 2's `CountPushdown`, renamed) decides as before, with these rules added:

| Property | `sum`, `avg` | `min`, `max` | Why |
|---|---|---|---|
| `int`, `long` | pushed below 2^53 | pushed below 2^53 | every whole number below 2^53 is exact in a double |
| `double` | pushed since Q115, unless the numbers nearly cancel out (was: fold) | pushed | OpenSearch rounds as it adds, in the order of the documents, so the last digits can't be proven equal |
| `float` | as `double` | fold | the document's text may round to another 32-bit value, as for a `float` key |
| `date` | refused | pushed | milliseconds, exact in a double |

- **Decimal sums differ from section 4.3**, which pushed them and let the tests allow a small difference. The rule for slice 3 was: not proven
  equal means the fold. The cost was that `avg(x.price)` over a large type read its documents.
- **The owner decided to push them (Q115, after 0.22.2)**, with the difference stated in the docs. It is the default for everyone, without a setting: section 4.3
  proposed it that way, and the decision named no opt-in.
  - **How far off:** `StatsAggregator` adds with a correction (Kahan) in each shard, and `InternalStats` again over the shards (read in the 3.10.1 jar). The
    error is at most about 2^-50 of the numbers' magnitude, their sum without signs.
  - **The rule:** if the magnitude is more than 10^6 times the sum, the fold runs. So a pushed sum is within 10^-9 of the exact one, and within about 10^-15
    if the numbers have one sign. `1e100 + 1 - 1e100` stays 1. The bound on the magnitude is the sum for one sign, else `count × max(abs(min), abs(max))`.
    One such group sends the whole query to the fold, also a sum of exactly 0. A sum past the range of a double goes there too.
  - **These bounds are on the indexed numbers.** A document that writes a `float` with many digits, close to the middle of two 32-bit values, may be read by the fold
    as the neighbouring one (up to 6 × 10^-8 of that value; with numbers that partly cancel out, more of the sum). Not seen; read in the code.
  - **Speed: not measured.**
- **The 2^53 check for a sum:** if all numbers have one sign, no partial sum is larger than the final one, so the final one is checked. Otherwise
  `count × max(abs(min), abs(max))` is.
- **Arrays:** if a property has more values than the nodes that have one, the fold runs. It reads equal values as one, and refuses others.
- **The fold still adds exactly** (`BigDecimal`) and rounds once, so its result doesn't depend on the order of the matches. `sum` past 64 bits, or past a
  double, is refused; `avg` isn't.
- **`avg` of whole numbers** is divided in the engine by one function for both ways, from OpenSearch's sum and count.
- **No value at all:** `sum` is 0 (`0.0` for a decimal property), the others null, as in openCypher.
- **A value that can't be measured** (several different values, a text in a number, an unreadable date, one property with two date formats in the
  pattern's indices) is HTTP **422**, not 400: the query is valid, the data has no answer. It is never skipped silently.
  The cursor's log wrapper (`LoggingCursor`) made a 500 of every refusal but a budget's; it now lets all of them through.
- **`date_nanos`:** `min` and `max` answer in milliseconds, so a value with more digits is refused. Slice 1 leaves such a field's keys as stored text.
- **Dates are ordered as dates**, also as keys: the text of a year after 9999 sorts before 2020.
- **`min(DISTINCT x.p)`** is accepted as `min(x.p)`, and the same for `max`: the result is the same. `sum` and `avg` with `DISTINCT` stay refused.
- **`count(DISTINCT ...)` stays with the fold.** `cardinality` is approximate, so it is never used. The exact way, the value as one more `composite`
  source, makes a bucket for every pair of group and value, so it would pass `maxGroups` where the fold doesn't. It also needs one page per
  65,535 pairs, and so a snapshot. Not built.
- **A partial answer** (decision 4) also says that a `sum`, `avg`, `min` or `max` can be wrong: unlike a count, not only too low.

**Slice 3's speed was not measured.** The benchmark's cases for it are in [AGG_BENCHMARK_PLAN](../benchmarks/AGG_BENCHMARK_PLAN.md).

**How slice 4 pushes a hop down.** Decision 9 names it: the pattern `(n)-[:R]->(e)` where `e` is a Derived entity, its id a field of `n`'s own
document. One document with a value in that field is one match, and there is no far document that could be missing. `AggregatePushdown` proves the shape,
and `VertexGroups` sends slice 2's search with a filter: the field exists. The rules and the known limits of slices 2 and 3 apply too.

| In the query | Who computes | Why |
|---|---|---|
| `count(*)`, `count(e)`, `count(e.id)`, key `e.id` | OpenSearch | the field is the id |
| a text property of `e` as a key, beside `e.id` | OpenSearch, if `e` is derived by this relationship from this type only, `n` has no condition, and each id has one value for it | the engine takes it from the first document that has the id, also one the query doesn't match, or from each match's own, as the plan goes. If all the documents of an id are counted and agree, both are the same |
| a property of `e` without `e.id`, or inside an aggregate | the engine | the answer wouldn't show whether they agree |
| properties of `n` and a `WHERE` on it, when `n`'s id is the document's `_id` | OpenSearch | as for one node |
| the same, when `n` is an `Event` entity with an `idField` | the engine | nothing proves that its ids are unique. If two documents share one, a match has the properties of either, and a `WHERE` that one passes lets both through |
| `n` is an `Event` entity and its index has a `type` field, or a `dynamic` setting other than `true` or `strict`, which may hide one | the engine | a document whose `type` names another entity is read as that entity |
| the relationship is mapped to another index or alias than `n` | the engine | a filtered alias holds fewer documents |
| `e.type` as a key | the engine | it is the entity's name, also when a field is mapped to a property `type` |
| a condition on `e` or on the relationship; an undirected hop; a second hop; `DISTINCT` | the engine | not built |
| the relationship type starts at several types in different indices, or the field is a path (`resource.service`), has `ignore_above`, or isn't a `keyword` | the engine | not one index, or the indexed value may not be the document's |

- **Several ids in one document** (`airport: ["JFK", "LHR"]`) are several matches. The search compares the number of values with the number of
  documents, for the end's field and for the `idField`, and the fold counts if they differ.
- **Limits that no longer apply.** A pushed hop isn't stopped by the 1,000,000 matches, the 10,000 values of a derived entity or the
  traversal budgets, where the fold's answer is partial and flagged.
- **Known limits, which the index doesn't show.** The engine doesn't look up an id written as an unquoted decimal (`1.5`; Q131), so it can lose
  the match, and OpenSearch counts it. If `e.id` is a key the fold counts any id that looks like a decimal; without that key, and in the `idField`,
  nothing shows it. An array in an array (`[["JFK"]]`) is one id for OpenSearch, and the engine misreads it.
- **Most useful next:** `avg(f.price)` or a `WHERE` on an `Event` entity. It needs a promise that the `idField` is unique, such as F49's constraints.

**Slice 4's speed was not measured.**

## Found on the way (flagged, not fixed)

- The alias refusal prints the alias twice (`'n AS n'` for `count(d) AS n`): `ReturnClauseNodeCypherTranslator.java:98` (**run**). Fixed with
  slice 1.
- The `count` cursor can count a repeated match again after 1,000,000 matches, with only a log warning: `DistinctMatches.java:86-92` (**read**;
  the limit is described in ROADMAP 7.13).
- A search that starts at a derived entity with more than 10,000 values silently drops the rest: `DerivedVertexSearch.java:64,142`
  (**read**; the limit is known, the silence isn't in KNOWN_ISSUES).
- A search with failed shards or a timeout is not checked in the engine's code, so rows and counts could be short without an error
  (**read**; not reproduced). Fixed: KNOWN_ISSUES Q103.
- `SearchBuilder.java:205-206` casts a `composite` aggregation to a `terms` one, which would throw. Nothing sends one today (**read**). Fixed with
  slice 2.
- The fold rounds a property to 32 bits when the **ontology** calls it a `float`, also when a hand-written mapping stores it as a `double`
  (`AggregateValue.single`, slice 1). A `sum` then differs from the index's from the 8th digit. The tutorial says so (**read**). Fixed:
  KNOWN_ISSUES Q114.
