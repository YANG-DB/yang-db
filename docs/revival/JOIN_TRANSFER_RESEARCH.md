# Joining across indices and nodes: how the ids should travel

Status: **research only** (2026-12-26). No engine code changed. Related: ROADMAP 7.9 and F5 (routing), F31 (staged
execution), and the [OpenSearch 3.9 feature review](OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md), which set the bitmap
filter aside because our ids are strings. Code references are to `main` at `0befacac2`. Steps
marked *estimate* are not measured, and anything we could not confirm from a source is marked **unverified**.

## The question

A hop in a graph query is a join. The ids found by one step become a filter on the next search, and that search runs
on other shards, usually on other nodes. What is the most efficient way to send those ids? Would a Bloom filter do
it? Would it be better to store the documents that join on the same shard (co-location)?

## Short answer

1. **Not a Bloom filter.** OpenSearch has no query that takes one. A receiver cannot list the ids in a Bloom filter,
   so it must test every candidate document instead of looking ids up in the index. Its false positives also grow
   with the size of the *index*, not of the filter: in our test a 1,000-id filter returned 33% extra rows.
2. **For numeric ids, a roaring bitmap is the better filter.** It is exact and OpenSearch supports it. With 200,000
   densely numbered ids, one bitmap search took 12 ms and 86 KB. The same ids as strings took 326 ms and 3.1 MB in
   chunks of 10,000, as today, or 185 ms in the largest chunks allowed. Our ids are strings, so using a bitmap needs a
   numeric id field and a reindex.
3. **Sending the ids is probably not our bottleneck.** A search for 10,000 ids took about 16 ms when it only counted the
   matches and about 94 ms when it returned the first 10,000 documents. An earlier benchmark raised the chunk from 1,000 to 10,000 ids: OpenSearch did
   half the work and end-to-end latency did not improve ([benchmark, phase 7.4](../benchmark.md#phase-74-growing-bulks)).
4. **The larger gain should be reading fewer rows:** when the far side of a hop is the smaller set, send *its* ids too,
   so that the shards drop the rows we would throw away. This needs no reindex.
5. **Co-location saves work only when a hop starts from few ids**, and it needs a reindex. It makes "id to its
   relationships" cheaper. It never makes OpenSearch join two indices.

**Recommendation:** measure real hops first (step 0 below), then build the far-side filter (step 1) if the numbers
support it. Everything else waits for a measured need.

## 1. What the engine does today

One hop, Person to Horse through `Own`, is up to two searches per chunk of ids:

```
persons (ids in the engine) -> search `own`   : terms entityA.id [ids] + direction = out
relationships read back     -> search `horse` : terms _id [far ids]    + the Horse filter
```

The second search is skipped when the far end has no documents of its own, and the first when the far id is already on
the vertex (`canDoWithoutQuery`). All ids pass through the engine: data nodes never send ids to each other.

Paths below are shortened. `unipop/` is `fuse-dv/fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/`, `core/` is
`fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/`, and `epb/` is
`fuse-dv/fuse-dv-epb/src/main/java/com/yangdb/fuse/epb/plan/`.

| Fact | Where |
|---|---|
| Relationship search: ids become one `terms` filter on the near end's id field, always as strings | `unipop/controller/common/appender/EdgeBulkSearchAppender.java:65-69` |
| Far-end search: ids become a `terms` filter on `_id`, or on the mapped id field | `FilterBulkSearchAppender.java:56-60` (same folder), `unipop/controller/search/translation/ContainsQueryTranslator.java:42` |
| Chunk size: 1,000 ids, doubling to 10,000 | shipped Dragons `application…conf:67-69`, `GrowingValueSupplierFactory.java:53-57` |
| Without those settings the chunk is 1,000 | `core/ExecutorModule.java:408-412` |
| Chunks run one after another, each read lazily | `unipop-core/…/vertex/UniGraphVertexStep.java:116-117` |
| Ids are distinct within a chunk only: an id that returns in a later chunk is searched again | `unipop-core/…/bulk/DistinctBulkIterator.java:93-106` |
| One chunk sends one search per vertex type, and one per source type for relationships stored in entity documents | `UniGraphVertexStep.java:134-144`, `unipop/controller/discrete/DiscreteVertexController.java:113` |
| Dragons ids are strings, mapped as `keyword` | `Dragons.json`, `core/opensearch/ElasticIndexProviderMappingFactory.java:631,654` |

**Searches per step.** With the shipped settings: 10,000 ids take 4 searches, 50,000 take 8, 200,000 take 23, and
1,000,000 take 103. Each one goes to every shard of the index.

**Limits.**
- OpenSearch refuses more than 65,536 terms in one query (`index.max_terms_count`). Our chunk of 10,000 is far below
  it. Nothing checks `unipop.bulk.max` against that limit, so a larger setting would fail at query time.
- The neighbourhood cursor sends one `ids` filter: 10,000 ids by default, at most 65,536
  (`core/cursor/discrete/NeighbourhoodCursor.java:86-88`).
- Traversal budgets stop a query first. The shipped values are 1,000,000 ids entering a hop, 5,000,000 nodes, 100,000
  relationships per node and 10 minutes (`application…conf:100-105`). The hop's ids are counted before the search is
  sent (`unipop/controller/common/BudgetedSearch.java:55-60`).

**Relationships are stored twice.** Each has an `.out` and an `.in` document with the ends swapped
(`core/ontology/schema/load/CSVTransformer.java:218`). A walk in either direction is therefore a search on
`entityA.id`. The far end is always the *other* key.

**Derived entities** (values of a field, with no documents of their own) are found by a `terms` aggregation capped at
10,000 values (`unipop/controller/discrete/DerivedVertexSearch.java:64,142`). They need no far-end search: a filter on
them runs in the engine's memory (`DiscreteVertexFilterController`).

**Routing: the code exists, but nothing is routed.**
- The loaders and the projection writer create every document without a routing value (`CSVTransformer.java:194,237`,
  `EntityTransformer.java:139,161`, `ProjectionTransformer.java:111`).
- The index provider format has no routing setting: the schema factory never sets one
  (`core/ontology/schema/GraphElementSchemaProviderJsonFactory.java`, vertices at 328-374, relationships at 440-480).
- The step that would route relationship searches is commented out (`DiscreteVertexController.java:272`).
- A search with more than 50 routing values drops them all (`NormalizeRoutingSearchAppender.java:39`, set to 50 in
  `DiscreteVertexController.java:277`).

**The planner** counts every entity it could start from, with that entity's filter, and starts at the smallest
(`epb/extenders/InitialPlanGeneratorExtensionStrategy.java:67-88`, `epb/estimation/count/CountCostEstimator.java:85`).
Longer plans inherit the start's cost (`epb/modules/EpbDfsCountBasedRedundantModule.java:98-106`), so it does not
estimate how many relationships a hop will read. An older planner has a two-sided join step (`JoinStep`), but the
shipped configuration does not use it, and as wired it does not push ids from one side to the other.

## 2. What OpenSearch offers

Checked in the documentation for 2.19 and 3.9 and in the source at tags 2.19.7, 3.9.0 and 3.10.1. "Tested" means tried
on a 2.19.7 container. Nothing was run on 3.9 or 3.10.1.

| Capability | What we found | 2.19.7 | 3.9 / 3.10.1 |
|---|---|---|---|
| [`terms`](https://docs.opensearch.org/latest/query-dsl/term/terms/) | At most 65,536 terms by default; `index.max_terms_count` is a dynamic index setting. The docs advise sending long lists sorted | tested | same check in source |
| `terms` with [`value_type: bitmap`](https://docs.opensearch.org/latest/query-dsl/term/terms/#bitmap-filtering) | A base64 roaring bitmap counts as one term, so the limit does not apply | `integer` only; `long` is refused (tested) | `integer` and `long` (source) |
| Bitmap on a `keyword` field | **Returns no rows and no error**: the bitmap is read as an ordinary term | tested | not tested |
| `terms` lookup by document id | The ids come from one document. The 65,536 limit still applies to a list, not to a stored bitmap | tested | documented |
| `terms` lookup by query | The ids come from every matching document | not available | since 3.2; the lookup may match [1,024 documents by default](https://docs.opensearch.org/latest/query-dsl/term/terms/#terms-lookup-by-query), or the request fails |
| [`_routing`](https://docs.opensearch.org/latest/mappings/metadata-fields/routing/) | `?routing=a,b` searches only the shards of those values. The docs say a `terms` filter on `_routing` does too; in our test it still went to all 3 shards | tested | documented |
| [`join` field](https://docs.opensearch.org/latest/mappings/supported-field-types/join/) | Parent and child must be in the same index and on the same shard. [`has_child`](https://docs.opensearch.org/latest/query-dsl/joining/has-child/) is documented as slower than other queries | documented | documented |
| Bloom filter as a query | None found in the docs. The [`fuzzy_set` index setting](https://docs.opensearch.org/latest/install-and-configure/configuring-opensearch/index-settings/) is a Bloom filter, but it only speeds up lookups by `_id` inside a shard | none | none |
| [`script` query](https://docs.opensearch.org/latest/query-dsl/specialized/script/) | Can test a Bloom filter per document. Documented as expensive | tested | documented |
| [PPL `join`](https://docs.opensearch.org/latest/sql-and-ppl/ppl/commands/join/) | Joins two indices; reads at most 50,000 rows of a subsearch by default | not checked | documented for 3.9 |

**Amazon OpenSearch Service.**
- It accepts [custom plugins](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/custom-plugins.html),
  including ones that add query types (`SearchPlugin`), so a Bloom query plugin is possible in principle.
- That page says "2.15 or later" in one place, but every version it names is a 2.x one. Support on 3.9 is
  **unverified**.
- The separate [Optimized engine](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/optimized-log-analytics-queries.html)
  supports joins in PPL and SQL. It does not support scroll, `must_not` or vector fields, all of which YANG-DB uses, so
  it is not a drop-in option.
- Whether the service lets you change `index.max_terms_count` is **unverified**.

## 3. A small measurement

**Setup.** One throwaway OpenSearch 2.19.7 container (1.5 GB heap) on an Apple M3 laptop, since removed. The data was
synthetic, shaped like our relationship documents: 1,000,000 `Own` relationships stored twice, 500,000 possible
persons, 3 shards, query cache off. Ids were picked at random. Each figure is the median of 7 runs after 3 warm-up
runs, client side.

**What it can and cannot show.** These are bare OpenSearch searches, not engine queries. One node means no network
between nodes, so the cost of fan-out is not visible.

**Filter only** (count the matches, return no documents):

| Ids sent | Strings, chunks of 10,000 | Strings, chunks of 65,536 | Integers, chunks of 65,536 | Bitmap | Lookup of a string list | Lookup of a bitmap |
|---:|---:|---:|---:|---:|---:|---:|
| 1,000 | 4 ms, 16 KB | same request | 6 ms, 7 KB | 6 ms, 3 KB | 6 ms | 11 ms |
| 10,000 | 16 ms, 154 KB | same request | 13 ms, 66 KB | 10 ms, 26 KB | 15 ms | 10 ms |
| 50,000 | 80 ms, 771 KB | 51 ms, 771 KB | 33 ms, 331 KB | 12 ms, 86 KB | 47 ms | 11 ms |
| 200,000 | 326 ms, 3,085 KB | 185 ms, 3,082 KB | 126 ms, 1,325 KB | 12 ms, 86 KB | over the limit | 11 ms |

- This is the second of two full runs. The first was slower at 10,000 ids and below (for example 21 ms instead of
  16 ms) and within 8% at 50,000 and above.
- A lookup sends 0.3 KB or less, but the ids must be written first. That took 8 ms for 10,000 string ids, 24 ms for
  50,000, and 9 ms for a bitmap of 200,000.
- The bitmap stops growing because the ids fill a dense range of 500,000 numbers. Sparse numbers compress less.
- The first column uses fixed chunks of 10,000, so 200,000 ids are 20 searches. The engine's growing chunks make 23.

**With documents returned.** 10,000 ids, first page of 10,000 documents: 94 ms with strings, 71 ms with a bitmap.

**A Bloom filter as a script query:**

| Ids | Filter | Time | Rows returned | Correct rows | Extra rows |
|---:|---:|---:|---:|---:|---:|
| 1,000 | 16,384 bits | 15 ms | 2,674 | 2,008 | 33% |
| 10,000 | 131,072 bits | 17 ms | 22,356 | 20,182 | 11% |

The script tested all 1,000,000 outgoing relationships each time, so its cost should grow with the index. We measured
only one index size.

**Routing**, on a copy routed by `entityA.id`: one id searched 1 shard instead of 3, and the 10 and 50 ids we tried
searched all 3. Every case took about 1 ms, so there was no time difference to see on one node.

## 4. The options compared

| Option | Exact | Reindex | What it saves | What it costs or cannot do |
|---|---|---|---|---|
| Far-side filter (smaller side first) | yes | no | Rows read, sent and dropped | One more search; only helps when the far side is small |
| Larger or sorted chunks | yes | no | Searches per hop: 50,000 ids in 51 ms instead of 80 ms | Slower first page if chunks *start* large; more memory per request |
| Bitmap | yes | yes, for a numeric id | Bytes and filter time above about 10,000 ids | Integers only on 2.19; wrong field type fails silently |
| Lookup from a stored id set | yes | no | Engine-to-cluster bytes when a set is reused | A write first; needs write permission; same 65,536 limit for strings |
| Bloom filter | **no** | no | Fewer bytes than a list | Script or plugin, a test per document, a re-check |
| Co-location by routing | yes | yes | Shards searched per hop when few ids | Nothing for large sets as built; skew; cannot join two indices |

**Smaller side first.**
- The planner already starts at the smallest entity. It does not see a small far side behind a large hop. Example: one
  person (count 1) who owns 90,000 things, joined to 100 matching horses. It starts at the person and reads all 90,000
  relationships. Above 100,000 per node the shipped budget refuses the query (`maxEdgesPerNode`).
- A far-side filter would fetch the 100 horse ids first and add `terms entityB.id [100 ids]` to the relationship
  search. The count of both ends is already taken during planning.
- It does not help a single hop whose two sides are both large, or a hop whose far side has no filter.
- Where the filtered property is already copied onto the relationship document (redundant fields), the engine can
  filter there today, and this adds nothing.
- Risks the design note must settle:
  - The far set must be complete. A truncated set, or one read before a later write, would silently drop rows. The
    planner's counts are cached, so the real size has to be checked when the ids are read. Above the cap, fall back
    to today's search.
  - `OPTIONAL` and `NOT` patterns and derived entities (capped at 10,000 values) need their own rules, or are left out.
  - The far ids are sent again with every chunk of near ids.
  - Budgets would count fewer relationships, so some queries refused today would succeed.

**Chunking.** Raising `unipop.bulk.max` to 50,000 is only a setting. Phase 7.4 suggests the end-to-end gain would be
small, so measure it before changing the default.

**Bitmaps.** Relationship documents need a numeric copy of each end's id, and entity documents one of their own id.
Either the source ids are already integers, or a load has to assign numbers and keep the mapping. Hashing strings into
numbers is not exact: two ids can collide, so results would need a re-check. With 2.19 the numbers must fit an
`integer`.

**Lookup from a saved projection.** A projection stores one document per row, not one document holding all the ids. A
lookup by document id therefore cannot use it. A lookup by query can (3.2 and later), but only up to 1,024 rows by
default. It would need a separate "id set" document. That is worth it when several searches or engines reuse the same
set, not for a single hop.

**Co-location.**
- *What it gives.* With each copy routed by its own `entityA.id`, "id to its relationships" touches one shard per id,
  in both directions, because there are two copies.
- *What it does not give.* The far-end search is always by the other key, so it still goes everywhere. OpenSearch also
  has no join between two indices, even if both documents sit on the same node. The `join` field needs a single index,
  and a relationship has two parents that usually live on different shards.
- *It fades quickly.* A search with *n* ids on *s* shards touches about `1 - (1 - 1/s)^n` of them. On 3 shards that is
  33% for 1 id and 98% for 10. On 10 shards it is 10%, 65% for 10 ids and 99% for 50. A large hop gains only if the
  engine splits the ids by shard and sends each shard its own part, which is new code.
- *What it costs.* A reindex. All relationships of a very connected node also land on one shard.
  `index.routing_partition_size` spreads them, and gives back part of the saving.
- *Migration risk.* Loading a relationship again with a different routing value can leave two documents with the same
  `_id` on different shards, and reading or deleting it by id then needs the routing value.

**Several engines.** Today no engine sends ids to another; each query runs in one engine. If one query is ever split
across engines (ROADMAP F31), the set to exchange should be a roaring bitmap when ids are numeric, and a sorted,
compressed list when they are strings. For 10,000 of 500,000 numeric ids the bitmap was about 20 KB before base64. A
Bloom filter with 1% false positives would be about 12 KB (calculated). That is a small saving for losing exactness and
the ability to list the ids, which the receiver needs to build its next `terms` filter.

**When a Bloom filter would make sense:** string ids, a set far above 65,536, a search that already reads most of the
index, and a receiver that re-checks each row. That means a custom plugin. We have no measured case like it.

## 5. Measurement plan

Goal: find out which part of a hop costs the most, on real engine queries, before building anything.

**Where.** Throwaway containers, volume and network only, with OpenSearch 2.19.7 and the engine. Never the
`docker_opensearch-data` volume. One Docker writer at a time, and everything removed afterwards.

**Data.** The generated 10,000,000 Horse rows of the AWS smoke test are entities without relationships, so they can
measure a filter on ids but not a hop. For hops, use `benchmarks/engine/scale_data.py`: about 455 copies of the
tutorial data give about 10,000,000 rows. The copies are separate graphs, so add one generated owner with 90,000
relationships for the hub case, under the shipped limit of 100,000 per node. Start with 45 copies (about 1,000,000 rows) and go on only if the disk and the load
time allow it.

**Queries:** a selective start; starts of 1,000, 10,000, 50,000 and 200,000 ids; a two-hop query whose last entity has a
small filter; and the hub case. Run each with 1 and 3 shards. One copy has 1,000 dragons, its largest entity type, so
45 copies reach a start of 45,000 ids and 455 copies reach 455,000.

| Measure | How |
|---|---|
| Ids entering each hop, distinct and repeated across chunks | `?profile=true`, and the search slow log |
| Searches (chunks) per hop, and shards per search | profile `requests`, `_shards.total` |
| Bytes of filter sent, and of documents returned | a counting proxy, or the client's request log |
| Rows read against rows kept after the far-end filter | profile `hits` per step |
| Time in OpenSearch against time in the engine | profile `opensearchMs` against `ms` |
| Engine peak heap | JVM flight recording |

**Approaches:** today's settings; `unipop.bulk.max` at 50,000; sorted ids; the far-side filter; a bitmap on an added
integer field; a routed copy. Those the engine cannot send yet are replayed directly against OpenSearch with the
captured ids. Report the median and range of at least 7 runs after warm-up, and check that every approach returns the
same rows.

**What the results decide:**
- Build step 1 if at least one realistic query keeps less than half the rows it reads.
- Consider bitmaps if replaying a query's searches with a bitmap cuts its end-to-end time by over 20%.
- Consider routing if small hops on 3 or more shards, on more than one node, are slowed by fan-out. One local node
  cannot show this.

The two thresholds are proposals, not findings.

## 6. Recommendation, by value for effort

All sizes, costs and hours are *estimates*, using the $5 to $6 per unit ($10 for new territory) and about 0.32 active
hours per unit in [EFFICIENCY.md](agents/EFFICIENCY.md).

| Order | Step | Condition | Units | Model | Cost | Active hours |
|---:|---|---|---:|---|---:|---:|
| 0 | Run the measurement plan | none | 3 | Sonnet; Opus reads the results | $15–18 | ~1 |
| 1 | Far-side filter: when the far side's count is small, send its ids with the relationship search | step 0 shows rows read and dropped | 5 | Opus | $25–50 | ~1.6 |
| 2 | Sort each chunk's ids, warn at startup when `unipop.bulk.max` is above 65,536 (the index limit can be raised), choose its default from step 0 | none for the warning; step 0 for the default | 1 | Opus | $5–6 | ~0.3 |
| 3 | Route relationships by their near end, as an index provider setting (ROADMAP 7.9) | fan-out hurts on several nodes | 8 | Opus | $40–80 | ~2.6 |
| 4 | Bitmap filter for ontologies with integer ids, refused on any other field type | filter time matters and a user has integer ids | 5 | Opus | $25–50 | ~1.6 |
| 5 | Shared id sets between engines: bitmap, or compressed list | only as part of F31 | sized with F31 | Opus | not estimated | not estimated |
| – | Bloom filter | not recommended | – | – | – | – |

Steps 1, 3 and 4 change how queries are answered or stored, so each needs a design note and the owner's approval.

## 7. Not verified

- Any end-to-end engine query: the figures in section 3 are bare searches on synthetic data.
- Any behaviour on more than one node, and any AWS domain.
- Bitmap and lookup-by-query behaviour on 3.9 and 3.10.1, beyond the documentation and source.
- Whether sorting the ids helps. The documentation says so; we did not measure it.
- Custom plugins on an Amazon OpenSearch Service 3.9 domain.
