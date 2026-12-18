# OpenSearch 3.9.0 and Lucene 10.5.1: features YANG-DB doesn't use yet

Status: **review**, 2026-12-07. No code changes; the recommended items are in the
[ROADMAP](ROADMAP.md) as unchecked Phase 7 entries (7.15–7.20, and a correction to 7.10).

**Versions.** We were asked to review OpenSearch 3.9.0 and Lucene 10.5.1. YANG-DB already ships newer versions:
OpenSearch **3.10.1** and Lucene **10.6.0** (`pom.xml`, `opensearch.version` and `lucene.version`). Everything
below is in 3.10.1 / 10.6.0 unless the table says otherwise. 3.10.0 adds nothing on this list. It does fix
things: it upgrades Lucene to 10.5.2 and then to 10.6.0, and adds
a cluster switch for the request and query caches. 3.10.1 has three entries: a scripted-source read fix, a Reactor
Netty update and a bundled JDK update.

**How to read this.** Phase 7 measured that OpenSearch is only **2–15% of a query's time** on the tutorial data
(ROADMAP 7.12); the rest is the engine. So no OpenSearch setting will make today's benchmark much faster. The gains
here are mostly in **resources**: disk, load time, heap and CPU per write. Those matter at the S4 scale (LDBC SNB on
AWS, [S4_LDBC_SCALE_TEST.md](S4_LDBC_SCALE_TEST.md)) and for the AWS bill. Each claim below is marked as
**measured upstream** (OpenSearch's own benchmark, on its own data), **expected** (our reasoning, not measured), or
**unverified**.

## Executive summary: top 5

| # | Pick | Effort | Expected benefit |
|---|---|---|---|
| 1 | **ZSTD stored-field codec** (`index.codec: zstd_no_dict`) on entity, relation and saved-results indices | S | Measured upstream: −30% disk, +14% write throughput, read latency flat. Relations are stored twice, so `_source` is most of our disk. |
| 2 | **Bulk-load profile**: refresh off and no replicas while a graph loads, then restore, refresh and force-merge | S-M | Expected: faster loads, fewer small segments and merges, less heap pressure during load. Pairs with the L5 batching fix. |
| 3 | **`_id` bloom filter** (`index.optimize_doc_id_lookup.fuzzy_set.enabled`) | S | Expected: cheaper writes. Every YANG-DB write uses a custom `_id`, so each one looks the id up first. In a fresh load most ids are new, and new ids are what the bloom filter answers off-heap. |
| 4 | **Concurrent segment search, done right**: on 3.x it is already on in `auto` mode, which only goes concurrent for aggregations. 7.10 should test `mode: all` and the slice count | S | Expected: lower latency on large single searches at scale 10 and above. Little or nothing at tutorial scale, and more CPU per query. |
| 5 | **Derived source** (`index.derived_source.enabled`) on entity and relation indices, as a measured experiment | M | Measured upstream: up to about 2× less storage (nyc_taxis −41%). It costs fetch time, and every `RETURN *` reads `_source`, so whether it pays off has to be measured. It may also change response bytes. |

Also recommended, not in the top 5:
- **7.19:** sort relation indices by source-vertex id. Do it together with 7.9, since both need a reindex.
- **7.20:** take shards and replicas from configuration. The quickstart is one node, yet it creates 3 shards and
  1 replica per index, so the cluster is always yellow and each index has more shards than its data needs.

## Feature table

"Used?" is YANG-DB at `main`. Effort uses the roadmap sizes. "Intro" is the first version that has the feature,
from release notes or docs; a feature older than 3.9 is listed because it is still unused and the question was
which features to adopt.

| Feature | Intro | What it does | YANG-DB fit | Benefit | Risk / compat | Effort | Used? |
|---|---|---|---|---|---|---|---|
| ZSTD codecs `zstd`, `zstd_no_dict` ([docs](https://docs.opensearch.org/latest/im-plugin/index-codecs/)) | OS 2.9 | Compresses stored fields (`_source`) with Zstandard; `index.codec.compression_level` 1–6, default 3 | High: `_source` is fetched on every hit and relations are stored twice | −30 to −35% disk, +7 to +14% write throughput (measured upstream, nyc_taxi) | Static (new indices only); not for k-NN indices (F16); snapshot restore needs a target that supports the codec | S | no |
| Refresh off during load (`index.refresh_interval: -1`), replicas 0, then force merge ([index settings](https://docs.opensearch.org/latest/install-and-configure/configuring-opensearch/index-settings/)) | all | Classic bulk-load tuning | High: loads are bulk-only (`LoadUtils`) | Faster loads, fewer merges (expected) | Data invisible until the final refresh; force merge needs temporary disk | S-M | no (graph-init refreshes `_all` at the end) |
| `_id` bloom filter `index.optimize_doc_id_lookup.fuzzy_set.*` ([settings](https://docs.opensearch.org/latest/install-and-configure/configuring-opensearch/index-settings/), [PR #11027](https://github.com/opensearch-project/OpenSearch/pull/11027)) | OS 2.12 | Bloom filter on `_id`; absent ids answered off-heap | High: every write has a custom id (`setId(node.getId())`, `INDEX` or `CREATE` op) | Faster upserts and creates, faster GETs of missing ids (expected; issue reports ~30% in a POC, unverified) | More heap while indexing; dynamic setting | S | no |
| Concurrent segment search ([docs](https://docs.opensearch.org/latest/search-plugins/concurrent-segment-search/)) | OS 2.12 GA (unverified); `auto` default since 3.0 (docs) | Searches segments of a shard in parallel slices; `auto` goes concurrent only when a request has aggregations | Medium: our hot path is filtered `terms` searches with no aggregations, so `auto` leaves it sequential | Lower latency on large searches (expected) | More CPU per query; `terminate_after` falls back to sequential | S | **partly**: `auto` is on by default; planned 7.10 |
| Intra-segment search ([PR #19704](https://github.com/opensearch-project/OpenSearch/pull/19704); 3.9 [#22531](https://github.com/opensearch-project/OpenSearch/pull/22531)) | OS 3.5; 3.6 metric aggs; 3.9 histogram/range aggs | Splits one large segment across slices | Low: only segments above `min_segment_size` (1M docs in the PR example); aggregation-oriented | At S4 scale only | Off by default; settings still evolving | S | no |
| Derived source ([docs](https://docs.opensearch.org/latest/mappings/metadata-fields/source/#derived-source), [blog](https://opensearch.org/blog/save-up-to-2x-on-storage-with-derived-source/)) | OS 3.1/3.2 (sources disagree) | Doesn't store `_source`; rebuilds it from doc values and stored fields | Medium: our field types are supported; nested (saved results) is not | Up to ~2× less storage (measured upstream) | Slower fetch; possible differences in value order, arrays and date format in responses; static | M | no |
| Index sort on the traversal key ([docs](https://docs.opensearch.org/latest/im-plugin/index-sorting/)) | all; Lucene 10.5 dense-range bulk scorer [#16080](https://lucene.apache.org/core/10_5_0/changes/Changes.html) | Orders docs in each segment | Medium: relations are queried by `entityA.id`, but sorted by their own id today | Locality for `terms` hits and stored-field blocks (expected, unmeasured) | Final setting: reindex; slower flush | M | **partly**: sorted by own id |
| Request cache ([docs](https://docs.opensearch.org/latest/search-plugins/caching/request-cache/)) | all; 3.10 cluster switch | Caches shard results; by default only `size: 0` requests, never scroll | Low-medium: counts and aggregations (`size(0)`) are already eligible by default | Repeat counts free | Invalidated on refresh | S (verify only) | implicitly yes, never measured |
| Tiered cache, 16 partitions by default in 3.9 ([#23032](https://github.com/opensearch-project/OpenSearch/pull/23032), [docs](https://docs.opensearch.org/latest/search-plugins/caching/tiered-cache/)) | OS 2.x (version unverified); 3.9 default change | On-heap plus disk tier for the request cache | Low: our cache use is small | — | Node-level setup | S | no |
| `skip_list` doc-values skipper ([numeric docs](https://docs.opensearch.org/latest/mappings/supported-field-types/numeric/), 3.2 [#18889](https://github.com/opensearch-project/OpenSearch/pull/18889), 3.3 [#19480](https://github.com/opensearch-project/OpenSearch/pull/19480)) | OS 3.2 numeric, 3.3 date and on by default for `@timestamp` / index-sort field | Lucene doc-values skip index for range queries | Low: helps only when values follow doc order; our property ranges don't follow the id sort; not for `keyword` | Range filters on sorted data | Pure overhead on uncorrelated data (docs) | S | no |
| Append-only index ([docs](https://docs.opensearch.org/latest/im-plugin/append-only-index/)) | OS 3.0 (unverified exact version) | Blocks updates and deletes; skips soft deletes and version tracking | **None**: rejects any bulk index action **with a custom document ID** | — | Incompatible with our ids | — | no (rejected) |
| Star-tree index ([docs](https://docs.opensearch.org/latest/search-plugins/star-tree-index/)) | OS 2.x experimental (version unverified); 3.1 flag removed (#18070) | Pre-aggregated cube for metric/bucket aggs | **None** for graph indices: needs append-only, no arrays | — | — | — | no (rejected) |
| Index-level search pruning, FieldDomain ([docs](https://docs.opensearch.org/latest/search-plugins/index-level-search-pruning/), [#22483](https://github.com/opensearch-project/OpenSearch/pull/22483)) | **OS 3.9** | Coordinator skips whole indices by a recorded date range | Low now: date fields only, write-blocked indices, not with PIT, default threshold 128 shard groups | F21 event indices, F9 TTL later | Needs ISM `publish_field_domains` | M | no |
| 3.9 query engine changes ([3.9.0 notes](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.9.0.md)) | **OS 3.9** | `constant_score` kept through filtered aliases (#22776), fewer cancellation checks in `advance()` (#22856), ordinal bucket keys for multi-terms (#21033) | Automatic | Lower query CPU (upstream claim) | None | — | yes (automatic) |
| Earlier automatic wins ([3.0](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.0.0.md), [3.4](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.4.0.md)) | OS 3.0–3.4 | `keyword` term queries unscored by default (#17889); faster `terms` query build on `keyword` (#19350); cached `StoredFieldsReader` for scroll (#20112); approximation framework for numeric range and sort | Automatic; the `terms` and scroll ones hit our hot path | — | None | — | yes (automatic) |
| Lucene 10.5 bulk scoring and SIMD ([news](https://lucene.apache.org/core/corenews.html), [changes](https://lucene.apache.org/core/10_5_0/changes/Changes.html)) | Lucene 10.5.0 | Bulk and vectorised scoring, dense filters into bitsets, concurrent grouping collectors | Automatic | — | — | — | yes (automatic) |
| Lucene 10.5.1 / 10.5.2 fixes | 10.5.1, 10.5.2 | `DocValuesRangeIterator.docIDRunEnd()` wrong run boundaries (range and ordinal-set queries could skip or mis-score docs); HNSW merge fixes | Correctness: we ship 10.6.0, which has them | — | — | — | yes |
| Lucene 10.6 doc-values sparse update overlays, `SORTED_NUMERIC` in-place updates | Lucene 10.6.0 | Doc-values updates without rewriting the column | Not exposed by OpenSearch | — | — | — | n/a |
| Lucene 10.5 columnar batch indexing API | Lucene 10.5.0 (experimental) | `IndexWriter.updateDocuments(…, ColumnBatch)` | Not exposed by OpenSearch | — | — | — | n/a |
| gRPC bulk and search ([docs](https://docs.opensearch.org/latest/api-reference/grpc-apis/index/)) | OS 3.0; not experimental since 3.2; 3.8 PIT | Protobuf transport instead of JSON over HTTP | Low now: we talk through `RestBridgeClient`; query coverage is still filling in | Less serialization CPU (expected) | Large client rewrite | L | no |
| Segment replication (`index.replication.type: SEGMENT`) | OS 2.x (version unverified) | Replicas copy segments instead of re-indexing | Multi-node AWS only | Less replica indexing CPU (upstream claim) | Final setting; only useful with replicas | S | no |
| Pull-based ingestion (Kafka, Kinesis) | OS 3.0 (experimental) | The shard pulls from a stream | Overlaps F10 | — | Experimental | L | no (F10 planned) |
| Index context ([docs](https://docs.opensearch.org/latest/im-plugin/index-context/)) | OS 2.17 (experimental) | Preset settings by use case | None: experimental, feature flag | — | — | — | no |
| k-NN 16-bit vectors, 2-bit and 4-bit quantization | OS 3.9 (**unverified**, from AWS coverage) | Smaller vectors | F16 | Memory per vector | — | — | planned F16 |

## Detailed write-ups of the top picks

### 1. ZSTD codec on graph and saved-results indices (7.15, S)

**Change.** Add to the index settings:
```json
{ "index.codec": "zstd_no_dict" }
```
Use `zstd_no_dict` for entity and relation indices: it has the best write throughput and read p90. Use `zstd`
(dictionary, a smaller index) for the saved-results indices (`projection_*`), which are written once and read seldom.
Leave `index.codec.compression_level` at 3.

**Where.**
- `ElasticIndexProviderMappingFactory.getSettings()`
  (`fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/opensearch/ElasticIndexProviderMappingFactory.java`).
- `projectionSettings()` in the same file.
- The legacy `_template` files under `distribution/`.

Make it a config key (`opensearch.index.codec`, default `zstd_no_dict`), so k-NN indices (F16) can opt out. The
ZSTD codecs are not allowed on k-NN indices.

**Effect.**
- **Measured upstream** (nyc_taxi): `zstd_no_dict` gives −30% disk, +14% write throughput, write p90 −5% and
  read p90 −2%; `zstd` gives −35% disk and +7% write throughput.
- **Expected for us:** a similar disk cut. Our documents are small and many, and relations are stored twice, so
  `_source` is a large share of the store.

**Measure.** Run `benchmarks/engine/bench.py --load` at scale 10 on two clusters, with and without the codec. Compare:
- store size, from `GET _cat/indices?bytes=b` (add a `--store` report to the harness, a few lines);
- load time;
- the usual p50 and OpenSearch ops. CI's 10% gate covers the latency side.

**Risks.**
- The setting is static, so only new indices get it; existing graphs need a reindex or a reload.
- A snapshot restore needs a target cluster that supports the codec.
- Whether Amazon OpenSearch Service accepts these codec values on our target version is **unverified** (open
  question 2).
- ZSTD uses more CPU per block than LZ4 to decompress. Upstream read latency stays flat, but our fetches are
  many small hits, so the bench has to confirm it.

### 2. Bulk-load profile (7.16, S-M; overlaps L5 and F10)

**Change.** Around a graph load (`DefaultGraphInitiator` / `LoadUtils.load`):
1. Before the load, set `index.refresh_interval: -1`. Also set `index.number_of_replicas: 0`, but only when the
   configured replica count is above 0.
2. Load, in batches (the L5 fix).
3. Restore both settings, then refresh the loaded indices only. Today the code refreshes `_all` (`DefaultGraphInitiator`
   lines 86–210), which also refreshes unrelated indices.
4. Optionally, `POST <indices>/_forcemerge?max_num_segments=1` after a full initial load of a read-mostly graph.

Do the force merge only on an explicit `?optimize=true` or on initial loads, not on incremental ones.

Keep `index.translog.durability` at `request`. `async` would discard acknowledged writes on a crash, which a
database shouldn't do by default. Offer it as a documented opt-in for disposable bulk imports only.

**Where.**
- `fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/ontology/schema/load/DefaultGraphInitiator.java`
- `fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/ontology/schema/load/LoadUtils.java` (lines 69–90).
- Use a `try`/`finally`, so a failed load still restores the settings.

**Effect.**
- **Expected.** Without refreshes, a bulk stops producing a new small segment every second, and those segments
  stop costing merges. Without replicas, the cluster doesn't index the same data twice during the load.
- A force-merged graph has one segment per shard: smaller, fewer files, and searched without per-segment overhead.
  That is a lasting search-side gain for a static graph.
- Not measured.

**Measure.** Load time for scale 10 through `docker/e2e/load_tutorial.py` (chunks of 20,000 rows). Also record the
segment count (`GET _cat/segments`) and heap during the load, then run the bench on the merged graph.

**Risks.**
- Data written during the load is invisible until the final refresh. That is already the case today, because loads
  end with a refresh.
- A crash mid-load leaves the settings changed, so restore them in `finally` and again at service start.
- A force merge needs temporary disk (up to the index size), and must not run on indices that keep taking writes.

### 3. `_id` bloom filter (7.17, S)

**Change.** Add to the entity and relation index settings:
```json
{ "index.optimize_doc_id_lookup.fuzzy_set.enabled": true }
```
Keep `false_positive_probability` at its default of 0.20.

**Where.** `ElasticIndexProviderMappingFactory.getSettings()`. The setting is dynamic, so existing indices can turn
it on without a reindex.

**Why it fits.**
- Every YANG-DB write carries its own `_id` (`LoadUtils.buildIndexRequest`: `.setId(node.getId())`, op `INDEX` for
  UPSERT or `CREATE`). So OpenSearch must check each id against every segment before writing.
- In a fresh load almost every id is absent: the negative case that the bloom filter answers off-heap.
- The counter ids in `BasicIdGenerator` are GET and update on a separate small index, so they aren't affected.

**Effect.**
- **Expected**: faster writes as segment counts grow. The upstream proposal cites about 30% in a POC (issue #4489;
  **unverified** for our data).
- Searches by `terms` on our id field are not helped: the filter is on `_id` only.

**Measure.** Load time and indexing `index_time_in_millis` from `GET _stats/indexing`, at scale 10, with and
without the setting. Also watch heap during the load on the quickstart's 512 MB heap.

**Risk.** The docs say it uses more heap at indexing time, and that matters on the 512 MB quickstart. If 7.16 lands
first, a single-segment graph gains little.

### 4. Concurrent segment search: correct and run 7.10 (S)

**What's true on 3.x.** Since OpenSearch 3.0, concurrent segment search is on by default, in mode `auto`. In `auto`,
with no plugin deciders, a request takes the concurrent path only when it has aggregations. The default slice
count is `max(1, min(cpus/2, 4))`. So YANG-DB already runs concurrent search for:
- `DerivedVertexSearch` (a `terms` aggregation);
- the saved-results aggregate (`ProjectionAggregator`);
- dashboard counts.

It does **not** run concurrently for the traversal hot path: filtered `terms` searches with no aggregations.

**Change to test.** On the bench cluster only:
```json
PUT _cluster/settings
{ "persistent": { "search.concurrent_segment_search.mode": "all",
                  "search.concurrent.max_slice_count": 2 } }
```
If it wins, set the index-level `index.search.concurrent_segment_search.mode` on graph indices, so the engine
doesn't depend on a cluster-wide switch.

**Effect.**
- **Expected:** a gain only for searches over many large segments (scale 10 and above, and S4). Pick 2's force
  merge makes segments fewer and larger, which favours intra-segment search (OpenSearch 3.5+) over slices. Revisit
  at S4 scale.
- At tutorial scale, expect noise and more CPU.

**Measure.** Run the bench at scale 1 and scale 10 for `auto`, `all` with 2 slices and `all` with 4. Report p50 and
node CPU (`_nodes/stats/os`).

**Risk.** More CPU per query when many clients search at once; the docs recommend a low slice count. Aggregations
also get an extra error bound on `terms` counts (`doc_count_error_upper_bound`).

### 5. Derived source, as an experiment (7.18, M)

**Change.** Add `index.derived_source.enabled: true` to the entity and relation indices of a test graph.
- The setting is static, so it needs a new index.
- Our mapped types (`keyword`, `text`, `date`, numerics, `geo_point`) are all supported.
- Saved-results indices are excluded: they use `nested`, which derived source doesn't support.
- No mapping we generate uses `copy_to`, `ignore_above` or `normalizer`. Check sample ontologies for them.

**Where.** `ElasticIndexProviderMappingFactory.builder(...)`, behind a per-ontology or config flag.

**Effect.**
- **Measured upstream:** up to about 2× less storage (nyc_taxis −41%; AWS cites −58%).
- **Expected for us:** a smaller cut, because our documents are small and have many keyword fields that already
  have doc values.
- Fetch gets slower: every hit has to be rebuilt, and 30 of 31 documented queries are `RETURN *`. Q15 / 7.11 only
  narrowed this for `RETURN` lists.
- GETs served from the translog before a refresh are slower (the docs say so). This affects the counter-id path only
  if it ran on these indices, which it doesn't.

**Measure.**
- Bench at scale 10 with the store-size report.
- Responses must be **byte-for-byte identical** to main, which earlier phases already check.

**Risks (changes query answers, so Opus).**
- A rebuilt document may differ from the stored one: multi-valued fields come back in doc-values order,
  de-duplicated, and dates and geo points may come back normalized (expected from how doc values work;
  **unverified** for each type).
- Combine with pick 1 only after each has been measured alone.

## Considered and rejected

- **Append-only indices.** They reject bulk index actions with a custom document ID, as well as updates and upserts.
  Every YANG-DB entity, relation and saved row has its own id, and UPSERT maps to `INDEX`. The 3.6 adaptive bulk
  shard selection depends on it, so it is out too.
- **Star-tree.** It requires `index.append_only.enabled: true` and supports no arrays. Our aggregations are small
  and ad hoc (F22 saved results), not a fixed cube.
- **`skip_list` on numeric and date properties.** It helps range queries only when values follow doc order. Ours
  are sorted by id, so for properties it would be overhead. `keyword` isn't supported. It becomes useful only for
  event indices with `@timestamp` (on by default since 3.3), which aren't ours to configure (F21).
- **Index-level search pruning (3.9).** It needs date fields, write-blocked indices and more than 128 shard groups
  by default, and doesn't apply to PIT. Revisit with F9 TTL and time-partitioned indices.
- **Intra-segment search (3.5–3.9).** Only for segments above a million docs, and aimed at aggregations. Revisit
  at S4 scale with pick 4.
- **`translog.durability: async` by default.** It loses acknowledged writes on a crash. Opt-in only (pick 2).
- **Tiered (disk) request cache.** Our request-cache use is small, so it isn't worth the node setup.
- **gRPC transport.** The engine, not serialization, dominates latency (7.12). Query coverage is still filling in
  release by release, and adopting it would mean a client rewrite (L). Revisit if F28 or agent workloads need it.
- **Pull-based ingestion.** Experimental. F10 (streaming loads) covers the need. Revisit there.
- **Index context.** Experimental, behind a feature flag.
- **Lucene 10.5 columnar batch indexing and 10.6 doc-values overlays.** Not exposed through OpenSearch.
- **Bitmap `terms` filter (2.17, `bitmap64` in 3.6).** Needs numeric ids. Ours are strings like `Dragon_1`.

## Proposed roadmap (ordered)

| Order | Item | Size | Depends on |
|---|---|---|---|
| 1 | **7.15** ZSTD codec on new graph and saved-results indices, as config; store-size report in the bench | S | — |
| 2 | **7.16** Bulk-load profile (refresh off, no replicas, restore, scoped refresh, optional force merge) | S-M | together with the L5 fix |
| 3 | **7.17** `_id` bloom filter on entity and relation indices | S | measure after 7.16 |
| 4 | **7.10** (existing, corrected) concurrent search `all` vs `auto`, slice count 2 and 4 | S | 7.16 for realistic segments |
| 5 | **7.20** Shards and replicas from configuration (quickstart: 1 shard, 0 replicas; AWS: by size) | S | — |
| 6 | **7.18** Derived source experiment, byte-for-byte response check | M | 7.15 measured first |
| 7 | **7.19** Sort relation indices by source-vertex id (`entityA.id`) | M | 7.9 (same reindex), evidence from 7.12 |

7.15–7.17 and 7.20 each change index settings, so their PRs must update `docs/deploy/aws.md`.

## Open questions

1. **Planner counts and the request cache.** ROADMAP Phase 7 says the planner's count queries never use the request
   cache. By default OpenSearch caches every `size: 0` search (not scroll), and the counts we found use `size(0)`.
   Check with `GET _nodes/stats/indices/request_cache` during the bench whether they hit.
2. Does Amazon OpenSearch Service accept `zstd` / `zstd_no_dict` and the `_id` bloom setting on our target version?
   Not checked; answer it in the F1 / AWS blueprint work.
3. Pick 5: which response differences are acceptable, if any? The bench's byte-for-byte check answers this, but
   the owner decides whether "same rows, values reordered" is a behaviour change.
4. 7.20: should the quickstart default to 1 shard and 0 replicas? The replica can't be assigned on one node anyway.
   And what should the AWS defaults be?

## Notes

- `docs/revival/OPENSEARCH_MIGRATION.md` line 133 still says Lucene is "pinned `8.10.1`". That was the 1.3 era; the
  pom now pins 10.6.0. It is a historical planning table, so this review leaves it as it is.
- Sources: OpenSearch release notes
  [3.0.0](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.0.0.md)
  through [3.9.0](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.9.0.md),
  [3.10.0](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.10.0.md),
  [3.10.1](https://github.com/opensearch-project/OpenSearch/blob/main/release-notes/opensearch.release-notes-3.10.1.md);
  the OpenSearch documentation pages linked in the table; [Lucene news](https://lucene.apache.org/core/corenews.html)
  (10.5.0, 10.5.1, 10.5.2, 10.6.0) and [Lucene 10.5.0 changes](https://lucene.apache.org/core/10_5_0/changes/Changes.html).
  The 3.9 k-NN vector-size features come from AWS coverage only (unverified).
