# fuse-dv-core

`fuse-dv-core` is the engine's main implementation. It provides:
- the drivers that run a query's lifecycle;
- the cursors that produce each result shape;
- the physical schema, built from the ontology and the index provider;
- index creation and data loading;
- the stores that keep queries and node status in OpenSearch.

Maven artifact: `com.yangdb:fuse-dv-core`.
Architecture layer: L4. It depends on `fuse-model`, `fuse-core`, `fuse-opensearch-client` and `fuse-dv-unipop`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Drivers** (`core/driver`):
  - `StandardQueryDriver` runs the planner when a query resource is created.
  - `StandardCursorDriver` translates the plan into a traversal when a cursor is created. It also opens a Point in
    Time for consistent cursors.
  - `StandardPageDriver` runs the traversal when a page is requested.
- **Cursors** (`executor/cursor/discrete`): one class per cursor type, bound in `CursorsModule`. Each one reads the
  traversal's results and builds its own result shape.

  | Cursor type | Class |
  |---|---|
  | `forwardPaths` (the default) | `ForwardOnlyPathsTraversalCursor` |
  | `paths` | `PathsTraversalCursor` |
  | `graph` | `GraphTraversalCursor` |
  | `count` | `CountTraversalCursor` |
  | `csv` | `CsvTraversalCursor` |
  | `findPaths` | `FindPathsTraversalCursor` |
  | `graphHierarchy`, `hierarchyFlatten` | the hierarchy cursors |
  | `projection` | `IndexProjectionCursor`: saves results into the `projection` index, up to 4 bulk writes in flight (`fuse.projection.bulk.inFlight`, `ParallelBulks`) |
  | `inner` | `InnerQueryCursor` |
- **Saved results** (`executor/projection`): `ProjectionReader` pages saved (projected) results back with
  `search_after`, and `ProjectionAggregator` aggregates them. They serve `GET /fuse/query/:id/projection[/aggregate]`.
- **Physical schema** (`executor/ontology/schema`): `GraphElementSchemaProviderJsonFactory` combines an ontology with
  its `IndexProvider` into the `GraphElementSchemaProvider` that the unipop layer reads. That provider records which
  index stores each type, each edge's two ends, and the redundant fields.
- **Index creation and loading** (`executor/ontology/schema/load`):
  - `DefaultGraphInitiator` creates the templates and indices, with `ElasticIndexProviderMappingFactory`.
  - `IndexProviderBasedGraphLoader` loads JSON graphs.
  - `IndexProviderBasedCSVLoader` and `CSVTransformer` load CSV files.
  - Each relationship is written twice, once per direction.
- **OpenSearch access** (`executor/opensearch`): `ClientProvider` builds the REST bridge client from the
  configuration. `LoggingClient` and `TimeoutClientAdvisor` wrap it to log calls and enforce time limits.
- **Stores** (`executor/resource`): `PersistentResourceStore` keeps stored queries in the `fuse_system` index, and
  `PersistantNodeStatusResource` keeps service-node heartbeats in `fuse_node_info`.
- **Wiring:** `ExecutorModule` binds the drivers, the client, the resource store, the schema providers and the graph
  provider (`M1ElasticUniGraphProvider`).

## How it fits the architecture

It sits in the middle of the `fuse-dv` group:
- **Above it:** `fuse-dv-asg`, `-gta` and `-epb` build on its schema providers and its OpenSearch client.
- **Below it:** `fuse-dv-unipop` runs the traversals.
- **Callers:** `fuse-service` reaches it through the `fuse-core` driver interfaces, and the `/fuse/load` and
  `/fuse/catalog` routes use its loaders and schema providers.

## Inside

| Package (`com.yangdb.fuse`) | Contents |
|---|---|
| `core.driver` | the standard query, cursor and page drivers |
| `executor.cursor`, `executor.cursor.discrete` | the cursors |
| `executor.projection` | reading and aggregating saved results |
| `executor.ontology.schema`, `.schema.load` | the physical-schema factory, index creation, the JSON and CSV loaders |
| `executor.opensearch`, `executor.opensearch.logging` | client provider, mapping factory, logging and timeout wrappers |
| `executor.resource` | persistent query and node-status stores |
| `executor.modules` | `CursorsModule` and the other Guice modules |
| `executor` | `ExecutorModule`, `CursorBindingModule` |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-core -am test
```

The integration tests run inside `TestSuiteIndexProviderSuite`, against one embedded OpenSearch node shared by the
suite. They include the mapping, loader and Point in Time tests. The suite refuses to reuse an OpenSearch that is
already running on its port, so stop local stacks first, or choose other ports with `-Dfuse.test.http.port` and
`-Dfuse.test.transport.port`.

## See also

- [The life of a query: how the data is stored](../../docs/tutorial/architecture/query-lifecycle.md)
- [IndexProvider](../../docs/info/components/IndexProvider.md)
