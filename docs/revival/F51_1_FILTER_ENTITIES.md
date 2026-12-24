# F51.1: Filter entities (design note)

Status: **decided; built in the F51.1 pull request** (2026-12-21; decisions below). Target release **0.19.0**. See [ROADMAP F51](ROADMAP.md),
[F21_EVENT_INDICES.md](F21_EVENT_INDICES.md) (the `Event` / `Derived` / `Field` mapping kinds this builds on), the
[index provider reference](../info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)
and [MATERIALIZED_GRAPH_VIEWS.md](MATERIALIZED_GRAPH_VIEWS.md) (F38, which F51.3 joins). Docs only: no engine code
changes with this note (the implementation came in its own PR).

## The problem

A business entity is often a subset of an index: "VIP Customer" is a customer with `tier: gold`, "Cancelled Flight"
is a flight with `Cancelled: true`. Today the only way to write that is a property filter repeated in every query.
F51.1 lets the index provider declare it once: a **filter entity** is a new ontology type whose documents are the
documents of a base entity that match an OpenSearch query fragment. Every search the engine sends for that type
carries the fragment, in filter context. Statistics count the same fragment.

The only way this goes wrong is a search on the filter entity that leaves the fragment out: it returns rows of the
base entity under the filter entity's label, and nothing in the answer shows it. Most of this note is about where
those searches are.

What the code does today (read on `main` at 118911499):

| Where | What |
|---|---|
| `Entity` (fuse-model `schema/Entity.java:122`) | every unknown key of an index-provider entity, such as F21's `idField` and `fields`, goes into `additionalProperties` with `@JsonAnySetter`: **a `query` key is accepted today and ignored** |
| `EventMappings` (fuse-dv-core `ontology/schema/EventMappings.java:46-75`) | the mapping kinds are strings compared by `mapping`: `Event`, `Derived`, `Field`. Any other value falls through to `MappingIndexType.valueOf(partition)` |
| `GraphElementSchemaProviderJsonFactory.generateGraphVertexSchema` (`:204-262`) | one `GraphVertexSchema` per entity. `Event`: constraint `has(idField, exists)`, partitions from `props.values`, `idField`, renamed `fields`. Loader layout: `has(T.label, type)` (a `type` term) and the default constraint. `Derived`: no vertex schema at all |
| `ConstraintSearchAppender.append` (fuse-dv-unipop `common/appender/ConstraintSearchAppender.java:62-127`) | **the one choke point**: it removes the query's `T.label` conditions, ORs the vertex schemas' own constraints for the labels searched (`:69-80`, `:108-110`), ANDs them with the query's conditions (`:112-114`) and translates the result into the request (`:122-125`) |
| `TraversalQueryTranslator.visitAndStep` (`utils/traversal/TraversalQueryTranslator.java:108-129`) | AND children go to `bool.filter`, except scoring full-text conditions (F34.4), which go to `must` |
| The appender's users | `DiscreteElementVertexController:150-157` (the start search, by id or by filter, F34 score order and F16 knn), `DiscreteElementReduceController:181-193, 231-236` (counts), `DiscreteVertexController:260-275` (relationship searches: here the *edge* schemas' constraints), `DiscreteVertexFilterController:176` (the far end after a hop) |
| `DiscreteVertexConverter.convert` (`discrete/converter/DiscreteVertexConverter.java:66-69`) + `VertexSchemaLabels` (`:40-58`) | a hit's label comes from its `type` field (`byType`), else from **the single** vertex schema of its index (`byIndex`; an index with two schemas is dropped from the map and the converter throws) |
| `DiscreteEdgeConverter` (`:97-104`, `:237-247`) | of a relationship's pair schemas, the first whose end labels match the stored `entityA.type` / `entityB.type` builds the edge; a document of another pair is skipped |
| `EntityFilterOpTranslationStrategy.appendPropertyGroup` (fuse-dv-gta `strategy/discrete/…:190-224`) | after a hop, a typed far end is always checked by a `PROMISE_FILTER` search of its type, even with no property filter; an untyped end that may be any type is not (`:194-197`) |
| `EntityTranslationUtil.getValidEntityNames(EUntyped)` (`:51-75`) | an untyped node `(n)` expands to every ontology entity |
| `DerivedVertexSearch` (`discrete/DerivedVertexSearch.java:73-150`), `InMemoryConstraint` (`DiscreteVertexFilterController:136-141`) | `Derived` entities are searched by their own aggregation and filtered in memory: neither goes through the choke point |
| `NeighbourhoodCursor.source` (fuse-dv-core `cursor/discrete/NeighbourhoodCursor.java:367-390`) | F29's search builds its own body: an `ids` filter of nodes the traversal reached, plus text, knn or a terms aggregation |
| `KnnQueryBuilder.fold` (`controller/search/KnnQueryBuilder.java:103-128`) | a bool's `filter` clauses around a knn query become the knn query's filter (Q52) |
| `CountCostEstimator` (fuse-dv-epb `estimation/count/CountCostEstimator.java:64-87`), bound by `EpbDfsCountBasedRedundantModule:87-91` | the shipped planner costs a start (plans of at most two ops) by running `traversal.count()`, which reaches `DiscreteElementReduceController.count` (`:83-115`): the hit total of a search through the choke point. Costs are cached by plan description, Caffeine `expireAfterAccess` 10 minutes, at most 10,000 entries |
| The Dragons assembly config (`application.test.engine3.m1.dfs.dragons.public.conf:72`) | `stats_provider_class = NoStatsProvider`: `ElasticCountStatisticsProvider` exists but is not the shipped path |
| `CachedGraphElementSchemaProviderFactory.get` (fuse-dv-core `ontology/…:46-49`), bound in `ExecutorModule:314-326` | the schema of each ontology is built once per engine process (`computeIfAbsent` by ontology name) and **never evicted** |

So one place already ANDs a per-type condition into every vertex search: the vertex schema's constraint. F51.1 puts
the fragment there. What is missing: a mapping kind, a raw-query leaf the translator can carry, labels that don't
come from the index alone, relationship pairs that recognise the base type, and the paths that bypass the choke
point.

## 1. Mapping format

A new `mapping` kind, `Filter`, on an index-provider entity:

```jsonc
{ "type": "CancelledFlight", "mapping": "Filter", "of": "Flight",
  "query": { "term": { "Cancelled": true } } }
```

| Key | Rule |
|---|---|
| `mapping` | `"Filter"` (case-insensitive, like the F21 kinds) |
| `of` | the base entity: an index-provider entity of kind `Event`, or loader layout (`static`, `time`, `unified`). **Not** `Derived` (no documents: section 4), `Filter` (no chains in F51.1: the owner can AND the two fragments) or `nested` |
| `query` | one OpenSearch query object, in document field names (not ontology names: `fields` renames are not applied, because the fragment is DSL) |
| `props`, `partition`, `idField`, `fields` | absent: indices, partitions, id field and renames are the base's. Present means refused, so the two can't drift |

**Why a new kind and not `query` on any entity:** an engine without F51.1 must not read the mapping as something
else. It still will (`Entity:122` accepts any key, and an unknown `mapping` falls through to the partition), so F51.1
also makes unknown `mapping` values and a `query` on a non-`Filter` entity refusals. A rolling upgrade must finish
before a `Filter` mapping is registered (open question 6).

**Ontology.** The filter entity is an ordinary ontology entity type. Its properties must be a subset of the base's,
and each of its relationship pairs must be a pair of the base's with the base replaced (`(Person)-[Own]->(BlackDragon)`
requires `(Person)-[Own]->(Dragon)`). Generating those from `of` is open question 1.

**Allowed clauses** (checked by walking the parsed object; anything else is refused at registration):
`bool` (`filter`, `must`, `must_not`, `should` + `minimum_should_match`), `term`, `terms` (values only), `range`,
`exists`, `prefix`, `wildcard`, `regexp`, `ids`, `match`, `match_phrase`, `nested`, `geo_distance`,
`geo_bounding_box`, `geo_shape`, `match_all`. Refused: `script`, `script_score`, `function_score`, `knn`, `neural`,
`more_like_this`, `percolate`, `has_child` / `has_parent`, `wrapper`, `template`, `terms` lookup (it reads another
index), `rank_feature`, `distance_feature`. The rule: a clause must be a pure document predicate that reads only the
document.

**Validation** (with F32's checks, `extensions/mapping/.../checks`, a new `FilterQueryCheck`): parse; walk the
allow-list; every field the fragment names exists in the base's live index mapping (as F32's `FieldsCheck`); then
`_validate/query` on each base index. At `init`, `Filter` is an existing mapping like `Event`
(`ElasticIndexProviderMappingFactory:344`): no template, no index. Loaders refuse a `Filter` type: writes go to the
base.

**Filter context.** The engine never puts the fragment in a scoring position: it becomes a `bool.filter` clause of
the vertex search, so `search.score()` (F34.4) and knn similarity are unchanged and scoring clauses inside the
fragment (`match`) only filter.

## 2. Where the fragment is ANDed

**Representation.** The fragment is parsed once, when the schema is built, into an OpenSearch `QueryBuilder` (with
the `SearchModule` named-x-content registry; the alternative, a `wrapper` query of the raw bytes, skips the parse
but hides the fragment from the profile and from `KnnQueryBuilder.fold`). It travels in the Gremlin constraint as a
new key, `has(HasKeys.FILTER_QUERY, P.eq(parsed))`. A new `PredicateQueryTranslator` in `M1QueryTranslator` adds
it as a leaf; `BoostingTraversalVisitor` classifies it as non-scoring so `visitAndStep` puts it in `filter`.

**Vertex schema** (`generateGraphVertexSchema`): a copy of the base's schema with the filter entity's label and the
constraint `and(<base constraint>, has(FILTER_QUERY, q))`. For an `Event` base that is `has(idField, exists) AND q`;
for the loader layout `has(T.label, <base type>) AND q` (the `type` term of the base, not of the filter entity).

Every search, and what makes it carry the fragment:

| Search | Code | Carries the fragment by | Test |
|---|---|---|---|
| Start scan `MATCH (f:CancelledFlight)` | `DiscreteElementVertexController` | the vertex schema constraint (choke point) | rows = the fragment's hits |
| Start by id `{id:'X'}`, `EConcrete` | same; `renameFields` maps `T.id` to `idField` | same | the id of a base document outside the fragment: 0 rows |
| Start with a property filter, `search()` scoring (F34.4), knn (F16) | same, scoring on | same, in `filter`; knn: `fold` moves the filter into the knn query | knn returns k matches *inside* the subset (not k nearest, then filtered) |
| Far end after a hop `(c:Carrier)<-[:OperatedBy]-(f:CancelledFlight)` | edge search, then `DiscreteVertexFilterController` (`appendPropertyGroup`) | the far-end check runs the vertex schema constraint | edges to base documents outside the fragment are dropped |
| Hop *from* the entity | `DiscreteVertexController`, or `canDoWithoutQuery` reading the vertex's own document | the start vertices were already filtered | — |
| `Field` relationship whose document is the entity (`CancelledFlight -[DepartsFrom]-> Airport`, from the Airport side) | `generateFieldEdgeSchemas:169-176` | **pushdown**: the source constraint becomes `has(idField, exists) AND q`, so non-matching flights are not read as edges at all | same rows with and without the pushdown |
| Count (`count(*)`, count cursor, planner cost) | `DiscreteElementReduceController.buildVertexQuery` | choke point | count = `_count` with the fragment |
| Projection / paths / graph cursors, scroll, F35 replay | rows come from the traversal; `SearchHitScrollIterable` reuses the built request | — | projection row count = paths row count |
| Time-partitioned base (`TIME`) | `TimeBasedIndexPartitions` copied from the base | choke point; the fragment does not narrow the index list (no partition pruning from it) | a `range` on the time field in the fragment = the same `range` as a property filter |
| F29 neighbourhood | `NeighbourhoodCursor.source:367-390` | ids come from the filtered traversal; **also** AND the fragment into the `bool` (and the knn filter) so the cursor is safe on its own | the `ids` of the base outside the fragment are not returned |

**Labels.** Two vertex schemas on one index break label resolution:
- Event base: `VertexSchemaLabels` drops the index from `byIndex`, and `DiscreteVertexConverter:66-69` throws "No
  vertex schema for document". **Registering `CancelledFlight` would break every `Flight` query.**
- Loader layout: both schemas carry `has(T.label, "Flight")`, `byType.put` keeps the last, and plain `Flight`
  documents may come back labelled `CancelledFlight`.

Fix: the converter takes the label from the search context, the label the controller searched for (the bulk's label
in `DiscreteVertexFilterController`, the single requested label in `DiscreteElementVertexController`), and uses
`byType` / `byIndex` only when the search had more than one label. With more than one (an untyped `(n)`), filter
entities are not candidates (next point).

**Untyped nodes.** `(n)` must not expand to filter entities (`EntityTranslationUtil:51-75`): a node is a `Flight`;
being a `CancelledFlight` is a view of it. Otherwise one document has two labels in one answer, depending on which
schema the OR matched. `(n:CancelledFlight)` is how to ask for the view.

**Relationship pairs.** Each pair `(A)-[R]->(Filter)` gets the edge schemas of `(A)-[R]->(Base)` with the end label
replaced. In the loader layout the edge documents store `entityB.type = Dragon`, and `matchesStoredType`
(`DiscreteEdgeConverter:241-247`) would skip every `(Person)-[Own]->(BlackDragon)` edge. The schema's `End` needs
the *stored* type (the base's) next to the label. Then the far-end check above drops the edges to other dragons.

## 3. Interaction with what exists

- **Property filters and `WHERE`.** ANDed with the fragment, both in `filter`. A property of the filter entity is the
  base's, so redundant properties on relationship documents (`M1DfsRedundantPlanExtensionStrategy`) push down as for
  the base. The fragment itself is never pushed onto a relationship document, except for `Field` relationships
  (section 2), where the relationship document is the entity document.
- **Constraints (F49).** A filter entity inherits the base's unique keys. A foreign key into the base is not a
  foreign key into the filter entity: F49 must not drop a join into a filter entity as redundant.
- **`Derived`.** Refused as a base: a `Derived` entity has no documents, `DerivedVertexSearch` builds its own
  request and `InMemoryConstraint` cannot evaluate DSL. A filter entity can be the source of a `Field` relationship
  into a `Derived` entity. `DerivedVertexSearch.sources` (`:73-92`) then also lists the filter entity's schemas;
  their airports are a subset of the base's, so the answer is unchanged, but they should be skipped (one search
  less).
- **Class hierarchies ([F47](F47_HIERARCHIES.md)).** A filter entity is a subclass of its base with a membership condition. With
  F47, `MATCH (f:Flight)` stays the base only, unless the filter entity lists it in `parentType`; filter entities add
  nothing (their documents are already the base's).
- **Promise controllers** (`PromiseConstraintSearchAppender:84`): the same OR of schema constraints, so the same
  rule. Not the shipped path; a unit test only.

## 4. Statistics

The shipped planner already counts through the choke point: `CountCostEstimator` runs `traversal.count()` for start
plans, and `DiscreteElementReduceController.count` returns the hit total of a search with the schema constraint. So
a filter entity's start cost is the fragment's count with no new statistics code. Findings:
- It is a search's total hits, not `_count`. `SearchBuilder` does not set `track_total_hits` (the cursors,
  projections and F32 evidence that need exact totals set it themselves, e.g. `NeighbourhoodCursor:370`), so
  OpenSearch's default applies: totals above 10,000 come back as 10,000 (`gte`). A small filter entity and a large
  base then cost the same once both exceed it. Pre-existing: flagged, not part of F51.1 (open question 7). A unit
  test should confirm the bridge doesn't set it either.
- Relationship counts from a source (`getEdgeStatistics`) don't see a far-end filter: the planner overestimates a
  hop *into* a filter entity. That affects cost only.
- **Staleness.** The cost cache keys on the plan description and expires 10 minutes after the *last* access, so a hot
  key keeps an old count: cost only. The schema cache (`CachedGraphElementSchemaProviderFactory:46-49`) is the real
  risk: re-registering an index provider with a changed `query` keeps the old fragment **until the engine
  restarts**, on every node. F51.1 evicts the ontology's schema (and its plan-cost entries) when its index provider
  is registered; on a multi-node deployment every node must evict (open question 5).
- `ElasticCountStatisticsProvider` (not shipped) builds the same plans, so it would also count the fragment.

## 5. Answer-safety risks and their tests

Each risk is a path that could leave the fragment out. Unit tests are in fuse-dv-unipop (`QueryDslAssert` on the
built request) and fuse-dv-gta. e2e checks compare with an oracle.

| # | Risk | Test |
|---|---|---|
| R1 | a controller builds a vertex request without `ConstraintSearchAppender` | unit: for each of the four controllers, a `Filter` schema's request contains the fragment in `bool.filter`; a grep test that lists every `new ConstraintSearchAppender` / `prepareSearch` site in fuse-dv and fails on a new one |
| R2 | the fragment lands in `must` or `should` (scores, or an OR with another schema) | unit: label `CancelledFlight` alone: the fragment is a `filter` leaf; with `Flight` and `CancelledFlight` both searched, refused or split (R6) |
| R3 | a hop into the entity skips the far-end check | gta unit: a plan ending in `RelationOp, EntityOp(CancelledFlight), EntityFilterOp(empty)` emits `outE(PROMISE_FILTER)`; e2e twin queries below |
| R4 | label resolution: base documents labelled as the filter entity, or the base broken | unit on `DiscreteVertexConverter` with two schemas on one index (both layouts); e2e: every existing `Flight` and `Dragon` query unchanged after the filter entities are registered |
| R5 | stored-type check drops every edge (empty answer, the safe failure) | unit on `DiscreteEdgeConverter` with `entityB.type = Dragon`, pair `BlackDragon` |
| R6 | `(n)` returns a document under the filter entity's label | gta unit: untyped expansion excludes `Filter` types |
| R7 | `Derived`, `InMemoryConstraint` | registration refuses `of: <Derived>` |
| R8 | knn: k nearest of the base, then filtered (fewer than k) | e2e or unit: `fold` result has the fragment inside `knn.filter` |
| R9 | old fragment after re-registration | e2e: register, query, re-register with another fragment, query: new rows without a restart |
| R10 | an engine without F51.1 reads `Filter` as a static entity | unit: unknown `mapping` and `query` outside `Filter` are refused; release notes say upgrade all nodes first |
| R11 | F29 neighbourhood bypass | unit: `NeighbourhoodCursor.source` contains the fragment |

## 6. e2e suite

Both use the fixtures `docker/e2e/doc_queries.py` already loads; expected values are computed from the fixture or
from OpenSearch itself (the `os_ids` pattern), never written in.

**Flights, both layouts** (next to `flights_compare_check`, `doc_queries.py:1312`): `CancelledFlight` of `Flight`,
`{"term": {"Cancelled": true}}` on the sample index (FlightEvents, `Event` base) and the equivalent term on the
reshaped `cancelled` field (Flights, loader layout). Oracle: the cancelled flights of the 200-flight fixture
(`d["Cancelled"]`). Each query runs twice, with `(f:CancelledFlight)` and with `(f:Flight {cancelled: 'true'})`, and
the rows must be equal (labels aside) and non-empty:
- `MATCH (f:CancelledFlight) RETURN *`, and its `count(*)`;
- by id: one cancelled flight (1 row) and one non-cancelled flight (0 rows; the same id as `Flight`: 1 row);
- `(f:CancelledFlight)-[:OperatedBy]->(c:Carrier)`, `(c:Carrier {id: <carrier>})<-[:OperatedBy]-(f:CancelledFlight)`
  (far-end check), `(a:Airport {id: <hub>})<-[:DepartsFrom]-(f:CancelledFlight)` (`Field` pushdown);
- the hub two-hop query of `flights_compare_check` with the second flight a `CancelledFlight`;
- `WHERE f.price > <fixture median>`;
- paths, projection and neighbourhood cursors on the first query.

**Dragons** (loader layout with stored end types): `BlackDragon` of `Dragon`, `{"term": {"color": "BLACK"}}`.
Oracle: `expectations()` already has `ent["Dragon"]` with colours (GQ2) and `own_pd`. Twins:
`(d:BlackDragon)` vs `(d:Dragon {color: 'BLACK'})`, `(p:Person)-[:Own]->(d:BlackDragon)` vs the same with
`{color: 'BLACK'}`, and `MATCH (n) RETURN count(*)` unchanged after registration (R6).

**Negative:** `of` a `Derived` entity, a `script` clause, a field missing from the mapping, and `props` on a `Filter`
entity are each refused with a 400 and a message naming the rule.

## 7. Steps and size

| Step | What | Size |
|---|---|---|
| F51.1a | Model and validation: `Filter` kind, `of`, `query`; allow-list walk; refusals for unknown `mapping` and stray `query`; F32 `FilterQueryCheck`; `init` and loaders skip or refuse | small–medium |
| F51.1b | Engine: `FILTER_QUERY` key and translator leaf; filter vertex schemas; label from search context; stored end type on edge schemas; `Field` pushdown; untyped exclusion; neighbourhood AND; schema and cost cache eviction on registration | medium |
| F51.1c | Tests R1–R11, e2e on flights (both layouts) and dragons, IndexProvider.md section, `docs/deploy/aws.md` (mappings) | small–medium |

Total: **medium–large (5 units)**, above the roadmap's small–medium. The roadmap's estimate predates two findings:
label resolution breaks the base entity, and the loader layout's stored end types hide every relationship into a
filter entity. Both need converter changes. Model: Opus (changes query answers).

## 8. What F51.2 and F51.3 need from this design (not built here)

- **Ids.** F51.1 keeps the base's id: a `CancelledFlight` and its `Flight` have the same id. F51.2 / F51.3 entities
  have no base document, so their id is a key template such as `session:{user}:{bucket}`. Today a schema's id is
  one field (`GraphVertexSchema.getIdField(): Optional<String>`, `SchemaFields.id`). F51.1 should reserve the key
  `idTemplate` in the mapping and refuse it, so that no engine ignores it, and should keep the id code behind
  `SchemaFields.id` so that a template can replace one field later. The template must be deterministic and
  reversible (parse an id back into the field values, for `{id: …}` lookups), and the same in F51.2 (computed at
  query time) and F51.3 (the transform's document id), so ids survive switching from virtual to materialized.
- **The fragment.** The same `query`, under the same allow-list, is the source filter of an F51.2 composite
  aggregation and of an F51.3 transform (its data selection query). Keep it in one parsed form with one validator.
- **Statistics.** F51.2 entities have no documents to count: like `Derived` (F21.4, defaults today) they need a
  `cardinality` estimate. The counting path in section 4 has no hook for that; F51.2 adds one.
- **Staleness.** The cache eviction on registration is what F51.3 needs when a transform is redefined.

## Open questions for the owner

1. **Ontology from `of`.** Should a `Filter` entity inherit the base's properties and relationship pairs from `of`
   (less to write, but it changes the ontology accessor), or must the ontology list them (explicit, validated as a
   subset)? This note assumes the explicit form for F51.1.
2. **Field names in the fragment.** Document field names (DSL as written, layout-specific) or ontology property
   names translated through `fields` (one fragment for both flight layouts, but a translator to maintain)? This note
   assumes document fields.
3. **Filter relationships.** The roadmap's F51 also covers relationship types defined by a query (`LargeTransfer`).
   The edge schema constraint is the same choke point and has no label problem. In F51.1, or later?
4. **Allowed clauses.** Is the allow-list in section 1 right? In particular `match` / `match_phrase` (text analysis
   makes membership depend on the analyzer) and `regexp` / `wildcard` (cost).
5. **Multi-node eviction.** On a re-registration, how do other engine nodes learn of it: a version on the index
   provider document checked per query, or the node heartbeat?
6. **Mixed versions.** Is "upgrade every node before registering a `Filter` mapping" acceptable as a release-note
   rule, or should the index provider carry a minimum engine version that older nodes refuse?
7. **Track total hits.** Fix the 10,000 count cap in planner costs (section 4) with F51.1, or as its own item?

## Decisions (owner, 2026-12-21) and how they were built

1. **Explicit ontology.** The ontology lists the `Filter` entity's properties and pairs; the schema factory checks
   that they are a subset of the base's and that each pair has its base pair.
2. **Document field names** in `query`, no translation through `fields`.
3. **Filter relationships later.** `mapping: Filter` on a relation is refused, and `idTemplate` is reserved and
   refused.
4. **Allow-list:** `term`, `terms`, `range`, `exists`, `bool`, `match`, `match_phrase`. `regexp`, `wildcard`,
   scripts and every other clause are refused with the clause's name and path.
5. **Eviction by version, per node.** Each node's provider store keeps a version per ontology that a registration
   bumps; the schema cache rebuilds an ontology's schema when its version changed, checked per query.
6. **Minimum engine version.** A provider with a `Filter` entity carries `minEngineVersion` (`0.19.0`); an older
   engine refuses the unknown mapping kind, and unknown kinds and stray `of` / `query` keys are refused, not ignored.
7. **Track total hits:** not fixed here; its own item, built as the planner count cap (in review, #488).

Deviations from sections 2 and 3, found while building:
- **Hops into a `Filter` entity** read the base's pair and check the far end (the `PROMISE_FILTER` step relabels a
  base vertex that passes the query as the `Filter` entity), instead of a pair schema per `Filter` entity at both
  ends. Pair schemas with a `Filter` end exist only from the `Filter` side, with the stored type of that end the
  base's (`GraphEdgeSchema.End.getStoredType`). For `Field` relationships the `Filter` source gets the base's schema
  with the query pushed down; a `Filter` target has no schema of its own.
- **Untyped patterns** (`(n)`) are handled in unipop, not in the translator: `Filter` schemas are left out of the
  type and index resolution and of searches with no label, so a document comes back once, as its base.
- **Vertex labels** come from the search: a document of the base index found by a search for the `Filter` label is
  labelled with it, so adding a `Filter` entity doesn't change the base's labels.
