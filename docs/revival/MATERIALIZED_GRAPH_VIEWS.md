# Materialized graph views: proposals

Status: **proposal, not scheduled**, 2026-12-07. No code changes. Nothing here is measured: every benefit below is a
hypothesis that needs the spike and cost card of the last section before it becomes a plan.

**The idea.** When a user already has OpenSearch indices, YANG-DB can offer to build derived indices on top of them
(edge indices, summaries, rollups) that make the graph queries cheaper to run, and to aggregate over. It came up in
the review of [OpenSearch 3.9 / Lucene 10.5](OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md), where append-only indices
were rejected for the loader but look better for an index that is built once and then only read.

## 1. What is already in scope

| Roadmap item | What it is | Gap for this idea |
|---|---|---|
| **F22**, F22.3 | Saved query results in one index per ontology (`projection_<ontology>`), with list, delete and expire | Per query and per result set, not a view of the graph itself |
| **F22.4** | Query a saved result as a graph, through an F21 mapping | Same: the input is a result set |
| **F31** | Staged execution with temporary per-query indices, dropped when the query ends | Temporary by design |
| **F31.4** | Shortcut relationships precomputed by transforms, used by the planner (the Flights `Route` example) | Covers one of the cases below (V1) |
| **F32 / F33** | The mapping assistant recognises how existing indices are laid out and suggests an ontology | Maps what exists; it does not create new indices |
| **7.9, F5** | Routing relationships with their source entity | A property of the index, not a derived index |

**Not covered:** a durable index that YANG-DB or an operator builds from the user's existing indices to serve graph
queries, with a build strategy, a freshness contract and a cost model. That is this document.

## 2. The model every case shares

- **View definition:** the source indices, the shape of the derived documents, how it is built and how often.
- **Build, two ways:** (a) an OpenSearch transform (Index Management plugin; composite aggregations written to a new
  index, optionally continuous); (b) a build job run by the fuse service that reads with sliced point-in-time
  searches and writes in batches (the 7.16 load profile applies). Whether Amazon OpenSearch Service offers transforms
  on the target version is **unchecked**.
- **Swap, don't update:** build into a new index and move an alias, then drop the old one. This also makes append-only
  usable (ids are generated, so a re-run into the same index would duplicate), and star-tree, which the review says
  requires append-only. Both are unverified for 3.10.1. The deterministic edge key lives in a field, not in `_id`.
  Check first that no code path fetches edges by `_id`.
- **Freshness contract:** a view is a snapshot with a build time. Responses that read a view say so (a header or a
  profile field, see F3). Answers must not silently change: a view is **opt-in** per ontology or per query.
- **Cost:** storage (a multiple of the source), build time, load on a cluster that often serves production search,
  and write permission (already a gate for F22 and F31).

## 3. Cases, safest first

**V1. Shortcut relationships** (already F31.4). Airport → Airport `Route` from flights; any two-hop path that deep
queries repeat. *Hypothesis:* a deep query becomes a shallow one. *Risk:* the shortcut is only correct for the
pattern it was built from. *Measure:* the F31.0 spike. Listed here so the cost card is shared.

**V2. Degree and statistics summary.** One small document per entity and relationship type: degree, a supernode flag,
min/max of a key property. *Hypothesis:* cheaper counts and better plans (F26 budgets, expansion caps, the
planner's estimate against the actual in F3's profile). *Risk:* low, because stale statistics change plans and not
answers. This is the best first experiment: it is small and it cannot change a result.

**V3. Weighted edges from event logs.** `(a, b, time bucket) → count, sum, first/last seen`, built from a raw event
index (calls, transactions, clicks). *Hypothesis:* an index orders of magnitude smaller than the events, and
aggregation queries that read a few documents instead of millions. This is also the case where append-only and
star-tree could help most (build once, read many). *Risk:* it loses event detail, the bucket size is fixed, and late
events need a re-bucket. *Measure:* aggregation latency and shard-level work on the same question, raw against view.

**V4. Edges from reference fields.** A source index holds a foreign key (`orders.customerId`, an order line with a
product id). Build a real edge index (`customer → order`, `customer → product`), routed with its source entity.
*Hypothesis:* it removes query-time expansion work and allows edge-level filters. *Risk:* F32 may already map the
reference field in place, so this only wins if that expansion is the measured cost. *Measure:* OpenSearch operations
per query before and after (the benchmark's 10% rule) and the storage multiple.

**V5. Neighbour properties on edges.** Copy one to three properties of the far end onto the edge document, so a
filter on the neighbour is answered in the same search and saves a hop. *Hypothesis:* fewer hops on filtered
traversals. *Risk:* highest of the list: an update to the entity must update its edges, so it only suits slow-changing
properties; storage grows with the degree. Opt-in per property.

**V6. Saved-result reuse.** The F22 result of a repeated heavy query (a dashboard panel) is served again, keyed by the
query, the ontology and a data-version signal, until a freshness bound runs out. *Hypothesis:* repeated queries cost
one read. *Risk:* stale answers, and OpenSearch has no change feed, so the data version is a proxy (max timestamp,
index stats). Opt-in only, with the age in the response.

## 4. What each case needs before it is scheduled

1. **A spike on one dataset:** Flights for V1, LDBC at scale (S4) for V4 and V5, an event dataset for V3. Same shape as
   F31.0: build the view by hand, run the target queries both ways.
2. **A cost card:** storage as a multiple of the source, build time, cluster load during the build, the queries'
   latency and OpenSearch operations before and after (`bench.py`), and the **break-even**: how many queries repay
   one build.
3. **A go / no-go rule set in advance.** A starting point, to be fixed by the owner: at least 2× fewer operations or
   latency on the target queries, and a view under about a quarter of the source's size, unless the case is V2.
4. **The freshness contract and the permission model**, in the API and in `docs/deploy/aws.md` once a case is chosen.

## 5. Suggested order and open questions

Order: V2 (cannot change answers) → V1 (spike already planned) → V3 → V4 → V6 → V5.

1. Who runs the build: the fuse service, or the operator through Index Management? The service needs write permission
   and a scheduler it doesn't have today.
2. Does the target OpenSearch (3.10.1, and Amazon OpenSearch Service) support transforms, append-only and star-tree
   as needed? None is checked.
3. What does the API promise about freshness, and is a view ever used without being asked for?
4. Should a mapping-assistant (F32) run recommend views, or only describe the existing indices?

## 6. Notes on index transforms and rollups (added 2026-12-19, from a design question; nothing measured)

What an OpenSearch index transform (or a rollup) can and cannot do for joins, so F38.0 asks the right questions.

**Can help**
- **A precomputed edge index** built from a large event or log index (user → host with a count; author → paper):
  a hop reads a small, deduplicated index instead of scanning raw events. This is V1 and V2 above, built by a transform.
- **A summary entity** (per host, per day) mapped as its own type: a query starts from thousands of summary nodes, not
  millions of rows. That also keeps starting sets small, which matters for memory: an AWS smoke run at 2,000,000 rows
  ran the engine out of its 2 GB heap on a plain `MATCH (h:Horse)` read (smoke run of 2026-12-19; the fix is a separate task).
- **A clean key.** When a source index has no stable id for an entity, a transform can write one, so the ontology mapping
  and the index provider have something to join on.

**Cannot do**
- **It does not join two indices.** A transform reads one source and groups it. A cross-index join needs ingest-time
  denormalization, an enrich step, or YANG-DB's own nested/embedded mapping (IndexProvider.md).
- **It is batch:** the target is as fresh as the last run (continuous transforms narrow this, they don't remove it). Open
  question 3 above (what the API promises about freshness) decides whether that is acceptable.
- **It costs the customer's cluster** storage, CPU and the Index Management permissions; open question 2 (Amazon
  OpenSearch Service support) is still unchecked.
- **It does not change the plan.** The cost-based planner still chooses the join order; better indices change the
  estimates, not the algorithm.

**First measurement (adds to F38.0):** take one slow multi-hop query in the benchmark, time each hop (F3 profile), and
find whether most of the time is one hop that scans a large index. If so, build that edge with a transform and run the
query both ways: record storage multiple, build time, cluster load and latency, with the go / no-go thresholds fixed
beforehand.
