# Flights showcase (prototype)

A graph over OpenSearch's sample flight data (`opensearch_dashboards_sample_data_flights`): 13,059 flights between
156 airports, flown by 4 carriers. The data is preinstalled on playground.opensearch.org and one click away under
"Add sample data" in any OpenSearch Dashboards. See ROADMAP S1.

```
(Airport)<-[DepartsFrom]-(Flight)-[ArrivesAt]->(Airport)      (Flight)-[OperatedBy]->(Carrier)
(Airport)-[Route {flights, minPrice, avgPrice, distanceKm}]->(Airport)
```

| File | What it is |
|---|---|
| `ontology/Flights.json` | The ontology. |
| `load_flights.py` | Reshapes the sample data into entities and relationships and loads them through YANG-DB's load API. It reads the sample file Dashboards ships, or with `--from-index`, a cluster's sample index. `--csv-dir` also writes the reshaped CSV files. |

## Status

- **Reshaping works.** The 13,059 flights become 156 airports, 4 carriers, 13,059 flights, 3 × 13,059 flight
  relationships and 5,457 routes. The sample also has 602 flights from an airport to itself; they get no route.
- **Loading is blocked by L6** ([KNOWN_ISSUES.md](../../docs/revival/KNOWN_ISSUES.md)). The engine only initialises,
  loads and queries the ontology of its configured assembly (Dragons in the image), so a second ontology can't be
  loaded into the same engine. Until F21.1 fixes that, the load needs an engine started with `assembly = Flights`.
- **This loader is the stopgap.** The goal is F21 ([F21_EVENT_INDICES.md](../../docs/revival/F21_EVENT_INDICES.md)):
  query the sample index as it is, with no copy. The reshaped data stays useful as F21's correctness check, because
  the same queries must return the same rows on both.
