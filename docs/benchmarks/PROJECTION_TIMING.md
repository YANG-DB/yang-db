# Where the time goes in a projection

A projection (`cursorType=projection`) runs a query and saves its rows in `projection_<ontology>`. This page measures how
its time splits between reading from OpenSearch, the engine's own work and the bulk writes, to answer one question: is a
projection worth an OpenSearch plugin or a core contribution?

**Short answer: no plugin now.** On a plain scan the bulk writes take about 61% of the time, because the engine sends one
bulk, waits for it, and only then reads the next page. The first thing to try is engine-side: keep several bulk writes in
flight. Measured 2026-12-23. Every number is marked **measured** or **inferred**; "not measured" means just that.

## What is timed

`GET /fuse/query/{queryId}/projection/progress` now reports three totals, in nanoseconds, added up page by page:

| Field | What it covers |
|---|---|
| `readNanos` | waiting for the query's searches and scrolls, from sending each request to its parsed answer |
| `engineNanos` | everything else before the write: the traversal between searches, dropping repeated matches, turning rows into documents, building the bulk; also the requests that prepare the index once, on the first page |
| `writeNanos` | the bulk call: serialising and sending the request, OpenSearch's indexing, reading the answer |

The phases run one after another on one thread, and in the runs below they add up to the wall time to within 0.02 s. A page
whose read or transformation fails is not added, so the totals of a failed projection fall short by that page.

## Setup

- **Hardware:** Apple M3 laptop (8 cores, 16 GB), a throwaway Linux VM with 6 vCPUs and 8 GB, SSD.
- **OpenSearch:** 3.10.1, one node, 2 GB heap, security off. Every index has 1 primary shard and 0 replicas.
- **Engine:** this branch, one container next to OpenSearch, the default 1 GB heap, `opensearch.scroll_size` 10,000.
- **Data:** the Dragons tutorial, 1,000,000 generated Horse rows (the AWS smoke's generator) and copies of the
  tutorial's Dragon and Fire data (300 and 25).
- **Scan:** `MATCH (h:Horse) RETURN *`, 1,000,500 rows. The AWS smoke's 10,000,000-row projection has the same shape.
- **Traversal:** `MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN *`, 287,575 rows.
- **Runs:** asynchronous projections, one at a time, into a new index each time. The bulk size is the page size.

**One local node is not an AWS cluster.** Here the network costs almost nothing, and the engine and OpenSearch share a
fast CPU. The split on AWS is **not measured**.

## The split (measured)

Medians. Every run saved exactly the expected rows with no errors.

| Projection | Page and bulk size | Runs | Wall | Rows/s | Read | Engine | Write |
|---|---|---|---|---|---|---|---|
| Scan | 10,000 | 3 | 34.7 s | 28,805 | 4.4 s (13%) | 9.0 s (27%) | 21.0 s (61%) |
| Scan | 1,000 | 2 | 31.9 s | 31,413 | 4.1 s (13%) | 7.9 s (25%) | 19.9 s (62%) |
| Traversal | 10,000 | 3 | 23.8 s | 12,078 | 9.2 s (39%) | 6.1 s (25%) | 8.7 s (36%) |
| Traversal | 1,000 | 2 | 23.8 s | 12,113 | 9.1 s (38%) | 6.0 s (25%) | 8.7 s (37%) |

- **Scan:** the write dominates, in every run (60 to 63%).
- **Traversal:** no phase dominates. Read and write are about equal, and the engine takes a quarter.
- **The spread between runs** is about 10% of the wall time, so the two page sizes do not differ by more than noise.

A sampling profile (Java Flight Recorder, one run each, 300 to 500 samples, so rough) shows no single hot spot in the
engine: its samples spread over the traversal, building the row objects, hashing each row for its id and writing JSON.

## Reference points, without the engine (measured)

The same OpenSearch, driven by a small script. The bulk rows use 300,000 documents taken from a saved scan projection, with
the same mapping and codec. Medians of 3 runs, 2 for `_reindex`; the script's single bulk was
faster than the engine's write phase (about 47,600 rows/s), and why was not investigated.

| Operation | Documents/s |
|---|---|
| Bulk, 10,000 per request, 1 in flight | 73,682 |
| Bulk, 10,000 per request, 2 in flight | 122,139 |
| Bulk, 10,000 per request, 4 in flight | 187,518 |
| Bulk, 10,000 per request, 4 in flight, index with 4 shards | 225,761 |
| Bulk, 2,500 per request, 1 in flight | 73,019 |
| Bulk, 10,000 per request, 1 in flight, refresh off | 80,837 |
| Read the Horse index, one scroll | 875,683 |
| Read the Horse index, 2 slices in parallel | 77,620 |
| Read the Horse index, 4 slices in parallel | 130,194 |
| `_reindex` of the saved scan projection, 1 slice | about 24,000 |
| `_reindex` of the saved scan projection, 4 slices | about 58,000 |

## What would help, cheapest first

1. **Several bulk writes in flight.** Four at a time wrote 2.5 times as fast as one (measured, without the engine; the engine may gain
   less). If the writes also overlap the reading, a scan is bounded by read plus engine, 13.4 s of the 34.7 s, so at most about 2.6 times
   faster, and the traversal at most about 1.6 times (inferred, an upper bound). It needs a limit on the bulks in flight,
   a retry of a refused bulk (`ChunkedBulkLoader` has one, the projection has not), and progress and errors that stay
   right when bulks finish out of order.
2. **More primary shards for the projection index.** 4 shards added about 20% to four parallel bulks (measured, one node).
   With one bulk in flight, and on several nodes: not measured.
3. **Cheaper row building in the engine.** At most 27% of a scan, spread over many small costs.

**Not worth doing on this evidence:**

- **Larger batches:** 10,000 rows per bulk was not faster than 1,000, nor than 2,500 without the engine. Sizes above
  10,000 were not measured.
- **Refresh off during the projection:** no gain beyond the noise.
- **Slices for the read:** on a 1-shard index, 2 and 4 slices were 7 to 11 times slower than one scroll. Slices equal to or
  below the shard count, and Point in Time paging, were not measured. Reading is only 13% of a scan anyway.
- **`_reindex` pushdown for single-index filters:** copying ready-made projection documents with one slice was slower than
  the whole engine projection (24,000 against 28,805 a second); 4 slices were about twice as fast as the engine. A real
  pushdown also has to build the nested row and number it in a script; that was not measured. Parallel bulks promise a
  similar gain and work for every query.

## Is a plugin worth it?

**Not now.** This is a judgement from the numbers above; a plugin was not built or measured.

- **Reading is 13% of a scan,** and the write still has to index every document, which a plugin does not avoid.
- **Without the read and the engine work,** but with the same write phase, a scan would be about 1.7 times faster
  (inferred). A plugin could also skip part of the write phase (sending the documents) and could write in parallel itself,
  so this is not an upper bound for a plugin.
- **`_reindex` is the nearest thing measured** to a copy inside OpenSearch: slower than the engine with one slice, about
  twice as fast with four.
- **The costs:** a build per OpenSearch version, and domains where custom plugins are restricted or unavailable.
- **Traversals** read more (39%), but in many dependent searches, so a plugin would have to run the traversal inside
  OpenSearch, which is a different project.

**What would change this answer:** an AWS run where, after parallel bulks, the read still dominates. The AWS
10,000,000-row projection failed after 4,230,000 rows in about 310 s (that cause is fixed), about 13,600 rows/s, half the
local speed. Which phase makes the difference is not measured. The progress record now holds it, but the AWS smoke does
not yet copy those fields into its results when a projection succeeds; that is a small follow-up.
