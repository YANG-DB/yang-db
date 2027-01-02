# Known Issues

Confirmed defects found while reviving the project (2026-11). Found by loading the Dragons tutorial data through the
REST API and running every example query in the docs, with expected results computed from what is actually stored
in OpenSearch. Status is tracked in the [ROADMAP](ROADMAP.md) checklist.

## Loader

### L1 — Relation endpoint types rewritten · **fixed**
`CSVTransformer.populatePropertyFields` picked the ontology pair by destination type only, then looped over every match,
so the last pair's source type won. All `OriginatedIn` edges were stored as Person→Kingdom (CSV: Dragon/Horse→Kingdom)
and all `RegisteredIn` edges as Horse→Kingdom (CSV: Guild→Kingdom). Now matches source *and* destination type; a row
with no matching pair is reported as a failure.

### L2 — Pre-1970 epoch-millis dates dropped · **fixed**
`DataLoaderUtils.parseValue/validateValue` had no epoch-millis parser; positive values happened to parse via a fallback,
negative ones (before 1970) failed. Property values that fail validation are dropped silently (69/100 tutorial
persons lost `birthDate`); for time-partitioned relations (Fire, Freeze) the failure aborted the whole file.

### L3 — `INSERT` silently overwrites · **fixed**
The `directive` parameter was accepted but ignored: every write used `OpType.INDEX`. Duplicate ids (e.g. Person 367 owns
Dragon 10 *and* Horse 10 → both edges `10_367`) silently overwrote each other while reporting success. `INSERT` now uses
`OpType.CREATE` (duplicates reported as failed items); `UPSERT` overwrites.

### L4 — Time-partition bucket choice · **fixed** (range buckets: each value is the inclusive upper bound)
All Fire/Freeze documents (years 1900–1999) land in `idx_*_1000`; the other three partitions stay empty. Root cause:
a date is routed to the index named exactly after its formatted value (1950 → `idx_fire_1950`, which doesn't exist),
then falls back to the first index in text order (`_1000`). Queries use the same exact-name rule. The Dragons config
and IndexProvider.md describe range buckets that nothing implements. The pattern `YYYY` is week-year (should be `yyyy`).

### L5 — A large CSV load fails as a whole: the loader sends the entire file as one bulk request · **fixed** (F10a, PR #317)
`LoadUtils.load` puts every row of the posted file into one `BulkRequestBuilder`. OpenSearch rejects a bulk that big
(`rejected_execution_exception ... coordinating operation`, indexing pressure: by default 10% of the heap), and the
whole file fails. Found while loading 10 copies of the tutorial data for the benchmark (`docs/benchmark.md`): Fire,
115,030 rows (230,060 documents), fails against the quickstart's 512 MB OpenSearch heap. Workaround: post the file in
pieces (`docker/e2e/load_tutorial.py` `chunk_rows`, which `benchmarks/engine/bench.py` uses: 20,000 rows). Fix: submit the
bulk in batches (by count or bytes) inside the loader.
**Fixed** by F10a: the CSV loader and the graph loader send chunks of at most `load.bulk.maxRows` rows / `load.bulk.maxMb` MB (defaults 10,000 / 5 MB, not measured), retry 429 and `rejected_execution_exception` with backoff, and report a chunk that still fails without losing the chunks already loaded. CI loaded the 10x tutorial data (221,510 rows) with 0 problems. `IndexProjectionCursor` still uses the single-bulk path (follow-up).

### L6 — Only the configured assembly's ontology can be initialised, loaded or queried · **fixed** (F21.1, for 0.12.0)
An ontology registered at runtime (`POST /fuse/catalog/ontology`) is stored and listed, but the engine can't use it.
Several components read the ontology and index provider of the configured `assembly` (`assembly = Dragons` in the
image) and ignore the ontology the request names:
- `DefaultGraphInitiator.init` / `createIndices` / `createTemplate`: `indexProviderFactory.get(assembly)`. `drop()`
  uses the requested ontology correctly.
- `CSVTransformer`, the CSV loader.
- `IndexProviderRawSchema`, the query-time raw schema.
- `GraphElementSchemaProviderJsonFactory`'s injected constructor; its `get(ontology)` ignores its argument.

Found while prototyping the Flights showcase (ROADMAP S1). `GET /fuse/load/ontology/Flights/init` fails with
`No Ontology entityType for value[...]`: it looks up the Dragons index provider's entity types in the Flights ontology.
The CSV loads then fail with `no requests added`.

Workaround: one engine instance per ontology, with `assembly = <Ontology>` and the `<Ontology>.*` settings in
`application.conf`.

Fixed by F21.1: `OntologySchemas` resolves an ontology's accessor, index provider (registered or generated), schema
provider and raw schema by name, cached per name and rebuilt when the ontology is registered again.
- `DefaultGraphInitiator` uses the requested ontology's index provider.
- The CSV loader takes the ontology from the URL (`CSVDataLoader.load(ontology, …)`), and so does the graph (JSON)
  loader. Both build their transformer and raw schema for any ontology other than the assembly.
- `GraphElementSchemaProviderJsonFactory.get(ontology)` builds the given ontology's schema, so queries work too.
- Initialising another ontology no longer rewrites the shared `projection` template; only the assembly's mapping
  writes it. Since 0.13 there is no shared template: each ontology saves to its own `projection_<ontology>` index
  (ROADMAP F22.3).

The Docker e2e suite registers, loads and queries Flights next to Dragons.

Side effect: `POST /fuse/catalog/ontology` also writes the ontology file into the container's `ontology/` directory,
so it persists until the container is recreated.

## Query engine

### Q1 — Undirected pattern executes as directed · **fixed**
`(a)-[r]-(b)` behaves exactly like `(a)-[r]->(b)`. Tutorial query 2 returns 245 of 349 correct relationships.

### Q2 — Relationship endpoint type ignored · **fixed**
Endpoints are matched by id only. Person 42 owns Horse 7 → returned as Dragon 7. Undirected is worse: Person 42 gets
21 "dragons" (the owners of Dragon 42, via the reverse-direction documents).

### Q3 — Edge between two entities with the same id is dropped · **fixed**
`Person:22 → Dragon:22` is stored correctly but never returned.

### Q4 — Relationship ids built without a delimiter · **fixed**
`rType + idA + idB` (e.g. `Fire4465`) collides for different pairs (4→465 and 44→65), so `distinct` loses pairs. All
relationships between the same two entities also collapse into one even without `distinct`, contradicting
query-the-data.md.

### Q5 — Untyped node / label union unsupported · **fixed**
`match (p) return *` returns nothing; `match (p:Person | Dragon)` is a syntax error. Both appear in Queries.md.
Fix: undirected steps use each stored document's own direction and endpoint types; relationship ids are
`<label>:<csv id>`; results key entities by type+id; untyped match skips nested types' nonexistent indices.
Label union: **decided unsupported** (openCypher 9 has no node-label union) — now rejected with an explicit error
suggesting `WHERE p:A OR p:B`. Untyped match: the ASG is correct; the loss is in execution (stream B).

### Q6 — Cycle-closing pattern rejected · **unsupported, explicit error** (docs updated)
Queries.md's "owners who know each other" pattern is rejected by the ontology validator with "Relation with No entity
Attached", even when rewritten as directed. Fix or document as unsupported.

### Q7 — Count filter returns nothing · **fixed** (planner reversed the counted relation)
`Match (p1:Person)-[k:Know]->(p2:Person) WHERE count(k) > 15 return *` returns no results; the stored data has 9
persons with more than 15 outgoing `Know` relationships.

### Q8 — `WHERE p:A OR p:B` on an untyped node crashes · **fixed**
Two causes: the M2 rewrite cast untyped nodes (stream A), and the entity-properties validator treated an untyped
node with no listed types as having no fields and ignored metadata like `type` (fixed in `5cb0117d2`). Verified in
e2e run 4.
`match (p) where p:Person OR p:Dragon return *` → HTTP 500 `EUntyped cannot be cast to ETyped`. This is the
documented replacement for the unsupported label union.

### End-to-end status of Q1–Q4 (2026-11-20)
The first fixes held at traversal level but not through the REST service. The service's planner and cursors take a
different path, which was fixed in later rounds:
- the plan validator rejected an undirected relation walked from its far end
- the entity-filter translation dropped the target's type
- a caching schema provider returned empty lists for one direction
- the forward-paths cursor, the distinct step and unipop's vertex step all keyed by bare id

Checked live on the tutorial data: Q2a 475, Q2 349, Q3 30, Q5 2,437, `match (p)` 1,623, QE 96, QF 7/1/7, all as
expected. Confirmed by e2e run 4 on a freshly rebuilt image (all 21 checks pass).

### Known limitations (not planned)
- Two count filters whose valid start nodes don't overlap get "No valid plan was found".
- An undirected pattern written from a relation's target side (e.g. `(k:Kingdom)-[:RegisteredIn]-(g:Guild)`) is
  rejected by the ontology validator.
- `match (p)` returns at most 1,000 results regardless of `pageSize`.
- The projection cursor projects nothing for a count-filtered query (`WHERE count(k) > n`); plain queries project
  normally (found 2026-11-20 while reviewing the tutorial).

### Q14 — Stored queries were never removed; large ones filled the heap · **fixed** (0.10, Phase 7.7)
Every query is kept in `InMemoryResourceStore`, with its cursor and fetched pages, so that clients can fetch pages
again. Each query has a ttl (`CreateQueryRequest.ttl`, default 5 minutes), but nothing enforced it: the removal method
(`removeOldQueries`) was never called. An earlier version of this entry said queries were removed after the ttl; that
was wrong. A client that doesn't `DELETE` its queries kept every one in memory for good: about 54 MB per stored Q9
at 10× the tutorial data (measured), so a few dozen ran the 1 GB heap out. The store's map was also a plain
`HashMap` shared by concurrent request threads. Fixed: a query is removed once it hasn't been used for longer than
its ttl (using the query, a cursor or a page, or its composite query, counts as use; ttl 0 or less: never), checked
every 30 seconds in the background; the maps are concurrent. Checked live: a query with a 10-second ttl was gone
after 25 seconds; three Q9 queries from `/run` (default ttl, never deleted) took the heap from 33 to 200 MB and were all removed after 316 s, heap back to 34 MB.
`InMemoryResourceStoreTest`.

### Q15 — Cypher `RETURN` doesn't select elements or properties · **fixed** (7.11a/7.11b, for 0.14.0)
The engine always returns the whole matched pattern with every ontology property of each element, whatever the
`RETURN` clause lists: `MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN d.name` returns the persons and the `Own`
relationships too, and every property of each dragon. The OpenSearch requests match: they fetch every property of
every element (`DefaultSelectionAsgStrategy` projects them all into `_source.includes`). Found 2026-11-26 from the
search slow log while checking Phase 7.2. GraphQL is not affected: it fetches and returns the selected fields.
**Fixed (7.11a 2026-12-03, 7.11b 2026-12-03, for 0.14.0):** a selective `RETURN` now returns, and fetches from
OpenSearch, only what it lists; `RETURN *` (and V1, GraphQL) is unchanged, so `RETURN *` keeps the old output. The
change is on by default, with no setting, and a breaking-change entry in the 0.14.0 release notes
(`docs/releases/v0.14.0-draft.md`, 7.11d). Reference page:
[cypher-return.md](../tutorial/sample/dragons/cypher-return.md), checked by `cypher_return_page_check`. Tests:
`CypherReturnTranslatorTest`, `ReturnProjectionCursorTest`, e2e `return_projection_check`.

### Q16 — V1: `some` (OR) between filters on the same property behaved as AND · **fixed** (0.10)
Found while writing the V1 spec (2026-11-26): `height < 165` OR `height > 182` on Person (8 + 9 = 17 persons) returned 0
as an `EPropGroup`/`Quant1`/`RelPropGroup`/`HQuant` with `some`. Cause (2026-11-28): the OR reached OpenSearch intact as
a `bool` `should`, but the query builder merged the two conditions on `height` into one range clause, as it does for
AND, giving "between 182 and 165", which matches nothing. `CompareQueryTranslator` names each range after its field and
`QueryBuilder.range` reused a same-named range in any context. Fixed: ranges are shared only in AND contexts (`must`,
`filter`); in `should` and `must_not` (which had the same flaw: two exclusions became the negation of their AND) each
condition is its own clause. OR between different properties was never affected. Checked live: 17 persons;
`RangeMergeTest`. Every playground query's response is byte-for-byte unchanged.

### Q17 — V1: `WhereByConstraint` without `joinType` returned an empty response · **fixed** (0.10)
`/run` answered 200 with an empty `data` object (a `NullPointerException` at `AsgNamedParametersStrategy.isForEachJoin`):
the JSON reader left `joinType` null, and only the Java constructors set it. Fixed: a missing `joinType` follows the
operator, as the constructors do (`FOR_EACH` for a single-value operator, `FULL` otherwise). The V1 schema still
requires it. `WhereByConstraintJsonTest`; checked live. Still open: an exception during a run can come back as 200 with
an empty body instead of an error.

### Q18 — `/fuse/query/v1/validate` validated before rewriting, unlike `/run` · **fixed** (S13, for 0.15.0)
**Cause:** `QueryDriverBase.validateAndRewriteQuery` validated the translated query before the rewrite strategies ran
and returned that result when it failed; `/run` (`QueryDriverBase.create`) rewrites first, then validates. An
exception while translating or validating escaped to the controller, which answered 200 with an empty body.
**Fix:** `validateAndRewriteQuery` now translates, rewrites, then validates, as `/run` does, and returns an exception
as `valid: false` (validator = the exception's class, error = its message, the same message `/run` reports).
`/validate` still does not plan, so an error the planner finds (`No valid plan was found`, a where-by on an unknown
field) shows only on `/run`. A cycle no longer reaches it as a `StackOverflowError` (Q20, fixed for 0.16.0).
**Tests:** `QueryDriverBaseValidateTest` (fuse-core): `testValidateAcceptsAQueryValidOnlyAfterRewriting`,
`testValidateRefusesWhatRunRefusesAfterRewriting`, `testValidateReportsATransformFailureInsteadOfThrowing`,
`testValidateReportsAValidatorFailureInsteadOfThrowing`; each checks `/run` gives the same verdict. All four failed
before the fix. Not checked live (Docker down locally); CI e2e covers the route.
Not changed: `QueryDriverBase.plan(Query)` (the V1 plan route) also validates before rewriting; flagged here.

Original report:
`validateAndRewriteQuery` transforms and validates but skips the rewrite strategies that `/run` applies first. A query
with a `RelUntyped` runs, but `/validate` answers 200 with an empty body: a validator throws
`NullPointerException` (`CompositeValidatorStrategy.java:55`) on the not-yet-inferred relation type. The same empty
200 answers an unknown relation type, an unknown ontology, a where-by on a missing tag and a non-numeric value for a
numeric property; `/run` reports each with an error (some unclear: `No value present` for the missing tag). The other
way round, `/validate` accepts a where-by on an unknown field and reports two adjacent entities that `/run` lets through
to the planner (`No valid plan was found`). Examples in [docs/spec/v1/rules.md](../spec/v1/rules.md).

### Q27 — Text operators with no OpenSearch translation answered HTTP 500 · **fixed** (F34.1, for 0.13.0)
Found by the text-filter review (2026-12-01; e2e `text_filter_check`, `XFAIL (Q27)`). Cypher `CONTAINS`, and the V1
operators `contains`, `not contains`, `not match`, `not starts with`, `not ends with`, `fuzzy eq` and `fuzzy ne`, fail
the whole query: `contains not supported constraint`. They pass validation and reach
`ConversionUtil.convertConstraint` (fuse-dv-gta), whose `switch` has no case for them. The V1 spec lists them as
supported operators. Any query using one fails, including text filters combined with hops
(`MATCH (p:Person)-[:Own]->(d:Dragon) WHERE d.name CONTAINS 'rax'`).

**Fix:** `ConversionUtil` translates them: `contains` and `ends with` as wildcard patterns of the literal value
(`*x*`, `*x`, with the value's own `*`, `?` and `\` escaped), the `not` forms as the negated text predicates, `fuzzy eq`
/ `fuzzy ne` as `FUZZY` / `UNFUZZY`. `TextQueryTranslator` builds a `fuzzy` query (new in the query builder) and wraps
every negated predicate's positive query in a `must_not`. Tests: `ConversionUtilTextTest`, `TextQueryTranslatorTest`,
and the e2e cases, which pass.

### Q28 — `STARTS WITH` ran on the analysed words of a text field, not on the value · **fixed** (F34.1, for 0.13.0)
Found by the text-filter review (2026-12-01; `XFAIL (Q28)`). Cypher `STARTS WITH` and V1 `starts with` send a `prefix`
query on the property's own field. For a `text` property (Dragons' `name`, `description`) that field holds the
analysed, lower-cased words, and a `prefix` query isn't analysed, so `d.name STARTS WITH 'Ted'` returns nothing (3
dragons are named "Ted …") while `STARTS WITH 'ted'` returns them, and would also match any later word starting with
"ted". The same filter on the start of a hop returns no rows (`p.name STARTS WITH 'N'` with `-[:Own]->`).

`=~` and V1 `like` are right: `LikeConstraintTransformationAsgStrategy` moves them to the `keyword` sub-field, so they
match the whole value and are case-sensitive, as openCypher defines string operators. `ExactConstraintTransformationAsgStrategy`
does the same for `eq`, ranges and sets, but its list of operators has no `startsWith`, `endsWith` or `contains`.

**Fix:** `ExactConstraintTransformationAsgStrategy` moves the string operators (`starts with`, `ends with`,
`contains` and their `not` forms) to the exact field as well. A property with no exact field keeps them on its own
field instead of failing. Test: `ExactConstraintTransformationStringOpsTest`.

### Q29 — `ENDS WITH` matched a whole word instead of an ending · **fixed** (F34.1, for 0.13.0)
Found by the text-filter review (2026-12-01; `XFAIL (Q29)`). `endsWith` is sent as a wildcard pattern made of the value
alone, without the leading `*`, on the analysed field (`ConversionUtil`: `Text.like(expr)`). So
`d.name ENDS WITH 'thrax'` returns nothing and `ENDS WITH 'vermithrax'` returns the 62 dragons with that word anywhere
in the name. **Fix:** `*` + the escaped value, on the keyword sub-field (Q27, Q28).

### Q30 — V1 `match_phrase` returned documents with any of the words · **fixed** (F34.1, for 0.13.0)
Found by the text-filter review (2026-12-01; `XFAIL (Q30)`). `match_phrase "tenetur velit"` on Guild `description`
returns 3 guilds; OpenSearch's `match_phrase` returns 1 (the 3 are those with "tenetur"). `match` and `query_string`
are right. **Cause:** `Text.matchPhrase` (unipop-core) built a `MATCH` predicate, so the phrase became a `match` query.
**Fix:** it builds `MATCH_PHRASE`. Test: `TextQueryTranslatorTest`.

### Q34 — Cypher ignored `ORDER BY`, `SKIP` and `LIMIT` without an error · **fixed** (7.11a refuses them, for 0.14.0)
Found while designing 7.11 and F34.4 (2026-12-03). Nothing in the Cypher translator reads these clauses
(`MatchCypherTranslatorStrategy.manageReturnStatement` passes on only the `RETURN` items), so `RETURN d LIMIT 1`
returns every dragon and `ORDER BY` has no effect. **Fix (agreed):** 7.11a refuses them with "Unsupported Cypher
RETURN"; F34.4 then accepts one form, `ORDER BY search.score(n) DESC [LIMIT k]` on a single-node search, run as one
scoring search. General ordering and limits come later (7.11e). The benchmark's warm-up query
(`benchmarks/engine/bench.py`) uses `LIMIT 1` and changes with the fix.
**Done (7.11a):** all three refused with "Unsupported Cypher RETURN"; unit `CypherReturnTranslatorTest`, e2e
refusals of `LIMIT` and `ORDER BY`. F34.4 adds its one accepted form.

### Q35 — Cypher read only the first `MATCH`; later clauses were dropped without an error · **fixed** (7.11a, for 0.14.0)
Found while designing 7.11 (2026-12-03). `MatchCypherTranslatorStrategy` takes the first `MATCH` clause (`findAny`), so
a second `MATCH`, `OPTIONAL MATCH`, `WITH` and `UNWIND` are removed and the query returns rows it shouldn't. **Fix
(agreed):** refuse them with a message naming the clause, as Q33 did for conditions.
**Done (7.11a):** refused with "Unsupported Cypher clause" naming the clause; `UNION` too. Unit
`CypherReturnTranslatorTest`, e2e refusals of a second `MATCH` and `WITH`.

### Q39 — A Cypher the translator refuses comes back from `/run` as HTTP 500, not 400 · **fixed** (for 0.16.0)
- **Found by** A3 (F2.1, PR #307, 2026-12-07). The F2.1 refusals (for example "Variable-length relationships are
  supported only inside shortestPath()") have the right message but arrive as HTTP 500: the route maps a translator
  `FuseError` to 500. Not specific to F2.1; every translator refusal does this. The F2.1 note asks for 400.
- **Plan:** map translator refusals to 400 in the route (lane C), with a test per refusal class.
- **Fix:** the translator's refusals (`Unsupported Cypher clause / pattern / syntax / condition / RETURN`, `Invalid Cypher
  query`, the F2.1 `shortestPath()` refusals) carry a `FuseError.Refusal`, a `FuseError` subclass that serializes the same.
  `RegistrarsUtils.with` (`/run`, all languages) answers a `Refusal` with 400 and any other `FuseError` with 500, and
  `StandardQueryController.create` (POST `/cypher`, `/:lang`) answers 400 for a refusal, 500 otherwise. The message is
  unchanged. **Client-visible:** the status of a refused query changes from 500 to 400; a client that tested for 500 to
  detect a refusal must now accept 400. `with` also returns after sending an error (it used to go on and send twice).
  Pinned by `RegistrarsUtilsContentNegotiationTest`, `StandardQueryControllerRefusalStatusTest`, the translator tests
  (every refusal is a `Refusal`), `QueryDriverBaseShortestPathTest` (count and projection refusals are `Refusal`, a rung
  that fails validation stays a plain error) and e2e `doc_queries.py` (every refused case is HTTP 4xx).
  **Not changed:** the V1 `/run` route (`runV1`) never sent an error status (a `FuseError` there answers 201); a
  parser error on invalid Cypher (`SyntaxException`) and other planner or validator failures stay 500.

### Q40 — The V1 `plan` route validates a query before rewriting it · **fixed** (for 0.16.0, PR #327)
- **Found by** the Q18 fix (PR #316, 2026-12-08). `/run` and `/validate` now translate, rewrite, then validate;
  `QueryDriverBase.plan(Query)` still validates first, so a query that only becomes valid after the rewrite (an untyped
  relationship, Q19) can be refused by `plan` while `/run` accepts it.
- **Fix:** `plan` translates, rewrites, then validates the rewritten query once, as `/run` and `/validate` do. Pinned by
  `QueryDriverBasePlanTest` (a query valid only after the rewrite is planned, and `/run` and `/validate` agree; a query
  refused after the rewrite is a `PlanValidationError`; a planner failure is `NoValidPlanFound`).

### Q41 — Cypher with an untyped relationship (`-[r]->`, `()-[r]->()`) fails validation instead of running · **open**
- **Found by** the TCK translate-only run (F36.4, 2026-12-08): 23 read-only scenarios (`clauses/match` 11,
  `clauses/match-where` 6, `clauses/return` 3, graph, list and a use case 1 each) end in `error` with "Ontology
  Relation for value[*]", for plain patterns such as `MATCH (a)-[r]->(b) RETURN a, r, b`.
- **Verify first:** the run uses a generated schema-only TCK ontology; the TCK's relationships have types, so the
  untyped form may fail only there (no relation to fan out over). Check the same pattern against Dragons on `/run`
  (Q19 fixed the V1 route; the Cypher route is not covered by that test). If Dragons accepts it, close Q41 as a
  runner artifact and say so in `F36_TCK.md`; if not, this is the most-hit bug of the run, since `MATCH ()-[r]->()`
  is among the first patterns a user writes.
- **Plan:** a Cypher translator test with an untyped relationship on Dragons; then fix or close.

### Q42 — Valid Cypher the parser rejects: `exists { … }` subqueries and `CALL … YIELD *` · **open**
- **Found by** the TCK run: 9 `expressions/existentialSubqueries` scenarios and 1 `clauses/call` scenario end in a
  parser error ("Invalid input '('") on valid openCypher 9. The bundled parser version predates them.
- **Plan:** decide per form: upgrade the parser, or refuse with an "unsupported" message (an `error` is the wrong
  class for valid Cypher). `exists { … }` itself is a feature, see F42.

### Q43 — Valid Cypher that crashes the translator or planner instead of running or being refused · **open**
- **Found by** the TCK run, 5 read-only scenarios that expect no error: `WHERE r.name = $param` on a relationship
  (`MatchWhere1` [9]; a null literal in the translator); a comparison across two unconnected patterns
  (`MATCH (a:A), (b:B) WHERE a.id = b.id`, `MatchWhere3` [2]; "UnionPlanSearcher - No valid plan was found"); a
  validator `Property type mismatch` on a relationship property (`Match2` [5], `MatchWhere1` [8]); and a stack of
  labels (`Match3` [7], "Ontology doesn't Allow such Relation"). Check the last three against the TCK ontology first,
  as in Q41.
- **Also seen, not counted:** three scenarios that expect an error crash with a Java message instead of a refusal
  (`$param` as a node or relationship property map, `Match1` [6] and `Match2` [8], a `ClassCastException`; an
  aggregate in `WHERE`, `MatchWhere1` [15], a null `ConstraintOp`). They are rejected, so the run counts them as
  right, but the message is not one a user can act on.
- **Partly fixed 2026-12-30 (Q119):** `r.name = $param`, `a.id = b.id` and `$param` as a property map are refused with
  a clear message. The mismatch on a relationship property, the stack of labels and the aggregate in `WHERE` are open.
- **Plan:** a translator test per case; each ends as a result or an "unsupported" refusal, never a Java message. Same
  class as Q39 (refusals as HTTP 500).

### Q46 — A new cursor on a query read back from `fuse_system` has no plan · **fixed** (plan read back in 0.18.0, F35.3b PR A)
- **Found by** F35.3a (2026-12-09). After a restart, or on another engine task, a query is read back from
  `fuse_system` with an empty plan: the saved plan JSON (F35.1) is not turned back into a plan. `POST
  /fuse/query/{id}/cursor` on such a query builds its traversal from that empty plan. What it returns has not been
  checked. F35.3a only makes sure the new cursor takes the next free id, not a saved cursor's.
- **Plan:** with F35.3b (read the saved plan back), or refuse the cursor with "post the query again" until then.
- **Fixed** in F35.4 (`feat/f35-4-expiry-cleanup`): a query read back is marked restored, and creating a cursor on it
  answers **409** ("the plan of query ... is not available after a restart or on another engine task; post the query
  again to run it"), saving nothing. What the empty-plan cursor returned was not run locally (the embedded node does
  not start on this machine); a plan with no steps can't be right for a query that had one, so it is refused. Tests:
  `CursorDriverBaseTest`, `StandardCursorControllerStatusTest`, `PersistentResourceStoreIT`.
- **Fixed in 0.18.0** (F35.3b PR A, `feat/f35-3b-plan-codec`): the plan is saved in the compact form of `PlanCodec`
  and read back on the nodes of the ASG read back, so a new cursor on such a query is created. The 409 stays for
  queries saved before 0.18.0, plans with a join, and queries with inner queries. Tests: `PlanCodecTest`,
  `PlanCodecPlannerTest`, `PlanCodecTranslationTest`, `PersistentResourceStorePlanTest`, `CursorDriverBaseTest`,
  `PersistentResourceStoreIT`.
- **Works on a running engine from 0.21.0 only:** until then the engine saved no plan, so the 409 stayed (see the second
  part of Q60).

### Q47 — Creating a cursor on an unknown query answers 500, not the intended error · **fixed** (PR for F35.4)
- **Found by** the F35.3a characterization tests (2026-12-09). `CursorDriverBase.create` on an unknown query returns
  `new CursorResourceInfo().error(...)`. `error()` copies a null page list through `Stream.ofAll(null)`, which throws
  a `NullPointerException`, so the client gets a 500 instead of the "failed fetching next page" error.
- **Plan:** copy an empty list when there is none; test it in `CursorDriverBaseTest`.
- **Fixed** in F35.4: `CursorResourceInfo` copies an empty list when there is none, and the error is a
  `FuseError.NotFound` ("query ... not found ... post the query again") that the cursor route answers with **404**.
  Tests: `CursorDriverBaseTest`, `StandardCursorControllerStatusTest`.

### Q53 — A refused traversal budget answered HTTP 500 on `POST /query/cypher`; the docs said 422 · **fixed**
- **Found by** the S7 live check and the smoke rehearsal (2026-12-12 to 2026-12-14). With `onBreach: fail` a budget
  refusal on `POST /query/cypher` came back as HTTP 500 with the budget text in the error. The F26 docs
  (`traversal-budgets.md`) said 422 on the cursor page route and "the same text in the error" elsewhere, so the status on
  the other routes was never specified.
- **Why nobody noticed:** the rehearsal and the AWS smoke check read the refusal's text, not its status (the status was
  printed, not required), so the check passed with a 500. The 422 on the cursor page route was not checked on a live engine.
- **Root cause** (read in the code, then pinned by tests before the fix): only the page controller caught
  `BudgetExceededException` (422). The routes that fetch a first page themselves go through
  `QueryDriverBase.fetchFirstPage`, where the exception escaped to `create`'s catch-all and became a plain `FuseError`
  (not a `Refusal`), so: `POST /query`, `POST /query/cypher` (and the other `POST /query/{language}`) answered **500**;
  `/query/cypher/run` and `/query/{language}/run` answered **500**; `POST /query/v1/run` answered **201** with the error
  in its body (that route sends the controller's status, always 201); the page route answered **422** in the unit
  test. On a live engine (CI's Docker e2e, once the check required the status) the page route answered **500** too:
  `LoggingCursor`, which wraps every engine cursor, turned the exception into a `FuseErrorException("Cursor Error")`
  without its cause, so no catch for `BudgetExceededException` ever saw it.
- **Fixed** (2026-12-15): one rule, a refused budget is the caller's error, **422** on every route. A new
  `FuseError.Unprocessable` (a `Refusal`) carries it: `fetchFirstPage` turns the exception into one (error code
  `traversal budget`, the same text naming the budget, its limit and the hop); `LoggingCursor` lets the refusal go up
  as it is, and the catches look for it in the causes (`BudgetExceededException.in`); `StandardQueryController.refusalStatus`
  maps it to 422 (another `Refusal` stays 400, any other error keeps its status) for the create routes,
  `createAndFetch`, the `/run` routes (`RegistrarsUtils.with`), `POST /query/v1/run` and the cursor route. The neighbourhood
  cursor's `maxIds` breach (F29) is the same exception and gets the same 422. `truncate` is unchanged (200, `truncated`).
  Other errors are unchanged, including `POST /query/v1/run` answering 201 for an error that is not a refusal (flagged,
  not fixed here; fixed in Q55).
- **Tests:** `BudgetRefusalRoutesTest` (over HTTP with the real routes, controllers and query driver; each route asserts
  422 and the text `traversal budget exceeded: maxNodes=3 at hop 'A'`; before the fix it measured 500, 500, 500, 500, 201
  and 422), `QueryDriverBaseBudgetRefusalTest`, `StandardQueryControllerRefusalStatusTest`,
  `StandardCursorControllerStatusTest`, `StandardPageControllerBudgetTest` (a wrapped refusal), `LoggingCursorBudgetTest`.
  The smoke check and the Docker e2e `budget_check` now require 422 on `POST /query`
  and on the cursor page route (`test_aws_smoke.py`: a 500 with the right text fails).

### Q80 — An undirected hop from a class to another type, such as `MATCH (k:Kingdom)-[o:OriginatedIn]-(a:Animal)`, was refused with a 500 where a 400 is right · **fixed** (#555, 2026-12-24)
- **Found** while recording the F47 showcase page (#550). The engine answered HTTP 500 with "Ontology doesn't Allow such Relation with Entities construct".
- **Cause:** the query driver turned every query the validator refuses into a plain `FuseError`, which the routes answer with 500. It wasn't specific to classes: `(k:Kingdom)-[:OriginatedIn]-(d:Dragon)`, an OR or optional branch only some subtypes have, and any other validator refusal (V1 or Cypher) answered 500 too.
- **Fix:** a query the validator refuses is a `FuseError.Refusal`: HTTP 400 on the routes that create or run a query. The query stays refused, and the message now names the relationship, the types that don't fit, the node, and for an undirected relationship that it is checked from its first node.
- **Left as is:** a `shortestPath()` probe the validator refuses still answered 500; fixed later in Q85. `/plan` and the `/graph/api` routes (`findPath`, `getVertex`, `getNeighbors`) keep the status they had.

### Q85 — A `shortestPath()` probe the validator refuses answered 500 where a 400 is right · **fixed** (#563, 2026-12-25)
- **Found** while fixing Q80 (#555): a query the validator refuses answers HTTP 400 on the routes that create or run a query, but a `shortestPath()` probe (a length below the maximum) that the validator refuses still answered 500.
- **Cause:** the probe threw the refusal as a plain `IllegalArgumentException`, which the ladder reports as an engine error.
- **Fix:** the probe keeps the `FuseError.Refusal`, so the same routes answer 400. The message still starts with the length, such as `shortestPath() length 1: ...`; the error code is now `Query`, as for other refused queries, instead of `shortestPath`. A probe that fails for another reason while it runs still answers 500, including one that runs out of its traversal budget (the final page answers 422 for that; not changed here). `/plan`, `findPath`, `getVertex` and `getNeighbors` keep the status they had.
- **Tests:** `QueryDriverBaseShortestPathTest` (the refusal, and a probe that fails while it runs) and `BudgetRefusalRoutesTest` (over HTTP: 500 before the fix, 400 after).

### Q86 — An index provider posted to the API is lost when the engine restarts · **fixed** for a restart of the same container (0.21); **open** for new or multiple tasks
- **Symptom:** after a restart the ontology is back but its index provider is not. The engine then generates a provider (one index per type, named after the type in lower case), and queries answer 201 with no rows.
- **Cause:** `DirectoryOntologyProvider.add` writes the ontology to the `ontology` directory; `DirectoryIndexProvider.add` only changed a map in memory.
- **Fix:** `add` also writes the provider to the `indexProvider` directory, over the file its ontology was read from. It writes a temporary file and renames it, so an engine that is killed while writing leaves the old file or the new one (not synced to disk: a power failure of the host is not covered). An ontology name that is not a file name is refused (400), and a provider that can't be written is not registered (500).
- **Open:** the directory is on the engine's own disk. New or multiple tasks still need baked files or a later shared store.
- **Flagged here, fixed in Q92:** `DirectoryOntologyProvider` had the same path, write and broken-file problems.
- **Tests:** `DirectoryIndexProviderTest`, and `docker/e2e/provider_restart.py` in CI's Docker e2e job.

### Q87 — A search that fails on the first page is answered as an empty 201 · **fixed** (0.21; owner decision 2026-12-26: fail loudly)
- **Cause:** the logging wrappers of the search controllers (`LoggingSearchController`, `LoggingSearchVertexController`) passed on budget refusals (Q67) and turned every other failure into no results. A missing index, for one, looked like a query without matches; that is what hid Q86. It was not only the first page: each hop's first search was swallowed, on any page. A failure later in a scroll already was an error.
- **Fix (a behaviour change):** a failed search is an error on the query, `/run`, page and `nextPageData` routes.
  - **An index that does not exist: 400.** The message names the index, the types stored in it and the ontology: `no index provider is registered for ontology X; the engine searched index y for Y, which does not exist`, or `index y does not exist; the index provider of ontology X names it for Y`.
  - **Any other failure (a 403, a 429, a timeout, a closed index): 500** with OpenSearch's message.
  - A budget refusal stays 422. An index that exists and is empty stays 201 without rows. An ontology without a provider still works when the generated indices exist.
- **Kept empty on purpose:** a search on nested types alone (`MATCH (p:Profession) RETURN p` in Dragons, or a filter on the professions a hop reached). They are stored in another type's documents and have no index, so OpenSearch is told to ignore a missing one. `docker/e2e/record_example_pages.py --pages map` runs such a query and fails on an error.
- **Left as is:**
  - `POST /query/call` and the `/graph/api` routes (`findPath`, `getVertex`, `getNeighbors`) answer 2xx for every error, as before. A failed search is now in their body as an error, not as no rows.
  - A consistent cursor (`"consistent": true` or `opensearch.paging.mode = pit`) opens its Point in Time on the indices that exist. A missing index is skipped without an error when the plan has others; when it has none (also for a nested type alone) the answer is 500 `invalid id: [null]`.
  - An index pattern (`logs-*`) that matches nothing answers no rows: OpenSearch doesn't report that as a failure.
  - The planner's counts (`LoggingReduceController`) still read a failed count as 0. That affects the plan's cost, not the answer.
- **Tests:** `LoggingSearchBudgetRefusalTest`, `StandardPageDriverMissingIndexTest`, `ElementIndexSearchAppenderNestedTest`, `BudgetRefusalRoutesTest` (over HTTP), `OpenApiStatusesTest`, and `docker/e2e/missing_index.py` in CI's Docker e2e job. A closed index stands for the 500 cases there; a real 403, 429 or timeout was not run.

### Q92 — An ontology's name is written into a file path unchecked; a broken ontology file is read as empty · **fixed** (0.21, 2026-12-26)
- **Found** by the review of #570 (Q86).
- **Symptom:** `POST /fuse/catalog/ontology` with `"ont": "../x"` wrote `x.json` outside the `ontology` directory. The file was not written atomically, so an engine killed while writing left half a file, and the next startup read that as an ontology without types, without an error.
- **Fix:** `DirectoryOntologyProvider` and `DirectoryIndexProvider` share one `ProviderDirectory` (fuse-core). A new name that is empty, starts with `.` or contains `/` or `\` is refused with 400. The file is written to a temporary file and renamed, before the ontology is registered: one that can't be written is not registered (500). A `*.json` file that can't be read as an ontology stops startup, with the file's name in the error; hidden files are skipped.
- **Also changed:** a JSON object without `ont` is not an ontology: it is skipped with a warning in the log. The shipped `mapping.json` (the mapping provider's) and `OntologyStructure.json` are such files; `GET /fuse/catalog/ontology` listed each as an ontology without a name. An ontology that was read from a file with another name is written back to that file, not to a second one.
- **Flagged, not fixed:** (1) an ontology whose name contains "transformation" is written but skipped at the next startup, because such files belong to the transformer provider. (2) `DirectoryOntologyMappingProvider` and `DirectoryOntologyTransformerProvider` still read a broken file as an empty one. (3) `POST /fuse/mapping/register` doesn't look at the answer of `addOntology`, so it says "registered" when the ontology was refused or couldn't be written. (4) `OntologyStructure.json` is not read by any code. (5) `DirectiveType` has no constructor Jackson can use, so an ontology file with `directives` (the OWL importer makes them) can't be read: it was loaded as empty, now it stops startup.
- **Tests:** `DirectoryOntologyProviderTest`, and the POST tests of `CatalogOntologyAiContextTest`.

### Q88 — `DELETE /fuse/query/{id}` answers 500 once the engine has been up as long as a cursor timeout · **fixed for the saved queries and cursors** (F35.3b PR B, 0.21.0; found by the multi-engine experiment); what else the store serves: not checked
- **Measured:** 3 of 3 in a direct test, with the image's timeout of 30 minutes. A second delete of the same query answers 404.
- **Cause:** the `PersistentResourceStore` singleton keeps the request-scoped client it was built with, and `TimeoutClientAdvisor.checkTime` compares that client's age to the timeout. `PersistentResourceStore.deleteDocuments` runs into it after the query's own document is deleted, so its cursors and pages may stay.
- **It also broke reading a saved query back** (measured in PR B, two engines up 14 minutes): the search for the query's saved cursors is refused the same way, so a new cursor or a next page on another task answered 500. The timeout is that of the engine's *first* request that needed the store: 10 minutes when that request made a cursor.
- **Fix:** the store uses the engine-wide client, as the node status and id generator do. Test: `PersistentResourceStoreClientTest`.
- **Remains:** not checked. The fix and its test cover saved queries and their cursors and pages; whether another caller of the store, or a run on an engine up longer than the timeout on AWS, still fails was not looked at (the ROADMAP's older "open" line for Q88 predated the fix).

### Q81 — The engine runs out of memory on a large path query; the maxPaths budget is not a memory limit · **open** (flagged 2026-12-24, ideas only, nothing built)
- **Measured** in [MAXPATHS_COST.md](../benchmarks/MAXPATHS_COST.md) (#551), on one local node with a 1 GB engine, not AWS: a `*1..3` paths query with 183,144 paths ran the engine out of memory with the budget off or set large. Two simultaneous queries that each stayed under the default budget (100,000 partial paths per level per variable-length relationship) also did, 3 of 3 runs.
- **Ideas, not decided:** a cap across all running cursors; a separate, higher cap for `count`.

### Q82 — Requests in parallel could fail, or get another query's conditions without an error · **fixed** in 0.22.2 and in 0.23.0; **0.8.0 to 0.22.1 are affected** · severity: **critical, silent wrong answers** (flagged 2026-12-24, cause and size found 2026-12-30)
- **Am I affected?** Yes, if an engine of these releases gets two or more query requests at the same time. Releases before 0.8.0 were not checked. Nothing wrong is stored in your indices by the queries themselves, but a projection saved from a wrong query keeps its wrong rows. Run the query again, alone, to check an answer.
- **Seen first:** a `NullPointerException` in `CypherUtils.applyStrategies`, once in 3 trials of four simultaneous first requests, and again on an engine that had already answered queries ([MULTI_ENGINE_DISJOINT](../benchmarks/MULTI_ENGINE_DISJOINT.md)).
- **There were three causes**, all in state shared by requests:
  1. **Cypher:** `M1CypherAsgStrategyRegistrar` is one instance for the engine, but every request makes a new translator and so refilled its lists while other requests read them. A translator could miss a strategy, have it twice, or meet a `null`.
  2. **Queries with parameters:** `AsgNamedParametersStrategy`, also one instance, kept the current query in a field, and every query of any language set it. Parameters are used by `POST /query/call` and by V1 queries with an inner query.
  3. **SPARQL:** `M1SparqlAsgStrategyRegistrar` added its strategies again on every query request of any language and never removed them. This needs no parallel requests: the lists grew for as long as the engine ran, and in the test the second translator already gave another translation than the first.
- **Measured before the fix**, with 8 threads that do nothing but translate (a real request also waits for OpenSearch, so expect lower rates, not zero):

  | Requests in parallel | Requests | Failed | Other translation, no error | Of these, more than a repeated condition |
  |---|---|---|---|---|
  | 11 different Cypher queries | 200,000 | 816 | 324 | 75 |
  | The same, with the SPARQL module, as shipped | 200,000 | 662 | 281 | 76 |
  | One Cypher query | 200,000 | 3,147 | 270 | 2 |
  | Queries with parameters, and one without | 20,000 | 4,140 | 7,633 | not counted |

  About half of the failed Cypher requests were refused as "condition not supported", the others were mostly `NullPointerException`. After the fix all are 0, in 200,000 requests a line (the last one was run longer than before the fix).
- **The answers could be wrong, not only fail.** A condition that is only repeated selects the same rows. The others don't:
  - **too many rows:** `WHERE (a:Dragon OR a:Person) AND c:fire` lost `c:fire`, or lost both labels of `a`;
  - **too few rows:** in `p.firstName IN [...] OR p.lastName ENDS WITH 'c' OR p.height > 170`, one branch of the `OR` also got the condition of another;
  - **another request's answer:** a query with parameters ran with the pattern and the values of another request, and a query without parameters got the filter of another. With authentication on, that can be another user's.

  This was read from the translated queries; the wrong rows were not reproduced against OpenSearch.
- **Saved queries stay wrong:** the engine saves a query in its translated form (`fuse_system`), so one translated wrongly is still wrong after an upgrade: delete it and post it again.
- **Until you upgrade:** send queries to an engine one at a time (this doesn't help SPARQL, cause 3). A pause between them (0.1 s in our benchmark script) makes it rarer, not impossible.
- **Fix:** the two registrars build their lists for each call and keep none; the parameter strategy passes the query on instead of keeping it.
- **Tests:** `ParallelCypherTranslationTest`, `AsgNamedParametersStrategyTest` and `SparqlSimpleSelectQueryTranslatorTest` fail without the fix (`-Drequests.race.rounds=1000` runs the parallel ones longer). `ParallelCypherRewriteM2Test` guards the other rewrite strategies, which had no such bug. `parallel_queries_check` in `docker/e2e/doc_queries.py` compares the rows of the playground's Cypher queries on a running engine; it has no query with parameters.
- **Also looked at:** the static and instance fields of the rewrite, planning and Gremlin translation steps. By reading, one more has the same fault: `AsgMappingStrategy` keeps the ontologies of the current query in fields. No configuration uses it, only its test, so it is not fixed here. The planner has no parallel unit test.

### Q83 — LDBC query L10 on SF0.1 answers 422 on the default maxPaths · **open** (flagged 2026-12-24, cause not investigated)
- **Found** while recording the LDBC page (#552): L10 is the one query of the page without a recorded answer (the others are recorded). Not known whether the budget is right to refuse it or the query plan multiplies partial paths.

### Q84 — The loaders may print ok while OpenSearch was killed for lack of memory · **fixed** (0.21)
- **Observed** with `load_ldbc.py`: it reported success while OpenSearch had been killed (out of memory). Other loaders were not checked.
- **Cause:** `load_ldbc.py` and `load_openalex.py` ignored the `csv/load` answer, so a 200 that carried `failures` (or an `error`) counted as ok. `load_flights.py`, `load_imdb.py` and `docker/e2e/load_tutorial.py` already count them; `load_otel.py` and `load_samples.py` check the `_bulk` answer.
- **Fix:** both loaders now raise on any failed row, so the step prints FAIL and the exit code is 1. Tests: `test_ldbc.py` (`test_a_200_answer_that_reports_failed_rows_fails_the_load`), `test_openalex.py` (`LoadCheckTest`).

### Q89 — A Filter entity doubles the terms aggregations of every query that starts at a Derived entity · **fixed** (0.21; found 2026-12-26)
- **Found** while writing [logical-entity-to-query](../tutorial/logical-entity-to-query.md): the slow log showed the same terms aggregation more than once per relationship. One run is while planning (the count cost is cached 10 minutes, `CountCostEstimator.java:86`) and one while executing (`DiscreteElementReduceController.java:93-95`, `DiscreteElementVertexController.java:133-135`).
- **Cause of the doubling:** `DerivedVertexSearch.sources()` deduped on index, id field and source entity only, so a registered `Filter` entity such as `CancelledFlight` added a source on the same index that was searched again. The rows were correct, the work was wasted. Both relationships are read because the search is not told the next hop.
- **Cost:** on the 13,059-flight sample about 1.1 to 2.2 ms per aggregation and no measurable end-to-end difference; large or multi-shard indices not measured.
- **Proposed fix:** skip `Filter`-entity sources in `DerivedVertexSearch.sources()`; about 1 unit, Opus. A wider fix that passes the next hop to the search is about 3 units and not proposed now.
- **Fix:** `sources()` skips a relationship whose source is a `Filter` entity: its documents are its base's, and the schema refuses a `Filter` pair without its base's pair. Several stored source types (Log and Span to Service) are still read one by one. Both relationships of the entity are still read, once while planning and once while executing. Tests: `FilterEntityEventIndexTraversalTest` (`testADerivedEntityIsReadOncePerRelationshipWithAFilterEntityRegistered`), `FilterEntitySchemaTest`.

### Q90 — Range and prefix filters on `id` failed · **fixed** in 0.22.2 and in 0.23.0 (found 2026-12-25)
- **Found** by the multi-engine experiment ([MULTI_ENGINE_DISJOINT](../benchmarks/MULTI_ENGINE_DISJOINT.md)): `h.id >= '10000000'` and `h.id STARTS WITH '1000000'` answered no rows, although 600,496 stored ids are in that range; `h.id = ...` worked.
- **Reproduced** 2026-12-30 on main (one engine, embedded OpenSearch 3.10.1, tutorial data): HTTP 500 `Cursor Error ... all shards failed`, not an empty answer. The experiment's "no error" was not reproduced and is not explained.
- **Cause:** `HiddenQueryTranslator` sent every filter on `id` to the document `_id`. OpenSearch finds whole ids there but refuses range, prefix, wildcard and text queries (`Field [_id] of type [_id] does not support range queries`). `<`, `<=`, `>`, `>=`, `STARTS WITH`, `ENDS WITH`, `CONTAINS` and their `NOT` forms failed, on a hop's far end too. An existing index whose `idField` is a document field was not affected.
- **Fix:** these filters search the `id` keyword field, where the loaders store the same value; `=`, `<>`, `IN`, existence and the `match` operators stay on `_id`. Ids compare as text (`'9'` is after `'10'`) unless the ontology gives `id` a number type.
- **Refused with a 400** that says why (`IdFilterValidationAsgStrategy`), as they would find nothing or the wrong rows: a node type whose ontology `idField` is not `id`, an existing index whose `idField` is `_id`, a node of several types that keep their ids in different fields, and any relationship's id (the CSV loader stores its `id` without the `.out` or `.in` its `_id` ends with). `=`, `<>` and `IN` are not refused.
- **Limit:** an index YANG-DB did not create, declared without an `idField` and holding no `id` field, now finds nothing for these filters, where the query failed before (a `NOT` form finds every row). The engine doesn't read the index mapping here. Declare the `idField`.
- Tests: `IdFilterTraversalTest`, `FlightsEventIndexIdFieldTest`, `IdFilterValidationAsgStrategyTest`, and `id_filter_check` in the Docker e2e, which compares every form with the stored ids.

### Q93 — `toString()` of a count filter with `within` throws a `NullPointerException` · **open** (flagged 2026-12-26 in #575, not fixed)
- **Where:** `AndCountFilterP`. Happens with or without a read-back of the saved plan. Not investigated further.

### Q94 — `POST /fuse/mapping/register` says "registered" when the ontology was refused or not written · **open** (flagged 2026-12-26 in #574, not fixed)
- `register` stores the index provider first (#570) and ignores the answer of `addOntology`. If the ontology write fails, the new provider now survives a restart without its ontology. Also listed in Q92.

### Q96 — On a Point in Time, a `graph` cursor and an async projection delete their own snapshot after the first answer · **fixed** (0.21)
- **Found** by the F35.3b PR C design note ([F35_PR_C_DESIGN](F35_PR_C_DESIGN.md)). With `"consistent": true` or `opensearch.paging.mode = pit`, and more rows than one search returns (10,000 with the shipped `opensearch.scroll_size`): `graph` answered HTTP 500 from the page that needs the next search on, an async projection ended `failed` after 10,000 rows (`using [point in time] is not allowed in a scroll context`). Scroll paging read every row.
- **Cause:** the page driver took a page shorter than asked for as the last one, marked the cursor `done` and deleted its Point in Time. A graph page is always one row, and an async projection answers with none while its drain still reads. `graph hierarchy` had the same pattern (found in the code, not run in Docker).
- **Fix:** the cursor says when it has ended: `Cursor.isExhausted` (by default a page shorter than asked for, as before), and `Cursor.takeDrain` for one that reads on after its answer (first `whenExhausted`, replaced in F35.3b PR C step 2). A cursor of these kinds is now saved as `open` until its last row is read, on scroll paging too; it was `done` from its first page.
- **Checked** in Docker (OpenSearch 2.19.7, one engine, 30,500 rows, pages of 4,000): before, `graph` failed on page 3 and the projection after 10,000 rows; after, both return all 30,500, and no Point in Time is left open. Tests: `PageDriverBaseCursorEndTest`, `IndexProjectionCursorBusyTest`, `GraphTraversalCursorTest`, `NewGraphHierarchyTraversalCursorTest`, `docker/e2e/cursor_handover.py` (10,500 rows, in CI).
- **Left as is then, fixed since (Q96b):** a `graph hierarchy` page size counted the ids of the earlier pages too, so a client that repeated one size never reached the end.

### Q96b — A `graph hierarchy` cursor asked for one page size again and again never ended · **fixed** (0.22.0; found 2026-12-26 in the Q96 fix)
- **Seen:** from the second page on, a repeated page size answered an empty graph although matches were left. The cursor stayed `open`, its Point in Time too until the cursor or query was deleted or expired, and a client reading until a `truncated` flag or a page without rows never stopped.
- **Cause:** `NewGraphHierarchyTraversalCursor` keeps the ids it has counted (those matched by the request's `countTags`) for the whole cursor, and compared that total with the size of one page, both to stop reading and to tell the end (`Cursor.isExhausted`). Also, a page always had one row, even after the last match.
- **Fix:** a page's size counts only the ids no earlier page counted. The page that finds fewer is the last: the cursor is then `done`, its Point in Time is deleted, and a lowered `LIMIT` is flagged there (Q97).
- **What clients see:** the first page is as before. A later page has up to its full size of new ids, so a client that raised the size on each page gets the same matches in fewer, larger pages. An id matched by two counted tags still counts once; one counted on an earlier page is returned again when a new match has it, and is not counted again. After the first page, a page that finds no match has no row (no `assignments`; it was one empty graph), and once a client has read it the query may expire sooner, as with other cursors; a query without matches still answers one empty graph first. A page reads on until it has enough new ids, so with few distinct counted ids and many matches a later page can be large, as the first one always could; the traversal budgets bound it. The same holds for the Dragons example's logical graph cursor, which wraps this one.
- Tests: `NewGraphHierarchyTraversalCursorTest`, `StandardPageDriverBudgetTest`, `PageDriverBaseCursorEndTest`, and `docker/e2e/cursor_handover.py` (10,500 rows in pages of 4,000, on a Point in Time and on a scroll).
- **Left as is then, fixed since (Q104):** a `graph` cursor never answered a page without rows.

### Q99 — A hop returned a node without the properties its relationship holds a copy of · **fixed** (0.22.0; found 2026-12-28 by the F18 Docker e2e)
- **Seen:** `MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a, b` gave the node found second (here `a`) without `name` and `color`, with no error; `RETURN a.name` gave a node with no properties, and a count grouped by `a.name` one group with no name. Only properties the index provider declares redundant on the relationship (Dragons: `Fire`, `Freeze`, `Own`), only on the end found second, and not for a node of several types on a backward or undirected hop (F47).
- **Causes**, all in reading a returned property from the relationship's document instead of the node's: the planner chose the document's side by the node's type (with one type on both sides always the wrong one; the same mistake as Q23, fixed then for filters only); the reader looked `entityB.name` up as one key, but the document holds `entityB: {name: ..}`; and the schema of the `in` copy named its fields after the other side.
- **Fix:** the planner uses the side Q23's fix computes (`RedundantFilterPlanExtensionStrategy.targetEnd`), `DiscreteEdgeConverter` reads the nested field, and `GraphElementSchemaProviderJsonFactory` names the fields as each copy stores them. Tests: `RedundantSelectionFilterPlanExtensionStrategyTest`, `VertexLabelResolutionTest`, `GraphElementSchemaProviderJsonFactoryTest`, and `hop_properties_check` in the Docker e2e, which compares both nodes with their own documents.
- **Left as is:** the copies are written when the relationship is loaded. One loaded before its nodes, or before Q32's fix, holds none, so the property is still missing on the end found second; after a node is loaded again with a new value, that end shows the old one until the relationships are loaded again. In an event index whose document lists several targets (`items: [{id, name}, ..]`) a declared copy such as `items.name` is still not returned: the reader cannot tell which value is whose.

### Q98 — A page's `cursorId` names the query's latest cursor, not its own · **fixed** (projection in 0.21; `paths`, `count`, `forwardPaths` and promise cursors in 0.22.0; found 2026-12-26 in F35.3b PR C step 2 by reading the code)
- These cursors filled `cursorId` from `QueryResource.getCurrentCursorId()`, so with two cursors on one query a page of the first named the second (`subgraph` and `neighbourhood`, which copy the id of the paths page they read, and the GraphQL cursor too). The rows and the page's own URLs were right.
- **Fixed for projection (0.21)**, where it lost rows: the id is part of a saved row's document id, so a second projection of the query could overwrite the first one's rows. Test: `IndexProjectionCursorRunAgainTest`.
- **Fixed for the others (0.22.0)** with the same value, `TraversalCursorContext.getCursorId()`. Clients see the field: it changes only where it named another cursor: with a later cursor on the query (also one refused or deleted since), on an inner query's pages (they said `0`), and on a query read back with cursors that share a number. Test: `PageCursorIdTest`.

### Q97 — A `graph` page is flagged `truncated` before the last page when the engine lowered the query's `LIMIT` · **fixed** (0.22.0; found 2026-12-26 in the Q96 review by reading the code)
- `StandardPageDriver.nextResults` added the flag "on the last page only", and took a page shorter than asked for as the last. A graph or graph hierarchy page is always one row, so every page qualified once the limit had left rows out. A client that stops at a truncated page (the Python client does) missed rows.
- **Fix:** it asks `Cursor.isExhausted` (Q96), as the page driver does to end the cursor. Cursors that don't override it are flagged as before. Reproduced and tested in `StandardPageDriverBudgetTest` with the real graph cursors over stub rows, not in Docker.
- **Left as is then, fixed since (Q96b):** a `graph hierarchy` client that repeated one page size never reached the end, so it did not see this flag unless its first page was already the last.

### Q95 — A consistent (Point in Time) cursor answers 500 `invalid id: [null]` when none of its indices exist · **open** (found 2026-12-26 in #576, not fixed)
- With `"consistent": true` or `opensearch.paging.mode = pit`, a missing index is skipped when the plan has others; when none exists (also a nested type alone) the answer is 500, where the other routes now answer 400 (Q87). Since 0.23.0 (Q132) a consistent cursor on a derived entity alone has a Point in Time too, so it answers 500 in this case, where it answered 400 before.

### Q100 — The engine casts `opensearch.default_search_size` to a 32-bit integer: above 1,073,741,823 rows every query without a limit fails · **open** (found 2026-12-28 in the 100 GB load plan, [LOAD_100GB_PLAN](../benchmarks/LOAD_100GB_PLAN.md), by reading the code; not fixed in the engine)
- **How found:** reading `SearchBuilder.build`, not by a run. The AWS harness sets `opensearch.default_search_size` to twice the rows it loads (Q69's scan cap). Twice 1.4 billion rows is 2.8 billion, which the cast turns into -1,494,967,296, and OpenSearch's request builder refuses it: `[size] parameter cannot be negative`. Checked against OpenSearch 3.10.1's request class, **not** through the engine, and not at that row count.
- **Effect:** a setting above 2,147,483,647 (or a harness doubling more than 1,073,741,823 rows) makes every search without its own limit fail instead of clamping or refusing the setting at start.
- **Worked around** in the harness (`smoke.sh` `budget_overrides`): the value never passes 2,147,483,647, with a test. The engine is not changed: the fix is to clamp or refuse the setting where the configuration is read.

### Q101 — A load request keeps one bulk in flight: a single load cannot use more than one write at a time · **fixed** (opt-in: `load.bulk.inFlight`, default 1; found 2026-12-28 in the 100 GB load plan, [LOAD_100GB_PLAN](../benchmarks/LOAD_100GB_PLAN.md))
- **How found:** reading `ChunkedBulkLoader`: it fills a bulk (`load.bulk.maxRows` 10,000 or `maxMb` 5), sends it and waits for the answer before it parses on. Measured 30,935 rows/s for 20,000,000 rows, one 10,000-row cycle every 323 ms (derived), while a slice test that copied index to index with 4 bulks in flight reached 54,219 rows/s against 19,948 with one. A projection went 1.9 times faster from 1 to 4 bulks.
- **Effect:** loading 100 GB (1.4 billion rows) through one request stream takes about 12.5 hours (derived). The harness now works around it with up to 8 parallel load requests (`load_streams`), which does not help a user who sends one request.
- **Fix:** set `load.bulk.inFlight` (1 to 8; the engine refuses to start on another number) in the engine's configuration, for example
  `load.bulk.inFlight = 4`. A CSV or graph load then reads on while earlier bulks are on their way, as a projection does (`ParallelBulks`). It
  holds at most that many bulks, counting the one it fills. The default, 1, sends and answers as before.
- **Above 1:** rows are stored, and their ids listed in the answer, in the order the bulks are answered, not the file's order. When one file has
  an id twice, which row is stored isn't fixed (with 1, an insert keeps the first and an upsert the last). Rows and failures are counted as
  before, and bulks that failed as a whole are listed by their number in the file. An interrupted load waits for the bulks in flight, starts no other and
  reports the rows it didn't send. As before, a retry that is interrupted on its way counts as failed, though its rows may be stored.
- **The gain is not measured.** The AWS sweep with parallel load streams measures several requests, not this setting; a comparison of 1 against
  more bulks in flight in one request needs a later run. The harness's workaround did run on 2026-12-29: 8 parallel requests loaded
  10,000,000 rows at 259,939 rows/s against 49,438 with 1 (6 shards), and 1,400,000,000 rows at 263,691 rows/s ([results](../benchmarks/LOAD_100GB_PLAN.md#results-2026-12-29)). Tested with a stub client only (`LoadBulksInFlightTest`).

### Q102 — A refusal thrown while a page is read answered HTTP 500 `Cursor Error`, not its own 400 or 422 · **fixed** (0.22.0; found 2026-12-28 by the audit of F18 slice 3)
- **How found:** reading the code. `LoggingCursor`, around every cursor, let only a budget's refusal through (Q53) and wrapped any other. The text survived, the status and code didn't. Slice 3's refusals (a sum out of range, a value that isn't a number) are thrown there.
- **Fix:** every `FuseError.Refusal` goes up as it is. Tested in `LoggingCursorBudgetTest`, not over HTTP.

### Q103 — A search that OpenSearch answered only in part looked like a complete answer · **fixed** (0.22.0, 2026-12-28)
- **Cause:** when a shard fails or a time limit ends a search, OpenSearch still answers HTTP 200 with the hits it has and says so in `timed_out` and `_shards`. Only aggregates (F18) and opening a Point in Time checked. Rows, scroll and Point in Time pages, the planner's counts, saved projections (also the next row number), stored queries, cursors, pages and API keys did not.
- **Fix (a behaviour change):** the REST client every engine request goes through (`RestBridgeClient`) turns such an answer to a search, scroll or multi-search into an error, `Incomplete search, its results would be missing rows: 1 of 5 shards failed or are unavailable: <first failure>`. The query, page and `/run` routes answer it 500, as any failed search (Q87). F18's own check is removed. There is no setting.
- **`_shards.failed` is not enough:** a shard with no active copy (a red index) is not counted in `failed`, only missing from `successful` (OpenSearch's `AbstractSearchAsyncAction`), so `successful < total` is an error too. Complete answers are not touched: skipped shards count as successful, and a failed copy whose replica answered is not reported as failed.
- **May now fail where rows came back before:** a query over several indices of which one can't run it (for example a field mapped as `text` there and sorted or aggregated on). Its rows were silently missing.
- **Two reads still take partial results,** set on the request: the dashboard's elements-created-over-time chart, which reads every index of the cluster, and the evidence of the mapping suggestions, which reads groups of indices that may be mapped differently.
- **Smoke and benchmark scripts:** `Domain.call` in `docs/deploy/aws/smoke/smoke_checks.py` (also used by `agg_bench.py`, `slice_test.py` and the GCP run) answers 503 for a partial `_search` or `_count`.
- **Left as is** (filed since as Q110, Q111, Q112 and Q116)**:** the planner reads a failed count as 0 (`LoggingReduceController`, Q87), which affects the plan, not the answer. The promise controllers (`PromiseVertexController`, in no shipped configuration) print any failed search and return no edges. The dashboard's element count logged a failed search and left the type out (fixed, Q111). The CSV load's multi-get skips an item that failed, so the relationship is stored without the copied fields (fixed since, Q112). Scripts that ask OpenSearch directly on a test cluster (`docker/e2e`, `examples`, `benchmarks`) don't check.
- **Tests:** `IncompleteSearchTest` (the real client on a stub server), `test_aws_smoke.py`, and in CI's Docker e2e job `missing_index.py` (an alias with one unallocated index). A real timeout or a rejected shard was not run.

### Q104 — A `graph` cursor never answered a page without rows, so the Python client's `pages()` did not end on it · **fixed** (0.22.0; found 2026-12-28 in the Q96b review)
- **Seen:** `pages()` (and any client that reads until a page without rows, the end [the API](../info/api.md) describes) asked a `graph` cursor for pages for ever, unless one was `truncated`. The engine knew the end: the cursor was `done` and its Point in Time deleted (Q96), but no page said so.
- **Cause:** a page is the whole graph so far, always one row, also when it read nothing.
- **Fix:** in the engine. After the first page, the first page that reads no row repeats the graph once more, as before; the next, and every later one, has no row. The repeat is for clients that read until the graph stops growing, the only way to page to the end until now (our e2e scripts do).
- **What clients see:** every page up to that repeat is as before. A client that asks for more pages after it now gets no `assignments`, so it must not take that page as the graph. `pages()` yields the whole graph twice at the end, or stops at a `truncated` page with what was found; its last page is the one to keep. Once a client has read the page without rows, the query may expire sooner (`fuse.cursor.doneTtlMillis`), as with other cursors. No client release is needed; against an older engine `pages()` still does not end.
- **Not chosen:** no repeat (simpler, but a client that reads until the graph stops growing gets an empty page as its last); a new "last page" field (a new contract, and released clients would go on looping); a client that stops at a page that adds nothing (rows can add nothing before the end, so it would lose matches).
- **Left as is then, fixed since (Q106):** a `graphHierarchy` cursor over a plain scan added up `maxNodes` over its pages.
- **Open:** the pages of a `graph` cursor kept in memory are one object, so an earlier page read again by its id shows the graph, and a `truncated` flag, as they are now (from the code, not run).
- Tests: `GraphTraversalCursorTest`, `StandardPageDriverBudgetTest`, `clients/python/tests/unit/test_client.py` and `tests/e2e/test_graph_pages.py`, `docker/e2e/cursor_handover.py`.

### Q105 — The `graphHierarchy` cursor still merged two entities of different types that share an id · **fixed** (0.22.0; found 2026-12-28 by reading the code, in the review of #628)
- **Seen:** a match with a Person 0 and a Dragon 0 gave one entity: the first one's type and the tags of both; the other's properties were lost, or added to it when the two had a different number of properties. The pair counted as one towards the page size. Q36 fixed this for `graph` in 0.16.0, but for `graphHierarchy` only in a class that no cursor type uses. Reproduced with the real cursor over stub rows, not in Docker. The Dragons extension's logical graph cursor wraps the same class.
- **Fix:** `NewGraphHierarchyTraversalCursor` keys elements by type and id, with the `graph` cursor's `GraphTraversalCursor.key`, in the graph and in the count.
- **What clients see** (changes answers):
  - Such a pair is two entities, each with its own type, tags and properties, and counts as two, so a page can end earlier and a query can take more pages. The end of the cursor and the `truncated` flag follow the same count.
  - Relationships are keyed the same way; no change is expected, because relationship ids already start with the type.
  - With a `RETURN` that leaves out an end of a returned relationship, that end is now there as an id-only entity when a returned entity of another type on the page has its id (it was missing). Its type is the one the query matched: for a Filter entity (F51.1) its own, not its base's. In an undirected pattern its tag is the one it matched.
  - One stored entity matched under two types, as a Filter entity and as its base, is two entities and counts as two, as in `graph`. So an unreturned Filter entity can appear as an id-only entity beside its returned base.
  - The DOT output names nodes by id alone, so there the two still share one node, as in `graph`.
- Tests: `NewGraphHierarchyTraversalCursorTest`.
- **Left as is:** `GraphHierarchyTraversalCursor`, the class no cursor type uses, could be deleted with its two tests.
- **Found, not fixed here** (fixed since, Q109): `ProjectionTransformer` looks up a row's relationships and their target by id alone, so in a projection of Person 0 owning Dragon 0 the dragon's node would also get the `Own` edge, and the edge's target type could be the wrong one. `HierarchyFlattenCursor` keys by id alone and its rows are ids only, so a parent and child of two types with one id look like a cycle and are refused. (`NeighbourhoodCursor` keys by id too, but within one type.) A relationship in any graph answer names its ends by id and tag, not by type.

### Q108 — A date with a zone was stored off by the daylight saving shift when the engine started in daylight saving time outside UTC · **fixed** in 0.22.2 and in 0.23.0; every release from 0.8.0 to 0.22.1 is affected · severity: high, silent wrong data (read from the code 2026-12-29, reproduced 2026-12-30)
- **Am I affected?** Yes, if an engine was started while daylight saving time was in force in its own time zone, and it loaded dates that carry a zone in a format the default one refuses, such as ISO (`2020-01-15T10:20:30Z`, `...+02:00`). Engines whose zone is UTC (the Docker image's default), or that has no daylight saving time, are not. Dates in the default format (`yyyy-MM-dd HH:mm:ss.SSS`), epoch milliseconds and dates without a zone don't take this path.
- **Reproduced** by `DateParserZoneTest`, which loads the parser anew in each zone, as an engine that starts there: on 2026-12-30 every date with a zone was wrong in the two zones then in daylight saving time (`Australia/Sydney` and `Australia/Lord_Howe`, 144 of 144; `2020-01-15T10:20:30.123Z` became `09:50:30.123Z` in Lord Howe, whose shift is 30 minutes) and right in `UTC`, `Europe/Berlin`, `America/New_York` and `Asia/Kolkata`. The start time decides, not the date: summer and winter dates were off alike, always too early.
- **Cause:** `DateBuilder` moved the date into the default zone with its raw offset (no daylight saving) and back with the offset the zone had when the class was first used.
- **Fix:** the instant is computed from the offset in the text, never through the engine's zone. In the same class, `parseDateTime` (it ignored daylight saving), `parseCalendar` (it took the first zone with that raw offset, which may have daylight saving, and refused `+18:00`) and `parseOffsetDateTime` (it refused `-03:30`) are right too; the loader doesn't use them.
- **What to do:** the fix doesn't change stored documents. Load the affected files again (`UPSERT`) with a fixed engine, and run projections of such dates again (they write dates through the same parser), or start an older engine with `-Duser.timezone=UTC` (then dates without a zone are read as UTC too).
- **Seen and not fixed:** an offset after the default format is ignored without an error (`2020-01-15 10:20:30.123+02:00` is stored as 10:20:30.123; read from the code). An offset after `am` or `pm` is misread without an error (`2020-07-15 1:20:30 pm +02:00` is read as 14:00:30, `... PM +0200` as the year 200).

### Q107 — Requests in parallel stored wrong dates without an error, and filtered on wrong dates · **fixed** in 0.22.1 (on `main` before); **every release up to 0.22.0 is affected** · severity: **critical, silent data corruption** (found 2026-12-29 while testing the aggregation benchmark locally)
- **Am I affected?** Yes, if an engine of any release up to 0.22.0 took two or more load requests at the same time and their rows held `date` properties. **A load that reported success can still have stored wrong dates.** The code is the same in the releases checked, 0.8.0 to 0.22.0.
- **Seen first:** two CSV loads of `Own` edges at once (250,000 rows each, with `startDate` and `endDate`) stopped with `load stopped: java.lang.NumberFormatException: For input string: ""`, in 3 of 5 tries, against a local engine and OpenSearch 2.19.7. That error is the rare, visible half of the bug.
- **Measured before the fix** (`ParallelDateLoadTest` with `-Ddates.race.rounds=200`, one run, 8 threads that do nothing but translate rows, 800,000 rows a line; a real load also waits for OpenSearch, so expect lower rates, not zero):

  | Load, date format | Requests that failed, of 40,000 | Rows with a wrong date | Rows whose date was dropped |
  |---|---|---|---|
  | CSV, `yyyy-MM-dd HH:mm:ss.SSS` | 282 | 100,799 | 0 |
  | CSV, epoch milliseconds | 80 | 25,950 | 0 |
  | CSV, ISO (`2020-01-15T10:20:30.123`) | 21,879 | 7,775 | 17,605 |
  | CSV, a time-partitioned relation (`Fire`), `yyyy-MM-dd HH:mm:ss.SSS`: wrong in at least one of its two documents or in the choice of index | 2,094 | 343,594 | 0 |
  | Graph JSON, `yyyy-MM-dd HH:mm:ss.SSS` | 166 | 62,719 | 0 |
  | Graph JSON, ISO | 16,909 | 7,896 | 0 |

  A wrong date can be another row's, a mix of two rows, or far off (`1914-03-15 14:14:38.518` became `0006-01-18 21:05:35.405`). After the fix all are 0.
- **Cause:** all requests shared one `SimpleDateFormat` (`DataTransformer.Utils.sdf`), and the fallback for other formats shared one `DateParser` (`DataLoaderUtils.parser`). Neither is safe for several threads. Every accepted date format is written through the first, so none is safe.
- **Also affected:**
  - an index projection with dates that ran while a load or another projection did (same format object; read from the code, not run);
  - **queries in parallel with a filter on a date** given as `yyyy-MM-dd HH:mm:ss.SSS`: `OntologyPropertyTypeFactory` had a shared format of its own, so a query could filter on another date and answer wrong rows without an error (623,238 of 800,000 dates misread in the same kind of test). Nothing is stored; run the query again. Dates given as a number or in another format are not affected;
  - time-partitioned relations (Fire, Freeze): the wrong date also chose the index, so the document can be in the wrong one.
- **Spreads:** a CSV relation load copies its declared redundant fields from the stored entities, so a wrong entity date in a redundant field is copied into relations, even ones loaded alone later (no schema in the repo declares a redundant date).
- **Not affected:** rows without dates (but see "Spreads"), such as the AWS smoke's Horse rows (`load_streams`, the 1.4 billion row run); a single load with `load.bulk.inFlight` above 1, which reads dates on one thread, if nothing else loads or projects at the time.
- **What to do with data loaded in parallel by 0.22.0 or older:**
  1. Load it again from the source, one request at a time, or with a fixed engine. Rows with ids: `UPSERT` overwrites them. For time-partitioned relations, and rows without an id of their own (they get a random one), empty the indices first, or the wrong copy stays. Entities first, then their relations.
  2. To check first, compare the stored dates with the source: a wrong date can look plausible, so a range check doesn't find them all. Without the source, relations can be compared with themselves: each is stored as `<id>.out` and `<id>.in`, whose dates were read separately, so a pair that differs has a wrong one. That finds no wrong date copied from an entity, and CSV relations without an id can't be paired (each document has a random id of its own). Entities have no such copy.
- **Until you upgrade:** send loads that hold dates one at a time, with no projection running.
- **Possible patch for former versions:** 0.22.1 carries the fix; a patch for earlier release lines (0.21.x and older) is possible, tell us which version you run. No date or version is promised.
- **Fix:** one format per thread (same pattern, same results) in `DataTransformer.Utils` and `OntologyPropertyTypeFactory`; the fallback goes through the existing `DateParserUtils`, which has a lock. That lock is shared by the engine: about 760,000 dates a second on a laptop with 8 threads, against 4,800,000 with a parser per thread. A CSV row takes it twice for each ISO date, a relation row four times. Dates in the default format and epoch milliseconds don't use it.

### Q109 — Elements were looked up by id alone in saved projections, the hierarchy cursor and the join step, so two types that share an id could mix · **fixed** in 0.22.2 and in 0.23.0 (filed 2026-12-29, fixed 2026-12-30; first noted in Q105)
- **Seen** (reproduced in unit tests with a Person 0 and a Dragon 0, not on a running engine):
  - **Saved projections, writing** (`ProjectionTransformer`): in a row where Person 0 owns Dragon 0, which originated in Kingdom 0, every node got both relationships, and a relationship's target type (`entityB.type`) was that of the first entity with the id. **The saved rows were wrong without an error.**
  - **Saved projections, reading** (`ProjectionReader`, found while fixing): the tag of a relationship's target was that of the first entity with the id.
  - **`hierarchyFlatten` cursor:** a parent and child of two types with one id were refused as a cycle; two such entities elsewhere in the tree shared their children.
  - **Join step** (`JoinStep`, suspected before, now confirmed for the step itself): a Person 1 of one branch was joined with a Dragon 1 of the other. In a query this needs a join node with no type or several, and only the M2 planner makes joins, which only test configurations use (`application.engine2.dev.M2.discrete*.conf`). No query was run to show it.
- **Cause:** the key was the id. Ids are unique within a type, not across types.
- **Fix:** the hierarchy cursor and the join step match by type and id. In the hierarchy a Filter entity (F51.1) counts as its base type, so a vertex matched as both stays one. A relationship names its ends by id and tag, not by type, so the projection finds them by id and tag. The reader finds a target by its saved type and id.
- **Fixed with it, end tags of undirected relationships** (the projection now relies on them): in `(a)-[r]-(b), (a)-[s]-(c)`, when the plan goes back to `a` for `s`, the tags of `s`'s two ends could be swapped in every cursor that builds its rows with `PathsTraversalCursor` (not the GraphQL one). The end was compared with the element before `s` in the path (`b`), now with the one bound to `a`.
- **What clients see** (changes answers where two types share an id, and the end tags just described):
  - a saved row has each relationship once, under its source, with the right target type;
  - a CSV column of such an undirected relationship names its two end tags. For `s` above, where it is stored from `a` to `c`, a column declared `c`, `a` was filled and is now empty, and one declared `a`, `c` was empty and is now filled, as without going back;
  - `hierarchyFlatten` answers where it refused, and no longer lists another entity's children. Its lines are still ids only, so a Person 0 and a Dragon 0 both read `0`.
- **Rows saved before the fix stay wrong:** run the projection again.
- **Left as is:** an entity matched under two tags is saved with one of them, so a relationship read back can name the other tag's entity by that one.
- **Found, not fixed:** `AssignmentDescriptor`, the text form of a row, still looks up a relationship's ends by id alone, so both ends of Person 0 owning Dragon 0 print as the same entity. No lost rows were found from it.
- Tests: `ProjectionRoundTripTest`, `HierarchyFlattenCursorTest`, `PathsTraversalCursorTest`, `JoinStepTest`.

### Q110 — `PromiseVertexController` turns a failed search into an empty answer · **fixed by removal in 0.23.0** (filed 2026-12-29; first noted in Q103)
- **Seen:** `PromiseVertexController.java:95-100` catches every exception, prints the stack trace and returns no edges. A failed search looks like a pattern without matches.
- **Affected:** no shipped configuration. The controller is wired only by the `promise` `M1ElasticUniGraphProvider`, which two test configurations name (`application.engine2.dev.conf`, `application.engine2.dev.M2.conf`).
- **Fix:** the owner knew of no user, so the promise controllers are deleted (`PromiseElementVertexController`, `PromiseElementEdgeController`, `PromiseVertexController`, `PromiseVertexFilterController`, the promise `M1ElasticUniGraphProvider`, the appenders, contexts and converters only they used, their tests, and the two test configurations that named the provider). Release note: [v0.23.0](../releases/v0.23.0.md#removed-the-promise-controllers-q110).
- **Kept on purpose:** the promise data types (`Promise`, `PromiseVertex`, ...) and `controller/promise` helpers (`SizeSearchAppender`, `SearchQueryAppenderBase`, `SizeAppenderContext`, `PromiseEdgeIndexAppender`, `PromiseVertexControllerContext`, `FilterIndexSearchAppender`) are shared with the discrete controllers or covered by tests of partition pruning; moving them out of the `promise` package is a later cleanup.

### Q111 — The dashboard's element count shows a type without a number when its search fails · **fixed in 0.23.0** (filed 2026-12-29; first noted in Q103)
- **Seen:** `StandardDashboardDriver.collectIndexMetadata` caught every failure of the search and only logged `Failed fetching index info for storage`. `graphElementCount` then put the type in the answer with an empty object, and the request still succeeded. The reader couldn't tell "failed" from "none stored". Characterized first: the failing type came back `{}` and the other types were counted.
- **Fix:** a type whose search failed now has `{"error": {"type": "<type name>", "message": "<message>"}}` in the answer; the other types are counted as before and the request still answers 200. A type whose search works and has none stored stays `{}`. **Client-visible:** a reader that treats every type's object as `name: count` must skip the `error` key.
- **Tests:** `StandardDashboardDriverTest` (a mock HTTP server answers 500 for one index): the failed type carries the error, the other type is counted. Not run in Docker or on a real cluster.

### Q112 — A CSV load stored a relationship without its copied fields when the read of the side entity failed · **fixed** in 0.22.2 and in 0.23.0 (filed 2026-12-29 from the code; first noted in Q103)
- **Was:** `CSVTransformer.sideSources` reads the side entities with a multi-get and skipped an item that failed, exactly as one that isn't stored yet. The relationship was stored without the copied (redundant) fields and counted as a success, so a filter the planner moves onto a copied field missed it without an error (the effect described in Q32). Releases 0.13.0 to 0.22.1.
- **Now:** the row fails. Neither of its two documents is stored, and the answer's `Transformation` part lists it: `row 2 was not loaded: the stored Dragon d3 could not be read for the fields copied from it: <reason>`. The other rows load. Load the failed rows again.
- **Still harmless:** an entity that isn't stored yet, and an index that doesn't exist yet. Over REST the missing index came back as an untyped error, so `RestBridgeClient` now gives each failed multi-get item its type, as it does for whole requests. An entity type with several indices needs the entity from one of them; the row fails only if none had it and one could not be read.
- **Also fixed:** an entity index configured with capitals was written in lower case but read as configured, so its fields were never copied.
- **Can fail now where it loaded silently before:** a user who may write but not read the entity indices, and an entity index that is an alias over several indices (from OpenSearch's rules, not tried). A read is not retried, not even one a busy cluster rejects (bulks are).
- **Unchanged:** when the whole multi-get request fails, the load stops and says so (`load stopped`, or an error if nothing was sent yet).
- **Tests:** `CsvCopiedFieldsTest` and `IncompleteSearchTest` (the real REST client against a stub server). Not reproduced against a cluster with a shard down.

### Q113 — `SnifferFuseClient` stopped refreshing its list of engines after one failed refresh · **fixed in 0.23.0** (filed 2026-12-29, reproduced by tests 2026-12-31)
- **Was:** Java's scheduler drops a task after its first exception, without a message. One failed search ended the refresh for the life of the client, the known engines expired 10 minutes later, and every call then threw `NoSuchElementException`.
- **The more likely cause, missing from the first report:** listing an engine calls it (`/internal/cursorBindings`), and nothing removes a stopped engine from `fuse_node_info`. So one stopped engine ended the refresh, and a new client could not be made while it was in the index.
- **Now:** a failed refresh is logged as a warning and the next one, 10 seconds later, tries again; the known engines stay until they expire, 10 minutes after they were last listed. An engine that fails to answer is logged once and not listed again until it answers; the others are still listed.
- **Client-visible:** the constructor no longer fails because an engine is stopped. If none answers it succeeds, and calls throw `NoSuchElementException` until one does, as with an empty index. It still fails if OpenSearch can't be read.
- **Affected:** Java programs that use this client. The engine itself doesn't use it.
- **Not fixed:** an engine that stops is still picked until its entry expires (10 minutes). Engines that hang, and more than 10 engines: Q136.
- **Tests:** `SnifferFuseClientTest` (the real clients against a stub server; 4 of its 6 tests fail without the fix).

### Q114 — Aggregates by the engine rounded a property to 32 bits when the ontology says `float` and the index stores a `double` · **fixed in 0.23.0** (filed 2026-12-29, reproduced by a test 2026-12-31; first noted in [F18_AGGREGATIONS_DESIGN](F18_AGGREGATIONS_DESIGN.md#found-on-the-way-flagged-not-fixed))
- **Was:** the value was rounded by the ontology's type alone. 16777217 in a `double` field was added as 16777216, and the two numbers were one group and one `count(DISTINCT ...)`.
- **Now:** a `float` property keeps 64 bits when every index of the pattern that has it maps it as `double` or `scaled_float`, or every one as `long`, `integer`, `short` or `byte`, or every one as `unsigned_long`, in `sum`, `avg`, `min`, `max`, group keys and `count(DISTINCT ...)`.
- **Client-visible:** for such a mapping only, the last digits of these numbers change, values that differ past the 7th digit or so become groups of their own, and a number past the range of a `float` (`1e39`) is added instead of answering HTTP 422. No setting, and nothing to index again.
- **Still rounded to 32 bits:** a `float` or `half_float` field, which is right for `float`; a field that isn't mapped or isn't a number (`keyword`); a property that the pattern's indices hold in different ways (`double` in one, `float` or `long` in another); a property read from a field of another name (Q135).
- **Tests:** `AggregateCursorTest.testAFloatOfTheOntologyIsRoundedTo32BitsOnlyIfTheIndicesMayHoldItSo`; `AggregatePushdownIT.testAFloatOfTheOntologyInADoubleFieldIsMeasuredAsTheIndexHoldsIt` compares with OpenSearch's own numbers.

### Q115 — `sum` and `avg` of a decimal property read every matching document instead of using an OpenSearch aggregation · **fixed in 0.23.0** (filed 2026-12-29, fixed 2026-12-31)
- **Was:** `AggregatePushdown` refused the pushdown for `sum` and `avg` of a `double`, and for every measure of a `float`. The engine read and added the matches itself: exact, but the time grew with the rows, and the engine's budgets applied.
- **Now (the owner's decision):** OpenSearch computes them, for everyone and without a setting, wherever it computes the same aggregate of a whole number. `min` and `max` of a `float` stay with the engine.
- **Clients see it:** the last digits of a decimal `sum` or `avg` can differ from exact decimal arithmetic, from 0.22's answer and between two runs; about the 15th digit for numbers of one sign, below a billionth of the sum otherwise ([tutorial](../tutorial/sample/dragons/cypher-count.md), [design](F18_AGGREGATIONS_DESIGN.md), which has the one exception, for `float`).
- **Still read by the engine:** the whole query, if the decimals of any group nearly cancel out (a sum of 0, or 10^6 times smaller than the numbers together) or pass the range of a double.
- **Speed: not measured for decimals.** The nearest figures are of whole numbers, from the [1,000,000-row AWS run](../benchmarks/aws/agg-1m-standing.json). A decimal case in the benchmark is still missing.
- Tests: `AggregatePushdownIT` compares both ways on the same documents (2,500 random ones: within 1e-15 for one sign, 1e-9 for both), `AggregatePushdownTest` the limit.

### Q116 — Test and example scripts that ask OpenSearch directly don't check for a partial answer · **fixed in 0.23.0** (filed 2026-12-29; first noted in Q103; fixed 2026-12-31)
- **Seen:** `http()` in `docker/e2e/load_tutorial.py:47` returns the body without looking at `timed_out` or `_shards`. `docker/e2e/doc_queries.py`, `cursor_handover.py` and `benchmarks/engine/load_profile.py` use it for `_search` or `_count`. The helpers of `examples/flights/load_flights.py:51` (also used by `examples/imdb/load_imdb.py`), `examples/openalex/evidence/run_evidence.py:29` and `examples/mapping/load_samples.py:27` have the same gap, as has `docker/e2e/os_scroll.py`.
- **Effect:** a failed shard would make the expected value too small, so a check could fail, or pass, for the wrong reason. The cloud smoke and aggregation scripts are not affected: `whole_search` in `smoke_checks.py` answers 503 (Q103).
- **Fixed:** `http()` in `docker/e2e/load_tutorial.py` now raises when an answer to a `_search` or `_count` (including `_search/scroll`) has `timed_out` or fewer successful shards than total; every script that imports it (`doc_queries.py`, `cursor_handover.py`, `os_scroll.py`, `benchmarks/engine/load_profile.py`, the smoke's engine calls) gets the check. The standalone copies in `examples/flights/load_flights.py` (and so `examples/imdb`), `examples/openalex/evidence/run_evidence.py` and `examples/mapping/load_samples.py` have the same check, as a small copy because those examples don't import `docker/e2e`. Other routes and non-object answers are not looked at. CI showed the check is real: `cursor_handover.py` read `projection*/_search` while a projection index was being made and got a shard missing; it now asks again (15 tries, 2 s) before failing. A second CI failure was the same read failing on the shared `projection` index, which has no `rowId` mapping to sort on (`query_shard_exception`): the old helper had ignored that shard; the sort now says `unmapped_type`. Tests: `docker/e2e/test_whole_answer.py` (run by the CI's e2e unit-test step). The same check was in `whole_search` of the cloud smoke since Q103.

### Q117 — Google Cloud harness: a lost pod is not noticed, a cleanup can leave a results file, and two failures have no cause · **partly fixed in 0.23.0** (filed 2026-12-29; pod-state capture and engine memory knobs added 2026-12-30; lost-pod wait and cleanup file fixed 2026-12-31; the two causes open)
- **An evicted or replaced client pod is not noticed** (read from the code). `run_in_client` in `docs/deploy/gcp/smoke/gke.sh` keeps the pod's name for the whole run. Only a pod that answers "no, the log is gone" counts as lost (lines 244 to 249); a pod that can't be reached counts as neither. So the wait goes on to `CHECK_MINUTES` (90 to 360 by default, by rows) and ends as "did not finish", with no last state. Were the state printed for a replaced pod (line 256), it would be empty, because the name no longer exists. **Fixed (2026-12-31, harness only, nothing run on the cloud):** `run_in_client` counts the minutes in which the pod answers neither "yes" nor "no"; after 5 in a row it asks by label (`app=smoke-client`). A pod of that name still listed as `Running` keeps the wait going; a pod not listed, or not running, ends the wait with "the client pod is gone or not running" and the label's pod list, phase, reason and events (masked as the other state is). A failed label call keeps the wait going. Tests: `GkeScript` in `.github/scripts/test_gcp_smoke.py`.
- **`--phase cleanup --cleanup-stage start --results-json FILE` leaves a part-way file** (**run** 2026-12-29 with a stubbed OpenSearch). `smoke_checks.py` (lines 2466 and 2522 to 2525) means to write no results in this stage, but the cleanup's own row has already saved `FILE` with `"partial": true`. A later phase given the same file adds to it. The workflows don't pass `--results-json` here, so only a run by hand is affected. **Fixed (2026-12-31):** `smoke_checks.py` clears `partial["path"]` before the start stage, so the file is not written; the end stage still writes it. Tests: `test_the_cleanup_start_stage_leaves_no_part_way_results_file` and the end-stage companion in `.github/scripts/test_aws_smoke.py`.
- **The first Google Cloud 100M run (2026-12-28/29) failed for a reason that is still not established.** Probably the client pod ran out of memory in the full read-back; the rerun passed but skipped that read-back, so it doesn't settle it ([plan](../benchmarks/GCP_BENCHMARK_PLAN.md)). **Next step:** a read-back at 10M or more with the pod's memory recorded, if the answer is still wanted.
- **The first Google Cloud aggregation run (1,000,000 rows, 2026-12-30) lost the engine and the cause is not known.** Smoke and fraud passed; 12 of 37 cases ran and were right; from `compare/hop2-projection` (about 48 minutes in) 25 cases got "Connection refused". The engine log has no out-of-memory text but ends with a fresh start, so the pod probably restarted (engine pod: 2g heap, 4 GiB limit); its state was not saved before the cluster was deleted. Results: [gcp README](../benchmarks/gcp/README.md#aggregation-benchmark-1000000-rows-failed-2026-12-30).
- **Fixed (2026-12-30, harness only, nothing run on the cloud):** `gke.sh` now saves `pods.txt` (pods, restart count, last state, reason, exit code, events, `top`), `events.txt` and `engine-previous.log` to `OUT`, masked, best effort, when a step ends, when `run_agg.py` reports a lost engine and before `run` deletes the cluster. `ENGINE_MEM` sets the engine pod's memory limit (default `4Gi`, unchanged), and an `ENGINE_HEAP` above 75% of it stops the script before anything is created. `run_agg.py` says once that the engine is unreachable, tries a later case only when the engine answers again, and the report page folds the identical failures into one line. Tests: `GkeScript` and `SignIn` in `.github/scripts/test_gcp_smoke.py`, `benchmarks/report/test_gcp_report.py`.
- **Still open:** the cause of both failures, the 100M read-back and the lost engine. Both need a cloud run; nothing here can settle them offline. The cause of the second shows only in a rerun (8g heap: `ENGINE_HEAP=8g ENGINE_MEM=11Gi`; if it passes, the heap was it; if the engine is lost again, `pods.txt` will say why).

### Q118 — Test gap: the 100M Google Cloud report test doesn't check that the full count says "not measured" · **fixed in 0.23.0** (filed 2026-12-29; fixed 2026-12-31)
- **Seen:** `test_the_100m_run_is_on_the_page_with_its_numbers` (`benchmarks/report/test_gcp_report.py:37`) checks the load, a latency and the checks. It doesn't check the row "count of Horse (bulk rows)", which this run skipped. The page is right today.
- **Fixed:** `test_the_100m_full_count_is_not_measured_in_its_own_part_of_the_page` in `benchmarks/report/test_gcp_report.py` checks that row between the 100M run's header and the next run's.

### Q119 — A Cypher `WHERE` value that is not a literal was read as text, without an error · **fixed in 0.23.0** (filed and fixed 2026-12-30)
- **Was:** `p.name = $x` filtered on the text `{x}`, `p.name = p.lastName` on the text `p.lastName`; `toUpper('a')`, `1 + 2`, `CASE ...` and `null` became text too. `IN $list` was an empty list. A property map `{name: $x}` did the same. On a string property that is a wrong answer: most likely no rows, and every row with `<>` or `NOT IN`. On a relationship property, and after `count(r) >`, the translator crashed with a null pointer. `=~` understands only `.*`, and any other pattern was compared as plain text.
- **Now** each of these is refused (HTTP 400, "Unsupported Cypher condition") with the value, what it is and what to write instead. The right side of a comparison takes one literal, `IN` a list of literals, `=~` a string in which `.*` is the only regular-expression syntax. `(p $props)` is refused as "Unsupported Cypher pattern" (it crashed, see Q43).
- **Clients see it:** queries that were accepted are now refused. They need a release note: a parameter outside `knn()`; another property; a function, arithmetic, `CASE` or a map; `null`; a list after `=`; `IN` with anything but a list of literals; a sign apart from its number (`- 5`, `+5`; `-5` works); `=~` with `.` (unless `.*`), `+`, `?`, `[ ]`, `( )`, `|`, `^`, `$`, `{ }` or `\`, or with a number; `count(r)` compared with a string or a boolean (a string went into the filter's script as written); `count(r.p)` and a function around `count(r)`, which were read as `count(r)`.
- **Not changed:** the vector parameter of `knn()`, the V1 named parameters of `/query/call`, and every literal value. Parameters and expressions as real values are later items of [CYPHER_GAPS_PLAN](CYPHER_GAPS_PLAN.md).
- **Left, not fixed** (all read from the code, not run on a cluster):
  - `=~` with text around more than one gap is split into separate filters on a node (`LikeUtil`, also V1 `like`), so order and overlap are lost: `'.*a.*b.*'` also matches "ba", `'a.*a'` matches "a". `'.*'` alone adds no filter, so nodes without the property stay.
  - An octal number is read as decimal (`010` is 10, not 8), and a hexadecimal, exponent or decimal number on an integer property should fail when it is parsed.
- Tests: `CypherWhereFormsTranslatorTest` (the methods ending in `Q119`) and refusals in the end-to-end text-filter check. Shown in the translator; not run on a cluster by hand.

### Q130 — The GraphML export leaves out the properties · **open** (found 2026-12-31 while adding the RDF export, F48)
- **Seen in the code and a unit test, not run on a cluster:** `GET …/page/{id}/format/XML/data` writes nodes and edges with their id and label only. `GraphMLWriter` writes `fields()`, which are the attached (computed) properties, while the cursors put an element's properties in `getProperties()`. `GraphMLWriterTests` has an entity with a `name` and expects a file without it.
- **Not affected:** the JSON page, and the N-Triples format, which writes both.

### Q120 — With authentication on, a new query with the id of another caller's query replaced it · **fixed in 0.23.0** (found 2026-12-30 with two `read` keys on 0.22.1)
- **Seen:** `POST /fuse/query/cypher` with the id of a query another caller created answered 201. That caller, an `admin` too, then got the new query's rows under their id, without an error. A `read` key can't delete a query (403), but could replace one.
- **Cause:** the stores write a query under the id the request gives and never looked at what was there. The same held for the ids the engine derives from it: an inner query (`<id>-><name>`), and a `shortestPath()` probe (`<id>_shortestPath_<k>`), which is also deleted after it ran. A saved query shares its index with cursors, pages and API keys, so its id could also be theirs.
- **Fix:** `QueryDriverBase` asks the stores (`isOwnedByAnother`) before it writes a query, an inner query or a probe, and refuses with 409. Every engine task sees a saved query's owner.
- **What clients see:** 409 for an id that another caller's query has, on every create route and `POST /fuse/query/call`, for an `admin` too. Nothing changes with authentication off, for your own ids, or for a query saved without an owner. The `/run` routes draw their own ids, so they don't meet the 409, but they make the same check: with authentication on, every query costs one more read of `fuse_system`, and one more per inner query or `shortestPath()` probe.
- **Limits:** two callers who create the same new id at the same moment can both pass the check, and the later write wins. When `fuse_system` can't be read, the query fails instead of being created; `POST /fuse/query/call` and the `/run` routes can carry that error in a 201 body, as they do other errors. Saving a query is best-effort: when it fails, other engine tasks see its id as free. With several engine tasks, one that still holds the old query in memory keeps answering 409 until its copy expires, also after an `admin` deleted the query through another task. A create refused at a derived id (`<id>-><name>`, or `call[<id>]` of a parameterized query) can leave the parts made before it stored under the refused caller's name. Any `read` caller still reads every query and moves every cursor (F14).
- Tests: `QueryDriverBaseQueryIdOwnerTest`, `ResourceStoreFactoryTest`, `PersistentResourceStoreIT`, `StandardQueryControllerRefusalStatusTest`, `OpenApiStatusesTest`, `docker/e2e/auth_e2e.py`.

### Q131 — A hop lost the matches whose id a document writes as a whole number or a boolean, without quotes · **fixed in 0.23.0** (found 2026-12-31 by the tests of F18 slice 4)
- **Seen:** with `"num": 5` or `"airport": 7` in a `Field` relationship's document, `(f:Flight)-[:At]->(a:Airport)` returned the match from one end of the plan and dropped it from the other. No error. The same for `true`.
- **Cause:** the hop pairs a relationship with the nodes it came from by id (`VertexControllerContext.getVertex`). An id read by the node's search is text; the one read from the relationship's document kept its JSON type, and `5` isn't `"5"`.
- **Fix:** a whole number or a boolean is looked up by its text.
- **What clients see:** rows, and counts, that were missing, on every hop and not only in aggregates. This holds for an id in a `keyword` field and in a `long` one. In a `double` field the match is found from the `idField`'s end, and still lost from the derived end, whose id is then `7.0`. An id written with quotes, and a document's own `_id`, give the same answers as before in `keyword` and `long` fields.
- **Left:** an id written as a decimal without quotes (`1.5`, `1.10`) is not looked up, in a field of any type, so the hop still loses the match from the end that holds it. The index holds `1.10` and the document's reader returns `1.1`, which may be another node's id: the first version of this fix, never released, could attach the match to that node. A hop from the node to the derived end still names the end `1.1`, as before, so a second hop from there reads the matches of `1.1`. Write ids with quotes.
- Tests: `AggregatePushdownIT.testAPlainHopFindsWholeNumbersAndBooleansThatDocumentsWriteWithoutQuotes`, `testAPlainHopFromTheEndTakesNoDecimalForAnotherId`, `testAnIdTheDocumentWritesAsANumberIsItsText`.

### Q132 — A search that starts at a derived entity ignored the Point in Time of a consistent cursor, and so did a count filter · **fixed in 0.23.0** · severity: silent missing rows (filed 2026-12-31, found with F18 slice 4)
- **Seen** (reproduced on an embedded node): two searches of a consistent cursor (`"consistent": true`, or `opensearch.paging.mode = pit`) read the index as it was at that moment, while the rest of the query read the cursor's Point in Time:
  - the search of a plan that starts at a derived entity (`DerivedVertexSearch`). An id whose last document was deleted or changed after the cursor was opened was lost with its matches, and the node's properties came from the current documents;
  - the count of a count filter (`WHERE count(k) > 1`, `DiscreteVertexController.filterByAggregation`). It runs again for every batch of nodes, so a later page could lose nodes that had passed when the cursor was opened, or gain some.
- **Fix:** both searches read the cursor's Point in Time. It is now also opened on the indices of every relationship the start entity is derived from, also of those the query doesn't name (`StandardCursorDriver.pointInTimeIndices`). An aggregation on a Point in Time skips the shards of the other indices first: OpenSearch refuses to merge the groups of an id field that is a `keyword` in one index and a `long` in another.
- **What clients see:** the start at a derived entity and the count filter, on every page, are of the moment the cursor was opened. A consistent cursor on a derived entity alone (`MATCH (a:Airport) RETURN a`) had no Point in Time at all: it has one now, with what follows from that (the limit on open ones, going on in another engine task, a 500 instead of a 400 when none of its indices exists, Q95). Cursors that aren't consistent answer as before.
- **Left:**
  - a Point in Time holds one context per shard, so a start at an entity derived from many indices opens more of them (`search.max_open_pit_context`);
  - a cursor opened by an older engine keeps the indices it was opened on. If a newer engine task goes on with it, the start entity's ids that are only in a relationship the query doesn't name are not found;
  - an untyped V1 start whose `nvTypes` leave only derived entities may read a Point in Time without their indices, and then misses them (suspected from the code, not run);
  - searches ordered by relevance, see Q152.
- Tests: `AggregatePushdownIT.testAHopFromTheDerivedEndReadsTheSnapshotOfAConsistentCursor`, `CountFilterIT.testPagesOfAConsistentCursorKeepTheirCountsWhileDocumentsChange`, `StandardCursorDriverPointInTimeIndicesTest`, and over two indices `PointInTimeConsistencyIT.testADerivedEntityIsReadFromTheSnapshotOfAllItsIndices` and `CountFilterIT.testACountFilterOnAPointInTimeIsOfItsOwnIndexOnly`. Going on in another engine task is tested for the start only, with a driver and no second engine.

### Q133 — A null in an array of ids made a hop fail · **fixed in 0.23.0** (found 2026-12-31 with F18 slice 4)
- **Seen:** with `"airport": ["JFK", null]` in a `Field` relationship's document, a hop from the node failed with a `NullPointerException`. Q131's fix widened it to documents whose own id is a number, which had been skipped.
  An `idField` whose array starts with a null (`[null, "5"]`) failed too, and so did a path through an array of objects that starts with one.
- **Fix:** nulls are left out when ids are read (`MapHelper.present`), as OpenSearch leaves them out of the index. A property keeps its array as the document has it.
- **Left:** an array in an array (`[["JFK"]]`) is still misread by the engine.
- Tests: `AggregatePushdownIT.testANullInAnArrayOfIdsIsNoId`, `MapHelperTest.testANullInAnArrayIsNoValue`.

### Q134 — A count filter on a relationship dropped every node whose id is in a numeric field · **fixed in 0.23.0** · severity: silent missing rows (filed 2026-12-31 from the Q131 audit)
- **Seen** (reproduced on an embedded node): with `entityA.id` mapped as `long`, `WHERE count(k) > 1` answered no rows, whatever the counts. With `keyword` it was right.
- **Cause:** `DiscreteVertexController.filterByAggregation` keeps the nodes whose id is among the keys of a `terms` aggregation. A node's id is text, and the keys of a numeric or boolean field are numbers.
- **Affected:** relationship documents of your own indices with a numeric or boolean `entityA.id`. Engine-created indices hold these ids as text.
- **Fix:** the key's text is compared (`SearchAggDataItem.id`). A whole number in a `double` field is compared as `7`, as documents write it, not as OpenSearch's `7.0`.
- **What clients see:** rows that were missing.
- **Left:** an id that a document writes differently from the number the index holds (`"05"` in a `long` field) is still dropped by a count filter, and its relationships count for the node `"5"`, if there is one: the index holds one number for both. So is a decimal id in a `float` or `half_float` field, which holds another number than the document (read from the code).
- Tests: `CountFilterIT.testACountFilterFindsTheNodesWhoseIdIsInAFieldOfAnyType`, `SearchAggDataItemTest.testAnIdIsTextWhateverTheFieldHolds`.

### Q150 — A count filter on a `Field` relationship groups by a field its documents don't have · **open, read from the code, not run** · severity: silent missing rows (filed 2026-12-31 with Q134)
- **Seen:** `RelationFilterOpTranslationStrategy` (`fuse-dv-gta`) always counts per `entityA.id` ("todo take this from the schema"). That is the engine's layout of relationship documents. A `Field` relationship (F21) is a field of its source's document, which has no `entityA.id`, so no group and no node would pass.
- **Affected:** `WHERE count(r) > 1` on a `Field` relationship of a mapped index.
- **Workaround:** return the count per node (`RETURN f.id, count(r)`) and filter in the client.
- **Owner decision (2026-12-31):** not fixed in 0.23.0; it ships open and is named in the [release notes](../releases/v0.23.0.md#known-issues-that-ship-open).
- **Fix idea:** take the id field of the relationship's end A from the schema, or refuse the query. Units: small.

### Q151 — A Point in Time on a filtered alias and its index lost the alias's filter · **fixed in 0.23.0** · severity: silent extra rows (filed 2026-12-31 with Q132)
- **Seen** (reproduced on an embedded node, with a Point in Time opened as the engine does): a consistent cursor on a query that reads one type from a filtered alias and another from the alias's index (or from another alias of it) also returned the documents the alias hides. Hops, counts and searches of a derived entity did.
- **Cause:** OpenSearch keeps one filter per index of a Point in Time. It drops an alias's filter when the index is named too, and merges those of two aliases. A search on a Point in Time names no indices, so the engine only filtered by `_index`.
- **Fix:** the engine reads the filters of the aliases a cursor's Point in Time is opened on (`AliasQueries`) and adds an alias's own filter to every search of it (`SearchHitScrollIterable.readPointInTime`).
- **What clients see:** the rows the alias hides are gone from such consistent cursors. Cursors that aren't consistent were right.
- **Cost:** opening a consistent cursor on two or more names asks OpenSearch for them once (`GET /<names>`) before the Point in Time is opened. That needs `indices:admin/get`, which the role in [the AWS guide](../deploy/aws.md#step-1-access-for-the-engine) has. It is asked again when another engine task goes on with the cursor. **Release note:** a role without that permission loses its consistent cursors on two or more names, filtered alias or not: they fail with OpenSearch's message. So does going on with one that an older engine opened; it can be tried again once the role has the permission, while the Point in Time is open.
- **Left:** an alias redefined in the moment before the Point in Time is opened keeps the older filter, and one redefined before another engine task goes on with the cursor gets the newer. An alias that only a name with a `*` matches keeps no filter of its own. An alias's search routing without a filter is not put back (read from the code, not run).
- Tests: `PointInTimeConsistencyIT.testADerivedEntityIsReadThroughTheFilterOfAnAlias`, `testEveryAliasKeepsItsOwnFilter`, `testNoPointInTimeStaysOpenWhenTheAliasesAreRefused`, `StandardCursorDriverResumeTest` (with the extension of Q170), `CountFilterIT.testACountFilterOnAPointInTimeCountsThroughTheFilterOfAnAlias`, `RestBridgeClientTest.testGetIndexAnswersTheAliasesWithTheirFilters`.

### Q152 — A search ordered by relevance, and a `neighbourhood` cursor's last search, ignore the Point in Time of a consistent cursor · **open, read from the code** · severity: rows of two moments (filed 2026-12-31 with Q132)
- **Seen:** `DiscreteElementVertexController.scoredSearch` (F34.4) reads the current documents, because `readPointInTime` wraps the query in a filter, which drops the scores. The hops after it read the Point in Time.
- **The same** in the last search of a `neighbourhood` cursor, which reads the documents of the ids it collected (`NeighbourhoodCursor`).
- **Affected:** consistent cursors on queries ordered by score, while the index is written to.
- **Fix idea:** keep the query in `must` and add only the `_index` condition as a filter. Units: small.

### Q153 — When no node of a batch passes a count filter, the next search reads every relationship of the type · **open** · severity: slow, or a refusal (filed 2026-12-31 with Q134)
- **Seen** on an embedded node: after a count that no node passed, `DiscreteVertexController` sent the search of the matches without the nodes' ids. The hits belong to no node, so the answer is right, but every relationship of that type is read, once per batch, up to the engine's cap.
- **Not run:** whether such a read then counts against a traversal budget, or is refused at the cap (Q69).
- **Fix idea:** end the batch when no node is left. Units: small.

### Q154 — A row query that starts at a derived entity drops every value past the first 10,000, with no flag · **open, read from the code, not run** · severity: silent missing rows (filed 2027-01-01)
- **Found** by reading the code of the F18 slices again with the limits in mind; the [F18 design note](F18_AGGREGATIONS_DESIGN.md#found-on-the-way-flagged-not-fixed) named it as a known limit ("the silence isn't in KNOWN_ISSUES") and [release notes v0.23.0](../releases/v0.23.0.md) say a pushed hop is no longer cut by it. Nothing was run.
- **What goes wrong:** `MATCH (a:Airport) RETURN a`, or any row query whose first step is an entity derived from a field (F21.4, mapping `Derived`) that has more than 10,000 distinct values, answers the first 10,000 values (in OpenSearch's order, by document count) and nothing else. The answer has no `truncated` field and no error, and the log has no line. The hops after it start from those 10,000 only, so rows that should be reached through the left-out values are missing too. The same query as an aggregate is flagged (`derivedValues`) or refused, and so is a count of one hop to a derived end that OpenSearch computes (F18 slice 4, no such limit there).
- **Am I affected?** Only a query that starts at a derived entity and returns rows (or goes on with hops), on a field with more than 10,000 distinct values. To tell: run the same query as `RETURN count(a)` (flagged when values were left out) or ask OpenSearch for the field's `cardinality`, and compare with the number of rows.
- **Cause:** `DerivedVertexSearch.collect` reads the values with a `terms` aggregation of `size(MAX_VALUES)`, 10,000 (`DerivedVertexSearch.java:69,149`). It reads `sum_other_doc_count` to see that values are left over, but only acts when the query is an aggregate: `scope.isAggregate() && ids.getSumOfOtherDocCounts() > 0` (`:156-157`). For a row query the condition is false, so the left-over values are dropped unseen. `DerivedVertexSearchCapTest.testRowsStayAsTheyWere` asserts this on purpose, because rows were out of scope for F18.
- **What to do now:** keep such a query under 10,000 values: add a filter on the derived entity's own properties, or a `LIMIT` that you know fits; or read the values from OpenSearch directly (`composite` aggregation on the id field, paged) and pass them as ids. Aggregates over one hop are safe. Compare the row count with the field's `cardinality`.
- **How to fix:** the same check as for aggregates, for rows too. Options:
  1. **Flag** (`scope.flag(BudgetBreach.DERIVED_VALUES, MAX_VALUES, label)`): the rows stay, the last page says `truncated` with the limit and the entity. Does not break any client, but the answer is still short.
  2. **Refuse** per `onBreach` (`scope.breached(...)`, as `maxFrontier` does): `fail`, the engine default, answers 422 naming the limit; `truncate` returns the 10,000 values' rows flagged. Safer, because a client can't read a short answer as complete, but a query that worked by luck (many values, a `LIMIT` that is met early) would now be refused.
  3. **Raise or stream:** read the values with a paged `composite` aggregation instead of one `terms` of 10,000, so there is no value limit; the cost is that one entity's values then live in the engine's memory, bounded only by the heap (see Q81).
  - **Recommended:** 2 for the default (`fail`) with 1's text on `truncate`, so that rows and aggregates follow the same rule; 3 as a later step if a real query needs more than 10,000 values. Only the `isAggregate()` condition changes. What clients see: a 422 (or a `truncated` object) where they got a short answer before; nothing changes under 10,000 values. Make `MAX_VALUES` a setting at the same time (today it is a constant), so that an engine can raise it.
  - **Tests that would prove it:** a unit test next to `DerivedVertexSearchCapTest` with a stubbed client answering `sum_other_doc_count > 0` (it replaces `testRowsStayAsTheyWere`): a row scope is flagged, `fail` throws `BudgetExceededException`, and 0 left over stays quiet; a cursor-level test that the flag reaches the last page (`StandardPageDriver`). Docker e2e: load 10,001 documents with distinct values of one field, map them as a derived entity, run the row query and expect 422 (and `onBreach: truncate` the flag), then with 10,000 values expect all rows and no flag.
- **Related:** Q69 and Q73 (the same kind of silent cut, fixed), Q81, Q155 and Q156.
- **Status:** open, not fixed. **Size:** small, 1 unit (Opus: it changes query answers).

### Q155 — After 1,000,000 distinct matches a row cursor can return a repeated match again, with no flag · **open, read from the code, not run** · severity: silent extra rows (filed 2027-01-01)
- **Found** by reading `DistinctMatches` (ROADMAP 7.13) with the limits in mind. The [F18 design note](F18_AGGREGATIONS_DESIGN.md#found-on-the-way-flagged-not-fixed) lists it for the `count` cursor; the row cursors share the code and have the same gap. The ROADMAP and the AWS guide describe the 1,000,000 as a memory limit; neither says the answer is then unsafe. Nothing was run.
- **What goes wrong:** every row cursor (`paths`, the default cursor, `csv`, `graphHierarchy`) drops a repeated match by remembering a 128-bit hash of each one. It remembers 1,000,000 per cursor. Past that, new matches are still returned but are not remembered, so if one of them comes out of the traversal a second time it is returned a second time. The rows are the right ones plus duplicates. Nothing tells the client: one line in the engine's log, once per cursor, and no `truncated` field. A client that sums or counts the rows gets a number that is too high; one that loads them gets duplicates.
- **Am I affected?** Only a cursor that returns more than 1,000,000 distinct matches, and only a query whose matches can repeat: a relationship read in both directions (an undirected hop), a union of two patterns, or any plan that reaches the same bound elements by two routes (read from the code, `AggregateCursor.readsEachMatchOnce` is the engine's own test for a plan that cannot repeat: one search of one index by document id). A scan of one type, read by document id, cannot repeat, and the repeat check costs it memory for nothing. To tell: the log line `cursor remembers 1000000 distinct matches` (the setting it names is `fuse.cursor.distinctMatches.max`); or count the rows and the distinct ones in the client.
- **Cause:** `DistinctMatches.firstTime` adds a key only while `seen.size() < maxTracked` and otherwise logs once (`DistinctMatches.java:86-92`, default `:51`); it then returns `true` (a first time) for a match it did not remember. The page-filling loop `DistinctMatches.next` and the cursors (`PathsTraversalCursor.java:130`, `ForwardOnlyPathsTraversalCursor.java:69`, `NewGraphHierarchyTraversalCursor.java:133`) never ask whether it was full. The aggregate cursor does ask (`AggregateCursor.java:135-136`, flagged as `maxMatches`), so the same query as `count(*)` is flagged or refused while its rows are not.
- **What to do now:** filter or split the query so that each cursor returns fewer than 1,000,000 matches (by a key range, for example); raise `fuse.cursor.distinctMatches.max` as a JVM property if the heap can hold it (about 80 bytes a match, so 80 MB per 1,000,000, per open cursor); drop repeats in the client (by the ids of the row's elements) for a larger answer; delete the query when done, since the set is held until then. For a count of rows use `RETURN count(*)` over one hop, which OpenSearch computes without this limit since 0.23.0.
- **How to fix:** options, cheapest first:
  1. **Do not remember what cannot repeat:** when the plan reads each match once (`readsEachMatchOnce`, moved out of `AggregateCursor` to a shared place), skip the set. A plain scan of any size then returns all its rows with no limit and no memory; it removes the most common way to pass 1,000,000. No client-visible change except that large scans stop holding 80 MB.
  2. **Flag it:** when the set is full, call `scope.flag(BudgetBreach.MAX_MATCHES, maxTracked, null)` (it already exists and has text that names the setting). The rows keep coming, the last page says `truncated` and that repeats may follow. Does not break a client.
  3. **Refuse** per `onBreach` (`scope.breached(BudgetBreach.MAX_MATCHES, ...)`): `fail` gives 422 at the 1,000,001st remembered match; `truncate` ends the cursor flagged. This is what aggregates do. Safest for correctness; a cursor that today returns 2,000,000 distinct rows by luck would be refused, so apply it only where 1 does not apply.
  4. **Exact past the limit:** keep the set on disk or in a scratch index, so no limit and no repeats. The cost is new storage and clean-up; a separate item, for a measured need only.
  - **Recommended:** 1 and 2 together (no behaviour change for scans, a flag for the rest), 3 for an engine that sets `onBreach: fail` explicitly. What clients see: a `truncated` object with `maxMatches` on the last page of such a cursor.
  - **Tests that would prove it:** unit, in `DistinctMatchesTest`: with `maxTracked = 3` feed 5 distinct paths and then a repeat of the fifth; assert the scope is flagged (it is not today), and that a plan marked as not repeating makes no set. In `PathsTraversalCursorTest`-style: the flag reaches the page (`StandardPageDriver` sets it on the last page). Docker e2e: start the engine with `-Dfuse.cursor.distinctMatches.max=5`, load a few dozen relationships, run an undirected hop that returns each match twice, page to the end, and expect the flag (today: the repeats come out and nothing is flagged); and a scan of more than 5 rows with no flag and no duplicates.
- **Related:** Q81 (memory of a cursor), Q156 (the same limit in the `count` cursor), Q154, and the F18 design note.
- **Status:** open, not fixed. **Size:** small to medium, 2 units with Q156 (Opus: it changes query answers).

### Q156 — The same 1,000,000-match limit in the `count` cursor: a repeated match is counted again, with no flag · **open, read from the code, not run** · severity: silent wrong count, too high (filed 2027-01-01)
- **Found** by reading `CountTraversalCursor` next to `DistinctMatches`. The [F18 design note](F18_AGGREGATIONS_DESIGN.md#found-on-the-way-flagged-not-fixed) lists it. It is not the same as Q155 in one way: the client gets a count (per type) and there are no rows to compare, so it has no way to see the duplicate. It is also not a lower count: the limit makes the count **higher**, by the repeats. (The traversal budgets of `maxNodes` and the others do lower it, flagged: [traversal budgets](../tutorial/sample/dragons/traversal-budgets.md).)
- **What goes wrong:** the `count` cursor (`createCursorRequest` of type `count`, not Cypher `count()`) counts each distinct match once by the same hash set as Q155. After 1,000,000 remembered matches a repeat of a newer match is counted again. The result is a count per type that is too high by the repeats, with the same bounds as Q155 (matches that can repeat, more than 1,000,000 distinct ones), and nothing on the result says so.
- **Am I affected?** A `count` cursor over a query that returns more than 1,000,000 distinct matches and whose matches can repeat (see Q155). Cypher `RETURN count(*)` is not this cursor: it is an aggregate, and is flagged or refused at the same limit (`maxMatches`), or counted by OpenSearch with no limit for one hop. To tell: the log line of Q155, or compare with `RETURN count(*)` for the same pattern.
- **Cause:** `CountTraversalCursor.toQuery` filters the paths by `distinctMatches()::firstTime` (`CountTraversalCursor.java:77`) and never asks whether the set was full; `firstTime` returns `true` for a match it could not remember (`DistinctMatches.java:86-92`). The result is a single `AssignmentCount`, so the page driver's `setTruncated(getFlagged())` on the last page (`StandardPageDriver.java:150-152`) would carry a flag if one were set; none is.
- **What to do now:** use Cypher `RETURN count(*)` (or `count(x)`) instead, or add a filter so that fewer than 1,000,000 matches are read; compare against the `_count` of OpenSearch for a single type.
- **How to fix:** the same change as Q155, one place: `DistinctMatches` reports when it is full, and the `count` cursor flags (or refuses) through the scope. Because the client cannot check a count, refusing is a better default here than for rows: `fail` gives 422 with `maxMatches`, and `truncate` returns the count of what was read, flagged "each count can be too low or too high". The same skip for plans that read each match once keeps an honest big count of a plain scan exact and cheap (count of a scan needs no set at all). What clients see: 422 or a `truncated` object instead of a count that looks complete.
  - **Tests that would prove it:** unit, next to `DistinctMatchesTest`/the `count` cursor's tests: with `maxTracked = 3`, five matches then a repeat of the fifth: the count is 6 today and unflagged; expected is a flag (or a refusal under `fail`); a plan that reads each match once is counted with no flag past the limit. Docker e2e: `-Dfuse.cursor.distinctMatches.max=5`, an undirected hop over a few dozen relationships with the `count` cursor: compare with the same query as `RETURN count(*)`, and expect the flag.
- **Related:** Q155 (fix both in one PR), Q81, the F18 design note, and the [counting guide](../tutorial/sample/dragons/cypher-count.md).
- **Status:** open, not fixed. **Size:** covered by Q155's 2 units (Opus).

### Q135 — Aggregates don't find the mapping of a property that is read from a field of another name · **open, read from the code, not run** (filed 2026-12-31, found with Q114)
- **Seen:** `AggregateCursor.stored` looks the property's own name up in the index's mapping. For a renamed property (`price` read from `unit.price`), or one copied from a derived entity's source, it finds nothing and the field's type and date format count as unknown, or it finds an unrelated field that has the property's name.
- **Effect:** a date key is the stored text, not ISO 8601, and `min` and `max` of a date answer HTTP 422; a fraction in a whole-number field isn't cut off; a `float` property in a `double` field is still rounded to 32 bits (Q114).
- **Workaround:** for decimals, the ontology type `double`.
- **Fix idea:** look up the field's name from the schema (`SchemaFields.renames`). Date keys of such properties would change. Units: small.

### Q136 — `SnifferFuseClient`: an engine that hangs holds up the refresh, and only 10 engines are read · **open, partly run** (filed 2026-12-31, found with Q113)
- **Seen:** `FuseHttp` sets no timeout. An address that didn't answer held one connection attempt for 150 s in a local test run; an engine that accepts the call and never answers would hold it for good (read from the code). The engines are called one after the other, so the others can expire meanwhile.
- **Also (read from the code):** the search of `fuse_node_info` sets no size, so OpenSearch returns 10 documents. Stopped engines are never removed and count among them.
- **Affected:** Java programs that use this client.
- **Fix idea:** a timeout for the call that lists an engine, a size for the search, and leaving out engines whose `updateTime` is old. Units: small.

### Q137 — Aggregates use the document's decimal where the index holds a whole number or a `scaled_float` · **open, read from the code, not run** · severity: low (filed 2026-12-31, found with Q114)
- **Seen:** with the ontology type `float` or `double` and an `integer` or `long` field, a document's `1.9` is added and grouped as 1.9 (`AggregateValue.single`). The index holds 1, which is what a `WHERE` compares. The ontology types `int` and `long` cut it to 1. A `scaled_float` field likewise holds the value rounded to its `scaling_factor`, and the engine adds the unrounded one.
- **Workaround:** the ontology type `int` or `long`, or a `double` field.
- **Fix idea:** cut or round the value as the index does. Units: small.

### Q170 — A cursor's Point in Time could expire while its rows were still being read · **fixed in 0.23.0** · severity: a refused answer, no wrong rows (found 2026-12-31 by a Docker e2e case that failed once)
- **Cause:** the Point in Time stays open for one `ttl` of the query, and only a search extended it. A search reads up to `opensearch.scroll_size` rows ahead (10,000 in the image). Saving or returning those rows extended the query, the cursor and its lease, but not the Point in Time.
- **Seen by a client:** an async projection whose engine is gone is asked for a page on another engine, within the `ttl` of its last heartbeat. It gets `409` "its Point in Time has expired" without a `Retry-After`, instead of being run again. `GET .../projection/progress` there answers `404`, as on any engine that did not run it. The rows saved so far stay, and the query has to be posted again.
- **Also affected, read from the code, not run:** any consistent cursor, on one engine too, when more than a `ttl` passes between two of its searches while its pages are still asked for. The next search finds no Point in Time and the page, or the projection, fails.
- **Why it was rare:** OpenSearch closes expired ones once a minute (`search.keep_alive_interval`), so one often outlives its keep-alive. The default `ttl` is 5 minutes; the e2e case uses 45 s.
- **Workaround before the fix:** a longer `ttl` on the query.
- **Also affected, read from the code, not run:** a projection that waits longer than its `ttl` for one of the engine's projection threads (two by default). Its first search then finds no Point in Time.
- **Fix:** while a cursor is read, its Point in Time is extended by a search for no rows that the page does not wait for, once 10 seconds, or a third of the `ttl` when that is shorter, have passed since the last time. Both a page and the heartbeat of the cursor's lease do it, so a waiting projection, a slow page and a takeover that reads earlier pages again are covered when the cursor has a lease.
- **Left:**
  - A cursor without a lease has no heartbeat, so only its pages and searches extend it, and a projection that waits for a thread is not covered. That is a consistent cursor that can't move between engines (such as `graph`, or one on a query with inner queries), and every cursor with `fuse.resources.durable = false`.
  - The heartbeat beats every third of the lease (10 seconds by default). With a `ttl` no longer than that, the Point in Time can expire between two beats.
  - A page within those 10 seconds does not extend it, so it may expire up to that much before the query does. Keeping it open for longer than the `ttl` would close the gap, but OpenSearch refuses a keep-alive above its own limit, which a `ttl` may already be at.
- Tests: `PointInTimesTest`, `StandardCursorDriverPointInTimeTest`, `PageDriverBaseHandoverTest.testPointInTimeIsExtendedWithEachPageADrainReads`, `PageDriverBaseCursorEndTest.testPointInTimeIsExtendedWithEachPageAlsoOfACursorWithoutALease`, `PersistentResourceStoreIT.testHeartbeatExtendsThePointInTimeUntilAnotherEngineHoldsTheCursor`, `docker/e2e/cursor_handover.py` (CI closes expired ones every second, so the case no longer depends on when that runs).

### Q121 — `=~` (and V1 `like`) with text in more than one place matches rows it should not; `=~ '.*'` keeps nodes that lack the property · **open, read from the code** · severity: silent wrong answers (filed 2026-12-31 from the Q119 audit; not run on a cluster)
- **Seen:** `LikeUtil.applyWildcardRules` (`fuse-dv-asg`, used by `LikeConstraintTransformationAsgStrategy` and `LikeAnyConstraintTransformationAsgStrategy`) splits the pattern on `*` and turns each piece of text into a separate filter ANDed with the others: `piece*` for an anchored first piece, `*piece` for an anchored last one, `*piece*` otherwise (an `eq` on the ngrams field where the index has one). The order and the overlap of the pieces are lost. `p.name =~ '.*a.*b.*'` also matches "ba", and `'a.*a'` matches "a".
- **A pattern that is only gaps** (`=~ '.*'`) leaves no piece, so no filter is added: nodes without the property stay in the answer, where Cypher keeps none.
- **Affected:** Cypher `=~` on a node property (Q119 left it in place, see there) and V1 `like`, because both use the same utility. Which releases: not checked; the code is old.
- **Workaround:** use one piece of text per pattern (`'.*a'`, `'a.*'`, `'.*a.*'`) or `CONTAINS`/`STARTS WITH`/`ENDS WITH`, and check the rows of a pattern with two pieces.
- **Fix idea:** keep the order, for example one `wildcard` query with the whole pattern, or refuse a pattern with text in more than one place until then (the Q119 refusal is the place). Units: small (one utility and its tests); refusing or translating is the owner's choice.

### Q122 — Cypher `WHERE` numbers and counts: an octal number is read as decimal, and `DISTINCT` in a count filter is ignored · **open, partly read from the code** · severity: low to medium, silent wrong answer for octal (filed 2026-12-31 from the Q119 audit)
- **Seen:**
  - `010` is read as 10, not 8 (`OntologyPropertyTypeFactory` uses `Long.parseLong`, which reads `010` as 10; read from the code). A hexadecimal, exponent or decimal literal on an integer property fails in the same call with a loud but poor message (`0x10`, `1e3`, `1.5`); Q119 expected it to fail at parse, which holds, so only the message could be better.
  - `count(DISTINCT r) > 1` in `WHERE` (**read from the code**): `CountExpression` (`fuse-asg`) has no handling of `DISTINCT`, so it is ignored. No wrong result is shown: the filter is a bucket selector on the document count per end, and a relationship is one document per direction, so `count(r)` and `count(DISTINCT r)` should agree. Q119 refuses `count(r.p)` and a function around `count(r)` for being read as `count(r)`; `DISTINCT` could be refused the same way.
- **Affected:** queries with such a literal or filter. Nothing is stored wrongly.
- **Workaround:** write whole numbers without a leading zero.
- **Fix idea:** refuse a leading zero and `DISTINCT` inside the count filter with the Q119 message ("Unsupported Cypher condition"). Units: small.

### Q123 — A UTC offset after the default date format is dropped, and one after `am`/`pm` is misread, without an error · **open, carried over from Q108** · severity: silent wrong data (filed 2026-12-31; first noted in Q108)
- **Seen:** `2020-01-15 10:20:30.123+02:00` is stored as 10:20:30.123 (the offset is ignored); `2020-07-15 1:20:30 pm +02:00` is read as 14:00:30 and `... PM +0200` as the year 200. These are the Q108 findings, carried over; they were not re-read or run for this entry.
- **Affected:** loads of dates in these shapes (and projections that write them back). ISO dates with a zone, epoch milliseconds and dates without an offset are not affected; the daylight-saving fault of Q108 is separate and fixed.
- **Workaround:** load such dates as ISO (`2020-01-15T10:20:30.123+02:00`) or as epoch milliseconds (ISO dates with a zone need 0.22.2 or later, see Q108; use epoch milliseconds before). Dates already stored this way stay wrong: load them again (`UPSERT`).
- **Fix idea:** make the default and the am/pm formats take an optional offset, or refuse a value with trailing text instead of dropping or misreading it. A value that fails validation is dropped from the document today (L2), so refusing is a behaviour change to announce. Units: small to medium; tests with each shape in the style of `DateParserZoneTest`.

### Q124 — `id` filters on `=`/`IN` still go to the document `_id`, and a CSV relationship's `id` can differ from its `_id` · **open, read from the code** · severity: silent no rows or wrong rows on some existing indices (filed 2026-12-31; first noted in Q90)
- **Seen:**
  - `HiddenQueryTranslator.comparesWholeIds` (`fuse-dv-unipop`) sends `=`, `<>`, `IN`, existence and `match` on `id` to `_id`. By reading, `ConstraintSearchAppender.renameFields` first replaces `id` with the schema's `idField`, so an index whose `idField` has another name is filtered on that field. What remains is an `idField` that is literally `id` while `_id` differs, and nodes of several types with different or no declared `idField`: these find nothing, or other rows, with no error. Q90 moved only the range, prefix and wildcard forms to the `id` field.
  - `CSVTransformer.translate` (relationship) first writes `id` as `<id>.<out|in>`, equal to the document `_id`. `populatePropertyFields` runs after it, and when the ontology has a property named like the id field and the row has that column, the raw value replaces the suffixed one. So a relationship's `id` and `_id` can differ. Q90 gives this as the reason it refuses range, prefix and similar filters on a relationship's id.
- **Affected:** an existing index whose `idField` is `id` and differs from `_id` (first point); relationships loaded from a CSV with an id column (second). Which releases: not checked. Engine-created node indices are not affected by the first point.
- **Workaround:** filter by a property other than `id`, or declare the `idField` that matches the `_id`.
- **Fix idea:** for the first point, send `=`/`IN` to the `id` field when the schema's `idField` is `id`; for the second, keep the suffixed id in the loader's own field, or refuse the form for an existing index with a different `idField`. Units: medium (the translator, the loader and a Docker case with a mapped index).

### Q125 — A saved projection keeps one tag for an entity matched under two tags; a relationship end that matches nothing is dropped or throws; the text form of a row prints ends by id alone · **open, read from the code** · severity: silent wrong rows (filed 2026-12-31; first noted in Q109)
- **Seen:**
  - `ProjectionTransformer.translate(Entity, ...)` writes each entity once, with `entity.tag()`, the first of its tags (`Entity.tag()` returns the first of `geteTag()`). A relationship that names the entity's other tag still finds it (`isEnd` accepts any tag), but the saved node carries only one tag, so a reader that goes by the saved tag misses the other. Not run.
  - A relationship whose **target** tag matches no entity of the row ends in `.findFirst().get()` and throws `NoSuchElementException`. One whose **source** tag matches no entity is attached to no node and is **dropped without an error**.
  - `AssignmentDescriptor` (the text form of a row) looks the ends up by id alone (`byId`), so Person 0 owning Dragon 0 prints both ends as the same entity (Q109 noted this). It is also the duplicate key of `AssignmentsQueryResult.distinct` (used by `FindPathsTraversalCursor`), so changing its text changes which rows are kept there; the relationship id is in the text, so no lost row was found. Its fallback for a missing end builds the entity with the **source's** id (`rel.geteID1()` in both fallbacks). The saved-row hash does not use it (`buildAssignment` hashes `assignment.toString()`).
  - `Assignment.getEntityById` and `Assignment.getRelationBySource` are public and have no caller in the repository; `getEntityById` is the id-only lookup behind Q109.
- **Affected:** projections of a pattern in which one entity is matched under two tags (a repeated node variable), and rows whose relationship ends match no entity. No lost rows were found from the text form.
- **Workaround:** none needed for ordinary patterns.
- **Fix idea:** save every tag of an entity, or one node per tag; make `AssignmentDescriptor` print the end by type, id and tag; throw with a message for a source that matches nothing, and give the target's bare `NoSuchElementException` a message too; delete the two unused getters. Units: medium, with the cursor tests that build such rows.

### Q126 — The dashboard's element count: an `error` bucket cannot be told from a failure, the message is raw, and the two edge counts overwrite each other · **open, read from the code** · severity: medium, silent wrong counts for edge types (filed 2026-12-31; first noted in Q111)
- **Seen** (`StandardDashboardDriver.collectIndexMetadata`, `fuse-service`; nothing run):
  - A partial answer is **not** a gap: `builder.get()` goes through `RestBridgeClient.search`, which throws on `timed_out` or failed shards unless partial results are allowed (only `graphElementCreated` allows them), so it lands in the outer `catch` and becomes an `error` object.
  - A type with a stored `type` bucket named `error` writes `statistics.put("error", n)`, and a failed type writes an `error` object under the same key (after `removeAll()`, so the two do not meet in one object). A client cannot tell a real bucket named `error` from the failure key, and one that skips `error` (Q111) skips a real count.
  - The failure's message is `Throwable.getMessage()` as the cluster gave it; it may carry an index or host name. Clients get it in the 200 answer.
  - For a relationship type, the counts by source type and by destination type are put into the same object by type name (`edgeSourceCount`, then `edgeDestCount`), so a type that is both loses its source count. A failure inside one of the three aggregation reads is only logged, so that part of the object is missing.
  - A missing index: the behaviour is **unconfirmed**; the failure would land in the outer `catch` and put an `error` under the type. Not run.
- **Affected:** the dashboard's graph element count. Releases: not checked. Nothing stored is wrong.
- **Workaround:** count with a query (`RETURN count(...)`) when the number matters.
- **Fix idea:** move the error out of the count namespace (for example `{"counts": {...}, "errors": [...]}`, with a note for clients); give a short fixed message; keep the two edge counts under separate keys; check the missing index. The answer's shape changes: announce it. Units: small to medium.

### Q127 — Shared state left in `AsgMappingStrategy` and `IterablePlanOpDescriptor` · **open, read from the code** · severity: low (filed 2026-12-31; first noted in Q82)
- **`AsgMappingStrategy`** keeps the source and target ontology accessors of the current query in instance fields (`sourceAccessor`, `targetAccessor`, set in `apply`), as `AsgNamedParametersStrategy` did before Q82. No configuration builds it: the repository names it only in its test and in a comment of `StandardCursorDriver`. If it were wired, two parallel requests could translate with each other's ontologies.
- **`IterablePlanOpDescriptor`** creates its three shared descriptors lazily in static fields without synchronization (`getFull`, `getLight`, `getSimple`). The instances hold no per-request state (a mode and a map of descriptors), so a race can at worst build one twice; that a thread sees one half built is only theoretical.
- **Fix idea:** pass the accessors through the call (or keep them in locals), initialize the three descriptors in the class, or delete the strategy if it stays unused. Units: small; Q82's parallel-translation test can take both.

### Q128 — Test gaps from the 0.22.2 audit: `PathsTraversalCursor.boundTo` refusal and `ProjectionTransformer` ends that match nothing · **open** (filed 2026-12-31)
- **Seen:** no test makes `PathsTraversalCursor.boundTo` throw (`no element of the path is bound to <tag>`); `PathsTraversalCursorTest` has four tests (the undirected ends and a saved row after going back) and none for it. `ProjectionTransformerTest` has one test (`testTransform`); none covers a relationship whose source tag matches no entity (dropped without an error) or whose target tag matches none (throws), the behaviour described in Q125.
- **Fix idea:** a characterization test for each of the three behaviours, written before Q125 is changed. Units: small.

### Q129 — An untyped node failed when an `Event` entity is mapped by an alias or an index pattern · **fixed in 0.23.0** (filed and fixed 2026-12-31, found with F51.3)
- **Seen:** a search hit names its concrete index (`flights-000002`), but `VertexSchemaLabels` looked it up under the name in the index provider (`flights`, `flights-*`). It found no type, and `DiscreteVertexConverter` threw "No vertex schema for document ...". It affected a node without a type, or with several, whose documents have no `type` field.
- **Fix:** a pattern is matched by name. For an alias the engine asks OpenSearch which indices it holds (a mappings request), at most once per name in a search. The answer is kept for that search only, because an alias can move. It asks only when no other rule names the type, so other queries send nothing more.
- **Unchanged:** an index that two entities cover is not guessed, and fails, unless one of them has the index's own name: that one then takes all its documents, without a warning.
- Tests: four in `VertexLabelResolutionTest`; the alias case runs on a cluster in the Docker suite (`docker/e2e/materialized_entities.py`).

### Q106 — A `graphHierarchy` cursor over a plain scan added up `maxNodes` over its pages · **fixed** (0.22.0; found 2026-12-28 in the review of Q104)
- **Seen:** a paged read of one type was refused (422), or cut with `onBreach: truncate`, once its pages held more than `maxNodes` nodes together (5,000,000 in the image), though every page was below it. Any other cursor but `graph` counts a plain scan per page (Q68). The Dragons extension's `LogicalGraphCursorRequest` did the same.
- **Cause:** Q68 left out every graph-type request because a `graph` page is the whole graph so far. A `graphHierarchy` page is only the graph of its own matches.
- **Fix:** `StandardPageDriver` counts it per page. The cursor also kept the id of every element it had counted, which only `maxNodes` bounded; for a plain scan it no longer keeps them. What still grows is `DistinctMatches`, at most 1,000,000 matches.
- **What clients see:** such a read goes on to its last row, up to `opensearch.default_search_size` (10,000,000, Q69). A page of more nodes than `maxNodes` is still refused or cut, and the cursor stays so, as before. Without `countTags` one page reads every row, so it still meets the cap.
- **Past 1,000,000 matches** an entity stored in two indices of its type can come again on a later page, as before, and now counts again towards the page size: a page can hold fewer entities than asked, none is lost.
- **Unchanged:** a pattern with a relationship, a node without a type, a `UNION` and every `graph` cursor add up over the cursor.
- Tests: `StandardPageDriverBudgetTest`, `NewGraphHierarchyTraversalCursorTest`, `docker/e2e/cursor_handover.py`.

### Q85 follow-up (open) — a `shortestPath()` probe that runs out of traversal budget answers 500 while the final page answers 422
- Noted in Q85 above; not changed. Open item, no owner decision yet.

### Q79 — A typed target on a backward hop, such as `(d:Dragon)<-[:Own]-(p:Person)`, may read redundant properties from the wrong end · **fixed with Q99** (flagged 2026-12-24)
- **Reported** by the F47 work (#548, class hierarchies); not reproduced and not investigated. The F47 note says properties on a
  backward or undirected hop are read from the node, so this may already be covered; no test is known for the typed-target case.
- **Q99 (0.22.0):** reproduced for returned properties (on `Fire`) and fixed; `hop_properties_check` covers the typed-target case. Filters were already right (Q23).

### Q75 — The OpenAPI `Error.budget` enum lacks `maxPaths` and `scanLimit` · **fixed** (0.21)
- **Found:** noted in the Q73 PR (#540). The engine already answers 422 errors that name these two budgets (Q69, F2.2), but the
  enum of `budget` in the `Error` schema of `openapi.json` lists `maxNodes`, `maxFrontier`, `maxEdgesPerNode` and `timeoutMs`.
  A client generated from the spec (the Python client is) may reject or mis-type the value. Not reproduced with a generated client.
- **Fix:** the enum lists `maxPaths` and `scanLimit`; the Python client's `ErrorBudget` enum got the same two values. Test: `test_errorBudgetEnumListsEveryBudgetTheEngineRefusesOn`. Also: `openapi_drift.py` skips AppleDouble `._*` files (it crashed on them on an external drive).

### Q76 — A graph JSON load ends on a partition date it cannot read · **open** (flagged 2026-12-24, not reproduced here, not fixed; assessed 2026-12-25: not a small change)
- **Reported** in the batch notes after the Q62 work (#542), which found the same behaviour in the CSV load: a value the
  translation throws on (an unreadable partition date) ends the load (400 when nothing was sent yet, else a `load stopped`
  failure) instead of failing only its row. The graph JSON load is reported to do the same; it was not run for this entry.
  Q62's "Open decision" (fail only the row?) covers both. Related and already listed in Q62: a property value of the wrong type
  (`weight` = `abc`) is left out of the stored document without a report (CSV load).
- **Assessed (2026-12-25):** the fix is a per-row catch in `CSVTransformer` and the JSON transform path plus the "fail only the row?" decision of Q62; it spans engine code in more than one loader, so it was left for its own PR.

### Q77 — Two tasks starting together can race creating `fuse_node_info` · **open** (flagged 2026-12-24, not fixed)
- **Found:** noted in the Q71 PR (#544), "was there before": two engine tasks that start at the same moment can both try to
  create the heartbeat index; the loser's first heartbeat fails once (the next ones are written). Not reproduced here.

### Q78 — `AggFilterTransformationAsgStrategy` is registered and does nothing · **open** (flagged 2026-12-24, not fixed)
- **Found:** noted in the Q60 PR (#537). The strategy is registered in `M1AsgStrategyRegistrar` and `M2AsgStrategyRegistrar`; its
  `apply` finds the `Agg` elements and drops them (a `todo` says it should turn them into a property constraint). With Q60, a
  posted `Agg` is refused earlier, by `AsgStepsValidatorStrategy`, so the strategy is dead code on that path.

### Q74 — The MCP HTTP server answers its protocol errors (400, 404) with a serialized Java exception, stack trace included · **fixed**
- **Found:** 2026-12-23, by the real-client check of [MCP over HTTP](../info/mcp.md#mcp-over-http-streamable-http-0190)
  (fuse-mcp 0.20.0-SNAPSHOT, MCP Java SDK 1.1.5, `HttpServletStreamableServerTransportProvider`).
- **Observed:** these requests get a body that is not a JSON-RPC error but the SDK's `McpError` serialized by Jackson
  (`Content-Type: application/json;charset=utf-8`, about 7 KB):
  - `POST /mcp` with no `Mcp-Session-Id` (not `initialize`): `400`, `jsonRpcError.code` `-32601`, message "Session ID
    required in mcp-session-id header". This is the answer a 2026-07-28 client's first request gets (`server/discover`);
    the Python SDK and Claude Code (the two that probe) fell back to `initialize`.
  - `POST /mcp` with an unknown `Mcp-Session-Id`: `404`, same shape.
  - `POST /mcp` with malformed JSON: `400`, same shape.
  - `GET /mcp` with no session id: `400`, same shape.
  The body has `"cause":null`, `"stackTrace":[...]` (31 frames: `McpHttpGate.doFilter`, the Jetty classes with line numbers),
  `"jsonRpcError":{...}`, `"message"`, `"suppressed"`, `"localizedMessage"`. It shows the class and file names, the SDK and
  Jetty internals and the JVM version. The answers from the server's own gate (401, 403, 421, 400 on a
  bad `MCP-Protocol-Version`) are clean JSON-RPC errors, so the defect is limited to the errors the SDK transport writes.
  Reached only with a valid credential (or `YANGDB_MCP_HTTP_AUTH=none`): the gate answers 401 first.
- **Effect:** information disclosure (low: the version and the stack are not secret, but they help an attacker), and a
  response that is not a JSON-RPC error, so a client gets no code or message to act on: the Python SDK 2.3.0, pinned to
  2026-07-28, reports only "Server returned an error response" for that `400`. The code is `-32601` (method not found)
  for a missing session id, which the SDK reuses; the doc says that code is for an unknown method.
- **Fix (merged, #554):** `McpHttpGate` holds back an error response's body (status 400 and up) and, when it is the SDK's
  serialized `McpError`, answers `{"jsonrpc":"2.0","id":null,"error":{"code":...,"message":...}}` instead (the code and message
  only; `-32601` becomes `-32600`, as no HTTP error is an unknown method; the detail goes to the server log). Same statuses.
  The gate's own answers now carry `"id":null` too. A test per path above checks status, shape and that no class name, file
  name or JVM detail is in the body.
- **Accepted risks (not fixed):** only `getWriter()` is intercepted (a transport that wrote through `getOutputStream()`
  would bypass the gate); a thrown exception drops the held body; a non-`McpError` error body passing through unchanged is
  untested.

### Q73 — A `LIMIT` above `opensearch.max_search_size` was lowered to it in silence · **fixed**
- **Where:** `SizeSearchAppender` sets a step's limit to `Math.min(limit, opensearch.max_search_size)`
  (`ElasticGraphMaxSearchSize`, set in `ExecutorModule`, engine default 1,000,000,000), and `DiscreteElementVertexController`
  applies the same cap to the score order. Nothing marked the answer, unlike the scan cap of Q69. Reproduced in the tests.
- **Reach:** only a deployment that lowers `opensearch.max_search_size`. From Cypher only `ORDER BY search.score(n) DESC
  [LIMIT k]` gets there (`k` at most 10,000); any other `LIMIT` is refused by the translator. A step's own limit is set by
  a Gremlin `limit()` only, which no query language produces today.
- **Fix (owner decision):** the rows are returned, and when rows were left out the cursor's last page (`Cursor.isExhausted`, Q97) carries
  `truncated: {"budget": "limitCap", "limit": N, "hop": ...}`, whatever `onBreach` says. A `LIMIT` that is within the cap, or
  that leaves no row out, is not flagged. A scoring query without a `LIMIT` (the best 10,000) is flagged when the cap is
  lower than that. `BudgetScope.flag` records it without stopping the traversal. Earlier pages are not flagged, as the Python
  client stops reading at a page flagged `truncated`. A projection with `"async": true` is flagged in its
  progress record (Q72).
- **Tests:** `DiscreteScanCapTest`, `ScoreOrderTraversalTest` (embedded OpenSearch), `BudgetScopeTest`,
  `StandardPageDriverBudgetTest`.

### Q72 — An async projection ran with no budget scope, so past `opensearch.default_search_size` it was always refused · **fixed**
- **Where:** `IndexProjectionCursor.getNextResults` with `"async": true` submits `drain` to the projection pool
  (`progress.executor()`). The per-cursor `BudgetScope` made in `StandardPageDriver.nextResults` is held in a thread-local
  (`BudgetScope.current()`), so the pool thread had none.
- **Effect:** `BudgetedSearch.capAtScanLimit` (Q69) with no scope throws `BudgetExceededException` (`scanLimit`) at the
  first hit past the cap, whatever the cursor's `onBreach`: the projection ended `failed`. The traversal caps (`maxNodes` and
  the rest) did not apply to an async drain at all. Reproduced in the unit test, not on a domain.
- **Fix:** the drain takes the cursor's scope to the pool thread and runs each page it reads under it, as the page driver runs a
  page call: `timeoutMs` applies to each page, not to the whole save, which no call waits for. (A blocking projection's
  `timeoutMs` still covers its whole call.) A breach with `truncate`, or a `LIMIT` lowered by the engine (Q73), ends the
  progress record `done` with the new field `truncated`; with `fail` it ends `failed` with the budget's text.
- **Behaviour change:** an async projection that follows relationships now meets the engine's caps, as the blocking one
  always did (`maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `maxPaths`): one that passed a cap used to finish, and now ends
  `failed` with the default `onBreach: fail`. The rows written until then stay in the index, as for any failed projection.
- **Tests:** `IndexProjectionCursorBusyTest`; the Docker e2e `projection async budget`.

### Q71 — `SystemResourceKind.mapping()` declares the node heartbeat's `data` as a non-indexed keyword, but the engine writes an object · **fixed** (0.20)
- **Where:** `SystemResourceKind.mapping()` puts `data` among the fields built by `keyword(false)` (`type: keyword`,
  `index: false`, `doc_values: false`). `PersistantNodeStatusResource.document()` writes `data` as a map of metrics
  (`logStatus()`) on every node heartbeat (kind `node`). `PersistentResourceStore` writes `data` as a JSON string for a
  query or cursor document, which fits the keyword.
- **Reproduced** on the embedded OpenSearch: in an index created from this mapping the heartbeat is rejected. The engine creates
  `fuse_node_info` that way where the cluster doesn't auto-create indices; an auto-created index has a dynamic mapping and takes
  the heartbeat, which is why it went unnoticed.
- **Fix:** `PersistantNodeStatusResource` creates its index with `data` as an `object` with `enabled: false`; the document and
  the mapping of `fuse_system` are unchanged. An index that already has the keyword mapping keeps it: delete `fuse_node_info`
  (it only holds the last heartbeat of each task) and the next heartbeats create it again.
- Test: `PersistantNodeStatusResourceIT`.

### Q70 — A projection that ran longer than its query's `ttl` failed: the expired query cleared its scroll · **fixed**
- **Found by** the 10,000,500-row AWS smoke run (2026-12-22, OpenSearch 3.9, engine heap 2g): the background projection
  (`"async": true`) of `MATCH (h:Horse) RETURN *` went `failed` after 4,230,000 rows (423 pages of 10,000, 0 bulk errors)
  at 310.6 s after it started (`startedAt` to `finishedAt` in the run's progress record), with an error text starting `OpenSearch exception [type=se` (the smoke kept 300 characters). The same
  projection of 100,000 rows passed. An earlier blocking projection of 10,000,000 rows answered a bare HTTP 500.
- **Cause** (from the code; the run's full error was not recorded, so the exception type is unverified): the in-memory
  store removes a query that has not been used for longer than its `ttl` (`CreateQueryRequest.ttl`, default 300,000 ms;
  checked every 30 s, so removal comes 300 to 330 s after the last use). Only client calls on the query, its cursors
  or pages count as use; the async drain reads its query object directly, and `GET /query/{id}/projection/progress`
  reads the progress registry, so nothing marked the query used after it was created. Its removal runs
  `OpenScrolls.releaseQuery` (Q54), which clears the scroll the drain is still reading, and the next scroll page fails;
  OpenSearch answers such a page with `search_phase_execution_exception` (all shards failed) over a
  `search_context_missing_exception` (both start with `se`; which of the two the run saw is not known). A consistent
  (PIT) cursor would lose its Point in Time the same way. 310 s falls in the 300 to 330 s window; at 100,000 rows the
  drain ends long before it. The blocking 10,000,000-row 500 is probably the same (the drain runs inside the one request,
  which marks the query used only when it starts); not verified, an HTTP or balancer timeout could also explain it.
- **Ruled out by the code:** the scroll's own keep-alive (`opensearch.scroll_time`, 600,000 ms in the image) is sent
  with every scroll page, and 0.73 s per page is far below it; one drain holds one scroll, far below
  `search.max_open_scroll_context`; the engine's `timeoutMs` (3,400 s in that run) is longer than 310 s.
- **Fix:** `Cursor.isBusy()` (a default method, `false`) is `true` on the projection cursor from the moment its drain
  is queued until it ends (the `LoggingCursor` the engine stores, and `InnerQueryCursor`, pass it through); the in-memory store counts a query with a busy cursor as used at each expiry check, so its
  `ttl` counts from when the drain ends. The progress `error` now holds the error and each cause and suppressed error
  under it (`ProjectionProgressRegistry.describe`), and a failed background drain logs its whole stack. The smoke keeps
  up to 2,000 characters of a failed background projection's `error` (masked) in `write_error`; other errors keep 300.
- **What the next large run must show:** the 10,000,500-row projection `done` with every row saved. If it still fails,
  `write_error` now carries the cause under the top error: that names it.
- **Tests:** `InMemoryResourceStoreTest` (a busy cursor keeps its query through ten minutes of checks, then a full ttl,
  also behind the `LoggingCursor` wrapper; an idle one expires), `InnerQueryCursorTest` (passes it through), `IndexProjectionCursorBusyTest` (busy through a slow page and idle after, async and blocking;
  a failed drain keeps its causes; a refused drain is not left busy), `ProjectionProgressRegistryTest` (the causes kept
  once each), `test_aws_smoke.py` (a 3,000-character projection error kept to 2,000 characters, request UUIDs and
  host names masked).

### Q69 — A search with no limit ended in silence at the engine's scan cap (`opensearch.default_search_size`) · **fixed**
- **Found by** the 10,000,500-row AWS smoke run (2026-12-22): a count over more than 10,000,000 rows answered exactly
  10,000,000. The cause below is confirmed from the code, not from the run.
- **Cause:** a step with no limit of its own (a scan or a hop without a `LIMIT` pushed into it) searches with
  `opensearch.default_search_size` as its limit (`SizeSearchAppender`; engine default and the quickstart config 10,000,000).
  `SearchHitScrollIterable` stopped reading at that count and ended the search like a complete one: no error and no
  `truncated` flag. A count made by reading rows (the count cursor, a paged count, a projection) counted the cap. The count
  the planner pushes into one search (`DiscreteElementReduceController`, the hit total with `track_total_hits`) was not
  affected.
- **Fix:** a search whose limit is the cap (`SearchBuilder.isCapped`) keeps reading until it sees a hit past the cap or
  ends; at exactly the cap with nothing left the answer is complete and not flagged (one more page is read to know). A hit
  past the cap follows the cursor's `onBreach`, like a traversal budget: `fail` (the default, also when the cursor has no
  budget) refuses the call with HTTP 422 `scan limit reached: more than opensearch.default_search_size=N rows read under
  '<hop>'` (`budget: scanLimit`), and `truncate` returns the first N rows with `truncated: {"budget": "scanLimit", ...}`.
  A cursor that asks for `truncate` with no other limit now runs under a budget scope, so it gets the flag. A limit the
  query asked for still ends the search in silence: that is the answer's size.
- **Not changed:** a `LIMIT` larger than `opensearch.max_search_size` was still lowered to it in silence (fixed as Q73); a
  projection with `"async": true` read on a thread without the cursor's budget, so a scan past the cap there was always
  refused and recorded as a failed projection (fixed as Q72).
- **Tests:** `SearchHitScrollIterableTest` (below the cap, exactly at the cap on a page boundary and on the first page,
  past it on a scroll and on a point in time, hits already returned are not past it, a refusal clears the scroll first, an asked limit unchanged),
  `DiscreteScanCapTest` (embedded OpenSearch, cap 1,000: 500 rows, exactly 1,000 rows, 1,500 rows with no budget, `fail`
  and `truncate`; the three over-cap cases fail without the fix), `StandardPageDriverBudgetTest` (truncate alone gets a
  scope).

### Q68 — An unanchored paged scan of one type counted its nodes across the whole cursor, so it capped a bulk read at `maxNodes` · **fixed**
- **Found by** the 10,000,500-row AWS smoke run (2026-12-22): two checks, the paged count of the bulk Horse rows and the projection of about
  10,000,000 rows, failed with HTTP 422. The image ships `fuse.traversal.budget.maxNodes = 5000000`; `StandardPageDriver` made one
  `BudgetScope` per cursor, so the nodes of every page added up, and a paged scan of 10,000,500 rows breached at about 5,000,001.
- **Fix (owner decision):** a plain scan (one typed node, no relationship) counts `maxNodes` per page: `BudgetScope` starts its node
  count again with each page call, and a blocking projection, which reads every page in one call, with each page it reads. A page of
  more nodes than `maxNodes` is still refused, and once refused the cursor stays refused (the node that passed the limit was
  read, so reading on would skip a row).
- **Unchanged:** any pattern with a relationship, a node without a type and a `UNION` add up over the cursor; so does a graph-type
  cursor, whose page is the whole graph so far (not `graphHierarchy` since Q106). A count cursor that has to read rows does so in one page call, so `maxNodes`
  still caps it. `timeoutMs` is per page call as before, so a long blocking projection still needs it raised.
- **Not re-run on AWS.** The smoke still raises `maxNodes` (twice the bulk rows, at least the image's) and `timeoutMs` for a bulk
  load and records the caps in `results.json` (`engine_budget`).
- **Tests:** `BudgetScopeTest`, `StandardPageDriverBudgetTest`, `IndexProjectionCursorBusyTest`.

### Q67 — A `maxFrontier` breach with `onBreach: fail` answered 201 with rows missing · **fixed** (F2.2 PR 6a)
- **Found by** the F2.2 PR 6 e2e (2026-12-22, local engine, embedded OpenSearch, tutorial data): `MATCH (a:Person)-[:Know*1..3]-(b:Person)
  WHERE a.name = 'Braden Heaney' RETURN *` with `budget: {maxFrontier: 50}` answered HTTP 201 with 127 of the 1558 rows, no
  error and no `truncated` flag. Not specific to F2.2: `MATCH (a:Person)-[:Know]-(b:Person) RETURN *` with the same budget
  answered 201 with 0 of 950 rows. `maxNodes` and `maxPaths` were refused (422) as documented.
- **Cause:** the engine wraps every search controller in a logging wrapper (`LoggingSearchVertexController`,
  `LoggingSearchController`, fuse-dv-unipop) that answers any exception with an empty iterator. The frontier is checked
  in `BudgetedSearch.edges` before the search is sent, inside that wrapper, so the `BudgetExceededException` was logged
  ("failed search") and the hop returned nothing. `maxNodes`, `maxEdgesPerNode` and `maxPaths` are counted later, as
  the results are read, outside the wrapper, so they reached the caller. By the same code path a `timeoutMs` breach found at
  the start of a hop was swallowed too (read from the code, not measured). The F26 tests ran the budgeted controllers without the logging wrapper.
- **Fix:** both wrappers pass a budget refusal on (`BudgetedSearch.emptyUnlessRefused`); any other failure keeps its old
  answer (an empty hop). Checked on the local engine: the two queries above now answer 422 naming `maxFrontier=50` and
  the hop.
- **Tests:** `LoggingSearchBudgetRefusalTest` (three of its four tests failed before the fix; the fourth pins the old
  answer to other failures); the Docker e2e `variable_length_check` runs each budget with `fail` and `truncate` on every
  cursor that runs a variable-length query.

### Q66 — The graph cursor failed (HTTP 500) on a variable-length query with two or more levels · **fixed** (F2.2 PR 6a)
- **Found by** the F2.2 PR 6 e2e (2026-12-22, local engine): `MATCH (a:Person)-[:Know*1..2]->(b:Person) WHERE a.name =
  'Braden Heaney' RETURN *` with `cursorType=graph` answered HTTP 500 `Cursor Error: No value present`.
- **Cause:** `GraphTraversalCursor` looks up each entity tag in the query for its calculated fields
  (`CalculatedFieldsUtil.findCalculaedFields`, `getByTag(...).get()`). A level's node is tagged `<relTag>_n<i>` by the
  paths cursor (F2.2 PR 4); that tag is not in the query, so the lookup threw. One-level rows have no such node.
- **Fix:** a tag that is not in the query has no calculated fields (an empty list). Checked on the local engine: the
  graph cursor answers the walks' 71 nodes and 95 relationships for that query.
- **Tests:** `GraphTraversalCursorTest#testGraphKeepsAVariableLengthLevelNodeWhoseTagIsNotInTheQuery` (failed before
  the fix); the e2e `variable_length_check` graph cases (undirected `*1..3` and the mid-chain query, against the oracle).

### Q65 — A composable index template matching an engine index silently hides the engine's mappings and settings · **fixed** (0.20)
- **Found by** the standing-domain smoke (2026-12-22): engine reads came back empty. The smoke's `domain-template` step had put a
  composable `_index_template` (`yangdb-standing-no-replicas`) whose patterns included the tutorial indices.
- **Cause:** the engine creates an index bare and relies on a legacy `_template` for its mappings and settings
  (`DataLoaderUtils`, `ElasticIndexProviderMappingFactory`). OpenSearch ignores legacy templates when a composable template matches,
  without an error: `type` became `text`, `horse` got 5 shards instead of 1.
- **Fixed on the smoke side:** the step now deletes that template instead of putting it (`smoke.sh domain-template`).
- **Fixed in the engine:** `ElasticIndexProviderMappingFactory.createIndices` reads the cluster's legacy templates and puts
  the settings and mapping of those that match into the create request itself; what a request states wins over a composable
  template; where the two can't merge (an object or nested field against a leaf) the creation fails with an error. Chosen over
  the engine's own composable template (its priority would have to beat one we don't know, and it would replace the user's
  template entirely) and over a warning (the reads would still come back empty). A user's legacy template of a higher order
  still overrides the engine's settings.
- **Not covered:** an index OpenSearch creates by itself on a first write (one the ontology's index provider does not list),
  an index created before the fix, aliases set by a user's own legacy template, and `DataLoaderUtils.init` (only tests call it).
- Tests: `OpensearchIndexProviderMappingFactoryIT` (`testComposableTemplateDoesNotHideTheEngineMappingsAndSettings`, the same over
  REST, `testComposableTemplateThatCannotMergeFailsTheIndexCreation`, and `testLegacyTemplateOfAHigherOrderStillOverridesTheEngineSettings`).

### Q64 — The engine planned a variable-length relationship as one hop · **fixed** (F2.2 PR 4)
- **Found by** the PR 4 Docker e2e (2026-12-22): `MATCH (a:Person)-[:Know*1..2]->(b:Person) WHERE a.name = 'Braden
  Heaney' RETURN *` returned 8 rows (the one-hop answer); the stored Know edges give 95 paths (8 of one relationship,
  87 of two). `*2..2` also returned the 8 one-hop rows. The stored ASG kept the mark, but the stored plan had a
  `RelationOp`, not a `RelationRangeOp`.
- **Cause:** the engine plans through `UnionPlanSearcher`, which splits the query at `some` quantifiers
  (`AsgUnionSplitQueryTransformer`) and rebuilds each split as a new `AsgQuery` without the mark. The planner read no
  mark and planned one hop. The planner tests called `BottomUpPlanSearcher` directly, and the GTA test built its plan
  by hand, so none of them went through the split.
- **Fix:** each split keeps the query's mark (the mark names the relationship by eNum, which the split keeps).
  Checked on a local engine (embedded OpenSearch, tutorial data loaded by `load_tutorial.py`): 95 rows, 8 + 87 by
  length; `*2..2` 87; the count cursor `Know: 95`; the e2e `shortestPath()` and variable-length checks all pass.
- **Tests:** `AsgUnionSplitQueryTransformerTests#testEachSplitKeepsTheVariableLengthMark`,
  `VariableLengthPlannerTest#testUnionPlanSearcherKeepsTheMarkOfEachSplit` (both failed before the fix).
- **Also found (PR 4), settled in PR 6a:** the split dropped the query's projected fields too. Nothing that plans or runs
  a split reads them: the cursors (the csv cursor's columns) and the GTA read the stored query, not the split. The only
  reader of a split's projected fields is the plan description (`AsgQueryDescriptor`), which printed it without its
  projection. Each split now keeps them (`AsgUnionSplitQueryTransformerTests#testEachSplitKeepsTheProjectedFields`,
  failed before). The split also drops `scoreOrder` and the `shortestPath()` mark; both are read from the stored query
  only (`StandardCursorDriver`, `QueryDriverBase`), so they are left as they are.

### Q63 — Two traversers on one element with different paths were merged into one row · **fixed** (F2.2 PR 4)
- **Found by** F2.2 PR 4 (2026-12-22): `(a {name})-[:Know*1..3]-(b)` lost every path whose first relationship was
  the second one to reach a node at a level, and returned the first one's path twice instead. The engine's traverser
  (`ThinPathTraverser`, fuse-dv-unipop) left the path out of `equals` and `hashCode` (the comparison was commented
  out, and `ThinPath` had no `equals`), so TinkerPop merged traversers that reach one element by different paths into
  one with bulk 2 wherever they meet in a set: the loop-back starts of a `repeat()` and, by the same rule, the starts of
  a branch (`OPTIONAL MATCH`, `UNION`). Counts were right (bulk), rows were not.
- **Fix:** `ThinPath` compares its elements and labels; `ThinPathTraverser` adds the path to `equals` and `hashCode`.
  Traversers with equal paths still merge.
- **Not checked:** whether an `OPTIONAL MATCH` or `UNION` query lost rows this way before the fix (no measured case).
- **Tests:** `ThinPathTraverserTest`; `VariableLengthTraversalTest` (rows against an enumerator; failed before the fix).

### Q62 — A CSV row that fails translation is dropped from the answer without a trace · **fixed** (0.20)
- **Found by** streaming the CSV load (#493, 2026-12-22): the `Transformation` part of the load response is always
  empty, so a row that fails translation is left out of the stored ids and nothing says which row or why.
- **Fix:** the row goes to the `failures` of the `Transformation` part as `row N was not loaded: <reason>` (N counts the
  data rows, as the `CSV parse error` entry does), once per row, also for a relationship row (two documents).
- **Not covered, as before:** a value the translation throws on (a partition date that can't be read) still ends the load: 400
  when nothing was sent yet, else a `load stopped` failure under `upload`, both without the row number. A property value of the
  wrong type (`weight` = `abc`) is left out of the stored document without a report; the row itself loads.
- Tests: `CsvLoadStreamingTest` (`testRelationRowThatFailsTranslationIsReportedOnceWithItsNumber`,
  `testEntityRowsThatFailTranslationAreReportedWithTheirNumbers`).

### Q61 — A large result filled the engine heap however small its pages · **fixed**
- **Found by** the AWS smoke test at scale large (2026-12-19; 2,000,000 Horse rows, engine `--heapSize 2g`): the
  normal run of `MATCH (h:Horse) WHERE h.distance < 1000 RETURN *` through a `paths` cursor in pages of 10,000 failed
  with 500, and every later request answered `Java heap space` or timed out until the engine was restarted. OpenSearch
  had no rejections. The same run at 100,000 and 500,500 rows passed.
- **Cause:** the engine read each search's hits through a javaslang `Stream` (`Stream.ofAll(hits).flatMap(convert)`).
  javaslang 2.0.4's `Stream.flatMap` returns a stream over an iterator that keeps the head of its source
  (`Stream$3.this$0`), and a `Stream` keeps every element it has produced, so every hit read stayed reachable until the
  search's last hit: about 0.6–0.9 KB per row. Paging didn't help, the search stays open across pages. The same
  pattern held every bulk of input in each hop (`UniBulkStep`, `UniGraphVertexStep`) and in `JoinStep`. Measured with
  an embedded OpenSearch: a 300,000-row scan grew the live heap from 363 to 583 MB (flat at 315 MB when the scroll
  was read directly).
- **Fix:** those 8 places read through a javaslang `Iterator` (`Iterator.ofAll(hits.iterator()).flatMap(...)`),
  which keeps nothing it has returned: the same scan stays at 320 MB from the first to the last row.
  `DiscreteElementVertexController`, `DiscreteVertexController`, `DiscreteVertexFilterController`,
  `PromiseElementVertexController`, `PromiseVertexFilterController`, `JoinStep`, `UniBulkStep`, `UniGraphVertexStep`.
  A cursor still keeps the matches it returned to drop repeats (at most 1,000,000, about 80 MB,
  `fuse.cursor.distinctMatches.max`) until its query is deleted or expires.
- **Tests:** `DiscreteLargeScanMemoryTest` (150,000 vertices in an embedded OpenSearch; the live heap may grow less than
  25 MB while 120,000 rows are read: before the fix it grew 94 MB) and `UniBulkStepMemoryTest` (a bulk step half read
  must hold none of the first 1,000 rows: before the fix it held all 1,000).
- **Verified on AWS** (2026-12-19, `main` at the #464 merge, 2,000,000 Horse rows, engine heap 2g):
  62 checks passed, 0 failed. The 2M projection saved 2,000,500 rows and read back in 2,001 pages; concurrency with the
  rows loaded was 50 of 50 right at 12.7 q/s (before: 5 of 50 at 0.1 q/s). Not part of this fix: counting Horse in pages
  of 10,000 takes about 125 s.

### Q60 — A query whose ASG holds an `Agg` element can't be read back from `fuse_system` · **fixed**
- **Found by** F35.3b PR A (2026-12-17), writing `PlanCodecTest`: `Agg` has no default constructor, so Jackson can't
  read an ASG that holds one (`InvalidDefinitionException: Cannot construct instance of ... Agg`). After a restart, or
  on another engine task, such a query is skipped in the query list and `GET /fuse/query/{id}` on it fails. Not
  reproduced through the REST API; which queries produce an `Agg` node was not checked.
- **Reach (checked in the code):** no translator (Cypher, SPARQL, GraphQL) makes an `Agg`: `count(...)` becomes a function
  property on the relation or the entity. A v1 JSON query with an `Agg` could not be parsed for the same reason, so only a
  query built in Java could be saved with one. Every other element type registered on `EBase` read back already.
- **Fix:** default constructors on `Agg` and its base classes, and an `Agg` copied by a rewrite stays an `Agg`. That also
  makes a posted v1 query with an `Agg` parse, and no planner step reads an `Agg`: tried on the planner, its condition was
  dropped in silence or the planning failed with a null pointer. So `AsgStepsValidatorStrategy` refuses such a query and
  points to the `FunctionRelProp` count constraint. (The V1 schema lists `Agg` as "accepted, not specified", as it did
  while it could not be parsed; that text is unchanged.) Owner decision 2026-12-26: `Agg` stays listed.
- **Second part: no plan was read back, with an aggregation or without** (found 2026-12-26 on a live engine, Dragons data):
  after a restart a new cursor answered 409 for 11 of 11 saved Cypher queries (each count filter operator, `AND`, `OR`,
  `distinct`, and one without an aggregation) and a V1 query's plan was not saved either. The log said "plan not saved
  ... node 1 is outside the ASG and has children". The engine plans through `UnionPlanSearcher`, which plans a *copy* of
  the ASG, and `PlanCodec` (0.18.0, #433) looked for the very node of the ASG. Its tests ran the inner planner, which plans the
  ASG itself, so they passed. The Q46 fix of 0.18.0 therefore did not work on a running engine in 0.18.0 to 0.20.0.
- **Fix of the second part:** `PlanCodec` writes a node by its number when it shares its *element* with the ASG (a copy
  does), and any other node as its element, without children (no step after planning reads them). The saved format is
  still version 2. A query saved before this fix has no plan and keeps answering 409.
- **Now reachable:** two engine tasks that each make a cursor on the same read-back query. Each task counts cursor ids by
  itself, so both can give the same id and overwrite each other's cursor document. The 409 hid this. **Fixed** in
  F35.3b PR B (0.21.0), where it was reproduced first: two engines that made 16 cursors on one saved query gave 8 ids.
  Such an id now has a random part. Tests: `PageDriverBaseHandoverTest`, `docker/e2e/cursor_handover.py`.
- **Aggregations a plan can hold:** count filters (`count(k) > n`) and `distinct(f)`. `sum`, `avg`, `min`, `max` and a
  returned `count(...)` are not planned (Cypher refuses them; the projection's aggregate route computes them), so there
  is no plan of theirs to read back.
- **Tests of the second part:** `PlanCodecPlannerTest` (the engine's searcher; failed before), `PlanCodecTest`,
  `PlanCodecTranslationTest` (each count operator, `distinct`), and in CI `docker/e2e/plan_restart.py` (the 11 queries,
  same rows after a restart; 0 of 11 before, 11 of 11 after).
- **Tests:** `EBaseReadBackTest` (every registered element type, and an ASG with an `Agg` field by field; both failed before),
  `PlanCodecTest` (its group-by operators now wrap an `Agg`), `AsgStepsValidatorStrategyTest`.

### Q57 — `GET /query/{id}/cursor/{cursorId}/page` (list pages) answers 404 for an unknown cursor, but the OpenAPI spec documents no 404 · **fixed** (PR #518)
- **Found by** the Q56 fix (2026-12-17), which added the 404 to the page-create route and its spec entry and saw that the
  list route already answered 404 for an unknown cursor without the spec saying so.
- **Effect:** a client generated from the spec treats the 404 as an undocumented status. The answer itself is right.
- **Fixed:** 404 added to that route's responses in the spec, `OpenApiStatusesTest.testPageListDocuments404ForAnUnknownCursor`
  pins it, Python client regenerated; a spec-only change, no engine answer changes. The other page routes already documented 404.

### Q59 — Under a burst of concurrent new connections, one is sometimes closed with no answer · **open** (cause not found)
- **Found by** the CI two-engine smoke rehearsal (2026-12-17), which failed on several PRs with "99 of 100 right"
  (runs [run id removed] attempt 1, [run id removed], [run id removed], [run id removed]). Once the row said what the wrong answer was
  (PR `fix/smoke-rehearsal-99-of-100`), run [run id removed] attempt 2 showed it: `RemoteDisconnected: Remote end closed
  connection without response`, on one of 10 concurrent `POST /fuse/query`.
- **Evidence:** the request never reached the engine. In run [run id removed] the engine log (synchronous logback, no async
  appender) has 99 `success run` lines for the 100 direct one-hop queries, and nothing at WARN or ERROR; in run
  [run id removed] it has 9 `createAndFetch` lines for the 10 concurrent creates. No answer was ever wrong rows: every
  engine-handled request answered right. Not seen in the one-engine rehearsal step, only in the two-engine step (two
  engines, nginx and three published ports on one runner); about one run in three.
- **Cause not found.** The connection is closed either by Docker's loopback port proxy (`localhost:8888` goes
  through `docker-proxy`) or by the engine's HTTP server before routing (Jooby 1.6.9, built on Netty 4.1.43, runs on
  the newer Netty that the OpenSearch client needs). Not reproduced locally (Docker was down). Not checked on AWS.
- **Workaround in the smoke checks:** a request that got no HTTP answer at all (connection refused, reset, or closed
  before a status line) is asked once more, and the row says so ("1 asked again after the connection closed with no
  answer (Q59)"; `results.json` `asked_again`). A second failure counts as not right. An HTTP status, an engine error,
  a timeout and a wrong row count are never asked again.
- **Next:** if an AWS run shows `asked_again` above 0 (no Docker port proxy there), look at the engine's server.

### Q58 — `fuse_query_latency_seconds` does not count `GET /fuse/query/cypher/run` · **fixed** (for 0.18.0)
- **Found by** the CI rehearsal of the smoke test's two-engine flow (PR #423, 2026-12-17): after 100 one-hop Cypher runs
  through the balancer, neither engine's `GET /fuse/metrics` had `fuse_query_latency_seconds_count` at all.
- **Cause** (code reading, not confirmed by a test): the F15 timer (`MetricsAppRegistrar`) records only requests whose
  route pattern has `/:lang`. `FuseApp` registers the generic `/query/:lang` routes last, and
  `QueryControllerRegistrar` has its own fixed `/fuse/query/cypher/run` (GET and POST), which serves the request, so
  the timer never sees it. `MetricsAppRegistrarTest.testScrapeAfterQueryShowsTheLanguageTimer` passes because its
  app has only the `:lang` route.
- **Fix:** `MetricsAppRegistrar.language` also matches the fixed `/query/cypher` and `/query/sparql` routes (and their
  `/run`), so they are timed under `language="cypher"` / `"sparql"`. `MetricsAppRegistrarTest` now has the fixed routes
  registered before the `:lang` ones, like the real app. Since the 0.19.0 engine load report the fixed `/query/v1` and
  `/query/v1/run` are timed too (`language="v1"`); still not timed: the generic `POST /fuse/query` (its language is in
  the body). The Effect below was the behaviour before the fix.
- **Effect:** the per-language query timer misses Cypher runs (likely other fixed query routes too, not checked), so
  `/fuse/metrics` cannot show a node's query count or latency. The smoke test's per-task share row says so and uses
  the balancer's `X-Upstream-Addr` header instead. Folded into the 0.19.0 engine load report (ROADMAP).

### Q56 — A new page of an unknown or expired query answered 500; its next page answers 404 · **fixed** (for 0.18.0)
- **Found by** the AWS smoke run at scale `large` (2026-12-17): after the restart, the cursor of a query made more than 5
  minutes before (a `_volatile` query, default ttl 5 minutes) answered 404 on `nextPageData` and 500 on
  `POST /query/{id}/cursor/{cursorId}/page`. The run kept no answer body; the cause is read from the code.
- **Root cause** (code reading): `PersistentResourceStore.getQueryResource` does not serve an expired `_volatile` query
  (by design, `PersistentResourceStoreIT.testExpiredQueryAndItsCursorAreNotServedAfterARestart`). `nextPageData` then
  answers 404 (Q55, F12 P4). The page route has no such case: `PageDriverBase.create` returns nothing for an unknown
  query or cursor, and `StandardPageController.create` answers that with 500
  (`StandardPageControllerInterruptedTest.testPageOfAnUnknownCursorIsStillAnError` pins it).
- **Fix:** `StandardPageController.create` answers 404 with a `FuseError.NotFound` naming the query and cursor
  when `PageDriverBase.create` returns nothing and the page store of that query and cursor is not there either
  (`PageDriver.getInfo`), as `nextPageData` does (Q55, F12 P4); `createAndFetch` passes the 404 through. No page on
  a cursor that is there stays 500, and a thrown failure is unchanged (409 interrupted, 422 budget, else 500). The
  OpenAPI spec documents 404 on `POST /query/{id}/cursor/{cursorId}/page` (`OpenApiStatusesTest`), and the
  generated Python client has its 404 model. Tests: `StandardPageControllerInterruptedTest`
  (`testPageOfAnUnknownCursorIsNotFound`, was `testPageOfAnUnknownCursorIsStillAnError` pinning 500;
  `testPageOfAnExpiredQueryIsNotFound`; `testPageThatFailsOnAKnownCursorIsStillAServerError`), e2e
  `error_status_check` (doc_queries.py, unknown cursor and unknown query), Python client recordings
  `page_create_unknown_cursor` and `page_create_unknown_query`. Client-visible: 500 becomes 404.

### Q55 — `POST /query/v1/run` answered 201 for an error; `nextPageData` answered 200 for every error, a budget refusal included · **fixed** (for 0.17.1)
- **Found by** the Q53 fix (2026-12-15), which flagged both and left them: a 2xx error answer reads as a success to a
  client that checks the status, not the body.
- **Root cause** (pinned by tests before the fix): `StandardQueryController.runV1Query` set 201 whatever the driver
  answered (`successPredicate` always true); the route corrected a refusal to 400/422 (Q53) but any other error, a plain
  `FuseError` such as a failed cursor request, went out as **201**. `fetchNextPage` used the builder's default test (data
  present), and `QueryDriverBase.getNextPageData` always answers a `QueryResourceInfo`, with the error inside it, so every
  error was **200**: an unknown query, a cursor read back after a restart, an engine failure and a traversal budget
  that ran out on a later page (its catch-all made the budget refusal a plain `FuseError`, losing the 422 the first page
  has).
- **Fixed** (2026-12-15), the same statuses as the other routes, the body unchanged: `POST /query/v1/run` answers 201
  only for a page; a refusal 400, a refused budget 422, any other error (or no answer) 500. `nextPageData`: 200 for
  rows; an unknown query 404 (`FuseError.NotFound`, as the cursor routes, Q47), a cursor without its iterator 409
  (`FuseError.Conflict`, as the page route, F35.3a), a later page over budget 422 (`FuseError.Unprocessable`, the same
  text as the first page), another refusal 400, any other error 500.
- **Client-visible change:** a client that read errors from a 201 (`/query/v1/run`) or 200 (`nextPageData`) body now gets
  the 4xx/5xx status with the same body.
- **Tests:** `QueryDriverBaseNextPageErrorTest` (before: a plain error for the budget, the unknown query and the
  interrupted cursor), `StandardQueryControllerRefusalStatusTest` (before: 201 for a run error, 200 for page errors),
  `BudgetRefusalRoutesTest` over HTTP (`nextPageData` over budget 422, unknown query 404), the Docker e2e `budget_check`
  (422 on `nextPageData`), and the AWS smoke check reports an error status on `nextPageData` as a fail row
  (`test_aws_smoke.py`).

### Q54 — Docker e2e fails now and then on steps that pass on a re-run · **open** (leaks and the bench 400 fixed; 429 and dropped connection: diagnostics added, cause not confirmed)
- **Found by** CI on PRs #379 and #382 and on main (2026-12-13 to 2026-12-15). Three different failures, each gone on a
  re-run of the failed job, none caused by the PR that showed it (#379 was docs only):
  1. **HTTP 429 on `POST /_search/scroll`** in the step "API authentication on (F1a)" (`auth_e2e.py` →
     `doc_queries.expectations` → `scan`). Seen on main runs 49382348923 and 49595243563 and on #382's run 49386312637;
     in all three on the scroll of `idx_fire_*` (the Fire edges), a continuation page, not the opening search.
  2. **`RemoteDisconnected`** in the smoke rehearsal's concurrency check (10 workers, 50 one-hop queries: 49 right, one
     connection dropped). Seen once, run 49374629722 (#382).
  3. **HTTP 400** on `PUT <index>__cmp` in `benchmarks/engine/bench.py --codec-compare`. Not fatal (`continue-on-error`).
- **3, the 400: cause confirmed, fixed.** Not intermittent: it failed on every run (also the green ones, e.g.
  49630421541). The copy kept only `number_of_shards` and `sort` of the source's settings, so the `knn_papers` index
  (from the e2e `knn_check`) was copied without `index.knn`, and OpenSearch 3.10.1 refuses its `knn_vector` mapping:
  `mapper_parsing_exception: Cannot set modelId or method parameters when index.knn setting is false` (reproduced on a
  local 3.10.1 node). The comparison stopped at that index, so the step's table was never written. Fix: the copy keeps
  `knn`, `analysis`, `similarity` and `mapping` too; an index that still can't be copied is named with OpenSearch's
  reason and skipped, and every copy is deleted in a `finally`.
- **Scroll leaks: found and fixed (two in the scripts, two in the engine).**
  - `docker/e2e/doc_queries.py` `scan` and `neighbourhood_check.by_id` never cleared their scrolls: each call left one
    context per shard open for its 2 minute keep-alive (measured on a local node: three scans of a 2-shard index left
    `scroll_current` = 6). Now both read through `docker/e2e/os_scroll.py`, which clears the scroll at the end, on an
    error and when the caller stops early.
  - Engine, `SearchHitScrollIterable`: a scroll page that failed (a 429, a timeout) threw with the scroll still open.
    Now the scroll is cleared, then the error is rethrown.
  - Engine, cursor delete: `CursorResource.clearScrolls()` cleared nothing. Each search registered its scroll in a child
    `MetricRegistry` that metrics-core 3.1.2 never links to the shared one (checked), so the cursor's registry was
    always empty and no clear was sent. A search left before its end (a full page, a budget that stops a hop) kept its
    scroll open until the 60 s keep-alive (`elastic.graph.scroll_time`, default 60000). Now open scrolls are kept per
    cursor in `OpenScrolls` and cleared on the cluster when the cursor is deleted, or when its query is deleted or
    expires.
- **1, the 429: cause not confirmed.** Checked: on OpenSearch 3.10.1 "too many scroll contexts" is a
  `rejected_execution_exception` with status 429, but it is raised when a scroll is opened, and the failing request
  was a continuation, which opens no context; the scans before it leave about one context per index scanned, far below
  the default `search.max_open_scroll_context` of 500 (the compose file does not change it). So exhausted scroll
  contexts are unlikely. Remaining hypotheses, not checked: a circuit breaker (also 429) on the 512 MB OpenSearch heap,
  which the scale-10 load just before reports at about 400 MB used (`LOAD_PROFILE max_heap_mb`); or a full search
  queue. The error body was not printed, so the type was not seen. Now: the scan prints OpenSearch's error type and
  reason and retries a 429 page up to 3 times (2, 4, 8 s), and CI prints one line of OpenSearch state (scroll
  contexts, the limit, heap, breakers tripped, search rejections) before and after F1a and on failure
  (`docker/e2e/os_diagnostics.py`).
- **1, update (2026-12-15):** the first CI run with the diagnostics (a passing one) printed `breakers_tripped=parent:4`
  before F1a, with `scroll_current=0` and `search_rejected=0` throughout. So the parent circuit breaker on the 512 MB
  heap does trip in CI, and it answers 429; that is now the leading cause (one run; which step tripped it is not
  measured, the counts are cumulative). The e2e OpenSearch now starts with a 1 GB heap (`OS_JAVA_OPTS` in the compose
  file, set in `ci.yml`; the quickstart default stays 512 MB). Stays open until runs show `parent:0`.
- **1, update 2 (2026-12-16):** with the 1 GB heap the first main run still printed `breakers_tripped=parent:256` before
  F1a (`scroll_current=0`, still green; the scale 10 load reports `max_heap_mb` 762-782 of 1024). So 1 GB is too little
  for the scale 10 load; the e2e OpenSearch now gets 2 GB, and CI prints `OS_DIAG` right after the load step to show
  whether the trips come from it (the counts are cumulative; not measured per step yet).
- **2, the dropped connection: cause not confirmed, not reproduced.** The engine closed one connection without an
  answer; its log at that moment was not read. Hypothesis: the engine's HTTP server (Jooby 1.x, built on netty 4.1)
  running on the netty 4.2 the build pins. CI now prints the engine log's error lines and tail after the smoke
  rehearsal.
- **2, update (2026-12-16):** it happened again on the docs-only PR #402 (run 49734084921): 1 of 50 one-hop queries from
  10 workers got `RemoteDisconnected`. The diagnostics read: OpenSearch clean (parent breaker 0, no rejected searches,
  no open scrolls, heap 66%), and the engine logged no error at that moment (only the expected budget refusals), so
  the connection closed without an engine exception; the cause is still not confirmed. The log dump had missed the
  window: the rehearsal restarts the engine at its end, so its tail was the startup banner. Now the concurrency check
  prints the time window of its failures (`CONCURRENCY_WINDOW`) and CI prints the engine log of that window
  (`os_diagnostics.py --window-from-log smoke-rehearsal.log`). Seen twice (#382, #402); not counted over all runs.
- **Effect:** a red check that costs a re-run (about 8 minutes each) and teaches people to ignore red.
- **Plan:** on the next 429 or dropped connection, read the `OS_DIAG` lines and the error type the scan prints, then
  decide (more heap for the e2e OpenSearch, smaller scan pages, or an engine fix). Until then re-run the failed job and
  say so in the PR.
- **Tests:** `OpenScrollsTest` (a cursor's clear clears its searches' scrolls on the cluster; a scroll the search
  cleared itself isn't cleared again; cursor `q1.c1` leaves `q1.c10` alone; a query delete clears all its cursors'
  scrolls; one failed clear doesn't stop the others), `SearchHitScrollIterableTest` (a failed scroll page clears the
  scroll and rethrows; a scroll left before its end registers a clear for its cursor), `test_os_scroll.py`,
  `test_os_diagnostics.py`, `test_bench.py` (`CodecCompareTest`).

### Q52 — `knn(...) AND search.match(...)` applied the text condition after the k nearest were chosen · **fixed** (0.17.0)
- **Found by** the S7 live check on the OpenAlex sample (2026-12-12, image built from main; 200 papers, k-NN on `Paper.embedding`).
  `MATCH (p:Paper) WHERE knn(p.embedding, $v, 10) AND search.match(p.abstract, 'segmentation') RETURN p` returned 3 papers;
  OpenSearch's own k-NN search with the same match as its `filter` returns 5 (5 of the 200 papers contain the word). With
  a common word ('graph', 188 papers) the engine returned 9 where OpenSearch returns 10. No error was raised. The hop
  version (`(u:Author)-[:authored]->(p)`) returned the same short set; it starts at the knn node too, so it runs the same
  start search.
- **Cause (confirmed from the generated query):** in the scoring start search the full-text conditions that give a score
  (`match`, `match_phrase`, `query_string`, `fuzzy`) are `must` clauses, next to the knn query. `KnnQueryBuilder.fold`
  folded the bool's `filter` and `must_not` into the knn `filter` only when `knn` was its single `must`, so with a text
  condition nothing was folded (not even the type or a `year` beside it) and the query was
  `{bool: {must: [{bool: {must: [{knn: {embedding: {vector, k}}}, {match: {abstract: ...}}]}}], filter: [type]}}`: the k
  nearest of all documents, then the match. Non-scoring text (`STARTS WITH`, `LIKE`, `CONTAINS`, the negated forms) was
  already in the filter context and folded.
- **Fix:** `fold` takes a bool with exactly one knn `must` (after folding) and no `should`, and moves the other `must`
  clauses into the knn `filter` with the `filter` and `must_not` ones: the query is now
  `{knn: {embedding: {vector, k, filter: {bool: {filter: [{bool: {filter: [{match: ...}]}}, type]}}}}}`, the k nearest
  among the matching documents. Every text operator the planner accepts on the knn node folds; none is refused. The score
  is the knn similarity (the text condition is in the filter context and adds none). Two knn queries, or a `should`
  (an `OR`), are left as they were.
- **Tests:** `KnnQueryTest` (match, several match values, match_phrase, query_string and fuzzy, the non-scoring text
  operators, match with a non-text condition, the fold rules); `KnnStartPlanValidatorTest` (knn and match on a node
  reached by a hop: the plan starts there with both conditions); e2e `openalex_check` compares the engine with
  OpenSearch's knn search with the match as `filter`, on the start and through a hop (CI).

### Q51 — A refused scroll clear failed a query whose rows had all been read · **fixed**
- **Found by** AWS smoke run 8 (OpenSearch 3.9, 2026-12-11): the projection test at 10,000 and 100,000 rows got HTTP 500.
  The engine log shows a 403 on `DELETE /_search/scroll`: the engine's role lacked `indices:data/read/scroll/clear`.
- **Root cause:** `SearchHitScrollIterable.finish()` clears the scroll after the last page and let the exception of that
  call out, so a failed cleanup became the answer's error. Small answers never open a scroll, which is why every earlier run passed.
- **Fix:** the clear is tried, and a failure is logged as a warning (the cluster drops the scroll when its keep-alive
  ends). Tests: `testRefusedScrollClearDoesNotFailTheAnswer` (a full scroll) and
  `testRefusedScrollClearAfterTheLimitStillReturnsTheRows` (stopped by the limit); both failed before.
- **Still open:** the role in `docs/deploy/aws/fgac-role.json` should grant the permission, so scrolls are not left to expire.

### Q50 — The first queries after a start, run at once, could use `PathRetractionStrategy` · **fixed**
- **Found by** reading the code after Q48 (same family: a static cache filled on first use without a lock), 2026-12-10.
- **Root cause:** `FuseStandardStrategyProvider.get()` builds every graph's traversal strategies and adds the global
  ones, cached in a static field on first use. It filled the field in two steps without a lock: first the whole global
  list, then the same list without `PathRetractionStrategy`. A query racing the first one could read the first list and
  run its traversal with `PathRetractionStrategy`, which the engine leaves out on purpose. (Two threads computing the
  list twice was harmless; the harm is the unfiltered list being visible to other threads, and without `volatile` a
  thread was not even sure to see the final list.)
- **Fixed:** the list is built in a local and published once, under a lock, into a `volatile` field (double-checked, as
  `CursorRequestTypes` for Q48), and is unmodifiable.
- **Tests:** `FuseStandardStrategyProviderConcurrencyTest` (300 rounds of 16 threads, each round a first use: 139 of
  4,800 calls got `PathRetractionStrategy` before the fix, 0 after; and every use gets the same global strategies
  without it).

### Q49 — On a remote cluster the bulk-load profile was never applied · **fixed**
- **Found by** the AWS smoke work (2026-12-10): the engine log showed `LoadProfile` warnings
  `load profile not applied to <index>: java.lang.UnsupportedOperationException: indices:admin/settings/update`.
- **Root cause:** as described. A remote cluster (every AWS domain) is reached through `RestBridgeClient`, which forwards
  only the actions in its dispatch table and had no update-settings (nor force-merge) entry. `ClientIndexOps.apply`
  wrote the `.yangdb_load_profile` marker, then failed on the settings; `LoadProfile` logged it and ran the load with
  the index's own refresh interval and replicas. The index was not counted as in the profile, so nothing was restored,
  and the marker document stayed. With `load.profile.forceMerge = true` the force-merge would have failed the same way
  (logged, after the load). The local (embedded node) client was not affected.
- **Fixed:** the bridge forwards update settings to the REST client's `indices().putSettingsAsync` (`PUT
  /<index>/_settings`) and force merge to `forceMergeAsync`, through the same client and request options as every other
  call, so basic auth and SigV4 apply. Markers left by earlier versions are restored at the next start by
  `LoadProfileRecovery` to the values they recorded (a setting changed on that index since then is put back to the
  recorded value).
- **Tests:** `ClientIndexOpsBridgeTest` (a load that fails, through `ClientFactory.remote` with basic auth against a stub
  HTTP server: the marker, `PUT _settings` with refresh -1 and replicas 0, then the restore of 30s / 1, the marker
  deleted, refresh and force merge, every call with the credentials; failed before the fix with no `_settings` call; an
  unset refresh interval is restored as `null`), `SigV4ExecHandlerTest.testClientFactoryUpdateSettingsThroughBridgeIsSigned`
  (the body and its SigV4 signature as sent), `RestBridgeClientTest` (update settings and force merge are forwarded;
  the supported set). Not yet seen on AWS.

### Q48 — Concurrent `/run` calls could answer no rows, with a 2xx status and the error hidden inside · **fixed**
- **Found by** the AWS smoke test's concurrency row, rehearsed in the Docker e2e job (PR #353, 2026-12-10): 10 workers
  sending 50 identical `GET /fuse/query/cypher/run` (`MATCH (a:Person)-[m:MemberOf]->(g:Guild) RETURN *`) at once got
  9, then 11, answers with no relationships; run alone the query always answers 83. In the engine log those answers
  took 1 to 12 ms where the right ones took 120 to 210 ms: they failed before reaching OpenSearch.
- **Root cause:** `/run` builds its cursor request with `CursorFactory.request`, and `CursorFactory.resolve` ran a new
  Reflections classpath scan on every call to find the class for the cursor type. Reflections 0.9.11 reads a jar
  through the JVM's shared, cached `JarFile` and closes it at the end of its scan, so a scan that ended closed the jar
  under the scans still running: `IllegalStateException: zip file closed`. Reproduced outside the engine: 10 threads,
  45 of 50 calls failed. `QueryDriverBase.run` caught it and returned it inside a `QueryResourceInfo`, which the service
  sends as 201 like a success, so the client saw an answer with no rows and no error status. The smoke check only
  counted relationship ids, so it counted those answers as 0 rather than as errors.
- **Fixed:** the cursor request classes are scanned once, under a lock (`CursorRequestTypes`; a failed scan is not
  kept); `run` returns such a failure as the `FuseError` itself, so it is an HTTP 500 with the message; the smoke
  check's `engine_run` raises on an answer that holds an error, so the concurrency row names it instead of counting 0.
- **Tests:** `CursorFactoryConcurrencyTest` (16 threads, 4 rounds, the cursor package read from a jar as the engine has
  it: 60 of 64 calls failed with `zip file closed` before the fix, on each of three runs; one scan per JVM; every cursor
  type by name; the fallback), `QueryDriverBaseRunErrorTest` (both `run` methods answer the `FuseError`; failed before
  the fix), `test_aws_smoke.py` (an answer with an error is an error, not 0 rows). Not yet seen in CI: the e2e
  concurrency row with the fix.

### Q45 — The opt-in JMX in `start-fuse-service.sh` has no authentication · **open**
- **Found by** the F1 design note (A7, 2026-12-08). When JMX is switched on in the start script, it listens without a
  password or TLS, so anyone who can reach the port can read and change the JVM. Off by default; the F1 note flags it
  and keeps it out of F1.
- **Plan:** require a password file and TLS, or bind it to localhost only; say so in `docs/deploy/aws.md`.

### Q44 — Queries that should be errors are accepted: an undefined variable and `MATCH () RETURN *` · **fixed** (for 0.16.0, PR #330)
> **Breaking change (0.16.0):** a string value in Cypher must be quoted. `p.gender = FEMALE`, `{gender: FEMALE}` and
> `(g:Guild {name:Bolling})` used to be read as the strings `'FEMALE'` and `'Bolling'`; they are now refused with
> ``Variable `FEMALE` not defined: it is not an element of the MATCH pattern. A string value must be quoted: 'FEMALE'``.
> Write `p.gender = 'FEMALE'`. Every documented query, the Dragons playground and the e2e queries were updated.
- **Found by** the TCK run, the 2 error-expecting scenarios that were accepted: `Comparison1` [17]
  (`WHERE s.name = undefinedVariable AND s.age = 10`) and `Return7` [2] (`MATCH () RETURN *`, where `*` has no
  variable in scope).
- **Cause:** the comparison strategies read the right side with `asCanonicalStringVal`, so a bare name (a Cypher
  variable) became its own text: `s.name = undefinedVariable` filtered on the string "undefinedVariable", returning
  rows for the other condition only. Nothing checked `RETURN *` against the pattern's variables.
- **Fix:** `MatchCypherTranslatorStrategy.checkScope` refuses (`Invalid Cypher query`) any variable used in the WHERE,
  a property map, the RETURN or the ORDER BY (except a RETURN alias) that the MATCH pattern does not bind, naming it
  and saying to quote a string; and `RETURN *` when the pattern has no variable **and** no label or type
  (`MATCH (:Person {...}) RETURN *` still runs). A bound element used as a comparison value (`p.name = d`) is an
  `Unsupported Cypher condition`. Undefined property owners (`q.name`), RETURN and ORDER BY variables were already
  refused; they now get the same `Variable ... not defined` message.
- **Tests:** `CypherUndefinedVariableTranslatorTest` (16; 12 failed before the fix), the four existing tests whose
  refusal message changed, and the e2e expectation for `RETURN zzz` in `docker/e2e/doc_queries.py`.

### Q38 — Cypher ignores a relationship's `*` length and `shortestPath()` / `allShortestPaths()` · **fixed** (for 0.15.0, PR #307)
- **Found by** the F2.1 design note (2026-12-07). `[*1..3]`, `[*]`, `[*2]`, `shortestPath(...)` and `allShortestPaths(...)`
  all ran silently as **one hop**, with no error (the Q34 class).
- **Fix:** every `*` form and `allShortestPaths` is now refused with an explicit message. The one supported form,
  `shortestPath((a)-[:T*..n]-(b))`, runs a ladder of fixed-length queries (default 4 hops, `query.shortestPath.maxHops`
  up to 6). A count cursor with `shortestPath` is refused with the reason. e2e `shortest_path_check` covers it.
  Design: [F2_PATHS.md](F2_PATHS.md).
- **F2.2 (in progress, 0.19.0):** `[:T*n..m]` runs since PR 4 (one type, `m` up to `query.variableLength.maxHops`,
  default 5, and a node with a label and a filter): a bounded `repeat()` of the one hop, every relationship used once,
  one row per path. Intermediate elements show as `<relTag>_r<i>` / `<relTag>_n<i>`. Open bounds, `*0..`, untyped or
  union types, unanchored patterns, `RETURN r`, path functions and the cursors not built on the paths cursor
  (projection, graphHierarchy, subgraph, neighbourhood, ...) are refused with their own messages. The F2.1 message above is gone.
  Plan: [F2_2_IMPLEMENTATION_PLAN.md](F2_2_IMPLEMENTATION_PLAN.md).

### Q37 — An undirected relationship between two nodes of one type could bind both ends to the same node · **fixed** (for 0.14.0)
Found by 7.13 (2026-12-04, CI diagnostics) on QG, `match (p1:Person)-[own1:Own]-(d1:Dragon),
(d1:Dragon)-[fire:Fire]-(d2:Dragon), (d2:Dragon)<-[own2:Own]-(p2:Person) where fire.temperature > 600 return *`:
134 of its 412 rows bound `d1` and `d2` to the same dragon while their `fire` joined two different dragons (e.g.
`Fire:2_33_5`, ends 2 and 33, with `d1` = `d2` = 33). The stored data has no Fire from a dragon to itself.
- **Which queries:** a new e2e check (`pattern_consistency_check` in `docker/e2e/doc_queries.py`) checks every row of
  every documented Cypher query against its own pattern: each relationship joins the elements bound to its two ends
  (in the pattern's direction when it is directed), and each element has its variable's type. Four queries broke it,
  all with an undirected relationship between two nodes of the same type: Q2a (950 of 1,900 rows, `Know`), Q2 (240 of
  709), Q5 (278 of 2,854, `Fire`) and QG (134 of 412). Directed patterns, and undirected ones between two types (QE,
  QF, Q6), had none. The comma form plays no part: QG's comma patterns and the one-chain form translate to the same
  query tree.
- **Cause:** in the traversal, not the planner. An undirected step (`bothE`) searches the edge documents of every
  vertex of a bulk; each document is read from one end (its `entityA`), and the edge built from it records its other
  end (`otherVertex`). `UniGraphVertexStep` then gave the edge to every end of it that was in the bulk
  (`edge.vertices(BOTH)`). When both dragons of a Fire were in one bulk, the document read from dragon 2 was also given
  to dragon 33's path, and the next step (`otherV`, which follows `otherVertex`) went from 33 to 33.
- **Fix:** `UniGraphVertexStep` gives an undirected edge that records its other end only to the end it was read from.
  Each relationship still comes once from each end (each end has a document of its own). Unit:
  `DiscreteTraversalTest` (fuse-dv-unipop) and `TraversalIdentityIT` (fuse-dv-core); e2e: the pattern check is strict.
- **Rows:** only the wrong rows go. Q2a 1,900 → 950, Q2 709 → 469, Q5 2,854 → 2,576, QG 412 → 278; the elements and
  relationships each query returns are the same. The "far fewer rows than it matches" of the first report was a
  miscount: the 36,934 counted owners that are not stored Persons (the tutorial has 100 Persons; 96 `Own`
  relationships join a stored Person to a stored Dragon). From the stored data QG has 278 matches; the doc-query check
  now compares QG's row count too. The 206 rows 7.13 dropped from `csv` and `paths` for QG (one `Own` used as both
  `own1` and `own2`) came from this bug as well: `d1` = `d2` let both relationships be the same one.

### Q36 — Smaller result-shape bugs found while designing 7.11 · **open**
- **CSV:** the columns come from a HashMap (order not guaranteed) and from the first row's properties, so later rows
  can be wider or narrower than the header; `CsvTraversalCursor` discards the result of `convertProperties`. 7.11b
  **fixed the header for a return spec**: columns follow `RETURN`, every row has the same width (`RETURN *` CSV is as before).
- ~~**Duplicate matches:**~~ **fixed by 7.13 (for 0.14.0).** The cursors gave different row counts for one query
  (QG: 412 rows on the default cursor, 618 on csv, count and paths). The 206 extra rows were not repeats: they were
  paths that use one `Own` relationship as both `own1` and `own2`, which only the default cursor dropped (Cypher's
  relationship uniqueness, Q24). Every cursor now applies the same rules in one place (`DistinctMatches`). The
  count numbers the check could not explain (1236 `Person` where it expected 1030) came from the check: it counted
  a person bound to both `p1` and `p2` once, while `count` counts each variable; the check is fixed.
- ~~**Graph cursor merges by id only:**~~ **fixed for 0.16.0 (changes answers).** Confirmed: an id used by two types
  (the tutorial data has a Person 0 and a Dragon 0) became one entity in the `graph` and `graphHierarchy` cursors,
  with the first type and both elements' properties and tags; relationships the same. The `graph` cursor now keys an
  element by type and id (`GraphTraversalCursor.key`), so such a query returns two elements where it returned one. An
  entity matched by two tags is still one element with both tags. Tests: `GraphTraversalCursorTest`. The 7.11b e2e
  graph check still skips ids shared by two types. **Correction (2026-12-28):** 0.16.0 did not fix `graphHierarchy`,
  though this entry and the v0.16.0 notes said so: the change went into `GraphHierarchyTraversalCursor`, which no
  cursor type uses. The one in use was fixed in Q105.
- **Graph cursor tag filter:** does not change answers, left as is. It compares a `Set` with a `String`, but the set
  it reads (`entityTags`) is never filled, so the filter passes everything whatever the types; it only limits which
  tags get calculated fields, and every page needs them. Dead code, not a wrong answer.
- **SPARQL projection:** the filter is inverted (`ProjectionPatternTranslatorStrategy`), but that is not what users
  see: the strategy runs before the pattern under it is translated, so it finds no tags and every SPARQL query has
  **no** projected fields (`testSelectHasNoProjectedFieldsBecauseTheProjectionRunsBeforeThePattern`). Not fixed:
  the fix is to run it after the pattern, keep only the selected variables, and map a selected property variable
  (`SELECT ?name` for `?p foaf:firstName ?name`) to the tag that owns it, which the translator does not record yet;
  it changes SPARQL `csv` columns.

### Q33 — Cypher dropped `NOT` and unrecognised `WHERE` conditions without an error · **fixed** (F34.2a, for 0.13.0)
Found while designing F34.2 (2026-12-01, a translator spike). A condition in `WHERE` that no expression strategy
handled was removed from the query, which then returned rows it should have filtered out:
- **Every `NOT`:** `NOT p.name = 'abc'`, `NOT p.age > 3`, `NOT p.name CONTAINS 'abc'` and
  `NOT d.name STARTS WITH 'a'` all translated to the query without the condition. `CypherUtils.reWrite` kept the
  `Not`, and the DNF rewrite pushed it down to single conditions, but no strategy accepted a negated condition.
  (`<>` worked: it is its own expression type, `NotEquals`.)
- **Any function call**, for example `WHERE text.match(p.name, 'abc')` or a misspelt function name; also a literal on
  the left (`'abc' = p.name`) and a variable that isn't in the pattern.

**Fix:** `NotExpression` marks the single condition under a `NOT` as negated, and its operator's strategy uses the
negation: `=`→`ne`, `<>`→`eq`, `>`→`le`, `>=`→`lt`, `<`→`ge`, `<=`→`gt`, `IN`→`not in set`, `CONTAINS`→`not contains`,
`STARTS WITH`→`not starts with`, `ENDS WITH`→`not ends with`. `NOT` of `=~` (there is no `not like`), of a label and of a
count filter is refused, and so is a condition no strategy handles: the query fails with "Unsupported Cypher
condition" and a message that names the condition. `ContainsExpression` was registered twice; now once. Tests:
`CypherNotTranslatorTest` (12), and e2e `text_filter_check` runs seven Cypher `NOT` cases against OpenSearch's own
answer, on one node and on the target of a hop, and three refused conditions.

**Still open:** the refusal answers HTTP 500, like the other Cypher translation errors (Q5, Q9); a client error
would be 400. (Fixed by Q39 for the translator's refusals, for 0.16.0.)

### Q32 — A filter on a hop's target, moved onto the relationship, matched nothing · **fixed** (for 0.13.0)
Found while fixing Q27–Q30 (2026-12-01). The Dragons index provider declares redundant fields on `Own` (the person's
`firstName` and `name`, the dragon's `name`), so `RedundantFilterPlanExtensionStrategy` may move a filter on a hop's
target onto the relationship documents. When the planner went Person → Dragon, that filter matched nothing:
`MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE d.name CONTAINS 'rax' RETURN *` returned no rows (18 people and 15 of their
dragons match), and `ENDS WITH 'raxes'` the same. Two causes, both needed for a fix:
- **The fields were never stored.** `CSVTransformer` filled a redundant field only from a CSV column named
  `entityB.name`; the tutorial CSVs carry ids only, so none of the 1,158 `own` ends whose entity exists had its name.
  **Fix:** a missing redundant field is read from the side entity's stored document, with one real-time multi-get per
  1000 ids per file (entities loaded just before are seen without a refresh). The e2e suite checks that every existing
  end carries its entity's name (`redundant_fields_check`). Entities must be loaded before their relationships.
- **The filter used the entity's field name.** A filter the schema had pointed at a field variant (`name.keyword`, for
  `=` and the string operators) moved onto the relationship under that same name, which the relationship index doesn't
  have, so OpenSearch rewrote it to `match_none`. **Fix:** `redundantSchematicName` maps it to the copy's variant
  (`entityB.name.keyword`). Test: `RedundantFilterPlanExtensionStrategyTest`.

Whether a query was hit depended on the plan: from the Dragon end the same filter is an entity filter and worked (on
0.12.0, `d.name = '<an owned dragon>'` across the hop returned the right row that way). Data loaded with 0.12.0 or
earlier keeps empty fields until it is reloaded.

Knock-on fix in the mapping assistant: the `in` copy of a relationship holds the sides swapped, redundant fields
included, so once they are filled the index's mapping lists the person's `firstName` under `entityB` too.
`NativeLayoutRule` took the sides from the mapping and suggested `firstName` on the dragon's side, which the engine
rejects (`Entity Dragon not containing firstName property`). It now keeps a side field only when the `out` documents
have it (`MappingAssistantTest.dragonsLayout`).

### Q31 — Cypher had no full-text predicates · **fixed** (F34.2, for 0.13.0)
Cypher queries could use string operators (`CONTAINS`, `STARTS WITH`, `ENDS WITH`, `=~`) but nothing that runs
OpenSearch's full-text search: word matching on analysed text, phrases, query-string syntax, fuzzy matching. Only V1
had them (`match`, `match_phrase`, `query_string`, `fuzzy eq`).

**Fix:** `search.match`, `search.match_phrase`, `search.query_string` and `search.fuzzy` (`SearchFunctionExpression`),
each a filter with the V1 operator of the same name, at any position in a pattern, and under `NOT` the negated one;
V1 gained `not match_phrase` and `not query_string` for that. Tests: `CypherSearchTranslatorTest`, and twelve Cypher
cases in e2e `text_filter_check`, each against the same OpenSearch query. Results still carry no relevance score
(F34.4 with F17).

### Q26 — A Gremlin-level count of a hop ignores the vertices it starts from · open (low; not reached by the engine's queries)
Found while writing the Q25 tests (2026-12-01): in `fuse-dv-unipop`, `g.V(<one span>).outE("HasService").count()`
counts every `HasService` edge (12), not the span's (1). `DiscreteElementReduceController.buildEdgeQuery` searches
from a placeholder vertex of the right type, not from the traversal's vertices. Cypher counts (`cursorType=count`)
don't go through it and return the right numbers in the e2e suite.

### Q25 — A Field relationship from several source types was followed through its first pair only · **fixed** (for 0.13.0)
Found while building the mapping assistant's page (F32.4, 2026-11-30). A `Field` relationship whose ontology type
has pairs from several source types (`HasService`: Log → Service, ServiceMap → Service, Span → Service), stored in
all their indices, answered from the source end (`MATCH (s:Span {spanId: …})-[:HasService]->(x)`), but from the
target end only through the first pair: `MATCH (a:Span)-[r:HasService]->(b:Service)` returned no rows while the Log
pair returned all of its. The search appenders and the edge converter take one edge schema per (vertex type,
direction, relationship type), `Stream.ofAll(edgeSchemas).get(0)`, so every hit was read as the first pair's: logs
came back as spans.

**Fix:** `DiscreteVertexController` searches once per pair when a hop's relationship type has schemas of several
pairs from the vertices' type, each search through a `PairNarrowedSchemaProvider` that keeps that pair's schemas
only, and chains the results. Each pair's schema reads its source entity's indices only
(`GraphElementSchemaProviderJsonFactory`): the source's id field alone doesn't tell the documents apart when the
other sources carry it too, as logs carry `spanId`. Tests: `MultiSourceFieldSchemaTest`, `MultiSourceFieldRelationTraversalTest` (two event indices, one `HasService`),
and in e2e `mapping_golden_check` registers the assistant's one `HasService` over three indices and compares each
pair's rows with its index's documents.

The mapping assistant, which made one relationship type per source type (`SpanHasService`, `LogHasService`) as a
workaround, makes one type for every source since 0.13.0 (`NamesRule`, `NamesRuleTest`).

### Q24 — Rows that come back to an entity were dropped · **fixed** (for 0.12.0)
Found while recording the OpenTelemetry example page (2026-11-30). On the S2 sample,
`Match (s:Service {id: 'checkoutservice'})<-[o1:Of]-(p:Span)<-[c:ChildOf]-(x:Span)-[o2:Of]->(t:Service) return *`
returned 533 rows instead of 1,067, 466 with `pageSize=1000`, and none with `pageSize` 25 to 500. The missing rows
were exactly those whose `t` is checkoutservice: checkout calling itself. A trace, its spans, their children and back
to the trace lost every row.

The traversal was right. The default `forwardPaths` cursor (`ForwardOnlyPathsTraversalCursor`) dropped every path that
met the same element twice, as a "circle". It did so after taking a page's paths, so a small page could come back
empty. Cypher only forbids using a relationship twice in a pattern. An entity can be matched again: the same node
in two places, or a relationship from an entity to itself.

Fix: a path is dropped only when it uses the same relationship (type and id) twice. Covered by
`ForwardOnlyPathsTraversalCursorTest` and by e2e checks on the OTel sample: rows, a full first page, and the trace
round trip. Patterns that can close a cycle may return more rows than in 0.11 (release notes).

### Q23 — A hop's target filters were applied to the entity the hop came from · **fixed** (for 0.12.0)
Found while building the Flights example page (2026-11-30): "one-stop connections from SYD to ZRH",
`Match (a:Airport {id: 'SYD'})-[r1:Route]->(b:Airport)-[r2:Route]->(c:Airport {id: 'ZRH'}) return *`, returned 93 rows
with `b` = SYD instead of the 16 airports between them. The cause was broader than chains: any hop with `id` filters on
both ends could fail, depending on where the planner started. `(p:Person {id:'69'})-[:Own]->(d:Dragon {id:'1'})`
returned 0 rows instead of 1, and so did `p1 {id:'0'} -Know-> p2 -Know-> p3 {id:'9'}` instead of 2. 0.10 has it too.

`RedundantFilterPlanExtensionStrategy` moves the filters on a hop's target onto the target's fields stored in the
relationship document. It chose the end of the document by comparing the target's type with the relationship's first
side. But a hop always reads the copy whose `entityB` is its target, because the `.in` copy swaps the two side objects,
redundant fields included. So on a backward hop into the first side, and on every hop between two entities of the same
type, the filters landed on `entityA`, the entity the hop came from. `id` is always redundant, so `id` filters hit it
first.

Fix: the end follows the hop's direction:
- R: the second side's fields, as stored;
- L: the first side's fields, under `entityB`;
- RL: only the fields both sides carry.

Fields that can't be renamed safely stay entity filters. Covered by `RedundantFilterPlanExtensionStrategyTest`, by
e2e R11 and R12 (Dragons), and by a one-stop-connection check on Flights.

### Q22 — A label condition folded with other conditions dropped them · **fixed** (F21.0, for 0.12.0)
`ConstraintSearchAppender` replaced a constraint's label condition with the schema's own constraint by removing the
first has-step whose *first* condition was the label. `has(T.label, X).has(T.id, Y)` folds into one has-step, so the
id filter was removed along with the label, and the query matched every element of the type. With the id first, the
label stayed and was translated into a `type` term, which an index without a `type` field (an event index, F21) can't
match. Found by the F21.0 spike (`FlightsEventIndexTraversalTest`). Fix: every `T.label` condition is removed
wherever it sits, and the schema constraints replace it.

### Q21 — 0.11: queries that return few rows take 7–50 ms longer than on 0.10 · **closed: not reproduced** (0.15)
Found by the scale-10 benchmark of 0.11.0 (OpenSearch 3.10.1, Java 21) against 0.10.0 (OpenSearch 2.19.7, Java 11),
2026-11-29: QF 36 → 87 ms, R9 57 → 97 ms, R8 15 → 32 ms, R7 6 → 13 ms (p50; p95 moves the same way), with the same
rows and exactly the same OpenSearch operations. Large queries are within run-to-run variation. So the time is spent
in the engine or its client. Candidates: Java 21 against 11, and the REST client on HttpClient 5. At scale 1, the same
code on Java 21 measured 1,104 ms on 2.19.7 and 1,108 ms on 3.10.1, which points at Java or the image rather than
OpenSearch. Next step: run 0.11.0's code on Java 21 against 0.10.0 on Java 21 (the 6.0 build) at scale 10.
Results: [benchmark.md](../benchmark.md#0110-against-0100).

**Bisect (2026-12-08): no engine, Java or client regression.** The benchmark now records OpenSearch's own query +
fetch time per query (`bench.py`, column "OpenSearch ms"). One GitHub runner, scale 10, a fresh cluster per run,
15 runs per query, the five small queries plus controls, in this order: A = 0.10.0 (Java 11, OpenSearch 2.19.7);
B = 0.10.0's engine on Java 21; C = 0.11.0 on 2.19.7; D = 0.11.0 on 3.10.1 (the release pair's right side);
E = 0.10.0 on 3.10.1; A2 = A again, to show run-to-run noise. Run on amd64 and on arm64 (the release run was on an
Apple M3). p50 ms:

| query | amd64 A / A2 | B | C | D | E | arm64 A / A2 | B | C | D | E |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| QF | 105 / 95 | 95 | 119 | 102 | 111 | 82 / 84 | 79 | 88 | 86 | 86 |
| R9 | 126 / 113 | 113 | 138 | 126 | 121 | 104 / 101 | 103 | 105 | 106 | 101 |
| R8 | 39 / 37 | 35 | 38 | 45 | 40 | 35 / 36 | 35 | 37 | 37 | 37 |
| R7 | 16 / 15 | 13 | 15 | 17 | 15 | 14 / 14 | 14 | 14 | 17 | 15 |

- QF, R9 and R8 are, in every column, within about 16% of A or A2 on amd64 and 6% on arm64 (A to A2 alone moves up to 11%), and not
  always in the same direction: on amd64 C is the slowest column, D (the release pair) is not. None comes near the
  2× of the release run (QF 36 → 87 ms).
- OpenSearch's own time is the same in every column (QF 35–76 ms, R7 0–2 ms), and so are the operations.
- Java 21 alone (B) is as fast as Java 11 or faster.
- The release run itself argued against a per-request cost: Q3 and Q4 do the same 9 + 9 operations as R8 and got
  *faster* (40 → 34 ms), while R8 doubled.
- So the release numbers were a property of that session (Docker's VM on the laptop: the release notes already say
  latencies move between sessions), not of 0.11.
- Left over: R7 (one request, no rows) is 2–3 ms slower with 0.11 on 3.10.1 on both architectures, but not with
  0.11 on 2.19.7 or with 0.10 on 3.10.1. That is too small to separate from noise in this harness; not tracked.

Raw results: `docs/benchmark-results/q21-{amd,arm}-*.json`. The bisect ran from a throwaway branch
(`bench/q21-bisect`, `docker/bench/q21/`); its workflow is not on `main`.

### Q20 — V1: a cycle crashes instead of being reported · **fixed** (for 0.16.0, PR #328)
A query whose `next` points back to an element on its path (`A -Know-> B -Know-> A`, by eNum) never reaches
`AsgCycleValidatorStrategy`: `/run` answers `failed building the cursor request forwardPaths:
java.lang.StackOverflowError`, `/validate` answers HTTP 500. The ASG builder follows `next` recursively before
anything checks for cycles. Example in [docs/spec/v1/rules.md](../spec/v1/rules.md) (rule 3).
**Fix:** the ASG builders (`QueryToAsgTransformer`, also `AsgQuerySupplier`) keep the eNums on the current path
(`next` and `b`) and refuse an element reached again with `Ontology Contains Cycle: element 1 is reached again on the
path 0 -> 1 -> 2 -> 3 -> 4 -> 1; ...`. `/run` reports it as the query's error and `/validate` as `valid: false`. An
element reached from two branches (not on one path) is unchanged. Tests: `QueryToAsgTransformerTest` (next, self
loop, through a quant branch, the supplier, the transformer reused after a cycle; all failed first with
`StackOverflowError`), `QueryDriverBaseValidateTest.testValidateAndRunReportACycle`, and `V1RulesTest` on the
updated rule 3 marker.

### Q19 — V1: `RelUntyped` with no `vTypes` drops the relation · **fixed** (0.15)
`Person -[RelUntyped, no vTypes]-> EUntyped` (meaning "any relation") returned the 100 persons and no relationships or
far-side entities. With `vTypes` listed it worked (`["Own"]` matches `Rel Own`; `["Own","MemberOf"]` returns both).
Cause: `UntypedRelationInferTypeAsgStrategy` expanded only `["_all"]`; an empty set added no typed branch and then
removed the relation. Fixed: an empty (or missing) `vTypes` expands like `["_all"]`, to every relation type side A
allows. Pinned by `UntypedRelationInferTypeStrategyTest.testUntypedEmptyVTypesExpandsLikeAllInsteadOfDroppingRelation`
(and `...FromUntypedSideExpandsToAllRelations`); the V1 schema accepts an empty or missing `vTypes`
(`V1QuerySchemaTest.validMinimalQueries`). `nvTypes` is still not applied on expansion (unchanged, not part of Q19).

## Found by the legacy-test triage (Phase 3, stream I; see [IGNORED_TESTS.md](IGNORED_TESTS.md))

### Q9 — Cypher keeps only the first type of a multi-type relationship · **now an explicit error**
`[r:A|B]` translates to a relation of type `A` only (`CypherMatchSimpleTranslatorTest:86`).

### Q10 — Cypher relationship property maps: unnamed relationships crash, extra properties ignored · **fixed**
Verified live (e2e R4–R6): a named relationship with one property works. An **unnamed** one (`-[:Fire {t: 1}]->`)
fails with HTTP 500 `None.get`, and with **several** properties only the first is applied.

### Q12 — Cypher node property maps: unnamed nodes crash, extra properties ignored · **fixed**
`(p:Person {gender: FEMALE, name: 'X'})` applies only the first property; `(:Person {name: 'X'})-[…]` fails with HTTP
500 `None.get`. The node-pattern sibling of Q10 (found by the bug-fix round's agent K). Pinned by e2e R7/R8.

### Q11 — Relationship property plus an end-pattern filter fails validation · **fixed** (bug-fix round 2)
Fixed: `RelationPatternRangeAsgStrategy` attached the end filter to the quant after the *next* hop's `Rel`; it now uses only a quant directly after the end entity. The ignored range test runs again.
"No Parent Element found" (`RelationRangeAsgStrategyWithFiltersInRangTest:318`).

### P2 — Range operators on enumerated values crash planner statistics · **fixed** (bug-fix round 2)
Fixed: enum statistics are term histograms keyed by name, but the provider compared the ontology `Value` object; enum values (and inSet/inRange lists) are now compared by name. `SmartEpbRedundancyTests#redundantPropertyPathSelectionTest` runs again.
`ClassCastException: ontology.Value cannot be cast to Comparable` (`SmartEpbRedundancyTests:262`).

### M1 — Single-index provider never maps relationship fields · **fixed** (bug-fix round 2)
Fixed: a unified index now maps each relation's `direction`, `entityA`/`entityB` and redundant side fields (`populateRelationSides`); redundant fields of several relations are merged, not replaced. The ignored IT runs again.
`direction`, `entityA`/`entityB` and redundant fields fall to dynamic mapping. Pinned by the ignored test
`OpensearchIndexProviderMappingFactoryIT#testGenerateSingleMappingMapsRelationSides` (Phase 3, stream F).

### M2 — Single-index provider's "ontology" template matches every bare type-named index · **fixed** (bug-fix round 2)
Fixed: unified templates match only `<index>*`, not every type's bare name. The ignored IT runs again.
Its index patterns include every type name (`dragon`, `horse`, `own`…), so it merges into unrelated indices with
those names. This is the "leftover templates break later index creation" trap. Pinned by
`OpensearchIndexProviderMappingFactoryIT#testGenerateSingleMappingPatternsOnlyMatchUnifiedIndex`.

## GraphQL (found while preparing the Phase 4 baseline)

### G1 — GraphQL queries fail on ontologies registered from JSON (e.g. Dragons) · **fixed**
`GET /fuse/query/graphQL/run?ontology=Dragons&graphQL={ Dragon { name } }` returns `A schema MUST have a 'query'
operation defined`: the GraphQL schema generated from the ontology has no `Query` root type.
Cause: every query ran against one global type registry, the last SDL schema imported (empty for JSON ontologies).
Fixed (Phase 4, stage B): queries run against a schema generated from their ontology (`OntologyToGraphQLSdl`), with a
root field per entity type named like the type with a lower-case first letter: `{ dragon { name color } }`. Pinned by
`GraphQLDragonsQueryTest`, `GraphQLRoutesTest` and e2e GQ1–GQ3.

### G2 — GraphQL schema import keeps state across requests · **fixed**
A second `POST /fuse/graphql/ontology/{id}` with the same SDL fails with "tried to redefine existing 'Query' type …
There is already a schema defined". Only a service restart clears it.
Fixed: each import parses into a new registry and schema (`GraphQLSchemaImportTest`, `GraphQLRoutesTest`).

### G3 — GraphQL schema import can't take a schema split across files · **fixed**
`starWars.graphql` needs the `WhereClause` types from `whereSchema.graphql`. The endpoint takes one document; on its
own it fails ("input type 'WhereClause' is not present"), and the two concatenated returned an empty response.
Through REST, GraphQL is therefore not usable end to end today. Only the in-process unit tests (fuse-core
`GraphQL*Test`, fuse-asg) exercise it successfully.
Fixed: the where-clause types are added when a schema defines none of them, concatenated documents import as one,
and an invalid schema answers 400 with the GraphQL errors. GraphQL now lives in the `extensions/graphql` extension.

### A4 — Dragons clause routes are broken once registered · **fixed** (bug-fix round 2)
Fixed: the clause routes, the clause code in `ExtensionQueryDriver`, the dead `/ext` redirect and the duplicate `cypher/logical/run` / `query/v1/logical/run` routes are removed (maintainer's choice: the clause format belonged to the deleted Knowledge extension). The Dragons extension now contributes only the playground.
Now that Phase 4 registers them, the clause routes fail (per code reading): no `clause` language is registered,
`createClause` is never called and its transformer is null, and `/clause/run` sends JSON to `runCypher`. `/ext`
redirects to a file that doesn't exist.

### A5 — The SPARQL language key is `sparkQL` · **fixed** (bug-fix round 2)
Fixed: the language is registered as `sparql` (`TYPE_SPARQL`), with `sparkQL` kept as an alias so existing clients keep working. (The `/fuse/query/sparql/run` URL already answered through the older fixed route; the missing piece was the language name.)
The generic route `/fuse/query/sparql/run` returns 404 because the registered key is `sparkQL`; the old `/sparql` URL
works. Register `sparql` as the key (or an alias).

### A6 — The id generator hands out the same range every time · **fixed** (bug-fix round 2)
Fixed: the counter document's id is the generator name, written with `if_seq_no`/`if_primary_term` and retried on a version conflict, so ranges are consecutive and never overlap, even with concurrent callers; `init` no longer resets a counter. New `BasicIdGeneratorIT`.
`BasicIdGenerator.getNextInternal` writes the new counter with `new IndexRequest(getResponse.getId()).index(...)`.
The document id ends up as the *index name* argument, and `.id(genName)` is never set, so the counter document never
moves past 1. Confirmed live: two calls to `GET /fuse/idgen?id=demo&numIds=10` both returned `1–11`. The loaders
don't call it (loaded ids come from the data), but `SnowflakeRequestIdSupplier` uses it for its worker id. Found while
writing the architecture tutorial.

### A7 — Snowflake worker id uses XOR instead of a power · **fixed** (bug-fix round 2)
Fixed: `% (1L << 6)`. New `SnowflakeRequestIdSupplierTest`.
`SnowflakeRequestIdSupplier` computes `workerIdRange.getLower() % (2 ^ 6)`. In Java `^` is XOR, so this is `% 4`, not
`% 64`. Combined with A6, every node gets worker id 1.

### A8 — The `elastic/view` links answer 404 · **fixed** (bug-fix round 2)
Fixed: the service never keeps a query's OpenSearch requests, so there is nothing to show: the `elastic/view` routes and `elasticQueryUrl` are removed. Use the search slow log (architecture tutorial).
`/fuse/query/:id/elastic/view` and `…/page/:pageId/elastic/view` redirect to a viewer that loads `/fuse/query/:id/elastic`
and `…/page/:pageId/elastic`, and neither route exists. The query resource also advertises an `elasticQueryUrl` that
returns 404. To see the OpenSearch requests, use the search slow log (see the
[architecture tutorial](../tutorial/architecture/query-lifecycle.md#watch-it-yourself)).

### A9 — `POST /fuse/query/v1/run` answers 404 · **fixed** (bug-fix round 2)
Fixed: the handler sends its own response, like `/cypher/run`. New `QueryRoutesTest`.
`QueryControllerRegistrar.v1Context` registers `/v1/run` as `(req, res) -> API.runV1(...)` and discards the `Result`
it returns. The query runs, but Jooby then falls through to the generic `/fuse/query/:lang/run` route, which answers
`404 No query language 'v1'`. Confirmed live with a valid V1 query. `POST /fuse/query/v1` (create) and the
`/v1/plan`, `/v1/traversal` and `/v1/validate` routes work. Found during the documentation review.

### A10 — `POST /fuse/query/cypher` needs `"type": "cypher"` in the body · **fixed** (bug-fix round 2)
Fixed: `/cypher` and `/sparql` take the language from the URL.
The route passes no language to `postJsonQuery`, so a body without `"type"` fails with
`No matching json query translator found for type null`. The language is already known from the URL. The
`/fuse/query/cypher/run` route and the generic `/fuse/query/:lang` routes don't have this problem.

### T3 — The index-provider test suite wipes a running OpenSearch · **fixed** (bug-fix round 2)
Fixed: `TestSuiteIndexProviderSuite` reused any OpenSearch answering on the test port (9200 by default) and its tests
drop and recreate indices, so running it next to the Docker quickstart deleted the Dragons data (it happened during the
round). It now refuses with a clear message unless `-Dfuse.test.reuse_cluster=true`; run ITs on free ports with
`-Dfuse.test.http.port` / `-Dfuse.test.transport.port`.

### B1 — Tests fail when run against the packaged `fuse-core` jar · **fixed**
Fixed: `fuse-core`'s main jar is the plain module jar again; the self-contained jar (for `FuseClient` in external apps)
is an extra artifact, `fuse-core-<version>-all.jar`. Cause: the shaded jar replaced the main artifact and bundled
log4j-api, a multi-release jar, without `Multi-Release: true` in its manifest. Java 11 then ignored log4j's
`META-INF/versions/9` classes and used the Java 8 `StackLocator`, so `LogManager.getLogger()` failed ("No class provided,
and an appropriate one cannot be found") in OpenSearch's `SearchRequestContext`, and the fuse-dv-unipop tests errored
(84 errors in `mvn install -pl fuse-dv/fuse-dv-unipop -am` on main; 0 after). The `-all` jar now sets
`Multi-Release: true` too. Full `mvn clean install -P core,dragons-assembly` with tests: 1,316 tests, 0 failures. Side
effect: the distribution no longer carries the 86 MB fat jar next to the jars it duplicated (the tar.gz goes from 238 MB
to 166 MB).

### G4 — GraphQL exposes only the first target type of a multi-target relationship · **fixed** (bug-fix round 2)
Fixed: a relationship to several types becomes an abstract GraphQL type `<sideA>_<rel>` (an interface with the shared fields, or a union); `... on Dragon` narrows it, and a query over several types translates to an untyped end with those types. Behaviour change: `{ person { Own { name } } }` now returns dragons and horses; a field only one type has needs a fragment. New GQ4 example.
`Own` (Person → Dragon, Horse) shows only one target type in the generated GraphQL schema (Phase 4 stage B).

### G5 — Behaviour change: GraphQL queries always use the schema generated from the ontology · note
Since G1's fix, a query runs against the schema generated from its ontology. Custom root fields of an imported SDL
(e.g. StarWars `hero`) are no longer available; the per-entity-type roots (`human`, `droid`) are. Revisit if anyone
relies on custom roots.

### Q13 — `QueryToAsgTransformer` keeps state across queries · **fixed** (bug-fix round 2)
Fixed: the element map is created per call, and the ASG gets a copy. It was a leak for every language (the transformer is an eager singleton), not only GraphQL. New `QueryToAsgTransformerTest`.
It kept every element it ever transformed, so one query's elements leaked into the next. The GraphQL translator now
creates a fresh one per query (Phase 4); other users of the class were not checked.

## Count filter

### C1 — Count-filter script uses the wrong operators for `=` and `>=` · **fixed**
`AggregationBuilder.BuildFilterScript` emits `a=120` for `eq`, which is an *assignment* in Painless rather than a
comparison, and `a>120` for `gte`. So `WHERE count(r) = n` and `>= n` don't filter as written. `>` and `<` (used by
the docs) are correct. A second cause, for `=` / `<>`: the Cypher translator routed `count(k) = n` to plain
equality, so no count filter was built at all (fixed: `CountExpression` now owns `=`/`<>` on `count(...)`). Fixed: `==`, `>=`, and `!=` (which produced an uncompilable `a120`). An unknown operator now
throws. Pinned by e2e R1/R2.

### C3 — Two count conditions on the same relationship give wrong results · **fixed** (bug-fix round 2)
Fixed: each count condition nested a new, never-built count filter inside the first; conditions on the same field are now combined in one filter script (`a>15&&a<17`). `OR` works too: the translator splits it into branches, each with its own condition. Checked live: AND 4 persons, OR 48, matching the data. e2e R9/R10.
`WHERE count(k) > 15 AND count(k) < 17` returns 99 persons and 358 relationships; the data has 4 start persons with
exactly 16 (found live during the bug-fix round). A single count condition works. Not investigated yet.

### C2 — Count filter may only consider the top 10 groups · **not a bug**
The service runs the count filter as its own request sized to the vertex bulk (`DiscreteVertexController.filterByAggregation`
→ `setSize(bulkSize)`, applied to top-level terms aggregations by `SearchBuilder.enforceSize`). Pinned by
`testCountFilterTermsSizeIsTheBulkSizeNotTheDefault` and e2e R3 (36 of 36).

### T2 — Test-code slips found in Phase 3 (minor) · **fixed** (except the duplicated Distinct test, kept)
- `QueryTest.testDeSerialization`: the "q11" block reads Q005.json, so Q011.json is never tested; the q2 block
  null-checks `q1Obj` instead of `q2Obj`.
- `DistinctFilterQueryTranslatorTest` is a copy of the count-filter test; no distinct translator exists.
- The `EpbJoinSelectionTests` mock compares `direction.name()` (a String) with an enum, which is always false.

## Planner statistics

### P1 — Statistics treat a time-field `inSet` as an intersection · **fixed**
`EBaseStatisticsProvider.findRelevantTimeSeriesIndices` turns `inSet` into one `eq` per value, and each `eq` drops
every other partition index. So values that fall in different time buckets leave no index at all, where it should
be a union. This only affects cost estimates. Found by streams E and G; not covered by a test yet.

## API

### A3 — Dragons extension routes are never registered · **fixed** (Phase 4)
`FuseApp` only discovered `AppControllerRegistrarBase` subclasses under `com.yangdb.fuse.services`, so the Dragons
extension's `DragonsExtensionRegistrar` (`com.yangdb.dragons.services`) was never registered. Now the Dragons jar
declares `com.yangdb.dragons.DragonsExtension` in `META-INF/services/com.yangdb.fuse.extension.YangDbExtension`, which
registers it and the playground (moved to `com.yangdb.dragons.playground`). `DragonsExtensionTest` checks every route
is in the service's route table exactly once. What those routes do once reachable is A4.

### A4 — Dragons extension query routes: clause routes broken, `/ext` dead · **fixed** (bug-fix round 2)
Fixed: the clause routes, the clause code in `ExtensionQueryDriver`, the dead `/ext` redirect and the duplicate `cypher/logical/run` / `query/v1/logical/run` routes are removed (maintainer's choice: the clause format belonged to the deleted Knowledge extension). The Dragons extension now contributes only the playground.
Found when A3 made them reachable (static reading, not run against the stack):
- `POST /fuse/query/clause` passes the body's `queryType` (`clause`) to the standard create path; no `clause` language
  is registered, so it fails with "No Query translator found". `ExtensionQueryDriver.createClause` handles `clause` but
  nothing calls it, and its `transformer` field is never set (would NPE).
- `POST /fuse/query/clause/run` sends `{"clause": ...}` JSON to `runCypher`, which parses it as cypher.
- `GET /ext` redirects to `/public/assets/swagger/swagger-ext.json`, which doesn't exist.
- `GET /fuse/query/cypher/logical/run` and `POST /fuse/query/query/v1/logical/run` reuse the core run handlers and
  behave like `/cypher/run` and `/v1/run` (which is itself broken, A9).
A likely fix: register `clause` as a language (`QueryLanguages`, from `DragonsExtension.modules()`) whose transformer
chains clause → V1 `Query` → `AsgQuery`; the generic `/fuse/query/clause(/run)` routes then replace the special ones.

### A11 — After the clock steps back, every request fails for as long as the step · **fixed** (0.10)
Every request gets an id from `SnowflakeRequestIdSupplier`. It used the `com.github.cnsvili:snowflake` 1.0.1 library,
which refuses to issue ids while the clock is behind its last timestamp, so every request, health checks included,
failed with HTTP 500 `Clock moved backwards. Refusing for N seconds`. In the colima Docker VM the clock stepped back
about 50 seconds several times an hour, which failed benchmark runs and kept a fresh engine from passing its health
check. Fixed: the supplier generates the ids itself, in the same layout (41 bits of time, 6 of worker, 16 of
sequence), and when the clock steps back it keeps counting from its last timestamp; the library is removed. Tests:
`SnowflakeRequestIdSupplierTest` (a 52-second step back; 200,000 ids within one millisecond). The benchmark waits out
the refusal when measuring releases up to 0.9.1.

### A13 — The visualize endpoints failed on Java 21: a 500, then empty 200s · **fixed** (for 0.13.0)
Found 2026-12-01: `GET /fuse/catalog/ontology/GoldenTraces/visualize` answered 500 "None of the provided engines could
be initialized", and every later call **200 with an empty body** until the engine restarted. The same for every SVG
endpoint (an ontology, a query, its ASG and plan, a page of results). **Cause:** graphviz-java (0.18.0) draws with one
of three engines, and none worked in the Docker image: Graphviz's `dot` command wasn't installed, its J2V8 JavaScript
engine ships a macOS/x86 native library only, and Nashorn, the JDK's JavaScript engine, left the JDK in Java 15 (so
this broke with the move to Java 21 in 0.11). After the first failure, graphviz-java writes an empty file without an
error. **Fix:** the Docker image installs `graphviz`; `SVGGraphRenderer` uses the `dot` command only, and without it
answers **503** with what to install, on every call; the two unusable engines' jars are no longer shipped (6.5 MB).
Tests: `SVGGraphRendererTest`; e2e `api_reference` fetches the Dragons ontology's SVG twice.

### A12 — Error responses without CORS headers: a browser can't read a 404 or a 500 · **fixed** (for 0.12.0)
`CorsAppRegistrar` adds `Access-Control-Allow-Origin: *` to the responses of the routes, but the 404 for an unknown
route and the 500 of an uncaught exception come from Jooby's error handler, which doesn't pass through it. A browser
page on another origin then sees a failed request instead of the error, with no status and no message. Found by the
example pages (`docs/examples`), whose projection walkthrough had to treat "the request failed" as "probably a 500"
(the aggregate call on another ontology's saved results, ROADMAP F22.3). Errors that a route builds itself (the 400s
of the projection API, for example) do carry the header. Fixed: an `err` handler in `CorsAppRegistrar` sets the
headers before Jooby's default handler renders the error (`CorsAppRegistrarTest`).

### A1 — Non-JSON responses by default · **fixed**
Query and load endpoints return a Java `toString()` (e.g. `QueryResourceInfo@48764515`) unless the request sends
`Accept: application/json`.

### A2 — Whole-file load failure easy to miss · **fixed** (bug-fix round 2)
Fixed: a whole-file failure is returned as a load response with one failure carrying the reason, and the load routes answer with that status (400) instead of 200.
When a whole CSV fails (e.g. Fire/Freeze before L2), the response carries a top-level `error` with empty
success/failure lists, which reads like "0 of 0 loaded".

### A14 — `GET /fuse/internal/config` showed the OpenSearch password · **fixed** (F1a, for 0.16.0)
Found with F1b (2026-12-09). `StandardInternalsDriver.getConfig()` returns the whole configuration; with
`opensearch.auth.type = basic` that includes the resolved `opensearch.auth.password`. Fixed by F1a: the route is
`admin` only and its answer goes through `ConfigRedaction`, which hides every key matching
`password|secret|passwordHash|token|key` at any depth. `ConfigRedactionTest#testOpenSearchAuthPasswordIsHiddenButTypeAndUserKept`
checks `opensearch.auth.password` is hidden and `type`, `username`, `region` kept. The client side is covered by F1b:
the client's settings and its start-up log line carry no password.

## JDK

### J1 — On JDK 17+ the tests, then the engine, stopped on blocked reflective access · **fixed**
JDK 17 refused the reflection that older libraries use: first `ClassLoader.defineClass` (cglib, on the OWL
translation path, in fuse-core), then `java.util.regex.Pattern.namedGroups` (47 planner tests in fuse-dv-epb). Fixed
for the tests: the root pom's `test.jvm.opens` opens `java.lang`, `java.lang.reflect`, `java.util`, `java.util.regex`,
`java.io`, `java.nio` and `sun.nio.ch` to the test JVMs (JDK 11 accepts the same flags). The JDK 17 CI job now passes:
1,271 tests, 0 failures. The engine itself (Phase 6.0, 2026-11-28) didn't start on JDK 21 either (`InaccessibleObjectException` on `ClassLoader.defineClass` during Guice start-up); `start-fuse-service.sh` now passes the same `--add-opens` set (`--illegal-access`, used before, was removed in JDK 17). The Docker image runs on JDK 21: e2e ALL PASS, the benchmark unchanged.

### S1 — The engine sometimes hangs at start-up, before it logs anything · **fixed** (0.10)
About 1 start in 3 of the Docker image hung for good right after `java ... FuseRunner`, with no further log line and
`/fuse/health` never answering. Thread dump: logback's `ConsoleAppender` (`<withJansi>true</withJansi>` in the logback
configs) loads jansi, whose `CLibrary` extracts a native library and runs `chmod` through `Runtime.exec`; that fork
never returned (OpenJDK 11.0.14 on Alpine 3.14, the image's base). Jansi is only needed for colours on Windows
consoles. Fixed: `withJansi` is `false` in all three logback configs, so the fork never happens. Found 2026-11-26 while
benchmarking Phase 7.3 (it failed the version comparison's health wait). The image's EOL base (Alpine 3.14, JDK
11.0.14) was replaced in 0.10 by `eclipse-temurin:11-jdk`.

### O1 — logback 1.5 rejected the Elasticsearch log appender's `<property>` entries · **fixed** (0.10)
Since logback 1.5 (#187), every start printed 20 `ERROR in ...PropertyModelHandler` lines for the
`com.internetitem.logback.elasticsearch.ElasticsearchAppender` in the distributed logback configs, whose `<property>`
list logback now reads as its own element. The appender shipped logs to `http://localhost:9200/_bulk`, which isn't
OpenSearch inside the Docker stack. Fixed: the appender, its error log and the `logback-elasticsearch-appender`
dependency are removed; console and file logging are unchanged. To ship logs to OpenSearch, collect the container's
output or the `log/` files.

### T1 — Integration suite crashes when OpenSearch already runs, and reports success · **fixed**
`TestSuiteIndexProviderSuite` reuses a locally running cluster if one answers on the test HTTP port, but
`ElasticEmbeddedNode.getClient(info)` assumed an embedded node exists → `NullPointerException` in suite setup. Surefire's
parallel JUnit provider then reported 0 tests and `BUILD SUCCESS`, i.e. a false green. Fixed by dropping the parallel
provider (it ran single-threaded anyway) and connecting a transport client when reusing a cluster. Related hardening:
configurable test ports / data dir, and the disk-threshold decider is disabled on the test node.

## Tutorial data & docs

### D1 — Tutorial CSV defects · **fixed**
- `Person.csv`: 7 header columns, 8 values per row (full name unlabeled) → `name` never loaded
- `horses.csv`: 6 header columns, 5 values per row
- `Freeze.csv`: 7 header columns, 8 values per row
- `RegisteredGuilds.csv`: header typo `""startDate"`; duplicate edge ids
- Edge ids don't encode entity types, so files sharing a relationship collide (see L3)

### D3 — Dangling ids in tutorial relationship data · **resolved (examples rewritten)**
OwnsDragon owners range 0–999 but only 100 persons exist; MembersOfGuilds references guilds up to ~97 of 15. Each
stored person owns at most one dragon, so `count(o) > 50` examples can never match. Decision (maintainer): keep the
data, rewrite the count examples in query-the-data.md to use `Know` (`count(k) > 15` → 9 persons; with
`p2.gender = FEMALE`, `count(k) > 10` → 5).

### D2 — Docs that don't match reality · engine-independent parts **fixed**; engine-dependent parts pending
- Queries.md: references data that doesn't exist (`Bonaparte`, `merchant`), wrong relationship type `memberOf`,
  typo `Preson`, nonexistent property `fire.color`
- projection-and-count.md: shows the count result of a different query
- api.md: documents `/catalog/grqphql|sparql|sql` and SQL querying — no such routes
- load-data.md: expected document counts match none of the shipped CSVs

## Build and architecture (found by the module review, 2026-12-21)

### AR1 — Test framework on the production classpath · **fixed**
`examples/dragons/ext/pom.xml` declares `fuse-test-framework` at compile scope, so the Dragons extension and the
distribution assembly carry the embedded-OpenSearch test code into the runnable server (the root pom's
`dependencyManagement` sets no scope, so it defaults to compile). This breaks the module
map's rule that test infrastructure is test scope only
([layers](../tutorial/architecture/modules.md#the-layers-are-a-contract)). `ext`'s main sources don't use it, so
the fix is likely `<scope>test</scope>` on that dependency. Check the distribution jar list before and after.

**Fixed** (0.20.0): `ext` declares it with `<scope>test</scope>`, the distribution pom no longer declares it, and the root
`dependencyManagement` sets `<scope>test</scope>` so a new module cannot pull it into main by default. The runnable
server's `lib/` (334 jars before): `fuse-test-framework` and `jna-3.0.9` are gone (the engine's `jna-5.16.0` stays);
`httpclient-4.5.14` and `httpmime-4.5.1` are added, most likely because the test framework's `rest-assured` used to win their version
mediation and they now arrive as ordinary runtime dependencies (the `httpclient-osgi` bundle was already in `lib/`).
Net 334 to 334. The server was started from the new `lib/` (it loads its modules and binds port 8888; no OpenSearch was
reachable locally). `.github/scripts/test_pom_scopes.py` fails CI if a pom declares the framework without test scope.

### TS1 — Test configs and a smoke script that are not engine defects · **documented**
- Six test configs under `fuse-service/src/test/conf/` set `opensearch.default_search_size = 5000` (the scan cap of Q69,
  engine default 10,000,000): `application.engine2.dev.conf`, `application.engine2.dev.M2.conf`,
  `application.engine2.dev.M2.discrete.conf`, `application.engine2.dev.M2.discrete.count.conf`,
  `application.engine3.dev.conf`, `application.test.engine3.m1.dfs.knowledge.public.conf`. A test on these configs that
  reads more than 5,000 rows without a limit meets the scan-cap refusal, not the engine's default behaviour.
  **Documented** (0.20.0) in `fuse-service/src/test/conf/README.md`: no Java test, plugin or CI step loads these six
  files by name (they are hand-run configs), so no test depends on the 5,000 value; the values are unchanged.
- A report that running `docs/deploy/aws/smoke/smoke_checks.py` directly fails with a `NameError` on `ResultsJson` while CI
  (`unittest discover`) passes was **not confirmed**: `smoke_checks.py` does not mention `ResultsJson`; the name is a test
  class in `.github/scripts/test_aws_smoke.py` (used at two places in that file and defined in the same file). Nothing was run.

## Previously flagged (still disabled)
Tests `@Ignore`d during the OpenSearch 1.3.0 migration, each with an explanatory comment:
`OpensearchIndexProviderMappingFactoryIT` (stale type-wrapped JSON fixtures), three `fuse-dv-epb` tests
(Integer→Long `ClassCastException`, one histogram mismatch), `EmbeddedNodeRunner` (manual tool, hangs by design).
