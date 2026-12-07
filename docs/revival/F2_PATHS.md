# F2.1: Cypher `shortestPath()` (design note)

Status: **agreed**, 2026-12-07: the user chose all four recommended options below. Target release **0.15.0** (0.15.1 if A3 is
not merged by Fri 2026-12-11 12:00). See [ROADMAP F2](ROADMAP.md), [week plan A1/A3 and §4](agents/WEEK_PLAN.md),
[KNOWN_ISSUES Q6, Q20, Q34](KNOWN_ISSUES.md). Scope is `shortestPath()` only; the rest of variable-length paths is
F2.2 (last section).

## The problem

Users ask for "how is A connected to B": the Kevin Bacon game on IMDb (S3), money chains (S5). Cypher writes it as
`MATCH p = shortestPath((a:Person)-[:Know*..4]-(b:Person)) WHERE a.name = 'x' AND b.name = 'y' RETURN p`.

What the code does today (spike on 2026-12-07: a throwaway translator test on the Dragons ontology, not committed):

| Query | Today |
|---|---|
| `(a:Person)-[k:Know*1..3]->(b:Person)` | **translated as one hop**, no error (`Rel(:Know)`, the range is dropped) |
| `-[k:Know*]->`, `-[k:Know*2]->` | same: one hop, no error |
| `MATCH shortestPath((a:Person)-[k:Know*..4]-(b:Person)) RETURN *` | same: one undirected hop, no error |
| `MATCH allShortestPaths(...) RETURN *` | same: one hop, no error |
| `MATCH p = shortestPath(...) RETURN p` | refused: "the path variable 'p' is not supported" (Q15) |

`StepPatternCypherTranslatorStrategy.apply(RelationshipPattern, …)` builds a plain `Rel` and never reads the pattern's
`length`. Every `*` form is therefore a silent wrong answer of the Q34 class. **New issue Q38** (in
KNOWN_ISSUES): "Cypher ignores a relationship's `*` length and `shortestPath()` / `allShortestPaths()`; it runs one
hop with no error". A3 fixes it by the refusals below, before it adds the one supported form.

What already exists and the ladder reuses (found while writing this):
- **V1 `RelPattern`** (`fuse-model …/query/RelPattern.java`, field `length: Range`) and
  **`RelationPatternRangeAsgStrategy`** (fuse-asg, registered in the service's `M2AsgStrategyRegistrar`): it expands
  `(:E)-[:R | k..m]->(:E)` into an `OR` quant of fixed-length chains of k..m hops. Each intermediate node is a clone of
  the end node's type, without the end node's filters. It runs in the rewrite step (`AsgQueryTransformer`), which
  Cypher ASGs go through too.
- **`GET /graph/api/findPath`** (`QueryDriverBase.findPath`, `GraphApiUtils.findPathQuery`) builds a V1 `RelPattern`
  of `1..maxHops`. It returns **every** walk up to `maxHops`, not the shortest one. It has no e2e check.
- The run path (`QueryDriverBase.create(CreateJsonQueryRequest, …)`: translate → rewrite → validate → query resource,
  then `getQueryResourceInfo`: cursor → page → data) already runs inner queries for composite and parameterized
  queries, so a driver step that runs several ASGs for one request fits there.

## Decisions

### 1. Forms

Supported, in one `MATCH` whose only pattern is the `shortestPath(...)`, plus `WHERE` and `RETURN`:

```
MATCH     shortestPath((a:L)-[:T*..n]-(b:L))  WHERE <a filter> AND <b filter>  RETURN ...
MATCH p = shortestPath((a:L)-[:T*..n]-(b:L))  WHERE ...                        RETURN p | * | a, b.name, ...
```
- The length is `*..n` or `*1..n`, with `1 <= n <= max` (section 3).
- Direction `->`, `<-` or undirected `-` (undirected is `Rel.Direction.RL`, as since Q1).
- Inline end properties `(a:Person {name: 'x'})` count as filters.

Refused, each with an explicit message (section 6): `allShortestPaths`; `*` anywhere outside `shortestPath(...)`; an
unbounded `*` or `*n..` even inside it; a lower bound other than 1 (`*0..n`, `*2..n`); the patterns in section 4; a
`shortestPath` beside other patterns or in a second `MATCH`; `shortestPath` as an expression (in `WHERE`, `RETURN`).

### 2. Approach: the ladder (recommended), not a BFS executor

The translator turns the pattern into a V1-style `RelPattern(T, dir, Range(1, n))` between `a` and an end pattern for
`b`, and marks the ASG `shortestPath(relPattern eNum, n)`. A **ladder step in the query driver** runs, for k = 1..n:
1. clone the ASG with `Range(k, k)`;
2. rewrite: `RelationPatternRangeAsgStrategy` expands it into one fixed chain of k hops;
3. validate, plan and run it with a page of 1 row;
4. stop at the first k that returns a row. That rung's query resource becomes the request's query, capped at one row;
   the user's cursor and pages read it as usual.

**As built (A3, PR #307; the lead approved the change):** the translator emits the one hop `(a)-[:T]-(b)` and an
`AsgShortestPath(rel eNum, n)` mark. `AsgShortestPath.rung(q, k)` builds rung k as the same fixed chain the translator
emits for `(a)-[:T]-(:L)-...-(b)`, so the rungs are the queries the oracle runs. The V1 `RelPattern` rewrite is not
used, because it would tag every intermediate node `b` and wrap the chain in an `OR` quant. The driver probes rungs
1..n-1. Rung n is the answer when none of them has a row, and it is not probed. When rung k has a row, it runs twice:
once as the probe and once for the user's cursor. Count and projection cursors are refused with `shortestPath()`
(the count refusal was accepted by the user for 0.15.0, see section 5).

If no rung returns a row, the answer is 0 rows (not an error).

Why the ladder:
- **Hostable:** the driver already runs inner queries. The planner, executors, cursors and the rewrite strategy are
  reused unchanged.
- **Correct without uniqueness rules:** the shortest walk between two nodes never repeats a node or a relationship
  (otherwise a shorter one exists), so "the smallest k with a k-hop match" is exactly Cypher's shortest path. No
  visited set is needed.
- **No cost on other queries:** only queries with the `shortestPath` mark take the new path. The benchmark queries'
  OpenSearch operations are unchanged by construction (A3 checks it).

The BFS executor (new ASG element, plan step and executor: one search per frontier, a visited set) costs $24–36. It
is the right base for F2.2 but not needed here, so it moves to F2.2.

Limits of the ladder, accepted for F2.1:
- **Same-type chains only.** Intermediate nodes take the end node's type, so `T` must join label `L` to itself, and
  both ends must have the same label `L`. On Dragons: `Person-Know-Person`, `Dragon-Fire-Dragon`,
  `Dragon-Freeze-Dragon`. `Person-Own-Dragon*..3` is refused.
- **Walks, not distinct nodes:** rung k explores all k-hop walks from the anchored end, about degree^k; a BFS would
  see each node once. Section 3's maximum bounds this.

### 3. Maximum hops and cost per length

- **Config key `query.shortestPath.maxHops`, default 4**, allowed 1..6; the engine refuses to start with another value.
  A query with `n` over the maximum is refused (it is not cut to the maximum, which would turn "no path within n" into a
  silent wrong answer).
- **Cost of rung k:** one fixed k-hop query. Its planner count searches (count-based EPB) grow with its 2k+1 elements,
  and its execution is about k+1 bulked searches. A path found at length k costs rungs 1..k, about k(k+1)/2 hop
  searches plus the planner counts. "Not found" costs all n rungs: for n = 4, 10 hop searches plus counts.
- A3 measures the real counts on Dragons for k = 1..4 (with F3's profile if it lands first, otherwise the benchmark
  harness's ops) and writes them in this note.

### 4. Endpoint, direction and relationship rules

- **Endpoints:** each end has a label **and** at least one filter on its own properties (a `WHERE` conjunct on that
  variable or inline properties). Otherwise refused: an unanchored end means every pair in the graph.
- `a` and `b` are different variables: `shortestPath((a)-[*..3]-(a))` is a cycle and gets the Q6 message.
- **Relationship:** exactly one type. Refused: untyped `[*..3]`, `[:A|B*..3]` (Q9), a relationship variable
  `[k:Know*..3]` (in Cypher it binds a list, which F2.1 does not return), and relationship properties
  `[:Know*..3 {since: 2000}]` (F2.2).
- `WHERE` may only filter `a` and `b`. A filter on the path's relationships or intermediate nodes is refused (F2.2).
- **Direction:** kept as written; every hop of a rung has the same direction.

### 5. Output

- **One row in total, or none.** Rows are paths, one per row, on the paths cursor and in CSV; the graph cursor shows
  the same elements. **`count` is refused in 0.15.0** (the user's decision, 2026-12-07): it would count every path of
  the shortest length between the matching ends, not the one path returned. The error says so, and points to the
  paths or csv cursor instead. A count of 1 or 0 may come later. When the end filters match several nodes, the engine returns one shortest
  path over all (a, b) pairs, not one per pair as Cypher does (decision 2).
- The anonymous intermediate nodes and the relationships appear in `RETURN p` and `RETURN *`. With a Q15 projection
  (`RETURN a.name, b.name`), only the listed items appear.
- **`RETURN p` is allowed** when `p` is bound to the `shortestPath(...)`: it means the whole path, like `RETURN *`.
  `length(p)`, `nodes(p)`, `relationships(p)` and any other use of `p` stay refused (Q34 style). The length is the
  number of relationships in the row.
- Projection cursors and saved results (F22) are out of scope; they are refused with the general "not supported with
  shortestPath" message.

### 6. Errors

All are `FuseError` with HTTP 400 on `/run` and `/validate`, raised by the translator (before any search), except the
last one:

| Case | Message (start) |
|---|---|
| `*` outside `shortestPath` (Q38) | `Variable-length relationships are supported only inside shortestPath() (F2.1); general variable-length paths are planned (F2.2)` |
| `allShortestPaths` | `allShortestPaths() is not supported; use shortestPath()` |
| unbounded, or lower bound ≠ 1 | `shortestPath() needs [:T*..n] with 1 <= n <= <max> (query.shortestPath.maxHops)` |
| n > max | `shortestPath() length n=<n> is over the engine maximum <max> (query.shortestPath.maxHops)` |
| endpoint rule | `shortestPath() needs a label and a filter on both ends; '<var>' has none` |
| relationship rules | `shortestPath() needs exactly one relationship type, no relationship variable and no relationship properties` |
| type rule | `shortestPath() over '<T>' needs both ends labelled '<L>' and '<T>' joining '<L>' to '<L>'` |
| other patterns, `p` functions | `… is not supported with shortestPath()` |
| a rung fails at run time | the rung's own error, prefixed `shortestPath() length <k>:` |

### 7. Interaction with Q6 and Q20

- **Q6** (cycles in Cypher): a `shortestPath` whose ends are the same variable is refused with the Q6 message. The
  expanded rungs only add fresh anonymous nodes, so they never form a cycle and pass `AsgCycleValidatorStrategy`
  unchanged.
- **Q20** (V1 `next` cycles crash): not touched. F2.1 adds no visited-set helper, so S3 writes its own.
- **V1 `RelPattern` and `/graph/api/findPath`** keep their current meaning: every walk from 1 to n hops. They are
  noted in F2.2.

### 8. Tests and the e2e oracle

- **Oracle (engine-independent):** `docker/e2e/doc_queries.py` already builds `know_nb` (the undirected `Know`
  adjacency) from the CSVs. A BFS on it gives the shortest length for chosen pairs.
- **e2e cases:**
  - pairs at lengths 1, 2 and 3;
  - a pair unreachable within 4 → 0 rows;
  - a directed `->` case, checked by a directed BFS;
  - the refusals.
- **Engine-side oracle (the A3 IT):** for each pair, the explicit fixed-length Cypher chain with k anonymous
  `Person` nodes returns a row at the BFS length and none below it, and `shortestPath` returns exactly one row whose
  relationship count equals that length.
- **Unit tests:**
  - the translator: the `RelPattern` and the mark it emits, and each refusal;
  - characterization tests for today's `StepPatternCypherTranslatorStrategy` on non-`*` patterns, before changing it;
  - the ladder driver with a stubbed run: it stops at the first non-empty rung, gives 0 rows when none matches, and
    caps the result at one row;
  - `RelationPatternRangeAsgStrategy` with `Range(k, k)`: the end filter stays on the last node only.

## Decisions (agreed 2026-12-07: all recommended)

1. **Approach: the ladder (recommended, A3 about $18)** or the BFS executor ($24–36; also the start of F2.2).
2. **Several matching ends: one path in total (recommended)**, or one shortest path per (a, b) pair as in Cypher
   (about +$6 in A3: group rungs by pair).
3. **Maximum hops: default 4, allowed up to 6 (recommended)**, or a default of 6 (for the Kevin Bacon game on S3; a
   "not found" then costs 21 hop searches instead of 10).
4. **`p = shortestPath(...) RETURN p` allowed (recommended)**, or `p` refused as today. `length(p)` is refused either
   way.

## A3 cost, confirmed

**$18 ($14–24), 2 u, Opus, about 0.8 h**: 12% over the plan's $16, within the 30% line, so no escalation. It costs
more than $16 for two reasons: `RETURN p`, and the V1 `RelPattern` rewrite has had no e2e check since the revival, so
A3 may find bugs in it. If decision 2 picks "per pair", add about $6 (total $24, still within the plan's range).

## Steps (A3)

1. Characterization tests on the translator, then the refusals (Q38). This ships alone if the rest slips.
2. The translator's `shortestPath` form: emit the `RelPattern` and the mark; allow `p`.
3. The ladder in `QueryDriverBase.create(CreateJsonQueryRequest, …)`, the one-row cap and the config key.
4. The IT on Dragons, the e2e cases with the BFS oracle, and the benchmark check.
5. Docs: a Cypher page section, `docs/spec` refusal list, KNOWN_ISSUES Q38 closed.

## F2.2 later (0.17.0)

- General `-[:T*a..b]->` returning every path (Cypher's relationship-uniqueness rule), typed and undirected.
- Variable length in the middle of a chain, and beside other patterns.
- Mixed-type chains (intermediate nodes of any type or of several types).
- Unbounded forms (`*`, `*a..`) with an engine ceiling.
- `allShortestPaths`, `shortestPath` per (a, b) pair (if not taken in decision 2), path functions (`length`, `nodes`,
  `relationships`), filters on intermediate elements.
- A BFS executor with a visited set (the right engine for all of the above), and with it the V1 `RelPattern` and
  `/graph/api/findPath` moved off the `OR` expansion.

## Surprises found while writing this

- Every `*` form and both path functions run silently as one hop (Q38).
- V1 already has range patterns (`RelPattern`) and a `findPath` route that returns all walks up to `maxHops`; neither
  is checked end to end.
- Docker was down during the spike, so it covered the translator and the run path's code, not a live Dragons run. A3's
  IT is the live check.
