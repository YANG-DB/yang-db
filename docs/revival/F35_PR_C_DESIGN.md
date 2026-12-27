# F35.3b PR C: which other cursors should move between engine tasks (design note)

Status: **proposal, 2026-12-26. Steps 1 (Q96 in [KNOWN_ISSUES](KNOWN_ISSUES.md)) and 2 are built; [step 2 as built](#step-2-as-built).** It follows [F35_DURABLE_CURSORS](F35_DURABLE_CURSORS.md) (PR A
and PR B are merged) and item 1 of the [0.21.0 plan](RELEASE_0.21_PLAN.md). Units are **estimates**: small = 1,
small-medium = 2, medium = 3, medium-large = 5, large = 8. Code references are to `main` at `675c5f0ac`.

## Recommendation

1. **First fix two failures that need only one engine.** On a Point in Time, a `graph` cursor and an async projection close
   their own snapshot after the first answer, and then fail (reproduced, below). *(2 units)*
2. **Then let a projection be taken over.** The new engine runs the projection again from its first row, on the same Point in
   Time, under the same document ids. It overwrites what is there, so it needs no exact restart point. *(3 units, up to 5)*
3. **Leave the rest at 409 for now.** `count` is the cheapest next one (1 unit) and `graph` the most useful (2 units).

## Found while checking: two failures on one engine

Run on 2026-12-26 against `main` in throwaway containers: OpenSearch 2.19.7, two engines, the Dragons data plus 30,000 generated
horses (30,500 in all). `MATCH (h:Horse) RETURN h`, always on one engine.

| Cursor | Scroll paging (default) | Point in Time (`"consistent": true`) |
|---|---|---|
| `graph`, pages of 4,000 | all 30,500 horses | pages 1 and 2 answer; **page 3 and every later page is HTTP 500** |
| `projection` with `"async": true`, 5 runs | 5 of 5 `done`, 30,500 rows | **5 of 5 `failed` after 10,000 rows** |
| `projection`, blocking | not run at this size | `done`, 30,500 rows |

The projection's error is `using [point in time] is not allowed in a scroll context`. Of two smaller async
projections, run once each, the one of 475 rows failed with `search_context_missing_exception` and the one of 11,503 rows passed.

**Cause.** The page driver takes a page with fewer rows than asked for as the last one, marks the cursor `done` and deletes its
Point in Time (`PageDriverBase.java:251-266`). These cursors break that rule:

- a `graph` page is always **one** row, the whole graph so far (`GraphTraversalCursor.java:81`);
- a `graph hierarchy` page is one row too (`NewGraphHierarchyTraversalCursor.java:206-212`; read in the code, not run);
- a projection's answer has **no** rows, and an async one answers while its drain is still reading
  (`IndexProjectionCursor.java:165-177`).

The next search finds no Point in Time and falls back to a scroll, on a request that still carries the old one
(`SearchHitScrollIterable.java:184-215`). Results that fit in the searches already sent do not show it: that is up to 10,000 hits for a scan
with the shipped `opensearch.scroll_size`.

**Why it matters here.** Neither cursor can move until its Point in Time outlives the first answer. It also affects
`opensearch.paging.mode = pit`, which the [AWS guide](../deploy/aws.md) names as one way to do without sticky sessions.

## How a cursor moves today (PR B)

The saved cursor holds its Point in Time, the sizes of the pages it returned and a digest of their rows (`CursorPosition.java:40-51`).
Another engine waits for the 30 s lease to run out, runs the saved plan again, reads those pages, drops them and compares the digest
(`PageDriverBase.java:198-212`). Different rows answer 409.

**The order is repeatable.** Every Point in Time search sorts by `_doc`, `_index` and `_id` (`SearchHitScrollIterable.java:297`), after a
score sort if there is one.

**Where the 409 comes from.** Only four request classes get a position (`CursorDriverBase.java:151-159`), and an engine
that finds none refuses (`PageDriverBase.java:126-127`). That is the reason for every kind below unless its row names another.

## Each kind

| Kind | Why it answers 409, beyond the class list | What to save or replay | Repeatable position? | Units | Risk | Verdict |
|---|---|---|---|---|---|---|
| **projection** | It writes what it reads. Asking for its "pages" again would run the whole projection (`IndexProjectionCursor.java:220-231`) | Its first `rowId`, the drain's page size, pages read and their digest | Yes on a Point in Time, and not needed for correctness: writes repeat safely | 3, after the fix | Medium | **PR C** |
| **count** | One answer: it reads everything on the first page (`CountTraversalCursor.java:75-88`) | Only the start | Yes: the start | 1, after the fix | Low | **Later**, first in line |
| **graph** | Each page is the whole graph so far, kept in memory (`GraphTraversalCursor.java:199-207`) | The pages of the `paths` cursor inside it; replay rebuilds the graph | Yes: the inner cursor's | 2, after the fix | Medium: replay hashes a growing graph for every page | **Later**, second |
| **graph hierarchy** | Pages depend on the ids counted so far (`NewGraphHierarchyTraversalCursor.java:120-138`) | Replay the same page sizes | Rows yes; the order inside a page goes through hash maps and is not checked | 2 | Medium | **Later**, with graph |
| **find paths** | Reads `amount` paths a page and ignores the page size (`FindPathsTraversalCursor.java:57-65`), so an `amount` below the page size also ends it early | Replay, as for `paths` | Yes | 1, after the fix | Low | **Later**, on demand |
| **hierarchy flatten** | One answer: reads everything, then flattens (`HierarchyFlattenCursor.java:64-81`) | Only the start | Yes: the start | 1 with count | Low | **Later**, with count |
| **neighbourhood** | One answer. Its final search reads the live index, not the Point in Time (`NeighbourhoodCursor.java:127-128`) | Only the start | Not for that search | 1, or 2 with that search on the snapshot | Low | **Stays 409**: ask again with a new cursor |
| **queries with inner queries** | Neither the inner queries nor the plan are saved (`PersistentResourceStore.java:415-418`) | Every inner query, plan, cursor and position, moved together | Not as saved today | 5 to 8 | High | **Stays 409** |
| **plans with a join** | The plan can't be saved: translating a join needs the cost of each step (`PlanCodec.java:71-73`, `JoinEntityOpTranslationStrategy.java:57-64`) | The two branch costs, or which branch goes first | Not checked | 3 | Medium | **Stays 409**: only the M2 planner makes joins, and the shipped configuration uses M1 |

The `graphQL` cursor is also refused. It lives in an extension, so `fuse-core` cannot list its class; it is out of scope here.

**Why `count` waits although it is cheap.** It has nothing to continue: after a failure the client makes a new cursor on the saved
query, which works on any engine since PR A. Moving it saves that one call and keeps the original snapshot.

**Why `graph` waits.** It comes after the fix, which it needs anyway. What to answer past the end is also open: one engine
repeats the full graph, while the PR B path would answer an empty one. Proposed: the existing 409, "it returned its last page".

## The slice for PR C

### Step 1. The cursor says when it has ended (2 units, its own PR)

- Add `default boolean isExhausted(int asked, QueryResultBase page)` to `Cursor`, which returns `page.getSize() < asked`. It is a new method on
  a public interface; the default keeps every existing cursor as it is, as `isBusy()` did.
- `asked` is the size after the row cap, as today. `graph` and `graph hierarchy` answer from the rows they read, not from the one row they return.
  A projection answers when its drain has ended. `count` is exhausted after its first page.
  `LoggingCursor` and `InnerQueryCursor` pass it on, as they do for `isBusy()`.
- `PageDriverBase` asks the cursor instead of comparing sizes. For an async projection, the end of the drain sets the
  state, sets the drained mark that shortens the query's `ttl`, and releases the Point in Time. The page request must not write `open` over a
  `done` the drain wrote first.

This repairs behaviour on one engine, so it should ship even if step 2 does not.

### Step 2. A projection can be taken over (3 units, up to 5)

**The idea: write again instead of skipping.** A saved row's document id is a hash of the query id, the cursor id and the row
(`ProjectionTransformer.java:181-183`), and rows are written with a plain index operation (`IndexProjectionCursor.java:306`). The same rows
under the same ids overwrite themselves. So the new engine starts at row 0 and needs no record of which bulks were
answered. Up to 4 are in flight and are answered in any order, so such a record would be the hard part.

The price is that the rows written before are written twice. A replay has to read them again in any case.

**One limit, which exists today.** Matches are made distinct by path, not by returned row (`DistinctMatches.java:76-94`). With a `RETURN` that
drops part of the pattern, several matches can give the same row: one document, whose `rowId` is that of the last write. A
second run can leave another of those numbers on it. The rows are the same, but the numbering of such repeats is not.

What has to change:

1. **The cursor's own id.** Rows carry the query's *latest* cursor id, not their own (`PathsTraversalCursor.java:126`,
   `QueryResource.java:175`). Seen in the run: with cursors 1 and 2 made first, cursor 1 saved its rows as cursor 2's, and cursor 2 then
   overwrote them. The cursor's context must carry its own id. A projection cursor that can move also gets an id with a random part
   (`2-9f3c01ab`), as the cursors of PR B do.
2. **A fixed first row number.** `rowId` starts one past the highest saved (`ProjectionReader.java:141-155`), which differs on a
   second run. Save it in the cursor document before the first bulk. If another cursor of the query has saved rows since, refuse the
   takeover with 409: the two would share row numbers, and reading by page would skip rows.
3. **Its own way to resume.** Opening the cursor again reuses `resume()`. But PR B then replays the client's pages (`PageDriverBase.java:198-212`), and each of those
   would run the whole projection. A projection counts the drain's pages instead, and starts the drain again.
4. **A lease that lasts as long as the drain.** Today the heartbeat stops when the page request ends (`PageDriverBase.java:185`), and a
   refused renewal is ignored until the page is done (`PersistentResourceStore.java:797-808`). The drain must hold the lease and stop at
   the next page once it has lost it. A page request that fails meanwhile must not drop the drain's Point in Time.
5. **An expiry that moves.** The saved query and cursor expire at the query's creation plus its `ttl`, 300 s by default. Q70 keeps a busy query
   alive in memory only, so a projection that runs longer could not be found by another engine. The heartbeat must move
   `expiresAt` on both documents (`PersistentResourceStore.java:392`, `:674`), and reading a query back must use it: today that adds up
   creation and `ttl` again (`:296-299`). From the code, not run: `paths` cursors read for longer than the `ttl` have the same gap
   since PR B.
6. **A check.** Count the drain's pages and their digest with `CursorPosition`, and compare when the second run gets
   there. A difference, or an end before that point, makes the projection `failed`.

The first row number and the drain's page size are new fields in `fuse_system`, so its mapping version goes up. An engine of an older version
must not take such a cursor over; test that with a document it does not know.

**Who restarts it:** the client, by asking the same cursor for a page again. It gets 409 with `Retry-After` while the lease runs. No
engine picks up work by itself; that would need a scheduler, and nobody has asked for one. **There is a deadline:** the Point in Time stays open
for one `ttl` after the last search (`StandardCursorDriver.java:218-222`). After that the projection has to be run again.

**Left out, 1 unit later:** progress that every engine can read. `GET /fuse/query/{id}/projection/progress` answers 404 on an engine that
does not run the projection (seen in the run), and that stays so. After a takeover the new engine has the record. Sharing it needs a saved record and
a new state, `interrupted`, in the API and the Python client.

**Reused:** the lease and conditional writes, `CursorPosition`, `resume()`, `keepCursorAlive`. **Not in PR C:**
skipping the writes already answered, automatic pickup, and projections on scroll paging, which have no snapshot and stay 409.

### Step 2 as built

Where the code differs from the plan above:

- **One hook instead of two.** Step 1's `Cursor.whenExhausted` (never released) is replaced by `Cursor.takeDrain(Drain)`. The
  page driver gives a projection a drain, and the cursor reports its start, its first row number, each page before it
  is written, and its end. The driver's side of it holds the lease, checks the rows, sets the state and releases the
  Point in Time, in one place.
- **No page-size field.** The sizes are already in `pagesReturned`; only `firstRow` is new (mapping version 7).
- **The position is saved before each page is written**, one small update per page on a Point in Time. If it can't be
  saved, the projection fails instead of writing rows the check would not cover.
- **A new cursor state, `failed`**, on every paging mode. Asked for a page again, a failed projection answers 409.
- **Blocking projections move too.** They use the same drain.
- **The moving expiry covers every cursor that moves**, since they share the heartbeat. That closes the gap point 5 names
  for `paths`.

## Failure modes

| What goes wrong | What must happen |
|---|---|
| The second run reads other rows than the first | `paths` and the like: 409, as today. Projection: `failed`, naming the reason. Never `done` |
| The first engine was only slow, and still writes | Same ids and same `rowId`s, so its late writes change nothing (except the number of repeated rows, above). It stops at its next failed renewal |
| Both engines are asked at once | One wins the conditional write; the other gets 409 with `Retry-After` |
| The Point in Time has expired | 409 without `Retry-After`; the rows saved so far stay |
| The engine dies before the first row number is saved | No bulk was sent yet, so the takeover starts fresh |
| The engine dies between the last bulk and saving `done` | The takeover writes everything again and ends `done`, with the same rows |
| The query or cursor is deleted during the drain | The renewal finds no document. The drain stops instead of reading on without a lease, as page cursors do today |
| The query was posted again under the same id | 409, by the `queryCreated` check PR B has |
| OpenSearch refuses some rows | Counted by the run that ends the projection; the counters restart with it |
| A `LIMIT` or a count budget cuts the drain short | The second run is cut at the same row; `truncated` is kept |
| `timeoutMs` cuts the second run earlier than the first | `failed`, by the check: rows of the first run would be left over |
| Another projection of the query ran in between | 409: the row numbers would collide |
| `DELETE /fuse/query/{id}/projection` removed the rows before the takeover | The takeover writes them all again; deleting the cursor or query is what ends it |

## Tests

**Unit**

- **Step 1, `PageDriverBase` and the cursors:** a graph cursor keeps its Point in Time until its inner rows end; an async projection keeps it until
  the drain ends, also when the drain fails; `count` releases it after one page; the wrappers pass `isExhausted` on.
- **Step 2, `PageDriverBaseHandoverTest`:** a projection continues after the lease with every row once; a live lease is refused; a drain that lost its lease
  stops; other rows end it `failed`; a cursor on scroll paging stays 409.
- **`IndexProjectionCursor` tests:** two cursors on one query keep their own ids; the first row number is saved before the first bulk; a second run
  gives the same ids and `rowId`s.
- **`PersistentResourceStoreIT`:** the heartbeat moves the expiry of the cursor and its query; a second store still reads them, and the sweep leaves them.

**`docker/e2e/cursor_handover.py`**, two engine containers on OpenSearch 2.19.7:

- **One engine, step 1:** a graph and an async projection on a Point in Time, over more than 10,000 rows. These are the two cases that fail today.
  The tutorial data has no single type that large, so the script adds its own index.
- **Takeover:** start an async projection on engine 1, stop that engine while the state is `running`, ask engine 2 for the page: 409 with
  `Retry-After`, then accepted; wait for `done` on engine 2.
- **Exact rows:** compare elements, fields and `rowId`s with a projection run on one engine, using `RETURN *` so no row repeats. None missing, repeated or renumbered. This also
  checks that two JVMs hash a row to the same id; so far seen only within one.
- **Snapshot:** rows added and deleted after the start don't show.
- **Longer than its `ttl`:** the takeover works on a query whose `ttl` has passed since it was posted, while its drain was running.
- **Still refused:** `count`, `graph` and a projection on scroll paging answer 409 with the reason.

The projection has to be slow enough to be stopped halfway. Use a small page size and one bulk in flight rather than a timed sleep.

## What the projection split needs from this

Item 2 of the 0.21.0 plan (one projection as slices on several engines) moved to 0.22.0 on 2026-12-27 as a redesign with a projection index per engine ([SLICING_5M](../benchmarks/SLICING_5M.md)). A slice would be one
projection cursor with a lease of its own, so PR C is its base. To avoid building it twice:

| The split needs | PR C should |
|---|---|
| A failed slice taken over without touching the others | Keep the cursor's own id in the rows (step 2, point 1): a takeover then rewrites that slice only |
| Progress per slice, added up | Nothing yet. When progress is saved, save it **per cursor**: the registry in memory has one record per query, and does not start a second async drain of that query on the same engine (`IndexProjectionCursor.java:157-160`) |
| One Point in Time for all slices | Keep the release in one place. Today a cursor that ends deletes its Point in Time, so the first slice to finish would end the others. The split adds a shared owner |
| Row numbers that never collide | Take the first number from the cursor document. The split decides the scheme: reading by page number assumes numbers from 0 without gaps (`ProjectionReader.java:92`), and two cursors that start together would both start at 0 |
| One plan for all slices | Nothing: the plan has been saved with the query since PR A |

**Left to item 2:** the slice field in the request, how to cut, the shared snapshot, the parent id and the failure rule. PR C adds no slice
field. If both are built, merge PR C first: they change the same places in `IndexProjectionCursor`.

## Estimate

| Part | Units | Cost at $10 a unit | Active hours at 0.32 a unit |
|---|---|---|---|
| Step 1, the end of a cursor | 2 | $20 | 0.6 |
| Step 2, projection takeover | 3 (up to 5) | $30 (up to $50) | 1.0 (up to 1.6) |
| **Recommended slice** | **5 (up to 7)** | **$50 (up to $70)** | **1.6 (up to 2.2)** |
| Then `count` (with hierarchy flatten) | 1 | $10 | 0.3 |
| Then `graph` | 2 | $20 | 0.6 |
| Then progress on every engine | 1 | $10 | 0.3 |

The rates are those of the [0.20.0 plan](RELEASE_0.20_PLAN.md). Step 2 is the uncertain one: the lease and
expiry changes touch code that PR B's cursors share.

## Questions for the owner

1. **Should step 1 go first, as a bug fix of its own?** Recommended: yes, since it fails on a single engine today.
2. **Is a client-driven restart enough for projections?** Recommended: yes. The cost is that a projection whose engine died stays unfinished
   until someone asks, and is lost once its Point in Time has expired.
3. **Does removing sticky sessions stay a goal for every kind?** PR C does not get there. A new cursor belongs to the engine
   that made it, so a first page sent to another engine waits up to 30 s even for `paths`.
