# AWS smoke at 2,000,000 rows: why six checks failed

The AWS smoke at scale `large` (one `r8g.medium.search` data node, 100 GB, OpenSearch 3.9, one engine with a 2 GB heap)
loaded 2,000,000 generated Horse rows and then failed six checks. The same smoke at 750,000 rows with the same 2 GB heap
passed every check, and at 750,000 rows with the default 1 GB heap it failed ten. The run logs were deleted, so this
page works only from the three runs' sanitized `results.json` files and the code. Nothing here was reproduced.

Every statement below is marked **measured** (a value from a `results.json`) or **inferred** (a reading of the code or of
the numbers). "Not measured" means no file holds the value.

## The three runs side by side

| Value | 750,000 rows, 1 GB | 750,000 rows, 2 GB | 2,000,000 rows, 2 GB |
|---|---|---|---|
| checks failed / passed / info | 10 / 53 / 33 | 0 / 62 / 37 | 6 / 57 / 30 |
| bulk load | 3 requests of 250,000, 42.6 s, all stored | 3 requests, 39.7 s, all stored | 8 requests, 97.0 s, all stored, 0 failed rows |
| latency before the bulk load (count of Dragon p50) | 319 ms | 394 ms | 303 ms |
| projection, about 100,000 rows | passed (normal run 8,009 ms) | passed (7,097 ms) | passed (7,002 ms) |
| projection, every row (normal run) | passed, 53,246 ms | passed, 39,204 ms | **failed: every field `null`** |
| projection index size (probe) | 109,089,504 bytes | 109,026,328 bytes | 12,813,686 bytes |
| count of Horse, pages of 10,000 | **failed**, no latency row | passed, p50 38,934 ms (2 runs) | **failed**, no latency row |
| first page of 10 Horses | passed, p50 1,096 ms, max 2,575 ms | passed, p50 337 ms | **failed**, no latency row |
| `check_latency` after the bulk load | **failed**, no rows | passed (count of Dragon p50 406 ms) | **failed**, no rows |
| concurrency after the bulk load | 0 of 50 right, 0.1 queries/s | 50 of 50, 19.0 queries/s | 5 of 50 right, 0.1 queries/s |
| cursors created at once after the bulk load | `null` (the step raised) | 10 of 10 | `null` (the step raised) |
| budget checks after the bulk load | **4 failed** | passed | passed |
| cursor made before the restart answers 409 | **2 failed** | passed | passed |
| restart: healthy after | 6 s | 6 s | 6 s |
| `search_rejected`, `write_rejected` | 0, 0 | 0, 0 | 0, 0 |

Measured facts this table gives:

- At 2,000,000 rows the bulk load worked: 2,000,000 rows stored, none failed, 20,609 rows/s. The load path fixed in
  [BULK_LOAD_INVESTIGATION.md](BULK_LOAD_INVESTIGATION.md) is not the problem.
- The engine was healthy before the bulk load (the latency rows are like the other runs') and the domain refused nothing
  (`search_rejected` and `write_rejected` 0).
- The every-row projection failed inside its first step, the normal paged run: `normal_run_ms` is the first value the
  check writes and it is `null`. The projection write never ran: the projection index holds only the 100,000-row
  test's rows (12.8 MB against 109 MB when 750,000 rows were written).
- Everything after that failed too, including queries on the tutorial's small Dragon index and the one-hop MemberOf query, which
  do not read the Horse rows at all.
- The checks after the concurrency step (the four budget checks) and the restart checks passed. The engine had
  recovered by then.
- `results.json` keeps the names of failed checks, not their messages. So the error each one got (an HTTP 500 with an
  `OutOfMemoryError`, a timeout, an engine error) is **not measured**.

## What the failing checks do

All six are in `docs/deploy/aws/smoke/smoke_checks.py`, and run in this order after the bulk load:

1. `check_projection_scale`, target 2,000,000. The filter is `h.distance < 1000`, which is every Horse.
   `engine_run_paged` posts `POST /query/cypher` with a paths cursor and a first page of 10,000. It then calls
   `nextPageData?pageSize=10000` until a page has no rows, and counts distinct ids. It never deletes the query.
2. `_scale_reads`: "count of Horse (bulk rows), in pages of 10000". This is the same paged read of every Horse, two
   times (`SCALE_COUNT_RUNS = 2`). It passes when the engine's count equals the domain's `_count`.
3. "first page of 10 Horses": 10 runs of `GET /query/cypher/run?pageSize=10`.
4. `check_latency`: 20 runs each of count of Dragon, one hop MemberOf, and first page of 10 Persons.
5. `check_concurrency`: 10 workers run 50 one-hop MemberOf queries. Then 10 workers each create one query with a
   cursor.

None of them has a time limit or a latency threshold:

- The latency rows are `info`. `add(..., None)` in `latency_row` never fails.
- A step fails only when a call raises or a count is wrong. `check_latency (bulk rows loaded)` and
  `check_concurrency (bulk rows loaded)` are the names `_scale_reads` gives a step that raised.
- The one time limit is the client's HTTP timeout: 600 s per call (`load_tutorial.http`, `timeout=600`). Each call is
  one page, so this limit does not grow with the number of rows.

## The cause the code points to: the engine keeps every page a cursor has served

**Inferred, high confidence.** Reading a result page by page does not bound the engine's memory. A cursor keeps every
page it has served until its query expires:

- `PageDriverBase.create` (fuse-core, `dispatcher/driver/PageDriverBase.java` line 94) builds each page, rows included,
  and stores it with `resourceStore.addPageResource`.
- `InMemoryResourceStore.addPageResource` puts the page into `CursorResource.pageResources`, a `HashMap`. Nothing
  removes a page after it has been answered. Pages go only when the page, cursor or query is deleted, or when the
  query expires.
- A query expires after its `ttl` of idle time. The default is 300,000 ms (`CreateQueryRequest`, line 68), and
  `InMemoryResourceStore` checks every 30 s. The smoke sets no ttl and deletes no query.
- So one paged read of every Horse holds all of them in the heap at once, as assignment objects: 2,000,000 rows in 200
  pages of 10,000. They stay there for at least 5 minutes after the read ends.

Two smaller costs add to it:

- **Each page is serialized once more.** `ResourceStoreFactory.addPageResource` also sends every finished page to
  `PersistentResourceStore.addPageResource` (F35.2). That turns the whole page into one JSON `String` and then into a
  byte array, only to measure it. A page over `fuse.resources.pageMaxBytes` (default 512 KiB) is then not saved. The
  string is short-lived garbage, but it is allocated for every page. The size of a 10,000-row page is not measured.
- **The cursor keeps a key for every distinct match.** `DistinctMatches` keeps a 128-bit key for each distinct match,
  up to 1,000,000 per cursor (`fuse.cursor.distinctMatches.max`). That is bounded and much smaller than the pages.

### How the numbers fit, check by check

| Check (2,000,000 rows, 2 GB) | Most likely cause | Confidence | Measured | Inferred |
|---|---|---|---|---|
| projection, about 2000000 rows | heap used up by the 2,000,000 rows the paged read holds (plus the 100,000-row test's queries, which had not expired yet) | high | failed inside the normal paged run; no projection rows written; the same read at 750,000 rows passed with 2 GB | the error type; how far the read got |
| count of Horse (bulk rows), in pages of 10000 | the same read again, started while the heap was still full (the failed read's pages expire 5 min after its last use) | high | failed, no latency row (the first of its 2 runs raised) | the error type |
| first page of 10 Horses | knock-on: a 10-row page cannot get memory, because the heap is full of pages still referenced | high | failed, no latency row (a run raised). At 1 GB / 750,000 rows the same check passed but slowly: p50 1,096 ms against 337 ms with 2 GB | the error type |
| check_latency (bulk rows loaded) | knock-on: the first run of count of Dragon (the tutorial's small index) raised | high | no `latency_ms_with_bulk_rows` row at all | the error type |
| 10 workers, 50 one-hop queries, each answers 83 | knock-on: most queries got an error | high | 5 of 50 right; 0.1 queries/s, about 500 s for 50 queries (0.1 is rounded, so between about 340 and 1,000 s) | 50 calls hitting the 600 s client timeout would take about 3,000 s, so most got an error back sooner: an error answer, not a timeout |
| check_concurrency (bulk rows loaded) | knock-on: creating a query with a cursor raised | high | `cursors_created` and `asked_again` were never written | which call raised |

What separates the hypotheses:

- **The recovery.** The budget checks ran right after the concurrency step, which took several minutes. They passed at
  2,000,000 rows, and so did the restart checks. Five minutes is the query ttl. So once the failed reads' queries
  expired, the engine worked again without a restart. A leak or a broken JVM would not recover like that; memory held
  until a timer runs out would (**inferred**). At 1 GB and 750,000 rows the engine did not recover in time: the budget
  and restart-cursor checks failed too.
- **The heap brackets.**
  - At 1 GB, one paged read of 750,000 rows fit: the projection's normal run passed.
  - At 1 GB, the count right after it, while the projection's queries were still in the heap, did not fit.
  - At 2 GB, all the 750,000-row reads fit.
  - At 2 GB, one read of 2,000,000 rows did not fit.

  This fits a heap cost that grows in step with the rows one read has served. It is roughly on the order of 1 KB per
  served row, but that figure is **inferred** from four pass/fail results, not measured. The engine's heap was never
  measured: `/fuse/metrics` has no heap gauge.
- **No time or count limit is involved.**
  - The traversal budget caps (`fuse.traversal.budget.*` in the Dragons config) are:
    - `maxNodes = 5000000` per cursor, which is above 2,000,000;
    - `maxFrontier = 1000000`, which a one-entity query does not use, because `BudgetedSearch.nodes` enters with a
      frontier of 0;
    - `timeoutMs = 600000` per page call, and a page takes well under a second at the 750,000-row speed (38.9 s for a
      whole 750,000-row read).
  - A breach would answer 422 and leave the engine working. It would not break the Dragon queries afterwards.
  - Scroll keeps `opensearch.scroll_time = 600000`, and the domain rejected nothing.

## Check artifacts and real engine limits

**Real engine limit:** the memory a cursor needs grows with the rows it has served, not with its page size. This is
what failed the first two checks. A client that pages through a large result correctly, as the smoke does and as
`docs/info/python-client.md` documents, needs a heap that grows with the whole result. Paging does not protect the
engine.

**Check artifacts**, which do not make the failures false but make them more numerous and harder to read:

- The smoke never deletes the queries it pages through. Each one stays in the heap for 5 minutes after its last use.
  That is why the count ran on a heap the projection read had already filled, at 1 GB and 750,000 rows and probably at
  2,000,000 rows too.
- The latency and concurrency checks run right after the full-scan reads, on the same engine. At 2,000,000 rows they
  measured an engine with a full heap, not query speed on 2,000,000 rows. Four of the six failures are this knock-on
  effect.
- `results.json` drops the failure messages, so the error type stays unknown (as with the bulk load).

None of the six failures comes from a time budget or threshold that grows with the rows. There is none in these checks.

## Cheapest next experiments

| Hypothesis | Experiment | Expected if the hypothesis holds |
|---|---|---|
| The heap holds every served page (the main one) | A local run, no AWS: the Docker OpenSearch and the engine with `--heapSize 1g`. Load 750,000 rows with `smoke_checks.py --local-opensearch --bulk-rows 750000 --bulk-request-rows 250000`. Read them in pages of 10,000, taking `jcmd <pid> GC.heap_info` (or `jmap -histo:live`) every 25 pages, then delete the query and take it once more. | Live heap grows about linearly with the pages served, and falls back after the delete. The slope is the heap cost per served row: a real number in place of the inferred one. |
| The same, at the AWS scale | Rerun the 2,000,000-row smoke with `engine_heap` at 4g (the runner's RAM permitting; smoke.sh warns it is limited). | Everything passes, with the count p50 about 2.7 times the 750,000-row 38.9 s if the read is linear (not measured). |
| Queries left alive add up | Smoke change: `DELETE /query/{id}` after each `engine_run_paged` and after the projection read-back. Rerun at 750,000 rows with 1 GB. | The count, latency, concurrency, budget and restart-cursor checks pass at 1 GB. The single 2,000,000-row read at 2 GB still fails, because it is one cursor. |
| The later failures are only a knock-on | Smoke change: run `check_latency` and `check_concurrency` before the full-scan reads (or after a restart). | At 2,000,000 rows and 2 GB, the latency and concurrency rows pass. Only the full-scan reads fail. |
| The error type (OOM 500, GC stall, other) | Smoke change: keep each failed check's message, masked as the rows are, in `results.json` next to `failed_names` (like `bulk_load.error`). | `HTTP 500` naming `OutOfMemoryError` (or `GC overhead limit exceeded`) on the full-scan reads. |

The local run is the cheapest decisive one. It costs no AWS time and measures the per-row slope directly.

## Engine fixes to propose

1. **Do not keep a served page's rows in memory.** In `PageDriverBase.create` / `CursorResource`, keep a page's
   metadata (id, sizes, times) and drop its data once it has been answered. If old pages must stay readable, keep
   only the last one, or cap a cursor's kept page data by bytes with a setting (for example
   `fuse.cursor.keptPageBytes`). F35.2 already saves small pages to the system index for re-reading. This is the fix
   that makes the heap independent of result size.
2. **Measure before serializing a whole page.** In `PersistentResourceStore.pageJson`, write to a counting stream that
   stops at `pageMaxBytes`, instead of building the full `String` and its bytes and then throwing a large page away.
3. **A shorter ttl for an exhausted cursor.** When a cursor reaches `DONE`, release its pages (with fix 1 there is
   little left to release) and let the query expire sooner.
4. **Make heap exhaustion visible.** Add a heap gauge in `/fuse/metrics` and start the JVM with
   `-XX:+ExitOnOutOfMemoryError` (`start-fuse-service.sh`, which today passes only `-Xmx`/`-Xms`). An engine that ran
   out would then restart rather than answer badly for minutes. [BULK_LOAD_INVESTIGATION.md](BULK_LOAD_INVESTIGATION.md)
   proposed the same.

The smoke changes in the experiments table (delete queries, run the latency checks first, keep failure messages) are
worth keeping after the experiment as well. They let a large run report the engine's limit once instead of six times.
