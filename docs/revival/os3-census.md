# Phase 6.1/6.2: OpenSearch 3.10.1 census and fixes

Steps 6.1 and 6.2 of [OPENSEARCH_UPGRADE.md](OPENSEARCH_UPGRADE.md#phase-6--opensearch-3x-after-phase-5-ships). The same
method as [the 2.19 census](os2-census.md), run on 2026-11-28 on branch `phase6-1-census`, which is stacked on 6.0 (JDK 21):
1. Set `opensearch.version` and `opensearch.client.version` to **3.10.1**, `lucene.version` to **10.6.0** and netty
   to **4.2.20.Final** (the versions the 3.10.1 poms declare), and compile for Java 21.
2. Build `test-compile -P core,dragons-assembly` on JDK 21, fixing each module until it compiles.
3. Run every test, then the Docker stack, e2e and the benchmark against an OpenSearch 3.10.1 container.

**Headline:** much smaller than 2.19. **25 compiler errors** in 13 files, after one scripted package rename (76 files).
There was no runtime dependency conflict, and no test or query result changed. Phase 5 had already moved the engine
onto the REST bridge and off the transport client, which is what 3.x removes.

## 1. What broke, and the fix

| # | change in 3.x | where it hit | fix |
|---|---|---|---|
| 1 | `org.opensearch.client.{Client, AdminClient, OpenSearchClient, Requests, support.AbstractClient}` moved to `org.opensearch.transport.client` | 76 files (imports) | scripted rename |
| 2 | `AcknowledgedResponse` moved from `action.support.master` to `action.support.clustermanager` | 4 files | import |
| 3 | `Netty4Plugin` → `Netty4ModulePlugin`; `PainlessPlugin` → `PainlessModulePlugin` | embedded nodes, `RestBridgeClientRemoteIT` | rename |
| 4 | Lucene 10: `TotalHits.value` / `.relation` are methods | `SearchHitScrollIterable` and others | `value()`, `relation()` |
| 5 | REST client on **HttpClient 5** (`org.apache.hc`): `HttpHost(scheme, host, port)`, `Timeout` | `ClientFactory`, tests, embedded node | new argument order; `Timeout.ofMilliseconds` |
| 6 | `Node(Environment, Collection<PluginInfo>, boolean)`: classpath plugins are passed as `PluginInfo` | both `ElasticEmbeddedNode`s, `RestBridgeClientRemoteIT` | small `asPluginInfos` helper |
| 7 | `Client` gained `prepareStreamSearch(String...)` (the only new abstract method; checked with `javap`) | `MockClient`, `TimeoutClientAdvisor`, `LoggingClient` | delegate (mock: `null`, like its `prepareSearch`) |
| 8 | x-content is on **Jackson 3** (`tools.jackson`) | `FuseJsonXContent` (+ parser), a 2019 copy of OpenSearch's `JsonXContent` | deleted; `SearchHitUtils` uses the stock `JsonXContent` |
| 9 | `new InternalAggregations(List)` → `InternalAggregations.from(List)` | a test | factory method |

## 2. Dependencies

Checked against the 3.10.1 poms with `mvn dependency:tree`:
- **Lucene** is at 10.6.0 and **netty** at 4.2.20.Final. One netty version is on the classpath, so A1 holds.
- **log4j** stays at 2.25.5, **ANTLR** at 4.13.1 (lang-painless 3.10.1's parser) and **commons-codec** at 1.18.0.
- **Jackson 3** (`tools.jackson`, 3.2.4) is a separate package. The engine's own Jackson 2 pin (2.18.9) stays.
  OpenSearch uses only `jackson-core` 3 here, not `databind`, so it doesn't need `jackson-annotations` 2.20.
- **HttpClient 5** is at 5.6.5 for the REST client. HttpClient 4 stays for rdf4j.

The pom comments now name 3.10.1.

## 3. Results

| check | 2.19.7 (6.0, JDK 21) | 3.10.1 |
|---|---|---|
| `mvn test`, JDK 21 | 1,358 tests, 0 failures, 57 skipped | **1,358 tests, 0 failures, 57 skipped** (embedded 3.10.1 node; `RestBridgeClientRemoteIT` and `PointInTimeConsistencyIT` included) |
| engine cold starts | 4/4 healthy | 4/4 healthy (10 s) |
| e2e (`doc_queries.py --load --reset`) | ALL PASS | **ALL PASS** |
| benchmark, scale 1, scroll (default) | 1,103.6 ms, 724 OpenSearch ops | 1,107.7 ms, **724 ops** (`--baseline`: OK) |
| benchmark, PIT mode | | 1,229.8 ms, 700 ops (`--baseline`: OK); 0 PITs left open; no PIT errors |
| exceptions in the engine log | 0 | 0 |

**Responses vs 2.19.7** (`snapshot.py`, all 31 playground queries):
- **25 files are byte-for-byte identical.**
- **5 differ in row order only** (Q5, Q6, QG, R4, R5). Unsorted hits come back in Lucene 10's order.
- **Q9 has the same 2,964 paths**, but for 667 of them it shows a different one of the parallel `Fire` edges between
  the same two dragons. `distinct` keeps the first edge it meets, so which edge it keeps follows hit order. This is
  the behaviour already documented for PIT mode in [benchmark.md](../benchmark.md#phase-78-point-in-time-opt-in);
  the counts and dragons are the same.

**6.5 (PIT on 3.x):** sorting a PIT on `_id` still works on a default 3.10.1 cluster. The bench and `PointInTimeConsistencyIT`
both pass, so no `_shard_doc` change is needed.

**Docker:**
- `docker/.env` sets `OS_VERSION=3.10.1`.
- OpenSearch Dashboards publishes no patch releases, so `OSD_VERSION=3.10.0` is separate. Dashboards works with any
  OpenSearch of its minor version.

## 4. 6.3: in-place upgrade rehearsal (2026-11-28)

The rehearsal ran in its own compose project, with no reload between the two steps:
1. Released **0.10.0 on OpenSearch 2.19.7** loaded the tutorial data (e2e ALL PASS), and `snapshot.py` recorded every
   response.
2. The stack was stopped. On the same data volume, OpenSearch was started at **3.10.1** and the engine from this
   branch.

| check | result |
|---|---|
| indices and document counts | the same 25 indices, 44,686 documents |
| cluster health | yellow, as before: a single node with replicas configured |
| e2e, without reloading | ALL PASS |
| responses (`snapshot.py`, 31 queries) | **all 31 byte-for-byte identical** to 0.10.0 on 2.19.7 |
| OpenSearch / engine log | no warnings about the indices; 0 engine exceptions |

**Upgrade path for users:**
- **From 0.9.x or 0.10.x (OpenSearch 2.19):** stop the stack, start OpenSearch 3.10.1 on the same data, then start
  the new engine. No reindex is needed.
- **From 0.8.x (OpenSearch 1.3):** OpenSearch 3.x opens only indices created on 2.x. Either upgrade to 2.19 and
  reindex there, or reload the data.

## 5. Left for 6.4

- Benchmark at scale 10 against 0.10.0, write the release notes, and release.
- The RHLC is deprecated since 3.0 but is still published for 3.10.1, and the bridge stays on it. Moving to
  `opensearch-java` is a separate decision.
