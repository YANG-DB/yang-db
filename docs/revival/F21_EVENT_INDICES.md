# F21: Map event indices directly (design note)

Status: **done** (2026-11-30, for 0.12.0): F21.0–F21.6. The unchanged flight sample answers Cypher through the planner, starting at flights, airports or carriers, with the same rows as the reshaped copy; the traces sample is queried as it is. F21.7 moved to ROADMAP F32. Spike results [below](#f210-spike-results-2026-11-29). Roadmap: [ROADMAP.md, Phase 9, F21](ROADMAP.md).
Step IDs are `F21.0`–`F21.7`.

## Goal

Query the OpenSearch indices people already have, such as flight records, web logs, traces and audit events, as a
graph, **without reindexing or copying anything**.

Most real data is denormalized: one document per event, with the things the event connects stored inline. A flight
document holds its origin airport, its destination airport and its carrier. YANG-DB should be able to treat that
document as a `Flight` with relationships to two `Airport`s and a `Carrier`, and treat each airport as an entity
whose properties are read from those same documents.

This is what makes "your data never moves" hold for AWS users. It also turns every OpenSearch sample dataset (S1
flights, S2 traces) into a showcase with no loader.

**Out of scope:** writing to event indices (F6), and inferring the mapping automatically (F20, which can produce
F21 mappings later).

## The example: the flights sample, unchanged

`opensearch_dashboards_sample_data_flights` has one document per flight (13,059 of them), with these fields:
- `FlightNum`, `timestamp`, `AvgTicketPrice`, `FlightDelayMin`, `Cancelled`, `OriginWeather`, …;
- `OriginAirportID`, `Origin`, `OriginCityName`, `OriginCountry`, `OriginLocation`, and the same five fields with
  the `Dest` prefix;
- `Carrier`.

| Graph element | Comes from |
|---|---|
| `Flight` entity | each document (`id` = `FlightNum`) |
| `Airport` entity (156) | **derived**: the distinct values of `OriginAirportID` and `DestAirportID`. Its properties are the `Origin*` fields of documents where it is the origin, or the `Dest*` fields where it is the destination. |
| `Carrier` entity (4) | **derived**: the distinct values of `Carrier` |
| `(Flight)-[DepartsFrom]->(Airport)` | the same document: end A is the document itself, end B is `OriginAirportID` |
| `(Flight)-[ArrivesAt]->(Airport)` | the same document, end B is `DestAirportID` |
| `(Flight)-[OperatedBy]->(Carrier)` | the same document, end B is `Carrier` |

The target query is a one-stop connection from Frankfurt to Sydney under 1,500 in total, run directly on the sample
index:

```cypher
MATCH (a:Airport {id:'FRA'})<-[:DepartsFrom]-(f1:Flight)-[:ArrivesAt]->(hub:Airport)
      <-[:DepartsFrom]-(f2:Flight)-[:ArrivesAt]->(b:Airport {id:'SYD'})
WHERE f1.price + f2.price < 1500 RETURN *
```
(The sum of two prices needs expressions in `WHERE`, which the engine doesn't support yet. The first demo filters
each price on its own.)

## What exists today

| Fact (from the code) | What it means for F21 |
|---|---|
| A relationship has to be its own document, with fixed fields `entityA.id`, `entityB.id` and `direction` (`GlobalConstants.EdgeSchema`), stored **twice**, once per direction. `DiscreteEdgeConverter` treats end A as the side being expanded. | This is the gap. Event documents have neither the fields nor the duplicates. |
| The unipop schema is more general than that. `GraphEdgeSchema.End` takes **any id fields** (`Iterable<String> getIdFields()`), with redundant properties and routing for each end, and `getDirectionSchema()` is **optional**. `DualEdgeDirectionSearchAppender` already skips edges that have no direction field. | Edges stored once, with ends in arbitrary fields, fit the existing schema model. Only the JSON index provider and `GraphElementSchemaProviderJsonFactory` hard-code `entityA` / `entityB`. |
| `DiscreteEdgeConverter` already builds edges "without a document of their own (from redundant fields on a vertex)". | There is some support for a relationship stored as a field of the entity document. The spike checks how far it goes. |
| Redundant properties: an edge document can carry copies of its ends' properties, and the planner pushes filters on them down (`M1DfsRedundantPlanExtensionStrategy`). | This is how `Airport.city` can be read and filtered from `OriginCityName` without an airport document. |
| The index provider's `PartitionType` has `INDEX`, `CHILD` and `EMBEDDED`, and `MappingIndexType` has `STATIC`, `UNIFIED`, `TIME` and `NESTED`. | There's room for a new mapping kind, `event` / `derived`, in the same configuration. |
| **L6** ([KNOWN_ISSUES.md](KNOWN_ISSUES.md)): only the configured assembly's ontology can be initialised, loaded or queried. | Each event mapping is a new ontology, so L6 has to be fixed first (F21.1). |

## Design

### 1. Index provider: three new mapping kinds

The index provider JSON is the existing configuration that maps ontology types to indices. F21 adds fields to it;
existing providers keep working.

```jsonc
{
  "ontology": "Flights",
  "entities": [
    { "type": "Flight", "partition": "static", "mapping": "Index",
      "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "idField": "FlightNum",                                   // NEW: the default is the document _id / "id"
      "fields": { "price": "AvgTicketPrice", "delayMin": "FlightDelayMin", "cancelled": "Cancelled" } },  // NEW: ontology property -> source field
    { "type": "Airport", "mapping": "Derived",                  // NEW: no documents of its own
      "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "sides": [                                                // each place the entity's id appears
        { "idField": "OriginAirportID", "fields": { "name": "Origin", "city": "OriginCityName", "country": "OriginCountry", "location": "OriginLocation" } },
        { "idField": "DestAirportID",   "fields": { "name": "Dest",   "city": "DestCityName",   "country": "DestCountry",   "location": "DestLocation" } } ] },
    { "type": "Carrier", "mapping": "Derived",
      "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "sides": [ { "idField": "Carrier", "fields": { "name": "Carrier" } } ] }
  ],
  "relations": [
    { "type": "DepartsFrom", "mapping": "Field",                // NEW: the relationship is a field of end A's document
      "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "endA": { "type": "Flight",  "idField": "FlightNum" },
      "endB": { "type": "Airport", "idField": "OriginAirportID" } },
    { "type": "ArrivesAt",  "mapping": "Field", "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "endA": { "type": "Flight", "idField": "FlightNum" }, "endB": { "type": "Airport", "idField": "DestAirportID" } },
    { "type": "OperatedBy", "mapping": "Field", "props": { "values": ["opensearch_dashboards_sample_data_flights"] },
      "endA": { "type": "Flight", "idField": "FlightNum" }, "endB": { "type": "Carrier", "idField": "Carrier" } }
  ]
}
```

A fourth kind, `"mapping": "Event"`, covers a document that *is* a relationship between two entities and nothing
else. One example is a request log where `clientip` requested `url`; another is a span's parent link. It has
`endA.idField` and `endB.idField`, and properties from the document, but no entity of its own. It is the
two-ended version of `Field`.

### 2. Schema: one edge schema for each direction, over the same document

For each `Field` or `Event` relationship, `GraphElementSchemaProviderJsonFactory` produces **two `GraphEdgeSchema`s
on the same index, with no `DirectionSchema`**:
- **OUT** (expanding from end A): end A's id fields are `[endA.idField]`, end B's are `[endB.idField]`;
- **IN** (expanding from end B): the same two, swapped.

`getEdgeSchemas(vertexLabel, direction, label)` picks the right one. Expanding from Sydney over `DepartsFrom` (IN)
searches `OriginAirportID: SYD`. Expanding from a flight (OUT) reads `OriginAirportID` from the flight document
itself; when end A's document is the one already fetched, it doesn't need a second search. One stored document
answers both directions, which replaces the duplicated `.in` / `.out` documents.

Edge ids are `label:documentId`, the existing fallback in `DiscreteEdgeConverter.edgeId`.

### 3. Derived entities: vertices with no documents

A `Derived` entity is served by a new vertex controller, a sibling of `DiscreteVertexController`:

| Operation | OpenSearch request |
|---|---|
| Fetch by id (`hasId('SYD')`) | `bool.should` over the sides' `idField`s, with `size: 1` per side (or `collapse`). Properties come from the side that matched. |
| Search by property (`city = 'Sydney'`) | the filter is rewritten for each side (`OriginCityName: Sydney` OR `DestCityName: Sydney`), then a `terms` aggregation on each side's `idField` gives the distinct ids, merged across sides. Properties come from a `top_hits` (size 1) sub-aggregation. |
| Count (planner statistics) | a `cardinality` aggregation on each side's `idField`. This is an estimate, but the planner only needs estimates. |
| As the other end of an edge | the edge already carries the id. Properties come from the edge document's own side fields, which is the existing redundant-property mechanism, so they cost no extra request. |

The ids of a derived entity are the field values themselves (`SYD`, `OpenSearch-Air`).

### 4. Planner

- **Statistics.** A `Derived` entity's statistics come from cardinality aggregations, and an index's statistics come
  from its document counts, which is what the cost-based planner uses today.
- **Filters on derived properties.** These push down as filters on the side fields of whichever edge document is
  being searched, the way redundant properties work now.
- **Promise vertices.** These are the planner's id-only vertices, which it fetches later. A `Derived` vertex that is
  only reached by an edge and isn't filtered never needs fetching, because the edge has its id. This should come
  free with the existing promise-vertex handling, and F21.0 checks it.

### 5. What doesn't change

- The Cypher, V1, GraphQL and SPARQL front ends, and the Gremlin plan (F4).
- Loaded data with today's `entityA` / `entityB` layout keeps its own mapping kind. Event mappings are additive.
- Writes (F6) aren't affected. Event indices stay read-only to YANG-DB.

## F21.0 spike results (2026-11-29)

Test: [`FlightsEventIndexTraversalTest`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-unipop/src/test/java/com/yangdb/fuse/unipop/controller/discrete/FlightsEventIndexTraversalTest.java),
7 tests.

**What was tested.** 200 documents of the Dashboards flight sample, indexed **exactly as they ship**: one document
per flight, airports inline, no `type` field and no `entityA`/`entityB`/`direction`. A hand-built schema defines:
- `Flight` as one vertex per document;
- `DepartsFrom` and `ArrivesAt` as relationships stored once in the flight document. End A is `_id`, end B is the
  `OriginAirportID` / `DestAirportID` field, and `Application {endA, endB}` registers each schema for both
  directions;
- `Airport` with no documents of its own. Its `city` and `country` are redundant properties read from the flight's
  side fields.

Expected values are computed from the fixture.

**What works after four small engine fixes:**
- **flights by id**, with the conditions in either order;
- **flight to airport**, read from the document without a search;
- **airport to its departing flights**, one search on `OriginAirportID`;
- **two hops**, the connections at a flight's destination.

**What was already there.** `GraphEdgeSchema.Application` registers one schema from both ends, with the ends
swapped and the direction reversed. That is section 2's "one document, expandable from either end", already
implemented in unipop. `DiscreteTraversalTest` already used it for documents stored once (`FireSingular`) and for a
relationship read from an entity's own field (`hasCoin`).

**What broke, and was fixed:**

| # | Where | Problem | Fix |
|---|---|---|---|
| 1 | `DiscreteVertexConverter` | A document's label comes only from a `type` field matched against each schema's `has(T.label, …)` constraint. A schema matched any other way (here, `exists(FlightNum)`) crashed the converter (`get(0) on Nil`). | Schemas without a label constraint are skipped in that map. A document with no known type takes the label of the only vertex schema that maps to its index. |
| 2 | `ConstraintSearchAppender` | The schema constraint replaced the label condition only when the label was the *first* condition of a has-step. `has(label).has(id)` folds into one step and lost the id filter (Q22), while `has(id).has(label)` kept a label filter translated to a `type` term the documents can't match. | Every `T.label` condition is removed wherever it sits, because the schema constraints replace it. Type-field schemas still enforce the label through their own `has(T.label, …)` constraint. |
| 3 | `EdgeSourceRoutingSearchAppender` | Inverted check: it returned early when the other end *had* a vertex schema, and called `get(0)` on an empty list when it had none. The code was dead for Dragons and crashed for a derived end like `Airport`. | The check is the right way round. |
| 4 | `DiscreteEdgeConverter.createVertexProperties` | `getPartitionField().get()` on any index partitions. A static index has no partition field, and the exception was swallowed, so Airport → Flights returned nothing. | Only partitions that have a partition field are used. |

The existing unipop suite (170 tests, including `DiscreteTraversalTest`) passes with the four fixes.

**Not covered by the spike:**
- **The planner path.** Cypher through the ASG and the planner needs these schemas to come from an index-provider
  mapping, which is F21.2–F21.3. `GraphElementSchemaProviderJsonFactory` only generates `entityA` / `entityB`
  schemas today.
- **Starting a traversal at a derived entity**, for example `MATCH (a:Airport {id:'FRA'})`. That needs the vertex
  controller from section 3 (F21.4). In the spike, airports are reached through a flight.
- **Airport properties by id**, also F21.4. Today they come from the edge document's side fields only.

**Effect on the plan:** F21.3 is smaller than estimated. Its edge machinery exists, and the work is generating the
schemas. F21.4, derived entities as starting points, is now the largest piece.

## Steps

- [x] **F21.0 Spike** *(small–medium)*, done 2026-11-29; results above. Build the Flights schema by hand in a test: the two per-direction
  `GraphEdgeSchema`s with no `DirectionSchema`, plus the existing controllers. Load the sample file into a test
  index, unchanged, and run:
  - expanding from a flight to its origin (OUT);
  - expanding from an airport to its flights (IN);
  - a two-hop query.

  Record what breaks: end A being the expanded side, edge ids, promise vertices. That decides how much of section 2
  works as is.
- [x] **F21.1 Per-request ontology** *(medium)*, done 2026-11-29 (#229): fix **L6**. The ontology and index provider are resolved per query
  and per load, from the ontology's name, instead of from `assembly`. This is also a prerequisite of F14
  (multi-tenancy).
- [x] **F21.2 Index provider** *(small–medium)*, done 2026-11-30; `fields` renames and ids from `idField` followed (#241): `idField`, the `fields` map and the `Field` / `Event` / `Derived`
  mapping kinds. Validate them against the ontology and the live index mapping at `init`. With event mappings, `init`
  creates no indices, because they exist already.
- [x] **F21.3 `Field` and `Event` relationships** *(medium)*, done 2026-11-30. It also needed: the planner never starts at a `Derived` entity, and a `Derived` end is filtered in memory (`InMemoryConstraint`, including `id` as the element id): the per-direction edge schemas from section 2, the edge
  id, and reading end B from end A's document without a second search.
- [x] **F21.4 `Derived` entities** *(medium–large)*, done 2026-11-30 (`DerivedVertexSearch`; planner statistics for them are still the defaults): the vertex controller from section 3 (by id, by filter, counts)
  and planner statistics.
- [x] **F21.5 Flights showcase (S1) on the raw sample** *(small–medium)*: `examples/flights/` gets the index provider
  above. The e2e job installs the sample index, unchanged, and runs the flights queries. **Correctness check:** the
  same queries run on the reshaped copy that `examples/flights/load_flights.py` produces must return the same rows.
  Add the queries to the site and the playground.
  - Done 2026-11-30: the check passes (`flights_compare_check`, 11 queries, the fixture and the full sample), and
    the Flights example page has an in-place layout ("The index as it is").
- [x] **F21.6 Traces showcase (S2)** *(medium)*, done 2026-11-30 as `examples/otel` (span → parent span is a `Field` relationship between two `Event` entities; it needed one engine fix, `canDoWithoutQuery`):
  - **Model:** `(Span)-[ChildOf]->(Span)` as a `Field` relationship (`parentSpanId` → `spanId`), `Service` and
    `Trace` as `Derived` entities, and `(Service)-[Calls]->(Service)` as an `Event` relationship from the service
    map index.
  - **Depth:** deeper call chains wait for F2.
- **F21.7 Docs**: moved to ROADMAP F32, a mapping assistant for existing indices (suggestions, checks before
  registering, recommendations, a CLI and a site page). The "Map your existing indices" guide is written around it
  (F32.5). The mapping reference is in [IndexProvider.md](../info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120).

## Risks and open questions

| Risk | Mitigation |
|---|---|
| End A being the expanded side is assumed in more places than `DiscreteEdgeConverter` | F21.0 finds them before the design is final. |
| A derived entity's properties differ between documents (3 of the sample's 156 airports do) | Return the first value found (`top_hits` size 1), and document it. Filters match any document. |
| Searching a derived entity by property needs aggregations, not a plain search, so paging and deep result sets work differently | Cap the number of aggregated ids per step, the same way bulk steps are capped now, and tell the user when the cap is hit. |
| A huge number of distinct values (e.g. a derived `ClientIP`) | Rely on the planner: a selective filter on the event index comes first. The cardinality estimate warns about the rest. |
| Field types differ between sides, or `keyword` vs `text` | Validate at `init` (F21.2) and use `.keyword` subfields automatically, as `ExactIndexingSchema` does now. |
| L6's fix affects the whole engine | F21.1 is its own step with its own tests. The Dragons e2e suite must stay green. |
