# Cloud benchmark spec

One spec every cloud follows, so that numbers compare. Status 2026-12-29: written from the repo as it is; **nothing in it starts a run**. The AWS 40,000,000-row sweep (S) and the AWS 100 GB load (L100 at 1.4 billion rows) have results below.
Read with [AWS results](aws.html), [Google Cloud results](gcp.html), the [Google Cloud plan](GCP_BENCHMARK_PLAN.md), the
[100 GB load plan](LOAD_100GB_PLAN.md) and the [aggregation plan](AGG_BENCHMARK_PLAN.md).

## 1. Purpose and rules

Purpose: run the same tests, with the same inputs and the same result file, on each cloud, and state what differs next to every result.

| Rule | Detail |
|---|---|
| Owner's word | No cloud run starts without the owner's explicit word for that run. Every run ends with its cluster or domain state confirmed (deleted, or the standing domain left as it was). |
| Measured only | A number in a result or a page is a measured value from a results file, or it says "not measured". No estimate goes in a results table; estimates are marked "estimate" and live in plans. |
| Cost | "Not measured" until the cloud's billing report has been read and the figure is written down with the report's period. Nothing is derived from list prices. |
| No identifiers | No account or project id or number, role or ARN, profile, domain name or endpoint, run id, instance id, address, email. Results files are checked for them (`benchmark_report.py --check`, `gcp_report.py --check`, `test_gcp_smoke.py`). Docs use placeholders (`123456789012`, `example-domain`, `example-profile`). |
| One sample | A single run is one sample and ranks nothing. Repeat before comparing two clouds; say how many runs a figure comes from. |
| Same image | Same engine image (release tag) on every cloud in a comparison. Record it. |
| Same data | The smoke's generated rows (the Horse type, 4 properties). Another row shape changes bytes per row and every speed. |

## 2. Test catalogue

Every test records the inputs below in its results file (section 4). "Go" is the rule that lets the next test, or the next size, start. A test with no go rule only needs its measures reported.

| Id | What it measures | Inputs | Measures reported | Pass / go rule |
|---|---|---|---|---|
| L1 / L10 / L20 / L100 | Bulk load through the engine's CSV route at 1,000,000, 10,000,000, 20,000,000 and 100,000,000 rows | rows; 250,000 rows per request; 1 stream; 1 shard, 0 replicas; engine heap; OpenSearch nodes and type; disk type and size | `bulk_load`: rows stored, failed rows, requests, seconds, rows/s; index docs and primary bytes; bytes per row (`storage`); write and search rejections | 0 failed rows; `rows_stored` equals the rows sent; the domain's document count matches. A load above 1,073,741,823 rows needs the size cap of [LOAD_100GB_PLAN](LOAD_100GB_PLAN.md#what-breaks-above-1-billion-rows) |
| S | Parallel load streams and shards sweep: `scale_rows` rows at 1, 2, 4 and 8 streams into one index | rows per step (10,000,000 in the plan's sweep); shards (6); heap; nodes | per step: rows/s, failed rows, rows stored against count, request seconds p50 and p95, loader CPU seconds, write rejections; engine CPU and heap are not sampled ("not measured") | **Go: 4 or 8 streams at 90,000 rows/s or more, 0 failed rows and a matching count.** Below that, see [LOAD_100GB_PLAN section 4](LOAD_100GB_PLAN.md#4-recommendation) before another size |
| SL | One projection saved in 1, 2, 4 and 8 slices, without the engine (`slice_test`) | 5,000,000 rows; shards 1, 2, 8; cases `slice/own`, `range/own`, `range/shared` | rows/s per case and worker count, ms per page for read, build and write, bulk rejections | none; read as in [SLICING_5M](SLICING_5M.md). Needs a direct path to OpenSearch |
| P100K | Projection of about 100,000 rows: normal run, run and save, read back, aggregate, re-run versus saved first page | 100,000 target rows over the loaded data | `projection[]`: `normal_run_ms`, `write_ms`, `read_back_ms`, `read_back_pages`, `aggregate_p50_ms`, `rerun_first_page_p50_ms`, `read_first_page_p50_ms`, `saved_rows` | `saved_rows` equals the rows of the normal run; read-back pages all answered |
| P10M | Projection of 10,000,000 rows, async write polled to done, then read back | load of at least 10,000,000 rows; engine budgets raised as in the smoke | same keys as P100K | as P100K. The 10M read-back is long (1,942 s in [large-10m-2](aws/large-10m-2-standing.json)): the job limit must cover it |
| AGG | Cypher aggregation benchmark (`agg_bench`): `count` grouped by keys of 10 to 1,000,000 values, hops, top-N, pushdown against fold; later `sum`, `avg`, `min`, `max` | 1,000,000, 10,000,000 (100,000,000 for cases without hops) generated rows of its own; keys `k10`, `k1k`, `k10k`, `k1m`, `kskew` | per case: wall time (1 cold, p50 and p95 of 3 warm), rows matched, groups returned, OpenSearch took time of the reference | **Every answer equals the aggregation the harness computes from OpenSearch**; a mismatch fails the case and the run; calibration of key counts within 5% first. See [AGG_BENCHMARK_PLAN](AGG_BENCHMARK_PLAN.md) |
| CNT | Count of all loaded rows by a paged read of the bulk type (pages of 10,000), plus the latency probes with the bulk rows loaded | the loaded rows | `latency_ms_with_bulk_rows`: count of Dragon, count of Horse (bulk rows, pages of 10000), first page of 10 Horses, first page of 10 Persons, one hop MemberOf; `concurrency_with_bulk_rows` (10 workers, 50 queries) | the pass counts every row; 50 of 50 concurrent answers right. Read as a reading cost, not a typical query |
| ME | Two engines: one query's work cut into disjoint queries sent to different engines, and the several-engine balancer checks | 2 engines (the smoke has 1 to 3); disjoint slices | per engine queries and share; throughput one against balanced; cursor refusals (409) | answers equal one engine's; a cursor used on another engine is refused with 409. Disjoint work: [MULTI_ENGINE_DISJOINT](MULTI_ENGINE_DISJOINT.md) |
| DISK | Disk calibration: bytes per row after the load and the size plan | the load of L10 or L20 | `storage.bytes_per_row_primary`, `primary_store_bytes`, `docs`, shards, replicas; the moment of the reading (right after load, or after refresh) | the reading is taken before any force-merge and the moment is stated; `size_plan.py --from-results` takes it. Disk sizes for larger runs come from this, never from an assumed figure |

Every run also records the smoke's own checks (`checks`: passed, failed, failed names), the engine restart check, and `probe` counters.

## 3. Status per cloud

Cell: **done** (link to the result), **harness ready** (built, not run, or run with no result committed), **gap** (what is missing). Checked against `docs/benchmarks/`, the workflows and `gke.sh` on 2026-12-29.

| Test | AWS: managed OpenSearch domain (engine on a runner or on EC2) | GCP: self-managed OpenSearch on GKE (no managed service) | Oracle Cloud: managed OpenSearch service |
|---|---|---|---|
| L1 | done: [ec2-1m](aws/ec2-1m-standing.json) (29,366 rows/s), [large-1m](aws/large-1m-standing.json) (28,563) | done: [gke-1m](gcp/gke-1m.json) (17,048) | not run |
| L10 | done: [large-10m-3](aws/large-10m-3-standing.json) (17,224; engine on a runner; an earlier run, [large-10m-2](aws/large-10m-2-standing.json), failed 17 checks on expired credentials and is kept as a partial) | done: [gke-10m](gcp/gke-10m.json) (22,870) | not run |
| L20 | done: [ec2-20m](aws/ec2-20m-standing.json) (30,935) | not run at 20M (the 100M run is under L100) | not run |
| L100 | done: [ec2-standing](aws/ec2-standing.json) (100,000,000 rows, 30,764); and at 100 GB: [ec2-100gb](aws/ec2-100gb-standing.json) (1,400,000,000 rows, 8 streams, 6 shards, 263,691 rows/s, 0 failed, 1.5 h) | done on the 3-node cluster with one OpenSearch pod: [gke-100m](gcp/gke-100m.json) (100,000,000 rows, 25,714 rows/s, 0 failed, SMOKE PASS and FRAUD PASS, 2026-12-29; engine image 0.20.0 with the #645 harness); the first attempt of 2026-12-28/29 failed in its check phase and is recorded in [the plan](GCP_BENCHMARK_PLAN.md#first-run-failed-2026-12-2829); 3 OpenSearch data nodes not tried | not run |
| S | done: [ec2-sweep-40m](aws/ec2-sweep-40m-standing.json) (10,000,000 rows per step, 6 shards: 49,438, 90,907, 171,727 and 259,939 rows/s at 1, 2, 4 and 8 streams; go; engine CPU and heap not measured) | gap: `run_checks.py` passes no `--load-streams`, `--index-shards` or `--load-sweep`; one OpenSearch node | not run |
| SL | done: [SLICING_5M](SLICING_5M.md), [ec2-shards](aws/ec2-shards-standing.json) (1, 2 and 8 shards) | gap: `slice_test.py` signs with SigV4 | not run |
| P100K | done: [ec2-20m](aws/ec2-20m-standing.json) and others | done: [gke-10m](gcp/gke-10m.json) (target 100,000, 100,010 rows saved) | not run |
| P10M | done: [ec2-standing](aws/ec2-standing.json) (10,000,000 saved, write 455,238 ms), [large-10m-3](aws/large-10m-3-standing.json); at 1.4 billion rows: [ec2-100gb](aws/ec2-100gb-standing.json) (11,200,000 saved, write 405,237 ms, read-back 1,311,061 ms) | gap: `PROJECTION_SIZES` reaches 100,000 only in the runs; the 10M async write and its read-back are untried | not run |
| AGG | done at 1,000,000 rows (2026-12-29): [agg-1m](aws/agg-1m-standing.json), 37 cases, all correct ([page](aws.html#agg-1m-standing)); 10,000,000 and 100,000,000 rows not run; two earlier attempts failed first | done at 1,000,000 rows (2026-12-30): [agg-1m](gcp/agg-1m.json), 37 cases, all correct, 8g engine heap ([page](gcp.html#agg-1m)); the first run with a 2g heap **failed after 12 of 37 cases** (cause not established), [agg-1m-failed](gcp/agg-1m-failed.json); 10,000,000 not run; harness: `AGG_BENCH=1` of `gke.sh` ([how to run](../deploy/gcp/smoke/README.md#aggregation-benchmark)) | not run |
| CNT | done at 10M: [large-10m-3](aws/large-10m-3-standing.json) (median 538,813 ms, 2 runs). Gap on the EC2 path: its result files hold no latency block (`latency_ms` empty), so L20 and L100 have no CNT figure | done at 1M and 10M: [gke-1m](gcp/gke-1m.json) (54,111 ms), [gke-10m](gcp/gke-10m.json) (484,800 ms); at 100M not measured: the full count is skipped above 10,000,000 rows ([gke-100m](gcp/gke-100m.json)) | not run |
| ME | partial: 3 engines behind a balancer on one runner at small scale only ([small-multi-task](aws/small-multi-task.json)); the 2-engine disjoint split ran on a laptop only | gap: one engine pod | not run |
| DISK | done: [ec2-20m](aws/ec2-20m-standing.json) (71.6 bytes per row); also 73.2 at 1M and 69.7 at 10M in the managed-domain runs; [ec2-100gb](aws/ec2-100gb-standing.json): 95.5 right after the 1.4-billion-row load with 6 shards, 76.8 at the later reading (not investigated) | done at 1M, 10M and 100M: [gke-100m](gcp/gke-100m.json) (90.4 bytes per row, 100,000,500 documents); [gke-10m](gcp/gke-10m.json) (69.7 at the end of the run; 86.1 right after the load, in the [run page](gcp/README.md#second-run-10000000-rows-2026-12-29)); the difference from AWS is not investigated | not run |
| Cost | not measured | not measured | not run |

### Self-managed on Kubernetes (fourth column)

The same OpenSearch and engine manifests on a managed Kubernetes service: GKE today, AWS EKS and Oracle OKE later. This is the like-for-like comparison: OpenSearch is self-managed on both clouds, unlike today's pair (a managed AWS domain against self-managed GCP). Section 3's AWS column stays the managed-domain column. **The EKS and OKE columns are not tried: no cluster, manifest change or run exists.** Each run needs the owner's word.

| Test | GKE (done: `gke.sh`) | EKS | OKE |
|---|---|---|---|
| L1, L10, L100, P100K, CNT, DISK | done, see section 3 (GCP column) | gap: G10 | gap: not run, no port |
| AGG | harness ready, not run | gap: G10 | gap |
| L20, S, SL, P10M, ME | gap: G1 to G7 | gap: G10, then the same items as GKE | gap |

Nothing in this table is a measurement; the EKS and OKE cells say only that the port does not exist.

The AWS 40,000,000-row sweep (S) is now committed. The managed-domain run of [SLICING_5M](SLICING_5M.md) names `r8g.large` data nodes and its own result file is not among those committed; the committed [ec2-shards](aws/ec2-shards-standing.json) file names `r8g.2xlarge`. The two should be reconciled when the page is next edited.

## 4. Common result format

Every cloud's file is the `results.json` that `smoke_checks.py --results-json` writes (`schema_version` 1; docstring of `docs/deploy/aws/smoke/smoke_checks.py`), plus the `cloud` object. Files live under `docs/benchmarks/<cloud>/` and get a title in that cloud's report script.

**Required keys**

| Key | Content |
|---|---|
| `schema_version`, `date`, `scale` | 1; UTC day; the run's name |
| `opensearch_version`, `engine_image`, `engine_heap` | versions and heap as run |
| `instance_type`, `engine_host`, `volume_gb` | OpenSearch node type, the type the engine runs on, disk size per node |
| `bulk_rows`, `engine_budget` | rows loaded; the raised caps, or null |
| `bulk_load` | `seconds`, `rows_per_second`, `requests`, `request_rows`, `requests_answered`, `rows_stored`, `failed_rows`, `error`; with streams also `workers`, `request_seconds_p50`, `request_seconds_p95`, `shards` |
| `storage` | `index`, `docs`, `primary_store_bytes`, `total_store_bytes`, `bytes_per_row_primary`, `replicas`, `shards` |
| `projection[]` | the keys of P100K |
| `latency_ms`, `latency_ms_with_bulk_rows`, `concurrency`, `concurrency_with_bulk_rows`, `restart_healthy_seconds` | as the smoke writes them |
| `checks` | `passed`, `failed`, `failed_names`, `failure_messages`, `info` |
| `probe` | `write_rejected`, `search_rejected`, `projection_index_bytes` |
| `cluster` | `data_nodes`, `dedicated_masters`, `zone_aware`, `status`, `shards_per_node` |
| `cloud` | `provider`, `service`, `zone`, `machine_type`, `nodes` (to add on AWS) |
| optional | `load_sweep`, `slice_test`, `agg_bench`, `multi_task`, `projection_pool`, `partial` |

**Differences between the committed AWS (EC2) and GCP files, to close**

| Difference | AWS file | GCP file | Close by |
|---|---|---|---|
| `cloud` | absent | `provider`, `service`, `zone`, `machine_type`, `nodes` | write `cloud` on AWS too (S) |
| `cluster` | data nodes, masters, zone awareness (status and shard spread null on the EC2 path) | `null`; the single OpenSearch node is not recorded (`cloud.nodes` counts the 3 GKE nodes) | record OpenSearch node count and type for GCP (S) |
| `projection_pool` | CPU, heap, rejections around the projection | absent; rejection counters only in `probe` | add on GCP, or derive from `probe` and state it (S) |
| `fraud` | absent | the fraud showcase's result | keep optional; run the showcase on AWS or drop it from the comparison |
| `cleanup`, `standing_domain`, `standing_template` | standing-domain bookkeeping | `cleanup` null, `standing_domain` false | mark as cloud-specific, not compared |
| `storage` extras | `bytes_per_row_total`, `stages`, `disk_used_percent_max` | absent | add the stages reading on GCP (M) |
| `instance_type` meaning | data node type of the domain | the machine type of every GKE node | add `os_node_type` and `engine_host` on both (S) |
| `latency_ms` blocks | empty in the EC2 files (that path runs no latency checks) | filled | run CNT and latency on the EC2 path, or record "not measured" (M) |
| node-level rows of `probe` | `projection_index_bytes` null | filled | not a gap; state which side read it |

**Report script.** AWS: `python3 benchmarks/report/benchmark_report.py --write` makes [aws.html](aws.html). GCP: `python3 benchmarks/report/gcp_report.py --write` makes [gcp.html](gcp.html). Both have `--check` (CI). A third cloud adds `docs/benchmarks/<cloud>/`, a `RUNS` entry for its titles, and a script cut from `gcp_report.py`. One page with the clouds side by side does not exist yet (roadmap: "Not started").

## 5. Gaps to close in the GCP harness for parity

Not implemented here. Each is a follow-up item; sizes are guesses (S under a day of agent work, M a few days, L a week or more).

| Item | What | Size |
|---|---|---|
| G1 streams and shards sweep | pass `--load-streams`, `--index-shards`, `--load-sweep` from `run_checks.py`; `gke.sh` inputs; shards need the engine config line the AWS `engine_conf` appends | S |
| G2 slicing with basic auth | `slice_test.py` calls OpenSearch through `sigv4_call.py`; add a call path that sends the OpenSearch user and password, as `run_checks.py` `sign_in` does for the smoke | M |
| G3 10M projection | `PROJECTION_SIZES` with a 10,000,000 target: async write polled to done, read-back, and a `CHECK_MINUTES` that fits; a way to run it apart from the checks | M |
| G4 aggregation benchmark | **built, not run**: `AGG_BENCH=1` of `gke.sh`, through `run_agg.py`; it did not need G2 (`agg_bench.py` takes a plain OpenSearch URL and `run_checks.py` `sign_in` adds the password) | done |
| G5 three data nodes | a StatefulSet of 3 OpenSearch pods (or 3 VMs) with `pd-ssd` volumes and the `vm.max_map_count` init; records `cluster` truthfully; prerequisite of L100, S at 6 shards and SL on several shards. See the operator note below | L |
| G6 above 10M | lift the `BULK_ROWS` cap of 10,000,000 in `gke.sh` after G5, with the size cap of LOAD_100GB_PLAN | S |
| G7 two engines | second engine pod and the client-side split | M |
| G8 result parity | the `cloud` and `cluster` rows of section 4, the stages reading, a real restart clock | S |
| G9 cost | read Billing for the next run and write it in the runbook and results page | S |
| G10 EKS port | **Not tried.** Run the same OpenSearch and engine manifests on AWS EKS, so both clouds are self-managed. Reuse the deploy and checks of `docs/deploy/gcp/smoke/gke.sh`: its `KUBE_CONTEXT` mode (used by the CI rehearsal on kind) already makes no `gcloud` call. To add: an EKS cluster creation path (`eksctl`, or Terraform: the repo has none for EKS, only the managed-domain plans); a `gp3` storage class through the EBS CSI driver add-on instead of the GKE default disk or `pd-ssd`; the Service type or load balancer for the client path; `vm.max_map_count` on the node image (the manifest's init container may suffice, to be checked); quota, cost and cleanup scripts as `gke.sh` has (`preflight`, `down`). Results go under `docs/benchmarks/aws/` with `cloud.service` naming self-managed on EKS | M |

**Operator note (G5).** The repo does not use the OpenSearch Kubernetes operator: `docs/deploy/gcp/yangdb-gke.yaml` is hand-written (one OpenSearch pod, one engine) and `docs/deploy/gcp/README.md` names the operator only as the production option. The 3-data-node step has an **open choice, not decided**: try the [OpenSearch Kubernetes operator](https://github.com/opensearch-project/opensearch-k8s-operator) (a `OpenSearchCluster` object makes a StatefulSet per node pool; installed by Helm) or hand-write a 3-pod StatefulSet. A web search on 2026-12-29 found the repo above, a Helm install route, and a January 2026 announcement of a 3.0 alpha with a move of the API group from `opensearch.opster.io/v1` to `opensearch.org/v1`; **unverified:** the current release, its OpenSearch version support (3.9 and 3.10.1 are what the runs use) and its maintenance status. Whether YANG-DB itself should ship an operator or a Helm chart is out of scope here; a Helm chart would be the cheaper first step.

## 6. Why numbers are not directly comparable

State these next to every result, in the results file's `cloud` object and in the page text. A comparison of two clouds names which rows differ.

| Difference | AWS runs today | GCP runs today | How to state it |
|---|---|---|---|
| Managed or self-managed | Amazon OpenSearch Service domain, 3 data nodes | OpenSearch we run ourselves, 1 node in a pod | write "managed" or "self-managed" and the node count beside the figure |
| OpenSearch version | 3.9 | 3.10.1 | the version in each row; not a verified cause of any difference |
| Machines | data nodes `r8g.large.search` or `r8g.2xlarge.search`; engine on a runner or on EC2 `m7g.2xlarge` | `n2-standard-2` or `n2-standard-4` for each of 3 nodes: OpenSearch, engine, client | machine types and vCPU in the row |
| Engine heap | 2g or 8g | 2g | heap in the row; the load rate was measured only at the heaps shown |
| Disk | gp3, 100 to 250 GB per node | balanced persistent disk (GKE default), 50 GB | disk type and size; no IOPS figure was measured on either |
| Client position | engine on a GitHub runner (SigV4 over the internet) or on EC2 in the same cloud | client and engine inside the cluster | say where the client ran |
| Shards and replicas | 1 shard, 0 replicas in the single-stream load runs; 6 shards, 0 replicas in the sweep and the 100 GB load | 1 shard, 0 replicas | latency on another shard count is not comparable |
| Bytes per row | 71.6 at 20M (1 shard); 95.5 right after the 1.4-billion-row load (6 shards) | 86.1 right after the 10M load, 69.7 at its end | state the moment of the reading and the shard count; the differences are not investigated |
| Budgets | raised above 2,000,000 rows by formula, as the smoke does | same formulas (`gke.sh`) | record `engine_budget` |

Rule of thumb: when two rows differ in more than one of these, the comparison is a description, not a ranking.

## 7. Oracle Cloud

Nothing has run. This section records what a run needs; items marked **unverified** come from a web search on 2026-12-29 and must be read again in Oracle's current documentation before a run is planned.

| Need | Detail | Status |
|---|---|---|
| Service | OCI Search Service with OpenSearch: a managed cluster, like the AWS domain | offering confirmed by Oracle's [concepts page](https://docs.oracle.com/iaas/Content/search-opensearch/Concepts/ociopensearch.htm) |
| Versions | the service lists several OpenSearch versions; one source named 3.6 | **unverified**: which versions are offered, and whether the engine's tested OpenSearch (3.x, as on AWS and GCP) is among them |
| Node shapes | flexible shapes (cores, memory, storage chosen); data and leader nodes have a minimum memory (20 GB was read) | **unverified**: shapes, the least data node, and the largest cluster |
| Limits | regional service limits, raised by request in the console | **unverified**: the values; request an increase before a large run |
| Access | the engine talks to OpenSearch with basic auth or another scheme the service supports | **unverified**: which auth the service allows (the engine has `basic` and `sigv4`); the cluster's endpoint is private to a VCN, so the engine host must run in the same network |
| Engine host | a compute instance in the same region and network, running the published engine image | to choose; record shape and vCPU |
| Harness | a new `oci.sh` beside `gke.sh` and `ec2.sh`; reuse `smoke_checks.py` (the same code AWS and GCP use) with a path for basic auth, as G2 | not built |
| Results | `docs/benchmarks/oci/`, a `cloud` object with `provider` `oci`, a report script cut from `gcp_report.py` | not built |
| Order of runs | L1, then L10 and DISK, then P100K, CNT, then the tests that need streams or shards | proposal |
| Cost | not measured until billing is read | open |

Do not run anything on Oracle Cloud before the owner's word and the checks above.
