# The modules

[← Architecture tutorial](README.md) · next: [The life of a query](query-lifecycle.md)

YANG-DB is a Maven reactor of about 20 modules and ~1,280 main Java files. This page says what each module is for,
which classes to read first, and how the modules depend on each other. Paths are relative to the repository root;
every Java package starts with `com.yangdb.fuse` unless shown otherwise. Each module also has a `README.md` in its
folder, linked from its section below: purpose, responsibilities, where it fits, its packages, and how to build and
test it.

## The big picture

```mermaid
flowchart TB
    subgraph run["Runtime: what the server runs"]
        service["fuse-service<br/>REST server, controllers"]
        ext["extensions/graphql<br/>extensions/mapping<br/>examples/dragons/ext<br/>(plugins)"]
    end
    mcp["fuse-mcp<br/>MCP server for agents<br/>(REST client, own process)"]
    subgraph front["Query front end"]
        asg["fuse-asg<br/>Cypher/SPARQL → ASG,<br/>rewrite + validation"]
        dvasg["fuse-dv-asg<br/>schema-aware ASG rewrites"]
    end
    subgraph plan["Planning and translation"]
        epb["fuse-dv-epb<br/>cost-based planner"]
        gta["fuse-dv-gta<br/>plan → Gremlin traversal"]
    end
    subgraph exec["Execution over OpenSearch"]
        dvcore["fuse-dv-core<br/>drivers, cursors, schema, loaders"]
        dvunipop["fuse-dv-unipop<br/>Gremlin steps → OpenSearch searches"]
        unipop["unipop-core<br/>TinkerPop graph over controllers"]
        client["fuse-opensearch-client<br/>REST bridge"]
    end
    subgraph base["Foundations"]
        core["fuse-core<br/>contracts, query lifecycle, providers"]
        api["fuse-extension-api<br/>plugin SPI"]
        model["fuse-model<br/>ontology, V1, ASG, plans, results"]
    end
    service --> asg & dvasg & epb & gta & dvcore
    ext --> service
    asg --> core
    dvasg --> asg & dvcore
    epb --> dvcore & dvasg
    gta --> dvcore
    dvcore --> dvunipop --> unipop
    dvcore --> client
    dvunipop --> core
    core --> api --> model
    core --> client
    mcp -. HTTP .-> service
```

Arrows point from a module to what it depends on (compile scope, simplified). The layering, bottom to top:

| Layer | Modules |
|---|---|
| L0, no in-repo dependencies | [`unipop-core`](https://github.com/YANG-DB/yang-db/blob/main/unipop-core/README.md), [`fuse-geojson`](https://github.com/YANG-DB/yang-db/blob/main/fuse-geojson/README.md), [`fuse-opensearch-client`](https://github.com/YANG-DB/yang-db/blob/main/fuse-opensearch-client/README.md), [`fuse-model`](https://github.com/YANG-DB/yang-db/blob/main/fuse-model/README.md) |
| L1 | [`fuse-extension-api`](https://github.com/YANG-DB/yang-db/blob/main/fuse-extension-api/README.md) → model · [`fuse-test-framework`](https://github.com/YANG-DB/yang-db/blob/main/fuse-test/fuse-test-framework/README.md) → client, model · [`fuse-dv-stat`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-stat/README.md) → client |
| L2 | [`fuse-core`](https://github.com/YANG-DB/yang-db/blob/main/fuse-core/README.md) → model, extension-api, geojson, client |
| L3 | [`fuse-asg`](https://github.com/YANG-DB/yang-db/blob/main/fuse-asg/README.md) → model, core · [`fuse-dv-unipop`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-unipop/README.md) → geojson, unipop-core, model, core |
| L4 | [`fuse-dv-core`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-core/README.md) → model, core, client, dv-unipop |
| L5 | [`fuse-dv-asg`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-asg/README.md) → …, dv-core, asg · [`fuse-dv-gta`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-gta/README.md) → …, dv-core |
| L6 | [`fuse-dv-epb`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-epb/README.md) → …, dv-asg, dv-core, dv-stat |
| L7 | [`fuse-service`](https://github.com/YANG-DB/yang-db/blob/main/fuse-service/README.md) → asg, dv-asg, core, extension-api, dv-epb, dv-core, dv-gta |
| L8 | [`extensions/graphql`](https://github.com/YANG-DB/yang-db/blob/main/extensions/graphql/README.md), [`extensions/mapping`](https://github.com/YANG-DB/yang-db/blob/main/extensions/mapping/README.md), `examples/dragons/ext` → service and below |
| L9 | [`distribution`](https://github.com/YANG-DB/yang-db/blob/main/distribution/README.md) → everything (packaging only) |
| Outside the layers | [`fuse-mcp`](https://github.com/YANG-DB/yang-db/blob/main/fuse-mcp/README.md) → no in-repo module; it calls `fuse-service` over HTTP |

### The layers are a contract

This table is the project's dependency rule, and reviews check changes against it:

- A module depends only on modules in lower layers, in its `pom.xml` and in its imports. Within a layer, modules
  don't depend on each other.
- A change that adds a dependency edge, or moves a module to another layer, updates this table and the diagram in the
  same PR and says why in the PR description. If the edge goes upward, move the shared code down instead (usually
  into `fuse-model` or `fuse-core`).
- Plugins (L8) build on `fuse-extension-api` and the service's extension points. New plugin code prefers those to
  `fuse-dv-*` internals, so the engine can change without breaking plugins. (Today `extensions/graphql` and
  `extensions/mapping` both use `fuse-dv-core`; don't widen that.)
- `fuse-mcp` stays a REST client: whatever an agent needs goes into the REST API first.
- Test infrastructure (`fuse-test-framework`) belongs in `test` scope only. Known exception, flagged and not yet
  fixed: `examples/dragons/ext` declares it at compile scope.

Nothing checks this mechanically yet, so the reviewer checks it by eye.

## Build profiles

Modules are only declared inside profiles in the root `pom.xml`:

- **`core`** (active by default): every engine module, `fuse-test`, and `extensions`.
- **`examples`**: `examples/dragons/ext` and `examples/dragons/datagen`.
- **`dragons-assembly`**: `examples` plus `distribution`, which builds the runnable server into `distrib/dragon`.

Naming any profile with `-P` turns the default one off, so build the distribution with `-P core,dragons-assembly`.

---

## Foundations

### fuse-model: the shared vocabulary
Module README: [fuse-model/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-model/README.md)

Data classes only, no service logic. Every other module speaks in these types.

| What | Where (`fuse-model/src/main/java/com/yangdb/fuse/model/`) |
|---|---|
| **Ontology**, the logical schema: entity types, relationship types, properties, enums | `ontology/Ontology.java`, with `Ontology.Accessor`, the read API used during query processing |
| **IndexProvider**, the physical schema: which index or partition holds each type | `schema/IndexProvider.java`, `Entity`, `Relation`, `Props`, `Redundant` |
| **V1 query**, the native JSON query language: a flat list of numbered elements | `query/Query.java`, `query/Start`, `query/entity/ETyped|EUntyped|EConcrete`, `query/Rel`, `query/quant/Quant1`, `query/properties/EProp|EPropGroup|RelProp` |
| **ASG**, the query as a tree, used by every later stage | `asgQuery/AsgQuery.java`, `asgQuery/AsgEBase.java` (wraps one V1 element and links it to its children) |
| **Execution plans** | `execution/plan/composite/Plan.java` (a list of `PlanOp`s: `EntityOp`, `EntityFilterOp`, `RelationOp`, `RelationFilterOp`, `GoToEntityOp`, …), `execution/plan/PlanWithCost.java` |
| **REST requests and responses** | `transport/CreateQueryRequest`, `CreateJsonQueryRequest`, `transport/cursor/*` (one request class per cursor type), `resourceInfo/QueryResourceInfo` |
| **Results** | `results/AssignmentsQueryResult`, `Assignment`, `Entity`, `Relationship`, `Property` |

It also publishes a test-jar that many modules use in their tests.

### fuse-extension-api: the plugin contract
Module README: [fuse-extension-api/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-extension-api/README.md)

A deliberately small module (5 classes) that outside plugins compile against, so they don't depend on the server's
internals.

- `extension/YangDbExtension.java`: the `ServiceLoader` interface. An extension supplies `modules()` (Guice),
  `joobyModules()` and `registrars()` (REST routes).
- `extension/QueryLanguages.java`: a Guice `MapBinder` from language name to a
  `QueryTransformer<QueryInfo<String>, AsgQuery>`. Registering a language is one line:
  `QueryLanguages.register(binder, "mylang").to(MyTransformer.class)`.
- `services/appRegistrars/AppRegistrar.java` and `dispatcher/urlSupplier/AppUrlSupplier.java` let extensions add routes.

### fuse-core: contracts and the query lifecycle
Module README: [fuse-core/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-core/README.md)

The "dispatcher" layer. It holds mostly interfaces and base classes that `fuse-dv-*` implements:

- **The query lifecycle**: `dispatcher/driver/QueryDriverBase.java`. Its `create` runs transform → rewrite → validate
  → plan, then opens a cursor and fetches the first page when the request asks for them. It also implements `run`,
  `explain`, `profile`, `findPath`, `getNeighbors` and related calls.
  `CursorDriverBase` and `PageDriverBase` are the matching cursor and page halves.
- **Planner and translator SPIs**: `dispatcher/epb/PlanSearcher`, `PlanExtensionStrategy`, `PlanPruneStrategy`,
  `PlanSelector`, `CostEstimator`, and `dispatcher/gta/PlanTraversalTranslator`.
- **Cursors**: `dispatcher/cursor/CursorFactory`, and `CompositeCursorFactory`, which picks the implementation for a
  cursor request class.
- **Providers**: `dispatcher/ontology/DirectoryOntologyProvider` loads every ontology JSON from a directory, and
  `DirectoryIndexProvider` loads the index providers.
- **V1 → ASG**: `dispatcher/asg/QueryToAsgTransformer` and `QueryToCompositeAsgTransformer`.
- **Resources**: `dispatcher/resource/store/*`. Queries, cursors and pages are resources addressed by URL.
- **Guice plumbing**: `dispatcher/modules/ModuleBase`, a module that only activates when the config lists it, and
  `CoreDispatcherModule`.
- **Schema importers**: SQL DDL → ontology (jOOQ, `dispatcher/query/sql`) and OWL → ontology (`dispatcher/query/rdf`).
- **A Java REST client** for the service: `client/FuseClient`, `BaseFuseClient`.

### fuse-geojson
Module README: [fuse-geojson/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-geojson/README.md)

A vendored GeoJSON model (`org.geojson.*`) with Jackson serializers. Used for `geo_point` properties and geo
predicates.

## Query front end

### fuse-asg: text → ASG, rewrite, validation
Module README: [fuse-asg/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-asg/README.md)

- **Cypher** (`asg/translator/cypher/`): `AsgCypherModule` registers the `cypher` language; `AsgCypherTransformer`
  calls `CypherTranslator`. Parsing uses the openCypher **front-end 9.0** parser (Scala, `org.opencypher:front-end-9.0`).
  The `strategies/` package walks the parsed statement and builds ASG elements directly.
- **SPARQL** (`asg/translator/sparql/`): `AsgSparqlModule`, `SparqlTranslator`, parsed with Eclipse rdf4j.
- **Rewrite**: `asg/AsgQueryTransformer` applies an ordered list of `AsgStrategy` (`asg/strategy/**`): type inference
  for untyped nodes, property grouping, constraint normalisation, default projections, and more.
- **Validation**: `asg/validation/AsgQueryValidator` with one strategy per rule, such as entity and relationship
  existence in the ontology, property types, cycles and steps.
- `asg/translator/BasicJsonQueryTransformerFactory`: looks a language name up in the `QueryLanguages` map.

### fuse-dv-asg: rewrites that need the physical schema
Module README: [fuse-dv/fuse-dv-asg/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-asg/README.md)

ASG strategies that depend on how a field is indexed, so they can't live in `fuse-asg`. For example,
`ExactConstraintTransformationAsgStrategy` sends an equality on a `text` property to its exact-match `.keyword`
sub-field. It also holds **`M2AsgModule`**, the ASG module the shipped configuration uses, and
`M2AsgStrategyRegistrar`, the ordered strategy list.

## Planning and translation

### fuse-dv-epb: the cost-based planner
Module README: [fuse-dv/fuse-dv-epb/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-epb/README.md)

EPB, the Execution Plan Builder, turns an ASG into the cheapest **plan**: an ordered list of operations that says
which entity to start from and which way to walk each relationship.

- `epb/plan/BottomUpPlanSearcher`: grows partial plans step by step. On each step it extends them, validates them,
  costs them, prunes them and selects among them. `UnionPlanSearcher` wraps it: it splits a query with an OR
  (`some` quantifier) into branches, plans each one, and joins the plans with a `UnionOp`.
  (`OptionalSplitPlanSearcher` exists but isn't wired in; `OPTIONAL` is planned by the extension strategy below.)
- `epb/plan/extenders/**`: how a partial plan can grow. The shipped configuration uses
  `M1/M1DfsRedundantPlanExtensionStrategy`, a chain of smaller extenders: the initial one-entity plans, one adjacent
  step (`StepAdjacentDfsStrategy`), `OPTIONAL` branches, and the redundant-field filters.
- **Cost**: the shipped Dragons configuration (`EpbDfsCountBasedRedundantModule`) uses `estimation/count/CountCostEstimator`.
  It costs a plan of at most two operations (the start entity and its filter) by **running a count query against
  OpenSearch**. The counts are cached (an entry expires 10 minutes after its last use). A longer plan just takes the
  cost of its prefix. The statistics-based estimators (`estimation/pattern/**` with a `StatisticsProvider`) are the
  alternative modules.
- `epb/plan/validation/M1PlanValidator`, `pruners/*`, `selectors/*`.

### fuse-dv-gta: plan → Gremlin traversal
Module README: [fuse-dv/fuse-dv-gta/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-gta/README.md)

GTA turns a plan into a TinkerPop `GraphTraversal`, with one translation strategy per plan-operation type.

- `gta/translation/discrete/M1PlanTraversalTranslator` (configured) extends `ChainedPlanOpTraversalTranslator`. It
  folds each `PlanOp` into the traversal, using the ordered strategy list in
  `gta/strategy/discrete/M1PlanOpTranslationStrategy`.
- `gta/strategy/discrete/*`: `EntityOpTranslationStrategy`, `EntityFilterOpTranslationStrategy`,
  `RelationOpTranslationStrategy`, `RelationFilterOpTranslationStrategy`, `CountOpTranslationStrategy`,
  `OptionalOpTranslationStrategy`, and `common/GoToEntityOpTranslationStrategy`.

### fuse-dv-stat: offline statistics
Module README: [fuse-dv/fuse-dv-stat/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-stat/README.md)

A standalone tool (`stat/StatCalculator`, with its own `main`). It computes histograms of field values (numeric,
string, term, manual, dynamic and composite buckets) using OpenSearch aggregations, and writes them to a `stat`
index. The statistics-based cost estimators read that index. The shipped Dragons setup uses count-based costing
instead, so it doesn't need this.

## Execution over OpenSearch

### fuse-dv-core: the engine's implementation
Module README: [fuse-dv/fuse-dv-core/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-core/README.md)

- **Drivers**: `core/driver/StandardQueryDriver` (runs the planner while creating a query resource),
  `StandardCursorDriver` (translates the plan into a traversal when a cursor is created) and `StandardPageDriver` (runs
  the traversal when a page is requested).
- **Cursors** (`executor/cursor/discrete/`): one class per result shape, bound in `executor/modules/discrete/CursorsModule`:

  | Cursor type | Class | Returns |
  |---|---|---|
  | `forwardPaths` (default) | `ForwardOnlyPathsTraversalCursor` | assignments, one per distinct match: a path that uses a relationship twice, or that repeats a match, is dropped (`DistinctMatches`, shared by every cursor) |
  | `paths` | `PathsTraversalCursor` | the same rows |
  | `graph` | `GraphTraversalCursor` | the matched subgraph |
  | `count` | `CountTraversalCursor` | counts only |
  | `csv` | `CsvTraversalCursor` | CSV rows |
  | `findPaths` | `FindPathsTraversalCursor` | path search between entities |
  | `graphHierarchy`, `hierarchyFlatten` | `NewGraphHierarchyTraversalCursor`, `HierarchyFlattenCursor` | nested and flattened graph views |
  | `projection` | `IndexProjectionCursor` | writes results into the ontology's `projection_<ontology>` index ([`ProjectionIndex`](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/projection/ProjectionIndex.java)) |
  | `inner` | `InnerQueryCursor` | results of a sub-query, used by composite queries |

- **Physical schema**: `executor/ontology/schema/GraphElementSchemaProviderJsonFactory` turns ontology + IndexProvider
  into the `GraphElementSchemaProvider` the unipop layer uses. That provider maps types to indices and partitions,
  edges to their two ends, and declares redundant fields. `IndexProviderRawSchema` lists the indices.
- **Index creation and loading** (`executor/ontology/schema/load/`): `DefaultGraphInitiator` (`/fuse/load/.../init`)
  creates templates and indices with `executor/opensearch/ElasticIndexProviderMappingFactory`.
  `IndexProviderBasedGraphLoader` loads JSON graphs, and `IndexProviderBasedCSVLoader` with `CSVTransformer` loads CSV.
  Every relationship is stored **twice**, once per direction (see [the life of a query](query-lifecycle.md#how-the-data-is-stored)).
- **Wiring**: `executor/ExecutorModule` binds the drivers, the OpenSearch client (through `executor/opensearch/ClientProvider`),
  the resource store, the schema providers and the graph provider. `executor/ontology/discrete/M1ElasticUniGraphProvider`
  builds the graph.
- **Persistent stores**: `executor/resource/PersistentResourceStore` keeps stored queries in the `fuse_system` index.
  `PersistantNodeStatusResource` keeps service-node heartbeats in `fuse_node_info`.

### fuse-dv-unipop: Gremlin steps → OpenSearch searches
Module README: [fuse-dv/fuse-dv-unipop/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-unipop/README.md)

The OpenSearch backend for `unipop-core`.
- `unipop/structure/FuseUniGraph`: the graph the traversals run on.
- **Controllers** (`unipop/controller/discrete/`): `DiscreteElementVertexController` finds vertices.
  `DiscreteVertexController` finds edges from a batch of vertices. `DiscreteVertexFilterController` fetches and filters
  the vertices at the far end. `DiscreteElementReduceController` counts. (A second, "promise" family
  was removed in 0.23.0.)
- **Search building** (`unipop/controller/common/appender/`, `controller/search/`): a chain of *search appenders*
  fills a `SearchBuilder`. Some pick the indices, some set the size, and `ConstraintSearchAppender` translates the
  Gremlin constraint into an OpenSearch bool query. `EdgeBulkSearchAppender` restricts a search to the current batch
  of vertex ids.
- **Results**: `converter/SearchHitScrollIterable` scrolls through hits, and `DiscreteVertexConverter` and
  `DiscreteEdgeConverter` turn hits back into vertices and edges.
- `unipop/schemaProviders/**`: the physical-schema model (`GraphVertexSchema`, `GraphEdgeSchema`, index partitions,
  including time-based ones).
- `unipop/process/traversal/strategy/FuseStandardStrategyProvider`: the TinkerPop strategies that replace standard
  steps with unipop steps.

### unipop-core
Module README: [unipop-core/README.md](https://github.com/YANG-DB/yang-db/blob/main/unipop-core/README.md)

A vendored fork of the Unipop library (`org.unipop.*`). It implements TinkerPop 3.2.5's `Graph` (`UniGraph`) by
sending steps to pluggable controllers instead of an in-memory store. Its steps (`UniGraphStartStep`,
`UniGraphVertexStep`, …) work in batches, so one OpenSearch search serves many traversers at once.

### fuse-opensearch-client: the REST bridge
Module README: [fuse-opensearch-client/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-opensearch-client/README.md)

OpenSearch 2.x removed the transport client. `opensearch/client/RestBridgeClient` keeps the old `Client` interface
the engine was written against, and runs each action over HTTP with the REST high-level client: search, scroll, bulk,
index, get, templates and the rest. `ClientFactory.remote(hosts, httpPort, settings)` builds it. See
`fuse-opensearch-client/README.md`.

## Runtime

### fuse-service: the REST server
Module README: [fuse-service/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-service/README.md)

- `services/FuseRunner` (`main`) loads the config, then starts `services/FuseApp`, a Jooby 1.x app on Netty under
  `/fuse`.
- `services/modules/Bootstrap` instantiates the Guice modules listed under `modules.<profile>` in the config (see
  *Configuration* below). `services/extensions/YangDbExtensions` discovers plugins with `ServiceLoader`.
- **Routes** (`services/appRegistrars/`, one registrar per group) and **controllers** (`services/controllers/Standard*`,
  each wrapped by a `Logging*` decorator):

  | Group | Registrar | Examples |
  |---|---|---|
  | `/fuse/query` | `QueryControllerRegistrar` | `POST /fuse/query` (V1), `/fuse/query/cypher[/run]`, `/fuse/query/:id/asg/print`, `/plan/print` |
  | `/fuse/query/:lang` | `QueryLanguageRoutesRegistrar` | any registered language: `POST /fuse/query/:lang`, `GET|POST /fuse/query/:lang/run` |
  | cursors, pages | `CursorControllerRegistrar`, `PageControllerRegistrar` | `/fuse/query/:id/cursor/:cursorId/page/:pageId/data` |
  | `/fuse/catalog` | `CatalogControllerRegistrar` | ontologies, and the physical schema per ontology |
  | `/fuse/load` | `DataLoaderControllerRegistrar` | `init`, `drop`, `graph/load`, `csv/load` |
  | `/fuse/idgen`, `/fuse/internal`, `/fuse/dashboard` | … | id ranges, version and config, simple dashboards |

- `services/embedded/ElasticEmbeddedNode`: an in-process OpenSearch node, started when `opensearch.embedded = true`.

### extensions/graphql
Module README: [extensions/graphql/README.md](https://github.com/YANG-DB/yang-db/blob/main/extensions/graphql/README.md)

The first real plugin. `GraphQLExtension` (registered in `META-INF/services`) contributes:
- `GraphQLModule`, which registers the `graphQL` language → `AsgGraphQLTransformer`
- a GraphQL cursor
- the routes `/fuse/query/graphQL[/run]` (the language key is spelled `graphQL`) and `POST /fuse/graphql/ontology/:id`,
  which imports a GraphQL SDL schema as an ontology

It uses graphql-java 24.

### extensions/mapping
Module README: [extensions/mapping/README.md](https://github.com/YANG-DB/yang-db/blob/main/extensions/mapping/README.md)

The mapping assistant (ROADMAP F32): reads existing indices and suggests an ontology and index provider for them
(`/fuse/mapping`). It has a plugin interface of its own for other suggestion sources. It also imports R2RML and RML mappings
([the supported subset](../../revival/F48_R2RML_SUBSET.md)).

### fuse-mcp
Module README: [fuse-mcp/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-mcp/README.md)

The MCP server for agents, run as its own process next to the agent. It depends on no engine module: every tool is
a call to the REST API through `YangDbApi`. `CypherGuard` keeps it read-only. User guide:
[docs/info/mcp.md](../../info/mcp.md).

### examples/dragons
Module README: [examples/dragons/README.md](https://github.com/YANG-DB/yang-db/blob/main/examples/dragons/README.md)

- **`ext`**: the Dragons sample domain's code. `DragonsModule` binds the index-provider directory and the id
  generator. `DragonsExtension` adds the playground (`/dragons/swagger`, with every tutorial query) and the one-click
  tutorial load (`POST /fuse/dragons/tutorial/load`).
- **`datagen`**: an offline generator for synthetic Dragons data (scale-free graphs, fake names). Nothing depends on it.

### distribution
Module README: [distribution/README.md](https://github.com/YANG-DB/yang-db/blob/main/distribution/README.md)

Packaging only. `maven-assembly` copies the jars, the Dragons ontology, index provider and config from
`distribution/resources/assembly/Dragons/`, and `start-fuse-service.sh` into `distrib/dragon`. The Docker image and
the release download are built from that folder.

### fuse-test/fuse-test-framework
Module README: [fuse-test/fuse-test-framework/README.md](https://github.com/YANG-DB/yang-db/blob/main/fuse-test/fuse-test-framework/README.md)

Test infrastructure:
- `ElasticEmbeddedNode` and `GlobalElasticEmbeddedNode`: an in-process OpenSearch for integration tests
- index and mapping configurers
- CSV and JSON data populators

---

## Configuration: how the pieces are chosen at runtime

The server is assembled from configuration, not hard-wired. The shipped config is
`distribution/resources/assembly/Dragons/config/application.test.engine3.m1.dfs.dragons.public.conf`, which becomes
`config/application.conf` in the distribution.

**Guice modules**, listed in this order under `modules.activeProfile`:

| Module | From | Provides |
|---|---|---|
| `ServiceModule`, `LoggingJacksonModule` | fuse-service | controllers, JSON rendering |
| `CoreDispatcherModule` | fuse-core | URL supplier, ontology providers |
| `SparqlModule`, `SqlModule` | fuse-core | schema importers (OWL, SQL DDL) |
| `DescriptorsModule` | fuse-core | text descriptors of queries, ASGs, plans and resources |
| `AsgCypherModule`, `AsgSparqlModule` | fuse-asg | the `cypher` and SPARQL languages |
| `M2AsgModule` | fuse-dv-asg | the ASG pipeline and the language registry |
| `EpbDfsCountBasedRedundantModule` | fuse-dv-epb | the planner, with count-based costs |
| `AsgValidationModule` | fuse-asg | validation |
| `GtaModule` | fuse-dv-gta | plan → traversal |
| `ExecutorModule`, `CursorsModule` | fuse-dv-core | drivers, client, schema, cursors |
| `DragonsModule` | examples/dragons/ext | the Dragons index providers and id generator |

GraphQL and the Dragons playground aren't in this list; they arrive through `ServiceLoader`.

**Implementation choices** are made by class name, keyed by `assembly = Dragons`:

| Key | Class |
|---|---|
| `Dragons.asg_strategy_registrar` | `M2AsgStrategyRegistrar` |
| `Dragons.plan_extension_strategy_class` | `M1DfsRedundantPlanExtensionStrategy` |
| `Dragons.stats_provider_class` | `NoStatsProvider` (costs come from counts, not statistics) |
| `fuse.plan_traversal_translator_class` | `M1PlanTraversalTranslator` |
| `Dragons.unigraph_provider` | `M1ElasticUniGraphProvider` |
| `Dragons.physical_schema_provider_factory_class` | `GraphElementSchemaProviderJsonFactory` |
| `Dragons.physical_schema_initiator`, `…_data_loader`, `…_csv_data_loader` | `DefaultGraphInitiator`, `IndexProviderBasedGraphLoader`, `IndexProviderBasedCSVLoader` |

**Where the schemas come from**: `fuse.ontology_provider_dir = ontology` (one JSON per ontology, e.g.
`ontology/Dragons.json`) and `fuse.index_provider_dir = indexProvider` (`indexProvider/DragonsIndexProvider.conf`).

**OpenSearch connection**: `opensearch.hosts`, `opensearch.http.port` (default 9200) and `opensearch.cluster_name`.
The shipped config still sets the old transport port, `opensearch.port = 9300`. Without `opensearch.http.port`, the
client uses that port minus 100, so it connects over HTTP on 9200.
