# Large id sets: test plan and candidate approaches

Status: **plan only** (2027-01-01). No query was run for it, and no engine code changed. Code references are to `main`
at `fb368111f` (0.23.0), re-read for this note. "Read from code, not run" means exactly that. Sizes in units are
estimates. Related: [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md) (step 0 measures one hop), ROADMAP F31 (staged
execution, spike F31.0), F55.6 (Iceberg export), Q61 (fixed heap retention) and Q81 (open: a large path query runs the
engine out of memory).

## 1. The question and the short answer

What should the engine do when a hop finds more ids than fit in memory?

1. **The engine does not hold a whole hop.** It works in chunks of 1,000 to 10,000 distinct ids. What it holds is the
   *fan-out* of the chunk, which has no limit in bytes.
2. **The limits count rows and ids, not memory.** A query can run out of heap before any limit trips. The process then
   exits (`-XX:+ExitOnOutOfMemoryError`), and every other query on that engine is lost. Measured for wide path queries: Q81.
3. **The cheapest fix may be small.** Each hop keeps every relationship read for the current chunk until the chunk
   ends, because of one remaining `Stream.flatMap` (section 2, finding 1). Fix and measure that before building a spill.
4. **Full id sets are needed in few places:** dropping repeated matches, `count(DISTINCT)`, and later an `ORDER BY`
   without `LIMIT`. Only those could need a spill.
5. **Iceberg and object storage stay out of the query path.** A hop asks "is this id in the set?" or "give me the next
   ids" many times, and each answer would be a remote read. They remain candidates for exports and batch stages
   (F55.6). This is reasoning, not a measurement.

Order to try, cheapest first: **(1)** hold less per chunk; **(2)** let OpenSearch do more, so ids are never sent;
**(3)** spill to local disk; **(4)** a scratch index in the same cluster (F31). The pushdown option moves up the list
because it needs no new storage and removes the ids instead of moving them.

## 2. What the engine holds today

Short names (paths under the module's `src/main/java/com/yangdb/fuse/` unless given in full):
`VS` = `unipop-core/.../org/unipop/process/vertex/UniGraphVertexStep.java`,
`DBI` = `unipop-core/.../org/unipop/process/bulk/DistinctBulkIterator.java`,
`RS` = `unipop-core/.../org/unipop/process/repeat/UniGraphRepeatStep.java`,
`BS` = `fuse-model/.../model/budget/BudgetScope.java`,
`DM` = `fuse-dv/fuse-dv-core/.../executor/cursor/DistinctMatches.java`,
`AC` = `fuse-dv/fuse-dv-core/.../executor/cursor/discrete/AggregateCursor.java`,
`AP` = `.../discrete/AggregatePushdown.java`, `CT` = `.../discrete/CountTraversalCursor.java`,
`DVS` = `fuse-dv/fuse-dv-unipop/.../unipop/controller/discrete/DerivedVertexSearch.java`,
`SH` = `fuse-dv/fuse-dv-unipop/.../unipop/converter/SearchHitScrollIterable.java`,
`PD` = `fuse-core/.../dispatcher/driver/PageDriverBase.java`,
`SPD` = `fuse-dv/fuse-dv-core/.../core/driver/StandardPageDriver.java`,
`conf` = `distribution/resources/assembly/Dragons/config/application.test.engine3.m1.dfs.dragons.public.conf`.

**Shipped limits** (`conf:100-111`): `maxNodes` 5,000,000, `maxFrontier` 1,000,000 ids entering a hop,
`maxEdgesPerNode` 100,000, `maxPaths` 100,000 per level, 10 minutes per page call, `onBreach = fail`, `maxGroups`
10,000. Heap: 1 GB, and the process exits when it runs out
(`distribution/resources/scripts/standard/start-fuse-service.sh:7,64-65`).

**What a limit does:** row queries are refused with 422. With `onBreach: truncate` they return what was found,
flagged `truncated` (`BS:228-237`, `SPD:147-148`). Aggregates are the other way round: partial and flagged by default,
refused only if the request asks for `fail` (`SPD:118-122`).

| Query shape | Where ids and rows are held | What bounds the memory | At the bound |
|---|---|---|---|
| **Plain hop** | The chunk: its traversers (`DBI:93-113`), maps by id (`VS:123-130`), and **every relationship read for the chunk until the chunk ends** (`VS:138-146`, finding 1). One search page of up to 10,000 documents (`SH:175-205`, `conf:49`). A count per node expanded, kept for the whole cursor (`BS:200-211`) | Chunk: 10,000 distinct ids (`conf:67-69`). Its fan-out: only `maxEdgesPerNode` and `maxNodes`, so up to 5,000,000 relationships in theory. Counts: `maxFrontier` | 422, or flagged with `truncate`. **Out of heap first is possible** (not measured) |
| **Fixed multi-hop path** | The same, once per hop at the same time. Each traverser carries its path. A chunk ends at 10,000 *distinct* ids, so if many paths meet in few nodes **the chunk's list keeps growing** (`DBI:99-103`, finding 2) | As above. Nothing limits traversers per chunk | As above |
| **Variable-length path** | Partial paths of the next level wait in the repeat step (`RS:199-217`), plus all of the above | `maxPaths`: 100,000 per level, per relationship, per cursor (`BS:168-177`). Levels are not added up, and cursors are not added up | 422 or flagged. **Out of memory is measured**: 183,144 paths with the limit off, and two queries each under the limit ([MAXPATHS_COST](../benchmarks/MAXPATHS_COST.md)) |
| **Distinct matches** (every row cursor) | A 128-bit hash per match, about 80 bytes by the code's own comment (`DM:45-48,59`) | 1,000,000 per cursor, so about 80 MB each | **Not flagged**: a log warning, then repeats of later matches can come out again (`DM:86-92`) |
| **`count(DISTINCT x)`** | A Java set of the values, per group and column (`AC:339-344`) | 1,000,000 matches (`AC:135-136,298-301`) and `maxGroups` | Partial and flagged, or 422 with `fail` |
| **`RETURN DISTINCT p.x`** | - | - | Refused by Cypher today (planned in F39) |
| **Count or sum over hops, in the engine** | Numbers per group only (`AC:267-277`), plus the hop's own memory and the match hashes | 1,000,000 matches, `maxGroups` (at most 65,535) | Partial and flagged, or 422 |
| **Count over one hop, pushed down** (0.23.0) | The groups only; no ids leave OpenSearch | `maxGroups`; not the 1,000,000 matches, the 10,000 derived values or the traversal limits | More groups than `maxGroups`: it falls back to the row above (`AP:397-400`) |
| **`count` cursor** (not Cypher `count()`) | Numbers per type, plus the match hashes (`CT:66-96`) | 1,000,000 hashes | **Not flagged**: a repeat after that is counted again |
| **Start at a derived entity** | All values in one answer (`DVS:118-172`) | 10,000 values (`DVS:69,149`) | Aggregates: flagged (`DVS:156-158`). **Row queries: the rest is dropped without a flag** |
| **Count filter on a relationship** (`WHERE count(r) > n`) | One chunk's buckets (`DiscreteVertexController.java:290-320`, in `fuse-dv-unipop`) | Chunk size | Not checked what happens to buckets past it |
| **`ORDER BY`, `LIMIT` over hops** | Without an aggregate: refused (F34.4b is planned). With one: all groups sorted in memory (`AC:393-410`) | `maxGroups` | As for the count |
| **Cursor paging, `paths` and `csv`** | Open searches, hashes, and served pages | Pages: the newest, plus 16 MB of JSON of older ones (`PD:71-72,286-291`, `CursorResource.java:121-140` in `fuse-core`). JSON size, not heap size. No cap on `pageSize` was found | Old pages are released. One very large page is not prevented |
| **`graph` cursor** | The whole graph so far, every page (`GraphTraversalCursor.java:60-70,79-95`, in `.../discrete/`) | `maxNodes` only | 422 or flagged |
| **`subgraph` cursor** | Ids of all nodes and links sent; with ranking also hops and links (`SubgraphTraversalCursor.java:93-97`) | `maxNodes` only | 422 or flagged |
| **`neighbourhood` cursor** | One id set (`NeighbourhoodCursor.java:341`; caps at `:85-88`) | 10,000 ids, at most 65,536 | 422 or flagged |

Line-check note: every reference above was re-read against `fb368111f` on 2027-01-01, except that four are **loosely checked** (the lines hold the named function, but the table cell's claim was not traced through them): `BS:200-211`, `RS:199-217`, `CT:66-96` and `DiscreteVertexController.java:290-320`. The "What bounds the memory" and "At the bound" columns are read from code, not run, except where a cell says measured.

### Findings from the code read (read from code, not run)

Each is a hypothesis with the test that would confirm it.

1. **Each hop still keeps a chunk's whole fan-out.** Q61 replaced eight uses of javaslang's `Stream.flatMap`, which
   keeps everything it has read. `VS:138-146` still has the pattern, inside the chunk. A 20-line
   program of the same call shape on javaslang 2.0.4 was reported to keep all 900 elements it had read (that program is not in
   the repository and was not re-run for this note). **Not measured in the engine.** If a relationship costs what a row cost in Q61 (0.6 to 0.9 KB), 1,000,000 of them is 0.6 to 0.9 GB
   (calculated), close to the whole default heap and below every limit.
   *Confirming test:* the wide-chunk shape (section 4) on a 1 GB engine, heap after each collection, before and after
   reading relationships one by one.
2. **A chunk is bounded by distinct ids, not by paths** (`DBI:99-103`). 1,000,000 paths that meet in 8 nodes are one
   chunk. *Confirming test:* the funnel shape, peak live heap against the same paths spread over many nodes.
3. **Three cuts are not flagged as truncated** (filed as [Q154](KNOWN_ISSUES.md), [Q155](KNOWN_ISSUES.md) and [Q156](KNOWN_ISSUES.md)): derived values past 10,000 in row queries (`DVS`), repeats after
   1,000,000 matches in row cursors (`DM:86-92`), and the same in the `count` cursor (`CT`). They give wrong answers,
   not memory problems. Q154 drops values (missing rows); Q155 and Q156 repeat matches rather than dropping them (duplicate rows, and counts too high). *Confirming tests:* the "many derived values" shape at 9,999, 10,000 and 10,001 values, and the
   "repeats" shape across 1,000,000 matches, each checked against the exact oracle and the flag.
4. **A repeat can read all its remaining starts at once** if its first chunk finds nothing (`RS:130-161`).
   *Confirming test:* a variable-length query whose first chunk has no matches and whose later chunks have many.
5. **The chunk list in `DistinctBulkIterator` grows with no bound on traversers** (same lines as 2), and
   **nothing counts memory across queries** (Q81). *Confirming test:* concurrency cell Q9 below.

**Not read:** the `shortestPath` probe, SPARQL and GraphQL cursors, inner queries, `JoinStep`, hierarchy cursors, and the
client libraries.

**What earlier runs say.** AWS, 1,000,000 matched rows: counting over one hop took 40.0 s and over two hops 62.7 s, both
correct (`docs/benchmarks/aws/agg-1m-standing.json`, cases `count/hop1` and `count/hop2`, p50 of 3). Heap was not
recorded. Scaled linearly, 10,000,000 rows would take about 400 s and 627 s, and the second passes the 10-minute limit
(calculated, not measured). On Google Cloud a 1,000,000-row aggregation run with a 2g engine heap failed: 12 of 37 cases ran, the other 25 got "Connection refused"; the rerun with an 8g heap passed
(`docs/benchmarks/gcp/README.md`, "Aggregation benchmark, 1,000,000 rows: failed" and "rerun with an 8g heap"). The cause is not recorded there. Finding 1 is a possible cause, not a shown one.

## 3. Candidate approaches

| Arm | What it is | How to build it first | Shapes it could help |
|---|---|---|---|
| **T** Today | The engine as shipped; and again with its limits raised, to find the real memory edge | Nothing to build | The reference |
| **C** Hold less per chunk | Read relationships one by one instead of through `Stream.flatMap` (finding 1); end a chunk on traversers too (finding 2); a limit that counts memory over all queries (Q81) | Small change on a throwaway branch | Hops, paths, counts over hops |
| **O** Let OpenSearch do more | (a) **Far-side filter:** when the other end of a hop is the smaller set, send its ids with the relationship search so shards drop rows the engine would discard. (b) **Exact distinct and group counts by paging a `composite` aggregation**, so ids are never sent to the engine. (c) **More hops pushed down**, extending the 0.23.0 one-hop count | Replay against OpenSearch from a script, as join-transfer step 0 plans | Selective far ends; one-hop counts and distinct |
| **D** Local-disk spill | Two forms: sorted runs in temp files merged at the end; or an embedded key-value store | First outside the engine, on captured keys | Repeated matches, `count(DISTINCT)`, full sort |
| **S** Scratch index | Each hop's output goes to a temporary index in the cluster, read back in sorted pages. This is the F31.0 spike | Replay script | Very large frontiers; several engines on one query |

- **The approximate `cardinality` aggregation is not an arm.** `count(DISTINCT)` must be exact (F18 decision; an
  opt-in sketch is a separate idea, F56).
- **Object storage and Iceberg are not arms in the query path.** A hop needs many small, random, low-latency reads of an
  id set; object storage gives few, large, high-latency ones, and Iceberg adds metadata reads and a catalog on top.
  They fit the end of a query (an export, F55.6) or a batch stage, where a whole result is written once and read in
  order. Reopen them for the query path only if D and S both fail on size.
- **D's open points:** disk quota, cleanup after a crash, encryption of ids on disk, container disks that are small or
  read-only, and the licence and native libraries of an embedded store. A spill also ties a cursor to one engine, so a
  cursor handed to another engine (F35) would need a rerun.
- **S's open points:** needs write permission on the cluster, adds load to a cluster that also serves search, costs a
  refresh per stage, and needs cleanup (drop whole, with a TTL fallback).

## 4. Test plan

### Sizes and data shapes

**Sizes** (matches, or related records): **1,000; 100,000; 1,000,000; 10,000,000.** Shapes are varied on purpose,
since a record count says little by itself:

| Data shape | Example at 1,000,000 | Why |
|---|---|---|
| **Spread** | 100,000 starts x 10 | The normal case |
| **Wide chunk** | 10,000 starts x 100 | One chunk's fan-out (finding 1) |
| **Hub** | 1 start x 90,000, then past 100,000 | Just below and above `maxEdgesPerNode`. Stays at this size |
| **Funnel** | 1,000,000 paths into 8 nodes, then a hop | Finding 2 |
| **Small far side** | 1,000,000 links, 100 matching far ends | The far-side filter's best case |
| **Repeats** | Undirected hop, so matches come twice | Crosses the 1,000,000 hashes |
| **Many derived values** | 9,999, 10,000 and 10,001 values | The silent cut |

### Query-shape matrix

Each shape runs at every size where it makes sense.

| # | Shape | Arms |
|---|---|---|
| Q1 | One hop, rows, paged to the end | T C O(a) |
| Q2 | Two and three hops, rows | T C O(a) S |
| Q3 | Variable length `*1..3` | T C S |
| Q4 | Distinct far ids over one and two hops | T C O(b) D S |
| Q5 | `count(*)` grouped, over one and two hops | T C O(b, c) |
| Q6 | Top 20 by a property over two hops | After F34.4b. Keeping the best 20 is small; no spill expected |
| Q7 | Full `ORDER BY` without `LIMIT` | After F34.4b. D and S only |
| Q8 | First page only of Q1 and Q2 | T C. Guards against a slower first page |
| Q9 | 1, 2 and 4 of the same query at once | T and the chosen arm (Q81) |

- **Both modes for T.** With shipped limits the 10,000,000-row cells should be *refused* (`maxNodes` is 5,000,000). That
  is a correct result and is recorded as such. The raised-limit runs look for the memory edge.
- **Not every cell runs.** 10,000,000 runs only for shapes that pass at 1,000,000, and only if the disk measured at
  1,000,000 says it fits.

### Metrics

| Measure | How |
|---|---|
| **Peak live heap** | Heap after each garbage collection, from the JVM's own log; a flight recording for what fills it. The engine's metrics have no heap figure |
| **Smallest heap that works** | Same query at 512 MB, 1, 2 and 4 GB |
| **Memory outside the heap, and disk** | Container peak memory; bytes written by D and S |
| **Latency** | p50 and range everywhere; p95 only with 20 or more warm runs (up to 100,000). At 1,000,000: 7 runs. At 10,000,000: 3 runs, no percentiles |
| **Time to first page** | Apart from total time |
| **OpenSearch work** | Requests, rows read, rows kept, bytes each way, writes. These are stable on a noisy laptop, so they count more than times |
| **Correctness** | Count, plus an order-free hash of the rows, against the oracle. Full comparison up to 100,000 |
| **Truncated-flag correctness** | See the six results below |

**The oracle is exact and has two sources:** the generator computes each answer from its formula, and a paged
`composite` aggregation counts the stored data (`agg_bench.py` already has the second). If the two disagree, the run
stops.

**Every run ends in exactly one of six results:**

| Answer | Flagged or refused? | Verdict |
|---|---|---|
| Complete | No | Pass |
| Incomplete | Flagged, and names the limit | Pass (honest) |
| None | Refused with 422, and names the limit | Pass (honest), counted apart |
| Complete | Flagged | Fail: false alarm |
| **Incomplete or wrong** | **No** | **Stop: file a bug. Silent wrong answer** |
| None | Engine exits, or 500 | Fail |

The three silent cuts (finding 3) get a cell each. They are expected to fail, and that failure is the evidence to fix them.

### Environment

- **Local Docker first, and probably only.** Throwaway containers, volume and network; never a developer's
  long-lived data volume; one Docker writer at a time; everything removed afterwards.
- **Memory caps:** engine heap 1 GB (the image's default), then the steps above. OpenSearch gets a fixed cap for all
  arms (2 GB is a proposal). Helper scripts get the same cap as the engine, or the comparison is unfair.
- **OpenSearch version: a point to settle** (decision 2 below). `docker/README.md:5` lists **3.10.1** for the local compose setup and `:22` says a release runs on the version it was built
  for; that CI uses 3.10.1 was not verified (no match under `.github`), nor that 0.23.0 was built for it. Older benchmark figures used 2.19.7. Check in the first hour that 0.23.0 runs
  on 2.19.7; if not, use 3.10.1. Either way, repeat the winner's cells on 3.10.1.
- **Limits of a laptop** (16 GB): no network between nodes, noisy times, and 10,000,000 links are stored as 20,000,000
  documents. Load time and disk are not measured here; the 1,000,000 load tells us. On AWS, 10,000,000 rows with two
  links each took 2,470.2 s to load, measured once (`docs/benchmarks/AGG_BENCHMARK_PLAN.md:86`).
- **Cloud only on the owner's explicit word,** with its own estimate. The one question that needs it is the effect of
  several data nodes on O and S.

### Gates

**Fixed now, because they are about being right, not fast:**

- No silent wrong answer, in any cell, for a winning arm.
- The engine does not exit under shipped limits.
- Every cut is flagged and names its limit.

**Set from L1's numbers, then frozen in writing before any arm is compared.** First run today's engine against itself;
that spread is the noise.

| Gate | Form (the numbers come from L1) |
|---|---|
| Memory is bounded | Peak live heap at 10,000,000 is not above that at 1,000,000 by more than the noise |
| Small queries don't pay | At 1,000 and 100,000, latency and first page are not worse than today by more than the noise |
| The cluster doesn't pay | Requests and rows read are not above today's, unless a memory failure is removed |
| Concurrency | Four at once finish, or are refused with a reason; none takes the engine down |

**How the choice is made, per shape:**

1. Take the cheapest arm that passes all gates, in the order C, O, D, S. Build the next one only for shapes the cheaper one fails.
2. If C alone passes for hops, paths and counts, **do not build a spill for them**.
3. Build D only if `count(DISTINCT)`, repeats or a full sort above 1,000,000 is needed. Otherwise keep the limit and its flag.
4. Build S only if one query must use several engines, or if D fails.
5. Combining arms is allowed. The answer may well be C for everything, plus O where the far side is small.

### Reuse

| Existing work | What is taken | What it adds here |
|---|---|---|
| **Join transfer, step 0** ([JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md), 3 units, an estimate; not run) | Its measurements per hop (ids in, chunks, bytes, rows read and kept, engine time), its containers, and its rule that arms the engine lacks are replayed | Run it **with** L1, on the same data. It answers "which part of a hop costs most"; L1 answers "where does memory end". It keeps its own budget line |
| **Join transfer, step 1** | The far-side filter's design and risks | Arm O(a). Step 0's threshold still decides on building it |
| **F31.0 spike** | The scratch-index design | **Arm S is that spike.** Do not count it twice |
| `docs/deploy/aws/smoke/agg_bench.py`, `benchmarks/engine/scale_data.py`, `docker/e2e/max_paths_cost.py` | Loading, the `composite` check, the case table, the path counter | New: heap capture, data shapes, flag check |

### Steps, size and model

All unit counts and hours here are estimates, not measurements. Units are the repository's estimate unit (see [EFFICIENCY](agents/EFFICIENCY.md)); range 0.75 to 1.5 times.

| Step | What | Units | Model |
|---|---|---:|---|
| **L0** | Freeze shapes and rules; generator with exact answers; heap capture; flag check | 3 | Opus designs, Sonnet builds |
| **L1** | Today's engine: shipped and raised limits, noise, silent-cut cells | 2 | Sonnet runs, Opus reads and sets the gates |
| | **Decision 1: which shapes fail, and is any arm needed?** | 5 so far | Owner |
| **L2** | Arm C and arm O replayed or prototyped on a throwaway branch | 2 | Opus |
| **L3** | Arm D outside the engine: temp files against an embedded store | 2, new ground | Opus |
| **L4** | Arm S outside the engine (is F31.0) | 2, new ground | Opus designs, Sonnet runs |
| **L5** | The best one or two arms in the engine, on a throwaway branch, full matrix | 3, new ground | Opus |
| **L6** | Result and recommendation | 1 | Opus |
| | **All** | **15** | about 4.8 active hours (estimate) |

- **Not included:** join-transfer step 0 (3 units, already listed there), building the winner for release, machine
  time for loads (not measured), any cloud, the owner's time.
- **L3 and L4 are conditional.** Skip both if L1 and L2 show that C and O cover what matters. That saves 4 units.
- **Cheaper option:** L1 only, on `agg_bench.py`'s data as it is, with heap capture added: about 2 units. It covers hops
  and counts at the sizes that fit, but not funnels, repeats or the silent cuts.
- **Parallel:** L2, L3 and L4 are independent to write, but not to run: one Docker writer at a time.
- **When:** L0 and L1 need nothing from 0.24.0. Q6 and Q7 do (F34.4b).

## 5. Decisions needed from the owner

| # | Decision | Recommendation |
|---|---|---|
| 1 | Approve L0 and L1 (5 units), and decide the rest on their result? | Yes |
| 2 | OpenSearch 2.19.7, or 3.10.1, which the local compose setup lists (CI's version not verified)? | 3.10.1, unless there is a reason for 2.19.7 |
| 3 | Fix finding 1 (a small engine change, its own PR) before or after L1? | After: L1 then shows before and after |
| 4 | Where may ids be spilled: the engine's local disk, or the user's cluster (a scratch index)? Either has security and deployment cost (container disks, write permission) | **Recommendation: local disk by default, a cluster scratch index only as an opt-in.** Both off by default. Still open for the owner: see "Where a spill may be written" below. Needed before L3 and L4 |
| 5 | Is an exact `count(DISTINCT)` or a full sort above 1,000,000 needed? | Unknown. If not, skip L3 |
| 6 | Iceberg and object storage: keep them for export and batch only (F55.6)? | Yes |
| 7 | File the three silent cuts as Q entries now, without waiting for the test? | Yes: row queries should flag the 10,000 derived values |

## 6. Where a spill may be written

This answers decision 4. It is a recommendation; the owner decides.

### Recommendation

- **Local disk is the default form of a spill**, and the spill is off until it is switched on. Settings: a spill
  directory and a size cap. At the cap the query **fails closed** with an error that names the setting to raise; it
  never drops ids. Spilled ids are encrypted at rest. A container with a read-only root filesystem needs a mounted
  volume for the spill directory.
- **A scratch index in the cluster is an opt-in**, for a query that must survive an engine replacement without a
  re-read. It lives in the engine's own system-index namespace (the one `fuse_system` uses), never in a user index, and
  carries an expiry.
- **Decide between them from the L3 and L4 measurements.** If a disk spill costs less than one extra OpenSearch round
  trip per chunk, disk is enough and the scratch index stays an opt-in.

### Why

- **A spill belongs to one query on one engine.** Cursors are sticky, and a takeover by another engine already re-reads
  pages rather than moving state: after the lease (`fuse.resources.cursorLeaseMillis`) the engine that is asked takes
  the cursor over, see the lease and takeover notes in [aws.md](../deploy/aws.md#without-sticky-sessions-f353b-f354b). A disk spill
  lost with its engine costs the same re-read.
- **No new permissions.** A scratch index needs create and delete rights on the cluster. Some deployments give the
  engine read-only rights on user data, and a scratch index can only live where the engine may write.
- **No load on a cluster that also serves search.** A scratch index adds heap, shards and a refresh per stage to a
  cluster that may be in production use.
- **Cleanup after a crash.** Disk: delete the spill directory's files at start (they belong to no live query). Index:
  drop by name prefix at start, with the expiry as the fallback.

### By environment

Limits are from the providers' public pages, read on 2027-01-01. Anything not listed there is marked "not verified".

| Environment | Local-disk spill | Scratch index (opt-in) |
|---|---|---|
| **AWS** | ECS on Fargate: task ephemeral storage, 20 GiB by default and up to 200 GiB in the task definition ([source](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-task-storage.html)); it is encrypted with an AES-256 key ([same page](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-task-storage.html)) and is lost when the task stops. EKS: an `emptyDir` volume (node disk; the limit is the node's, not verified). EC2: instance store or an attached volume (sizes not verified) | A managed domain with fine-grained access control: give the engine's role create and delete on the engine's prefix only |
| **GCP** | GKE: an `emptyDir` volume on the node disk, or on a local SSD (sizes and encryption not verified). Cloud Run: the **default filesystem is in memory**, so a spill there uses the instance's memory ([container contract](https://docs.cloud.google.com/run/docs/container-contract)): do not spill to it. A Cloud Run **ephemeral disk** volume, mounted at a path such as `/tmp`, is the disk form: 1 GiB to 100 GiB per volume, up to 10 volumes ([source](https://docs.cloud.google.com/run/docs/configuring/services/ephemeral-disk)); its status (a third-party post says generally available) is not verified | The same opt-in, on whichever OpenSearch the cluster is |
| **On-prem** | A plain directory, or a Kubernetes `emptyDir`. A read-only root filesystem needs a mounted volume. Encryption is the operator's (disk or volume encryption): the engine's encryption at rest still applies | A role with create and delete on the engine's prefix; same load caveat |

- **Not verified:** the size limits of EKS, EC2 instance store, GKE `emptyDir` and local SSD, and whether the
  provider encrypts them. Check each before a number goes into a deployment guide.
- **Tests this adds to the plan:** in L3, a run with a read-only root and no mounted volume must fail with the error
  that names the setting (not with a raw I/O error); a run that hits the cap must fail closed; a crash mid-query must
  leave files that the next start removes. In L4, a run with read-only rights on the cluster must fail with a clear
  error, and the scratch index must be gone (or expired) after the query ends or the engine is killed.
