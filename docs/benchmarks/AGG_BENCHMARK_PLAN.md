# Cypher aggregation benchmark: plan

Status: **harness built 2026-12-28; two AWS runs started on 2026-12-29, none reached a case** ([below](#the-first-aws-runs-2026-12-29)). Only the load has a
measured number, from one run; every other time and cost is an estimate, marked as one. **Google Cloud is supported by the harness and not yet run**
([below](#on-google-cloud)).

How fast, and how right, are the new Cypher aggregate functions ([F18](../revival/F18_AGGREGATIONS_DESIGN.md)) at large scale? The harness is
[agg_bench.py](https://github.com/YANG-DB/yang-db/blob/main/docs/deploy/aws/smoke/agg_bench.py), an opt-in step of the engine-on-EC2 workflow (the same shape as
[the slicing measurement](SLICING_5M.md)). Slice 1 (`count`, grouped by the fold, result type `table`) is built in its own PR; slice 2 (pushdown of `count`, one
node) and slice 3 (`sum`, `avg`, `min`, `max`) come later. **The case list is a table in the script**: a case the engine refuses is recorded as
`skipped: not supported by this engine version` with the engine's message, so building a slice needs no change to the harness.

Where this test sits among the cloud tests, and its status per cloud: [cloud benchmark spec](CLOUD_BENCHMARK_SPEC.md).

## What is measured, and why

| Measure | Why |
|---|---|
| Wall time of the whole answer (the table read page by page): 1 cold run, then p50 and p95 of 3 warm runs | the cost a caller sees; paging is part of it |
| **Correctness of every run**: the engine's table must equal an aggregation the harness computes from OpenSearch over the same data (a paged `composite` aggregation with the case's keys, filter and measures, through the smoke's SigV4 helper) | a fast wrong count is the failure that matters; a mismatch fails the case and the run |
| Rows the case matches (OpenSearch `_count` of its filter), groups returned | what the fold had to read, and what came back |
| Took time of the reference aggregation | a floor for "what OpenSearch itself needs" |
| **Not measured**: engine heap peak and GC, bytes OpenSearch read, OpenSearch's took time for the engine's own searches | the harness does not read them; the results file says `null`, the page says "not measured" |

## Data and scales

The scales are the `scale_rows` of the workflow: **1,000,000, 10,000,000 and 100,000,000** generated rows (the harness caps nothing; this page says which scales
were measured, none yet). The loaded Horse type of the tutorial has four properties (`name`, `weight`, `maxSpeed`, `distance`) and none with 10,000 or
1,000,000 values or a skewed one, so **the harness adds its own keys**. It registers the ontology `DragonsAggBench` (Dragons, Horse with more properties) over the
same indices and loads `scale_rows` rows through the engine's CSV route, ids from 1,000,000,000 (above the preceding load's ids with `--load-rows`: the next multiple of 1,000,000,000 above its last id; own row count `agg_rows`):

| Key | Distinct values | Shape | How it is made |
|---|--:|---|---|
| `k10` | 10 | uniform | `(row * 1000003) mod 10` |
| `k1k` | 1,000 | uniform | `(row * 1000003) mod 1000` |
| `k10k` | 10,000 | uniform | `(row * 1000003) mod 10000` |
| `k1m` | 1,000,000 | uniform | `(row * 1000003) mod 1000000`: at 1,000,000 rows, one group per row |
| `kskew` | 1,000 | skewed | `floor(1000 * u^3)`, `u` a hash of the row in [0, 1): value 0 holds about 10% of the rows |
| `v` | 10,007 | the measure | `(row * 7919) mod 10007`, for `sum`, `avg`, `min`, `max` |

For the hop cases each row also gets one `Own` edge (a Person owns it) and one `OriginatedIn` edge (to a Kingdom); **edges are loaded only up to 10,000,000 rows**, so the
hop cases are `skipped: not measured` at 100,000,000. By default (`--scope bench`) every query keeps only these rows with `WHERE h.k10 >= 0`, because the Horse index also
holds the run's own bulk rows (no keys): the scale is then exactly `scale_rows`. **Calibration before any case:** the rows with `k10` must equal `--rows`, and each
key's distinct count read back from OpenSearch must be within 5% of its design (a key that was not indexed with its values ends the run, exit 1). The load speed and the
largest group's share of each key go into the results. The engine's CSV load writes every value as a JSON string, so **the harness maps the keys as `integer` in the `horse` index before its first row**
(without that OpenSearch makes them `text` and refuses to aggregate them); the calibration's reads are also tried once before the load. A run without the tutorial's rows
gets 100 Persons and 8 Kingdoms, so the edges have ends. The Horse index grows by `scale_rows` documents: at 100,000,000 rows read
[SIZING_1TB](SIZING_1TB.md) before dispatching.

## Cases

| Case | Slice | What it shows |
|---|---|---|
| `count/all`, `count/filter` | 1 | `count(*)` of one node, and with a selective filter (`k1k < 10`, 1% of the rows) |
| `count/k10`, `k1k`, `k10k`, `kskew` | 1 | count grouped by each key: 10, 1,000, 10,000 uniform groups and 1,000 skewed ones |
| `count/filter-k10` | 1 | grouped and filtered together |
| `count/k1m-limit` | 1 | 1,000,000 groups **must hit `maxGroups`** (default 10,000) and return the **flagged partial result** the owner chose: the answer must say what was cut, never be silent. Passes only if flagged, at most `maxGroups` groups, each a real group with a count not above its true count (whether the returned counts were exact is recorded). An unflagged answer, or a flag on a case that fits, fails |
| `count/hop1`, `count/hop2` | 1 | the fold over 1 hop (Person-Own->Horse) and 2 hops (then OriginatedIn->Kingdom), grouped by `k10` |
| `compare/hop1-paths`, `hop2-paths` | 1 | reading the same rows with the `paths` cursor (what a client does today): rows read must equal the matching rows |
| `compare/hop1-projection`, `hop2-projection` | 1 | saving the rows as a projection, then one aggregate over them (time = write + aggregate); the rows saved must equal the matching rows, the aggregate's groups are not compared |
| `count/topn-kskew`, `topn-k1k` | 1 | `ORDER BY n DESC LIMIT 10` (checked by the best counts, so ties may pick any group) |
| `count/paged-k10k` | 1 | a 10,000-group table read in pages of 1,000 |
| `pushdown/k10`, `k1k`, `k10k` | 2 | the same queries once the pushdown answers them |
| `fold/k10`, `k1k`, `k10k` | 2 | the same counts as `count(DISTINCT h.id)`, which is never pushed down (design 4.3), so it is the fold with the same answer: pushdown against fold at 10, 1,000 and 10,000 groups |
| `sum/`, `avg/`, `min/`, `max/` of `v` by `k10`, `k1k`, `k10k`; `sum/all` | 3 | the measures grouped and whole |
| `distinct/k1k-by-k10` | 3 | `count(DISTINCT h.k1k)` per `k10` |

## How to run

The workflow **AWS engine on EC2** has the input `agg_bench` (boolean, default false). With it on, and only after a normal run that passed (and after the slice
test, if that is on too), the instance runs `agg_bench.py --rows <scale_rows>` against the engine it started, and writes the key `agg_bench` into `results.json`.
`scale_rows` is both the smoke's bulk load and the benchmark's scale. The report [aws.html](aws.html) shows an "Aggregation" row per case when the committed
result file has the key; files without it render as before. Locally: `python3 docs/deploy/aws/smoke/agg_bench.py --list`, or with `--local-opensearch` and `--fuse`
against a Docker engine.

### On Google Cloud

`AGG_BENCH=1 ./gke.sh run` ([runbook](../deploy/gcp/smoke/README.md#aggregation-benchmark)) runs the same `agg_bench.py`, unchanged, in the client pod after the smoke
checks and the fraud showcase passed, with `AGG_ROWS` rows (default: `BULK_ROWS`) and ids above the load's. A small wrapper, `run_agg.py`, only adds the OpenSearch
password. The key `agg_bench` goes into the same `results.json`; [gcp.html](gcp.html) shows a tile, a chart and the table rows when a committed file has it. **Not run on
Google Cloud yet:** no time, cost or answer has been recorded there. The setup differs from AWS (one self-managed OpenSearch node, engine heap 2g), so the two will not rank the clouds.

## Expected run time and cost (estimates, not measured)

**Load, measured once** (AWS, 2026-12-29, 10,000,000 rows with both edges, one request at a time): **2,470.2 s**, about 41 minutes. The first estimate here was 6 minutes, up to
three times that with the edges. The run's "4,048 rows/s" divided the Horse rows by the time of the Horse rows *and* the edges: 10,000,000 rows and 20,000,000 edge rows were sent, and
an edge is stored as two documents, so 50,000,000 documents went in, about 20,200 a second (derived). The smoke's 45,162 rows/s in the same run is Horse rows only. The edges cost
the most: in a local run of 500,000 rows (laptop, OpenSearch 2.19.7, one run) Horse took 9.6 s, `Own` 51.4 s and `OriginatedIn` 25.5 s. The engine also reads each edge's
two ends back to copy their fields. The request size (250,000 rows) is the smoke's, so it is not the cause. `load_parts` in the results now has each part's own seconds.
By rows alone (not measured), 1M rows would take about 4 minutes; 100M loads no edges. Parallel load requests are not used: engines up to 0.22.0 fail on them, or store wrong dates, when rows hold dates, as the edges do
([KNOWN_ISSUES](../revival/KNOWN_ISSUES.md) Q107).

The cases then run 4 times each, and the grouped
ones read every row: estimated minutes at 1M, up to a few hours at 100M. **AWS cost: not measured**; it is the run's hours times the instance and domain rates of the
run, which the run does not read.

## The first AWS runs (2026-12-29)

The first stopped on a file that was not shipped to the instance (fixed). The second loaded its 10,000,000 rows and failed the calibration: "None distinct values read" for every key.
Reproduced with 20,000 rows on a local OpenSearch 2.19.7 and engine, where the same harness gave the same message, and fixed:

| Found | Effect at 10,000,000 rows | Fixed by |
|---|---|---|
| The keys were `text`: OpenSearch answered the aggregation HTTP 400, and the harness turned that into `None` | the calibration failed after the load | keys mapped before the load; every refused read is reported with its status |
| No Person and no Kingdom in the index (the EC2 run loads no tutorial rows) | all 6 hop cases would have failed | the harness loads them when missing |
| The engine's `maxNodes` was sized to `scale_rows` only, and `maxFrontier` and `maxEdgesPerNode` were the image's own (1,000,000 and 100,000) | the hop cases would have been cut short or refused | `smoke.sh` sizes them to the benchmark's rows too |
| Saved rows were counted in `projection_dragons`, but the engine writes this ontology's to `projection_dragonsaggbench`; the count was also never passed to the check | both projection cases would have failed | the right index and count; the cleanup deletes that index |

After the fixes all 37 cases of slices 1 to 3 passed locally at 20,000 rows, with the budgets in the same proportion to the rows as on AWS. **Not covered by that:** the run's own scale, OpenSearch 3.9,
signed calls and the role's permissions.

## Run sequence

1. After slice 1 merges: run `count` at **1M**, then **10M** (the whole slice-1 table; slices 2 and 3 show as skipped).
2. After slices 2 and 3: the full matrix at 1M and 10M, then 100M for the cases that fit (no hops).
3. **Each AWS run only on the owner's explicit word.** Two were started on 2026-12-29; no case has run on AWS yet.
4. A person checks the `agg_bench` key, commits the result file, and fills the "measured" column of this page.
