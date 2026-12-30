# One query's work on several engines

A cursor lives on the engine that created it, so one query uses one engine. This page measures what a client gains by
cutting the work into disjoint queries itself and sending each to a different engine, with no change to the engine:

- **a projection** of a whole index, cut into slices;
- **an `OR` query**, sent as one query per branch, with the client joining the answers.

**Short answer: it works and is exact for simple queries, but the gain stops early.** Two engines saved a projection 1.7
times as fast as one, and answered a two-branch `OR` 1.7 times as fast. A third engine did not speed up the projection:
OpenSearch had almost no CPU left. Slices whose rows are scattered over the index gained nothing.

The AWS run of the slicing measurement (5,000,000 rows, 2026-12-27) is on [SLICING_5M](SLICING_5M.md).

Measured 2026-12-25 on one laptop, with one OpenSearch node and one CPU setting. This is not an AWS cluster. "Not measured"
means just that.

## Setup

- **Machine:** Apple M3 laptop; a Linux VM with **4 vCPUs and 6 GB**, shared with unrelated containers (about 2.2 GB, and
  roughly a fifth of a vCPU while idle).
- **OpenSearch:** 2.19.7, one node, 768 MB heap, **at most 2 CPUs**, security off, 1 shard and 0 replicas per data index.
- **Engines:** `main` at `7ca1d52a7`, one to three containers, each with **at most 0.5 CPU** and a **384 MB heap** (the image's
  default is 1 GB, which did not fit three times).
- **Data:** the Dragons tutorial and 600,000 generated horses, 600,500 in all. `weight` grows with the load order; `distance`
  repeats every 1,000 rows.
- **Runs:** medians of 3 after 1 warm-up, the cases taking turns. Pages and bulks of 5,000 rows, up to 4 bulks in flight.

**What the limits mean.** The caps keep three engines and OpenSearch from fighting for the same 4 vCPUs. They also make a
small engine the bottleneck when there is only one, which favours adding engines. With larger engines the limit of
OpenSearch would come sooner.

## A projection in slices

One projection is `MATCH (h:Horse) RETURN *`. A slice adds a range, such as `WHERE h.weight >= 201000 AND h.weight < 401000`. All
slices write to the same index, `projection_dragons`, deleted before each run.

| Case | Median (3 runs) | Rows/s | Speed-up | OpenSearch CPU, of 2 | Longest queue |
|---|---|---|---|---|---|
| **1 projection, 1 engine** | 21.5 s (20.2 to 21.5) | 27,982 | 1 | 0.86 | 0 |
| **2 slices in load order, 2 engines** | **12.8 s** (12.6 to 15.4) | 46,866 | **1.68** | 1.58 | 4 |
| 3 slices in load order, 3 engines | 13.5 s (12.0 to 19.6) | 44,536 | 1.59 | 1.86 | 9 |
| 2 slices in load order, 1 engine | 26.5 s (25.5 to 27.6) | 22,680 | 0.81 | 0.77 | 1 |
| 2 scattered slices, 2 engines | 23.0 s (21.5 to 23.9) | 26,068 | 0.93 | 1.62 | 1 |
| 3 scattered slices, 3 engines | 25.9 s (20.1 to 27.6) | 23,207 | 0.83 | 1.88 | 3 |
| 2 scattered slices, 1 engine | 28.6 s (26.8 to 30.7) | 21,033 | 0.75 | 1.30 | 1 |

The queue is the longest seen in OpenSearch's search and write thread pools, sampled twice a second. No request was refused.

- **The limit moves.** Alone, the engine used all of its 0.5 CPU, and OpenSearch less than half of its 2. With three engines
  each used 0.33 to 0.39 CPU, while OpenSearch used 1.86 of 2 and work queued. From there more engines cannot help.
- **How the slices are cut decides the gain.** Slices by `weight` are contiguous blocks of the index. Slices by `distance` pick rows from
  all over it: an engine then waited about 14 s for its searches instead of 3 s, and OpenSearch spent 37 CPU seconds
  instead of 20. The likely reason is that scattered rows make OpenSearch decompress far more stored blocks; that is inferred,
  not checked.
- **Part of the gain is memory.** Garbage collection took 6.7 to 8.2 s of the single projection's 20 to 21 s, and 11 to 15 s when
  one engine ran two slices. A second engine brings a second heap as well as more CPU. The two effects were not separated,
  so **1.68 may be too high for an engine with the default heap**.

## An `OR` query as separate queries

Each branch is a range of `distance` that matches 10% of the horses, read with the `paths` cursor. The times run
until every page is read and the query deleted. Parsing the JSON and joining the rows are not included. Where one engine gets
several queries, each starts 0.1 s after the one before.

| Case | Rows | Median (3 runs) | Speed-up |
|---|---|---|---|
| **2 branches, one `OR` query** | 120,500 | 6.6 s (6.0 to 7.2) | 1 |
| 2 branches, 2 queries, 1 engine | 120,500 | 5.6 s (5.2 to 5.9) | 1.18 |
| **2 branches, 2 queries, 2 engines** | 120,500 | **4.0 s** (3.8 to 4.2) | **1.66** |
| 3 branches, one `OR` query | 180,500 | 9.8 s (9.3 to 14.9) | 1 |
| 3 branches, 3 queries, 1 engine | 180,500 | 9.2 s (6.5 to 12.4) | 1.07 |
| 3 branches, 3 queries, 3 engines | 180,500 | 6.9 s (5.1 to 11.7) | 1.43 |

- **Two branches:** a clear gain; the ranges of the runs do not overlap.
- **Three branches:** the runs vary too much to trust 1.43.
- **Why there is something to gain:** OpenSearch's slow log shows that the engine sends one search per branch, not one for the
  whole `OR`.

## Are the rows exactly the same?

**Projections and `OR` queries: yes, in every run.** Each saved row's id and four fields were compared with the stored horses, and
each `OR` answer with the single query's. Nothing was missing, repeated or unexpected, warm-up runs included.

Other shapes, one run each with the `paths` cursor:

| Query | Parts | Result |
|---|---|---|
| Type union, `n:Dragon OR n:Person OR n:Guild` | one per type | exact, 1,115 rows |
| Two hops, `(a)-[:Fire]->(b)-[:Fire]->(c)` | by `a.power` | exact, 5,597 rows |
| `[:Fire*1..2]` | by `a.power` | exact, 6,093 rows |
| One hop, `(a)-[:Fire]->(b)` | by `a.power` | the same 11,503 matches, **but different fields in the rows** |
| Two ranges that overlap | one per range | 6,076 rows came twice; exact (18,162) once the client dropped the repeats |

**The one-hop case needs care.** The single query started from `b`, and each slice's extra filter made the planner start from `a`. The
engine returned all fields of the end it started from, and only `birthDate`, `gender` and `power` of the other. So the
matched elements were the same, but `name` and `color` moved from `b` to `a`. A filter that keeps everything (`a.power >= 0`)
did not change the single query's plan.

## What a client has to handle

- **Order:** the joined rows came in another order than the single query's in most cases. Cypher here only orders by
  search score; merging scores was not tried.
- **`LIMIT`:** only allowed with that ordering. A limit would have to be applied again after the join.
- **Count:** the `count` cursor's numbers add up when the branches are disjoint. For the overlapping ranges they add up to 24,238
  instead of 18,162, and counts alone cannot be corrected.
- **Overlap:** drop repeats by matched elements. An id alone is not enough: a dragon and a person can share one.
- **Missing values:** a row without the sliced field is in no slice. Compare the total with an unsliced count.
- **Slicing by id does not work:** `h.id >= '10000000'` and `h.id STARTS WITH '1000000'` answer no rows and no error, although 600,496
  stored ids are in that range. `h.id = ...` works. (Fixed in 0.22.2 and 0.23.0, KNOWN_ISSUES Q90; slicing by id was not measured again.)
- **Changing data:** each slice reads the index at its own moment, so rows written during the run can be missed or doubled.

## Is it worth building? (a recommendation; nothing is built)

**Not yet.** On this setup the gain ended at two engines, and a client can already get it with range filters. Measure N = 1, 2 and 3
on the 3-node AWS domain first: there OpenSearch has more CPU than here, and only that run shows where the limit is.

**Cheaper things to try before:** a larger heap for the one engine, and running an `OR`'s branches side by side inside one engine. Two
queries on one engine were already 1.18 times as fast as the `OR`. Neither was measured.

If the AWS runs show a gain, a built version needs:

1. **A slice in the cursor request**, such as slice 1 of 3, so nobody has to find a field to cut by. It should follow the
   shards or the load order: [sliced scrolls on one shard](PROJECTION_TIMING.md#reference-points-without-the-engine-measured) were
   7 to 11 times slower than one scroll, like the scattered slices here. Slices matching the shard count: not measured.
2. **One plan for all slices**, made once and shared, so every row has the same fields.
3. **One Point in Time for all slices**, so they read the same data. Today each cursor has its own. The saved plan and
   snapshot of [F35.3b](../revival/F35_DURABLE_CURSORS.md) are the same building blocks, and its lease would let another
   engine take over a failed slice.
4. **One result.** Each slice is a query of its own, with its own id, progress and row numbers from 0 (read in the code), so reading
   back, summing up and deleting take N calls. A shared parent id would fix that.
5. **A rule for failure:** when one slice fails, keep, repeat or delete the others' rows.

Until F35.3b, each slice must also be sent to an engine's own address, because sticky sessions send one client to one engine.

## Not measured

- An AWS domain, several OpenSearch nodes or shards, or a network between the parts.
- **Other CPU and memory settings.** Runs with 1 CPU per engine were started twice and stopped: first by the delete error below,
  then because the engines passed the memory limit set for this test. A larger heap was planned and not run.
- Projections of traversals: only their answers were compared, with the `paths` cursor.
- Separate target indices per slice: the index name comes from the ontology, so all slices share one.
- Many clients at once, and slices of unequal size.

## Run it again

Start OpenSearch and the engines as a throwaway stack: `load` drops the Dragons data and `project` deletes the saved projections.
Restart the engines before each command.

```bash
E=http://localhost:8881/fuse,http://localhost:8882/fuse,http://localhost:8883/fuse
python3 docker/e2e/multi_engine_disjoint.py load --engines $E --rows 600000
python3 docker/e2e/multi_engine_disjoint.py project --engines $E --out project.json
python3 docker/e2e/multi_engine_disjoint.py or --engines $E --out or.json
python3 docker/e2e/multi_engine_disjoint.py exact --engines $E
```

[`multi_engine_disjoint.py`](https://github.com/YANG-DB/yang-db/blob/main/docker/e2e/multi_engine_disjoint.py) prints the timing
tables and fails when a row is wrong. Add `--containers engine1,engine2,engine3,opensearch` (your containers' names) for the CPU times.
After these runs, it got stricter checks for empty data and failed loads, and those changes were tested only without an engine. The garbage collection times came from the engines' GC logs, read separately.

## Found on the way (not fixed)

- **Deleting a query answers 500 once an engine has been up for 30 minutes** (3 of 3 tries; a second delete answers 404). The store that
  deletes the saved copy keeps one client for the engine's whole life, and that client refuses searches when it is older
  than `fuse.cursor.timeout`, 30 minutes in the image.
- **Range and prefix filters on `id` answer nothing, without an error** (above; fixed in 0.22.2 and 0.23.0, Q90).
- **Two Cypher queries with a `WHERE`, translated at the same moment on one engine, could answer 500** (a `NullPointerException` in
  `CypherUtils.applyStrategies`, KNOWN_ISSUES Q82). It happened on an engine that had already answered queries, so it is not
  limited to the first requests. In the code, building a translator refills a list that all requests share. The script starts
  a second query to the same engine 0.1 s later to avoid it. Fixed in 0.22.2; answers could be wrong too, see Q82.
