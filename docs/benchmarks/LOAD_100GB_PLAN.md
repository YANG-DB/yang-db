# Loading 100 GB faster than one stream: plan

Status: **both runs of this plan ran on 2026-12-29: the 40,000,000-row sweep and the 100 GB load. Results: [below](#results-2026-12-29).** The plan text after that section is as written on 2026-12-28, before the runs. Each figure is marked **measured** (a run's
results file), **derived** (arithmetic on measured figures), **read in the code**, or **estimate**. A run starts only on the owner's word.

**Short answer:** the loader has one request, and so one bulk of 10,000 rows, in flight at a time. That wait, not the domain's size, is the
likely limit. Load with 8 parallel streams through one engine into an index with 6 primary shards. Planning time for 100 GB:
about 3 hours instead of 12.5 (estimate). First prove it with a 40,000,000-row sweep. Two harness limits must be fixed before any run above
1,073,741,823 rows ([below](#what-breaks-above-1-billion-rows)).

Test ids, result keys and the status on each cloud: [cloud benchmark spec](CLOUD_BENCHMARK_SPEC.md).

## Results (2026-12-29)

Setup of both runs: OpenSearch 3.9, 3 data nodes of `r8g.2xlarge.search` with 250 GB volumes, no dedicated masters, engine image 0.20.0 with 8g heap on one `m7g.2xlarge`, 6 primary shards, requests of 250,000 rows, one standing domain. Result files: [ec2-sweep-40m-standing.json](aws/ec2-sweep-40m-standing.json) and [ec2-100gb-standing.json](aws/ec2-100gb-standing.json); page: [aws.html](aws.html#ec2-sweep-40m-standing). One run each, so one sample each.

**The sweep** (10,000,000 rows per step into one index):

| Streams | Rows/s | Seconds | Domain CPU / heap after | Failed rows | Count matched | Write rejections |
|--:|--:|--:|--:|--:|:-:|--:|
| 1 | 49,438 | 202.3 | 7% / 54% | 0 | yes | 0 |
| 2 | 90,907 | 110.0 | 14% / 41% | 0 | yes | 0 |
| 4 | 171,727 | 58.2 | 29% / 47% | 0 | yes | 0 |
| 8 | 259,939 | 38.5 | 45% / 48% | 0 | yes | 0 |

- **Go.** The rule was 90,000 rows/s or more at 4 or 8 streams with 0 failed rows and a matching count; 4 streams gave 171,727 and 8 gave 259,939. Rows/s grew with the streams (8 streams: 5.3 times 1 stream, derived), so the wait for one bulk at a time was the limit, as section 1 expected.
- 1 stream with 6 shards loaded 49,438 rows/s, against about 31,000 with 1 shard in the 1M to 100M runs. Not a controlled comparison (another day, another index); the effect of the shard count alone is not separated.
- **Not measured:** engine CPU and heap (the harness does not sample them), so how close the engine host was to full is unknown. The domain's CPU and heap are one reading after each step, not during the load. Cost: not measured.

**The 100 GB load** (1,400,000,000 rows, 8 streams, 0 replicas):

| Measure | Result |
|---|---|
| Load | 5,309.2 s (1.5 h), 263,691 rows/s; 5,600 requests of 250,000, all answered, 0 failed rows |
| Against the plan | planning figure 3.1 h (124,000 rows/s, half of linear); best case 1.6 h. The 8 streams held the sweep's 259,939 rows/s over 140 times as many rows (263,691 is 1.4% higher) |
| Seconds per request | p50 6.7, p95 9.6 |
| Checkpoints | the count matched the rows answered at 140,000,000 rows (492.7 s) and at 700,000,000 (2,564.9 s) |
| Size | primary store 133,741,405,895 bytes (133.7 GB), **95.5 bytes per row** right after the load. The same index at the later reading, after the projection stage: 107,452,971,411 bytes, 76.8 per row (the change is not investigated) |
| Disk | busiest node 17% used right after the load (15% and 17% on the others), 14% after the projection stage |
| Projection | the filter picked 11,200,000 rows (the plan derived this); write 405 s, normal run 622 s, read-back of 11,200 pages 1,311 s; first page p50 62 ms; aggregate p50 156 ms; 0 write or search rejections |
| Checks | 7 passed, 0 failed, 13 info |

- **Bytes per row:** 95.5 here, against 71.6 on AWS at 20,000,000 rows with 1 shard and 86.1 on Google Cloud at 10,000,000 rows. The shape differs (6 shards, 1.4 billion rows) and the readings are not at one moment; **the cause is not investigated.** The plan's disk estimate (about 33 GB per node) was low: 47 GB on the busiest node.
- **Not measured:** engine CPU and heap, latency under load, the aggregation benchmark (not run), cost (billing not read), replicas, repeats.

## The starting point

The size per row is the figure measured on 2026-12-28 (20,000,000 rows, 1,432,676,465 bytes in the primary store; results on [the benchmark page](aws.html#ec2-20m-standing)), not an assumption. The 100 GB figures below are **estimates** from it: another row shape, codec or OpenSearch version changes them (a Google Cloud run stored [86.1 bytes per row](gcp/README.md) for the smoke's generated rows; that difference is not investigated).

| Fact | Value | Kind |
|---|---|---|
| Load, 20,000,000 rows, 3 x `r8g.2xlarge.search`, engine on `m7g.2xlarge`, 8g heap | 646.5 s, 30,935 rows/s, 80 requests of 250,000, 0 failed | measured |
| Size on disk, 1 shard, 0 replicas, default codec | 71.6 bytes per row (71.9 after a 100,000-row projection) | measured |
| Projection index, 100,000-row projection (200,000 documents) | 9.8 bytes per row | measured |
| Disk of the 3 data nodes after the load and projection | about 2 GB used of 264 GB on the node holding the shard; the other two about 20 MB | measured |
| 100 GB (10^9) / 100 GiB (`size_plan.py`'s unit) | 1.40 / 1.50 billion rows | derived |
| One stream at 30,935 rows/s | 12.5 / 13.5 hours | derived |
| CSV sent | 47 bytes per row, about 11.9 MB a request | derived |

## 1. Where the limit is

What one stream does (read in the code): `check_bulk_load` builds 250,000 rows, posts them, waits, and only then builds the next request. Inside
the request `ChunkedBulkLoader` fills a bulk (`load.bulk.maxRows` 10,000 or `maxMb` 5), sends it and **waits for the answer before it parses
on**. So the domain never has more than one of our bulks. The measured rate is one 10,000-row cycle every 323 ms, everything included (derived).

| Suspect | Evidence | Verdict |
|---|---|---|
| Client making rows | `bulk_csv(250000)` takes 0.19 s on a laptop (measured, not on the EC2 host) against 8.1 s per request | Unlikely: about 2% |
| Domain size | 29,799 rows/s on 3 x `r8g.large` and 31,253 on 3 x `r8g.2xlarge`, both 5,000,000 rows, same engine host type (measured) | Unlikely: four times the vCPUs, 5% more |
| Index growing | 29,366, 31,253, 30,935 and 30,764 rows/s at 1M, 5M, 20M and 100M rows (measured) | No, up to 100M |
| Domain pushing back | 0 write rejections during the 1M, 20M and 100M runs (measured) | No |
| **One bulk at a time** | Slice test, 1 shard, 1 worker: 19,948 rows/s with 1 bulk in flight, 54,219 with 4 (measured). A projection got 1.9 times faster when it went from 1 to 4 bulks ([PROJECTION_TIMING](PROJECTION_TIMING.md)) | **Most likely** |
| Engine CPU (CSV, JSON, signing) | Never sampled during a load | **Unknown.** It decides how far streams scale |
| One primary shard | 1 shard stops at about 150,000 rows/s, 2 or more reach 300,000 (measured, below) | Not today's limit; the next one |

The domain's CPU reads 0 to 14% in these runs, but it is one reading before and one after, not during the load, so it proves nothing.

**What the slice test says about the domain.** It copies index to index without the engine, and its rows are projection rows, not Horse rows.
The average bulks in flight are derived (bulks per second x seconds per bulk):

| Shared index | Workers | Rows/s (measured) | ms per bulk (measured) | Bulks in flight (derived) |
|---|--:|--:|--:|--:|
| 1 shard | 1 / 4 / 8 | 56,186 / 144,909 / 150,406 | 405 / 879 / 1,861 | 2 / 13 / 28 |
| 2 shards | 1 / 4 / 8 | 58,249 / 221,281 / 303,116 | 205 / 335 / 752 | 1 / 7 / 23 |
| 8 shards | 1 / 4 / 8 | 57,031 / 224,451 / 304,174 | 183 / 187 / 227 | 1 / 4 / 7 |

- With 8 shards, about **7 bulks in flight carried 304,174 rows/s**. That is the concurrency 8 loader streams would give.
- With more shards a bulk also returns sooner, so even one stream may gain. Not measured through the engine.
- At 8 shards the workers waited 2 ms per page for writes: reading limited them, so 304,174 is not the domain's ceiling.
- One round per case. The [first run](SLICING_5M.md), on `r8g.large`, stopped near 50,000 rows/s on one shard: there the domain **was** the limit.

**What would settle it** (sampled every 10 s during the load, for 1, 2, 4 and 8 streams):

| Measure | From | Reading |
|---|---|---|
| Rows/s against streams | the loader | Doubles with the streams: it was waiting. Flat: see the next rows |
| Engine and loader CPU, engine heap | `docker stats`, the loader's own CPU time | Together near 8 vCPUs: the host is the limit, take `m7g.4xlarge` or a second engine |
| Domain CPU, write queue, rejections | `_nodes/stats/os,thread_pool`, as the engine role (granted since 2026-12-28; `null` when refused) | CPU high or queue growing: the domain is the limit |
| Seconds per request, p50 and p95 | the loader | Grows with streams while the engine's CPU is low: the write side is full |

## 2. Limits a parallel load meets

| Limit | Value | Kind |
|---|---|---|
| Bulks in flight from one engine | **10**: the REST client's default of 10 connections per host, which the engine does not change. Queries share them | read in the code |
| Requests the engine handles at once | HTTP worker threads, at least 32 (the web framework's default); no cap on loads | read in the code |
| Rows per request | No fixed cap; body at most 100 MB (`MaxRequestSize`). The image has streamed the CSV since 0.19.0, but the body and the ids in the answer stay in memory | read in the code |
| Heap for 8 requests of 250,000 rows | Bodies about 100 MB in all, plus the ids of 2,000,000 rows: expected to fit in 8g. Not measured | estimate |
| Refused bulks | Retried 5 times from 200 ms, doubling; then those rows are reported failed | read in the code |
| Traversal budgets | Bound queries, not loads | read in the code |
| Load profile (refresh off) | Shared by concurrent loads **inside one engine**; every request still ends with a refresh. **Two engines** undo each other's setting: turn it off (`load.profile.enabled = false`) and let the harness set it once | read in the code |
| Rows in one shard | Lucene's cap is 2,147,483,519 documents: 1.4 billion fit in 1 shard, but as one 100 GB shard on one node | derived |

## 3. Options

Speed-ups are against 30,935 rows/s. **All are estimates, not measurements.** "Linear" is the ceiling: no option can be planned at it.

| Option | Expected | For | Against |
|---|---|---|---|
| **A. K streams to one engine** | Linear: 2x, 4x, 8x for K = 2, 4, 8. Plan with half at K = 8: 4x, about 124,000 rows/s | Still measures the real load route; small change; ids are cut by request already | Engine CPU unknown; K at most 10 |
| **B. More primary shards** | Alone: unknown, perhaps some. With A: lifts the 1-shard ceiling of about 150,000 | One engine setting | Changes later query numbers (below) |
| C. K streams to 2 or more engines | Helps only if A shows the engine host full | Shows scale-out | Load profile problem; second instance; more harness |
| D. Bigger bulks (`maxRows` 20,000 to 40,000) | Unknown, no data | Config only | A sweep per value needs an engine restart |
| E. Several bulks in flight inside one load request (engine) | 1.9 to 2.7x for one stream, by analogy with projections | **Helps every user**, not just the harness | Engine change and a release; the image is a published one. Built since, off by default (`load.bulk.inFlight`, [Q101](../revival/KNOWN_ISSUES.md)); its gain is not measured |
| F. Wider rows | Fewer rows per GB. 5x wider: about 280,000,000 rows, 2.5 h at today's rows/s, which would probably drop | Nearer to real data | Another dataset: bytes per row and all earlier numbers stop being comparable |
| G. Write to OpenSearch directly, or copy a loaded part | Up to 300,000 rows/s, as the slice test copied | Fastest filler | **Skips the load route, the thing measured.** No engine validation or mapping path; the load figure would be the script's |

**Shards today.** The image sets `opensearch.index.shards = 1`, and the harness does not override it. It can: `smoke.sh engine_conf` appends
config lines that win, and the engine creates `horse` with that setting at init. It applies to every entity and relation index, but not to
saved results (always 1 shard). It cannot be changed after creation.

**How many: 6.** The rule of [SIZING_1TB](SIZING_1TB.md) is primary GiB / 30, rounded up to a multiple of the nodes: 93 to 100 GiB gives 4, so 6 on
3 nodes. That is 2 shards and about 33 GB per node, against 100 GB on one node today (derived). 6 was not a slice-test case; 2, 4 and 8 were.

**What 6 shards change for queries.** A search visits 6 shards, a consistent cursor holds 6 contexts, and pages are merged from 6. Large scans may
gain, small first pages may lose a little; neither is measured. So latency here is **not comparable** with the 1-shard runs, and the
results must show the shard count.

## 4. Recommendation

**A + B: up to 8 streams, one engine, 6 shards, bulk size unchanged.** Go to C only if the sweep shows the engine host full. File E as an engine
item of its own: it is the one users would feel. Keep F and G out of this run.

**Order:** build PR 1, sweep at 40,000,000 rows, decide K, build PR 2, then the 100 GB run.

**The sweep** (one dispatch, one index with 6 shards): 10,000,000 rows each at K = 1, 2, 4, 8. The load takes about 10 minutes if linear, 22 if nothing
scales (derived). **Go** if K = 8, or K = 4, loads at least 90,000 rows/s with 0 failed rows: then 1.4 billion rows take at most 4.3 h. **Below that**, look
at the samples and choose C, D or a larger engine host first. Order and index size grow together in this sweep, so repeat the best K once.

### What breaks above 1 billion rows

1. **Every query without a limit fails.** The harness sets `opensearch.default_search_size` to twice the rows. The engine casts it to a 32-bit
   integer (`SearchBuilder.build`), so 2.8 billion becomes -1,494,967,296, and OpenSearch's request builder refuses it: `[size] parameter cannot be negative`
   (checked against OpenSearch 3.10.1's class, not through the engine). Fix in the harness: cap it at 2,147,483,647. The engine's cast is its own
   bug, to be filed, not fixed here.
2. **The small projection is no longer small.** The filter `h.distance < k` picks at least 0.1% of the rows. At 1.4 billion, "100,000" selects
   1,400,000 rows and "10,000,000" selects 11,200,000 (derived). It needs a filter on an id range or a second field.
3. **The aggregation benchmark collides** (branch of #614). It numbers its own rows from 1,000,000,000, while the load's ids run from 10,000,000 to
   1,409,999,999, so its inserts would hit existing ids and be refused. It also loads another `scale_rows` rows: a second 100 GB.

### Changes

| File | PR 1: streams and shards | PR 2: a run of hours |
|---|---|---|
| `docs/deploy/aws/smoke/smoke.sh` | `SMOKE_INDEX_SHARDS` (checked by preflight) into `engine_conf`; the search-size cap; `--load-workers` in `projection-args` | |
| `docs/deploy/aws/smoke/smoke_checks.py` | `check_bulk_load` with K workers over the same `bulk_requests` list; the sweep; the samples of section 1; `bulk_load` gains `workers`, `shards`, `request_seconds_p50/p95`, `samples` | Checkpoints, stop rules, repeat of unanswered requests, `results.json` written at each checkpoint, reads on the full data, a projection filter that can pick 100,000 rows |
| `docs/deploy/aws/smoke/ec2.sh` | Pass the two settings to the instance | Show progress in `wait`; collect the last checkpoint of a run that was cut off |
| `.github/workflows/aws-engine-ec2-smoke.yml` | Inputs `load_workers` (default 1) and `index_shards` (default 1): defaults keep today's run | |
| `benchmarks/report/benchmark_report.py` | Workers and shards next to the load speed | A row per checkpoint |
| Runbook, `docs/deploy/aws.md` | Inputs | How a long run stops and goes on |

`agg_bench.py` gets its own row count and a first id above the load's: one small change on #614 or right after it.

**Tests** (`.github/scripts/test_aws_smoke.py`, `benchmarks/report/test_benchmark_report.py`), with a stub engine and domain:

- K workers send every request exactly once, never more than K at a time; K = 1 sends the same requests in the same order as today;
- one failed request stops new ones, lets those in flight end, and the result names it; the rate is `null`;
- the shard setting reaches the engine config and refuses anything but 1 to 24; the search size never passes 2,147,483,647;
- each stop rule fires, and at its limit does not; a count that differs from the answered rows stops the load;
- a repeated request changes no count; a cut-off run still leaves a valid `results.json`;
- the CI rehearsal loads with 2 workers and 2 shards against the Docker OpenSearch.

**Size:** PR 1 is 2 units, PR 2 is 3 units: 5 units, about $25 to $30 at the project's $5 to $6 per unit. **Model:** Sonnet, to this spec. Opus only to read
the sweep and to decide between C, D and a larger host. No engine code changes.

## 5. The 100 GB run

**Shape:** 3 x `r8g.2xlarge.search`, 250 GiB each, no replica, engine on `m7g.2xlarge` with 8g, 1,400,000,000 rows, 6 shards, K from the sweep.

| Step | Time | Kind |
|---|---|---|
| Spin up / tear down | 9 min / 13 to 14 min | measured on earlier runs |
| Load at 247,000 rows/s (8 streams, linear) | 1.6 h | estimate, best case |
| **Load at 124,000 rows/s (half of linear)** | **3.1 h** | estimate, **the planning figure** |
| Load at 62,000 rows/s (a quarter) | 6.3 h | estimate, poor case |
| Projection of 10,000,000 rows, with its normal run and read-back | 0.5 h | measured at 100M rows, not at 1.4 billion |
| Checkpoints, latency, restart | 0.5 h | estimate |
| Aggregation benchmark at 10,000,000 rows of its own | 1 h | estimate |
| **Domain hours, planning figure** | **about 5.5 h** (1 stream: about 15 h) | estimate |

**Cost: price not measured.** The bill is the domain hours x 3 data nodes, plus 750 GiB of gp3 for that time and one `m7g.2xlarge`. The project's docs
hold no price for them ([price lines to look up](SIZING_1TB.md#5-price-lines-look-up-do-not-copy-numbers-from-here)). Record the bill after the sweep.

### Job limits and continuation

- **The 120-minute limit is not this workflow's.** It belongs to `aws-smoke.yml` (runner-based). The EC2 workflow's jobs stop at 355 minutes and
  wait 315 of them for the instance.
- **`long_run` gives exactly one continuation:** a second job, with its own approval within about 90 minutes, that waits another 315 minutes.
  Two waits are 630 minutes, 10.5 h. **One stream (12.5 h for the load alone) cannot finish**, whatever else is done.
- **Nothing is handed over between the jobs.** The load runs on the instance, which lives on; the second job finds it by its tag. Only the pool and cleanup
  readings travel as an artifact.
- At the planning figure everything fits one job, with little to spare (about 5.1 h of 5.25). **Set `long_run` anyway:** it costs nothing unless it is needed.
- **Today a cut-off run loses all its numbers:** `results.json` is written at the end. PR 2 writes it at each checkpoint.
- **Repeat within a run:** the loader keeps the list of answered requests on the instance. A request without an answer is sent again with
  `directive=UPSERT`: the ids are fixed by the row number, so a row stored the first time is replaced, not doubled. The checkpoint reports the deleted documents this leaves.
- **A lost instance means a new run.** The next run's first step deletes the smoke's indices. Going on across instances is not planned.

### Checkpoints and stop rules

At 10%, 50% and 100% (140, 700 and 1,400 million rows) the loader lets the requests in flight end, refreshes, and records:
rows answered and `_count`; primary bytes, docs, deleted docs and bytes per row; bytes used per node; the rate since the last checkpoint; the samples.
The lighter checks run every 5%.

| Stop when | Why |
|---|---|
| `_count` differs from the rows answered | Lost or doubled rows: the rate means nothing |
| Any failed row, or a request that fails twice | As today: a load with failures has no speed |
| Used bytes on any node, plus the next part's share, pass **85%** of its disk | OpenSearch stops allocating shards there. Compute it from bytes: `_cat/allocation` rounds the percentage (it said 0 at 0.7%) |
| Bytes per row at 10% make the full load pass the same 85% | Better at 140 million rows than at 1.3 billion |
| Bulk rejections in two samples running | The domain is full: more streams only add retries |
| The rate at 10% puts the end of the load past the time left, with 2 hours kept for the rest | Stop cheaply; keep the checkpoint |

Disk is not expected to be the problem: about 33 GB per node plus merges, against 85% of 250 GiB, which is 228 GB (derived).
**Bytes per row is not a constant:** 73.2 at 1M, 69.7 at 10M and 71.6 at 20M rows (measured, 1 shard). 1.4 billion rows may be a few GB off 100: report the size reached.

### What else to measure on the full data

| Measure | How | Note |
|---|---|---|
| Latency p50, p95, p99 | 100 runs each: a Horse by id; first page of 10 and of 100; first page of a filter that keeps 0.1% | The EC2 run measures no latency today. **Leave out the paged count of every Horse:** at the 18,400 rows/s of the last 10,000,000-row normal run, 1.4 billion rows take 21 h (derived) |
| Projection of 10,000,000 rows | As in the 100M run: 543,576 ms normal run, 455,238 ms write, 942,693 ms read-back (measured, 1 shard) | Same rows out of 14 times the data |
| Aggregations | `AGG_BENCHMARK_PLAN`, once #614 is merged, with 10,000,000 rows of its own | Grouping all 1.4 billion rows in the engine would take about the same 21 h: only the pushdown (slice 2) can do that |
| Restart | Time to healthy, then the first query | 6 s at 10M rows (measured, engine on the runner). The engine keeps no data, so size should not matter |

### Not measured by this plan

Replicas (0 here) and their recovery; loading while queries run; relations (Horse rows are vertices only); the `zstd` codecs (the harness uses the
default codec); several engines; force merge; repeats, as each figure is one run.

## 6. Open questions for the owner

1. **100 GB or 100 GiB?** Recommended: 100 GB, 1,400,000,000 rows. `size_plan.py` counts in GiB and would say 1,499,639,418.
2. **Six shards, though earlier runs had one?** Recommended: yes. One 100 GB shard on one node is not a layout to advise. The price is that latency cannot be
   compared with the 1M to 100M runs.
3. **Sweep first (one approval, spin-up to tear-down)?** Recommended: yes. Without it K is a guess, and the long run could be wasted.
4. **Is about 5.5 domain hours acceptable without a known price?** Recommended: read the sweep's bill first, then decide.
5. **Keep the 100 GB index after the run for later benchmarks?** Recommended: no. It keeps the domain billing, and both cleanup steps would need a
   way to skip it. Do the aggregations in the same run, so wait for #614.
6. **File option E (several bulks in flight inside one load request) as an engine item?** Recommended: yes, for 0.22.0 or later. It is the change that speeds
   up a user's single load.
