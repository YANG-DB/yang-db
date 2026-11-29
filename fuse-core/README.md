# fuse-core

`fuse-core` is the engine's **dispatcher layer**. It defines the query lifecycle and the contracts (interfaces and
base classes) that the `fuse-dv-*` modules implement. It also provides the ontology providers, the resource store and
the Guice plumbing.

Maven artifact: `com.yangdb:fuse-core`.
Architecture layer: L2. It depends on `fuse-model`, `fuse-extension-api`, `fuse-geojson` and
`fuse-opensearch-client`.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **The query lifecycle.**
  - `QueryDriverBase.create` runs the steps in order: transform (text or V1 → ASG), rewrite, validate, plan. It then
    opens a cursor and fetches the first page, if the request asks for them.
  - The same class implements `run`, `explain`, `profile`, `findPath` and `getNeighbors`.
  - `CursorDriverBase` and `PageDriverBase` are the cursor and page halves of the lifecycle.
- **Contracts for the engine:**
  - planner: `PlanSearcher`, `PlanExtensionStrategy`, `PlanPruneStrategy`, `PlanSelector`, `CostEstimator`;
  - plan → traversal translator: `PlanTraversalTranslator`;
  - cursor factories: `CursorFactory`, `CompositeCursorFactory`.
- **Schemas at runtime:** `DirectoryOntologyProvider` and `DirectoryIndexProvider` load every ontology and index
  provider from the configured directories.
- **Resources:** stored queries, cursors and pages, each addressed by URL. The resource store is in
  `dispatcher/resource/store`.
- **Paging state:** scroll provisioning, and Point in Time contexts for consistent cursors, in
  `dispatcher/provision/PointInTimes`.
- **V1 → ASG:** `QueryToAsgTransformer` and `QueryToCompositeAsgTransformer`.
- **Schema importers:** SQL DDL → ontology (jOOQ, `dispatcher/query/sql`) and OWL/RDF → ontology
  (`dispatcher/query/rdf`).
- **Guice plumbing:**
  - `ModuleBase`, a module that activates only when the configuration lists it;
  - `CoreDispatcherModule`;
  - logging decorators for the main interfaces.
- **A Java REST client for the service:** `client/FuseClient` and `BaseFuseClient`.

## How it fits the architecture

```
fuse-service ──> fuse-asg, fuse-dv-* ──> fuse-core ──> fuse-model, fuse-extension-api,
                                                       fuse-geojson, fuse-opensearch-client
```

Most of `fuse-core` is interfaces and base classes; the implementations are in the `fuse-dv-*` modules. The REST
layer (`fuse-service`) calls the drivers defined here and doesn't need to know which planner, translator or backend is
configured. Configuration chooses those by class name; see
[Configuration](../docs/tutorial/architecture/modules.md#configuration-how-the-pieces-are-chosen-at-runtime).

## Inside

Packages are under `com.yangdb.fuse`:

| Package | Contents |
|---|---|
| `dispatcher.driver` | `QueryDriverBase`, `CursorDriverBase`, `PageDriverBase`, the driver interfaces |
| `dispatcher.asg` | V1 → ASG transformers |
| `dispatcher.epb`, `dispatcher.gta` | the planner and translator SPIs |
| `dispatcher.cursor` | `CursorFactory`, `CompositeCursorFactory`, the cursor interfaces |
| `dispatcher.ontology` | the ontology and index-provider providers (directory-based, in-memory) |
| `dispatcher.resource`, `dispatcher.resource.store` | query, cursor and page resources, and their store |
| `dispatcher.provision` | scroll and Point in Time provisioning per cursor |
| `dispatcher.query.sql`, `dispatcher.query.rdf` | SQL DDL and OWL importers |
| `dispatcher.validation`, `dispatcher.descriptors`, `dispatcher.logging`, `dispatcher.decorators` | validation interface, text descriptors of queries and plans, logging decorators |
| `dispatcher.modules` | `ModuleBase`, `CoreDispatcherModule` |
| `client` | `FuseClient`, a Java client for the REST API |

## Working on it

```bash
mvn -pl fuse-core -am test
```

- The main jar is the plain module jar. A self-contained (shaded) jar is also published as `fuse-core-<version>-all.jar`,
  for applications that embed the engine.
- A change to a contract here usually needs a matching change in the `fuse-dv-*` implementation.

## See also

- [The life of a query](../docs/tutorial/architecture/query-lifecycle.md)
- [Execution planner](../docs/info/components/execution_planner.md)
