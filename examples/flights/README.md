# Flights showcase (prototype)

A graph over OpenSearch's sample flight data (`opensearch_dashboards_sample_data_flights`): 13,059 flights between
156 airports, flown by 4 carriers. The data is preinstalled on playground.opensearch.org and one click away under
"Add sample data" in any OpenSearch Dashboards. See ROADMAP S1.

```
(Airport)<-[DepartsFrom]-(Flight)-[ArrivesAt]->(Airport)      (Flight)-[OperatedBy]->(Carrier)
(Airport)-[Route {flights, minPrice, avgPrice, distanceKm}]->(Airport)
```

**Interactive page:** [the Flights example](https://yang-db.github.io/yang-db/examples/flights/) shows how one sample
document becomes entities and relationships, the schema and indices, live queries and a projection walkthrough. Without
an engine it shows recorded results. Source: [docs/examples/flights](../../docs/examples/flights/index.html); from a
clone, open [tutorial.html](tutorial.html).

| File | What it is |
|---|---|
| `ontology/Flights.json` | The ontology. |
| `tutorial.html` | Opens the interactive page from a clone. |
| `load_flights.py` | Reshapes the sample data into entities and relationships and loads them through YANG-DB's load API. It reads the sample file Dashboards ships, or with `--from-index`, a cluster's sample index. `--csv-dir` also writes the reshaped CSV files. |

## Querying the sample as it is (since 0.12.0)

`event/` maps the **unchanged** sample index with the `Event` / `Derived` / `Field` mappings
([IndexProvider.md](../../docs/info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)):
`Flight` is one vertex per document, `Airport` and `Carrier` are derived from `OriginAirportID` / `DestAirportID` /
`Carrier`, and the airports' city and country come from each flight's side fields. The Docker e2e suite indexes the
200-flight fixture as it ships and checks these Cypher queries on every pull request:

| Query | Rows |
|---|---|
| `MATCH (f:Flight) RETURN *` | 200 flights |
| `MATCH (f:Flight)-[o:OperatedBy]->(c:Carrier) RETURN *` | 200 |
| `MATCH (f:Flight {Carrier: 'Logstash Airways'})-[d:DepartsFrom]->(a:Airport) RETURN *` | 56 |
| `MATCH (f:Flight)-[d:DepartsFrom]->(a:Airport {id: 'AICM'}) RETURN *` | 8 |
| `MATCH (c:Carrier) RETURN *` (starts at a derived entity) | 4 carriers |
| `MATCH (f:Flight {id: '9HY9SWR'})-[d:DepartsFrom]->(a:Airport) RETURN *` (id from `FlightNum`; the documents have generated `_id`s) | 1 |
| `MATCH (f:Flight) WHERE f.price > 570 RETURN *` (`price` is `AvgTicketPrice`) | flights above the median price |
| `MATCH (a:Airport {city: ...}) RETURN *` (starts at a derived entity) | the city's airports |

## Status

- **Reshaping works.** The 13,059 flights become 156 airports, 4 carriers, 13,059 flights, 3 × 13,059 flight
  relationships and 5,457 routes. The sample also has 602 flights from an airport to itself; they get no route.
- **Loading works from 0.12.0** (F21.1 fixed L6, the engine's one-ontology limit). Flights loads next to Dragons in
  the same engine, and the Docker e2e suite loads the 200-flight fixture and queries it with Cypher on every pull
  request. Earlier releases can only load it into an engine started with `assembly = Flights`.
  `python3 load_flights.py --sample-file ../../fuse-dv/fuse-dv-unipop/src/test/resources/flights/flights-sample-200.ndjson --reset`
  loads the fixture; without `--sample-file` it downloads the full sample (13,059 flights).
- **This loader is the stopgap.** The goal is F21 ([F21_EVENT_INDICES.md](../../docs/revival/F21_EVENT_INDICES.md)):
  query the sample index as it is, with no copy. The reshaped data stays useful as F21's correctness check, because
  the same queries must return the same rows on both.
