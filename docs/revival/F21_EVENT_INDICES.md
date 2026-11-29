# F21: Map event indices directly (design note)

Status: **draft, waiting for the maintainer's go-ahead** (2026-11-28). Roadmap: [ROADMAP.md, Phase 9, F21](ROADMAP.md).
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

## Steps

- [ ] **F21.0 Spike** *(small–medium)*. Build the Flights schema by hand in a test: the two per-direction
  `GraphEdgeSchema`s with no `DirectionSchema`, plus the existing controllers. Load the sample file into a test
  index, unchanged, and run:
  - expanding from a flight to its origin (OUT);
  - expanding from an airport to its flights (IN);
  - a two-hop query.

  Record what breaks: end A being the expanded side, edge ids, promise vertices. That decides how much of section 2
  works as is.
- [ ] **F21.1 Per-request ontology** *(medium)*: fix **L6**. The ontology and index provider are resolved per query
  and per load, from the ontology's name, instead of from `assembly`. This is also a prerequisite of F14
  (multi-tenancy).
- [ ] **F21.2 Index provider** *(small–medium)*: `idField`, the `fields` map and the `Field` / `Event` / `Derived`
  mapping kinds. Validate them against the ontology and the live index mapping at `init`. With event mappings, `init`
  creates no indices, because they exist already.
- [ ] **F21.3 `Field` and `Event` relationships** *(medium)*: the per-direction edge schemas from section 2, the edge
  id, and reading end B from end A's document without a second search.
- [ ] **F21.4 `Derived` entities** *(medium–large)*: the vertex controller from section 3 (by id, by filter, counts)
  and planner statistics.
- [ ] **F21.5 Flights showcase (S1) on the raw sample** *(small–medium)*: `examples/flights/` gets the index provider
  above. The e2e job installs the sample index, unchanged, and runs the flights queries. **Correctness check:** the
  same queries run on the reshaped copy that `examples/flights/load_flights.py` produces must return the same rows.
  Add the queries to the site and the playground.
- [ ] **F21.6 Traces showcase (S2)** *(medium)*:
  - **Model:** `(Span)-[ChildOf]->(Span)` as a `Field` relationship (`parentSpanId` → `spanId`), `Service` and
    `Trace` as `Derived` entities, and `(Service)-[Calls]->(Service)` as an `Event` relationship from the service
    map index.
  - **Depth:** deeper call chains wait for F2.
- [ ] **F21.7 Docs** *(small)*: a "Map your existing indices" page with the flights example and the mapping
  reference. F20 can generate these mappings later.

## Risks and open questions

| Risk | Mitigation |
|---|---|
| End A being the expanded side is assumed in more places than `DiscreteEdgeConverter` | F21.0 finds them before the design is final. |
| A derived entity's properties differ between documents (3 of the sample's 156 airports do) | Return the first value found (`top_hits` size 1), and document it. Filters match any document. |
| Searching a derived entity by property needs aggregations, not a plain search, so paging and deep result sets work differently | Cap the number of aggregated ids per step, the same way bulk steps are capped now, and tell the user when the cap is hit. |
| A huge number of distinct values (e.g. a derived `ClientIP`) | Rely on the planner: a selective filter on the event index comes first. The cardinality estimate warns about the rest. |
| Field types differ between sides, or `keyword` vs `text` | Validate at `init` (F21.2) and use `.keyword` subfields automatically, as `ExactIndexingSchema` does now. |
| L6's fix affects the whole engine | F21.1 is its own step with its own tests. The Dragons e2e suite must stay green. |
