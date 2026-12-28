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
fails. The results are in `gcp-smoke-results/`: `results.json` (numbers only, no project id), `checks.log`, `engine.log`.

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
| `BULK_ROWS` | `1000000` | 1 to 10,000,000. Above 2,000,000 the engine's traversal budgets are raised, see [10 million rows](#10-million-rows) |
| `PROJECTION_SIZES` | `1000,100000` | sizes of the saved results |
| `ENGINE_IMAGE` | `ghcr.io/yang-db/yang.db:0.20.0` | |
| `ENGINE_HEAP`, `OS_HEAP` | `2g` | |
| `OS_VERSION` | `3.10.1` | |
| `CHECK_MINUTES` | `90`, or `180` when `BULK_ROWS` is above 2,000,000 | how long to wait for the checks (a limit, not a measured time) |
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

**Disk (derived, not measured at this size).** The 1M run stored 73.2 bytes per row for the small generated rows: 10,000,000
rows are about 732 MB (0.68 GiB) of primary data. OpenSearch stops allocating at 85% of the disk (42.5 GiB of the 50 GiB
volume) and this setup has no replicas, so the data fits many times over; the 50 GiB default stays. Segment merges and the
saved results need room beyond the primary data, which the run has not measured.

**Machine type.** Recommended `n2-standard-4` (4 vCPUs, 16 GB): this is a judgement, **not a measurement**. The 8 GB of
`n2-standard-2` holds the pods' memory limits (OpenSearch 5 GiB, engine 4 GiB, each on its own node), but 2 vCPUs are shared
by the JVM, merging and the load, and a bigger node leaves more memory to the file cache. The heaps stay at 2g: the AWS
10,000,000-row runs used an engine heap of 2g, and a bigger heap would also need the pods' memory limits in
`yangdb-gke.yaml` raised. `n2-standard-2` is not ruled out; it was not tried. The quota: 3 x `n2-standard-4` is 12 vCPUs of
`N2_CPUS` and `CPUS_ALL_REGIONS` (6 with `n2-standard-2`); `gke.sh preflight` checks it and `up` creates nothing when it is
too small. A Free Trial account can't ask for more: use `e2-standard-4` (counts against `CPUS`) or another `ZONE`.

**Time (estimate, not measured).** At the 1M run's 17,048 rows/s the load is about 10 minutes (10,000,000 / 17,048 = 587 s);
the reads repeated afterwards and the other checks come on top, and the rate may fall at this size. `CHECK_MINUTES` waits 180
minutes by default at this size; the run deletes the cluster when it ends either way.

## Rehearse without Google Cloud

The workflow `gcp-smoke-rehearsal.yml` does this on every pull request that touches these files. On your own kind cluster:

```bash
KUBE_CONTEXT=kind-smoke MACHINE_TYPE=laptop VOLUME_GB=10 BULK_ROWS=20000 PROJECTION_SIZES=1000 ./gke.sh deploy
KUBE_CONTEXT=kind-smoke MACHINE_TYPE=laptop VOLUME_GB=10 BULK_ROWS=20000 PROJECTION_SIZES=1000 ./gke.sh checks
```
