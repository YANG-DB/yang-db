# F35: one projection saved by several engines (design note, 0.22.0)

Status: **proposal, 2026-12-27; owner decisions recorded 2026-12-27 (see the last section; row order decided 2026-12-29). Nothing is built.** It follows [F35_PR_C_DESIGN](F35_PR_C_DESIGN.md) (a projection can be taken over,
#593) and the split item of the [0.22.0 plan](RELEASE_0.22_PLAN.md). Code references are to `main` at `4f2aaebef`. Costs are
**estimates, not measured**.

## Recommendation

1. **Cut by load order, write one index per slice.** Slices are `_seq_no` ranges on one shared Point in Time (PIT). An index belongs to a
   slice, not to an engine, so a takeover overwrites the same documents.
2. **Start with one-scan patterns** (`MATCH (h:Horse) ...`). Each slice's rows are counted first, so row numbers are final when written,
   and reading back by page or by `after` keeps its code.
3. **No engine is in charge.** A plan document is written once; each slice is a cursor with a lease of its own. Engines look for free
   slices themselves, because sticky sessions keep a client on one engine.
4. **Measure one thing before building:** one projection index with K primary shards. Every "shared index" number we have is for **one**
   primary shard. If K shards do as well as K indices, the changes to aggregating, listing and deleting are not needed.
   **Measured 2026-12-28:** from 2 shards on, one shared index scaled like an index per worker (below).

## What was measured

[SLICING_5M](../benchmarks/SLICING_5M.md): AWS, 5,000,000 rows, 3 data nodes, **one round, a script without an engine**. Rows per second:

| Cut and target | 1 worker | 2 | 4 | 8 |
|---|---|---|---|---|
| PIT `slice`, index per worker | 43,821 | 47,122 | 52,297 | 58,963 |
| **Load-order range, index per worker** | 46,557 | **90,224** | **100,754** | **133,626** |
| Load-order range, one shared index (today's layout) | 44,425 | 50,235 | 45,916 | 42,601 |

- **The shared index is held back by writing:** the wait per page grew from 64 ms (1 worker) to 1,692 ms (8).
- **The PIT `slice` is held back by reading:** 91 ms a page (1 worker) to 1,248 ms (8).
- **Writing is the slow side:** with one bulk in flight, a page took 74 ms to read and 343 ms to write.
- No bulk was refused. Domain CPU and write queue: **not measured**.

**The measurement this design waited for (2026-12-28, [SLICING_5M](../benchmarks/SLICING_5M.md#second-run-more-shards-on-r8g2xlargesearch-2026-12-28)):**
same script, AWS, 3 data nodes of `r8g.2xlarge.search`, 5,000,000 rows, one round per case, no engine. Rows per second with 1, 2, 4 and 8 workers:

| Cut and target | 1 worker | 2 | 4 | 8 |
|---|---|---|---|---|
| PIT `slice`, index per worker | 54,219 | 51,431 | 104,866 | 195,189 |
| Load-order range, index per worker | 55,759 | 112,090 | 222,432 | 300,829 |
| Range, one shared index, **1 primary shard** | 56,186 | 105,939 | 144,909 | 150,406 |
| Range, one shared index, **2 primary shards** | 58,249 | 114,519 | 221,281 | 303,116 |
| Range, one shared index, **4 primary shards** | 56,208 | 113,328 | 224,064 | 235,127 |
| Range, one shared index, **8 primary shards** | 57,031 | 113,591 | 224,451 | 304,174 |

- **One shared index with 2 or more primary shards scales like an index per worker.** The 4-shard dip at 8 workers is unexplained (one round per case).
- Domain CPU and write queue: **not measured**. Real engines: **not measured** (these are workers without the engine's row numbering, digest or heartbeat).

**Caveat: the domain for that run was 3 data nodes of `r8g.large.search`** (the spin-up run's log shows the workflow default; the owner's recollection
of `r8g.2xlarge.search` was wrong). The write-limit reading holds for that smaller domain and has not been repeated on `r8g.2xlarge.search`.

**A real engine is slower than a script worker.** The [EC2 runs](../benchmarks/aws.html) saved 1,000,000 rows at about 33,200 rows/s and 10,000,000
at about 22,000 (derived from `saved_rows` / `write_ms`; those runs recorded `r8g.2xlarge.search`). So the script's rates are a
ceiling, and two real engines may still gain a little on today's shared index. That is not measured.

**With real engines there is only a laptop result:** 1.68 times with 2 engines, 1.59 with 3
([MULTI_ENGINE_DISJOINT](../benchmarks/MULTI_ENGINE_DISJOINT.md)). Those engines had 0.5 CPU and a 384 MB heap each, and wrote to one shared index. The
client cut the query itself by a field range, and part of the gain may be the second heap.

## 1. How a slice is cut

| Option | Same rows on a second run | Cost | Verdict |
|---|---|---|---|
| PIT `slice {id, max}` | Yes, on the same PIT and `max` | Reads got 14 times dearer at 8 workers | No |
| **`_seq_no` ranges** | Yes: a document's `_seq_no` is fixed inside a PIT | Reads stayed at 82 to 110 ms a page | **Yes** |
| A range on a user's field | Yes | Needs a suitable field; rows without it are in no slice; scattered values gained nothing on the laptop | No |
| One shard per slice (search `preference`) | Yes | K is tied to the shard count; the smoke's Horse index has one shard | Later, for large multi-shard sources |

- **The bounds:** read the highest `_seq_no` on the PIT and cut `[0, max]` into K equal ranges; the last one has no upper end. The bounds are saved
  and never computed again.
- **Several shards or indices:** each shard counts its own `_seq_no`. The ranges stay disjoint and complete, because every document has exactly one,
  but they can be uneven. Updates and deletes make them uneven too. Both show in the count of step 3. The gain on such sources is not measured.
- **Where the filter goes:** on the plan's scan, when it runs, not in the query. In the laptop run a slice filter inside the query changed the plan,
  and the same matches came back with other fields. All slices use the plan saved with the query.

**First version: one scan only.** Refused with 400 and the reason: more than one pattern step, `OR` (one search per branch), `LIMIT`, score order, k-NN
filters, inner queries, joins, scroll paging and blocking projections. A traversal could be cut at its start step, since each match has one start
element, but its row count is not known in advance (section 3), and slicing one was never timed.

## 2. Where each slice writes

| Option | For | Against | Verdict |
|---|---|---|---|
| Index per **engine** | Matches what was measured | A takeover by another engine writes the slice into a second index: every row twice | No |
| **Index per slice, per projection** | A takeover overwrites; delete drops the indices; projections don't disturb each other | K indices for each split projection | **Yes** |
| Index per slice, shared by the ontology's projections | At most K indices per ontology | Delete stays a delete by query; two split projections compete again | Fallback, if index count hurts |
| **One index, K primary shards** | Reading, aggregating, listing and deleting stay as they are | **Measured 2026-12-28: from 2 shards on it scales like K indices** (see "What was measured"); each bulk goes to all shards; the existing `projection_<ontology>` index keeps its one shard, so it needs a new index anyway | **The measurement is in; the owner decides** |

- **Name:** `projection_<ontology>.<hash of query id, its creation time and cursor id>.<slice>`. An ontology's name never puts a dot in an index name
  (`ProjectionIndex.name`), and two projections of one query get different indices. The `projection*` pattern covers it for reads and in the
  [engine role](../deploy/aws.md).
- **Mapping and settings:** those of today's index: the ontology's mapping, 1 primary shard, the configured replicas and codec. The
  engine that writes the plan creates all K indices before any slice starts.
- **Reading needs no alias.** Reads already search `projection*` by `queryId` and sort by `rowId`. With dense, final row numbers,
  a page can span two slices without new code.
- **Three places assume one index per query and must change:** `ProjectionIndex.of` (the aggregate call), `SavedResultsStore.list` (the ontology, found from
  the exact index name) and the `ontology` filter of list and expire.
- **Cost of many indices:** K = 4 with one replica is 8 shards per projection, each with the ontology's whole mapping in the cluster state. Every read of any
  saved result searches all `projection*` shards. That cost is not measured. So: `slices` is opt-in, 2 to 8, and a configured cap on split indices
  (proposed 64) answers 409 when reached.

## 3. Row numbers

Reading assumes numbers from 0 without gaps for `page=n` (`ProjectionReader.read`), and #593 fixes a cursor's `firstRow` before its first write.

| Option | Verdict |
|---|---|
| **Count each slice on the PIT first**; `firstRow` of slice *i* is the free number plus the counts before it | **Yes.** One count search per slice, and #593's rule applies to each slice unchanged |
| Number each slice from 0, add offsets when reading | For traversals later. Offsets are known only at the end, and every reader has to apply them |
| Leave wide gaps between slices | No: `page=n` breaks |
| Renumber at the end | No: writes every row twice |

- **The check:** a slice must read exactly the rows counted for it. More or fewer makes it `failed`, never `done`.
- **All rows carry the parent cursor's id**, as the rows of one cursor do today. So `othersSavedFrom` does not mistake a sibling slice for another
  projection, and the document id (query, cursor and row) does not depend on who writes it.
- **The numbers are reserved before the rows exist.** Another projection of the query, on any engine, would start one past the highest *saved* row and
  land inside the reserved range. So while a split projection of a query runs, a new projection of that query is refused with 409, by
  reading the parent document. An engine of an older version does not know this rule: finish the rollout before using `slices`.
- **One limit:** an entity id stored in two indices of a type is one row today (up to 1,000,000 matches remembered per cursor). Inside a slice
  that fails the count; across two slices it is saved twice. The guide must say that split needs ids that are unique in the type.
- **While it runs**, rows come from all slices at once, so there are gaps until `done`. `after` can pass rows that arrive later. Today a
  running projection fills up from the start.

## 4. Who coordinates

**Nobody owns the plan.** The engine that gets the first page request opens the PIT, counts, creates the indices and writes, in this order:

- one **slice document** each: bounds, expected rows, `firstRow`, position, digest, state and lease;
- last, the **parent document** (the projection cursor the client knows): K, the PIT, the target indices and the state. Until it is there, no other engine sees work.

If that engine dies in between, nothing was written to the targets, and the next page request starts afresh.

**How an engine joins:**

| Option | For | Against |
|---|---|---|
| The client asks for a page until enough engines take part | No new mechanism; as PR C | Sticky sessions send every request to the same engine; the client has to stay |
| **Engines look for free slices** every third of a lease (10 s by default) | Works behind any balancer; a dead engine's slice is picked up without the client | A new background search; differs from PR C, where "no engine picks up work by itself" |

Recommended: the second, with a setting to switch it off. An engine takes one slice of a projection at a time and the next free one when done, so fewer engines
than slices still finish. The first engine starts on slice 0 at once.

- **Lease and heartbeat:** those of PR B, per slice: 30 s, renewed each third, conditional writes. Two engines can't hold one slice.
- **The PIT** is shared, and every slice's search extends it. No slice may release it; only the end or deletion of the parent does. Today
  a cursor that ends deletes its own (`SavedDrain.end`), and so does the creator when its query expires in memory. Both must check the parent first.
- **The parent stays alive through its slices.** It has no lease, so every slice heartbeat also moves its expiry, or it would expire one `ttl` after the
  query was posted and be swept mid-run. Its state is read from its own field and its slices, not from a missing heartbeat ("interrupted").
- **Each heartbeat reads the parent**, and the slice stops when it is failed or gone. A slice's own lease would not show that.
- **A page request on any engine:** it takes a free slice if there is one. All slices leased elsewhere: 409 with `Retry-After`, the shortest time left.
  `done`: an empty page. `failed`: 409 without `Retry-After`.
- **An older engine must not touch it.** 0.21.0 would see a projection cursor with a free lease and could run the *whole* projection. So the parent is *saved* as
  a new document kind that 0.21.0 does not read as a cursor; the client's request stays `projection` with `slices`. The slice documents are a new kind too: the
  sweep and the delete of a query or cursor must learn both. `fuse_system` goes to mapping version 8. What 0.21.0 answers for such a cursor: test it with its image.

## 5. The end, takeover and cleanup

**The end.** An engine that ends a slice saves that first, then reads all K slice documents by id:

- all `done`: a conditional write sets the parent to `done`, then the PIT is released. Two engines finishing together both see it; one write wins, with the same content;
- any `failed`: the parent becomes `failed`, with the slice and reason. The other slices see this at their next heartbeat and stop;
- an engine that dies between the last slice and the parent: the next engine that looks for work writes the end.

A slice fails when its digest or row count differs, its position can't be saved, or a budget cuts it short. A cut slice would leave a gap in the middle, so
`truncated` is not offered for split. Rows that OpenSearch refuses are counted as `errors`, as today, and don't fail the slice.

**Takeover of one slice.** Exactly #593, on a smaller part: same PIT, bounds, `firstRow` and page size, from the slice's first row, compared with the saved digest.
The others go on, and their searches keep the PIT open. When the last working engine dies, the PIT lives one more `ttl`; after that the projection has to be run again.

**Cleanup.**

- `DELETE /fuse/query/{id}/projection` drops the query's K split indices and deletes by query elsewhere. It counts the rows first, since the answer says how many.
- `DELETE /fuse/projection?olderThan=` does the same for each split projection that is old enough.
- **Deleting the rows while it runs** also ends the split projection: the parent goes first, the slices stop at their next heartbeat, then the indices go. Today the same
  call removes only the rows. A late bulk could otherwise **create a dropped index again** with a
  guessed mapping, so each split index needs a guard, such as an alias of its own with
  `require_alias` on the bulks. To settle in the build.
- A failed projection keeps its rows until deleted, as today.

## 6. API and clients

- **Request:** `"slices": 4` on the projection cursor request, with `"async": true` and `"consistent": true`. Absent or 1: today's path, unchanged.
- **Progress:** `GET /fuse/query/{id}/projection/progress` adds the slices up from their documents, so **every** engine can answer for a split projection (today only the
  one that runs it). New field `slices`: number, state, rows, expected rows. No new route or role.
- **OpenAPI:** the two schemas above and the 400 and 409 texts. **Python client:** `Cursor.projection(async_=True, slices=4)`; reading back is unchanged.
- **Inside the engine:** the progress registry has one record per query and starts no second drain of it. For split it needs one per slice. An engine runs
  at most two background projections at once, and slices count toward that.
- **Budgets:** `maxNodes` and `timeoutMs` apply to each slice, so a split projection may use up to K times the limit. The guide must say so.
- **AWS guide:** settings, index names, shard count, and when split is worth it.

**Out of scope:** splitting into today's one-shard index, scroll paging, traversals, moving a running projection to another K, choosing K automatically, and
other cursor kinds.

## 7. Tests

- **Unit:** ranges are disjoint and complete (gaps, several shards, fewer rows than slices, an empty slice); `firstRow` from counts; each refusal; the parent's end for every mix
  of slice states; a lost lease stops one slice only; the PIT outlives the first slice to end.
- **Store IT:** two stores claim one slice and one wins; a parent without all slices is never offered; the parent outlives its `ttl` while a slice runs; the
  creator's expiry leaves the PIT open; a second projection of the query is refused; delete and sweep remove the slice documents.
- **Read-back:** page, `after`, aggregate, list, expire and delete over K indices, next to an unsplit projection of the same ontology.
- **Docker e2e** (extends `cursor_handover.py`): 2 engines and 4 slices give the same elements, fields and row numbers 0 to n-1 as a set, with none missing or twice; kill an engine
  mid-slice; change source data meanwhile; delete while running; run longer than the `ttl`; a 0.21.0 engine next to it.

**Order is not kept.** Row *n* of a split projection need not be row *n* of an unsplit one. Compare rows as a set.

## 8. AWS verification

Each run needs the owner's word and an approval click. Record the instance type **from the domain** at the start and the end of each run.

| Run | When | What | Decides |
|---|---|---|---|
| **1** | **Before building** | `slice_test` at 5,000,000 rows, K = 1, 2, 4: index per worker, one shared index with 1 shard, and **one shared index with K shards** (new case). Three rounds, order rotated. **Run 2026-12-28 with K = 1, 2, 4, 8, one round, not repeated** ("What was measured") | Section 2's target, and whether the first result repeats |
| **2** | After building | Real engines, N = 1, 2, 3 on 10,000,000 rows, 3 rounds, unsplit as the base; then one kill during N = 2. Rows checked for number and gaps | Whether it ships |

Measure rows/s, read and write wait per page, refused bulks, seconds from the kill to the takeover, and read-back time against an unsplit projection. **Domain CPU and
write queue need another source** (CloudWatch or the master user): the engine role may not read node statistics. Whether one EC2 host can carry three engines without being the
limit itself is not measured; the workflow runs one engine today.

## 9. Estimate (not measured)

| Part | Units |
|---|---|
| New `slice_test` case and run 1 | 0.5 |
| Request, refusals, bounds, counts, the filter on the scan | 2 |
| Plan and slice documents, shared PIT, lease per slice, engines that look for work | 3 |
| End, failure, progress from the documents | 1.5 |
| Target indices, aggregate, list, expire, delete | 1.5 |
| OpenAPI, Python client, guide | 0.5 |
| Docker e2e and run 2 with several engines | 1 |
| **Total** | **10** |

**About $100 (range $80 to $140), 8 to 14 active hours, 3 sessions, about 2 AWS runs.** AWS cost: not measured. The hours are the owner's working figure; the 0.32 hours a
unit used in PR C's note would give about 3. If run 1 favours one index with K shards, about 1 unit goes (estimate).

## 10. Risks, and when to stop

| Risk | Answer |
|---|---|
| Engines, not the domain, set the pace, so the gain is smaller than the script's | Run 2 measures it |
| One PIT for the whole run: if it is lost (expiry, a domain update), every slice is lost | `failed`, run again; no partial rescue |
| Uneven slices: the slowest sets the time | Expected rows show it at once; more slices than engines evens it out |
| Shared code with #593's cursors | Keep the unsplit path as it is; its tests must pass unchanged |
| A mixed-version rollout | The old-engine test in section 4 |

**Stop when:**

- run 1 shows less than 1.5 times at K = 2 for both an index per slice and K shards (the threshold is a proposal);
- run 2 shows less than 1.5 times with 2 engines: then don't release it, keep the note and the numbers;
- the domain turns out to have been much larger or smaller than recorded, and run 1 on the real type shows no write limit on the shared index;
- the first three build parts pass 8 units: ask the owner before going on.

## Owner decisions, 2026-12-27

1. **Run 1 goes first, before any code: yes.** The K-primary-shard AWS measurement comes first; the slice test gains a `range/shared-shards` case in a separate PR.
2. **Engines may pick up slices by themselves, for split projections only: yes.**
3. **The first version is one-scan only.**
4. **The domain type is resolved:** 3 data nodes of `r8g.large.search` (see the caveat above).
5. **The caps of 8 slices and 64 split indices are not fixed:** to be explored by experiment.
6. **Row order: decided 2026-12-29, option A.** Rows are in load order with dense numbers 0 to n-1, final when written (each slice is counted on the Point in Time first, section 3). A split projection is readable with `page=n` only when it is `done`, because until then rows of later slices exist while earlier slices are still missing. Numbering each slice from 0 with offsets added at read time, and completion order, are not used. The cost of the count search per slice is not measured; the first slice run measures it.
