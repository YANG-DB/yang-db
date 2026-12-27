# One projection in slices on AWS (5,000,000 rows)

Would a projection save faster if several engines each saved a part of it? This page is the AWS run of the
[slicing measurement](../deploy/aws/smoke/README.md#one-projection-in-slices-slice_test-built-2026-12-27-run-on-aws-at-5000000-rows)
(`slice_test`). The laptop run is on [MULTI_ENGINE_DISJOINT](MULTI_ENGINE_DISJOINT.md).

**Short answer: with today's single shared projection index, more than 2 writers gain nothing.** The gain needs a separate
projection index per engine, which is a layout change, not a setting. This is the reading of one round of numbers, not a proof.

## Setup

- **Run:** the engine-on-EC2 workflow with `slice_test` on, 2026-12-27. One round per case.
- **Domain:** 3 data nodes, OpenSearch 3.9 (standing domain). Instance type recorded by the run: `r8g.large.search` (read from the domain); the owner recalls choosing `r8g.2xlarge.search`; not resolved. The conclusion about the write limit holds for the domain as recorded.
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
