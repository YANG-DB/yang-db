# fuse-test-framework

`fuse-test-framework` is shared **test infrastructure**. It provides an in-process OpenSearch node for integration
tests, helpers that create indices and mappings, and populators that load CSV or JSON test data.

Maven artifact: `com.yangdb:fuse-test-framework`.
Architecture layer: L1. It depends on `fuse-model` and `fuse-opensearch-client`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **An embedded OpenSearch node.** `ElasticEmbeddedNode` starts an OpenSearch 3.x node inside the test JVM, with the
  Netty HTTP transport plugin. `GlobalElasticEmbeddedNode` shares one node across a whole test suite. Tests
  talk to the node through the same REST bridge the engine uses in production.
- **Ports and reuse:**
  - `-Dfuse.test.http.port` and `-Dfuse.test.transport.port` choose the node's ports, so that parallel runs don't
    collide.
  - `-Dfuse.test.reuse_cluster=true` runs the tests against an OpenSearch that is already running on those ports,
    instead of starting one.
- **Index setup** (`framework/index`): `ElasticIndexConfigurer`, and `MappingElasticConfigurer` and its variants,
  create indices and templates from mapping files or JSON strings.
- **Test data** (`framework/providers`, `framework/populator`):
  - `FileCsvDataProvider`, `FileJsonDataProvider` and `GenericDataProvider` read test data;
  - `ElasticDataPopulator` bulk-loads it into the node.
- **Markers** (`com.yangdb.test`): `BaseITMarker`, `BaseSuiteMarker` and `TestSetupBase`, the base pieces for
  integration tests and suites.

## How it fits the architecture

Other modules use it only in **test scope**: `fuse-dv-core`, `fuse-dv-unipop`, `fuse-dv-epb`, `fuse-dv-stat`,
`fuse-service` and `examples/dragons/datagen`. None of its code ships in the server. It sits low in the module graph,
so every engine module can use it without a dependency cycle.

## Inside

| Package | Contents |
|---|---|
| `com.yangdb.fuse.test.framework.index` | the embedded node, index and mapping configurers |
| `com.yangdb.fuse.test.framework.providers`, `.populator` | test data readers and the bulk populator |
| `com.yangdb.fuse.test.framework` | `TestUtil` |
| `com.yangdb.test` | the base markers for integration tests and suites |

## Working on it

```bash
mvn -pl fuse-test/fuse-test-framework -am install
```

By default the embedded node listens on port 9200. If a local OpenSearch (for example the Docker quickstart) is
running on that port, stop it, or run the tests on other ports with the properties above.
