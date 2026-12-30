# Google Cloud benchmark plan

Status: **step 1 is done; step 3 (100M, one OpenSearch pod) failed on 2026-12-28/29 and the rerun of 2026-12-29 passed; steps 2 and 4 are plans, not run; step 5 (aggregations) at 1,000,000 rows: the first run (2g heap) failed after 12 of 37 cases and the rerun with an 8g heap passed, 37 of 37 right (2026-12-30).** The runs so far are the [1,000,000-row smoke](gcp/README.md) (2026-12-27) and the
[10,000,000-row smoke](gcp/README.md#second-run-10000000-rows-2026-12-29) (2026-12-29 UTC) and the [100,000,000-row rerun](gcp/README.md#third-run-100000000-rows-2026-12-29) (2026-12-29). Each run below starts only on the owner's explicit word.

The tests, inputs, result format and per-cloud status of every cloud are in the [cloud benchmark spec](CLOUD_BENCHMARK_SPEC.md).

## AWS test to GCP equivalent

| AWS test | On Google Cloud today | What is missing |
|---|---|---|
| Smoke at 1M rows ([smoke](../deploy/aws/smoke/README.md)) | Done: [gke-1m](gcp/README.md), 78 checks passed | nothing |
| Smoke at 10M rows | **Done 2026-12-29:** [gke-10m](gcp/README.md#second-run-10000000-rows-2026-12-29), SMOKE PASS, 10,000,000 rows in 437 s (22,870 rows/s), 0 failed; `gke.sh` raises the engine's budgets above 2,000,000 ([how to run](../deploy/gcp/smoke/README.md#10-million-rows)) | nothing; the 50 GB disk held about 0.86 GB of data (86.1 bytes per row right after the load, measured) |
| Projections of 100K and 10M rows ([projection smoke](../deploy/aws/smoke/README.md)) | Only 1,000 and 100,000 (`PROJECTION_SIZES`); the 100,500-row projection is measured | the 10M projection (async write, polled progress) and its read-back; a way to run it apart from the checks |
| 100M rows | **Done 2026-12-29 (rerun passed; the first run of 2026-12-28/29 failed and stays recorded, see below)**: [gke-100m](gcp/README.md#third-run-100000000-rows-2026-12-29), SMOKE PASS and FRAUD PASS, 100,000,000 rows in 3,889 s (25,714 rows/s), 0 failed. Step 3 stays **partial** (one OpenSearch pod): `gke.sh` takes `BULK_ROWS` up to 100,000,000 on the same cluster of 3 nodes with one OpenSearch pod ([how to run](../deploy/gcp/smoke/README.md#100-million-rows)). It covers the load and the other checks at that size, not slicing or more data nodes; the full count of every loaded row is skipped above 10,000,000 rows (`READ_BACK_CAP`), so it is not measured at 100M. Disk: 9,041,433,370 bytes primary (90.4 bytes per row) for 100,000,500 documents on the 50 GB volume | a self-managed OpenSearch of 3 data nodes, see below; the full count at 100M |
| Slicing / shards ([slice_test](../deploy/aws/smoke/README.md), [AWS result](SLICING_5M.md)) | Not run | `slice_test.py` signs with SigV4; it needs a path that sends the OpenSearch password instead |
| Disk-size calibration (`size_plan.py`) | Three measures: the 1M run stored **73.2 bytes per row** for small generated rows, the 10M run **86.1** right after the load (69.7 at the end of the run); none is the AWS data, and the AWS 20M run stored [71.6](aws.html#ec2-20m-standing). The 100M run stored **90.4** (9,041,433,370 bytes for 100,000,500 documents; reading taken at a moment the file does not record). | a calibration run at a size near the target; `size_plan.py` takes it with `--from-results` |
| Multi-engine, 2 engines ([MULTI_ENGINE_DISJOINT](MULTI_ENGINE_DISJOINT.md)) | One engine pod | a second engine pod, and a client that splits the work |
| Aggregation benchmark ([plan](AGG_BENCHMARK_PLAN.md)) | **Run twice at 1,000,000 rows (2026-12-30): the 2g-heap run failed after 12 of 37 cases ([results](gcp/README.md#aggregation-benchmark-1000000-rows-failed-2026-12-30)); the rerun with an 8g engine heap passed, 37 of 37 right ([results](gcp/README.md#aggregation-benchmark-1000000-rows-rerun-with-an-8g-heap-passed-2026-12-30)).** `AGG_BENCH=1` runs the same `agg_bench.py` after the checks ([how to run](../deploy/gcp/smoke/README.md#aggregation-benchmark)); the CI rehearsal runs it at 20,000 rows on kind | 10,000,000 rows, on the owner's word |

Google Cloud has no managed OpenSearch. The 100M run therefore needs 3 OpenSearch nodes that we run ourselves: a StatefulSet
of 3 pods on `n2-highmem-8` nodes with `pd-ssd` volumes, or 3 Compute Engine VMs. The StatefulSet reuses the manifest and
scripts of the smoke test; VMs avoid the node-sharing and `vm.max_map_count` init work but need their own script. Which one is
open. Disk sizes come from `size_plan.py` with a measured bytes per row, never an assumed one.

## Order of runs

1. **10M smoke: done (2026-12-29).** `BULK_ROWS=10000000` with raised budgets, one OpenSearch pod, the same 50 GB disk, `n2-standard-4`: [results](gcp/README.md#second-run-10000000-rows-2026-12-29). For 2. to 5. see each.
2. **Projections:** 100K and 10M, as in the AWS projection smoke.
3. **3-node cluster, then 100M and slicing.** *Partial, run once (rerun passed):* `BULK_ROWS=100000000` on the same 3-node GKE cluster (one OpenSearch pod), no slicing. **Estimates made before the run (linear scaling of the 10M run):** load about 73 minutes, two counts of all rows about 162 minutes, so `CHECK_MINUTES` waits 360. **The first run (2026-12-28/29) failed and the rerun (2026-12-29) passed, see "100M run" below.** The rerun's load took 3,889 s (about 65 minutes) against the estimate of about 73; the estimated count of all rows was not run (skipped above 10,000,000 rows). Still open: OpenSearch on 3 data nodes, then the slicing test.
4. **Multi-engine (2 pods).** Not built.
5. **Aggregation benchmark** (`AGG_BENCH=1`): 1,000,000 rows, then 10,000,000. Run at 1,000,000 rows (2026-12-30): **failed after 12 of 37 cases** with a 2g heap; the rerun with an 8g heap **passed, 37 of 37 right**. It needs only one engine and one OpenSearch pod, so it does not wait for steps 2 to 4.

Steps 1 to 4 each need the one before to pass. Disk calibration comes before any size that is chosen from it.

## How the runs go

By hand from [Cloud Shell](https://shell.cloud.google.com) with `gke.sh`, as in the [runbook](../deploy/gcp/smoke/README.md). There is
no GitHub Actions workflow: it would need Workload Identity Federation, which is a setup the owner does with private
identifiers, and that decision is deferred. Use `DELAY_MINUTES` with `down` if a cluster must stay up for a while after
you approve its deletion (limits in the runbook).

## Cost and time

**Not measured**, for the 100M runs too (the first run was about 6 hours of the cluster; the rerun's wall time is not measured). The bills of the 1M and the 10M runs were never recorded. After the next run read Billing, Reports, and write the figure in the
runbook and in [the results page](gcp/README.md). Times for the runs not made yet are likewise not known; the AWS durations do not
carry over.

## Comparing with AWS

The machine types differ, OpenSearch is self-managed on GCP and managed on AWS, and the client runs inside the cluster rather than
on a GitHub runner. The numbers show that it works and what to expect here. **They do not rank the clouds.**

## Rules

- No run without the owner's explicit word. Every run ends with the cluster deleted and `down` confirmed.
- Results go in as `results.json` with no project id or address (checked by `test_gcp_smoke.py`).

## 100M run: first run failed (2026-12-28/29), rerun passed (2026-12-29)

### Rerun passed (2026-12-29)

Results: [gke-100m.json](gcp/gke-100m.json), numbers and notes in [the results page](gcp/README.md#third-run-100000000-rows-2026-12-29), charts in the [report](gcp.html#gke-100m). Same cluster (3 x `n2-standard-4`, one OpenSearch pod, OpenSearch 3.10.1), engine image as the file records it: **0.20.0, so this run says nothing about the 0.22.0 engine** (it used the #645 harness). The rerun ran after #645 (partial logs, `READ_BACK_CAP`). **SMOKE PASS and FRAUD PASS; the cluster was deleted afterwards (from the harness output, not in the results file).** Cost and the total wall time of the run: not measured. The full count of every loaded row is **not measured: skipped above 10,000,000 rows**; the load checkpoints (10M and 50M) reconciled.

The cause of the first failure was probably the client pod running out of memory in that read-back, but this is **not established**; the rerun skips the read-back, so it does not show whether the read-back would finish.

### First run: failed (2026-12-28/29)

Incomplete: the load finished, the checks did not. **Everything not listed here is not measured.**

| Item | Value |
|---|---|
| Cluster | 3 x `n2-standard-4`, one OpenSearch pod (OpenSearch 3.10.1), `BULK_ROWS=100000000` |
| Load | 100,000,500 documents in the domain in about 74 minutes (about 22,500 rows/s, derived from the checkpoints: 10M at minute 9, 50M at minute 37) |
| Checkpoints | counts of the domain and of the engine matched at 10M and at 50M; no FAIL lines |
| Check phase | the count-all-rows read-backs did not finish within the harness limit of 360 minutes (message: "the checks did not finish in 360 minutes"); the run exited 1 |
| Results | no checks log and no results file was written, so there is **no pass or fail list and no latency figure** |
| Cost | not measured (about 6 hours of the cluster) |
| Cleanup | the cluster was deleted; nothing is left in the project |

**Cause: not known.** It is not established whether the read-back at this size is too slow or whether the 360-minute limit is too short for 100M rows. The engine logs were lost with the cluster.

**What the code shows (not a measurement).** The step that was running is the full count of every Horse after the load (`_scale_reads` in `smoke_checks.py`): two passes of `engine_run_paged`, pages of 10,000 rows through a cursor (`nextPageData`), keeping every distinct entity id in a set. At 100M that is about 10,000 pages a pass and a set of 100M ids in the one client pod (memory limit 3 GiB). The progress line stopped changing at minute 76 and the pod's log tail was empty from minute 101, and later `/work` was gone: that fits the client container being killed (out of memory) and restarted, which empties `/work` and with it the log and the results. It is **not established**: the pod's status and the engine log were lost with the cluster. The harness kept waiting for the 360 minutes because it did not notice the missing files.

**Follow-up, done in the harness (a rerun waits for the owner's word):** the results file is written after every check and both files are copied every minute; the time-out path (and a pod that lost its files, after two minutes) saves them and prints the redacted tail before the cluster is deleted; the full count is skipped above `READ_BACK_CAP` (default 10,000,000 rows) with an explicit "not measured" row; `CHECK_MINUTES` was already settable (default unchanged, 360 above 10M).
