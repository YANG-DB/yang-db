# F35: queries, cursors and pages that survive a restart (design note)

Status: **agreed**, 2026-12-02. Target release **0.16.0** (production readiness), layers 1–3 below; layer 4 comes
with F31. See the [release plan](ROADMAP.md#release-plan-set-2026-12-02).

## The problem

A query's cursors and result pages live in the memory of the engine task that created them:

- `PersistentResourceStore` writes query documents to the `fuse_system` index, but only for queries created with
  `storageType=_stored`. Its cursor and page methods are stubs (`NOT-IMPLEMENTED`), so `ResourceStoreFactory` always
  falls back to `InMemoryResourceStore` for them.
- A `Cursor` is a pull iterator (`getNextResults(n)`) over a running traversal. It holds OpenSearch scroll or
  Point-in-Time contexts and the frontier between hops in memory.

What follows from it:

1. **A restart loses every open query.** Clients get "not found" for cursors and pages they were reading, and have to
   start again.
2. **Engine tasks can't share work.** The AWS blueprint relies on load-balancer sticky sessions
   (`docs/deploy/aws/yangdb-ecs.yaml`). When a task dies, its users' cursors die with it, and a new task can't take
   them over.
3. **The S4 failure test** (an engine task killed mid-query, see
   [S4_LDBC_SCALE_TEST.md](S4_LDBC_SCALE_TEST.md)) can only record a gap.

## The design, in four layers

All state goes to the existing `fuse_system` index, which already separates documents by a `kind` keyword
(`SystemResourceKind`): new kinds `cursor` and `page` sit beside `query`. Saved pages can be large, so they may move to
their own index (`fuse_system_pages`) if measurements show the system index growing too fast; the store hides which.

| Layer | Saved | After a restart, or on another engine task | Default | Release |
|---|---|---|---|---|
| **1. Definitions** | every query, not only `_stored`: request, query, ASG and **the chosen plan**; each cursor's request (type, page size, options) and its state (open, done, failed) | the query and its cursors are still listed and described; a client can re-open a cursor | on | 0.16.0 |
| **2. Finished pages** | each completed page's rows, as `kind: page`, keyed by query, cursor and page id | every page fetched before is read back from OpenSearch, by any engine task | on | 0.16.0 |
| **3. Continue mid-stream** | the cursor's position: rows returned so far, the Point-in-Time id, and its `search_after` values | the next page continues where the last one stopped, by replaying the saved plan on the same snapshot and skipping the rows already returned | on when the cursor uses Point in Time | 0.16.0 |
| **4. Checkpoints per hop** | each hop's results in a stage index | a deep query resumes from its last completed hop instead of replaying | with F31 staged execution | later |

### Layer 1: definitions

- `addQueryResource` writes every query; `storageType` keeps its meaning only for retention (`_stored` queries don't
  expire).
- **The plan is saved, not recomputed.** The planner can pick a different plan of equal cost on a second run (seen in
  the benchmark), and a different plan can return rows in a different order. Layer 3 depends on the same plan.
- Cursor documents carry their request and state. Large values (the ASG, the plan) are stored as JSON strings, not
  indexed, as the query document does today.

### Layer 2: finished pages

- A page is written when it completes, before it is returned. A write that fails is logged and the page is still
  returned, so a full system index can't break reads; that page just isn't recoverable.
- Pages use the same serialisation as the REST response, so a page read back is byte-for-byte the page first returned.
- **Expiry** reuses F22.3's: a page expires with its query (the query's `ttl`), and the clean-up that deletes expired
  saved results deletes expired pages too.
- **Access:** saved rows are a copy of data. They get the same rules as F22's saved results: readable only through the
  query's own API, and covered by the per-user authorisation of F1/F14 when that lands.

### Layer 3: continuing a cursor mid-stream

**Replay and skip.** On a page request for a cursor that has no live iterator in this task (after a restart, or on
another task):

1. Load the cursor document and its query's saved plan.
2. Rebuild the iterator from **the saved plan** (no new planning), on **the saved Point-in-Time id**, in the cursor's
   fixed sort order.
3. Skip the rows already returned, then return the next page.

Step 1 works from 0.21.0: before, the engine saved no plan, because it plans a copy of the query's ASG that the saved
form did not recognise ([Q60](KNOWN_ISSUES.md)). `docker/e2e/plan_restart.py` checks it in CI: a new cursor on a saved
query returns the same rows after a restart, for count filters, `distinct` and a query without an aggregation. Still not
saved: plans with a join, and queries with inner queries.

This returns exactly the rows the original cursor would have returned, because the plan, the data snapshot and the
order are all the same. It costs re-executing the query up to that point, which is acceptable for recovery but not as
the normal path. After the first recovered page, the rebuilt iterator lives in the task that recovered it, so later
pages are served normally.

**As built in 0.21.0 (F35.3b PR B).**

- **Position.** The cursor document gains `pointInTime`, `queryCreated`, `pagesReturned` (the sizes asked for, as runs:
  `1000x12,500x1`) and `rowsDigest`. No `search_after` values: the replay asks for the same pages again, one by one at
  the sizes they had, so whatever a cursor counts per page (a traversal budget, Q68) comes out the same.
- **Checked replay.** The digest is a 64-bit hash over the ids of the rows returned (the lines, for csv). A replay that
  reads other rows answers 409; it never continues from a wrong place.
- **A page counts once it is saved.** The position is written before the page is returned. If that write fails, the
  page is a 500 and the iterator is rebuilt from the saved position, so the next request returns those rows. If the
  answer was lost after the write (between the engine and OpenSearch, or on its way to the client), the next request
  returns the *next* page; its page id shows it, and the lost page can be read by its id if it was small enough to be
  saved.
- **Which cursors move:** paths, forwardPaths, csv and subgraph, and projection in its own way (below), on a Point in
  Time. Left for later: graph, graph hierarchy, count, find paths, hierarchy flatten and neighbourhood cursors, queries
  with inner queries, and plans with a join. They answer 409 with the reason. Which of them are worth building:
  [F35_PR_C_DESIGN](F35_PR_C_DESIGN.md).
- **Expiry moves with the lease** (PR C). The query and the cursor expire one `ttl` after the last page or heartbeat,
  not one `ttl` after they were posted, so a cursor read for longer than its `ttl` is still found by another task.
- **A cursor read to its end** has no lease: any task answers an empty page, so a client that reads until an empty page
  stops.
- **Cursor ids.** Each task counted ids by itself, so two tasks gave the same id to two cursors of one saved query
  (reproduced: 8 ids for 16 cursors). A cursor that can move, or that is made on a query read back, now has a random
  part in its id (`2-9f3c01ab`).

**Projections (PR C step 2, 0.21.0): run again, not continued.** A projection writes what it reads, and a saved row's
document id is a hash of the query, the cursor and the row. So a task that takes one over runs it again from its first
row, on the same Point in Time, and overwrites the same documents. It needs no record of which bulks were answered.

- **The lease lasts as long as the reading**, not as long as the page request, for `"async": true` and for a blocking
  one. A task that has lost the lease stops before it writes its next page.
- **Rows carry their own cursor's id.** Before, they carried the query's latest one, so two projections of one query
  could overwrite each other.
- **The first row number is saved** (`firstRow`) before the first row is written, and the second run numbers its rows
  from there. If another projection of the query has saved rows since, or is running on the task that is asked, the
  takeover answers 409: the two would share row numbers.
- **The check.** The position (pages and digest) is saved before each page of rows is written. If the second run reads
  other rows, or ends before the first run's position, the projection ends `failed` and says why; never `done`.
- **The client restarts it**, by asking the same cursor for a page again. It gets 409 with `Retry-After` while the lease
  runs. No task picks one up by itself, and `GET .../projection/progress` still answers 404 on a task that did not run
  it.
- **Deadline:** the Point in Time stays open for one `ttl` after it was last extended: by a search, or while it runs
  or waits for a thread, with the heartbeat or a page once 10 seconds or a third of the `ttl` have passed (Q170). After that the projection has
  to be run again with a new cursor.
- **New state `failed`:** without it, another task would show a projection that failed as `done`. Any task answers 409
  when such a cursor is asked for a page; its rows saved so far stay.
- A projection on scroll paging has no snapshot. It still answers 409 with the reason.
- **Not the same on a second run:** when the `RETURN` drops part of the pattern, several matches can give one row, which
  is one document. Which of their row numbers it keeps can differ.

**Preconditions, checked rather than assumed:**
- The cursor uses Point in Time (opt-in today, from 0.10). Without it there's no stable snapshot, and the cursor
  answers `409` with the reason. Layers 1 and 2 still apply.
- The PIT hasn't expired. Its keep-alive is extended on every page; when it has expired anyway, the answer is the
  same `409`, and the pages already saved are still readable.
- The rows' order is deterministic: sorted by `_doc`, `_index` and `_id` within each search, as Point-in-Time
  searches already are.

**Ownership between engine tasks.** A cursor document carries an owner (task id) and a heartbeat time. A task serving
a page renews the heartbeat with an optimistic-concurrency update (`if_seq_no` / `if_primary_term`). Another task
takes over a cursor whose heartbeat is older than a timeout (30 s by default), with the same conditional update, so
two tasks can't both take it. That is what lets the load balancer drop sticky sessions.

Decided 2026-12-26: while the lease runs, another task answers **409 with a `Retry-After`**; it does not wait, and does
not take over early. A task renews the heartbeat with every page, and every third of a lease while it reads a long one.
A former holder that comes back finds its conditional write refused and drops its iterator; the page it had read is
not returned. A task does not give a cursor up when it shuts down, so its cursors wait for the rest of the lease.

### Layer 4: checkpoints per hop (with F31)

F31 writes each hop's results to a stage index. Its stage documents are the natural checkpoint: a resumed query starts
from the last completed stage, with no replay. Layer 3 stays as the fallback for the in-memory pipeline.

## What changes for users

- **Nothing to change in clients.** The REST API stays the same; requests that used to fail with "not found" after a
  restart now work.
- **The AWS blueprint** can run several engine tasks without sticky sessions (they stay as an optimisation, so a
  client usually stays on the task that has its iterator). The AWS guide changes in the same PR.
- **New setting** `fuse.resources.durable` (default `true`); `false` restores today's in-memory behaviour, for tests
  and very write-sensitive setups.

## Costs and limits

| Cost | Size | Mitigation |
|---|---|---|
| One extra write per page, and one per cursor state change | measured in the benchmark; expected small against the reads a page takes | a bulk write per page; the setting to turn it off |
| System index growth (saved rows) | proportional to rows returned before expiry | F22.3 expiry; pages in their own index if needed |
| Point-in-Time contexts held longer | OpenSearch caps open PITs per node | keep-alive tied to the cursor's ttl; closed when the cursor completes or expires |
| Recovery replays the query | one re-execution per recovered cursor | layer 4 (F31) for deep queries |

## Tests

- **Unit:** the store round-trips each kind (query, cursor, page), and legacy 1.3-era query documents still read.
- **Integration:** fetch pages 1–2, restart the engine, fetch page 2 again (identical bytes) and page 3 (identical to a
  run without a restart). Two engines on one OpenSearch: page 1 from engine A, page 2 from engine B.
- **Takeover:** two engines contend for one expired cursor; exactly one wins.
- **e2e (Docker):** a restart in the middle of the Dragons queries, every documented query's rows unchanged.
- **Benchmark:** the cost of layers 1–2 on the existing benchmark (latency and OpenSearch ops), reported with the
  release.

## Steps

- F35.1 Layer 1: every query, its plan, and cursor documents *(small)*
- F35.2 Layer 2: pages written and read back, with F22.3 expiry *(small–medium)*
- F35.3 Layer 3: replay and skip on a Point-in-Time cursor; the owner and heartbeat lease *(medium)*: PR A (the saved
  plan), PR B (the lease, replay, cursor ids) and PR C (the end of a cursor, projections) built; the cursors listed
  above as left stay at 409
- F35.4 The AWS blueprint without sticky sessions, the AWS guide, docs *(small)*
- F35.5 Layer 4 with F31 *(with F31)*
