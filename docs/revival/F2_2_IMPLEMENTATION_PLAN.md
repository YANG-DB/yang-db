# F2.2: variable-length paths, implementation plan

Status: **plan; the owner accepted the recommendation on all nine questions** (2026-12-22). Release **0.19.0**, first item: S4 LDBC SNB and S5
fraud depend on it. Planning only: no engine code changes with this note.

Reads with: [F2_2_VARIABLE_PATHS.md](F2_2_VARIABLE_PATHS.md) (the design note, "the note" below),
[F2_PATHS.md](F2_PATHS.md) (F2.1 `shortestPath()`), [ROADMAP F2](ROADMAP.md),
[KNOWN_ISSUES Q6, Q24, Q38, Q41](KNOWN_ISSUES.md), [traversal budgets](../deploy/aws.md#traversal-budgets),
[the module map](../tutorial/architecture/modules.md#the-layers-are-a-contract).

Code read on `main` at 7b15b1086 (line ranges only). Every class named below exists there unless marked **new**.

## 1. What the note settled, and what is still open

### Settled (by the note's analysis, not yet by the owner)

The note's analysis is sound, and the code read for this plan confirms it. These points are not decisions; they
follow from the code:

- **Translator pattern:** the translator emits the single hop plus an ASG-only mark on the `AsgQuery`, the F2.1
  pattern (`AsgShortestPath`, `AsgQuery.getShortestPath()`). `Rel` and the V1 JSON model stay unchanged, so the
  OpenAPI spec does not change.
- **Refusals** are `FuseError` refusals raised before any search, HTTP 400 (Q39), in F2.1's style.
- **Per-hop search is reused as is:** `DiscreteVertexController.search` goes through `BudgetedSearch` (F26) and
  `ProfiledSearch` (F3), in bulks (`unipop.bulk.start` / `unipop.bulk.max`).
- **The bulk `repeat()` step exists:** `UniGraphRepeatStep` (unipop-core), with `UniGraphRepeatStepStrategy`
  registered by `FuseStandardStrategyProvider` (and by unipop's `StandardStrategyProvider`). No plan op emits it.
- **Relationship uniqueness exists at the cursor:** `DistinctMatches.usesEachRelationshipOnce` (fuse-dv-core, Q24)
  already drops a path that uses one relationship (type and id) twice, on every cursor. F2.2 reuses it for
  correctness. A pruning step inside the repeat is only there to save memory.
- **The planner's counts are exact above 10,000** since #488 (merged): `DiscreteElementReduceController.count` sets
  `track_total_hits`. The cost rule of section 2 multiplies those counts by a fan-out per level, so a capped count
  would have hidden the difference between a large start and a very large one.

### Found while reading the code (not in the note)

| Finding | Where | Effect on the plan |
|---|---|---|
| `PlanCodec` encodes ops by exact class (`type == RelationOp.class`) | fuse-model `execution/plan/PlanCodec.java` | a `RelationRangeOp` subclass must be added to the codec, or storing the plan in `fuse_system` (F35) fails with `UnsupportedPlanException`. The codec's tests cover it |
| More extenders create `RelationOp` than the note names | `StepAdjacentDfsStrategy`, `AllDirectionsPlanExtensionStrategy` (and `ElasticCountStatisticsProvider` builds one for counting) besides the two adjacent strategies | each one either creates the range op for a marked rel, or the plan search must refuse to use that extender for one |
| `DistinctMatches.key` sorts `tag + element` parts and ignores order | fuse-dv-core `executor/cursor/DistinctMatches.java` | with one shared label for every hop, two paths with the same set of relationships in a different order would collapse into one row. Under undirected traversal and node repeats (`a-x-y-z-x-b` and `a-x-z-y-x-b`), Cypher returns both. Positional generated tags (`<relTag>_r<i>`, `<relTag>_n<i>`) make the key order-sensitive with no change to `DistinctMatches`. A unit test must pin this |
| The default cursor is `forwardPaths` (`ForwardOnlyPathsTraversalCursor`), not only `PathsTraversalCursor` | fuse-dv-core `executor/cursor/discrete/` | both map labels to tags through the same `path.labels()` reading: both get the tag change and the tests |
| GTA has a `promise` strategy set beside `discrete` | fuse-dv-gta `strategy/promise/M2PlanOpTranslationStrategy` | the range op is built for `discrete` only; `promise` refuses it with a message, not a translation error |
| The hop's label is `prevTag<dir>nextTag`, set with `.as(label)` | discrete `RelationOpTranslationStrategy` | inside a repeat, that label repeats on every level: `Path.get(label)` then returns a list. The range strategy sets a positional label per level instead (the phase 0 spike checks this works inside `repeat()`) |

### Decided: questions for the owner

**Answered 2026-12-22: the owner accepted the recommended answer to all nine.** Summary: B with a spike and a fallback to A; Cypher semantics (all paths, relationships unique); an upper bound is required, `query.variableLength.maxHops` default 5, allowed 1..8; keep the F26 rules and add `maxPaths` (default 100,000, not measured, a starting value); a label and a filter on at least one end; positional intermediate tags accepted as a public contract; a variable step in the middle of a chain is in phase 1; Cypher only in 0.19.0 (V1 stays on its rewrite); the owner reviews the spike's findings before PR 2. The questions as asked:

1. **Engine (note Decision 1):** build option B, a bounded `repeat()` plan op gated by a phase 0 spike, and fall
   back to option A (F2.1 rungs) if the spike fails? (Recommended: yes. C, a separate BFS executor, not now.)
2. **Semantics and cycles (Decision 2):** return all paths with relationship uniqueness, as Cypher does: nodes may
   repeat, relationships may not, one row per path, and the count cursor counts paths. Or return distinct endpoints
   with a visited set? (Recommended: Cypher's. The visited set comes later, only for `RETURN DISTINCT` (after F39)
   and the `neighbourhood` cursor.)
3. **Max-depth cap (Decision 3):** require an upper bound and refuse `*` and `*n..`? Or cap open forms at the
   maximum and flag the answer? Default and range for `query.variableLength.maxHops`: **5, allowed 1..8**
   (recommended; S9 Q3 needs 5), or **4, allowed 1..6** like `shortestPath`?
4. **Performance bounds at the cap (Decision 4):** keep the F26 rules (422 by default, `truncate` on request) and
   add a new budget key `maxPaths` (partial paths held at one level)? If yes, what default? (Recommended: yes. For
   the default: 100,000, the same as `maxFrontier`'s interactive row in aws.md. Not measured; it is a starting
   value until a run.)
5. **Anchoring (Decision 5):** require a label **and** a filter on at least one end (recommended: safest on a real
   domain, but almost no TCK scenario in the F2.2 bucket would translate). Or a label **or** a filter, with budgets
   as the guard (more TCK credit, more risk of a large scan)?
6. **Result shape:** a `RETURN p` / paths-cursor row shows the intermediate nodes and relationships under generated
   tags `<relTag>_r<i>` / `<relTag>_n<i>`, as F2.1 shows its anonymous intermediates. Clients see these tags in the
   result, so they become a public contract. Accept them? Or keep intermediates out of every cursor except
   `RETURN p`? (Recommended: accept, as F2.1.)
7. **Scope of the first release:** is a variable step in the middle of a chain (`(a)-[:T*1..2]->(b)-[:U]->(c)`)
   in phase 1, as the note says, or does it wait for a later phase so the first PRs are smaller? (Recommended: in
   phase 1; it is one plan op either way, and S4 IC1 does not need it, S5 might.)
8. **V1 JSON queries:** Cypher only in 0.19.0, and the V1 `RelPattern` / `/graph/api/findPath` stay on their
   current rewrite (`RelationPatternRangeAsgStrategy`)? (Recommended: yes; moving V1 onto the op is a later item.)
9. **Go / no-go after the spike:** may the build go on to PR 2 when the spike passes, or does the owner want to
   review the spike's findings first? (Recommended: review first; the spike is the gate for the expensive part.)

## 2. Changes by module

Layers from [the module map](../tutorial/architecture/modules.md#the-layers-are-a-contract). Every change is in an
existing module and depends only on lower layers: **no new module edge**.

| Module (layer) | Change | Reused |
|---|---|---|
| `fuse-model` (L0) | **new** `asgQuery/AsgVariableLength` (rel eNum, `n`, `m`; key `query.variableLength.maxHops`, default and limit per Q3), a field on `AsgQuery` beside `shortestPath`. **New** `execution/plan/relation/RelationRangeOp extends RelationOp` carrying `(n, m)`. `PlanCodec` encodes and decodes the new op. `budget/BudgetScope`: a `maxPaths` count per level (if Q4 is yes) | the `AsgShortestPath` pattern and tests; `RelationOp`; `BudgetScope`'s breach handling |
| `fuse-asg` (L3) | `StepPatternCypherTranslatorStrategy.apply(RelationshipPattern, …)`: accept the supported forms and emit the mark; refusals in a **new** `VariableLengthCypherRules` (beside `ShortestPathCypherRules`; `variableLengthOutsideShortestPath()` goes away). `MatchCypherTranslatorStrategy` keeps `applyShortestPath` unchanged. `AsgCypherModule` reads and checks `query.variableLength.maxHops`, as `shortestPathMaxHops` does | the anchoring and same-variable checks of `ShortestPathCypherRules` (moved into a shared helper if both use them, not copied); Q6, Q9 and Q41 messages |
| `fuse-core` (L2) | `QueryDriverBase.create`: refuses a marked query until PR 4 lands (so a half-built feature never runs as one hop), then lifts the refusal. Refuses the projection cursor and saved results with the mark, as F2.1 does. **Check:** the ASG rewrite keeps the mark on the `AsgQuery` (F2.1's mark is read before the rewrite; F2.2's is read by the planner, after it) | F2.1's refusal code path and `FuseError.Refusal` |
| `fuse-dv-core` (L4) | `TraversalBudgetSettings`: the `maxPaths` key. `PathsTraversalCursor` and `ForwardOnlyPathsTraversalCursor`: map the positional tags `<relTag>_r<i>` / `<relTag>_n<i>` back to the plan's rel and entity. Count cursor: counts paths. `NeighbourhoodCursor` unchanged | `DistinctMatches` (uniqueness and the row key, unchanged); F2.1's anonymous-intermediate rendering |
| `fuse-dv-unipop` (L3) | nothing in main code if the spike passes. Tests: repeat over the discrete controllers | `UniGraphRepeatStep`, `UniGraphRepeatStepStrategy`, `BudgetedSearch`, `ProfiledSearch`, `DiscreteTraversalTest`'s set-up |
| `fuse-dv-gta` (L5) | **new** `discrete/RelationRangeOpTranslationStrategy`, registered in discrete `M2PlanOpTranslationStrategy` beside `OptionalOpTranslationStrategy`: `repeat(<the one-hop body> .otherV() <type check of the far end>).emit(loops >= n).times(m)`, a positional label per level, and a pruning filter that calls `DistinctMatches.usesEachRelationshipOnce` on the partial path. `promise/M2PlanOpTranslationStrategy`: refuses the op | the body is built by calling the existing `RelationOpTranslationStrategy`, `RelationFilterOpTranslationStrategy` (the inline `{k: v}` group) and the entity type constraint, not a copy of them; `OptionalOpTranslationStrategy` shows how to build a child traversal |
| `fuse-dv-epb` (L6) | `StepAncestorAdjacentStrategy`, `StepDescendantsAdjacentStrategy`, `StepAdjacentDfsStrategy`, `AllDirectionsPlanExtensionStrategy`: build a `RelationRangeOp` for the marked rel (reversal flips `Rel.Direction` and keeps `(n, m)`). Cost: a rule beside `EntityRelationEntityPatternCostEstimator`, `sum(k = n..m) N0 * f^k`, capped at `maxNodes` | the one-hop fan-out `f` the estimator already computes; #488's exact counts |
| `fuse-service` (L7) | none expected. The refusal-to-400 mapping is already generic (Q39) | |
| `fuse-mcp` (outside) | the `yangdb://guide/cypher` resource: the supported forms and refusals, each one backed by a refusal test | its existing guide pattern |

What gets simpler or removed: `ShortestPathCypherRules.variableLengthOutsideShortestPath()` and its special case in
`StepPatternCypherTranslatorStrategy`; the Q38 "planned (F2.2)" message.

## 3. Pull requests in order

Each PR follows the CLAUDE.md rules: ROADMAP, the site's "Where the project is heading" and a dashboard snapshot
in every PR; tests for every use case touched; `docs/deploy/aws.md` where the PR touches budgets or config. The
sizes are estimates in units (EFFICIENCY.md section 2), with new territory at about $10 a unit.

| # | PR | Scope | Size | Model |
|---|---|---|---|---|
| 0 | this plan | docs only | 0.5 u | Sonnet |
| 1 | spike: `repeat()` over the discrete controllers | test-only, plus the findings added to the note | 1 u | Opus |
| 2 | translator, mark, refusals, config key | fuse-model, fuse-asg, fuse-core (driver refusal) | 2 u | Opus; tests to the spec by Sonnet |
| 3 | plan op, codec, extenders, cost rule | fuse-model, fuse-dv-epb | 2 u | Opus |
| 4 | GTA strategy, pruning, cursor tags; driver refusal lifted | fuse-dv-gta, fuse-dv-core, fuse-core | 2-3 u | Opus |
| 5 | `maxPaths` budget (only if Q4 is yes) | fuse-model `BudgetScope`, fuse-dv-core settings, aws.md | 1 u | Opus |
| 6 | e2e oracle and cases, TCK re-run, docs | docker/e2e, docs | 2 u | Sonnet; Haiku watches CI |

### PR 1: spike (go / no-go for option B)

- **Scope:** a `DiscreteTraversalTest`-style test in fuse-dv-unipop (embedded node, Dragons-like data) that runs
  `repeat(outE(T).otherV()).emit(loops >= n).times(m)` on the discrete controllers, with a hand-built traversal
  shaped the way the GTA will build it. It checks:
  (a) the edge constraint (`has(CONSTRAINT, …)`) is folded into the controller's search **inside** the repeat (the
  Fuse strategies are applied to child traversals);
  (b) one search per bulk per level, not per traverser (count the searches with the F3 profiling client);
  (c) a positional label per level comes out in `path.labels()`;
  (d) `bothE()` gives the two documents of one undirected edge the same id, so uniqueness keys on the logical id
  (note section 2);
  (e) `BudgetedSearch` counts every level.
- **Tests:** the spike's own test stays as a regression test if B is chosen.
- **Risks:** the repeat step's bulking may not reach the controllers, or path labels inside a repeat may break the
  cursor mapping.
- **Stop point:** if (a) or (b) fails and a fix is not obvious within the PR's 1 u, stop and report. Then the owner
  chooses between option A (about 5 u, same-type chains only) and a deeper unipop fix (re-estimate).

### PR 2: translator, mark, refusals, config key

- **Scope:** section 2 rows fuse-model (mark only), fuse-asg, fuse-core (the driver refuses a marked query:
  "variable-length paths are translated but not executed yet"; only in this window between PRs).
- **Tests first:** characterization tests on today's behaviour that PR 2 keeps: the one-hop translation, F2.1's
  `shortestPath` forms, the Q9 and Q41 refusals (most exist in `CypherShortestPathTranslatorTest` and the
  translator tests; add the missing ones before changing the code). Then one test per supported form of the note's
  section 1 (mark values `n`, `m`, direction, inline properties, `p =`), one per refusal row (message and HTTP 400
  through `/run` and `/validate`), and the config key's bounds (like `AsgCypherModuleShortestPathConfigTest`).
- **e2e:** one refusal case per row via `/run` (cheap, no oracle needed).
- **Docs:** `docs/spec/cypher-coverage.yml` row `pat-varlength` evidence moves to the new refusal tests (still
  `refused`); KNOWN_ISSUES Q38 note.
- **Risks:** the ASG rewrite drops or copies the mark. Check before writing the planner PR.
- **Stop point:** if a form needs list expressions or `length(p)` to be useful, refuse it and log it for F43; don't
  widen the PR.

### PR 3: plan op, codec, extenders, cost rule

- **Scope:** `RelationRangeOp`, `PlanCodec`, the four extenders, the cost rule.
- **Tests:** plan for each form, and the reversed plan (direction flipped, `(n, m)` kept); `PlanCodec` round trip
  of the new op; the cost on a stub statistics provider (a larger `m` costs more, and the anchored end is chosen
  first); characterization tests first for the extenders whose `RelationOp` creation changes.
- **Risks:** an extender that is not changed plans the marked rel as one hop. A test runs every registered
  extender set against a marked query and checks that none of them does.
- **Stop point:** if the cost rule needs statistics the count-based provider does not give, use the cap
  (`maxNodes`) as the estimate and log a follow-up. Don't build a new statistics source.
- **Built (2026-12-22):** `RelationRangeOp.of(query, rel)` gives the range op for the marked rel and a one-hop op
  for any other. The four extenders call it. The cost rule is `EntityRelationEntityPatternCostEstimator.rangeEstimate`:
  `sum(k = n..m) N1 * f^k`, where `f = R / N1` is the one-hop fan-out that the estimator already computes, capped at
  `fuse.traversal.budget.maxNodes` when that key is set (read through `CostEstimationConfig.fromConfig`). Found while
  building it:
  - The cost patterns (`RegexPatternCostEstimator`) match op class names exactly, so the relationship group now
    also accepts `RelationRangeOp`.
  - `RedundantFilterPlanExtensionStrategy` and `RedundantSelectionFilterPlanExtensionStrategy` copy the far end's
    filter onto the relationship filter. On a range op that filter would hold on every hop, so they leave a range
    op's plan unchanged.
  - The shipped configuration (`EpbDfsCountBasedRedundantModule`) uses no pattern estimator. It counts a plan's
    first one or two ops and keeps that cost for every later step, so the range rule applies only to the pattern
    estimators (M1, M2 and the rule-based configurations). In the shipped configuration the anchored end still
    goes first, because it has the smaller start count, but m does not change the plan's cost. **Follow-up:** a
    range-aware step cost for the count module would need a one-hop count per plan step. It is not built here.
  - The `promise` GTA strategy matches `RelationOp` with `isAssignableFrom`, so it would translate the range op
    as one hop. That stays unreachable while the driver refuses marked queries; PR 4 adds the refusal.

### PR 4: GTA strategy, pruning, cursor tags; the feature runs

- **Scope:** `RelationRangeOpTranslationStrategy` (discrete), the `promise` refusal, the pruning filter, the tag
  mapping in both paths cursors, count = paths, driver refusal lifted.
- **Tests:** the Gremlin string for each form (as the GTA tests do today); pruning on a stub path; the tag mapping
  (`_r<i>` / `_n<i>`) in `PathsTraversalCursor` and `ForwardOnlyPathsTraversalCursor`; `DistinctMatches` keeps two
  paths that use the same relationships in a different order (section 1 finding); an IT on an embedded node: rows
  for `Person-[:Know*1..3]-Person` against an in-test enumerator, an undirected 2-cycle never reuses an edge, budgets
  `fail` gives 422 naming the budget, `truncate` sets the flag; F3 profile shows one step per level.
- **e2e:** first happy-path case on the Dragons data (`Person-[:Know*1..2]->Person` with a filter on `a`) against
  the oracle of PR 6. If PR 6 is not merged yet, the case goes in with PR 6.
- **Risks:** row order is search order; F35 durable cursors replay to an offset (note section 5). Checked in a
  later phase, not here: record it in KNOWN_ISSUES if the order is not stable.
- **Stop point:** if the generated tags break the projection (Q15) of named items, refuse projection beyond `a`,
  `b`, `p` and `*` in the first release, and log it.
- **Built (2026-12-22):** `RelationRangeOpTranslationStrategy`, registered in both discrete sets (M1 ships with the
  Dragons assembly, M2): `repeat(<hop> .otherV().as(<hop>_n) .filter(eachRelationshipOnce)).emit(loops>=n).times(m)`,
  the hop built by the set itself from the one-hop `RelationOp` and its `RelationFilterOp`. b's `EntityOp` labels the
  repeat's last node (no `otherV()`); its `EntityFilterOp` checks b's type and filter. The promise translators refuse
  the op. The paths cursors (and the count, csv and graph cursors built on them) number the levels:
  `<relTag>_r<i>`, `<relTag>_n<i>`; `DistinctMatches.key` numbers a repeated label, so the order of the levels counts.
  The count cursor counts each pattern variable once per path. The cursor and query drivers refuse every cursor not built on the paths cursor (paths, forwardPaths, graph, csv and count run), also when a cursor is asked for after the query is stored.
  Found while building it:
  - **Q63:** the engine's traverser left its path out of `equals`, so TinkerPop merged two partial paths that reach
    one node at the same level, and the second's rows became copies of the first's. Fixed in `ThinPathTraverser`.
  - Named-item projection (Q15) works with the generated tags: they are not in the return spec, so `RETURN a, b`
    drops the levels and `RETURN p` / `RETURN *` keep them. The stop point did not trigger.
  - The F3 profile shows the range op as one step (the hop's label), with one search per level; a step per level
    (note section 5) is not built: the controller does not know the level.
  - The Docker e2e gets one directed case (rows counted on the stored edges); PR 6 adds the path oracle.
  - That case found Q64: the engine plans through `UnionPlanSearcher`, whose query split dropped the mark, so the
    range ran as one hop (8 rows for 95 paths). Each split now keeps the mark; checked on a local engine (95 rows).

### PR 5: `maxPaths` budget (only if Q4 is yes)

- **Scope:** the key in `TraversalBudgetSettings` and the cursor's `budget`, counted in `BudgetScope` per level.
- **Tests:** breach with `fail` (422) and with `truncate` (rows found so far, flagged), and the cursor's `budget`
  lowering it, as the F26 tests do for the other keys.
- **Docs:** `docs/deploy/aws.md` "Traversal budgets" gains `maxPaths` and `query.variableLength.maxHops`, with
  "not measured" where there is no run.

### PR 6: e2e oracle, cases, TCK, docs

- **Scope:** `docker/e2e/doc_queries.py` gains an edge-unique path enumerator (all paths of length n..m) next to
  `_bfs`, and a `variable_length_check` beside `shortest_path_check`.
- **e2e queries to add** (Dragons sample, each against the oracle; the exact names come from the data):
  - `MATCH (a:Person)-[:Know*1..3]-(b:Person) WHERE a.name = '<x>' RETURN *` (undirected, rows)
  - `MATCH (a:Person)-[:Know*2]->(b:Person) WHERE a.name = '<x>' RETURN b` (fixed length, projection)
  - `MATCH p = (a:Person)-[:Know*..2]->(b:Person) WHERE a.name = '<x>' RETURN p` (whole path)
  - `MATCH (a:Person)-[:Own]->(d:Dragon)-[:Fire*1..2]->(e:Dragon) WHERE a.name = '<x>' RETURN *` (mid-chain, mixed
    types; if Q7 keeps it in phase 1)
  - the same with the `count`, `graph`, `csv` and `neighbourhood` cursors (count = number of paths)
  - budgets: a deep query on a low `maxFrontier` gives 422; with `truncate` it gives the flag
- **TCK:** re-run in CI; record the internal numbers in `docker/tck/results.json` only.
- **Docs:** `docs/cypher-compatibility.html` and `docs/spec/cypher-coverage.yml` (`pat-varlength` to `supported`
  for the phase 1 forms), `docs/tutorial/sample/dragons/cypher-return.md` (a cost and error section, as for F2.1),
  `PROJECT.md` limitations, `docs/info/mcp.md` and the MCP guide resource, KNOWN_ISSUES Q38 closed for F2.2, the
  note's status to "built (phase 1)".
- **Risk:** the Dragons `Know` graph is small; it does not show cost. Cost waits for S4 (section 6).
- **Built, 6a (2026-12-22): the e2e oracle and cases.** `doc_queries.py` gains `_relationships`, `_adjacency` and
  `_paths` (the edge-unique walks) beside `_bfs`, and `variable_length_check`, which replaces PR 4's count-only case. Each
  case compares rows with the oracle walk for walk; the F2.2 refusal rows moved there from `shortest_path_check`. Run on
  a local engine (embedded OpenSearch, tutorial data); every case passes. Found and fixed:
  - **Q66:** the graph cursor failed (500) on a row with a level node: its generated tag is not in the query.
  - **Q67:** a `maxFrontier` breach with `fail` answered 201 with rows missing (any query, not only F2.2): the logging
    search wrapper swallowed the refusal.
  - The union split now keeps the projected fields (only the plan description read them; Q64 note).
  - Paging under `maxPaths`: the count adds up over the pages, so pages hold the walks one page holds; with `fail` the
    refusal comes on the first page, because the first page already reads a level in bulk.
  The docs (6b) are not in 6a.
- **Built, 6b (2026-12-22): the docs.** The cursor-by-budget table (from PR 505's evidence) in `traversal-budgets.md`
  with the Q67 and Q68 notes; a "Variable-length paths" section in `cypher-return.md` (plain code blocks, because the
  page check runs every `cypher` block); the `pat-varlength` row's note in `cypher-coverage.yml` and the regenerated
  `cypher-compatibility.html`; `PROJECT.md`, `overview.md`, `mcp.md`, `mcp-openalex.md`, the MCP cheat sheet and its
  hint (`AgentGuidance`), `aws.md`. The ROADMAP, `docs/index.html` and the dashboard snapshot are left to the docs batch.
  Not measured: the cost on a large graph.

## 4. Test and TCK plan

| Use case | Unit | Translation / plan | IT (embedded node) | Docker e2e |
|---|---|---|---|---|
| each supported form | translator emits the mark (PR 2) | plan op and Gremlin string (PR 3, 4) | rows vs enumerator (PR 4) | rows vs oracle (PR 6) |
| each refusal | message (PR 2) | | | 400 via `/run` (PR 2) |
| direction `->` `<-` `-`, reversed plan | (PR 2) | reversed plan (PR 3) | | directed and undirected oracle (PR 6) |
| relationship uniqueness, node repeats allowed | pruning on a stub path (PR 4) | | undirected 2-cycle (PR 4) | (PR 6) |
| order-sensitive row key | `DistinctMatches` with positional tags (PR 4) | | | |
| plan storage | `PlanCodec` round trip (PR 3) | | | |
| cost | stub statistics (PR 3) | | | |
| budgets, `maxPaths` | `BudgetScope` per level (PR 5) | | 422 and `truncated` (PR 4, 5) | (PR 6) |
| cursors: paths, forwardPaths, graph, count, csv, neighbourhood | tag mapping (PR 4) | | count = paths (PR 4) | each cursor (PR 6) |
| refused cursors: projection, saved results | driver (PR 2) | | | |
| profile | | | one step per level (PR 4) | |
| unchanged behaviour | one hop, F2.1, Q9, Q41: characterization first (PR 2) | | | existing e2e stays green |

- **TCK:** translate-only, as F36. The scenarios in the F2.2 bucket of `docker/tck/results.json` are re-run in CI
  after PR 2 and PR 6. How many move depends on Q5 (anchoring) more than on the engine; the note's section 7 has the
  internal reading. Numbers stay in `results.json` and internal notes, not on public pages: here, **not measured**
  for this plan.
- **Coverage delta:** reported per PR from the CI `coverage` artifact. Not measured yet.

## 5. Estimate card (whole feature)

An estimate, not a measurement.

```
Task:         F2.2 variable-length paths, phase 1 (PRs 1-6 above)
Size:         L = 9.5-10.5 u (spike 1, translator 2, plan 2, GTA and cursors 2-3, maxPaths 1, e2e and docs 2)
Plan:         Opus: PRs 1-5 (planner, translator, executor: they change query answers);
              Sonnet: PR 6 and test files written to a spec; Haiku: CI watches
Complexity:   not measured (run complexity.py on the touched files at the start of each PR)
Tests:        section 4; every touched use case gets a test, characterization tests first
Estimate:     ~$95-105 at $10/u (new territory); range $70-150; about 3.5-4 active hours
              (0.36 h/u); plus the owner's review time
Cheaper/faster: option A (F2.1 rungs) about 5 u, saves about half, but same-type chains only, no dedup of
              searches, no mid-chain step: not enough for S4/S5. PR 5 can be skipped (save 1 u) if Q4 is "existing
              keys only". PRs 3 and 4 can't run in parallel (4 needs 3's op). PR 6's oracle can be written in
              parallel with PRs 3-4 by a Sonnet agent.
Questions:    section 1, Q1-Q9
```

## 6. Dependencies

| Item | Relation to F2.2 |
|---|---|
| **#488 planner count cap** (merged) | done: exact counts above 10,000, which the cost rule (PR 3) builds on |
| **F2.1 `shortestPath()`** (0.15.0) | reused: the mark pattern, the refusal style, the e2e oracle. Not changed: `shortestPath` keeps its rung ladder. Moving it onto the range op is a later idea, not in this plan |
| **F26 budgets** (0.17.0) | reused as is; `maxPaths` added (Q4) |
| **F29 neighbourhood cursor** | works unchanged; the cheap answer to "who is within n hops" |
| **S4 LDBC SNB** (0.19.0) | needs PR 4 for IC1 `KNOWS*1..3`. The distance (`min(length(path))`) also needs F43 and aggregates; IC12 needs `*0..` (phase 2). S4 data loading can start in parallel; its variable-length queries wait for PR 4 |
| **S5 fraud / transfers** (0.19.0) | needs PR 4 for transfer chains with per-hop inline equality. A time window on every hop needs `all(x IN r WHERE …)` (Q35 / F42), out of scope: S5 states it as a gap |
| **S3 IMDb** (0.19.0) | uses F2.1 for degrees of separation; F2.2 optional |
| **S6 Offshore Leaks** | F2.1, or F2.2 with both ends anchored |
| **S9 OTel** | `Calls*1..2`, `ChildOf*1..5` (needs `maxHops` >= 5, Q3) |
| **F39 `RETURN DISTINCT`, F43 path functions and type union, Q41 untyped** | later phases (visited-set mode, `length(p)`, `[:A\|B*]`, `[*]`): refused in phase 1 |
| **F35.3b durable cursors** | needs a stable row order across a restart (note section 5); checked in phase 2 |

Later phases, not estimated here: `*0..`, `RETURN r`, two variable steps in one `MATCH`, the visited-set mode,
V1 `RelPattern` / `findPath` on the op.
