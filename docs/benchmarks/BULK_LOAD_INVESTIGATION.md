# Bulk load at 750,000 rows: why it failed

The AWS smoke test at scale `large` (one `m6g.large.search` data node, 100 GB gp3, OpenSearch 3.9, one engine) failed
its bulk load of 750,000 generated Horse rows sent in one request. An earlier run with 1,000,000 rows also saw an HTTP
500 from the bulk request, an engine that answered badly afterwards, and an expired token. The run logs were deleted, so
this page works from that run's sanitized `results.json`, the code and the earlier results in `docs/benchmarks/aws/`.
Nothing here was reproduced; every cause below is a reading of code and numbers, not a measurement.

## What the results file shows

| Field or check | Value | What it tells |
|---|---|---|
| `bulk_load.seconds`, `rows_per_second` | `null` | the bulk request raised (an HTTP error status, a timeout or a closed connection) before the speed was recorded; the file did not keep which |
| failed check `check_bulk_load` | the step's own name | the same: the exception escaped `check_bulk_load` |
| projection at 750,000 rows (filter `h.distance < 1000`, every Horse) | 500 rows saved, check passed | the Horse index held 500 documents after the load: exactly the tutorial's 500 horses. **No bulk row was stored** |
| `count of Horse (bulk rows)` | passed (engine count = domain count), p50 486 ms | the same: on `medium`, 500,000 rows took p50 24,448 ms to count |
| `latency_ms_with_bulk_rows.count of Dragon` | 20 runs, p50 323 ms | after the load the engine and its credentials still worked |
| failed: first page of 10 Horses, one hop (`check_latency`), concurrency 4 of 50 right at 0.1 queries/s, projection at 100,000 | | the engine answered some queries and failed or stalled on others after the failed load |
| `restart_healthy_seconds` | 6 | a restart brought it back |

Earlier runs, same engine image (1 GB heap): `small` loaded 100,000 rows (4.7 MB) in one request in 75.7 s
(1,321 rows/s, `t3.small.search`); `medium` loaded 500,000 rows (23.8 MB) in one request in 33.0 s (15,167 rows/s,
`m6g.large.search`). 750,000 rows are 35.8 MB, 1,000,000 rows 47.8 MB (sizes of `bulk_csv()`'s output, computed).

## Hypotheses, most likely first

### 1. The engine's heap runs out on one 36 MB request (likely)

The engine's heap is 1 GB: `heapSize=1g` in `distribution/resources/scripts/standard/start-fuse-service.sh` (line 7), and
`smoke.sh start_engine` starts the image's script without `--heapSize`. The CSV route keeps the whole load in memory at
once before the first chunk goes to OpenSearch:

- `IndexProviderBasedCSVLoader.load(type, label, String payload, ...)`: the request body as one `String`.
- `CSVTransformer.transform` (line 104): `csvRecords.getRecords()` reads every row into a list, then `r.toMap()` and a
  `DocumentBuilder` (a Jackson tree) per row into the `DataTransformerContext`.
- `LoadUtils.loadChunked` (lines 113-124): an `IndexRequest` with its serialized source for every row, in one list, before
  `ChunkedBulkLoader.send` splits it into chunks of 10,000 rows / 5 MB.
- `Response.success` (Response.java lines 37, 60) keeps the id of every stored row, and the answer returns all of them.

So memory grows with rows per request, and nothing bounds it: `load.bulk.*` bounds what goes to OpenSearch, not what the
engine holds. 500,000 rows fit in 1 GB, 750,000 did not store a single row, which is what running out before or during
the first chunk looks like. A Java `OutOfMemoryError` thrown in a request handler is most likely answered as HTTP 500 by
the web framework's error handler (not verified; it would explain the 1,000,000-row run's 500), and a JVM after one often stays half-broken until restarted (the failed queries after the load, the 6 s
recovery). Not measured: the engine's heap during the load (no log, no heap gauge in `/fuse/metrics`).

### 2. The client gave up at 600 s while the engine collected garbage (possible, same root)

`engine_http` is `load_tutorial.http` with `timeout=600` (`docker/e2e/load_tutorial.py` line 47). Near the heap limit
the JVM spends its time in garbage collection; a request that would take about 50 s at `medium`'s speed can then pass
600 s, and the client raises a timeout. The engine would go on grinding, which also fits the slow, failing queries that
followed. It is the same cause as 1 seen from the client; the results file did not keep the exception, so the two could
not be told apart.

### 3. Expired engine credentials (ruled out for this run, real for long runs)

`smoke.sh assume` assumes the engine role once (role chaining from the OIDC role: at most one hour), and `start_engine`
passes the keys as environment variables; only the separate renewal engine (port 8889) refreshes. A check after one hour
gets 403s. In this run the engine and the domain calls answered correctly after the load (the Dragon latency rows, the
Horse count equal on both sides), so the credentials were still valid. The 1,000,000-row run's expired token is this:
its checks step ran longer. Fixed on 2026-12-26 (not yet run on AWS):
[runs longer than an hour](../deploy/aws/smoke/README.md#runs-longer-than-an-hour-built-2026-12-26-not-yet-run-on-aws).

### 4. Request size limit (unlikely)

The Dragons image's config (the assembly copies it as `config/application.conf`) sets `server.http.MaxRequestSize = 100m`
(`distribution/resources/assembly/Dragons/config/application.test.engine3.m1.dfs.dragons.public.conf` line 12): a 36 MB
or 48 MB body is under it, and an over-size body would be refused before the load starts, not after it. The domain's 10 MiB
request limit on `m6g.large.search` applies to each chunk the engine sends (5 MB at most), not to the posted file.

### 5. OpenSearch pushback: 429, circuit breakers, write queue (unlikely)

`ChunkedBulkLoader` retries a 429 or `rejected_execution_exception` five times with a doubling backoff and reports a chunk
that still fails while it goes on with the next one; the request then answers with per-row failures and the check would
have recorded seconds and a failure count. Here the request itself raised and no row was stored, so the domain was most
likely never reached. The probe phase's `write_rejected` was not recorded in this run.

### 6. Job or step time limit (no)

The job limit is 120 minutes; the run went on to the reads, the restart and the later steps after the load.

## What would tell them apart

`results.json` now keeps, under `bulk_load`:

- `error`: the request that stopped the load (`request k of n (rows, after s seconds)`), then `HTTP <status>: <start of the
  answer>` or the exception (`TimeoutError: timed out`, a closed connection). `HTTP 500` with `OutOfMemoryError` is
  hypothesis 1; a timeout is 2; `HTTP 403` or a security token message is 3; a request-size refusal (413) is 4.
- `requests`, `request_rows`, `requests_answered`, `rows_stored` (the domain's Horse count after minus before): how far the
  load got. Rows stored with per-row failures (`failed_rows`) point at the domain (5).
- `seconds` and `rows_per_second` only when every request was answered.

## What changed

- `smoke_checks.py --bulk-request-rows N`: the bulk load is sent in requests of at most N rows (ids continue across
  requests); `smoke.sh scale-args` passes 250,000 for `medium` and `large` (half of what loaded in one request on
  `medium`; not a measured optimum). `off` keeps its one request of 100,000 rows, so its numbers stay comparable.
- A failed request stops the load and is recorded (above) instead of escaping the check.

## What is left (not done here)

- The engine fix: parse the CSV as a stream and send each chunk as it is built, and answer with counts instead of every
  stored id (`CSVTransformer.transform`, `LoadUtils.loadChunked`, `Response`). Then one request's size no longer bounds
  what the engine can load.
- The image: `-XX:+ExitOnOutOfMemoryError` (or a heap dump) so an engine that ran out restarts instead of answering
  badly; a heap gauge in `/fuse/metrics`.
- Not verified: that 250,000 rows per request load on `large`, and the engine's heap during a load. A local reproduction
  (Docker OpenSearch, the engine with `--heapSize 1g`, 750,000 rows in one request, `jcmd GC.heap_info`) would settle
  hypothesis 1 without AWS.
