# fuse-service

`fuse-service` is the **YANG-DB server**. It runs a Jooby web application on Netty that serves the REST API under
`/fuse`, and assembles the engine from the Guice modules and extensions named in the configuration.

Maven artifact: `com.yangdb:fuse-service`.
Architecture layer: L7. It depends on `fuse-model`, `fuse-core`, `fuse-extension-api`, `fuse-asg`, `fuse-dv-asg`,
`fuse-dv-core`, `fuse-dv-epb` and `fuse-dv-gta`.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Start-up:**
  1. `FuseRunner` (the `main` method) loads the configuration.
  2. It starts `FuseApp`.
  3. `Bootstrap` instantiates the Guice modules listed under `modules.<profile>`.
  4. `YangDbExtensions` finds plugins with `ServiceLoader`, for example GraphQL and the Dragons playground.
- **REST routes** (`services/appRegistrars`): one registrar per route group.

  | Group | Registrar | Examples |
  |---|---|---|
  | `/fuse/query` | `QueryControllerRegistrar` | `POST /fuse/query` (V1), `/fuse/query/cypher[/run]`, `/fuse/query/:id/asg/print`, `/plan/print`, `/projection[/aggregate]` |
  | `/fuse/query/:lang` | `QueryLanguageRoutesRegistrar` | every registered query language |
  | cursors, pages | `CursorControllerRegistrar`, `PageControllerRegistrar` | `/fuse/query/:id/cursor/:cursorId/page/:pageId/data` |
  | `/fuse/catalog` | `CatalogControllerRegistrar` | ontologies, and the physical schema of each |
  | `/fuse/load` | `DataLoaderControllerRegistrar` | `init`, `drop`, `graph/load`, `csv/load` |
  | SQL, SPARQL | `SQLControllerRegistrar`, `SparqlControllerRegistrar` | schema import from SQL DDL and OWL |
  | `/fuse/idgen`, `/fuse/internal`, `/fuse/dashboard`, `/fuse/health` | … | id ranges, version and config, simple dashboards, health check |
  | `/swagger` | `ApiDescriptionControllerRegistrar` | Swagger UI 5 with an OpenAPI 3.1 description of every route |
- **Controllers** (`services/controllers`): each route group has a `Standard*Controller`, wrapped by a `Logging*`
  decorator. The controllers call the `fuse-core` drivers.
- **Rendering** (`rendering`, `services/rendering`): JSON through Jackson, and an SVG graph renderer.
- **Request ids** (`services/suppliers`): `SnowflakeRequestIdSupplier` gives each request an id of the form
  `FR<number>`.
- **Embedded OpenSearch** (`services/embedded/ElasticEmbeddedNode`): an in-process OpenSearch node, started when
  `opensearch.embedded = true`. It is for development only.

## How it fits the architecture

```
HTTP ──> fuse-service (routes, controllers) ──> fuse-core drivers ──> fuse-asg / fuse-dv-* ──> OpenSearch
               ▲
   extensions/graphql, examples/dragons/ext (ServiceLoader: modules, routes, languages)
```

`fuse-service` holds the REST layer only; the query logic is in the modules below it. The runnable server is built
by [distribution](../distribution): the jars, plus a configuration that lists which modules to load.

## Inside

| Package (`com.yangdb.fuse`) | Contents |
|---|---|
| `services` | `FuseRunner`, `FuseApp`, `FuseUtils` (loading the configuration), `SwaggerUiPage` |
| `services.appRegistrars` | route registrars |
| `services.controllers`, `.controllers.logging`, `.controllers.languages` | controllers and their logging decorators; SQL and SPARQL import |
| `services.modules` | `Bootstrap`, `ServiceModule`, `LoggingJacksonModule` |
| `services.extensions` | extension discovery |
| `services.embedded` | the embedded OpenSearch node |
| `services.suppliers`, `rendering`, `logging` | request ids, renderers, request logging |

`src/main/resources/public` holds the static web assets served by the server.

## Working on it

```bash
mvn -pl fuse-service -am test
```

To run a server locally:
- **Docker:** see [docker/README.md](../docker/README.md).
- **From a build:** run `mvn install -P core,dragons-assembly`, then start `distrib/dragon/start-fuse-service.sh`
  (JDK 21).

The start script passes the `--add-opens` flags that the libraries need on JDK 21.

## See also

- [The life of a query](../docs/tutorial/architecture/query-lifecycle.md)
- [PROJECT.md](../PROJECT.md): the API overview
