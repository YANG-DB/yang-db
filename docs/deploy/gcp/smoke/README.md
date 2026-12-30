# GCP smoke test: runbook

Creates a throw-away GKE cluster, runs OpenSearch and YANG-DB on it, runs the checks and deletes everything.

**Status: run once on Google Cloud** (2026-12-27), all checks passed: [results](../../../benchmarks/gcp/README.md). Also rehearsed in
CI on kind. What it builds: [architecture](../architecture.md).

## What it checks

- The checks of the [AWS smoke test](../../aws/smoke/README.md), the same code: tutorial load and counts, one-hop queries,
  saved results, latency, 10 workers at once, an engine restart, the feature checks, and a bulk load of 1,000,000
  generated rows with the reads repeated afterwards.
- The fraud showcase ([examples/fraud](https://github.com/YANG-DB/yang-db/tree/main/examples/fraud)): every answer
  compared with the one computed from the generated data.

The setup differs from the AWS runs (machine types, a self-managed OpenSearch, the client inside the cluster), so the
numbers show that it works and what to expect here. They do not rank the clouds.

## Run it

Use [Cloud Shell](https://shell.cloud.google.com), signed in to the account that owns the project: it has `gcloud`,
`kubectl` and the GKE plugin, and it leaves the `gcloud` setup of your own computer alone.

```bash
git clone --depth 1 https://github.com/YANG-DB/yang-db.git && cd yang-db/docs/deploy/gcp/smoke
export GCP_PROJECT=your-project-id        # the ID, not the name: gcloud projects list
./gke.sh run
```

`run` checks the quota, creates the cluster, deploys, runs the checks and **always deletes the cluster**, also when a step
fails. The results are in `gcp-smoke-results/`: `results.json` (numbers only, no project id), `checks.log`, `engine.log`, and the pods' state: `pods.txt`, `events.txt`, `engine-previous.log` ([below](#when-the-engine-is-lost)).

**If Cloud Shell disconnects,** the cleanup may not have run. Open it again and run this; it is safe to repeat:

```bash
GCP_PROJECT=your-project-id ./gke.sh down
```

It must end with `nothing of the smoke test is left`.

Step by step instead of `run`: `up`, `deploy`, `checks` (repeat as needed), `down`.

## Delete later (`DELAY_MINUTES`)

`DELAY_MINUTES=n ./gke.sh down` (a whole number, 0 to 270, default 0) deletes the cluster `n` minutes from now instead of now.
Use it to keep a cluster for a look after the checks. It starts a detached `nohup` process that sleeps, then runs `down`;
the output is in `$TMPDIR/yangdb-smoke-down-<cluster>.log` (`/tmp` by default). The script prints the process id; `kill` it to cancel.

**Limits, plainly:** the process lives on the Cloud Shell machine. Closing the browser tab does not stop it, but Cloud Shell
ends a session after a period without use and may recycle the machine, and then the process is gone and **nothing is
deleted**. There is no guarantee. After the delay, open Cloud Shell and run `down` (without a delay) to be sure; it is safe to repeat.
`run` ignores `DELAY_MINUTES` and deletes when it ends. Setting a delay does not make the cluster cheaper.

A deletion that does not depend on a shell would be a scheduled job in the project (for example Cloud Scheduler calling a
function that deletes the cluster). That is an option, **not built**, and it needs permissions the smoke test does not use.

[Plan for larger runs](../../../benchmarks/GCP_BENCHMARK_PLAN.md).

## Cost and the Free Trial

- The cluster is 3 x `n2-standard-2` (6 vCPUs) with 140 GB of balanced disk. The cost of a run is **not measured yet**:
  read it under Billing, Reports, and write it here.
- On the Free Trial nothing is charged beyond the credit; without an upgrade the account closes when the credit or the 90
  days run out ([Google's terms](https://docs.cloud.google.com/free/docs/free-cloud-features)).
- A Free Trial account can't ask for more quota. When the quota check fails, use `MACHINE_TYPE=e2-standard-2` (counts
  against another CPU quota) or another `ZONE`.

## Settings

| Variable | Default | |
|---|---|---|
| `GCP_PROJECT` | none, required | `gcloud`'s default project is never used |
| `ZONE` | `us-central1-a` | |
| `MACHINE_TYPE` | `n2-standard-2` | |
| `BULK_ROWS` | `1000000` | 1 to 100,000,000. Above 2,000,000 the engine's traversal budgets are raised, see [10 million rows](#10-million-rows) and [100 million rows](#100-million-rows) |
| `PROJECTION_SIZES` | `1000,100000` | sizes of the saved results |
| `ENGINE_IMAGE` | `ghcr.io/yang-db/yang.db:0.20.0`; `0.22.0` with `AGG_BENCH=1` | |
| `ENGINE_HEAP`, `OS_HEAP` | `2g` | the AWS aggregation run used an 8g engine heap: set `ENGINE_HEAP=8g ENGINE_MEM=11Gi` |
| `ENGINE_MEM` | `4Gi` | the engine pod's memory limit, in `Mi` or `Gi` (`ENGINE_HEAP` takes JVM sizes: `k`, `m`, `g`). Its request is 3Gi, or the limit itself when that is smaller or the heap is above 2g, so a node too small leaves the pod Pending. `ENGINE_HEAP` may be at most 75% of it (the JVM needs the rest); a larger heap stops the script with a message before anything is created. Defaults are unchanged for runs that do not set it |
| `OS_VERSION` | `3.10.1` | |
| `CHECK_MINUTES` | `90`; `180` above 2,000,000 rows; `360` above 10,000,000 | how long to wait for the checks (a limit, not a measured time) |
| `READ_BACK_CAP` | `10000000` | above this many loaded rows the full count of every bulk row is skipped, with an info row "not measured: skipped above N rows" (the 100M run did not finish it) |
| `VOLUME_GB` | `50` | the OpenSearch data disk; `preflight` refuses a size that cannot hold the planned data ([disk](#100-million-rows)) |
| `AGG_BENCH` | `0` | `1`: the [aggregation benchmark](#aggregation-benchmark) after the checks passed. Set it for `deploy` and `checks` alike |
| `AGG_ROWS` | `BULK_ROWS` | with `AGG_BENCH=1`: the rows it adds, 1 to 100,000,000 |
| `AGG_MINUTES` | `120`; `360` above 2,000,000 rows; `720` above 10,000,000 | its own wait, from its start (a guess with room, not a measured time) |
| `DELAY_MINUTES` | `0` | `down` only: delete after this many minutes (0 to 270) |

## 10 million rows

```bash
export GCP_PROJECT=your-project-id
BULK_ROWS=10000000 MACHINE_TYPE=n2-standard-4 ./gke.sh run
```

**Budgets.** Up to 2,000,000 rows the image's own budgets hold and nothing is added. Above that, `gke.sh` appends three keys
to the engine's config (they come last, so they win) with the formulas of `budget_overrides` in the
[AWS smoke](../../aws/smoke/README.md) (the same code, a test compares them): `fuse.traversal.budget.maxNodes` = twice the rows
(never below 5,000,000), `fuse.traversal.budget.timeoutMs` = 0.34 ms a row (never below 600,000; a starting value, **not
measured** at this size) and `opensearch.default_search_size` = twice the rows (never below 10,000,000). At 10,000,000 rows:
20,000,000, 3,400,000 and 20,000,000. They are recorded as `engine_budget` in `results.json`.

**Disk (measured).** The run of 2026-12-29 stored 86.1 bytes per row of primary data at 10,000,000 rows (the 1M run: 73.2),
so about 0.8 GiB; the 50 GiB default stays (see [100 million rows](#100-million-rows) for the arithmetic).

**Machine type.** Recommended `n2-standard-4` (4 vCPUs, 16 GB): this is a judgement, **not a measurement**. The 8 GB of
`n2-standard-2` holds the pods' memory limits (OpenSearch 5 GiB, engine 4 GiB, each on its own node), but 2 vCPUs are shared
by the JVM, merging and the load, and a bigger node leaves more memory to the file cache. The heaps stay at 2g: the AWS
10,000,000-row runs used an engine heap of 2g, and a bigger heap would also need the pods' memory limits in
`yangdb-gke.yaml` raised. `n2-standard-2` is not ruled out; it was not tried. The quota: 3 x `n2-standard-4` is 12 vCPUs of
`N2_CPUS` and `CPUS_ALL_REGIONS` (6 with `n2-standard-2`); `gke.sh preflight` checks it and `up` creates nothing when it is
too small. A Free Trial account can't ask for more: use `e2-standard-4` (counts against `CPUS`) or another `ZONE`.

**Time (measured, 3 x `n2-standard-4`, 2026-12-29).** The load took 437 s (22,870 rows/s, 40 requests of 250,000 rows, 0
replicas); counting all rows in pages of 10,000 took about 485 s (1,002 pages). `CHECK_MINUTES` waits 180 minutes by default at
this size; the run deletes the cluster when it ends either way.

## 100 million rows

```bash
export GCP_PROJECT=your-project-id
BULK_ROWS=100000000 MACHINE_TYPE=n2-standard-4 ./gke.sh run
```

The same 3-node cluster as the 10M run (one OpenSearch pod, one engine pod, the client pod), just more rows. **Not covered:** more
data nodes, more shards, the slicing test: those are the later steps of the [plan](../../../benchmarks/GCP_BENCHMARK_PLAN.md).
The run passed on 2026-12-29 (after a first attempt on 2026-12-28/29 that failed in its check phase): see [the results](../../../benchmarks/gcp/README.md#third-run-100000000-rows-2026-12-29). The numbers below are the plan's estimates, made before the run and marked as such; the measured numbers are in the results.

**Budgets.** The same formulas: 200,000,000 `maxNodes`, 34,000,000 ms `timeoutMs` (a starting value, not measured) and 200,000,000
`opensearch.default_search_size`. All three stay under 2,147,483,647: the engine casts the scan size to 32 bits (KNOWN_ISSUES Q100),
so more than about 1.07 billion rows would wrap it; a test holds the maximum under that cap.

**Disk (derived from the 10M measurement).** 86.1 bytes per row of primary data (measured at 10M rows; the rate may differ at 100M)
gives 8.6 GB, 8.0 GiB, for 100,000,000 rows on the one data pod (no replicas). `gke.sh` plans with 87 bytes per row (rounded up) and
a factor of 3 for segment merges and the translog (a judgement, **not measured**): 24.3 GiB. OpenSearch stops allocating at 85% of the
volume, 42.5 GiB of the 50 GiB default, so the plan fits with 18.2 GiB to spare and the 50 GiB stays. `preflight` (so also `up` and
`run`) runs `size_plan.py` of the [AWS smoke](../../aws/smoke/README.md) with these numbers and stops before creating anything when
`VOLUME_GB` is too small. The volume is billed for as long as the cluster lives; a larger one is not needed.

**Time (ESTIMATES: linear scaling of the 10M run, not measured at this size).** Load: 100,000,000 / 22,870 = 4,373 s, about 73
minutes, if the rate stays flat. The linear estimate of the count of all rows (about 10,000 pages, two passes of about 81 minutes) did not hold: the 100M run did not
finish it, so `READ_BACK_CAP` now skips that count above 10,000,000 rows (the load checkpoints reconcile the counts). The estimate
for the rest: load about 73 minutes, plus the other checks (not timed at 10M rows). `CHECK_MINUTES` waits 360 minutes by default, about 50% above that, to leave room for a slower rate
and for those checks; set it higher if a run is cut off with the results so far. The cluster, its creation and deletion are outside
this wait. The run deletes the cluster however it ends: a failure, the wait running out, or an interrupt.

**Results that survive.** The checks write `results.json` in the client pod after every check (marked `"partial": true` until the final
write replaces it). `gke.sh` copies it and `checks.log` to `OUT` every minute and again at the end, with `engine.log`, before the cluster is deleted,
also when the wait runs out, with `pods.txt`, `events.txt` and `engine-previous.log` (the pods' state, masked; see [When the engine is lost](#when-the-engine-is-lost)); then it prints the last 40 lines of the log (addresses, e-mails and 12-digit numbers masked). Two minutes
in which the client pod has no `checks.log` (the container was restarted, which empties `/work`) end the wait early with the pod's restart
count and last state. A run cut off keeps the numbers so far.

**A run of 6 hours is a long Cloud Shell session.** Cloud Shell can recycle the machine, and then neither the cleanup of `run` nor a
`DELAY_MINUTES` timer runs. Start it inside `tmux` (Cloud Shell has it), and after it ends run `GCP_PROJECT=... ./gke.sh down`, which
must print `nothing of the smoke test is left`.

**Machine type.** `n2-standard-4` stays recommended, a judgement as for 10M. **Not measured:** the engine's CPU and heap while it
pages through 100,000,000 rows, OpenSearch's heap (2g) with 8 GiB of data against the file cache of a 16 GB node, and whether a
count pass stays linear. The cost of the run is not measured either (Billing, Reports, after the run).

## Aggregation benchmark

How fast, and how right, the Cypher aggregates are: the [plan](../../../benchmarks/AGG_BENCHMARK_PLAN.md) has the cases. **Run once on Google Cloud at 1,000,000 rows (2026-12-30): the engine stopped answering after 12 of 37 cases, [results](../../../benchmarks/gcp/README.md#aggregation-benchmark-1000000-rows-failed-2026-12-30); rerun pending with an 8g heap.**

```bash
export GCP_PROJECT=your-project-id
AGG_BENCH=1 ./gke.sh run                  # 1,000,000 rows of the smoke, then 1,000,000 of its own
```

It is the same script as on AWS, `agg_bench.py`, started by `run_agg.py` in the client pod once the smoke checks and the fraud showcase have passed. It
registers its own ontology (`DragonsAggBench`) over the API, maps its keys, checks its reads, loads its rows and then runs the cases, each compared with
OpenSearch's own aggregation. A wrong answer fails the run. The results are the key `agg_bench` of `results.json`; its log is `agg.log`.

- **Engine.** It needs 0.22.0 or later, which is the default image with `AGG_BENCH=1`. On an older engine the aggregate cases are recorded as skipped, which does not fail the run.
  `checks` stops when the cluster runs another engine image than the one it would name in the results.
- **Budgets.** `gke.sh` raises the engine's budgets for the load and the benchmark together, with the formulas of the AWS smoke, at any size. Up to 10,000,000
  benchmark rows that includes `maxFrontier` and `maxEdgesPerNode`, for the cases with hops; above that no edges are loaded and those cases are skipped. So with
  `AGG_BENCH=1` the smoke's own numbers come from an engine with other budgets and, by default, another version than without it.
- **Disk.** `preflight` plans 13 documents a row up to 10,000,000 benchmark rows (the row, its edges, the saved rows of the projection cases), at the same 87 bytes and factor
  of 3 as the load; the real size of an edge or a saved row is **not measured**. `BULK_ROWS=10000000 AGG_BENCH=1` fits the default 50 GB; 100,000,000 of both does not.
- **Memory.** The client pod (limit 3 GiB) keeps no rows. Its largest structure is the 1,000,000 groups of the `k1m` case: about 0.3 GB in a local test with made-up
  answers, the same at every row count. The engine's memory during these cases is **not measured**. With the default heap of 2g in a pod limit of 4 GiB the 1,000,000-row run lost the engine in the hop cases (cause not established); the AWS run used an 8g heap. For a rerun set `ENGINE_HEAP=8g ENGINE_MEM=11Gi` on `MACHINE_TYPE=n2-standard-4` (16 GB a node).
- **Time.** Not measured here. On AWS 10,000,000 rows with their edges took 41 minutes to load. When `AGG_MINUTES` runs out, the cases so far are in
  `results.json` with `"partial": true`, copied every minute like the checks' results; a run cut off during its load has only `agg.log`.
  A step cut off keeps running in the client pod: when you go step by step, run `down` and start again rather than repeating `checks`.

### When the engine is lost

A step that ends, in any way, and the moment `run_agg.py` finds the engine not answering (a failed case with "Connection refused"; it writes `engine-unreachable` in the pod, `gke.sh` sees it within a minute), save the pods' state to `OUT` before the cluster is deleted:

- `pods.txt`: `kubectl get pods -o wide`; for each pod its restart count, last state (reason such as `OOMKilled`, exit code) and events, from `describe`; `kubectl top pods` when the metrics API is there.
- `events.txt`: the namespace's events, oldest first.
- `engine-previous.log`: the log of the engine's container before its last restart (or kubectl's message that there was none).

All three pass through the same masking as the logs (12-digit numbers, e-mail and IP addresses) and also the project id and the signed-in account. The capture is best effort: a failed call never fails the run, and a call that gets only a refused connection keeps the earlier file. After the first lost case (a transport error confirmed by a failed health check, so a refusal from OpenSearch alone does not count), `run_agg.py` waits up to 5 minutes (`ENGINE_RECOVERY_SECONDS`) for the engine, then tries a later case only when the engine answers its health check; a case it does not try is a failed case with the message "engine unreachable since case X; see pods.txt", and the log says so once. `results.json` keeps its format.

## Rehearse without Google Cloud

The workflow `gcp-smoke-rehearsal.yml` does this, with the aggregation benchmark at 20,000 rows, on every pull request that touches these files. On your own kind cluster:

```bash
KUBE_CONTEXT=kind-smoke MACHINE_TYPE=laptop VOLUME_GB=10 BULK_ROWS=20000 PROJECTION_SIZES=1000 ./gke.sh deploy
KUBE_CONTEXT=kind-smoke MACHINE_TYPE=laptop VOLUME_GB=10 BULK_ROWS=20000 PROJECTION_SIZES=1000 ./gke.sh checks
```
