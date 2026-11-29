# fuse-dv-stat

`fuse-dv-stat` is an offline **statistics calculator**. It computes histograms of field values in the graph's
indices and stores them in a `stat` index. The planner's statistics-based cost estimators can then read that index.

Maven artifact: `com.yangdb:fuse-dv-stat`.
Architecture layer: L1. It depends only on `fuse-opensearch-client`; `fuse-test-framework` is used by its tests.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Computing histograms.** `StatCalculator` (it has its own `main`) reads a statistics configuration that lists the
  indices, types, fields and bucket kinds to compute: numeric, string, term, manual, dynamic and composite. It runs
  OpenSearch aggregations to compute the buckets.
- **Storing them.** The results go into the statistics index, using the mapping in
  `src/main/resources/elasticStatMapping.json`.
- **The statistics model** (`stat/model`): histograms, buckets, configurations and results. The planner's statistics
  configuration (`StatConfig` and `StatUtil` in `fuse-dv-epb`) reads the same model.

## How it fits the architecture

```
graph indices ──> fuse-dv-stat (offline job) ──> stat index ──> fuse-dv-epb statistics providers ──> plan costs
```

The shipped Dragons configuration costs plans with live count queries (`CountCostEstimator`, with
`NoStatsProvider`), so a default installation never runs this module. Run it only if you configure a
statistics-based estimator, and re-run it when the data's distribution changes.

## Inside

| Package (`com.yangdb.fuse.stat`) | Contents |
|---|---|
| (root) | `StatCalculator`, the entry point |
| `model.histogram`, `model.bucket`, `model.configuration`, `model.result`, `model.enums` | the statistics model |
| `configuration`, `util` | loading the configuration, helpers |
| `es.client`, `es.populator`, `es.providers` | the OpenSearch client (over the REST bridge), and writing results |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-stat -am test
```

The client settings are in `statistics.properties`. Hosts and the HTTP port are set there; the old transport-port
keys still work and are mapped to the HTTP port (see [fuse-opensearch-client](../../fuse-opensearch-client)).
