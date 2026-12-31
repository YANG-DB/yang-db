# Flights showcase

A graph over OpenSearch's sample flight data (`opensearch_dashboards_sample_data_flights`): 13,059 flights between
156 airports, flown by 4 carriers. The data is preinstalled on playground.opensearch.org and one click away under
"Add sample data" in any OpenSearch Dashboards. See ROADMAP S1.

```
(Airport)<-[DepartsFrom]-(Flight)-[ArrivesAt]->(Airport)      (Flight)-[OperatedBy]->(Carrier)
(Airport)-[Route {flights, minPrice, avgPrice, distanceKm}]->(Airport)
```

**Interactive page:** [the Flights example](https://yang-db.github.io/yang-db/examples/flights/) has both layouts, with a
switch: the reshaped copy and the sample index as it is (`?layout=inplace`). It shows how one sample document becomes
entities and relationships, or which of its fields make which part of the graph, the schema and indices, live queries and a projection walkthrough. Without
an engine it shows recorded results. Source: [docs/examples/flights](../../docs/examples/flights/index.html); from a
clone, open [tutorial.html](tutorial.html).

| File | What it is |
|---|---|
| `ontology/Flights.json` | The ontology. |
| `tutorial.html` | Opens the interactive page from a clone. |
| `load_flights.py` | Reshapes the sample data into entities and relationships and loads them through YANG-DB's load API. It reads the sample file Dashboards ships, or with `--from-index`, a cluster's sample index. `--csv-dir` also writes the reshaped CSV files. With `--in-place` it reshapes nothing: it registers `event/` over the sample index, and creates that index first, as Dashboards does, if it is missing. |
| `event/FlightEvents.json`, `event/FlightEvents-indexProvider.json` | The same graph over the sample index as it is (below). |
| `materialized/` | Entities computed from the flights by OpenSearch transforms (below). |

## Querying the sample as it is (since 0.12.0)

`event/` maps the **unchanged** sample index, `opensearch_dashboards_sample_data_flights`, with the `Event` /
`Derived` / `Field` mappings
([IndexProvider.md](../../docs/info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)):
`Flight` is one vertex per document, `Airport` and `Carrier` are derived from `OriginAirportID` / `DestAirportID` /
`Carrier`, and the airports' name, city, country, region and location come from each flight's side fields.

```
python3 load_flights.py --in-place          # after "Add sample data", only registers the mapping
```

The registered pair survives a restart of the same engine container (the index provider since 0.21).
A new container does not have it: run the command again.

FlightEvents uses **the same names as Flights** (types, relationships and properties: `price` is `AvgTicketPrice`,
`delayType` is `FlightDelayType`, a carrier's id is its name), so a query written for one runs on the other. Only
`Route` is missing in place: it is computed from all the flights between two airports, which a mapping can't do.

**Same rows on both layouts (ROADMAP F21.5).** The Docker e2e suite loads the same 200 flights both ways and runs
the example page's queries, and a few more, on each: every query must return the same rows (the same entities under
the same tags, and the same relationship ends). It also checks these on the sample as it is:

| Query | Rows |
|---|---|
| `MATCH (f:Flight) RETURN *` | 200 flights |
| `MATCH (f:Flight)-[o:OperatedBy]->(c:Carrier) RETURN *` | 200 |
| `MATCH (f:Flight)-[o:OperatedBy]->(c:Carrier {id: 'Logstash Airways'}) RETURN *` | 56 |
| `MATCH (f:Flight)-[d:DepartsFrom]->(a:Airport {id: 'AICM'}) RETURN *` | 8 |
| `MATCH (c:Carrier) RETURN *` (starts at a derived entity) | 4 carriers |
| `MATCH (f:Flight {id: '9HY9SWR'})-[d:DepartsFrom]->(a:Airport) RETURN *` (id from `FlightNum`; the documents have generated `_id`s) | 1 |
| `MATCH (f:Flight) WHERE f.price > 570 RETURN *` (`price` is `AvgTicketPrice`) | flights above the median price |
| `MATCH (a:Airport {city: ...}) RETURN *` (starts at a derived entity) | the city's airports |

## Business entities built from the flights

`materialized/` keeps three entities as indices of their own, built from the sample index by OpenSearch transforms, and
queries them next to the flights (ontology `FlightSummaries`): `Carrier` and `Route` with their number of flights and
average price, and `Shift`, a carrier's flights in one 6-hour window. The script runs the transforms. The engine can do it
instead, from the `materialized` blocks in `FlightSummaries-indexProvider.json`
([how](../../docs/info/components/IndexProvider.md#materialized-entities)): then run `materialize.py register`, not `build`.

```
python3 materialized/materialize.py            # build the indices and register the graph (takes up to a few minutes)
python3 materialized/materialize.py refresh    # after the flights changed
python3 materialized/materialize.py drop       # delete the three indices, not the flights
```

```cypher
MATCH (c:Carrier)<-[o:ShiftOf]-(s:Shift) WHERE c.flights > 50 RETURN *
MATCH (a:Airport {id: 'AICM'})<-[x:RouteFrom]-(r:Route)-[y:RouteTo]->(b:Airport) RETURN *
```

What a refresh does and doesn't do, and why: [F51_3_MATERIALIZED_ENTITIES.md](../../docs/revival/F51_3_MATERIALIZED_ENTITIES.md).

## Status

- **Reshaping works.** The 13,059 flights become 156 airports, 4 carriers, 13,059 flights, 3 × 13,059 flight
  relationships and 5,457 routes. The sample also has 602 flights from an airport to itself; they get no route.
- **Loading works from 0.12.0** (F21.1 fixed L6, the engine's one-ontology limit). Flights loads next to Dragons in
  the same engine, and the Docker e2e suite loads the 200-flight fixture and queries it with Cypher on every pull
  request. Earlier releases can only load it into an engine started with `assembly = Flights`.
  `python3 load_flights.py --sample-file ../../fuse-dv/fuse-dv-unipop/src/test/resources/flights/flights-sample-200.ndjson --reset`
  loads the fixture; without `--sample-file` it downloads the full sample (13,059 flights).
- **In place works from 0.12.0** (F21, [F21_EVENT_INDICES.md](../../docs/revival/F21_EVENT_INDICES.md)): the sample
  index is queried as it is, with no copy, and returns the same rows as the reshaped copy. The reshaping loader stays
  for `Route` and as the correctness check.
