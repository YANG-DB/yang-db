# Google Cloud benchmark plan

Status: the runs so far are the [1,000,000-row smoke](gcp/README.md) and the 10,000,000-row smoke (2026-12-29, numbers in the table below). Each run below starts only on the owner's explicit word.

## AWS test to GCP equivalent

| AWS test | On Google Cloud today | What is missing |
|---|---|---|
| Smoke at 1M rows ([smoke](../deploy/aws/smoke/README.md)) | Done: [gke-1m](gcp/README.md), 78 checks passed | nothing |
| Smoke at 10M rows | Run on 2026-12-29 (3 x `n2-standard-4`, OpenSearch 3.10.1), everything passed: load 437 s (22,870 rows/s, 40 requests of 250,000 rows), 86.1 bytes per row of primary data, 0 replicas, the count of all rows in pages of 10,000 about 485 s ([how to run](../deploy/gcp/smoke/README.md#10-million-rows)) | nothing |
| Projections of 100K and 10M rows ([projection smoke](../deploy/aws/smoke/README.md)) | Only 1,000 and 100,000 (`PROJECTION_SIZES`); the 100,500-row projection is measured | the 10M projection (async write, polled progress) and its read-back; a way to run it apart from the checks |
| 100M rows | Step 3 **partial**, ready, not run: `gke.sh` takes `BULK_ROWS` up to 100,000,000 on the same cluster of 3 nodes with one OpenSearch pod ([how to run](../deploy/gcp/smoke/README.md#100-million-rows)). It covers the load, the count of all rows and the other checks at that size, not slicing or more data nodes. Disk: 8.0 GiB of data derived from 86.1 bytes per row, planned at 24.3 GiB with a factor of 3 for merges, 42.5 GiB allowed on the 50 GB volume | the run itself; a self-managed OpenSearch of 3 data nodes, see below |
| Slicing / shards ([slice_test](../deploy/aws/smoke/README.md), [AWS result](SLICING_5M.md)) | Not run | `slice_test.py` signs with SigV4; it needs a path that sends the OpenSearch password instead |
| Disk-size calibration (`size_plan.py`) | One measure: the 1M run stored **73.2 bytes per row** for small generated rows (as measured there; it is not the AWS data) | a calibration run at a size near the target; `size_plan.py` takes it with `--from-results` |
| Multi-engine, 2 engines ([MULTI_ENGINE_DISJOINT](MULTI_ENGINE_DISJOINT.md)) | One engine pod | a second engine pod, and a client that splits the work |
| Aggregation benchmark | Not built | later, after the aggregation plan exists; same rows and sizes as the runs above |

Google Cloud has no managed OpenSearch. The 100M run therefore needs 3 OpenSearch nodes that we run ourselves: a StatefulSet
of 3 pods on `n2-highmem-8` nodes with `pd-ssd` volumes, or 3 Compute Engine VMs. The StatefulSet reuses the manifest and
scripts of the smoke test; VMs avoid the node-sharing and `vm.max_map_count` init work but need their own script. Which one is
open. Disk sizes come from `size_plan.py` with a measured bytes per row, never an assumed one.

## Order of runs

1. **10M smoke: done** (2026-12-29), `BULK_ROWS=10000000`, one OpenSearch pod, the 50 GB disk, `n2-standard-4`.
2. **Projections:** 100K and 10M, as in the AWS projection smoke.
3. **3-node cluster, then 100M and slicing.** *Partial, ready:* `BULK_ROWS=100000000` on the same 3-node GKE cluster (one OpenSearch pod), no slicing. **Estimates for it (linear scaling of the 10M run, not measured):** load about 73 minutes, two counts of all rows about 162 minutes, so `CHECK_MINUTES` waits 360. Still open: OpenSearch on 3 data nodes, then the slicing test.
4. **Multi-engine (2 pods), then the aggregation benchmark.**

Each step needs the one before it to pass. Disk calibration comes before any size that is chosen from it.

## How the runs go

By hand from [Cloud Shell](https://shell.cloud.google.com) with `gke.sh`, as in the [runbook](../deploy/gcp/smoke/README.md). There is
no GitHub Actions workflow: it would need Workload Identity Federation, which is a setup the owner does with private
identifiers, and that decision is deferred. Use `DELAY_MINUTES` with `down` if a cluster must stay up for a while after
you approve its deletion (limits in the runbook).

## Cost and time

**Not measured**, for the 100M run too (its time above is an estimate). The 1M run's bill was never recorded. After the next run read Billing, Reports, and write the figure in the
runbook and in [the results page](gcp/README.md). Times for runs 1 to 4 are likewise not known; the AWS durations do not
carry over.

## Comparing with AWS

The machine types differ, OpenSearch is self-managed on GCP and managed on AWS, and the client runs inside the cluster rather than
on a GitHub runner. The numbers show that it works and what to expect here. **They do not rank the clouds.**

## Rules

- No run without the owner's explicit word. Every run ends with the cluster deleted and `down` confirmed.
- Results go in as `results.json` with no project id or address (checked by `test_gcp_smoke.py`).
