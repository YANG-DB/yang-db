# 7.11 / Q15: Cypher `RETURN` returns only what's listed (design note)

Status: **agreed**, 2026-12-03 (decisions below).  Target release **0.14.0**. See [ROADMAP 7.11](ROADMAP.md) and
[KNOWN_ISSUES Q15](KNOWN_ISSUES.md).

## The problem

The engine returns the whole matched pattern, every element with every ontology property, whatever `RETURN` lists.
`MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN d.name` returns the persons, the `Own` relationships and every field of
each dragon, and fetches all of it from OpenSearch.

What the code does today:

- `MatchCypherTranslatorStrategy.apply` handles the `RETURN` clause (`MatchCypherTranslatorStrategy.java:56`, `:60-70`)
  by running `ReturnClauseNodeCypherTranslator` over the return items (`ReturnClauseNodeCypherTranslator.java:40-50`).
  Only two strategies are registered for return items (`M1CypherAsgStrategyRegistrar.java:79-80`):
  - `ReturnVariableExpression` matches every item and does nothing (`ReturnVariableExpression.java:34-35`, two TODOs);
  - `DistinctExpression` turns the non-standard `distinct(f)` (used by the playground query Q9) into a
    `distinct` constraint on `f` (`BaseFunctionExpression.java:58`, `:89`).
- `CypherTranslator.translate` then sets the projected fields to **every** tag in the pattern
  (`CypherTranslator.java:59`: `AsgQueryUtil.groupByTags(query.getStart())`).
- `AsgQuery.projectedFields` (`AsgQuery.java:129-133`) already exists. Only the CSV cursor reads it
  (`CsvTraversalCursor.java:54`), to pick its columns by tag. V1 has the same field (`Query.java:112-130`), copied
  into the ASG by `QueryToAsgTransformer.java:77`. SPARQL tries to narrow it, but its filter is inverted and keeps
  every tag (`ProjectionPatternTranslatorStrategy.java:47-55`).
- What is fetched: `DefaultSelectionAsgStrategy.java:65-113` (entities) and
  `DefaultRelationSelectionAsgStrategy.java:58-90` (relationships) add every ontology property as a projected `EProp`
  / `RelProp` to any property group that has no projected property yet. The traversal turns these into
  `SelectP` has-containers (`EntitySelectionTranslationStrategy.java:91-96`, `RelationSelectionTranslationStrategy.java:67-77`),
  and the unipop appenders put them into `_source.includes` (`FilterSourceSearchAppender.java:45-60`,
  `SearchBuilder.java:135-140`). A group that already has a projected property is left alone (`:69-72`).
- How rows are built: almost every cursor builds rows in `PathsTraversalCursor.toAssignment`
  (`PathsTraversalCursor.java:135-166`), which knows each element's tag (`pathLabel` for an entity,
  `relTuple._2().geteTag()` for a relationship) and builds the property list in `toEntity` / `toRelationship`
  (`:168-212`). The graph, CSV, inner, hierarchy-flatten, find-paths, forward-paths and projection cursors all reuse
  it. The two exceptions are `CountTraversalCursor` (`:62-91`, counts element labels per path) and
  `NewGraphHierarchyTraversalCursor` (its own `toEntity`, `:126`, `:175`).

Of the 33 playground queries (`examples/dragons/.../playground/openapi.json`, run by `docker/e2e/doc_queries.py`), 32
use `return *` and Q9 returns all three of its variables (`return d1, distinct(f), d2`). **No documented query
changes its rows.** The e2e text-filter and OTel checks use `RETURN d` on single-node patterns, which also don't
change.

## Decisions

### 1. What `RETURN` supports in this step

| Item | Example | In 7.11 | Meaning |
|---|---|---|---|
| Everything | `RETURN *` | yes, unchanged | the whole pattern, every property: today's behaviour, byte for byte |
| Whole variable (node or relationship) | `RETURN p, o` | **yes** | the element with all its properties |
| Property | `RETURN d.name, d.color` | **yes** | the element with only the listed properties (plus its id, type and tag) |
| Mixed | `RETURN p, d.name` | **yes** | per element, as above |
| `distinct(x)` (legacy function, Q9) | `RETURN d1, distinct(f), d2` | yes, as today | the `distinct` constraint on `x`, and `x` is returned whole |
| Alias | `RETURN d.name AS dragon` | no: error | later, with tabular output (see 7.11e) |
| `RETURN DISTINCT` | `RETURN DISTINCT d` | no: error | later; the forward-paths cursor already removes duplicate rows |
| Functions, aggregates, expressions | `RETURN count(d)`, `RETURN d.age + 1`, `RETURN labels(d)` | no: error | |
| `ORDER BY`, `SKIP`, `LIMIT` | `RETURN d LIMIT 1` | no: error | **today these are silently ignored** (see Surprises); `ORDER BY` comes with F17 / F34.4 |
| Path variable | `MATCH x = (a)-->(b) RETURN x` | no: error | |

Anything outside "yes" fails with `Unsupported Cypher RETURN` and a message naming the item and what is supported,
like the `Unsupported Cypher condition` error of Q33 (`CypherUtils.java:228-236`). A variable that is not in the
pattern, or a property its type doesn't have in the ontology, fails the same way.

**Decided (2026-12-03):** refuse `ORDER BY` / `SKIP` / `LIMIT` (Q34), with one exception that F34.4 adds in 0.14.0:
the single-node form `MATCH (n:T) WHERE search.…(n…) RETURN n ORDER BY search.score(n) DESC [LIMIT k]`, run as one
scoring search. A second `MATCH`, `OPTIONAL MATCH`, `WITH` and `UNWIND` are refused too (Q35), in 7.11a.

*The question as it was put:* the `ORDER BY` / `SKIP` / `LIMIT` errors are a behaviour change of their own, for queries that run
today. Recommended: refuse them in 7.11 (the project's rule since Q33), and fix the one known user, the benchmark's
warm-up query (`benchmarks/engine/bench.py:98`), in the same PR. The alternative is to honour `LIMIT n` as a cap on rows,
which is small but is a feature of its own.

### 2. Where the projection happens: both, in two steps

An element that isn't returned **is still matched**: it stays in the ASG, its filters still run and the traversal still
visits it. Only what is returned for it changes.

- **Trimming rows (7.11b), for correctness.** The translator records a *return spec* on the ASG: for each returned tag,
  either "all properties" or the list of properties. `PathsTraversalCursor.toAssignment` drops entities and
  relationships whose tag isn't in it, and `toEntity` / `toRelationship` keep only the listed properties. One place
  serves every cursor that builds on the paths cursor; count and graph-hierarchy get the same filter. This alone
  gives the right answer, whatever was fetched.
- **Fetching less (7.11c), for speed.** `DefaultSelectionAsgStrategy` and `DefaultRelationSelectionAsgStrategy`
  consult the return spec: a returned element gets only its listed properties as projected props, an unreturned one
  gets none (the id field is always fetched, `SchemaFieldsSourceSearchAppender.java:45-66`; with nothing else
  `SearchBuilder` sends `_source: false`). Filters are unaffected (they are query clauses, not `_source`), and so are
  the redundant edge fields that joins need, which `RelationSelectionTranslationStrategy` adds separately.

Why both: trimming is small, sits in one file and can't make a match wrong. Fetching less is where the speed is, but
it touches the planner input; doing it second means 7.11b's tests already pin the expected rows, so 7.11c must only
leave them unchanged and show fewer bytes fetched. Doing only the push-down is not enough: the cursors would still
emit unreturned elements, as id-only stubs.

`RETURN *` (and V1 / GraphQL, which set no return spec) skips both: no spec, no change.

### 3. Result shape per cursor

| Cursor | `RETURN p, d.name` on `(p:Person)-[o:Own]->(d:Dragon)` |
|---|---|
| `paths`, `forwardPaths`, `findPaths`, `inner`, `hierarchyFlatten` | each row (assignment) has entity `p` with all properties and entity `d` with only `name`; no `o`. Entities keep `eID`, `eType`, `eTag`. A returned relationship keeps `eID1` / `eID2`, so its ends can be identified even when they aren't returned |
| `graph` | nodes `p` and `d` as above, no `o` edges. **A returned relationship whose end isn't returned brings that end in as a stub** (id, type, tag, no properties), so the graph has no dangling edge |
| `graphHierarchy` | same as `graph` |
| `csv` | columns follow `RETURN`, in its order: `p.<each property>`, then `d.name`. Today's columns come from a HashMap of every tag and the first row's properties (`CsvTraversalCursor.java:89-117`); with a return spec the header is built from the spec and the ontology, so every row has the same width. An explicit `csvElements` in the request still wins |
| `projection` (to an index, F22) | the projected graph holds what `graph` holds: returned elements with their returned properties, stubs for a returned relationship's ends (`ProjectionTransformer.java:199` looks up the target entity, so it must exist) |
| `count` | counts returned elements only (today: every element of every path, `CountTraversalCursor.java:62-91`) |

`RETURN *` stays byte-for-byte the same on every cursor: checked with `benchmarks/engine/snapshot.py` before and after.

### 4. Compatibility

Today a client gets everything; after the change `RETURN p` gives less. Options:

**Decided (2026-12-03): (A).**

- **(A) On by default in 0.14.0, with a release-note warning. Recommended.** The old behaviour is one edit away for any
  client: `RETURN *` is exactly today's output, so a setting would only keep a mismatch with Cypher alive. No
  documented query changes, and the playground's queries are all `return *` or return every variable.
- (B) A setting (`fuse.cypher.returnProjection`, default on) or a request option to get today's behaviour. More code
  and tests to keep for a path we want to retire; worth it only if a known client relies on `RETURN x` returning more
  than `x`.

The release note says: what changes, an example, "use `RETURN *` to keep today's output", and the new errors
(aliases, `DISTINCT`, functions, `ORDER BY` / `SKIP` / `LIMIT`).

### 5. V1 and GraphQL

- **V1** has no `RETURN`: a V1 query returns every tagged element, which is its contract. It needs no equivalent now.
  The return spec is an ASG field, so a later V1 "select" (or a fixed `Query.projectedFields`) can set it and reuse
  7.11b and 7.11c unchanged.
- **GraphQL** already returns only the selected fields (KNOWN_ISSUES Q15) through its own translator and cursor, and
  sets no return spec, so it is untouched. What is shared is the ASG-level mechanism: if 7.11c works out, GraphQL's
  selection can move onto it later; that is not part of 7.11.
- **SPARQL**: its inverted filter (`ProjectionPatternTranslatorStrategy.java:47-55`) is noted below, not fixed here.

## Tests

- **Unit (translator, `fuse-asg`):** the return spec for `*`, whole variables, properties, mixed, `distinct(f)`; each
  refused item gives `Unsupported Cypher RETURN` naming the item (alias, `DISTINCT`, function, `ORDER BY`, `SKIP`,
  `LIMIT`, unknown variable, unknown property). `RETURN *` sets no spec.
- **Unit (cursors, `fuse-dv-core`):** `toAssignment` with and without a spec; graph stubs; CSV header and row width;
  count of returned elements.
- **Unit (selection):** with a spec, the projected props on each group are exactly the returned ones; without, as
  today.
- **e2e (Docker), new `return_projection_check` in `doc_queries.py`:** for each playground query, rewrite its `RETURN`
  to (a) one variable and (b) one property per variable, run both, and check the rows equal the `RETURN *` rows
  restricted to what's returned (same row count, same ids, only the listed fields). Run it on `paths`, `graph`,
  `csv` and `count`. Plus the refused items above against a live engine.
- **Byte-for-byte:** `benchmarks/engine/snapshot.py` before and after each step; every playground response identical.
- **Benchmark (7.11c):** a `RETURN d.name` variant of Q9 / Q5 shows fewer bytes fetched (OpenSearch response size)
  and no more OpenSearch ops.

## Steps

- **7.11a** Translator: parse `RETURN` into a return spec on the ASG (`AsgQuery`), set `projectedFields` from it, and
  refuse every unsupported item, and the clauses after the first `MATCH` (Q35); fix the benchmark warm-up query. No row changes yet except the new errors.
  *(small)*
- **7.11b** Rows and fetching, in one PR (decided 2026-12-03): trim in `PathsTraversalCursor`, `CountTraversalCursor`
  and `NewGraphHierarchyTraversalCursor`; stubs for graph and projection; CSV header from the spec; the two default
  selection strategies follow the spec, so OpenSearch fetches only returned properties (`_source` includes, or
  `_source: false` for unreturned elements). e2e `return_projection_check`; a benchmark variant shows the bytes
  saved. *(medium)*
- ~~7.11c~~ merged into 7.11b.
- **7.11d** Docs and release: the Cypher reference page (what `RETURN` supports), the 0.14.0 release note's warning,
  KNOWN_ISSUES Q15 fixed, the AWS guide if response sizes are mentioned there. *(small)*
- 7.11e (later, not in 0.14.0) Aliases, `RETURN DISTINCT`, `LIMIT` / `SKIP`, with a tabular result shape. *(medium)*

## Surprises found while writing this

- **`ORDER BY`, `SKIP` and `LIMIT` are silently ignored today**: nothing in the Cypher translator reads them, so
  `RETURN d LIMIT 1` returns every dragon. Same class of bug as Q33. Should be filed as its own KNOWN_ISSUES entry;
  7.11a refuses them.
- **Only the first `MATCH` clause is read** (`MatchCypherTranslatorStrategy.java:74-75`, `findAny`), so a second
  `MATCH` (or `OPTIONAL MATCH`, `WITH`, `UNWIND`) is dropped without an error. Out of scope here; worth its own entry.
- `GraphTraversalCursor.java:92` compares a `Set` with a `String`, so its tag filter never applies (`entityTags` is
  never filled anyway).
- CSV: columns come from a HashMap (order not guaranteed) and from the first row's properties, so later rows can be
  wider or narrower than the header; `convertToCsv`, `convertCsvElement` and `convertToCsvNoSelection` are unused, and
  `CsvTraversalCursor.java:213` discards the result of `convertProperties`. 7.11b fixes the header for a return
  spec only.
- SPARQL's projection filter is inverted (`ProjectionPatternTranslatorStrategy.java:47-55`) and keeps every tag.
