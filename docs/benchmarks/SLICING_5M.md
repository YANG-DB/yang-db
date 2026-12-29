# One projection in slices on AWS (5,000,000 rows)

Would a projection save faster if several engines each saved a part of it? This page is the AWS run of the
[slicing measurement](../deploy/aws/smoke/README.md#one-projection-in-slices-slice_test-built-2026-12-27-run-on-aws-at-5000000-rows)
(`slice_test`). The laptop run is on [MULTI_ENGINE_DISJOINT](MULTI_ENGINE_DISJOINT.md).

**Short answer: with today's single shared projection index, more than 2 writers gain nothing.** The gain needs a separate
projection index per engine, which is a layout change, not a setting. This is the reading of one round of numbers, not a proof.

Status per cloud and the Google Cloud gap for this test: [cloud benchmark spec](CLOUD_BENCHMARK_SPEC.md).

## Setup

- **Run:** the engine-on-EC2 workflow with `slice_test` on, 2026-12-27. One round per case.
- **Domain:** 3 data nodes of `r8g.large.search` (the workflow's default, as the spin-up run's log shows), OpenSearch 3.9, standing domain. The reading of the write limit holds for this smaller domain and has not been repeated on `r8g.2xlarge.search`.
- **Engine host:** EC2 `m7g.2xlarge`, 8 GB engine heap.
- **Data:** 5,000,000 rows, bulk-loaded at 29,799 rows/s. Pages of 10,000 rows, 4 bulks in flight (1 in the last row group below).
- **No engine takes part:** worker processes copy one index from a Point in Time. There is no row numbering, digest,
  heartbeat or saved position. The rows per second are an **upper bound on rows per second**, not on the speed-up (one worker
  asks more of the domain than one engine does).

## Rows per second

| Case | What it is | 1 worker | 2 workers | 4 workers | 8 workers |
|---|---|---|---|---|---|
| `slice/own` | OpenSearch's PIT `slice`, an index per worker | 43,821 | 47,122 | 52,297 | 58,963 |
| `range/own` | load-order ranges, an index per worker | 46,557 | 90,224 | 100,754 | 133,626 |
| `range/shared` | load-order ranges, one shared index, as projections write today | 44,425 | 50,235 | 45,916 | 42,601 |

8 workers against 1: `slice/own` about 1.35 times, `range/own` about 2.87 times, `range/shared` about 0.96 times.

## Where the time went

- **`range/shared`:** the wait to write a page grew from 64 ms (1 worker) to 1,692 ms (8 workers), and the bulk took 703 ms
  to 7,115 ms. Reading stayed at 81 to 86 ms per page. The workers waited on the shared index's write side.
- **`slice/own`:** the read of a page grew from 91 ms (1 worker) to 1,248 ms (8 workers); writing waited 1 to 58 ms. The PIT
  slice filter makes the read dearer, so a load-order range is the cheaper cut.
- **`range/own`:** the read stayed at 82 to 110 ms per page; the write wait grew from 53 ms to 366 ms at 8 workers.
- **Read and write apart** (1 worker, 1 bulk in flight, `slice/own`): a page took 74 ms to read and 343 ms to write, 20,105 rows/s.
  The write is the slow side.
- **No bulk was rejected** in any of the 13 runs.

## Reading

With a single shared projection index, adding writers beyond 2 gives no gain, and the numbers point at the domain's write side
as the limit (the write wait per page rises while the rows per second fall). An index per worker with load-order ranges kept
growing to 8 workers. So a gain from splitting one projection across engines would need a separate projection index per
engine. Today a projection writes one index, so that is a redesign, planned for [0.22.0](../revival/RELEASE_0.22_PLAN.md).

## Not measured

- **Domain CPU and write queue:** `null`. The engine role has no node-statistics permission on AWS.
- **Real engines:** row numbering across slices, digest, heartbeat, takeover. The rates are for workers, not engines.
- **Repeats:** one round per case, the order fixed; a small difference between two cells says nothing.
- **Other sizes:** other row counts, node types, shard counts and bulk settings; 10,000,000 rows with `slice/own`.
- **Cost of the run:** not measured.

## Second run: more shards, on `r8g.2xlarge.search` (2026-12-28)

The reading above left one question open: is the limit the one shared index, or the **one primary shard** of that index? This run
repeats the three cases on a bigger domain and adds a shared index with 2, 4 and 8 primary shards. Numbers:
[the benchmark page](aws.html#ec2-shards-standing) (`ec2-shards-standing.json`).

- **Run:** the engine-on-EC2 workflow with `slice_test` on, 2026-12-28, one round per case, no engine overhead (the same limits as above).
- **Domain:** 3 data nodes of `r8g.2xlarge.search`, 100 GB volumes, OpenSearch 3.9, standing domain. Engine host `m7g.2xlarge`, 8g heap.
- **Data:** 5,000,000 rows, bulk-loaded at 31,253 rows/s, 0 failed. Pages of 10,000 rows, 4 bulks in flight (1 in the last row).

Rows per second, measured:

| Case | Primary shards of the target | 1 worker | 2 workers | 4 workers | 8 workers |
|---|--:|---|---|---|---|
| `slice/own` (PIT slice, an index per worker) | 1 each | 54,219 | 51,431 | 104,866 | 195,189 |
| `range/own` (load-order ranges, an index per worker) | 1 each | 55,759 | 112,090 | 222,432 | 300,829 |
| `range/shared` (one shared index, as projections write today) | 1 | 56,186 | 105,939 | 144,909 | 150,406 |
| `range/shared` | 2 | 58,249 | 114,519 | 221,281 | 303,116 |
| `range/shared` | 4 | 56,208 | 113,328 | 224,064 | 235,127 |
| `range/shared` | 8 | 57,031 | 113,591 | 224,451 | 304,174 |

One more case: `slice/own`, 1 worker, **1 bulk in flight**: 19,948 rows/s (54,219 with 4 in flight).

- **A shared index with 2 or more primary shards scales like an index per worker:** 303,116 rows/s with 8 workers on 2 shards, against 300,829
  for `range/own`. With 1 shard the shared index stopped near 150,000 rows/s (8 workers).
- **The 4-shard row dips at 8 workers (235,127 against about 304,000 for 2 and 8 shards). Not explained**, and one round per case does not say whether it repeats.
- **The domain size matters:** on `r8g.large` the shared index stopped near 50,000 rows/s; here, on one shard, it reached 150,406. The first run's reading
  ("the domain's write side limits one shared index") holds for the smaller domain only.
- **Where a bulk waited (the shared index, 8 workers):** the bulk took 1,861 ms on 1 shard, 752 ms on 2, 294 ms on 4 and 227 ms on 8; write wait per page
  352, 74, 3 and 2 ms. No bulk was rejected in any of the 25 runs.
- **Not measured:** domain CPU and write queue (`null` in the file), real engines, repeats, other sizes, the cost of the run.

**Reading, not proof:** a projection index with K primary shards, instead of an index per engine, should be enough for the split to gain. That is the
measurement the [split design](../revival/F35_PROJECTION_SPLIT_DESIGN.md) waited for.
