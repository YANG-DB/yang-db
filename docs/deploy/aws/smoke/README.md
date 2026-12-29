# AWS smoke test

Status: **built on 2026-12-09, not run yet.** Nothing here has been seen working on AWS.

It answers two questions against a real Amazon OpenSearch Service domain:

1. Does the engine's own SigV4 (`opensearch.auth.type = sigv4`, F1b) work? Until this passes, it has been checked
   only against the AWS SDK's signer on a local stub server, and the [AWS guide](../../aws.md) keeps the signing
   sidecar.
2. Is [fgac-role.json](../fgac-role.json) enough for the calls the engine really makes?

It does **not** deploy the ECS / ALB blueprint stack ([yangdb-ecs.yaml](../yangdb-ecs.yaml)); the template is written but has not
been deployed or verified in an ECS task, and no release is scheduled for that check. The engine runs in the GitHub runner, next to Docker, and talks to the domain's public endpoint.

## What it does

The workflow [aws-smoke.yml](https://github.com/YANG-DB/yang-db/blob/main/.github/workflows/aws-smoke.yml) runs, in
this order (the AWS steps are sub-commands of [smoke.sh](smoke.sh)):

1. Builds the engine image from the checked-out source (the same build as the CI Docker e2e job).
2. Assumes the deployer role through GitHub's OIDC (no key is stored anywhere).
3. `smoke.sh create`: creates the domain `yangdb-smoke-<version>` (for 2.19: `yangdb-smoke-2-19`): one `t3.small.search`
   node, 10 GB gp3, no dedicated master, no zone awareness, public endpoint, node-to-node encryption, encryption at
   rest, HTTPS enforced, fine-grained access control with the deployer role as master user (no internal user, no
   password), an access policy that allows only the deployer role and the engine role, tag `purpose=yangdb-smoke`. It
   refuses to run while another `yangdb-smoke-*` domain exists, and waits up to 45 minutes for it to be active.
4. `smoke.sh fgac`: as the master user (SigV4-signed requests, [sigv4_call.py](sigv4_call.py)), creates the FGAC role
   `yangdb_engine` from `fgac-role.json` (the placeholder index pattern replaced by the Dragons indices, plus the load
   permissions of the guide's step 1) and maps the engine role's ARN to it as a backend role.
5. `smoke.sh assume`: assumes the engine role for an hour and writes its temporary credentials to
   `/tmp/smoke-engine-creds/current.json` on the runner. The checks run it again every 15 minutes
   ([runs longer than an hour](#runs-longer-than-an-hour-built-2026-12-26-not-yet-run-on-aws)).
6. `smoke.sh engine`: starts the engine container with `opensearch.auth.type = sigv4`, the domain's endpoint and the
   region appended to its config. The credentials folder is mounted read-only; the AWS SDK's default chain finds a profile there
   whose `credential_process` reads the current file. No key is in the container's environment, its config or a command
   line. `fuse.resources.sweepMinutes = 1` makes the background
   sweep of `fuse_system` run during the test. The index codecs are set to none (the cluster default): ZSTD is not
   verified on the service and is not what this test is about.
7. [smoke_checks.py](smoke_checks.py), as the engine role: loads the Dragons data through the engine; a count per type
   and one hop per relationship (`MemberOf`, `Own`) from the engine, compared with `_count` on the domain; creates a
   query, a cursor and a page (`fuse_system`) and fetches a cursor page; saves a projection; runs
   `DELETE /fuse/projection?olderThan=1m`. Then the engine's log is searched for `403`, `security_exception` and
   `AccessDenied`. The result table goes to the job's summary, with only values measured in the run.
8. Always, last: fresh deployer credentials, then [teardown.sh](teardown.sh) deletes every `yangdb-smoke-*` domain and
   waits until `list-domain-names` no longer shows it. The job's timeout is 120 minutes.

## How to run it

One-time, in the repository's settings (the workflow cannot run before these exist):

- Environment **`aws-smoke`** (Settings > Environments), with yourself as a required reviewer: each run waits for
  your approval.
- Secret **`AWS_SMOKE_ROLE_ARN`** on that environment: the deployer role's ARN. It is a secret, not a variable, because
  the ARN holds the AWS account ID and the logs of a public repository are public: a variable is printed in them, a
  secret is masked.

Then: **GitHub Actions > AWS smoke test > Run workflow**, choose the branch and the OpenSearch version (default
`2.19`; the domain's engine version is `OpenSearch_<it>`, so `3.x` needs a version the service offers, which this page
does not claim), and approve the environment. Read the job summary.

### The medium and large runs (`scale` input)

The workflow has a **`scale`** input: `off` (default, what every earlier run did; the benchmark report calls it **small**),
`medium` or `large`. All the numbers are in one place, one block per scale at the top of `smoke.sh` (a later `huge` is one
more block there, its name in `SCALES`, and one entry in `benchmarks/report/benchmark_report.py`); `scale_rows` (optional, `medium`
and `large` only, at least 100,000) changes the load size.

| | `off` (small) | `medium` | `large` |
|---|---|---|---|
| Domain | one `t3.small.search` data node, 10 GB gp3 | one `m6g.large.search` data node, 50 GB gp3 | one `m6g.large.search` data node, 100 GB gp3 |
| Bulk load (`--bulk-rows`) | 100,000 Horse rows | 250,000 Horse rows (`scale_rows` overrides) | 1,000,000 Horse rows (`scale_rows` overrides) |
| Rows per load request (`--bulk-request-rows`) | all in one request | at most 250,000 | at most 250,000 |
| Projection test (`--projection-sizes`) | 1,000, 10,000, 100,000 | 100,000 only | 100,000 only |
| After the load (`--rerun-after-bulk`) | not run | latency, concurrency and the traversal-budget checks again, plus latency of a count and a first page of the bulk Horse rows | the same |

The large projections (the bulk rows, up to millions) are no longer part of these runs: a 10,000,000-row run spent about 50 minutes in
them. `medium` and `large` keep the 100,000-row projection as a check that saving and reading back a result works, and the large
sizes are run by their own workflow, [the projection smoke](#the-projection-smoke-workflow-aws-projection-smokeyml-built-2026-12-26-not-yet-run-on-aws).
What a medium or large run therefore does **not** measure is the cost of a projection at the bulk-row size.

Order in a medium or large run: the tutorial checks, latency and the feature checks on the small data first, then the bulk load
(rows per second is the load's `bulk load speed` row), the 100,000-row projection test, then the read checks again
with the bulk rows in the domain, then the restart check; the probe, minimize and renewal steps follow as usual. Compare
the two latency rows of each kind to see the effect of size. The reruns repeat the Dragon and Person queries, so the
Horse rows are measured by the two added `Horse` rows; the traversal budget check still runs on the tutorial graph.

Projection writes: a target below 1,000,000 rows is saved by one blocking call; from 1,000,000 rows the smoke creates the cursor with
`async: true` (`POST /fuse/query/cypher`) and polls `GET /fuse/query/{id}/projection/progress` until `done`. A failed write is a FAIL row
that keeps the start of the engine's answer (masked, 300 characters) and the milliseconds it took, and `results.json` holds both
(`write_error`, `write_failed_after_ms`). A background projection that ends `failed` keeps its progress record and up to 2,000
characters of its `error` (masked): the error under a failed search's `all shards failed` is past the first 300 (KNOWN_ISSUES Q70).

Budgets under a bulk load: before 0.20.0 `fuse.traversal.budget.maxNodes` was counted across all the pages of one cursor also for a plain
scan, so it capped a paged read of the bulk rows, and the image ships 5,000,000 (a 10,000,500-row run answered 422 on its paged count and its
projection; KNOWN_ISSUES Q68, now per page). The smoke still raises it, for any check that follows relationships or runs an older image. For
medium and large the smoke appends `maxNodes` (twice the bulk rows, never below 5,000,000) and `timeoutMs` (0.34 ms per row, never below
600,000; three times the rate of the 100,000-row write, not measured at larger sizes, a starting value) and, as the engine key
`opensearch.default_search_size` (twice the bulk rows, never below the image's 10,000,000: a scan that reaches it with rows left answers 422 `scan limit reached`,
KNOWN_ISSUES Q69; `opensearch.max_search_size` only clamps a step's own limit and stays). At the default 250,000 rows of medium the floors win, so the values equal the image's; they
rise past them from about 2,500,000 bulk rows (maxNodes), 1,765,000 rows (timeoutMs) and 5,000,000 rows (default_search_size) to the engine's config in both
engine starts, and records them in `results.json` as `engine_budget` (null for scale off: the image's own caps). A check that gets
422 keeps only the budget, limit and hop of the engine's error in its failure message.

Why this instance and size: the [AWS quotas page](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/limits.html)
lists `m6g.large.search` with EBS gp3 from 10 GiB to 1 TiB (100 GB is inside it) and a 10 MiB limit on one HTTP request
payload; the engine sends a load in chunks of 10,000 rows or 5 MB by default, under that limit. The engine holds a whole
load request in its 1 GB heap: 500,000 rows (about 24 MB) in one request loaded on `medium`, 750,000 (about 36 MB) in one
request failed on `large` with no row stored, so medium and large now send at most 250,000 rows per request
([investigation](../../../benchmarks/BULK_LOAD_INVESTIGATION.md)). A failed load request stops the load, and `results.json`
keeps why: `bulk_load.error` (the HTTP status and the start of the answer, masked), `requests_answered` and `rows_stored`. Not verified: that
`m6g.large.search` offers the OpenSearch version you pick (check the console for 3.x).

Time (the job stops at 120 minutes, not raised): the create step waits at most 45 minutes and the delete at most 30,
which leaves 45 for the build and every check, whatever the scale (a standing domain has neither wait). The bulk load of 1,000,000 rows is 10 times
the 100,000-row load that took 14 s, so seconds to minutes if it scales linearly (derived, not measured); the projection
test at 1,000,000 rows is the unknown. No large run has happened: if the job nears the limit, lower `scale_rows`. A job
that times out or is cancelled still runs the `always()` steps, which delete the domain (`teardown.sh` deletes every
`yangdb-smoke-*` domain whatever its size, and its volume goes with it); check the console after any large run.

### Runs longer than an hour (built 2026-12-26, not yet run on AWS)

**What failed (measured, 2026-12-26):** a 10,000,000-row run on a standing domain started at 20:02 UTC. Everything passed until about
21:05 UTC; then every call failed with `The security token included in the request is expired`: HTTP 403 for the script's own calls to
the domain, HTTP 500 from the engine. 17 checks failed, all after that moment. Both sessions last one hour: the deployer's
(`configure-aws-credentials`, its default) and the engine role's (assumed from the deployer's session, "role chaining", which AWS limits to one
hour whatever the role's maximum is). The engine and the script held the first set for the whole run.

**What changed:**

- **Renewal:** `smoke_checks.py --renew-every 15 --renew-cmd "smoke.sh assume"` runs `smoke.sh assume` in the background while the checks
  run. Each time it asks GitHub for a new OIDC token, signs in as the deployer role again and assumes the engine role for another hour. A failed
  renewal is tried again 15 minutes later. The row `engine-role credentials renewed every 15 minutes` says how many were
  written, and is a `FAIL` when the last one was not.
- **The script's own calls** read the credentials file on every request (`SMOKE_CREDS_FILE`).
- **The engine renews by itself, with no restart:** its SDK reads the file through `credential_process` and asks again when its set is about to
  expire. This is the path `--phase refresh` already checked on a real domain with 15-minute credentials.
- **The steps after the checks** that sign as the master user (probe, minimal role) start with a new deployer sign-in.
- **IAM:** nothing to change. It is the same role, trust policy and session length as before; a longer maximum session on the deployer role
  would not help, because the engine role's hour comes from role chaining.
- **Logs:** the renewals' masks go to stderr. The second engine's renewal used to print them to stdout, so `refresh.log`, which is uploaded, held
  that set of engine-role credentials (valid for 15 minutes) in clear.

**Not verified on real AWS:** the renewal inside the checks step, a run of more than an hour, and how long GitHub goes on giving a job new
OIDC tokens. The tests use a fake `aws`, a fake OIDC endpoint and a stub domain that refuses the first set.

**Is 120 minutes enough?** (estimates, scaled linearly from the 10,000,000-row run: load 440.9 s, normal run 433 s, projection write 295 s, read-back
1,942 s)

- **10,000,000 rows:** those four take 52 minutes. With the build, the other checks and the optional 18-minute renewal check it should fit on a
  standing domain. The limit stays at 120.
- **100,000,000 rows** (see [the engine on EC2](#the-engine-on-ec2-workflow-aws-engine-ec2-smokeyml-built-2026-12-26-first-run-2026-12-27)): the same four would take about 8.6 hours, of which the read-back is 5.4 and the load 1.2. That is over the 6 hours a job may run on
  a GitHub-hosted runner, so raising `timeout-minutes` cannot make it fit. It needs a smaller projection than the load, or
  another runner.

If a run is cancelled or its delete step failed, delete by hand (credentials of the deployer role, or any identity
allowed `es:DeleteDomain`):

```bash
AWS_REGION=us-east-2 docs/deploy/aws/smoke/teardown.sh
```

### Several engine tasks on one runner (`engine_tasks` input, built 2026-12-17, not yet run on AWS)

The workflow has an **`engine_tasks`** input: `1` (default: one engine, exactly what every earlier run did), `2` or `3`.
With 2 or 3, `smoke.sh engine` starts that many engine containers (`yangdb-smoke` on port 8888, `yangdb-smoke-task2` on
8890, `yangdb-smoke-task3` on 8891; each draws its own engine id when it starts, so each writes its own heartbeat) on one
Docker network, and [balancer.sh](balancer.sh) starts nginx in front of them on port 8880.

- **The balancer is an approximation.** nginx `least_conn` sends each request to the engine with the fewest open
  connections from nginx. It is the closest local match to the AWS Application Load Balancer's "least outstanding requests"
  algorithm, not the same code. **No stickiness** is configured, on purpose: the run shows what a next page asked on another
  task answers. No retry on another engine and no passive health marking either, so a failure is seen as it happens.
- **One runner, shared CPU.** Every engine container runs on the same GitHub runner and shares its CPU and memory. This
  measures balancing and load behaviour, **not scale-out**: the throughput rows are measured side by side and no scaling
  is claimed from them. Real separate Fargate tasks are a later run that needs its own go-ahead.
- **The other checks stay on task 1** (`--fuse`, port 8888), so their rows compare with earlier runs: without stickiness,
  their cursor follow-ups (a next page, the page route, a projection read-back) would meet the 409 at random. The restart
  check restarts every task and then the balancer (`smoke.sh restart-cmd`), and waits until every task answers.

The added rows (`check_multi_task`, `--tasks` and `--balancer` from `smoke.sh task-args`), on the tutorial data before the
feature checks:

| Row | What is checked or measured |
|---|---|
| saved page on another task | a query with a cursor and its first page made on task 1 (ttl one hour); task 2 reads that page (`GET .../page/{id}/data`, served from `fuse_system`, F35.2). A `FAIL` with the status and the start of the answer if it can't |
| next page on another task | the next page and a new page of that cursor asked on task 2: refused with **409** (F35.3a, [aws.md](../../aws.md) "the iterator lives only in the task that made it"). The row shows the engine's answer and what `fuse_system` holds; any other answer is a `FAIL` with its status and body |
| next pages through the balancer | 6 next pages of one cursor made through the balancer, asked through it (`info`): how many answered, how many were refused with 409. What a client without sticky sessions sees |
| throughput | the same load, 100 one-hop queries from 10 workers, on task 1 directly and then through the balancer: right answers, queries per second, p50 and p95 (`info`; a wrong or failed answer makes the row `FAIL`) |
| spread through the balancer | how many of the balanced requests each engine answered, counted from the `X-Upstream-Addr` header `balancer.sh` adds (`info`; the addresses are only counted, never stored) |
| each task's share | each task's `GET /fuse/metrics` before and after the balanced load: the change of `fuse_query_latency_seconds_count` (every language) is that task's queries, and its share of the total; `fuse_cursors_open` before and after (`info`). A scrape that fails is shown with its status. The first CI rehearsal found the timer absent: the engine did not time `GET /query/cypher/run` ([KNOWN_ISSUES](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/KNOWN_ISSUES.md) Q58, fixed for 0.18.0); against an engine without the fix this row says so and the spread row above is the measure |

What `/fuse/metrics` has (F15, and the 0.19.0 load report): `fuse_query_latency_seconds` (a timer per `language`; it
times `GET /query/cypher/run` since Q58 was fixed), `fuse_cursors_open`, the planner cache, the JVM heap gauges,
`fuse_requests_in_flight`, `fuse_query_latency_p50_seconds` and the CPU gauges (`process_cpu_usage`,
`system_cpu_usage`); the node heartbeat in `fuse_node_info` carries the load ones under `load` (the heap as one used
and one max value; see
[the AWS guide](../../aws.md), "Metrics"). No queue depth: the web server's queue is not exposed. A load-aware router
comes only if these measurements show that least outstanding requests is not enough
([ROADMAP](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/ROADMAP.md)). The checks do not read the new gauges
yet.

`results.json` gets the numbers under `multi_task` (`null` in a one-task run); the benchmark report shows them in a small
"Several engine tasks on one runner" table under that scale's table. The CI Docker e2e job rehearses the two-engine flow on
every pull request (a second engine on the compose network, the balancer, the checks with `--tasks`, the restart of both),
then removes the second engine and the balancer.

### A multi-node domain (`data_nodes`, `zone_aware`, `dedicated_masters` inputs, built 2026-12-18, not yet run on AWS)

Every run so far used one data node. Three more workflow inputs change the domain itself (not the engines on the runner):

| Input | Default | Effect on `create-domain --cluster-config` |
|---|---|---|
| `data_nodes` | `1` | `InstanceCount=N` (1, 2 or 3). `1` with the other two off is the old call, character for character: `InstanceType=<type>,InstanceCount=1,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=false` |
| `zone_aware` | off | `ZoneAwarenessEnabled=true,ZoneAwarenessConfig={AvailabilityZoneCount=2}` (3 with 3 nodes) |
| `dedicated_masters` | off | `DedicatedMasterEnabled=true,DedicatedMasterType=m6g.large.search,DedicatedMasterCount=3` |

**Refused before anything is created.** `smoke.sh preflight` (the workflow's first step, before the build, and again at the start of
`create`; no AWS call) stops a run with a message for: `zone_aware` with one node (a single node cannot be spread over zones); a node count
that is not a multiple of the zone count (AWS's rule); more than one data node or dedicated masters with `scale=off` (the
`t3.small.search` node: this test does not try them, so it asks for `scale` medium or large, `m6g.large.search`); and a value outside
1 / 2 / 3 or true / false. **Not verified here:** AWS's own limits for `t3.small.search` (whether it allows several nodes or dedicated
masters) and for the master type in each region; the refusal is this test's choice, not a quoted AWS limit. Teardown is unchanged: the
domain is deleted in the last step, always.

The added rows run in the **probe step** (as the master user: a scratch index needs create rights the engine role lacks), on the data the checks
step loaded, when `data_nodes` is 2 or 3:

| Row | What is checked |
|---|---|
| cluster health | `green` and `number_of_data_nodes` equals the nodes asked for; anything else is a `FAIL` |
| scratch index | a one-shard index with `min(N-1, 2)` replicas turns green within 60 s (the replicas found nodes to live on), then is deleted, also when the check fails |
| shards per node | started shards of the fuse and smoke indices on each node, counted and shown as numbers, most first, never names or addresses; every data node must hold some (`FAIL` otherwise) |
| replicas of the engine's indices | the distinct `number_of_replicas` of the engine's own indices (`info`) |
| zones (with `zone_aware`) | no shard has two copies in one zone, from `_cat/nodeattrs` (`zone` attribute); `info` "not checked" when the domain shows none |

`results.json` gets `cluster` (`null` for one node): `data_nodes`, `zone_aware`, `dedicated_masters`, `status` and `shards_per_node` (sorted numbers).
**Costs more:** two or three `m6g.large.search` nodes, and three more for dedicated masters, cost several times one node per hour; **AWS cost
not measured**, check the [pricing calculator](https://calculator.aws/). The environment's approval click applies as always. A multi-node
domain takes longer to create (the 45-minute limit of `create` is unchanged).
What only a real run can prove: that the service accepts these create calls, that the domain turns green, that replicas and the zone
spread are what the checks expect, and that the node attribute is called `zone`.

### The benchmark report: producing and committing a result

Every run writes **`results.json`** (`--results-json`): only measured numbers (scale name, instance type, volume GB, bulk rows,
OpenSearch version, the UTC day, bulk load seconds and rows per second, each projection size, latency p50, p95 and max, concurrency,
restart seconds, the domain's rejections, check counts, the names of failed checks and, for each, a masked message of at most 300 characters in `checks.failure_messages`
that keeps the error type: exception class, HTTP status, engine error text); anything the run did not produce is `null`.
It holds no run id, endpoint, domain name, account, role, user, ARN, e-mail, IP or host name (the writer replaces any string that
looks like one, and a test scans a fake run for them). The workflow uploads it as the artifact `aws-smoke-results` for 14 days and
never prints it: the run page is public and run logs are deleted after each run, so the file is the only record of the numbers.

To put a run on the page:

1. Download the `aws-smoke-results` artifact of the run you want to record (the same day: it expires).
2. Read the file. Check by eye that it has no run id, endpoint, account or name (`benchmark_report.py --check` also refuses one).
3. Save it as `docs/benchmarks/aws/<scale>.json` with `<scale>` the `scale` inside it (`small`, `medium` or `large`), replacing
   the older run of that scale.
4. `python3 benchmarks/report/benchmark_report.py --write` regenerates `docs/benchmarks/aws.html`; commit both in a pull request
   (CI runs `--check`).

A failed or partial run still writes the file: its failed checks are listed and the measures it did not reach stay `null`
("not measured" on the page). Commit it only if you want the page to show that run. The AWS cost of a run is not in the file.

### Bytes per row (`storage` in results.json)

The probe step also reads the size on disk of the `horse` index, the one the bulk load writes, as the master user (the engine role
has no stats rights), and records `storage`: `primary_store_bytes`, `total_store_bytes` (with replicas), `docs`,
`bytes_per_row_primary` (primary bytes divided by docs, `null` when docs is 0), `shards` and `replicas`, plus an info row in the
summary. It is measured after a refresh and before any force-merge (the smoke never force-merges that index), so it includes
unmerged segments. It holds for the generated Horse rows of the smoke and is not a general figure for other data. If the read
fails the row says "not measured" and `storage` stays `null`; it never fails the run. `docs/benchmarks/SIZING_1TB.md` takes its bytes
per row from here.

#### Size at each stage (since 2026-12-28)

The `storage` block was `null` on the EC2 runs (for example the 1,000,000-row run) because only the probe phase (`--phase probe`) read it, and the
EC2 run is the projection phase (the engine role, no master user), which never did. The projection phase (and the checks phase's projections) now
reads the size after the bulk load (`stage` `after_bulk_load`) and after each projection (`after_projection`, with `target_rows`), as the engine role
through the same signed client, so there is no extra step. Each entry of `storage.stages` has, for the `horse` data index and the
`projection_dragons` saved-results index: `primary_store_bytes`, `total_store_bytes`, `docs`, `replicas`, `shards`, `bytes_per_row_primary` and
`bytes_per_row_total` (size divided by the rows the load stored; for the saved-results index by its own docs, nested ones included); and `node_disk`
(each data node's `disk_used_percent`, `disk_used_bytes` and `disk_total_bytes` from `_cat/allocation`, no node names) with
`disk_used_percent_max`. The flat fields of `storage` stay those of the stage after the load. The reads need `indices:monitor/stats` and
`cluster:monitor/nodes/stats` on the engine role; both were added to `fgac-role.json` and `smoke.sh`'s role. A role without them gives "not measured"
for that figure (an info row, `null`, and the reason in the stage's `not_measured`), and the 403 is not counted against the run. The load rate
and behaviour are unchanged: the reads happen after the load's timer has stopped. The page shows these rows only for a run that has them.

### Plan a data size (calibrate with a 20M-row run first)

Bytes per row depends on the rows, so measure before you plan:

1. Run about 20,000,000 rows (`bulk_rows`), with the replica count you will use. Read `storage.bytes_per_row_primary` and `replicas` of its results.json
   (`null` means not measured: fix that before planning; no figure of a 20,000,000-row run exists yet).
2. `python3 docs/deploy/aws/smoke/size_plan.py --target-gb 100 --from-results results.json --nodes 3 --volume-gb 100` prints the row count for a
   target of 100 GB of primary data (`--total` makes the target primary plus replicas), the primary and total size, and 85% of nodes x
   `volume_gb`. Exit code 1 when it does not fit. A GB is 1024^3 bytes; `--decimal` counts the target in 10^9 bytes instead (100 GB is then about 1.4 billion rows, not 1.5; the volumes stay in GiB). `--bytes-per-row N` takes a figure you read yourself.
3. Primary plus replica copies must stay under the **low watermark: 85% of the raw disk (data nodes x volume_gb)**, or shards stop being
   allocated. Leave room for merges (a force-merge or a large merge can need as much free space as the shard), the translog, the saved-results index
   and the second copy while a node is replaced. The `after_projection` stages show the saved-results index growing: add it to the plan.
4. The figure holds for the generated Horse rows of the smoke at that shard and codec setting; another row shape needs its own calibration.

### A measured run at 1,000,000 rows (2026-12-26)

One run against a standing domain, committed as [large-1m-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/large-1m-standing.json)
(its `scale` is `large-1m`, so it sits beside the 10,000,000-row `large-standing.json` instead of replacing it) and shown on the
[benchmark page](https://yang-db.github.io/yang-db/benchmarks/aws.html). Every number below is in that file; a sum or ratio is marked *derived*.

- **Setup:** OpenSearch 3.9; a standing domain of 3 data nodes (`r8g.large.search`), 100 GB of gp3 each; engine heap 2g; one engine on a
  GitHub runner; the engine built from `main` at that time; credential renewal and permission minimising skipped.
- **Checks:** 66 passed, 0 failed (39 informational).
- **Bulk load:** 1,000,000 rows in 35.0 s, 28,563 rows/s, 0 failed rows.
- **Storage:** 73.2 bytes per row of primary data (1 shard, 0 replicas, the `horse` index).
- **Projection of 1,000,000 rows:** normal run 34,779 ms, write 30,157 ms, read-back 96,125 ms over 1,001 pages; the first page read
  back took p50 55 ms against p50 195 ms for a rerun of the query. (Projection of 100,000 rows: 5,497 ms, 4,876 ms and 9,439 ms.)
- **Concurrency:** 50 of 50 queries right on 10 workers, 31.6 queries/s; during a bulk load 37.0 queries/s, 50 of 50 right, one asked again.
- **Latency, p50:** count of Dragon 254 ms; first page of 10 Persons 130 ms; one hop `MemberOf` 207 ms.
- **Domain:** 0 search-rejected and 0 write-rejected; cluster green; shards per node 5, 2 and 1 (uneven).

What this does **not** show: it is one run, from a GitHub runner that is not a production client; the AWS cost was not measured; the
10,000,000 and 100,000,000-row runs follow.

### A partial, failed run at 10,000,000 rows (2026-12-26)

One run against the same standing domain, the same day as the 1,000,000-row run above, committed as
[large-10m-2-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/large-10m-2-standing.json) (its `scale` is `large-10m-2`; the
earlier 10,000,000-row run of 2026-12-23 stays in `large-standing.json`) and shown on the
[benchmark page](https://yang-db.github.io/yang-db/benchmarks/aws.html). It is **a failed run**: 47 checks passed, 17 failed, 26 informational. Every
number below is in that file; a sum or ratio is marked *derived*.

- **Setup:** as the 1,000,000-row run: OpenSearch 3.9; 3 data nodes (`r8g.large.search`), 100 GB of gp3 each; engine heap 2g.
- **Bulk load:** 10,000,000 rows in 440.9 s, 22,683 rows/s, 0 failed rows, 40 requests of 250,000 rows. Against 28,563 rows/s at 1,000,000 rows
  the same day on the same domain (*derived* comparison; the cause of the difference was not investigated).
- **Projection of 100,000 rows:** normal run 9,710 ms, write 6,467 ms, read-back 13,382 ms over 101 pages.
- **Projection of 10,000,000 rows:** 10,000,500 rows saved; normal run 433,128 ms, write 295,362 ms, full read-back 1,942,078 ms over 10,001 pages;
  aggregate p50 185 ms; the first page read back took p50 109 ms against p50 289 ms for a rerun of the query.
- **Latency and concurrency before the bulk load:** p50 368 ms (count of Dragon), 212 ms (first page of 10 Persons), 341 ms (one hop `MemberOf`);
  50 of 50 queries right, 22.9 queries/s.
- **What failed, and why:** all 17 failed checks ran after the session credentials had expired, about an hour into the run: the domain answered
  HTTP 403 (the security token included in the request is expired) to the script's own signed calls, and the engine answered HTTP 500 once its own
  credentials had expired. The failed checks are the reads with the bulk rows loaded, concurrency with the bulk rows (0 of 50 right, every query
  HTTP 500), the node budget, the restart, the cluster health, the shards per node and the probe.
- **Not measured at 10,000,000 rows:** latency, concurrency, the node budget and the restart with the bulk rows loaded; thread-pool rejections; the shard
  spread; the storage bytes per row (the `storage` block is `null`; the 73.2 bytes per row of the 1,000,000-row run is not a 10,000,000-row result);
  the AWS cost.
- **Cause and fix:** the harness credentials lasted one hour (role chaining). The fix is in [PR #581](https://github.com/YANG-DB/yang-db/pull/581)
  (merged in #581). The 10,000,000-row run of 2026-12-26 below is the rerun this section asked for.

## The projection smoke (workflow `aws-projection-smoke.yml`, built 2026-12-26, not yet run on AWS)

A separate, manual-only workflow for the large projection runs: saving the result of a query of up to millions of rows and
reading it back. **Actions > AWS projection smoke test > Run workflow.** It uses the same environment (`aws-smoke`, so the
same approval), the same deployer role and the same concurrency group (`aws-smoke`: it never runs at the same time as the
other smoke workflows). It runs on the **standing domain only**: it attaches to it (`smoke.sh attach`, which refuses a
shape different from `data_nodes`) and never creates, resizes or deletes a domain; it has no create or delete step, and
`smoke.sh` refuses `SMOKE_PROJECTION_RUN` without the standing domain. It removes only the smoke's own indices, at the start and at
the end, as the other standing-domain runs do.

| Input | Default | |
|---|---|---|
| `opensearch_version` | 2.19 | the standing domain's version (nothing is changed) |
| `scale_rows` | 1000000 | rows of the bulk load, at least 100,000 |
| `projection_sizes` | empty: 100,000 and `scale_rows` | comma-separated positive whole numbers, no spaces, at most 10, each at most `scale_rows`; anything else stops the run in the first step, before the build and before any AWS call. It reaches the scripts through the environment, never inside a command line |
| `engine_heap` | the image's 1g | as in the main smoke (a 10,000,000-row load needs more; not a measured value) |
| `data_nodes` | 1 | declares the standing domain's shape, checked, never changed |

What it runs, in order: the engine's init calls (id generator, the Dragons ontology, the indices), the bulk load (requests of at most
250,000 rows, the budget caps of `large`), then for each size the normal run of the query, the projection write, the full read-back in
pages of 1,000, the first page re-run against read, and an aggregate over the saved rows (the same code as the main smoke's
projection rows, `smoke_checks.py --phase projection`). Around them, as the master user, `--phase pool` reads the write and search
thread pool rejections, and the CPU and heap of the data nodes, before and after.

What it does **not** measure: the tutorial data and its queries, latency, concurrency, the traversal budgets, knn, the fuse-mcp process, the
engine restart, credential renewal, the minimal role, storage bytes per row and the replica or shard checks. The CPU and heap are one
reading at each end of the run, not a peak or an average, so a short spike in the middle is not seen. The rejection figures are
counters read before and after (shown as not measured if a node restarted in between). The engine runs on the runner, so its own CPU is
the runner's, not the domain's. A 1-hour credential limit applies to each step as in the other workflows (the readings after the projections
assume the deployer role again); the job stops at 240 minutes.

Results: the same `results.json` shape (name `projection`, plus the optional `projection_pool` section), uploaded as the artifact
`aws-projection-smoke-results`. Commit it as `docs/benchmarks/aws/projection-standing.json` (see "The benchmark report"): the report
renders it as its own section, "Projections (dedicated run)". The file records the sizes that actually ran (`projection[].target_rows`), so a
run with fewer sizes shows only those; the other results files stay valid.

### A passing run at 10,000,000 rows (2026-12-26)

The rerun of the partial run above, after the credential-renewal fix of [PR #581](https://github.com/YANG-DB/yang-db/pull/581): the third 10,000,000-row run,
committed as [large-10m-3-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/large-10m-3-standing.json) (its `scale` is
`large-10m-3`) and shown on the [benchmark page](https://yang-db.github.io/yang-db/benchmarks/aws.html). 67 checks passed, 0 failed (39 informational).
Every number below is in that file; a sum or ratio is marked *derived*.

- **Setup:** OpenSearch 3.9; a standing domain of 3 data nodes (`r8g.large.search`), 100 GB of gp3 each; engine heap 2g.
- **Bulk load:** 10,000,000 rows in 580.6 s, 17,224 rows/s, 0 failed rows. On this domain the rate was 28,563 rows/s at 1,000,000 rows, 22,683 at
  10,000,000 (the partial run) and 17,224 here (*derived* comparison; the cause was not investigated).
- **Storage:** 69.7 bytes per row of primary data (696,663,229 bytes, 1 shard, 0 replicas, the `horse` index).
- **Projection of 100,000 rows:** normal run 8,648 ms, write 7,351 ms, read-back 21,021 ms over 101 pages.
- **Projection of 10,000,000 rows:** normal run 551,173 ms, write 360,522 ms, read-back 2,864,739 ms over 10,001 pages; the first page read back took
  p50 195 ms against p50 472 ms for a rerun of the query; aggregate p50 298 ms. The saved-results index took 1,253,470,719 bytes.
- **Concurrency:** 50 of 50 queries right, 16.2 queries/s; with the bulk rows loaded 15.9 queries/s.
- **Latency, p50:** count of Dragon 593 ms, first page of 10 Persons 349 ms, one hop `MemberOf` 563 ms; with the bulk rows loaded 539, 317 and 506 ms;
  first page of 10 Horses 438 ms; count of the Horse rows over pages of 10,000 538,813 ms (2 runs).
- **Domain:** 0 search-rejected and 0 write-rejected; shards per node 5, 2 and 1 (uneven); the engine was healthy again 6 s after its restart.

What this does **not** show: it is one run, from a GitHub runner that is not a production client; the AWS cost was not measured.

## The engine on EC2 (workflow `aws-engine-ec2-smoke.yml`, built 2026-12-26, first run 2026-12-27)

**Status: one run, 1,000,000 rows, passed (2026-12-27); see [the first run](#the-first-run-1000000-rows-2026-12-27) below.** The 100,000,000-row run (2026-12-27, passed, partial projection) is in [its own subsection](#the-100000000-row-run-2026-12-27).

In the other smokes the engine runs on the GitHub runner, outside AWS. Here **one EC2 instance** runs the engine container and the
[projection smoke](#the-projection-smoke-workflow-aws-projection-smokeyml-built-2026-12-26-not-yet-run-on-aws)'s phase: init, the bulk load, and each
projection's write and read-back. Every request between the script, the engine and the domain starts inside the region. The domain is the same standing
domain with its public endpoint; it is not a VPC domain, so this is not the private-network setup of [SIZING_1TB.md](../../../benchmarks/SIZING_1TB.md).
The runner-based smokes stay the choice for smaller runs.

**Actions > AWS engine-on-EC2 smoke test > Run workflow.** Same environment, approval, deployer role and concurrency group as the others.
Standing domain only: it never creates, resizes or deletes a domain.

| Input | Default | |
|---|---|---|
| `opensearch_version`, `scale_rows`, `projection_sizes`, `data_nodes` | as in the projection smoke | same checks, before any AWS call |
| `engine_image` | `ghcr.io/yang-db/yang.db:0.20.0` | a published release (the instance builds nothing); it has a `linux/arm64` image |
| `engine_heap` | the image's 1g | leave memory to the load script, see below |
| `instance_type` | `m7g.2xlarge` | `c7g`, `m7g` or `r7g`, each `.xlarge`, `.2xlarge` or `.4xlarge` (Graviton) |
| `long_run` | false | the run may outlast one job, see below |
| `slice_test` | false | also measure [one projection in slices](#one-projection-in-slices-slice_test-built-2026-12-27-run-on-aws-at-5000000-rows); `scale_rows` at most 10,000,000 |
| `agg_bench` | false | also run the [Cypher aggregation benchmark](#cypher-aggregation-benchmark-agg_bench-built-2026-12-28-not-yet-run-on-aws) on `scale_rows` generated rows of its own |
| `agg_rows` | empty (`scale_rows`) | with `agg_bench`: the rows its benchmark loads; required above 100,000,000 `scale_rows`; its ids start above the load's last id |
| `load_streams` | 1 | load requests in flight at once, 1 to 8 (built 2026-12-28, not yet run on AWS). 1 sends them one at a time, as every earlier run. See [parallel load streams](#parallel-load-streams-load_streams-index_shards-load_sweep) |
| `index_shards` | empty (the image's 1) | primary shards of the data index, 1 to 24, set in the engine's config before it creates the indices; read back from the domain and checked |
| `load_sweep` | false | instead of the load and the projections: `scale_rows` rows at 1, 2, 4 and 8 streams in turn, results under `load_sweep` |

### Parallel load streams (`load_streams`, `index_shards`, `load_sweep`)

Built 2026-12-28 for [the 100 GB load plan](../../../benchmarks/LOAD_100GB_PLAN.md); **not yet run on AWS**, so no speed is claimed here. The defaults (1 stream, the
image's 1 shard, no sweep) send exactly the requests of every earlier run.

- **`load_streams`** (1 to 8): the script keeps that many load requests in flight at once. Every request is sent once; its ids are the row numbers, so no two
  streams share an id. One failed request stops new ones, lets those in flight end, and `bulk_load.error` names it; no rate is recorded. The engine's REST
  client keeps 10 connections per host, so 8 is the most. `bulk_load` gains `workers`, `request_seconds_p50` and `request_seconds_p95`.
- **`index_shards`**: `smoke.sh engine_conf` appends `opensearch.index.shards = N` to the engine's config, so every entity and relation index is created with N
  primary shards (saved results stay at 1). The script reads `index.number_of_shards` of `horse` back and fails the run when it differs. Latency on N shards is
  not comparable with a run on another count: `bulk_load.shards` and the report show it.
- **Checkpoints and partial results.** A load of 100,000,000 rows or more runs in segments that end at 10%, 50% and 100% of its requests (`--load-checkpoints`).
  At each one the requests in flight have ended, the index is refreshed, and the domain's count minus the count before must equal the rows the engine said it
  stored; a difference stops the load (the rate would mean nothing). `results.json` is written at each checkpoint, at the end of the load and after each
  projection with `"partial": true`; the final write replaces it. A run that is cut off keeps what was measured. `ec2.sh collect` already fetches
  `results.json`; going on after an instance is lost is not built.
- **`load_sweep`**: `scale_rows` rows at 1, 2, 4 and 8 streams in turn into one index (ids continue where the step before ended), no projections. Per step
  in `load_sweep.steps`: `rows_per_second`, `failed_rows`, `rows_stored` against `count_reconciled`, `request_seconds_p50/p95`, `loader_cpu_seconds` (the load
  script's own), the domain's write rejections during the step and its CPU and heap after it (read as the engine role; `null` when refused), and
  `engine_cpu_percent` / `engine_heap_percent`, which are **not measured**: the harness does not sample the engine. `load_sweep.go` is `true` when the 4- or
  8-stream step reached 90,000 rows/s with 0 failed rows and a matching count, `false` when neither did, `null` when neither has a speed. A step with a
  failed row or a lost row ends the sweep. The caps (`maxNodes`, `timeoutMs`, `default_search_size`) are sized to all four loads. Needs `load_streams` 1.
- **Never over 2,147,483,647.** `default_search_size` is twice the rows, but the engine casts it to a 32-bit integer ([Q100](../../../revival/KNOWN_ISSUES.md)): above
  1,073,741,823 rows the doubled figure overflowed. `smoke.sh budget_overrides` now caps it, `maxNodes` and `timeoutMs` at 2,147,483,647.
- **The projection at 1.4 billion rows.** The filter `h.distance < k` keeps at least 0.1% of the rows, so "100,000" would pick 1,400,000. When the load is more than
  1,000 times the target the query uses a second field (every 2,000th, 3,000th or 6,000th row) instead; at 1.4 billion rows "100,000" still saves 233,334, the finest the generated rows allow. (No `LIMIT`: the projection cursors refuse one; a filter on `id` was not used: [Q90](../../../revival/KNOWN_ISSUES.md).) The second-field filters run against the engine in the CI rehearsal (a 10-row projection of 20,000 rows) and on AWS; a first run on a large load is the check.

Dispatch of the 40,000,000-row sweep (the plan's go / no-go): `scale_rows=10000000`, `projection_sizes` empty, `load_sweep=true`, `index_shards=6`,
`load_streams=1`, `engine_heap=8g`, `instance_type=m7g.2xlarge`, `data_nodes=3`, `engine_image` the workflow's default, `long_run` false, on a standing domain of 3 x `r8g.2xlarge.search` with 250 GiB each (the plan's shape; spin it up first with `aws-domain-up`).

### How it works

The script is [ec2.sh](ec2.sh). On the runner, as the domain's master user: attach, the FGAC role, the cleanup and the thread pool readings (small calls,
the same steps as the projection smoke). Then:

1. `launch`: one Amazon Linux 2023 instance (image id from AWS's public SSM parameter), no key pair, a security group without inbound rules, IMDSv2 only,
   a 30 GB encrypted volume that goes with it, tags `purpose=yangdb-smoke-ec2` and the workflow run's number. Refused while another instance with that `purpose` is live.
2. `start`: through SSM Run Command, the instance downloads the scripts of the workflow's commit from this public repository and starts the run as a systemd unit.
3. `wait`: asks for the state once a minute. The runner's own sessions can expire or drop without touching the run.
4. `collect`: `results.json`, the summary and the masked log tails come back through SSM.
5. `terminate`, always.

**Credentials: the instance profile is the engine role itself** (`yangdb-smoke-engine`). The domain's access policy and the FGAC mapping already name that
role, so neither the domain nor its policy changes. The engine finds the credentials through the AWS SDK's default chain and the load script asks the instance metadata
on each call; AWS renews them, so the one-hour limit of a role assumed from another role's session does not apply. The metadata hop limit is 2 so that the
engine reads them from inside its container.

**Results without a bucket:** an SSM answer holds at most 24,000 characters, so `collect` reads each file gzipped, in base64 pieces of 20,000 characters, and
compares its SHA-256. `results.json` is a few kilobytes. A bucket would add a resource, a policy and something to clean up.

**What ends the instance:**

- the `Terminate the instance` step runs on success, failure and cancellation, and waits until no live instance carries the run's tag. It finds the instance by tag, so
  a launch that was cut off half-way is covered. If it cannot verify, the step fails and says so;
- the instance's own timer: the first line of its user data is `shutdown -h +350`, and a shutdown terminates it
  (`InstanceInitiatedShutdownBehavior=terminate`). `start` refuses to run anything when the timer is not set. This is what is left when the runner dies.

By hand: EC2 console, instances with the tag `purpose` = `yangdb-smoke-ec2`, Terminate.

### Runs of more than about five hours (`long_run`)

GitHub stops a job on a hosted runner at 6 hours. The run on the instance does not depend on the runner, but something has to collect and terminate. Without `long_run`
the workflow stops waiting after 315 minutes, collects the logs, terminates and fails. With `long_run` the first job instead moves the instance's timer to
420 minutes from then and hands over to a second job, which waits up to another 315 minutes, collects and terminates. **The second job needs its own approval** (the
environment asks for each job): approve it within about 90 minutes. If nobody does, or it is rejected, the instance runs on until its timer ends it, and the results are lost.
**Before you reject the second job or cancel a run that waits for it, terminate the instance by hand:** it is still loading into the domain, and once the workflow run ends
another smoke may start on the same indices (only this workflow's `launch` looks for a live instance). While the approval is pending, no other smoke
workflow starts, the domain's tear-down included.

### 100,000,000 rows (estimates, not measurements; the measured run is [above](#the-100000000-row-run-2026-12-27))

Scaled linearly from the 10,000,000-row run of 2026-12-26, whose engine ran on a GitHub runner (load 440.9 s, normal run 433 s, projection write 295 s, read-back 1,942 s):

| Run | Estimate |
|---|---|
| Load of 100,000,000 rows | 1.2 hours |
| plus projections of 100,000 and 10,000,000 rows | about 2.2 hours in all: fits one job |
| plus a projection of all 100,000,000 rows | about 8.6 hours with the load, of which the read-back is 5.4: needs `long_run` |

- Whether the read-back is faster from inside the region is one of the things this run is for; not measured.
- **Memory:** the load script keeps the id of every row of a normal run in memory: by arithmetic 10 to 15 GB for 100,000,000 rows, 1 to 2 GB for 10,000,000. With an
  8 GB engine heap the full projection needs 32 GB, so `m7g.2xlarge`, `r7g.xlarge` or larger. Not measured.
- **Domain disk:** at the measured 69.6 bytes per row the load is about 7 GB on the primary shard, and the saved projection comes on top (its size was not measured). Check the domain's free storage.
- A projection write that takes more than two hours fails the row (`PROJECTION_MAX_WAIT_SECONDS`); the estimate for 100,000,000 rows is 50 minutes.
- AWS cost: not measured.

### One projection in slices (`slice_test`, built 2026-12-27, run on AWS at 5,000,000 rows)

Would a projection be faster if several engines each saved a part of it? With `slice_test` on, and only after a normal run that passed, the instance runs
[slice_test.py](slice_test.py) on the rows the run loaded: 1, 2, 4 and 8 worker processes copy them from one Point in Time into new indices with the mapping
and settings of the engine's `projection_dragons`. The page size, the bulk size and the bulks in flight are the engine's (the script says where each comes from).

**The rows per second are an upper bound for as many engines:** no engine takes part, so there is no row numbering across slices, digest, heartbeat, saved
position or query plan. **The speed-up of K over 1 is not a bound.** One worker asks more of the domain than one engine does, so the domain is full at a smaller
K; real engines can gain more. On a laptop, [two small engines were 1.68 times as fast as one](../../../benchmarks/MULTI_ENGINE_DISJOINT.md). So compare the highest
`rows_per_second` with what one engine wrote in the same run (`saved_rows` / `write_ms`): that is the room there is.

| Case | What it isolates |
|---|---|
| `slice/own` | OpenSearch's own PIT `slice`, one new index per worker |
| `range/own` | the same, cut by load order (`_seq_no` ranges) instead: what the slice filter costs |
| `range/shared` | load-order ranges into one index with the engine's primary shard count (1 on the measured domain), as a real projection writes: what sharing the target costs |
| `range/shared-shards` | the same one shared index created with P = 2, 4 and 8 primary shards (everything else of its settings equal), each P with every K: does sharing scale once the index has more shards? |

Each case runs with K = 1, 2, 4 and 8 (`range/shared-shards` once per P), then one K = 1 run waits for each bulk before it reads on, which times reading and writing apart. 25 runs in all (the first 13 as before); each run record has `shards`, the target's primary shards. Estimate, from the 5,000,000-row runs of 40 to 115 seconds: the 12 added runs take about 8 to 23 minutes more.

**How to read the result** (key `slice_test` in `results.json`, a table in the summary):

- compare K with the K = 1 runs. There are three with the same settings, and their spread is the noise; the first one can be slower (cold caches);
- `rows_per_second` that stops growing while `bulk_ms` grows: the domain's write side is the limit. While `read_ms_per_page` grows: the read side is;
- `write_wait_ms_per_page` near 0, or `client_cores` near the instance's vCPUs: the workers' reading and row building are the limit, not the domain's writing;
- each request opens a connection and signs again, unlike the engine's: that time is in `read_ms_per_page` and `bulk_ms`;
- only K = 1 is repeated, and the order is fixed: a small difference between two larger K says nothing. Run the workflow twice before relying on one;
- every run checks that each source row was stored once. One that fails has an `error` and no speed, and the workflow run fails;
- `write_queue_max` and `cpu_percent_max` are `null` here: the engine role may not read node statistics. Refused bulks are counted by the script. For the domain's CPU
  during the test, look at CloudWatch. **`projection_pool` then covers the slice test too**, not the projections
  alone, so don't commit the `results.json` of such a run as a benchmark file.

**Measured on AWS (2026-12-27, 5,000,000 rows, one round):** see [SLICING_5M](../../../benchmarks/SLICING_5M.md). Into one shared index, 1 to 8 workers gave 44,425 to 42,601 rows/s (no gain beyond 2); an index per worker with load-order ranges gave 46,557 to 133,626.

**Measured on a laptop, not representative of AWS** (2026-12-27; OpenSearch 2.19.7 in Docker, one node, 1.5 GB heap, a VM with 4 vCPUs shared with other
containers; the script outside the VM; rows/s of two rounds, 500,000 generated rows):

| Case | K = 1 | K = 2 | K = 4 |
|---|---|---|---|
| `slice/own` | 76,370 (cold) and 99,995 | 103,103 and 101,136 | 110,148 and 114,452 |
| `range/own` | 83,390 and 98,800 | 134,541 and 129,297 | 129,087 and 120,772 |
| `range/shared` | 101,442 and 97,488 | 92,252 and 100,587 | 90,257 and 100,536 |

- **Into one shared index, as a projection writes today: no gain** (0.92 to 1.02 times the median of the six K = 1 runs, 98,144 rows/s). With an index per worker and
  load-order ranges, 1.23 to 1.37 times. The node's CPU was at 94 to 98% in those runs with K = 4, so this laptop says nothing about a domain with CPU to spare.
- **Read and write apart (K = 1, 1 bulk in flight):** 29 to 30 ms to read a page, 149 to 158 ms to write it. The write is the slow side.
- **The PIT slice makes the read dearer:** at K = 4 a page took 204 to 207 ms, against 89 to 91 ms with ranges into indices of their own. With 2,000,000 rows it took
  322 ms against 90 ms (one round). So `slice/own` at 10,000,000 rows can be slow; not measured.
- No row was refused.

### Cypher aggregation benchmark (`agg_bench`, built 2026-12-28, not yet run on AWS)

**Two AWS runs were started, none reached a case** (2026-12-29); what failed and what was changed: [AGG_BENCHMARK_PLAN](../../../benchmarks/AGG_BENCHMARK_PLAN.md#the-first-aws-runs-2026-12-29).
With `agg_bench` on, the engine's traversal budgets are sized to the benchmark's rows too (`smoke.sh` `budget_overrides`), and `results.json` is rewritten after the load and every case.

With `agg_bench` on, and only after a normal run that passed (and after the slice test, if on), the instance runs [agg_bench.py](agg_bench.py) with `--rows` set to
`agg_rows` (empty: `scale_rows`). **Its ids start above the load's:** the load's ids run from 10,000,000 to 10,000,000 + rows - 1, and the benchmark's first id is the next multiple of
1,000,000,000 above that (`--load-rows`), never below 1,000,000,000, so every earlier run keeps its ids and a 1,400,000,000-row load (last id 1,409,999,999) leaves the benchmark
the range from 2,000,000,000: its inserts never meet a stored id. `agg_rows` keeps it from loading a second 100 GB: with more than 100,000,000 `scale_rows` the run is refused until `agg_rows` is set.
It registers its own ontology variant, loads `agg_rows` generated Horse rows with keys of 10, 1,000, 10,000 and 1,000,000 distinct values (one skewed),
times the F18 aggregate cases on the engine (1 cold and 3 warm runs, p50 and p95), and **checks every answer against an aggregation of its own over OpenSearch**: a mismatch
fails the case and the workflow run. A syntax the engine refuses is `skipped`, never a failure. The plan, the data, the case table and the run sequence:
[AGG_BENCHMARK_PLAN](../../../benchmarks/AGG_BENCHMARK_PLAN.md). Result key `agg_bench` in `results.json` (schema in the script's docstring); `null` is "not measured" (engine heap, GC and
bytes read are never read). It adds documents to the `horse` index (and `own`, `originatedin` up to 10,000,000 rows) that the run's cleanup does not remove: run it on a domain
you are about to reset, and do not commit the `results.json` of a run that also ran the slice test as a benchmark file.

### One-time setup

Do this once, as an administrator of the account, in `us-east-2`. The account id is `123456789012` and the instance profile `example-profile` below.

1. **Engine role** (`yangdb-smoke-engine`): let EC2 use it next to the deployer role. Its trust policy becomes:

   ```json
   {"Version": "2012-10-17", "Statement": [
     {"Effect": "Allow", "Principal": {"AWS": "arn:aws:iam::123456789012:role/example-deployer"}, "Action": "sts:AssumeRole"},
     {"Effect": "Allow", "Principal": {"Service": "ec2.amazonaws.com"}, "Action": "sts:AssumeRole"}]}
   ```

   Attach the AWS managed policy `AmazonSSMManagedInstanceCore` (Run Command). It also lets this role read the account's SSM parameters: keep no secrets there in this account. Keep the role: deleting and re-creating it breaks the domain's access policy.
2. **Instance profile** with that role in it.
3. **Deployer role**: add this policy. Every write is limited to instances with the `purpose` tag:

   ```json
   {"Version": "2012-10-17", "Statement": [
     {"Effect": "Allow", "Action": "ec2:RunInstances", "Resource": "arn:aws:ec2:us-east-2:123456789012:instance/*",
      "Condition": {"StringEquals": {"aws:RequestTag/purpose": "yangdb-smoke-ec2"},
                    "StringLike": {"ec2:InstanceType": ["c7g.*", "m7g.*", "r7g.*"]}}},
     {"Effect": "Allow", "Action": "ec2:RunInstances", "Resource": [
       "arn:aws:ec2:us-east-2::image/*", "arn:aws:ec2:us-east-2:123456789012:volume/*", "arn:aws:ec2:us-east-2:123456789012:network-interface/*",
       "arn:aws:ec2:us-east-2:123456789012:subnet/EXAMPLE-SUBNET", "arn:aws:ec2:us-east-2:123456789012:security-group/EXAMPLE-GROUP"]},
     {"Effect": "Allow", "Action": "ec2:CreateTags", "Resource": "arn:aws:ec2:us-east-2:123456789012:instance/*",
      "Condition": {"StringEquals": {"ec2:CreateAction": "RunInstances"}}},
     {"Effect": "Allow", "Action": "ec2:TerminateInstances", "Resource": "arn:aws:ec2:us-east-2:123456789012:instance/*",
      "Condition": {"StringEquals": {"aws:ResourceTag/purpose": "yangdb-smoke-ec2"}}},
     {"Effect": "Allow", "Action": "iam:PassRole", "Resource": "arn:aws:iam::123456789012:role/yangdb-smoke-engine",
      "Condition": {"StringEquals": {"iam:PassedToService": "ec2.amazonaws.com"}}},
     {"Effect": "Allow", "Action": "ssm:SendCommand", "Resource": "arn:aws:ssm:us-east-2::document/AWS-RunShellScript"},
     {"Effect": "Allow", "Action": "ssm:SendCommand", "Resource": "arn:aws:ec2:us-east-2:123456789012:instance/*",
      "Condition": {"StringEquals": {"ssm:resourceTag/purpose": "yangdb-smoke-ec2"}}},
     {"Effect": "Allow", "Action": "ssm:GetParameter", "Resource": "arn:aws:ssm:us-east-2::parameter/aws/service/ami-amazon-linux-latest/*"},
     {"Effect": "Allow", "Action": ["ec2:DescribeInstances", "ssm:GetCommandInvocation", "ssm:DescribeInstanceInformation"], "Resource": "*"}]}
   ```

4. **Network**: a subnet with a route to an internet gateway. The default VPC's subnets have one; check that the account still has a default VPC, and that the subnet's
   availability zone offers the instance type. The instance gets a public address for its outbound calls (GitHub, the image, packages, SSM, the domain).
5. **Security group** in that VPC with **no inbound rule** and the default outbound rule.
6. **Environment secrets** on `aws-smoke` (never variables or inputs: the logs are public): `AWS_SMOKE_EC2_PROFILE` (the instance profile's name),
   `AWS_SMOKE_EC2_SUBNET` (`subnet-...`), `AWS_SMOKE_EC2_SG` (`sg-...`).

Then do a first run with the defaults (1,000,000 rows) before a large one: it shows whether the profile, SSM and the policy work.

### The results

The artifact `aws-engine-ec2-smoke-results` holds the usual `results.json`, named `ec2`, with one more key: `engine_host`, the EC2 instance type (`null` in every other
smoke: the GitHub runner). Without it a file could not say that its numbers come from another machine than the other runs' numbers. Commit it as
`docs/benchmarks/aws/ec2-standing.json` ("The benchmark report" above); it is committed (2026-12-27). The logs artifact holds masked tails
(errors, warnings and the last 400 lines), not the whole logs. `results.json` is written at the end of the run: a run that was cut off leaves only the rows in `ec2-run.log`. What the projection smoke does not measure is not measured here either.

### The first run, 1,000,000 rows (2026-12-27)

Committed as [ec2-1m-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/ec2-1m-standing.json) (its `scale` is `ec2-1m`; the
100,000,000-row run is `ec2-standing.json`, below).
6 checks passed, 0 failed (14 informational). Every number below is in that file; a ratio is marked *derived*.

- **Setup:** the engine on one `m7g.2xlarge` instance, 8g heap, image `ghcr.io/yang-db/yang.db:0.20.0`; the standing domain was 3 data nodes of
  `r8g.2xlarge.search`, 100 GB each; OpenSearch 3.9.
- **Bulk load:** 1,000,000 rows in 34.1 s, 29,366 rows/s, 0 failed rows, 4 requests of 250,000 rows.
- **Projection of 100,000 rows:** normal run 6,397 ms, write 4,631 ms, read-back 5,197 ms over 100 pages; the first page read back took p50 27 ms
  against p50 261 ms for a rerun; aggregate p50 64 ms.
- **Projection of 1,000,000 rows:** normal run 37,442 ms, write 30,091 ms, read-back 57,569 ms over 1,000 pages; first page p50 22 ms against 134 ms for a
  rerun; aggregate p50 48 ms.
- **Domain pool readings during the projections:** CPU at most 3% before and 1% after; heap at most 12% before and 30% after; 0 search-rejected and 0
  write-rejected during.
- **Against the runner's 1,000,000-row run** ([large-1m-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/large-1m-standing.json):
  28,563 rows/s, normal run 34,779 ms, write 30,157 ms, read-back 96,125 ms): 29,366 against 28,563 rows/s, and a read-back of 57,569 ms against 96,125 ms
  (*derived* comparison). The domain also changed (3 x `r8g.2xlarge.search` here, 3 x `r8g.large.search` there), as did the engine host, so the cause of the
  difference is not established.
- **What the run proved:** the IAM setup, the SSM commands, the instance-profile credentials, and the results coming back through SSM all worked. The workflow
  reported that the instance was terminated, but the termination is not shown in the log.
- **Not measured by this workflow:** latency, concurrency, storage bytes per row, shards per node, the restart and the rejections probe (`null` in the file);
  the AWS cost. One run.

### The 100,000,000-row run (2026-12-27)

Committed as [ec2-standing.json](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/aws/ec2-standing.json) and shown on the
[benchmark page](https://yang-db.github.io/yang-db/benchmarks/aws.html). 6 checks passed, 0 failed (14 informational). **The projection is partial:** projections of
100,000 and 10,000,000 rows only, not of all 100,000,000. Every number below is in that file.

- **Setup:** the engine on one `m7g.2xlarge` instance, 8g heap, image `ghcr.io/yang-db/yang.db:0.20.0`; the standing domain of 3 x `r8g.2xlarge.search`; OpenSearch 3.9.
- **Bulk load:** 100,000,000 rows in 3,250.6 s, 30,764 rows/s, 0 failed rows, 400 requests of 250,000 rows.
- **Projection of 100,000 rows:** normal run 7,030 ms, write 5,587 ms, read-back 4,159 ms over 100 pages; first page read back p50 19 ms against p50 379 ms for a rerun; aggregate p50 48 ms.
- **Projection of 10,000,000 rows:** normal run 543,576 ms, write 455,238 ms, read-back 942,693 ms over 10,000 pages; first page p50 16 ms against 333 ms for a rerun; aggregate p50 115 ms.
- **Domain pool readings:** CPU at most 1% before and 2% after; heap at most 32% before and 57% after; 0 search-rejected and 0 write-rejected during.
- **Not measured by this workflow:** a projection of all 100,000,000 rows, storage bytes per row, latency, concurrency, the restart, shards per node; the AWS cost. One run.

## Run with a published image (`engine_image` input, built 2026-12-18, not yet run on AWS)

By default the workflow builds the engine from the checked-out ref (Maven build and `docker build`, several minutes). Set
**`engine_image`** to skip that and run a ready-made release instead.

- **Input:** exactly `ghcr.io/yang-db/yang.db:<version>`, a release such as `0.18.0` (digits `X.Y.Z`, no leading `v`).
  Empty (the default) builds as always. `latest`, a `v` prefix, a short version, a snapshot, a digest, another registry or another repository is
  refused by `smoke.sh preflight` before any AWS call.
- **What changes:** no JDK setup, no Maven build, no `docker build`; the job pulls the image and prints its tag in the job summary; the engine
  runs from it (`ENGINE_IMAGE`). `results.json` gets `"engine_image": "<tag>"` (`null` when the workflow built the engine).
- **The limit:** the smoke scripts, tests and `fgac-role.json` still come from the checked-out ref (`main`), but the engine is the published
  version. **Engine changes made after that release are not tested.** Use it to check a release, or the AWS side (domain, roles, sizes),
  without waiting for a build; use the default to test a change to the engine.
- **The fuse-mcp process row is not run:** it needs the `fuse-mcp` jar the build produces. With `engine_image` set the checks add the info row
  `mcp process: not run: needs the build` (the engine's routes that `fuse-mcp` calls are still checked).

## Run against a standing domain (`use_existing_domain` input, built 2026-12-18, not yet run on AWS)

The usual run creates a domain and deletes it, which costs the create and delete waits. With **`use_existing_domain`**
(Run workflow, a checkbox, default off) the run uses a domain you made by hand and left running: no create, no delete.
This is for quick checks of the engine; the create-and-delete run stays the release check, because only it tests the
domain settings the scripts create.

What changes in the run:

- `smoke.sh create` is skipped; `smoke.sh attach` reads the endpoint with `describe-domain` and fails with a clear
  message unless the domain is Active and not Processing. The domain's name is **`yangdb-smoke-` followed by the
  environment secret `AWS_SMOKE_EXISTING_DOMAIN`**: the secret holds **only the suffix** (3 to 15 lowercase letters, digits,
  hyphens; not an endpoint, not the full name, not digits-digits like `2-19`, which is the per-run domain's name). It is a
  secret, so it is masked in the public log, and so is the full name.
- **The domain is never deleted.** The delete step, and the fresh-credentials step before it, run only when
  `SMOKE_DOMAIN_CREATED=1`, which only `smoke.sh create` sets, never `attach`. `teardown.sh` also does nothing with
  `use_existing_domain`, and nothing in a workflow run unless `SMOKE_DOMAIN_CREATED=1`. A test pins this.
- **The shape is declared, then checked.** `data_nodes`, `zone_aware` and `dedicated_masters` describe the standing domain
  (defaults: one node, neither on). `smoke.sh attach` reads the real `InstanceCount`, `ZoneAwarenessEnabled` and
  `DedicatedMasterEnabled` with `describe-domain` and stops with a message if any differs from the inputs; the domain is never
  resized. A multi-node standing domain (for example 3 data nodes for a 10 million row load) is run with `data_nodes` 3 and
  the matching `zone_aware` and `dedicated_masters` ticks; the multi-node rows then run and `results.json` `cluster` records the
  verified shape next to `instance_type` and `volume_gb` (the domain's own).
- A refused combination stops the run before any AWS call (`smoke.sh preflight`): a bad `SMOKE_ENGINE_HEAP`, `zone_aware`
  with one node or a node count that is not a multiple of the zones, and a secret that is empty, holds the full name (it starts with `yangdb-smoke-`), or is not a valid suffix. The standing domain shares the
  `yangdb-smoke-` prefix with the per-run domains, so it is **tagged `yangdb-standing=true`** when spin-up creates it, and every place that
  sweeps `yangdb-smoke-*` skips a tagged domain (see "Spin up and tear down the standing domain" below).
- Cleanup, as the master user, at the start and at the end: only the indices the smoke and its engine create are deleted,
  one `DELETE` per index, matched by an exact allow-list or a smoke prefix: `dragon`, `person`, `horse`, `kingdom`,
  `guild`, `know`, `memberof`, `originatedin`, `own`, `registeredin`, `subjectof`, `projection_dragons`, `projection_dragonsaggbench`, `fuse_system`,
  `smoke_knn`, `smoke_scratch_replicas`, and the prefixes `idx_fire_`, `idx_freeze_`, `smoke_probe_`, `projection_slicetest_`
  (`OWNED_EXACT` and `OWNED_PREFIXES` in [smoke_checks.py](smoke_checks.py)). Every other index, and every index whose name
  starts with a dot (the service's and the security plugin's), is left alone. **Do not keep your own data under these names
  on this domain.** A cleanup that fails is a warning in `results.json` (`cleanup`) and in the job summary, not a hidden pass
  and not a failed run.
- **`scale` medium or large means the workload size only.** Nothing is created or resized: the run uses the rows
  (`scale_rows` / `SMOKE_BULK_ROWS`, default 250,000 or 1,000,000), the projection size (100,000), the
  chunked bulk load (`--bulk-request-rows`, 250,000 rows a request) and `--rerun-after-bulk`, exactly as on a created
  domain. The instance type and volume are **not** the scale's table values: `attach` reads them with `describe-domain`
  and `scale-meta` refuses to run without them. `scale` off keeps one request of 100,000 rows.
- **`attach` checks the engine version.** It reads the domain's `EngineVersion` (`OpenSearch_<x.y>`) and stops with a
  clear message, before any further AWS call, unless it equals the workflow's version input (`OPENSEARCH_VERSION`,
  default 2.19). The input only labels the results; without the check a wrong input would mislabel them.
- **Engine heap.** The engine container's heap is 1 GB (`heapSize=1g` in
  [start-fuse-service.sh](https://github.com/YANG-DB/yang-db/blob/main/distribution/resources/scripts/standard/start-fuse-service.sh)),
  and the engine holds a whole bulk request in memory while it loads it. 250,000 rows a request is half of what loaded on
  medium (500,000 loaded; 750,000 failed on large, see
  [BULK_LOAD_INVESTIGATION.md](https://github.com/YANG-DB/yang-db/blob/main/docs/benchmarks/BULK_LOAD_INVESTIGATION.md)); it is
  **not a measured optimum**. The optional environment variable `SMOKE_ENGINE_HEAP` (e.g. `2g`; `smoke.sh` passes it as
  `--heapSize`) raises the heap of the engine container. It is the workflow input **`engine_heap`** (a string such as `2g` or
  `1536m`; empty by default = the image's 1g, because the runner has limited RAM). A bad value stops the run in
  `smoke.sh preflight`, before any AWS call. The value is not a measured optimum, and a heap above what the runner can
  give is your call. `results.json` gets `"engine_heap": "<value>"` (`null` when not set).
- **The stale template.** After `attach`, before the engine loads anything, the run calls `smoke.sh domain-template` (the same step as the spin-up's):
  it deletes the composable index template `yangdb-standing-no-replicas` as master user, and a 404 (already absent) is success. A domain built
  before the fix has the template, and with it the engine's legacy-template mappings are hidden (horse got 5 shards, the engine's reads came back empty).
  `results.json` records `"standing_template": "present_deleted"` or `"absent"` (`null` on a created domain), no name or endpoint. The checks add a row
  that the bulk-loaded `horse` index has 1 primary shard, failing at the 5 the hidden template gave.
- `results.json` gets `"standing_domain": true` (`false` on a created domain) and `bulk_rows`. `instance_type` and `volume_gb` are read from
  the domain itself. A run committed as a benchmark is named `<scale>-standing.json` (the benchmark page labels it "standing domain"; `standing_domain` must be true in it). No name or endpoint is ever written (the writer removes strings that look like one).

### Setup, once, in the console

1. **Create the domain**: use the spin-up workflow below, or by hand (Amazon OpenSearch Service > Create domain, region `us-east-2`) named
   `yangdb-smoke-<suffix>` with the tag `yangdb-standing` = `true`. Suggested shape: one small data node (more nodes work when the inputs declare them; a `t3.small.search` or `r8g.medium.search` was used), gp3,
   the version you test (3.9 was used; the workflow's `opensearch_version` input must equal it), public access, HTTPS required, node-to-node encryption and encryption at rest on.
   Fine-grained access control **on**, **master user = IAM ARN of the deployer role** (the same role as
   `AWS_SMOKE_ROLE_ARN`; no internal user, no password). A standing domain bills every hour; look the price up for your
   region, this page does not state one.
2. **Access policy** (domain > Security configuration > Edit): allow only the deployer role and the engine role, as the
   created domain does:

   ```json
   {"Version": "2012-10-17", "Statement": [{"Effect": "Allow",
     "Principal": {"AWS": ["arn:aws:iam::123456789012:role/<deployer-role>", "arn:aws:iam::123456789012:role/yangdb-smoke-engine"]},
     "Action": "es:ESHttp*", "Resource": "arn:aws:es:us-east-2:123456789012:domain/<standing-domain-name>/*"}]}
   ```

   With the CLI (`aws opensearch update-domain-config --access-policies`) the policy must be **one line**: the option
   rejects line breaks (a `ValidationException` about the `accessPolicies` pattern). In zsh a variable followed by a
   colon needs braces: write `${ACCT}:role/...`, not `$ACCT:role/...` (zsh reads `:r` as a modifier and drops text).

3. **Deployer role** (IAM): the standing domain's name starts with `yangdb-smoke-`, so the statement that already covers `yangdb-smoke-*`
   (check it: `es:DescribeDomain`, `es:ESHttp*` on the domain ARN with `/*`) covers it; no extra IAM beyond the list under "IAM for the spin-up and
   tear-down". Note what that means: the role **can** delete this domain, because it can delete every `yangdb-smoke-*` one. What stops a
   smoke run deleting it is the code (a run deletes only the exact name it created, only with `SMOKE_DOMAIN_CREATED=1`, and `teardown.sh` skips a
   tagged domain), not IAM.
4. **Fine-grained access control**: nothing to map by hand. The run's `smoke.sh fgac` step, as master user, creates the
   role `yangdb_engine` (least privilege, from [fgac-role.json](../fgac-role.json)) and maps the engine role to it, the
   same as on a created domain; it is repeatable.
5. **Secret**: Settings > Environments > `aws-smoke` > the secret **`AWS_SMOKE_EXISTING_DOMAIN`** holds the **suffix only**: the domain is
   `yangdb-smoke-<value>`. **If it still holds the full name from before, change it to the part after `yangdb-smoke-`**; preflight refuses a
   value that starts with `yangdb-smoke-`.
6. **Check it before the first run**: the domain's status in the console is Active and Processing is "No". Then Run
   workflow with `use_existing_domain` ticked and the other inputs at their defaults. Read the job summary: the first
   steps show `Attached to the standing domain`, the cleanup rows read `deleted N, left alone M`, and the last step
   (Delete the domain) is skipped.

## Spin up and tear down the standing domain (workflows `aws-domain-up.yml` and `aws-domain-down.yml`, built 2026-12-21, not yet run on AWS)

Two workflows make and remove the standing domain, so nobody creates it by hand. Both are `workflow_dispatch` only, use the `aws-smoke`
environment (reviewer approval, `main` only) and the same OIDC role. Spin-up shares the concurrency group `aws-smoke` with the smoke, so they never
overlap; the tear-down has its own group `aws-domain-down` (see below). The shared logic is `smoke.sh domain-up`, `domain-template` and `domain-down` (they reuse the create parameters, the access
policy, the wait loop and the masking of `smoke.sh create`).

- **The name** is `yangdb-smoke-<AWS_SMOKE_EXISTING_DOMAIN>` (the secret is the suffix). Neither the suffix, the full name, the account, a role,
  nor the endpoint is ever printed or written to the job summary (`::add-mask::` for each, `<redacted>` in the echoed commands); nothing is uploaded as an
  artifact. The job summary has the shape, the duration and the status.
- **Spin up** ("AWS standing domain: spin up"): refuses, before creating anything, if a domain of that name exists. Inputs and defaults: OpenSearch
  `3.9`, `data_nodes` 3 of `instance_type` `r8g.large.search` (a choice: `r8g.medium.search`, `r8g.large.search`, `r8g.xlarge.search`, `r8g.2xlarge.search`; `smoke.sh domain-up` refuses any other), `volume_gb` 100 (gp3, per node), `dedicated_masters` off (none), `zone_aware` off.
  Fixed: public access, HTTPS enforced (TLS 1.2+), node-to-node and at-rest encryption with the AWS-owned key, fine-grained access control with the
  deployer role as IAM master user (no internal user database), an access policy for only the deployer and the engine role. No S3 Tables, no
  Identity Center, no OpenSearch UI. The domain is **tagged `yangdb-standing=true`**. It waits until Active (at most 45 minutes), assumes the
  role again, and as master user deletes the index template `yangdb-standing-no-replicas` if the domain has it (an earlier version of the spin-up
  put it; it matched the engine's indices and, because OpenSearch ignores legacy `_template`s once a composable `_index_template` matches, hid the
  mappings and settings the engine relies on: the engine's reads came back empty). No template is put: replicas 0 come from the quickstart config the engine image is
  built on (`opensearch.index.replicas = 0`), and the smoke's own indices set theirs. The credentials: the first hour covers the create and the wait (the
  same 45-minute limit as the smoke); a new assume-role gives the template call its own.
- **`then_smoke`** (default off): when the domain is Active, the last step runs `gh workflow run aws-smoke.yml` with the workflow token
  (`actions: write`), `use_existing_domain=true`, the shape this run created (`data_nodes`, `dedicated_masters`, `zone_aware`, so the smoke's shape check
  passes), `scale` (default `large`), `scale_rows` (2000000), `engine_heap` (2g), `engine_tasks` 1, `credential_renewal` false and
  `minimize_permissions` false. **That smoke run needs its own reviewer approval**; the job summary says so. It waits for the spin-up job to end
  (same concurrency group).
- **Tear down** ("AWS standing domain: tear down", run by the owner): the input `confirm` must be exactly `delete`, checked in the first step before
  any AWS call (and again in `smoke.sh domain-down`). It deletes **only the exact name** `yangdb-smoke-<secret>` (never a sweep), waits until it is
  gone (at most 30 minutes) and fails if it is still there. A domain that does not exist is reported, not an error.
- **Approve now, delete later.** The optional tear-down input `delay_minutes` (a whole number 0 to 270, default 0; anything else stops the job in the
  first step, before any AWS call) makes the run wait before it touches AWS, so you can approve the reviewer click at dispatch and have the domain
  deleted hands-free later. While it waits it holds **no `aws-smoke` lock** (its own group `aws-domain-down` only keeps two tear-downs apart), so a
  smoke can run meanwhile. After the delay it checks every 60 seconds that no run of `aws-smoke.yml`, `aws-projection-smoke.yml`,
  `aws-engine-ec2-smoke.yml` or `aws-domain-up.yml` is in progress, queued, waiting or pending (it needs `actions: read`), and if one is still active after
  40 minutes it stops **without deleting anything** (no AWS call made; run the tear-down again). Only then does it assume the role (fresh OIDC
  credentials) and delete. `confirm` is still checked first. A cancelled run deletes nothing. The job timeout is 360 minutes, the hosted-job
  maximum: 270 delay + 40 wait + 45 deletion, with margin.
- **The tag and the sweeps.** The prefix is shared with the per-run domains, so: `teardown.sh` without arguments skips a tagged domain, and so does
  a named one (it says to use the tear-down workflow); the smoke workflow's delete step passes the exact name `smoke.sh create` wrote (`SMOKE_DOMAIN`),
  not a sweep; `smoke.sh create`'s "one smoke domain at a time" check ignores a tagged domain. **If the tags cannot be read, they fail safe**: `create`
  refuses, the sweep skips the domain and exits 1, and only a domain whose exact name you gave `teardown.sh` is deleted. The smoke workflow still never
  deletes a standing domain (`SMOKE_DOMAIN_CREATED=1` is set only by `create`; tests pin it).

### IAM for the spin-up and tear-down

The standing domain is named `yangdb-smoke-*`, so a deployer-role statement scoped to that pattern covers it. **Check** that the role has each of
these (placeholders: account `123456789012`; nothing here says which are already present):

```json
{"Version": "2012-10-17", "Statement": [{"Effect": "Allow",
  "Action": ["es:CreateDomain", "es:UpdateDomainConfig", "es:DeleteDomain", "es:DescribeDomain", "es:AddTags", "es:ListTags", "es:ESHttp*"],
  "Resource": ["arn:aws:es:us-east-2:123456789012:domain/yangdb-smoke-*", "arn:aws:es:us-east-2:123456789012:domain/yangdb-smoke-*/*"]},
 {"Effect": "Allow", "Action": ["es:ListDomainNames"], "Resource": "*"}]}
```

- `es:ListTags` is **new**: the tag is read with `aws opensearch list-tags`, by `teardown.sh`, by `smoke.sh create`'s second-domain check and
  by nothing else. Without it, `create` refuses and the sweep skips (fail safe); check it before the next create-and-delete run.
- `es:ListDomainNames` (resource `*`) and `es:CreateDomain` / `es:AddTags` / `es:ESHttp*` are what the smoke already uses: check.
- `es:UpdateDomainConfig` is not called by these workflows; it is listed because the console and later changes need it: check whether you want it.
- `iam:PassRole` is **not** needed to create a domain with an IAM master user and no service role: check (not verified against AWS).
- The master-user call (the removal of the stale index template) is signed by the deployer role as the domain's FGAC master user (`es:ESHttp*` above).


## What it costs

Nothing was measured. With `data_nodes` 2 or 3 and `dedicated_masters` the bill is that of every node (see the multi-node section). With `scale=medium` or `large` the domain is an `m6g.large.search` node with 50 or 100 GB of gp3 instead of the
`t3.small.search` node with 10 GB, so it costs more per hour and may run longer: **AWS cost not measured**. The cost is the domain's hours (one `t3.small.search` node and 10 GB of gp3 storage while it
exists, from creation until the delete finishes, in practice an hour or two per run) plus GitHub-hosted runner minutes.
List prices change by region and over time and are **not verified here**: check the
[AWS pricing calculator](https://calculator.aws/) for Amazon OpenSearch Service in us-east-2 before the first run. A
domain left behind keeps costing: the delete step runs even when the test fails, and `teardown.sh` is the manual
fallback; check the console after each run.

## Production questions (added 2026-12-10)

After the first clean run the test also measures what a production owner asks. Every figure is measured in the run and
no threshold is assumed, so most rows are `info` (a row is `FAIL` only when the engine answers wrongly or fails):

| Question | Where | What is reported |
|---|---|---|
| How fast? | `check_latency` | p50, p95 and max of 20 runs each: a count, a one-hop query, a first page |
| Does it hold under concurrent use? | `check_concurrency` | 10 workers, 50 one-hop queries (each must equal the single-run answer), queries per second, 10 query creations at once |
| What survives a restart? | `--restart-cmd` | time to healthy; `fuse_system` documents; a count and a new query afterwards; the next page and a new page of a cursor made just before the restart (ttl one hour) are refused with 409 (it uses scroll paging; only a cursor on a Point in Time continues, F35.3b, which the smoke test does not try); each row shows the engine's answer and what `fuse_system` holds; the run page shows the engine log after the restart (`log_tail.py`, identifying words removed) |
| What did the engine give its indices? | `check_index_settings` | shards, replicas, codec of two indices, read back as the engine role |
| What does the service accept? | `--phase probe`, as the master user | `index.codec` zstd, zstd_no_dict, best_compression, default; 2 shards; force-merge; on throw-away indices, deleted at the end |
| Does the engine renew its credentials? | `--phase refresh` (workflow input `credential_renewal`, default on, about 18 minutes) | a second engine reads credentials through `credential_process`; the first set expires after 15 minutes, a new one is written at minute 5, and a query every minute must keep answering past minute 15 |

| Does a large load hold? | `--bulk-rows` (100,000 in the workflow, 20,000 in the CI rehearsal) | N generated Horse rows (the tutorial's layout) in one request, which the engine sends in chunks: seconds, rows per second, failures, the stored count; the domain's write and search thread-pool `rejected` counters (probe phase) and the engine log's 429 lines show the pressure |
| What does saving a result cost, and what does it give back? | `--projection-sizes` (1,000, 10,000 and 100,000 rows in the workflow; 1,000 and 10,000 in the rehearsal), on the generated Horse rows | per size: rows saved against rows of the normal run (a `FAIL` if they differ), the read-back in pages of 1,000, first page re-run against read, an aggregate over the saved rows against re-running, the normal run, the projection run (the write) and the full read-back in ms, and how many reuses repay the write (derived from those three; "not faster" when reading is no quicker than re-running). The probe adds the size of `projection_dragons` on disk. The projection index uses the default codec here (the zstd store-size comparison stays in CI) |
| What is the smallest role? | `--phase minimize` (workflow input `minimize_permissions`, default off, about 5 minutes) | as the master user, each permission of the engine role is taken away in turn and a small suite runs as the engine role (a query, a saved query with a cursor, a saved projection, the delete of saved results); the role is put back at the end, even after an error. Lists the permissions whose removal broke the suite. A permission whose removal broke nothing is **not** shown to be unneeded: the suite does not load data, create indices or force-merge, so those stay in `fgac-role.json` |

Not covered, because the runner is not an ECS task: renewal through the ECS task role (the SDK's container provider; the
`credential_process` path exercises the same refresh code, not the same provider), the sidecar, multi-node domains.

OpenSearch 3.x: the latest version the service offers is 3.9 (the owner's information, 2026-12-10), so start the workflow with
`opensearch_version` = `3.9`. The engine is built against 3.10.1, so a 3.9 run also checks a client one minor version ahead of
the server. If the service does not offer a version, `create-domain` is refused at once (no domain, no cost) and the message names the versions it does offer.

## The 0.17.0 features (`--feature-checks`, built 2026-12-14, not yet run on AWS)

The checks step and the CI rehearsal pass `--feature-checks`, which adds rows for the 0.17.0 features after the main checks
(an error in one is a `FAIL` row and the next still runs):

| Feature | What is checked |
|---|---|
| knn (F16) | 200 generated documents with a 16-dimension `knn_vector` go into the index `smoke_knn` (cosine, lucene, 2 shards, `index.knn`); `knn(p.embedding, $v, 5) ... ORDER BY search.score(p) DESC LIMIT 5` must return the 5 nearest, nearest first, for three known vectors. The expected order is computed in the script by brute-force cosine over the same vectors. Never deletes the index (a delete of a missing index is a 403 for the engine role), so a rerun overwrites the documents |
| budgets (F26) | `maxNodes=3` with `onBreach: fail` is refused with HTTP **422** and text naming `maxNodes=3 at hop`, both required, on `POST /query` and on the cursor page route (`POST /query/{id}/cursor/{id}/page`, after creating the query and a cursor with the budget); with `truncate` the answer has fewer relationships and `truncated.budget = maxNodes`. Before the KNOWN_ISSUES Q53 fix the status was only printed, and `POST /query` answered 500 |
| subgraph (F27) | the `subgraph` cursor on Person-Own-Dragon: result type, distinct edges equal to the CSV edges whose two vertices exist, distinct nodes equal to the paths' entities, no node or edge twice, hops 0 and 1 |
| MCP routes (F28) | the engine calls of `fuse-mcp` (`YangDbTools.java`) answer: catalog list and get with `aiContext` on Dragon and Fire, cypher run, explain (`POST /query/cypher`, `plan/print`, delete), projection list, read-back and aggregate. The process is run by the next section |

The engine role needs `smoke_knn` in its index patterns (`smoke.sh` and `smoke_checks.py` both list it). Not covered: faiss or nmslib engines, hybrid text and vector search (checked in the Docker e2e, Q52). Every new check has a unit
test that makes it fail when its feature is broken (`FeatureChecks` in `.github/scripts/test_aws_smoke.py`).

## The fuse-mcp process (`--mcp-cmd`, built 2026-12-17, not yet run on AWS)

`smoke_checks.py --mcp-cmd "java -jar <fuse-mcp jar>"` (with `--feature-checks`) **starts the `fuse-mcp` process** (stdio) on the runner,
next to the engine, and drives it with JSON-RPC (MCP protocol 2024-11-05): `initialize`, `notifications/initialized`, `tools/list`, then
`tools/call` for `list_ontologies` (must list Dragons) and `run_cypher` (`MATCH (d:Dragon) RETURN *`, page of 5, read-only; must return
entity rows). Rows (`check_mcp_process`; a failed row names its check in `results.json`' `failed_names`, like every other):

| Row | Verdict |
|---|---|
| `initialize` answers over stdio | pass if the server names itself |
| `tools/list` holds the required tools | the base set on main: `list_ontologies`, `get_ontology`, `run_cypher`, `explain_cypher`, `list_projections`, `read_projection`, `aggregate_projection`; a `FAIL` names the missing ones |
| other tools found (not required) | `info`: any tool beyond the base set (`search_by_text` and the resources of open PRs #431-#434 appear here once merged, never as a failure) |
| `list_ontologies` lists Dragons, `run_cypher` returns rows | pass / `FAIL` (a tool error or no `eType` row is a `FAIL`) |
| `drive over stdio` | one `FAIL` row, only when the process exits early (exit code and the last stderr words, identifying words removed), writes to stdout something that is not a JSON-RPC 2.0 message, or does not answer within 90 s (the process is then killed) |

**How the process gets Java and the jar.** Both runners already have them: the workflow's and the CI Docker e2e job's
`actions/setup-java` (Temurin 21) and the build step (`mvn install -P core,dragons-assembly`; `fuse-mcp` is in the `core` profile and its
`maven-assembly-plugin` writes `fuse-mcp/target/fuse-mcp-<version>-jar-with-dependencies.jar` at `package`). Both pass
`--mcp-cmd "java -jar $MCP_JAR"`, with `MCP_JAR` the jar found by glob (the step fails if there is none). Nothing new is built or installed.

**CI runs the same check, for real.** The Docker e2e job's rehearsal (no AWS) passes the same `--mcp-cmd` against the compose engine on
localhost:8888, so the process, the stdio protocol and the tools are exercised on every pull request. What only the AWS run adds is that
the engine behind it is signing to the domain.

**How `fuse-mcp` authenticates to the engine (read from `YangDbMcpServer` and `HttpYangDbApi`).** It reads `YANGDB_URL` (default
`http://localhost:8888`) and, when the engine has authentication on, `YANGDB_API_KEY` or `YANGDB_USER` + `YANGDB_PASSWORD`, and sends one
`Authorization` header (Bearer or Basic) on every request, over `java.net.http`. It never calls OpenSearch and has no AWS code. In the smoke
layout the engine runs with `opensearch.auth.type = sigv4` and signs its own calls to the domain, and its own authentication is off, as in the
other checks; so the process talks to `http://localhost:8888` in plain HTTP with no header, exactly as it does locally. The check starts it
with a minimal environment (`PATH`, `HOME`, `JAVA_HOME`, `LANG`, `TMPDIR` and `YANGDB_URL`): **no AWS credential and no API key reaches it**.
If a run ever turns the engine's authentication on, the check would need a `YANGDB_API_KEY` passed on purpose; it does not today.

**Not in the first AWS run: `search_by_text`** (Bedrock embeddings, PR #431-#434 family). It needs the owner's separate go-ahead (a model
call costs money and needs permission on the engine role), so there is no hook in the code: when it is wanted, it is one more
`tools/call` in `check_mcp_process` behind its own flag, off by default. Until then the tool, if present, is only listed as `info`.

Tests (`McpProcessCheck` in `.github/scripts/test_aws_smoke.py`) drive a fake stdio MCP server: the happy path, an early exit (with an
identifier in its stderr that must not reach the row), non-JSON stdout, a timeout, a missing required tool, an extra tool (info), no rows,
a tool error, a command that cannot start, the process environment, and that both workflows pass `--mcp-cmd`.

## Rehearsal (free)

`smoke_checks.py --local-opensearch http://localhost:9200 [--reset]` runs the same loads, counts, hops and `fuse_system` calls
against a plain OpenSearch (with `--feature-checks` the CI job also runs the 0.17.0 rows; the Docker image's k-NN plugin is the same one the e2e `knn_check` uses), without signing, a role or botocore. The Docker e2e job in CI does this on every pull request,
so a flaw in a check shows there and not in a paid run. It checks the checks, not SigV4 or the role.

## One-time IAM setup (already done by the owner; nothing secret belongs here)

The AWS account ID is not recorded in this repository. Region `us-east-2`.

- **OIDC provider** `token.actions.githubusercontent.com` in IAM, audience `sts.amazonaws.com`.
- **The deployer role** (any name), trusted through that provider with web identity federation, limited to repository
  `YANG-DB/yang-db` and environment `aws-smoke` (condition on `sub` =
  `repo:YANG-DB/yang-db:environment:aws-smoke`). Permissions: `es:CreateDomain`, `es:DeleteDomain`, `es:Describe*`,
  `es:ESHttp*` on `arn:aws:es:us-east-2:<account-id>:domain/yangdb-smoke-*`, and `sts:AssumeRole` on
  `arn:aws:iam::<account-id>:role/yangdb-smoke-engine`. The scripts also call `es:ListDomainNames` (it cannot be limited
  to a resource, so `*`), `es:AddTags` on the same domains (the `purpose` tag), and `sts:GetCallerIdentity` (always
  allowed). If the first run says `AccessDenied` on one of these, add it here.
- **`yangdb-smoke-engine`**, with no permissions policy of its own (access to the domain comes from the domain's access
  policy and the FGAC role), and a trust policy that lets the deployer role (name your choice) assume it.

Two assumptions about AWS that the first run must confirm: that a request signed by an assumed-role session of these
roles is matched by the domain's access policy and by FGAC under the role's ARN (the documented behaviour for IAM
backend roles), and that `t3.small.search` accepts gp3 volumes and fine-grained access control for the chosen version.

## What a pass and a fail mean

- **Pass** (the summary says `SMOKE PASS`: every row `pass` and no 403): the engine's SigV4 signed every request it
  made in this run (loading, searches, `fuse_system` writes, deletes) and the domain accepted them, and the role in
  `fgac-role.json` plus the load block was enough for them, on that OpenSearch version. It says nothing about the ECS
  stack, a VPC domain, OpenSearch Serverless, or other versions.
- **Fail**: read the first red row.
  - An engine step fails with `403`, `security_exception` or `no permissions for [...]` (the job summary lists the
    call and the log line): the role lacks that action. Add it as below.
  - `401`, `Invalid signature`, or `The request signature we calculated does not match`: the engine's SigV4 is wrong.
    That is a bug in F1b: do not fold anything into the role; report it with the log line.
  - A count differs: the engine answered differently from the domain. That is an engine or loader problem, not AWS.
  - The domain did not become active in 45 minutes, or `CreateDomain` was refused (instance, volume or version not
    offered): the setup, not the engine.
  Whatever the outcome, the last step deletes the domain: check that it says `Verified: no yangdb-smoke-* domain is
  left`.

## Folding the result back into fgac-role.json

For each 403 the run lists (the call, and the action in the error text, e.g. `indices:admin/create`):

1. Add the action to the matching block of [fgac-role.json](../fgac-role.json): on the engine's own indices
   (`.idgenerator`, `fuse_system*`, `projection*`) that block already has `indices_all`; for the user's indices, to the
   read block, or, for loading, to the load block that `smoke.sh` appends (`LOAD_ACTIONS`). If the engine needs an
   action on user indices for loading, move the load actions out of the script and into
   [aws.md](../../aws.md) step 1's list.
2. Update [aws.md](../../aws.md) step 1 and the "Not tested" bullet of "Credentials towards OpenSearch" with the date,
   OpenSearch version and result.
3. Run again; the run is done when it passes with no 403.

`indices:admin/create` is already in the load block: it was found by reading the loader, not by a run.

## Files

| File | What |
|---|---|
| [smoke.sh](smoke.sh) | `create`, `fgac`, `assume`, `engine`, `scale-args`, `scale-meta` (the scale table), `task-args`, `task-names`, `restart-cmd` (the engine tasks) |
| `smoke.sh projection-args` | the dedicated projection smoke's arguments (workflow `aws-projection-smoke.yml`), validated first |
| [ec2.sh](ec2.sh) | the engine-on-EC2 smoke: `preflight`, `launch`, `start`, `wait`, `collect`, `terminate`, and `on-instance` (what the instance runs) |
| [deployer.sh](deployer.sh) | sourced by `smoke.sh` and `ec2.sh`: signs in as the deployer role again (`renew_deployer`) |
| [balancer.sh](balancer.sh) | nginx `least_conn` in front of several engine containers (`conf`, `up`, `down`); no AWS |
| [smoke_checks.py](smoke_checks.py) | the engine and `_count` checks, the result table, `results.json` |
| [slice_test.py](slice_test.py) | one projection copied in 1, 2, 4 and 8 slices, without the engine (`slice_test` input) |
| [sigv4_call.py](sigv4_call.py) | one SigV4-signed call to the domain (needs `botocore==1.44.22`) |
| [teardown.sh](teardown.sh) | delete and verify (skips a domain tagged `yangdb-standing=true`) |
| [standing.sh](standing.sh) | sourced by `smoke.sh` and `teardown.sh`: reads the `yangdb-standing` tag (`domain_kind`) |
| `smoke.sh domain-up`, `domain-template`, `domain-down` | the standing domain's spin-up and tear-down (the two `aws-domain-*.yml` workflows) |

Tests that need no AWS (`.github/scripts/test_aws_smoke.py`, run by CI): the workflow has only the manual trigger, the
approved environment and a delete step that always runs; the scripts pass `bash -n` and `shellcheck`; the
second-domain refusal and the teardown run against a fake `aws`; the signed request carries the right service, region
and session token against a local stub.
