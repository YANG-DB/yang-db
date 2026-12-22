# F2.2: Cypher variable-length paths (design note)

Status: **draft, decisions pending** (2026-12-17). Target release **0.18.0**. See [ROADMAP F2.2](ROADMAP.md),
[F2_PATHS.md](F2_PATHS.md) (F2.1 `shortestPath()`, whose "F2.2 later" list this note takes over),
[KNOWN_ISSUES Q6, Q38, Q41](KNOWN_ISSUES.md), [traversal budgets](../deploy/aws.md#traversal-budgets) and
[F36_TCK.md](F36_TCK.md). Docs only: no engine code changes with this note.

## The problem

S4 (LDBC IC1 `KNOWS*1..3`, IC12 subclass chains), S9 (blast radius `Calls*1..2`, span chains `ChildOf*1..5`), S5
(transfer chains) and S8 all need `(a)-[:T*m..n]->(b)`. Today every `*` outside `shortestPath()` is refused.

What the code does today (read on `main` at 67c7cf12f):

| Where | What |
|---|---|
| `StepPatternCypherTranslatorStrategy.apply(RelationshipPattern, …)` | `element.length().nonEmpty() && !context.isShortestPath()` throws `ShortestPathCypherRules.variableLengthOutsideShortestPath()` (Q38) |
| that error | `Variable-length relationships are supported only inside shortestPath() (F2.1); general variable-length paths are planned (F2.2)`, a `FuseError` refusal, HTTP 400 on `/run` and `/validate` |
| same method | a type union `[:A\|B]` is refused (`relationshipTypeUnion`, Q9/F43); an untyped relationship becomes `Rel(rType "*")` (Q41) |
| `MatchCypherTranslatorStrategy.applyShortestPath` | the one supported `*`: emits the single hop `(a)-[:T]-(b)` plus an `AsgShortestPath(rel eNum, n)` mark on the `AsgQuery` |
| `QueryDriverBase.create(CreateJsonQueryRequest, …)` + `shortestPathLength` | F2.1's ladder: rungs k = 1..n-1, each `AsgShortestPath.rung(q, k)` (a fixed chain of k hops) planned and run with a one-row page; count and projection cursors refused |
| `RelationPatternRangeAsgStrategy` (fuse-asg) | V1 `RelPattern(length: Range)` rewritten into an `OR` quant of fixed chains; intermediates take the end node's type; `/graph/api/findPath` uses it (every walk up to `maxHops`) |
| `UniGraphRepeatStep` (unipop-core), registered by `FuseStandardStrategyProvider` | a **bulk** `repeat()` step: Gremlin `repeat()` already runs level by level over bulks of traversers. No YANG-DB plan op emits `repeat()` today; only `DiscreteTraversalTest` registers the strategy |
| `RelationOpTranslationStrategy` | one hop is `outE()` / `inE()` / `bothE()` (`Rel.Direction` R / L / RL), labelled `<prevTag><dir><nextTag>`, constrained `has(T.label, T)` |
| `DiscreteVertexController.search` | each hop's search goes through `BudgetedSearch` (F26 `BudgetScope`) and `ProfiledSearch` (F3); a hop reads its input in bulks (`unipop.bulk.start` 1000, ×2, up to `unipop.bulk.max` 10000): one search per bulk |
| `TraversalBudgetSettings` | `fuse.traversal.budget.maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `timeoutMs`, `onBreach` (`fail` → 422 `traversal budget`; `truncate` → rows found so far, flagged `truncated`); a cursor's `budget` lowers them |
| `PathsTraversalCursor` | maps each Gremlin `Path`'s labels back to the plan's `EntityOp` / `RelationOp` tags; one row per path |

So the pieces exist: a per-hop search that is bulked, budgeted and profiled, and a bulk `repeat()` step. What is
missing is the translator form, a plan op, its cost, the uniqueness rule and the cursor mapping of the
intermediate elements.

## 1. Syntax scope for the first release

| Form | First release | Note |
|---|---|---|
| `*n..m` (1 <= n <= m <= max) | **supported** | the core form |
| `*..m` | **supported** | means `*1..m` |
| `*n` | **supported** | fixed length, `n..n` |
| `*` and `*n..` (open upper bound) | **refused** | not capped to the maximum: that turns "no path within n" into a silent wrong answer (same rule as F2.1, section 3). Decision 3 |
| `*0..m` (zero length) | refused, phase 2 | a zero-length match binds `b` to `a`; needs both labels to agree. 5 of the 21 TCK scenarios below use it |
| typed `[:T*1..3]` | **supported** | `T` may join different labels: intermediate nodes take whatever type the ontology's `T` reaches (unlike F2.1's same-type rule) |
| several types `[:A\|B*1..3]` | refused | with F43 (type union), which the single hop refuses today too |
| untyped `[*1..3]` | refused | every relationship index per level; Q41 first |
| direction `->`, `<-`, `-` | **supported** | `-` is `Rel.Direction.RL` (`bothE()`), as since Q1 |
| inline properties `[:T*1..3 {k: v}]` | **supported** | every hop must match (Cypher's meaning); the hop's existing `RelPropGroup` inside the repeated hop |
| relationship variable `[r:T*1..3]` | name allowed; `RETURN r` phase 2 | `r` binds a list of relationships; phase 2 returns it as the path's relationships |
| `p = (a)-[:T*..3]->(b)` | **supported** | `RETURN p` = the whole path, as F2.1 |
| `length(p)`, `nodes(p)`, `relationships(p)`, `last(r)` | refused | with F43 |
| `WHERE` on the list: `all(x IN r WHERE …)`, `r[0].k` | **out of scope** | needs list expressions (Q35 / F42) |
| `WHERE` on `a`, `b` | **supported** | ordinary entity filters |
| `WHERE` on intermediate nodes | refused | they have no variable |
| variable step inside a chain `(a)-[:T*1..2]->(b)-[:U]->(c)` | **supported** | it is one plan op (section 4) |
| two variable steps in one `MATCH` | refused, phase 2 | cost multiplies |
| ends the same variable `(a)-[*..3]-(a)` | refused | Q6 message, as F2.1 |
| anchoring | at least one end with a label **and** a filter | Decision 5 |
| `RETURN *`, `RETURN p`, `RETURN a, b.name` | **supported** | projection (Q15) of the named elements |
| count cursor | **supported** | counts paths (Cypher's `count(*)` here), unlike F2.1 |

Refusals keep F2.1's style: `FuseError` refusals raised by the translator before any search, HTTP 400:

| Case | Message (start) |
|---|---|
| open upper bound | `Variable-length relationships need an upper bound: [:T*n..m] with m <= <max> (query.variableLength.maxHops)` |
| m over the maximum | `Variable-length length m=<m> is over the engine maximum <max> (query.variableLength.maxHops)` |
| lower bound 0 | `Zero-length relationships [*0..m] are not supported yet (F2.2 phase 2)` |
| untyped / union | `Variable-length relationships need exactly one relationship type` |
| unanchored | `Variable-length relationships need a label and a filter on at least one end` |
| path functions, list `WHERE` | `… is not supported with variable-length relationships` |

The Q38 message changes to the first row's; `variableLengthOutsideShortestPath()` goes away.

## 2. Semantics

**Cypher (openCypher 9, Neo4j):** a match is a *path*; within one path no relationship repeats
(relationship isomorphism). Nodes may repeat (`a-b-c-a-d` is legal). Every distinct path is one row. Cost: the number
of edge-unique walks from the anchor, about `deg^m` at level m.

**Visited set on vertices (BFS):** each vertex is expanded once, the first time it is reached. Returns distinct
endpoints (with their shortest distance and one BFS-tree path each). Cost: about the number of distinct vertices
within m hops, bounded by the graph, not by `deg^m`.

| | All paths, relationship-unique (Cypher) | Visited set (distinct endpoints) |
|---|---|---|
| Rows | one per path | one per reached vertex |
| Same as Neo4j | yes | only for `RETURN DISTINCT b` / `count(DISTINCT b)` |
| OpenSearch searches | per level, one per bulk of **distinct** frontier ids (dedup is free: see section 3) | the same, fewer ids |
| Engine memory | partial paths of the current level, `deg^k` | the visited id set |
| S4 IC1, S9 Q1 (who is within n hops) | correct but many duplicate rows | exactly the question |
| S5 chains, `RETURN p` | exactly the question | wrong: drops paths |

**Recommended first-release semantic: all paths with relationship uniqueness, as Cypher.** It is the only one that is
not a silent difference from Neo4j for `RETURN p`, `RETURN *` and the count cursor. The OpenSearch cost is already
bounded by distinct vertices per level (section 3); only engine memory and the row count grow with paths, and a budget
caps them. The visited-set mode is phase 3, used only where it gives the same answer: `RETURN DISTINCT b` (once F39
lifts the `RETURN DISTINCT` refusal, `cypher-coverage.yml` row `return-distinct` is `refused`) and the
`neighbourhood` cursor (F29), which already reduces to distinct ids.

What still differs from Neo4j in the first release: `*0..`, open bounds, unanchored patterns, union and untyped
types, `RETURN r` and the path functions are refused (not wrong); row order is the engine's, not Neo4j's (Cypher
specifies none). Undirected: YANG-DB stores a relationship once per direction (see Q2); uniqueness must key on the
**logical** relationship id, not the document id, or `a-[:Know]-b-[:Know]-a` over the two documents of one edge would
pass. Phase 0 checks what id `bothE()` gives both documents.

## 3. Algorithm: bounded level-by-level expansion

```
level 0: the anchored end's matches (the planner's first EntityOp + filters)
for k = 1..m:
    frontier = distinct end-vertex ids of the level-(k-1) paths        # maxFrontier
    one hop search per bulk of frontier ids (the existing controller)  # maxEdgesPerNode, timeoutMs
    extend each partial path by each edge whose logical id it does not already hold
    k >= n: emit the paths whose end passes b's label (and, after the op, b's filters)
```

**How (recommended, Option B below):** a new plan op translated by the GTA into Gremlin's bounded repeat over the
existing hop:

```
repeat( <the RelationOpTranslationStrategy hop: outE|inE|bothE, has(label,T), RelPropGroup> .otherV()
        .filter(relationship-unique) ).emit(loops >= n).times(m)
```

`UniGraphRepeatStep` is a `UniBulkStep`: it pulls traversers in bulks and runs the inner hop on the whole bulk, so
each level is one search per bulk of up to `unipop.bulk.max` (10,000) ids, which the controller sends as one terms
filter (duplicate ids in a bulk cost nothing in that filter). The hop still goes through `BudgetedSearch` and
`ProfiledSearch`, so F26 budgets and F3 profiles count every level with no new wiring. The relationship-uniqueness
filter is a small custom step (TinkerPop's `simplePath()` is vertex uniqueness, the wrong rule).

**Budgets.** Existing keys, as F26 defines them, apply per hop and add up over the cursor:

| Key | Applies to the variable step as |
|---|---|
| `maxFrontier` | the frontier of each level (counted by `BudgetScope.enter` per hop) |
| `maxNodes` | every node reached, at every level |
| `maxEdgesPerNode` | each frontier node's relationships at each level |
| `timeoutMs` | each page call |
| `onBreach` | as everywhere: `fail` → 422 naming the budget and the hop; `truncate` → rows found so far, `truncated` |
| **new `maxPaths`** | partial paths held in engine memory at one level (all-paths semantic only); same `onBreach`; Decision 4 |

New config key `query.variableLength.maxHops` (the translator's ceiling on `m`): recommended default 5 (S9 Q3 needs
5), allowed 1..8, the engine refuses to start otherwise, as `query.shortestPath.maxHops` does. It is a syntax limit;
the budgets are the cost limit.

**At the cap: refuse with 422 by default, truncated with a flag on request**, exactly as every other budget: no new
semantic. A truncated variable-length answer is "some of the paths", which the flag says; it is never presented as
complete.

## 4. Planner

- **ASG:** keep `Rel` as is (it is also the V1 JSON model; a new field would change the OpenAPI spec). Add an
  ASG-only mark, like `AsgShortestPath`: `AsgVariableLength(rel eNum, n, m)` on the `AsgQuery`. The translator emits
  the single hop and the mark (the F2.1 pattern), so validators and the rewrite see a normal one-hop query.
- **Plan op:** `RelationRangeOp extends RelationOp` carrying `(n, m)`, created where the extension strategies
  (`StepAncestorAdjacentStrategy`, `StepDescendantsAdjacentStrategy`) create the `RelationOp` for a marked rel. As a
  subclass, the `RelationOp.class` checks in fuse-dv-epb and the adjacent strategies keep working; reversing the
  direction (planning from `b`) flips `Rel.Direction` and keeps `(n, m)`. `RelationOpTranslationStrategy` matches
  `getClass().equals(RelationOp.class)`, so the new op needs its own translation strategy (registered in
  `M2PlanOpTranslationStrategy` beside `OptionalOpTranslationStrategy`, which already wraps a sub-traversal).
- **Cost:** a rule in the pattern estimators beside `EntityRelationEntityPatternCostEstimator`: with the one-hop
  fan-out `f` the estimator already computes (count-based statistics), level k costs about `N0·f^k`; the op's
  estimate is `sum(k = n..m) N0·f^k`, capped at the budgets' `maxNodes`. That steers the planner to start from the
  selective (anchored) end, which is what Decision 5 relies on.
- **Translation tests:** the translator (each form, each refusal, the mark), the plan (the op and its reversal, the
  estimate on a stub statistics provider), the GTA (the op's Gremlin string), all at unit level as F2.1's.

## 5. Cursors, pages and projection

- **paths** (and `RETURN *`, `RETURN p`): one row per path. `PathsTraversalCursor` maps a path's labels to plan
  tags; elements inside the repeat get generated tags `<relTag>_r<i>` and `<relTag>_n<i>` (i = 1..k), shown like
  F2.1's anonymous intermediates. Q15 projection keeps only the named items.
- **graph / subgraph:** the union of the rows' elements, as today.
- **count:** the number of paths. **csv:** the named elements, one line per path (a list column for `r` in phase 2).
- **neighbourhood (F29):** distinct ids under a tag: works unchanged and is the cheap answer to "who is within n
  hops".
- **projection cursor (F22) and saved results:** refused in the first release, as for F2.1.
- **Paging:** the page driver pulls rows lazily; the bulk repeat computes all levels for one bulk of starts before
  the first row comes out, so a first page costs up to m levels of one bulk. Budgets add up over pages (F26).
- **F35 durable cursors:** continuing after a restart replays to the row offset, so row order must be stable; the
  repeat's order follows search order. Phase 2 checks it, or the step sorts each level's ids.
- **F3 profile:** one step per level (`<relTag> level k`: searches, hits, time) instead of one entry for the op.

## 6. OpenSearch and AWS

- **Searches per query:** about `sum(levels) ceil(distinct frontier ids / bulk)`, times the number of schema pairs
  for a Q25 multi-pair relationship, plus the planner's count searches. A 3-level step from one anchor with 1,000
  distinct vertices at the last level costs about 3 searches; 100,000 at a level costs about 10-11 searches at that
  level with the bulk ramp. All-paths semantics does not add searches, only engine memory.
- **Request size:** one terms filter of up to 10,000 ids (`unipop.bulk.max`), under OpenSearch's default
  `index.max_terms_count` (65,536, the same ceiling `NeighbourhoodCursor.MAX_IDS_CEILING` uses).
- **Domain:** a deep step is a burst of searches on the search thread pool, one at a time per cursor. On a small
  domain keep `timeoutMs` 30,000 and `maxFrontier` 100,000 (aws.md's interactive rows) and watch `SearchLatency` and
  `ThreadpoolSearchRejected`.
- **When built**, docs/deploy/aws.md "Traversal budgets" gains `maxPaths` and `query.variableLength.maxHops` with
  recommendations, and the AWS smoke test a variable-length check. Not measured: no numbers until a run.

## 7. Test plan

| Use case | Unit | Translation / plan | Docker e2e |
|---|---|---|---|
| each form of section 1 | translator accepts, emits the mark | plan has `RelationRangeOp(n, m)`, GTA string | Dragons `Person-[:Know*1..3]-Person` vs oracle |
| each refusal | message and 400 | none | one refusal per row via `/run` |
| directed, reversed, undirected | direction kept | the reversed plan | `->` and `-` vs a directed / undirected oracle |
| mixed types | none | `Person-[:Own]->Dragon-[:Fire*1..2]->Dragon` plan | rows vs oracle |
| relationship uniqueness | the filter step on a stub path | none | an undirected 2-cycle never reuses an edge |
| budgets fail / truncate, `maxPaths` | `BudgetScope` per level | none | 422 naming the budget; `truncated` flag |
| cursors | path mapping of `_r<i>`/`_n<i>` tags | none | paths, graph, count, csv, neighbourhood |
| characterization first | today's Q38 refusal and one-hop translation tests stay green until replaced | | |

- **Oracle:** `docker/e2e/doc_queries.py` already builds the `Know` adjacency for F2.1; add an edge-unique path
  enumerator (all paths 1..m) next to its BFS.
- **unipop:** a `DiscreteTraversalTest`-style test that runs `repeat()` over the discrete controllers with bulks.
- **TCK** (translate-only, internal numbers). Measured on 2026-12-17 from the committed `docker/tck/results.json`
  (engine commit 2159473a9) with
  `python3 -c "import json;s=json.load(open('docker/tck/results.json'))['scenarios'];print(len({x['id'] for x in s if 'Variable-length' in (x.get('reason') or '') and not x['expects_error']}))"`:
  **21** read-only scenarios are refused first for a variable-length relationship (the F2.2 bucket); 87 read-only
  scenarios contain a `*` relationship (most are refused first for another reason). By reading those 21 queries
  (not measured): under the recommended scope (Decision 5 strict) **0** would translate, because the TCK's graphs are
  unlabelled and mostly unfiltered, or use `*`, `*0..`, `last(r)`, `length(p)`. With anchoring relaxed to "a label or
  a filter on one end" and `RETURN r` allowed, **6** would (`Match6` [14], [16], [19]; `Match9` [2], [3], [4]).
  Re-run the TCK in CI after each phase; the TCK counts stay off the public pages.
- **Showcase queries that need it:**
  - S4 IC1 `(p:Person {id})-[:KNOWS*1..3]-(f:Person {firstName})`: phase 1 gives the friends; the distance
    (`min(length(path))`) needs F43 + aggregates.
  - S4 IC12 `IS_SUBCLASS_OF*0..`: needs phase 2 (`*0..`) and a bounded form.
  - S9 Q1 `Service-[:Calls*1..2]->Service`: phase 1 (the neighbourhood cursor or, later, `DISTINCT`).
  - S9 Q3 `ChildOf*1..5`: phase 1 with `maxHops` 5.
  - S5 transfer chains inside a time window: per-hop inline equality works; a time window on every hop needs
    `all(x IN r WHERE …)`, out of scope.
  - S6 "how are two companies connected": F2.1, or phase 1 with both ends anchored.

## 8. Options and decisions

| Option | What | Cost (estimate) | For | Against |
|---|---|---|---|---|
| A. Rung expansion | reuse F2.1's `AsgShortestPath.rung` for k = n..m, run each as an inner query and concatenate; a post-filter drops repeated edges | about 5 u | all reused; cursors unchanged | walks, `deg^k` searches with no dedup; same-type chains only (rung tags); m inner queries; paging across rungs is new |
| **B. Bounded `repeat()` plan op (recommended)** | `RelationRangeOp` → GTA `repeat().emit().times()` on the existing hop, uniqueness step | about 8 u | one search per bulk of distinct ids per level; budgets and profile for free; mixed types; works mid-chain | `UniGraphRepeatStep` is unproven with YANG-DB's controllers and path labels: phase 0 spike gates it |
| C. Driver BFS executor | a new executor runs its own searches per level with a visited set, then joins the rest of the plan | about 10 u | cheapest for "within n hops" | distinct endpoints only (not Cypher's rows); joining the rest of the pattern is new; duplicates F29 |

**Decisions for the owner:**

1. **Engine:** B, gated by a phase 0 spike (recommended); A if the spike fails; C not now.
2. **Semantic:** all paths with relationship uniqueness, as Cypher (recommended); the visited set only later, for
   `RETURN DISTINCT` and the neighbourhood cursor.
3. **Bounds:** upper bound required, open forms refused (recommended), or open forms capped at the maximum with a
   flag. `query.variableLength.maxHops` default 5, allowed 1..8 (recommended), or 4 / 1..6 as `shortestPath`.
4. **Budget at the cap:** the F26 rules (422 by default, `truncate` on request) plus a new `maxPaths` key
   (recommended), or the existing keys only (memory then bounded only through `maxNodes`).
5. **Anchoring:** a label and a filter on at least one end (recommended, safest on a real domain; 0 of the 21 TCK
   scenarios), or a label or a filter, with budgets as the guard (6 of 21 with `RETURN r`).

## 9. Build size and phases (estimate, not a measurement)

Large, new territory: 8-9 u at $10/u ([EFFICIENCY.md](agents/EFFICIENCY.md)) ≈ **$80-90 ($60-120), about 3
active hours, Opus** for phases 0-2 (planner, executor), Sonnet for phase 3 docs and e2e cases.

| Phase | Content | Units |
|---|---|---|
| 0 | Spike: `repeat()` over the discrete controllers, bulks, paths cursor labels, `bothE()` ids; go / no-go for B | 1 |
| 1 | Translator forms, refusals, mark, config key; characterization tests first | 2 |
| 2 | `RelationRangeOp`, extension and cost rule, GTA strategy, uniqueness step, cursor tags, `maxPaths` | 3-4 |
| 3 | e2e oracle and cases, TCK re-run, Cypher page, coverage yml row `pat-varlength`, aws.md, PROJECT.md limits | 2 |
| later | `*0..`, `RETURN r`, two variable steps, visited-set mode, V1 `RelPattern` / `findPath` moved onto the op | separate |

## Phase 0 spike: findings (2026-12-22)

Test: `VariableLengthRepeatTraversalTest` (fuse-dv-unipop), on the embedded node in the loader layout (one document
per direction, ids `<id>.out` / `<id>.in`), with the production `FuseStandardStrategyProvider`. Six dragons, each
fires on the next two and freezes the one opposite. The traversal is the one the GTA will build:
`V().as(A).has(constraint) .repeat(outE().as(A-->B).has(constraint Fire).otherV()[type check].as(A-->B_n))
.emit(loops >= n).times(m).path()`. Searches are counted at the client.

**Found first: the bulk `repeat()` returned nothing.** With `emit()`, `until()` or any lambda step in the body,
`UniGraphRepeatStep` returned no paths and sent no hop search. A plain `repeat().times(m)` only seemed to work because
TinkerPop's `RepeatUnrollStrategy` unrolls it into m hops before unipop sees it. Cause: `UniGraphRepeatStep` asks the
body for a result before it adds the starts, so the body's first `UniBulkStep` reads an empty input; javaslang's
`flatMap` checks its source once and stays empty, and `UniBulkStep` only read its starts again after a `reset()`.
Fix (one line, `UniBulkStep.processNextStart`): read the starts again whenever the results ran out.

| Check | Result | Evidence |
|---|---|---|
| (a) the edge constraint is folded into the search inside the repeat | **pass** | the strategized body is `UniGraphVertexStep(OUT,edge)@[A-->B]` with no `HasStep` left; each hop search's query holds `"Fire"` and not `Freeze`; 14 paths from d0 over 3 levels, all Fire (a leaked constraint would add the Freeze relationships) |
| (b) one search per bulk per level, not per traverser | **pass** (after the fix) | from d0, levels of 1, 2 and 4 traversers: 1 start search + 3 hop searches; from all six dragons (6, 12, 24 traversers, 84 paths): again 1 + 3; with the far end's type check (promise filter) in the body: 1 + 2 per level = 7 |
| (c) a label per level in `path.labels()` | **pass, with a change** | every level's relationship and node are in the path, in order, under the body's static labels: `[A], [A-->B], [A-->B_n], [A-->B], [A-->B_n], …`. The level is the position. An element is in the path only if its step has a label (the traversers keep labelled paths). Labels added at run time (`traverser.addLabels(tag + loops)`) were not reliable: they replaced the step's own label, or lost the element before them. `Path.get(Pop.all, label)` returned one element, not one per level. So the GTA keeps static labels and the cursor numbers them: the cursors read `path.labels()` by index already, and the i-th `A-->B` becomes `<relTag>_r<i>` there (PR 4) |
| (d) `bothE()` gives the two documents of one relationship one id | **pass** | `DiscreteEdgeConverter` drops the `.out` / `.in` suffix: from d0, 16 two-hop paths, of which the 4 that walk back over the relationship they came by have the same id (`Fire:Fire0_1`) at both levels, so `DistinctMatches.usesEachRelationshipOnce` (type and id) drops them |
| (e) `BudgetedSearch` counts every level | **pass** | `maxNodes` 13 passes and 12 fails at hop `A-->B` (1 start + 2 + 4 + 6 relationships read); `maxFrontier` 6 passes and 5 fails (1 + 2 + 3 distinct dragons) |

Also found:

- **`maxFrontier` adds up over the levels**, because every level is the same hop (`A-->B`) for `BudgetScope`. Over
  pages it already adds up, so this is in line with F26; aws.md should say it when the feature ships (PR 5).
- **Not tested: a level split over several bulks.** `UniBulkStep` caches its bulk-size factory in a static field, so
  a second graph in the same JVM cannot get a smaller `bulk.max` (pre-existing, flagged, not fixed). A frontier
  above `unipop.bulk.max` is split into more searches; the end step adds each result back before the next bulk is
  read, so levels should stay apart, but this is not shown.
- **`emit(loops >= n)` needs a lambda** in TinkerPop 3.2.5 (no `loops()` step): a small `Predicate` class in the GTA.
- **Go for option B.** The fix is the only engine change; everything else the plan assumed holds.

## Surprises found while writing this

- unipop already has a bulk `repeat()` step registered in the engine's strategy provider, never emitted by a plan.
- Under a strict anchoring rule, none of the 21 TCK scenarios in the F2.2 bucket would translate: the TCK credit
  depends on Decision 5, not on the engine.
- `RETURN DISTINCT` is refused today, so the visited-set shortcut has no Cypher trigger until F39.
