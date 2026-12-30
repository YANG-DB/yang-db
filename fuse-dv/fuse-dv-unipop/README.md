# fuse-dv-unipop

`fuse-dv-unipop` is the **OpenSearch backend for unipop**. It turns the steps of a Gremlin traversal into OpenSearch
searches, and turns the hits back into vertices and edges. This is where graph traversal becomes search requests.

Maven artifact: `com.yangdb:fuse-dv-unipop`.
Architecture layer: L3. It depends on `fuse-model`, `fuse-core`, `fuse-geojson` and `unipop-core`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **The graph.** `unipop/structure/FuseUniGraph` is the `UniGraph` that every traversal runs on, wired with the
  controllers below.
- **Controllers** (`controller/discrete`). Each handles a batch of traversers with as few searches as possible:
  - `DiscreteElementVertexController` finds start vertices;
  - `DiscreteVertexController` finds edges from a batch of vertices;
  - `DiscreteVertexFilterController` fetches and filters the vertices at the far end;
  - `DiscreteElementReduceController` counts.

  The older "promise" family of controllers was removed in 0.23.0 (Q110); `controller/promise` keeps a few shared
  helpers.
- **Search building** (`controller/common/appender`, `controller/search`). A chain of *search appenders* fills a
  `SearchBuilder`:
  - some pick the indices and partitions from the physical schema;
  - some set the size and routing;
  - `ConstraintSearchAppender` turns Gremlin predicates into an OpenSearch bool query (`QueryBuilder`);
  - `EdgeBulkSearchAppender` limits a search to the current batch of vertex ids.
- **Reading results** (`controller/utils`, `converter`):
  - `SearchHitScrollIterable` reads the hits. It sends a plain search first, continues with a scroll only if there is
    more than one page, and pages with `search_after` on a Point in Time for consistent cursors.
  - `DiscreteVertexConverter` and `DiscreteEdgeConverter` build the graph elements.
- **The physical-schema model** (`schemaProviders`): `GraphElementSchemaProvider`, `GraphVertexSchema`,
  `GraphEdgeSchema`, and index partitions, including time-based ones. `fuse-dv-core` fills it from the ontology and
  the index provider.
- **TinkerPop strategies.** `process/traversal/strategy/FuseStandardStrategyProvider` replaces TinkerPop's standard
  steps with the batched unipop steps.

## How it fits the architecture

```
fuse-dv-gta ── traversal ──> unipop-core (steps) ──> fuse-dv-unipop (controllers -> SearchBuilder)
                                                           │
                                       fuse-opensearch-client ──> OpenSearch
```

`fuse-dv-core` builds the graph through `M1ElasticUniGraphProvider` and runs the traversal from its cursors.

## Inside

| Package (`com.yangdb.fuse.unipop`) | Contents |
|---|---|
| `structure` | `FuseUniGraph`, and the discrete and promise element types |
| `controller.discrete` | the controllers |
| `controller.common.appender`, `controller.search` | search appenders, `SearchBuilder`, `QueryBuilder`, sort order |
| `controller.utils`, `converter` | hit iteration (scroll and PIT), hit → element converters |
| `schemaProviders`, `schemaProviders.indexPartitions` | the physical-schema model |
| `process`, `step`, `predicates` | TinkerPop strategies, custom steps, predicates |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-unipop -am test
```

- This module decides how many requests a query sends to OpenSearch. Check a change here with
  [benchmarks/engine](../../benchmarks/engine), which counts operations per query, and with `benchmarks/engine/snapshot.py`,
  which confirms the responses didn't change.
- To see the exact requests, turn on OpenSearch's search slow log.
