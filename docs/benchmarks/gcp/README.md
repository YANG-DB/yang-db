# Google Cloud benchmark

Three completed runs so far (1M, 10M and 100M rows; a first 100M attempt failed, see below), one failed aggregation run at 1M rows ([below](#aggregation-benchmark-1000000-rows-failed-2026-12-30)) and its rerun that passed ([below](#aggregation-benchmark-1000000-rows-rerun-with-an-8g-heap-passed-2026-12-30)). The first, on 2026-12-27: YANG-DB 0.20.0 and a self-managed OpenSearch 3.10.1 on GKE. **All 78 checks passed**: 59
of the smoke test and the 19 of the fraud showcase. The numbers are from [gke-1m.json](gke-1m.json);
the same run with charts: [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html).

To add a run: put its `results.json` here under a new name, give it a title in `RUNS` of `benchmarks/report/gcp_report.py`,
and run `python3 benchmarks/report/gcp_report.py --write`.

The second, on 2026-12-29 at 10,000,000 rows: [below](#second-run-10000000-rows-2026-12-29). What is planned next: [the plan](../GCP_BENCHMARK_PLAN.md).

Setup: three `n2-standard-2` machines (2 vCPU, 8 GB each) in `us-central1-a`, one each for OpenSearch, the engine and the client;
2g heap for the engine and for OpenSearch, 50 GB disk, one shard, no replicas. [Architecture](../../deploy/gcp/architecture.md),
[how to repeat it](../../deploy/gcp/smoke/README.md).

## Loading

| Measure | Result |
|---|---|
| Rows loaded through the engine | 1,000,000, 0 failed |
| Time | 58.7 s, 17,048 rows per second |
| Size on disk | 73.2 MB, 73.2 bytes per row (small generated rows) |

## Queries with the 1,000,000 rows loaded

| Query | Median | 95th percentile | Runs |
|---|---|---|---|
| count of Dragon | 137 ms | 295 ms | 20 |
| count of Horse (bulk rows, pages of 10000) | 54,111 ms | 54,267 ms | 2 |
| first page of 10 Horses | 154 ms | 298 ms | 10 |
| first page of 10 Persons | 44 ms | 52 ms | 20 |
| one hop MemberOf | 91 ms | 181 ms | 20 |

- **The slow one:** counting all Horses reads every row through the engine in pages of 10,000. It is not a typical graph query.
- **At once:** 10 workers ran 50 one-hop queries, 23.7 per second, all 50 right.

## Saved results (a projection of 100,500 rows)

| Measure | Result |
|---|---|
| Normal run of the query | 8,351 ms |
| Run that also saves the result | 11,630 ms |
| First page of 100, run again | 334 ms (median) |
| First page of 100, read from the saved result | 29 ms (median) |
| Count per group over the saved rows | 83 ms (median) |
| Reading back every saved row | 8,721 ms, about the time of running the query again |

## Read these with care

- **One run**, on small machines, with one OpenSearch node. There is no spread between runs yet.
- **It does not rank the clouds.** The [AWS runs](../aws.html) used a managed service and other machines.
- **Restart time was not measured.** The file says 0 s because its clock starts when the old pod is gone, and by then the
  new one already answers. That the engine keeps its data over a restart was checked.
- **Cost:** not recorded yet.

## Second run: 10,000,000 rows (2026-12-29)

The 10M smoke (it started on 2026-12-28 local time and ended on 2026-12-29 UTC; dates here are UTC), step 1 of [the plan](../GCP_BENCHMARK_PLAN.md): **SMOKE PASS and FRAUD PASS, no failed check** (59 checks of the smoke
test and the fraud showcase's 19; 0 failed). The numbers are from [gke-10m.json](gke-10m.json); the same run with charts: the
[report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html).

Setup: three `n2-standard-4` machines (4 vCPU each) in `us-central1-a`, one each for OpenSearch, the engine and the client; OpenSearch
3.10.1 (self-managed, one node), YANG-DB 0.20.0, 2g engine heap, 50 GB disk, one shard, no replicas. The engine's budgets were raised
above 2,000,000 rows by `gke.sh`, as in [the runbook](../../deploy/gcp/smoke/README.md#10-million-rows).

| Measure | Result |
|---|---|
| Rows loaded through the engine | 10,000,000 in 40 requests of 250,000 (474.5 MB sent), 0 failed; the index holds 10,000,500 documents |
| Time | 437 s (437.3 in the file), 22,870 rows per second |
| Size on disk right after the load | 86.1 bytes per row, primary, 0 replicas |
| Size on disk at the end of the run (after refresh, before any force-merge) | 69.7 bytes per row (696,664,566 bytes for 10,000,500 documents): this is the figure `gke-10m.json` holds |
| Count of all Horses, in pages of 10,000 | 1,002 pages, median 484,800 ms of 2 runs (about 8 minutes) |
| First page of 10 Horses | median 130 ms, 95th percentile 157 ms (10 runs) |
| Count of Dragon, one hop, first page of 10 Persons (medians) | 103 ms, 70 ms, 33 ms with the rows loaded |
| At once | 10 workers, 50 one-hop queries, all 50 right, 59.1 per second |

Saved results (projections; rows saved are the rows of the normal run, both checked):

| Projection | Normal run | Run and save | Read back, all rows | Aggregate (median) | First page of 100, re-run / read (median) |
|---|---|---|---|---|---|
| 10,000 rows | 1,568 ms | 1,705 ms | 781 ms (10 pages) | 49 ms | 402 / 25 ms |
| 100,010 rows | 7,115 ms | 6,860 ms | 6,152 ms (101 pages) | 71 ms | 326 / 23 ms |

- **Restart:** the engine came back healthy; the counts of `fuse_system` queries, cursors and pages were equal before and after;
  a new query worked; cursors made before the restart were refused with 409. The file's restart time (0 s) is not a measurement: the script's
  clock starts when the old pod is gone.
- **No write or search was rejected** on OpenSearch (both counters 0).
- **Bytes per row against AWS:** the AWS calibration stored [71.6 bytes per row](../aws.html#ec2-20m-standing) at 20,000,000 rows, and this run
  86.1 right after the load. The AWS and GCP runs differ in OpenSearch version (3.9 and 3.10.1) and codec settings, and the two readings here were taken at
  different moments; **the difference was not investigated and no cause is asserted.**
- **Not measured:** the cost of the run, the 10M projection, the 3-node cluster, slicing and multi-engine (steps 2 and 4 of the plan were not run; step 3 ran later, see below),
  and a production setup. One run is one sample; it does not rank the clouds.

## Third run: 100,000,000 rows (2026-12-29)

The 100M rerun (step 3 of [the plan](../GCP_BENCHMARK_PLAN.md), one OpenSearch pod): **SMOKE PASS and FRAUD PASS, no failed check** (60 smoke checks passed, 0 failed; the fraud phase printed pass, and its number of checks is not counted here). It ran after #645, which made the harness write partial logs and skip the full count of every loaded row above 10,000,000 rows. The numbers are from [gke-100m.json](gke-100m.json); the same run with charts: the [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html#gke-100m). The first attempt failed and stays recorded below.

Setup: three `n2-standard-4` machines in `us-central1-a`, one each for OpenSearch, the engine and the client; OpenSearch 3.10.1 (self-managed, one node), engine image `ghcr.io/yang-db/yang.db:0.20.0` as the results file records it (**this run used the 0.20.0 engine image with the #645 harness, so it says nothing about the 0.22.0 engine**), 2g engine heap, 50 GB disk, one shard, no replicas. The engine's budgets were raised by `gke.sh`, as in [the runbook](../../deploy/gcp/smoke/README.md#100-million-rows).

| Measure | Result |
|---|---|
| Rows loaded through the engine | 100,000,000 in 400 requests of at most 250,000, 0 failed; the domain holds 100,000,500 documents (the 500 are the smoke's own rows) |
| Time | 3,889 s, 25,714 rows per second |
| Count at the checkpoints | reconciled at 10,000,000 and 50,000,000 rows (and at the end) |
| Size on disk | 9,041,433,370 bytes primary for 100,000,500 documents = 90.4 bytes per row, 1 shard, 0 replicas |
| Count of all Horses | **not measured: skipped above 10,000,000 rows** (`READ_BACK_CAP`) |
| Write and search thread-pool rejections | 0 and 0 |
| Cluster | deleted afterwards (from the harness output; not in the results file) |

Saved results (projections):

| Projection (target rows) | Rows saved | Normal run | Write | Read back |
|---|---|---|---|---|
| about 1,000 rows | 16,800 | 13,805 ms | 1,590 ms | 925 ms |
| about 100,000 rows | 100,000 | 54,668 ms | 10,552 ms | 4,867 ms |

- **Against the 10M run on GCP** (figures above): 22,870 rows per second at 10,000,000 rows and 25,714 here; 86.1 bytes per row right after the 10M load and 69.7 at its end, 90.4 in this file. The readings were taken at different moments and **the difference was not investigated and no cause is asserted.** The AWS runs ([100M on EC2](../aws.html#ec2-standing): 30,764 rows per second; the 100 GB load: 263,691 rows per second with 8 streams and 6 shards) used a managed domain, other machines and other settings, so **the numbers do not rank the clouds.**
- **Not measured:** the cost of the run, its total wall time, the full count of every loaded row at 100M, the engine's CPU and heap, restart time, the 3-data-node cluster, slicing and multi-engine. One run is one sample.
- **Failed first attempt, probable cause:** the client pod probably ran out of memory in the full count read-back, but this is **not established**; the rerun skipped that read-back.

## 100,000,000 rows: first attempt, failed (2026-12-28/29)

Incomplete, no results file. On 3 x `n2-standard-4` with one OpenSearch pod (OpenSearch 3.10.1), the load of 100,000,500 documents finished in about 74 minutes (about 22,500 rows/s; checkpoints at 10M and 50M matched between the domain and the engine, no FAIL lines). The checks (count-all-rows read-backs) did not finish within the harness limit of 360 minutes and the run exited 1. No checks log was written, so there is no pass or fail list and no latency figure. Cost not measured. Cause not known; details and follow-up in [the plan](../GCP_BENCHMARK_PLAN.md#first-run-failed-2026-12-2829).

## Aggregation benchmark, 1,000,000 rows: failed (2026-12-30)

The first Google Cloud run of the [aggregation benchmark](../AGG_BENCHMARK_PLAN.md#on-google-cloud) (`AGG_BENCH=1`, the run started on the evening of 2026-12-29; the file says 2026-12-30). **It failed: 12 of its 37 cases ran and were right; the other 25 failed with "Connection refused".** Results file: [agg-1m-failed.json](agg-1m-failed.json); with charts: the [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html#agg-1m-failed).

| Item | Value |
|---|---|
| Cluster | 3 x `n2-standard-4`, `us-central1-a`, OpenSearch 3.10.1 (self-managed, one node), engine image 0.22.1 |
| Engine pod | 4 GiB limit, **2g heap** |
| Rows | `BULK_ROWS` 1,000,000 and `AGG_ROWS` 1,000,000 |
| Smoke and fraud showcase | SMOKE PASS, FRAUD PASS, 0 failed (59 smoke checks) |
| Benchmark load | 462.3 s: Horse 55.8 s, Own 273.5 s, OriginatedIn 133.0 s |
| Exit | 1 (the run's own exit code; the benchmark failed) |
| Cases | 12 ok and correct; 25 failed |
| Where it broke | from `compare/hop2-projection` (about 48 minutes into the benchmark) every case got "Connection refused"; the engine did not answer again |
| Cost, total run time | **not measured** |
| Cleanup | the harness printed that the cluster was deleted; **not checked in the console** |

**Cause: not established.** The engine log holds no out-of-memory text. Its tail shows a fresh start, so the engine pod probably restarted, and the 2g heap with a 4 GiB pod limit is the first suspect for the hop cases over 1,000,000 rows. But the pod's state (restart count, last state, exit code) **was not saved** before the cluster was deleted, so the reason cannot be read from the run. That gap is [Q117](../../revival/KNOWN_ISSUES.md); the harness now saves it. **The rerun** with the engine at an 8g heap, as on AWS (`ENGINE_HEAP=8g ENGINE_MEM=11Gi`, see the [runbook](../../deploy/gcp/smoke/README.md#aggregation-benchmark)), [passed](#aggregation-benchmark-1000000-rows-rerun-with-an-8g-heap-passed-2026-12-30); that does not establish the cause of this failure.

**The 12 cases that ran** (median of 3 warm runs, ms) next to the [AWS run](../aws/agg-1m-standing.json) of the same data. **Not like-for-like:** the AWS engine had an 8g heap on a Graviton machine (`m7g.2xlarge`) against a managed OpenSearch 3.9 on `r8g.2xlarge.search`; this run had a 2g heap on `n2-standard-4` against a self-managed OpenSearch 3.10.1; the engine images are 0.22.0 and 0.22.1. One run each, so no spread. It does not rank the clouds.

| Case | GCP (2g heap) | AWS (8g heap) |
|---|---|---|
| count(*) of the rows | 103 | 104 |
| count by k10 | 98 | 104 |
| count by k1k | 104 | 117 |
| count by k10k | 152 | 179 |
| count by kskew | 96 | 118 |
| count by k1m (hits maxGroups) | 18,995 | 12,672 |
| count with a selective filter | 82 | 101 |
| count by k10 with the same filter | 86 | 103 |
| fold over 1 hop | 72,217 | 40,029 |
| fold over 2 hops | 133,683 | 62,740 |
| compare, 1 hop, paths | 238,203 | 134,019 |
| compare, 1 hop, projection | 145,943 | 70,550 |

The 25 cases after the loss have no numbers: they are **not measured**, not slow.

## Aggregation benchmark, 1,000,000 rows: rerun with an 8g heap, passed (2026-12-30)

The rerun of the failed run above, `AGG_BENCH=1` with `ENGINE_HEAP=8g ENGINE_MEM=11Gi`. **The harness exited 0, all 37 cases ran and were right, and the smoke test and the fraud showcase passed** (59 smoke checks, 0 failed). Results file: [agg-1m.json](agg-1m.json); with charts: the [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html#agg-1m). The failed run stays recorded as [agg-1m-failed.json](agg-1m-failed.json).

| Item | Value |
|---|---|
| Cluster | 3 x `n2-standard-4`, `us-central1-a`, OpenSearch 3.10.1 (self-managed, one node), engine image 0.22.1 |
| Engine pod | 11 GiB limit, **8g heap** (the failed run: 4 GiB, 2g) |
| Rows | `BULK_ROWS` 1,000,000 and `AGG_ROWS` 1,000,000 |
| Benchmark load | 460.6 s: Horse 56.7 s, Own 273.3 s, OriginatedIn 130.6 s |
| Cases | 37 ok, 37 correct |
| Restarts | none: every pod's restart count was 0 at the end, and the engine pod shows no restart (the harness now saves the pod state) |
| Cost, total run time | **not measured** |
| Cleanup | the harness printed that nothing was left; **not checked in the console** |

**What this shows and does not show.** The run with a larger heap in a larger pod passed. It was not run with the 2g heap again, so **the earlier failure's cause remains not established**; the 2g heap is a suspect, not a finding.

**p50 against the AWS run** (median of 3 warm runs, ms; all 37 cases of [agg-1m-standing.json](../aws/agg-1m-standing.json)). **Not like-for-like:** AWS had a Graviton engine machine (`m7g.2xlarge`) and a managed OpenSearch 3.9 on `r8g.2xlarge.search`; this run had `n2-standard-4` machines and a self-managed OpenSearch 3.10.1; both engines had an 8g heap; the engine images are 0.22.0 and 0.22.1. One run each, no spread. It does not rank the clouds.

| Case | GCP | AWS |
|---|---|---|
| count(*) of the rows | 94 | 104 |
| count by k10 | 89 | 104 |
| count by k1k | 105 | 117 |
| count by k10k | 138 | 179 |
| count by kskew | 91 | 118 |
| count by k1m (hits maxGroups) | 19,067 | 12,672 |
| count with a selective filter | 81 | 101 |
| count by k10 with the same filter | 87 | 103 |
| fold over 1 hop | 62,941 | 40,029 |
| fold over 2 hops | 101,799 | 62,740 |
| compare, 1 hop, paths | 235,514 | 134,019 |
| compare, 1 hop, projection | 120,830 | 70,550 |
| compare, 2 hops, projection | 220,893 | 105,539 |
| compare, 2 hops, paths | 359,434 | 187,352 |
| count by kskew, top 10 | 75 | 102 |
| count by k1k, top 10 | 69 | 99 |
| count by k10k, read in pages | 284 | 437 |
| pushdown, count by k10 / k1k / k10k | 58 / 66 / 107 | 93 / 100 / 155 |
| fold count(DISTINCT id) by k10 / k1k / k10k | 19,014 / 19,877 / 20,038 | 13,521 / 13,927 / 14,048 |
| sum by k10 / k1k / k10k | 61 / 90 / 210 | 95 / 123 / 288 |
| avg by k10 / k1k / k10k | 65 / 82 / 233 | 94 / 117 / 319 |
| min by k10 / k1k / k10k | 56 / 73 / 202 | 94 / 116 / 283 |
| max by k10 / k1k / k10k | 58 / 71 / 188 | 94 / 115 / 285 |
| sum, avg, min, max of all rows | 57 | 98 |
| count(DISTINCT k1k) by k10 | 22,036 | 15,309 |

- **In the file:** the hop cases (fold over 1 and 2 hops, the four compare cases) are slower here than on AWS, 1.6 to 2.1 times by median. The fold (`count(DISTINCT id)`) cases take 19.0 to 20.0 s here against 13.5 to 14.0 s on AWS. The cases answered by one aggregation in OpenSearch (counts, sums, pushdown) are faster here, 0.6 to 0.9 times the AWS median.
- **Not explained:** the differences are not attributed to a cause (hardware, OpenSearch version, network and the engine image all differ).
- **Not measured:** the engine's heap peak and GC, the bytes OpenSearch read, total wall time and cost. One run is one sample.
