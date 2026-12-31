# fuse-opensearch-client

`fuse-opensearch-client` gives the engine a remote OpenSearch `Client` (`org.opensearch.transport.client.Client` in
OpenSearch 3.x) that works over HTTP.

The engine was written against the `TransportClient`, which OpenSearch removed in 2.x, and nothing in OpenSearch
implements `Client` for a remote cluster any more. `RestBridgeClient` (an `AbstractClient`) fills that gap:
- every `client.prepareX(...).get()` reaches `doExecute(action, request, listener)`;
- `doExecute` forwards the request to the REST high-level client (RHLC, 3.10.1, on HttpClient 5);
- so code that only knows `Client` keeps working unchanged.

Maven artifact: `com.yangdb:fuse-opensearch-client`.
Architecture layer: L0, the bottom layer; it depends on no other module in this repository.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## How it fits the architecture

```
fuse-dv-core (ClientProvider), fuse-core (SnifferFuseClient), fuse-dv-stat, fuse-test-framework
        |  Client API (search, scroll, bulk, templates, Point in Time, ...)
fuse-opensearch-client: RestBridgeClient -> RHLC -> HTTP :9200 -> OpenSearch
```

Every request the engine sends to OpenSearch goes through this module: searches from the unipop controllers, index
creation and bulk loading, the resource store, and statistics.

Design and context: [docs/revival/OPENSEARCH_MIGRATION.md §4.1](../docs/revival/OPENSEARCH_MIGRATION.md).

## Use
```java
Client client = ClientFactory.remote(new String[]{"opensearch"}, 9200,
        Settings.builder().put("cluster.name", "Dragons").build());
```
- Hosts: `host`, `host:port` or `scheme://host:port`. A host without a port gets the given HTTP port.
- Like the `TransportClient`, construction is lazy: nothing connects until the first request.
- `close()` closes the REST client and the bridge's thread pool.
- `Settings` keys: `cluster.name` (informational, not verified), `opensearch.http.socket_timeout_ms` (default 300000),
  `opensearch.http.connect_timeout_ms` (default 5000).

## Config mapping: transport port → HTTP port
The bridge talks to the REST port (9200), not the transport port (9300). Every remote construction site accepts a new
explicit HTTP-port key. If it's absent, the old transport-port key is mapped to **transport port − 100**
(9300 → 9200; the test convention 9460 → 9360 also holds). That fallback is **deprecated**: it logs a warning once.

| Construction site | Old key (transport) | New key (HTTP) | Fallback |
|---|---|---|---|
| fuse-dv-core `ClientProvider` (service config) | `opensearch.port` | `opensearch.http.port` | `opensearch.port − 100`; neither key → 9200 |
| fuse-core `SnifferFuseClient` (`application.conf`) | `opensearch.port` | `opensearch.http.port` | `opensearch.port − 100` |
| fuse-dv-epb `ElasticClientProvider` (`StatConfig`) | `opensearch.stat.port` | `opensearch.stat.http.port` | `opensearch.stat.port − 100` |
| fuse-dv-stat `ClientProvider` (properties) | `es.client.transport.port` / `statistics.client.transport.port` | `es.client.http.port` / `statistics.client.http.port` | transport − 100 |
| test framework `ElasticEmbeddedNode.getClient(cluster, transportPort)` (reuse a running cluster) | `-Dfuse.test.transport.port` | `-Dfuse.test.http.port` | the node's HTTP port when `transportPort` is the configured transport port, else − 100 |

`client.transport.ignore_cluster_name` is still accepted and has no effect. Hosts keep their keys
(`opensearch.hosts`, `opensearch.stat.hosts`, `es.nodes.hosts`, `statistics.nodes.hosts`).

## Covered actions
| Area | Action → RHLC call |
|---|---|
| Reads | search → `searchAsync`, scroll → `scrollAsync`, clear-scroll → `clearScrollAsync`, create / delete Point in Time → `createPitAsync` / `deletePitAsync`, multi-search → `msearchAsync`, get → `getAsync`, multi-get → `mgetAsync`, explain → `explainAsync`, field caps → `fieldCapsAsync` |
| Writes | index → `indexAsync`, bulk → `bulkAsync`, delete → `deleteAsync`, update → `updateAsync` |
| Indices admin | create → `indices().createAsync`, delete → `indices().deleteAsync`, exists → `indices().existsAsync` (client `GetIndexRequest`), refresh → `indices().refreshAsync`, get settings → `indices().getSettingsAsync`, update settings → `indices().putSettingsAsync` (`PUT /<index>/_settings`, the bulk-load profile), force merge → `indices().forceMergeAsync`, put mapping → `putMappingAsync`, get mappings → `getMappingAsync`, put template → `putTemplateAsync`, get templates → `getIndexTemplateAsync` (404 → empty list, as the transport action), delete template → `deleteTemplateAsync` |
| Cluster admin | state → low-level `GET /_cluster/state/metadata[/indices]`, rebuilt into a `ClusterState` holding the cluster name and the indices' metadata (settings, mappings, aliases). Routing, nodes, blocks and templates are not populated |
| Plugin APIs | `RestCallAction`: method, endpoint and JSON body → status and body, an error status included. For APIs without request classes, such as index transforms (F51.3) |

`RestBridgeClient.supportedActions()` returns this set.

**Not covered** (fail loudly with `UnsupportedOperationException(action.name())`, never silently):
- term vectors and multi term vectors: the server `TermVectorsResponse` holds Lucene binary term data that can't be
  rebuilt from the REST JSON. The only main-code references are pass-through wrappers (`LoggingClient`,
  `TimeoutClientAdvisor`); nothing calls them for real.
- indices stats (used only by `EsUtil.getAllIndices`, which only an epb test calls, with the embedded client), cluster
  health, and every other action.

**Partial answers (Q103).** OpenSearch answers a search with HTTP 200 and the hits it has when a shard failed or time ran
out. The bridge turns such an answer to a search, scroll or multi-search into an `OpenSearchStatusException` (503)
that says how many shards are missing and the first failure. A shard with no active copy is not in `_shards.failed`, so
`successful` is compared with `total`. Skipped shards, and a failed copy whose replica answered, are not failures. A
plain search that calls `setAllowPartialSearchResults(true)` gets what there is; scroll pages and multi-search are always checked.

**Errors.** The RHLC reports server errors as `OpenSearchStatusException`. The exception types this codebase catches
are re-created: `index_not_found_exception` → `IndexNotFoundException`, `resource_already_exists_exception` →
`ResourceAlreadyExistsException`, `version_conflict_engine_exception` → `VersionConflictEngineException`. Others
pass through unchanged. The error of each item a multi-get could not read is re-created the same way.

**Mapping types.** OpenSearch 2.x and 3.x have no mapping types. Create index, put/get mapping and put/get template are
translated to the RHLC's untyped `org.opensearch.client.indices.*` requests; a mapping wrapped in the single mapping
name (`{"_doc": {...}}`) is unwrapped first, and the responses are converted back to the server types the `Client` API
returns.

## Sniffing
No REST node sniffer is wired in. `SnifferFuseClient`'s "sniffing" reads YANG-DB node status from the
`fuse_node_info` index; it never turned on the `TransportClient`'s `client.transport.sniff`. So there is no
OpenSearch-node sniffing to carry over. If wanted later, add `org.opensearch.client:opensearch-rest-client-sniffer`
(not in the build today) and attach a `Sniffer` to `restClient().getLowLevelClient()` in `ClientFactory`.

## Credentials (F1b)
`ClientFactory.remote` reads `opensearch.auth.*` from its `Settings` (`OpenSearchAuth`): `none` (default), `basic`
(a preemptive `Authorization: Basic` default header) or `sigv4` (`SigV4ExecHandler`, the first handler of the async
HttpClient 5's exec chain: it reads the body from the entity producer, signs it with the AWS SDK's `AwsV4HttpSigner`
and the default credentials chain, and passes a repeatable in-memory copy on). Callers copy the keys from their config
with `OpenSearchAuth.keys(...)`. Configuration and the security notes: [the AWS guide](../docs/deploy/aws.md),
design: [F1_AUTH.md](../docs/revival/F1_AUTH.md).

## Tests
- `RestBridgeClientTest`: one test per covered action (RHLC mocked with the inline mock maker, since its methods are
  final): the request reaches the right RHLC method and the response comes back unchanged; request conversions
  (exists, get templates), the 404 → empty templates rule, cluster-state parsing, error translation, and loud failure
  of unsupported actions.
- `IncompleteSearchTest`: partial answers from a stub HTTP server, read by the real client (Q103).
- `ClientFactoryTest`: port mapping and host parsing; `opensearch.auth.*` parsing and refusals, no password in the
  client's settings or the logged description, hosts with credentials refused.
- `SigV4ExecHandlerTest`: requests through the real async client to a stub HTTP server (search with a query string,
  bodyless GET, gzip, bulk and search through `ClientFactory.remote`, Serverless with a session token); each received
  request is signed again with the SDK's signer and the `Authorization` headers compared. Also `none` and `basic`.
- `org.opensearch.client.RequestTracerSecretsTest`: the REST `tracer`'s curl line carries no credential, and the
  shipped `logback.xml` files pin `tracer` and HttpClient 5's header and wire logs at INFO.
- `RestBridgeClientRemoteIT`: starts an OpenSearch node on `-Dfuse.test.http.port`/`-Dfuse.test.transport.port`
  and talks to it **only** through `ClientFactory.remote(...)` over HTTP: create index, index/get/update/delete,
  bulk, refresh, get settings, search, scroll, clear-scroll, multi-get, multi-search, explain, field caps, put/get mappings,
  put/get/delete templates, exists, delete index, cluster state, error types. With
  `-Dfuse.bridge.it.remote=host:port` it runs against an external cluster (e.g. Docker) instead.

- Callers: `ClientProviderBridgeIT` (in fuse-dv-core's `TestSuiteIndexProviderSuite`) and fuse-dv-stat's
  `ClientProviderTest` round-trip through the swapped providers.
- Reuse path (T1): start any OpenSearch on `-Dfuse.test.http.port` before running the dv-core suite; the suite then
  skips its embedded node and every IT goes through the bridge (verified: 34 tests, 0 failures, against a node in a
  separate JVM).

## History
The bridge was written on OpenSearch 1.3 (with the RHLC's typed admin variants) and moved to 2.19.7 in Phase 5: the
five admin handlers (`createIndex`, `putMapping`, `getMappings`, `putTemplate`, `getTemplates`) now use the untyped
requests, the 2.x package relocations (`org.opensearch.core.*`) are applied, and the tests no longer use a mapping
type. See [OPENSEARCH_MIGRATION.md](../docs/revival/OPENSEARCH_MIGRATION.md).

In Phase 6 it moved to OpenSearch 3.10.1:
- the `Client` classes moved to `org.opensearch.transport.client`;
- the RHLC moved to HttpClient 5;
- the Point in Time actions were added for consistent cursors (ROADMAP 7.8).

See [os3-census.md](../docs/revival/os3-census.md).
