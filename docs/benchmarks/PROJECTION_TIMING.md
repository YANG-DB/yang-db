# Where the time goes in a projection

A projection (`cursorType=projection`) runs a query and saves its rows in `projection_<ontology>`. This page measures how
its time splits between reading from OpenSearch, the engine's own work and the bulk writes, to answer one question: is a
projection worth an OpenSearch plugin or a core contribution?

**Short answer: no plugin now.** On a plain scan the bulk writes took about 61% of the time, because the engine sent one
bulk, waited for it, and only then read the next page. It now keeps up to 4 bulk writes in flight, which made the scan
1.9 times as fast and the traversal 1.4 times ([results](#several-bulks-in-flight-measured)). Measured 2026-12-23. Every number is marked **measured** or **inferred**; "not measured" means just that.

## What is timed

`GET /fuse/query/{queryId}/projection/progress` now reports three totals, in nanoseconds, added up page by page:

| Field | What it covers |
|---|---|
| `readNanos` | waiting for the query's searches and scrolls, from sending each request to its parsed answer |
| `engineNanos` | everything else before the write: the traversal between searches, dropping repeated matches, turning rows into documents, building the bulk; also the requests that prepare the index once, on the first page |
| `writeNanos` | the time reading stood still for the writes: serialising and sending each bulk, waiting for a free slot, sending refused bulks again (with the backoff), handling the answers, and waiting for the last bulks at the end. With several bulks in flight it is **not** the time OpenSearch spent writing |

The phases run one after another on one thread, and in the runs below they add up to the wall time to within 0.02 s. A page
whose read, transformation or wait for a slot fails is not added, so the totals of a failed projection fall short by that page.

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

## Several bulks in flight (measured)

`fuse.projection.bulk.inFlight` is the most bulks a projection has in flight, counting the one it builds next: with 4, up
to 3 are on their way while the next page is read. With 1 it waits for each bulk before reading on, as before. The same
setup and data, measured again on the same day; medians of 3 runs of each, in 3 rounds, the engine restarted before each
round of a setting and warmed up with a 200,000-row projection. Every run saved exactly the expected rows with no errors.

| Projection, 10,000 rows per bulk | Wall (3 runs) | Rows/s | Read | Engine | Write |
|---|---|---|---|---|---|
| Scan, before this change | 29.5 s (28.9 to 31.0) | 33,958 | 3.8 s | 8.1 s | 17.6 s |
| Scan, 1 in flight | 29.8 s (28.6 to 32.2) | 33,525 | 3.7 s | 8.0 s | 18.1 s |
| Scan, 2 in flight | 18.1 s (16.8 to 19.5) | 55,188 | 4.3 s | 9.3 s | 4.5 s |
| **Scan, 4 in flight (default)** | **15.9 s** (15.7 to 16.5) | **62,794** | 4.6 s | 9.2 s | 2.2 s |
| Scan, 8 in flight | 15.5 s (15.4 to 17.3) | 64,732 | 4.4 s | 8.9 s | 2.2 s |
| Traversal, before this change | 21.9 s (21.3 to 22.1) | 13,125 | 7.3 s | 5.9 s | 8.7 s |
| Traversal, 1 in flight | 21.4 s (21.2 to 21.9) | 13,461 | 6.9 s | 5.9 s | 8.8 s |
| Traversal, 2 in flight | 16.8 s (16.7 to 18.8) | 17,113 | 7.2 s | 6.4 s | 3.5 s |
| **Traversal, 4 in flight (default)** | **15.9 s** (15.8 to 16.9) | **18,116** | 7.2 s | 7.2 s | 1.7 s |
| Traversal, 8 in flight | 15.8 s (15.4 to 17.3) | 18,189 | 7.2 s | 7.1 s | 1.5 s |

- **Why 4:** 8 was not faster beyond the noise and doubles what is held in memory and asked of OpenSearch. 2 gives most
  of the gain, for a small cluster.
- **What is left** is reading and the engine's own work, one after the other on one thread.
- **Memory:** at most 4 bulks of one page are held. A saved Horse row is about 270 bytes of JSON, so about 11 MB here
  (inferred). Wide rows or large pages cost more; there is no limit in bytes.
- **Not measured:** an AWS domain, several nodes, several projections at once, a cluster that refuses bulks (the retry
  is covered by unit tests), other bulk sizes with this setting.

## The split with one bulk in flight (measured)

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

1. **Several bulk writes in flight. Done**, see [the results](#several-bulks-in-flight-measured). What was expected: four at a time wrote 2.5 times as fast as one (measured, without the engine; the engine may gain
   less). If the writes also overlap the reading, a scan is bounded by read plus engine, 13.4 s of the 34.7 s, so at most about 2.6 times
   faster, and the traversal at most about 1.6 times (inferred, an upper bound).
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
