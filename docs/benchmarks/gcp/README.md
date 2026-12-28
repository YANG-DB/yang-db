# Google Cloud benchmark

One run so far, on 2026-12-27: YANG-DB 0.20.0 and a self-managed OpenSearch 3.10.1 on GKE. **All 78 checks passed**: 59
of the smoke test and the 19 of the fraud showcase. The numbers are from [gke-1m.json](gke-1m.json);
the same run with charts: [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html).

To add a run: put its `results.json` here under a new name, give it a title in `RUNS` of `benchmarks/report/gcp_report.py`,
and run `python3 benchmarks/report/gcp_report.py --write`.

What is planned next: [the plan](../GCP_BENCHMARK_PLAN.md).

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
