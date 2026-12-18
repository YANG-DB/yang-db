# Sizing plan: a 1 TB YANG-DB benchmark on Amazon OpenSearch Service

Status: **plan only (2026-12-18). Nothing here has run.** No number in this page is a measurement of YANG-DB at
1 TB. AWS limits are quoted from the AWS pages linked next to them (read on 2026-12-18); arithmetic derived from them
is marked *derived*; anything not confirmed is marked **not verified**. Prices are left for you to look up.

What exists today, and what this plan builds on:

- The AWS smoke test ([smoke/README.md](../deploy/aws/smoke/README.md), `smoke.sh`, `smoke_checks.py`, workflow
  [aws-smoke.yml](https://github.com/YANG-DB/yang-db/blob/main/.github/workflows/aws-smoke.yml)): scales `off` (one
  `t3.small.search`, 10 GB), `medium` (one `m6g.large.search`, 50 GB gp3) and `large` (the same node, 100 GB gp3);
  `data_nodes` 1 to 3, `zone_aware`, `dedicated_masters` (3 x `m6g.large.search`); `engine_tasks` 1 to 3 containers
  on **one** GitHub runner behind nginx.
- The row generator: `bulk_csv()` in `smoke_checks.py` makes Horse rows (vertices only, no relations) and sends
  **all of them in one request** to the engine's `/load/.../csv/load` route.
- The engine's bulk path
  ([LoadSettings.java](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-core/src/main/java/com/yangdb/fuse/executor/ontology/schema/load/LoadSettings.java)):
  `load.bulk.maxRows` 10,000 and `load.bulk.maxMb` 5 per bulk request, 5 retries of a 429 with a doubling backoff from
  200 ms, and the load profile (`index.refresh_interval` -1 and replicas 0 during a load, restored after).
- Results so far: [aws/small.json](aws/small.json), [aws/medium.json](aws/medium.json), shown on the [benchmark page](aws.html).

## 1. Rows for 1 TB: a formula, not a number

**Bytes per row is not measured yet.** The committed results record load speed and the size of a *projection* index
(`probe.projection_index_bytes`), not the size of the Horse index the bulk load writes. A large run is in progress;
take the number from it, do not guess. New runs record it as `storage.bytes_per_row_primary` in results.json (the smoke's Horse rows, after refresh, before any force-merge).

Target used in this plan: **1 TiB on disk in total, primaries plus one replica**, so about **512 GiB of primary
data**. (If "1 TB" is meant as 1 TB of primary data, double every storage figure below; see open question 1.)

After the large run, read the Horse index on the domain:

```
GET _cat/indices/horse?v&bytes=b&h=index,docs.count,pri.store.size,store.size
```

Then:

```
bytes_per_row = pri.store.size / docs.count          (primary bytes only, after the final refresh;
                                                      measure again after a force merge if you plan one)
rows_for_1TiB = (1 TiB / (1 + replicas)) / bytes_per_row
              = 549,755,813,888 / bytes_per_row        (one replica: 512 GiB of primaries)
```

| Input | Value |
|---|---|
| `docs.count` of `horse` after the large run | fill in from the large run |
| `pri.store.size` (bytes) | fill in from the large run |
| `bytes_per_row` | fill in |
| `rows_for_1TiB` | fill in |
| Same with `load.profile.forceMerge` on | not measured |

Caveats: a 1,000,000-row index has a different segment and compression profile than a billion-row one, so the ratio
is a starting estimate; check the real `pri.store.size` at 10% of the load and correct the row target. Horse rows
have no relations; relations are stored twice (one document per end, [aws.md](../deploy/aws.md#index-settings)), so
a graph with edges needs its own bytes-per-row measurement per index.

## 2. Domain shapes

### Limits that constrain the choice (quoted)

| Fact | Value | Source |
|---|---|---|
| Max EBS gp3 per node | `m6g.large` 1 TiB, `m6g.xlarge` 2 TiB, `m6g.2xlarge` 3 TiB, `m6g.4xlarge` 6 TiB; `r6g.large` 2 TiB, `r6g.xlarge` 3 TiB, `r6g.2xlarge` 6 TiB, `r6g.4xlarge` 12 TiB (gp2 is half); min 10 GiB | [quotas](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#ebsresource) |
| `i3.*.search` | instance storage only, no EBS (EBS cells N/A); local disk size not verified here | same page |
| `or1.*.search` | gp3 min 20 GiB, max `or1.large` 1532 GiB, `or1.xlarge` 3 TiB | same page |
| HTTP request payload | `m6g.large` 10 MiB; `m6g.xlarge` and up, every `r6g` size: 100 MiB | [quotas, network](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#network-limits) |
| Node count | Graviton (m6g, r6g) total node limit 400 on OpenSearch 2.17+, **default limit 80**; 334 hot nodes per AZ | [quotas](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#limits-total-node-instance-family) |
| Shards per node | 2.17+: 1,000 per 16 GB of heap, max 4,000, not changeable | [quotas, shard count](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#shard-count) |
| Heap | 50% of RAM, at most 32 GiB | [quotas, Java](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html#java-process-limit) |
| RAM / vCPU | `m6g`: large 2/8, xlarge 4/16, 2xlarge 8/32, 4xlarge 16/64; `r6g`: large 2/16, xlarge 4/32, 2xlarge 8/64, 4xlarge 16/128 (vCPU / GiB, EC2 pages; the `.search` variants assumed equal, **not verified**) | [m6g](https://aws.amazon.com/ec2/instance-types/m6g/), [r6g](https://aws.amazon.com/ec2/instance-types/r6g/) |
| Storage overhead | OS reserve 5%; service reserve 20% of each node, up to 20 GiB; worst-case rule `source x (1 + replicas) x 1.45` | [storage](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp-storage.html) |
| Shard size | 10–30 GiB for search-latency workloads, 30–50 GiB write-heavy, 50 GiB max; shard count a multiple of the data node count; at most 25 shards per GiB of heap; start at 1.5 vCPU per shard | [best practices](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-shard-count), [sharding](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp-sharding.html) |
| Dedicated masters | three recommended, never an even number, one is refused; 2.17+: 8 GB RAM handles 30 nodes / 15K shards | [dedicated masters](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/managedomains-dedicatedmasternodes.html) |
| Zones | without standby: at least one replica; masters spread over 3 AZs even with 2 chosen; 3 AZs recommended; node count a multiple of 3 for 2+ replicas. With standby: 3 AZs, 3 masters, at least 2 replicas (or copies a multiple of 3), max shard 65 GB | [multi-AZ](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/managedomains-multiaz.html) |

### Storage and shards (derived)

- The measured `store.size` already includes indexing overhead, so the AWS rule reduces to
  `on-disk / 0.95 / 0.8`: **1024 GiB / 0.76 ≈ 1,347 GiB** of EBS in total, minimum.
- To keep one replica after losing one data node, the remaining N-1 nodes must hold it: per node
  ≥ 1,347 / (N-1) GiB. N = 3: ≥ 674 GiB, use **700 GiB**. N = 6: ≥ 270 GiB, use **300 GiB** (1,800 GiB in total).
- Primary shards for the Horse index: 512 GiB / 30 GiB ≈ 17.1, so **18 primaries** (≈ 28 GiB each, inside 10–30 GiB,
  a multiple of 3 and 6), 36 shards with the replica. Set before the index is created
  (`opensearch.index.shards = 18`, `opensearch.index.replicas = 1`; the small tutorial indices get the same count,
  harmless at this size). If the measured bytes per row moves the primary total, recompute `ceil(primary / 30)` and
  round up to a multiple of the node count.

### Candidates

All: gp3, OpenSearch 2.19 (the version the smoke test checked the codec on), 1 replica, zone-aware without standby.

| | Data nodes | EBS per node (max) | Masters | Zones | Shards per node | vCPU per shard | Notes |
|---|---|---|---|---|---|---|---|
| A | 3 x `m6g.large` | 700 GiB (1 TiB) | none or 3 x `m6g.large` | 3 | 12 | 0.17 | Cheapest. 4 GiB heap each, 10 MiB request limit. Each node holds about 340 GiB on 8 GiB RAM; expect 429s under parallel bulk. Good as a "what breaks" run, poor as a best-practice showcase |
| B | 3 x `r6g.xlarge` | 700 GiB (3 TiB) | 3 x `m6g.large` | 3 | 12 | 0.33 | Same vCPU as C with fewer, bigger nodes; a node loss is a third of the domain |
| C | 6 x `r6g.large` | 300 GiB (2 TiB) | 3 x `m6g.large` | 3 | 6 | 0.33 | 12 vCPU, 96 GiB RAM in all; loss of one node is a sixth |
| **D (recommended)** | **6 x `r6g.xlarge`** | **300 GiB (3 TiB)** | **3 x `m6g.large`** | **3** | **6** | **0.67** | 24 vCPU, 192 GiB RAM, 16 GiB heap each; 100 MiB request limit |
| E | 6 x `r6g.2xlarge` | 300 GiB (6 TiB) | 3 x `m6g.large` | 3 | 6 | 1.33 | Closest to AWS's 1.5 vCPU per shard starting point; about twice D's node price (look up) |
| F | 3 x standby (Multi-AZ with Standby) | — | 3 (forced) | 3 | — | — | Needs 2 replicas: 1.5 TiB on disk, not "1 TB with one replica". Not chosen |

Not considered: `i3` (instance storage, sizes not verified here, no EBS to size), `or1`/`or2` (a different,
remote-backed storage model with its own refresh rules; not comparable with the earlier runs, not verified for
YANG-DB).

**Recommendation: D.** Six `r6g.xlarge.search` data nodes, 300 GiB gp3 each, three AZs (two nodes per AZ), three
`m6g.large.search` dedicated masters (inside the 8 GB master row: up to 30 nodes and 15K shards on 2.17+), Horse
index at 18 primary shards and 1 replica, 2.19. Why: it fits the storage with a node-loss margin, keeps shards inside
the 10–30 GiB band and spread evenly (6 per node), uses the memory-heavy family for a search workload, and stays far
below the default 80-node limit. It is knowingly under AWS's 1.5 vCPU per shard starting point (0.67): if CPU is the
limit in the load or the query phase, E is the same layout one size up; record which one ran.

The smoke test cannot create D today: `data_nodes` stops at 3, the instance type and volume are fixed per scale, and
`zone_aware` with 3 nodes means 3 AZs. A `huge` scale (one block in `smoke.sh`, as its header describes) plus
`data_nodes` up to 6 is the smallest change; the engine fleet below is a new harness either way.

## 3. EC2 fleet

Why EC2 and not the GitHub runner: the runner shares one machine between engines (`engine_tasks` measures balancing,
not scale-out, as the smoke README says), sits outside the VPC, and the job stops at 120 minutes
(`timeout-minutes: 120`); a 1 TiB load is unlikely to fit (not measured).

| Piece | Plan |
|---|---|
| Network | One VPC, the domain as a **VPC domain** in three private subnets (one per AZ), engines and loaders in the same subnets. No public endpoint, no traffic over the internet ([best practices: VPC](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-security-vpc)) |
| Engines | **3 EC2 instances, one per AZ**, each one engine container (the release image is published for `linux/amd64` and `linux/arm64`, per `release.yml`, so Graviton works; instance size to choose, look up). Scale-out is measured by running the same read load with 1, 2 and 3 targets registered |
| Load balancer | Internal Application Load Balancer, target group with **least outstanding requests**, plus stickiness for cursor traffic (a next page on another engine is refused with 409, [aws.md Step 6](../deploy/aws.md#step-6-run-it)). With stickiness on, the algorithm picks only the first target ([ALB target group attributes](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/edit-target-group-attributes.html)), so measure both: sticky (cursors) and non-sticky (single-shot queries) |
| Loaders | **2 instances to start**, more while rows/s keeps rising. Each generates its own id range (the generator's `first_id`) and streams rows to an engine in requests of bounded size (100,000 rows each, say), never the whole load in one request as the smoke test does. Loaders point at engines directly during the load so each engine's share is known |
| Credentials | An **instance profile (IAM role)** on every instance: the engine role (`sigv4`, the same permissions as [aws.md Step 1](../deploy/aws.md#step-1-access-for-the-engine)), loaders need no OpenSearch permission if they only call the engine. No access keys on disk, no SSH: SSM Session Manager / Run Command, no port 22 open |
| Orchestration | Driven from the existing GitHub-hosted workflow (or a laptop) through the AWS API: create, run via SSM, collect results to the workflow artifacts or an S3 bucket, destroy |
| Teardown, always | Every resource tagged with one run tag; one teardown script deletes by tag (domain, instances, ALB, target group, security groups) and runs in an `always()` step and on `trap EXIT`. Instances also get `InstanceInitiatedShutdownBehavior=terminate` and a dead-man `shutdown -h +N` so they end even if the controller dies. Check the console after every run, as today |

**Why not a self-hosted runner on EC2:** this repository is public. GitHub: "We recommend that you only use
self-hosted runners with private repositories", because forks can run code on the runner through a pull request
workflow, and the runner is not a clean VM per job
([adding self-hosted runners](https://docs.github.com/en/actions/how-tos/manage-runners/self-hosted-runners/add-runners),
[secure use](https://docs.github.com/en/actions/reference/security/secure-use)). A runner inside the VPC with an
instance role would hand that access to whoever opens such a pull request. The GitHub-hosted runner as a controller
keeps the heavy traffic inside the VPC without that exposure.

## 4. Bulk load: settings and what to measure

| Setting | Plan | Source |
|---|---|---|
| Shards, replicas, codec | Set before the first document: 18 primaries, `opensearch.index.codec = zstd_no_dict` (checked on 2.19, [aws.md](../deploy/aws.md#index-settings)) | AWS: decide shard count before indexing ([sharding](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp-sharding.html)) |
| Refresh | `-1` during the load (the engine's load profile), restored after; AWS recommends 30 s or more in normal running | [refresh](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-perf-refresh) |
| Replicas during load | 0 during, 1 after; then time the replica recovery to green as its own number. AWS's developer guide says always use at least one replica; dropping it is acceptable here only because the load can be rerun | [shard strategy](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-sharding-strategy) |
| **Several engines loading** | The engine's load profile is shared **within one process** ("the first applies it, the last restores it", `LoadProfile.java`). With three engines the first to finish restores replicas while the others still load. So: set `load.profile.enabled = false` on the engines and have the controller set refresh -1 / replicas 0 once before and restore once after | code reading, not run |
| Bulk size | Engine default 5 MB / 10,000 rows per bulk. AWS: start at 3–5 MiB, increase until throughput stops improving. Sweep `load.bulk.maxMb` 5, 10, 20 (under the 100 MiB limit of `r6g`) on a fixed slice | [bulk size](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-perf-bulk) |
| Parallelism | Add loaders (and engines) until rows/s stops rising or 429s appear; the engine retries 429 five times | — |
| gzip | AWS recommends gzip on bulk; whether the engine's client sends it is not verified | [bulk size](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-perf-bulk) |
| After the load | Refresh, optional force merge (`load.profile.forceMerge`), time both; store size before and after | — |

Measure, per run, into the results JSON (one more scale in `benchmarks/report/benchmark_report.py`):

- Load: rows/s overall, per loader and per engine; total wall time; bytes per row (section 1) at 10% and at the end;
  replica recovery time; force-merge time and size change.
- Domain (CloudWatch): `CPUUtilization`, `JVMMemoryPressure`, `ThreadpoolWriteRejected`, `ThreadpoolSearchRejected`,
  `FreeStorageSpace`, `IndexingRate`, `SearchLatency`, `ClusterStatus.*`; shard spread (`_cat/allocation`).
- Engines: `/fuse/metrics`, heap; ALB `TargetResponseTime`, `RequestCountPerTarget`, `HTTPCode_Target_5XX_Count`.
- Queries on the loaded data: the smoke test's latency and concurrency rows (p50 / p95) with 1, 2 and 3 engines,
  sticky and non-sticky; traversal budget breaches.
- Cost: hours of each line in section 5, from creation to the end of the delete.

## 5. Price lines (look up, do not copy numbers from here)

Prices vary by region and change over time. Look each up for the region you run in:
[OpenSearch Service pricing](https://aws.amazon.com/opensearch-service/pricing/),
[EC2 on-demand pricing](https://aws.amazon.com/ec2/pricing/on-demand/),
[Elastic Load Balancing pricing](https://aws.amazon.com/elasticloadbalancing/pricing/),
[AWS pricing calculator](https://calculator.aws/).

| Line (shape D) | Count | Unit price | Hours | Cost |
|---|---|---|---|---|
| `r6g.xlarge.search` data node, per hour | 6 | look up | measure | count x price x hours |
| `m6g.large.search` dedicated master, per hour | 3 | look up | measure | |
| gp3 storage for the domain, per GB-month | 1,800 GiB | look up | measure | GB x price x hours / hours-per-month on the pricing page |
| gp3 IOPS / throughput above the included baseline | if raised | look up | measure | |
| Engine EC2 instance, per hour | 3 | look up | measure | |
| Loader EC2 instance, per hour | 2 or more | look up | measure | |
| EBS root volumes of the EC2 instances | 5 or more | look up | measure | |
| Application Load Balancer, per hour + LCU | 1 | look up | measure | |
| Data transfer between EC2 and the domain across AZs | — | look up; not verified whether charged (AWS states no charge for the domain's own inter-AZ cluster traffic, [best practices](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/bp.html#bp-stability-az)) | — | |
| CloudWatch metrics / logs, S3 for results | small | look up | — | |
| Shape E instead of D | 6 x `r6g.2xlarge.search` | look up | | |

## 6. Open questions

1. Is the target 1 TB **in total with the replica** (this plan) or 1 TB of primary data (double every storage line;
   D still fits: 600 GiB per node against a 3 TiB maximum)?
2. Bytes per row from the large run (section 1), and whether it holds at scale.
3. Vertices only, or a graph with relations? Traversal at 1 TB needs edges; the generator makes Horse vertices only.
4. Shape D or E: start on D and step up if CPU-bound, or go straight to E as the best-practice showcase?
5. A `huge` scale in `smoke.sh` plus a new EC2 harness, or a separate harness for the whole run?
6. Region (has three AZs?) and whether the account's default node limit and EC2 vCPU quotas cover the fleet (not
   verified).
7. Engine memory and request size for a streamed load: what rows per request one engine handles (not measured; the
   smoke README already flags a 47 MB request as not verified).
8. Does the engine send gzip to the domain? (not verified)
9. How long may the run last, and which time limit (dead-man timer) is acceptable?
10. Keep the 1 TiB index after the run (snapshot to S3, extra cost) or rebuild each time?
