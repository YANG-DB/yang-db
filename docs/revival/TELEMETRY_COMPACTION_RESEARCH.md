# Can compacted telemetry bring YANG-DB closer to ClickHouse?

Status: **research only**, 2026-12-26. Nothing was built or run for this document. Every number is quoted from the
benchmark repository or from our own docs, or is arithmetic on those numbers and marked **derived**. Expected effects
are hypotheses until section 7 is run.

## 1. Answer

**Partly.** Compaction can close the gap for repeated counts, rates and latency summaries. It does little for text
search and raw row reads, and YANG-DB can't use it fully until it can aggregate.

- **Purpose-built indices (option b) are the right form.** Of the 44 benchmark queries, 22 can be answered from five small
  summary indices, and 6 more once a field is extracted from the log text at ingest. The other 16 read or search raw rows.
- **One nested document per trace (option a) is not.** OpenSearch stores each nested span as its own internal document, so
  nesting saves no scanning. A *flat* summary per trace does help, and is one of the five indices.
- **YANG-DB is not in the benchmark, and most of these queries can't be asked of it today.** Cypher `RETURN` refuses `count`,
  `sum`, `min`, `max` and `avg` ([F18](ROADMAP.md) is open). A rollup makes OpenSearch faster; YANG-DB still has to add up
  its rows.
- **The comparison must be fair.** ClickHouse answered from raw tables, and it can keep summary tables too. "Compacted
  OpenSearch beats raw ClickHouse" is a valid result about our pipeline, not about the engines.

**Recommendation:** a small local spike on OpenSearch alone (section 7), before any engine work.

## 2. What the benchmark measures

Source: [Bit-Quill/observability-benchmark](https://github.com/Bit-Quill/observability-benchmark), commit `4273d75`, run
`p1-os39-gen2`. Its README says AWS commissioned the study.

- **Data:** OpenTelemetry logs and spans over 7 days. The largest tier has 1,001,805,104 logs and 1,000,042,527 spans, in
  one index each, with one document per log or span.
- **Systems:** ClickHouse 26.10 on 3 nodes, and Amazon OpenSearch Service 3.9 on 3 data nodes with two engines:
  - **Optimized:** a columnar (Parquet) format. YANG-DB has never been tested on it.
  - **Lucene:** the general-purpose engine, and the closest to what YANG-DB runs on. Its figures below are for
    `or2.4xlarge` nodes.
- **Queries:** 44 scored queries (`Q1` to `Q44`) and a second set of 19 over a container-log table. OpenSearch is queried
  with PPL, not with the query DSL that YANG-DB uses.
- **Already in place:** 6 shards, no replicas, `best_compression`, and an index sort (time then service for logs; service,
  operation then time for spans). The Lucene indices also have the request and query caches off.

Overall medians at the largest tier, first copy of the setup (`M-A`), as geometric means over the queries both systems
completed:

| Pair | Queries | OpenSearch / ClickHouse | OpenSearch faster | No difference | ClickHouse faster |
|---|---|---|---|---|---|
| Optimized / ClickHouse | 42 | 2.27× | 3 | 2 | 37 |
| Lucene / ClickHouse | 31 | 2.91× | 7 | 8 | 16 |

The Lucene average hides two groups. On selective reads it matches or beats ClickHouse. On wide aggregations and joins it
is many times slower: 13 of the 44 queries are not scored for it, because runs failed or answers did not match.

Disk used, primary data only: ClickHouse 193 GB, Optimized 234 GB, Lucene 622 GB.

**What this does not tell us:** anything about YANG-DB, OpenSearch 2.19, the same queries in DSL, or either system with
pre-aggregated data. All four are not measured.

## 3. What YANG-DB has today, and what a rollup needs

The nearest feature is the projection (F22): `cursorType=projection` runs a graph query and saves its rows in
`projection_<ontology>`, to be paged or aggregated later without running the query again.

| A rollup needs | Projection today | Gap |
|---|---|---|
| Group rows into time buckets | One document per result row, no grouping | Full |
| Counts, sums, histograms | The read-back call gives counts, top values and basic numeric stats for one query id; numbers per time bucket are not offered | Large |
| Add only new data | Each run appends rows; ids come from the query and cursor ids, so a new run writes new rows | Full |
| Run on a schedule | No scheduler; the caller starts it and clears old rows | Full |
| A compact layout | Every entity is nested, and an index has one fixed shard | Full |
| Handle a billion rows | 62,794 rows/s for a scan on a laptop ([measured](../benchmarks/PROJECTION_TIMING.md)); about 4.4 hours per billion rows (**derived**; AWS not measured) | Wrong tool for the raw data |
| Send a query to the summary | None: a saved result is read by its query id. Querying it as a graph (F22.4) is open | Full |

- **Saved plans and cursors don't help here.** They save planning again after a restart, not the reading of data.
- **What already works in our favour:** since 0.12.0 an index provider can map an existing index as entities and
  relationships. A rollup is an ordinary index, so a `ServiceMinute` entity or a `Calls` relationship with a count should
  map without engine changes. Not tested on a rollup.
- **The engine adds its own time.** On the tutorial data OpenSearch was only 2–15% of a query's time (ROADMAP 7.12). A
  faster index doesn't shorten the rest, but a rollup also returns far fewer rows to assemble.

Use projections for what they do well: saving the result of one expensive graph query. Build rollups elsewhere.

## 4. The options compared

"Added documents" is **derived** from the benchmark's published cardinalities. Real sizes in bytes are not measured.

| Option | Helps | Added documents | Main cost |
|---|---|---|---|
| **Rollup index per query shape** | Counts, rates, averages, latency percentiles | `logs_minute`: at most 1.2 million (17 services × 7 severity texts × 10,080 minutes), about 0.1% of the logs, before adding dimensions | Fixed dimensions; as fresh as the last run |
| **Flat summary per trace** | Biggest traces, distinct traces, trace filters | About 153 million, 15% of the spans | A trace has to be complete, or be rewritten when late spans arrive |
| **Service-call rollup** | The dependency join (Q42) | Not derivable; small, since there are 19 services with spans | Needs a parent-to-child join, which transforms can't do |
| **One nested document per trace** | Reading one whole trace | About 153 million parents plus 1 billion nested spans, so no fewer than today | A late span rewrites the whole trace; every span filter becomes a nested query |
| **Field extraction at ingest** | Queries that parse the log text | None, but more fields per document | Patterns must be known in advance; old data needs a reindex |
| **Index sort** | Newest-first reads, if the order matches | None | Already used in the benchmark; one order per index; slower writes |
| **Trimmed `_source`, doc values only** | Disk, and reads that return whole rows | None | Dropping `_source` removes reindex and update; YANG-DB's reads need checking |
| **Shard count** | Parallel scans of large indices | None | More requests per query. A small rollup needs one shard |

### OpenSearch's own tools

| Tool | Fit | Facts from the docs |
|---|---|---|
| **Index transform** | **Best fit** | Groups by terms, histogram and date histogram; `sum`, `avg`, `min`, `max`, `value_count`, `percentiles`, `scripted_metric`. Continuous mode recomputes only changed buckets. Writes ordinary documents. Available on Amazon OpenSearch Service from OpenSearch 1.0, which partly answers open question 2 of [MATERIALIZED_GRAPH_VIEWS](MATERIALIZED_GRAPH_VIEWS.md) |
| **Index rollup** | Weaker | Only `sum`, `avg`, `min`, `max`, `value_count`. Searched with `size: 0` only, so YANG-DB can't read it as rows. One query can't mix rollup and raw indices |
| **Star-tree index** | Not on 2.19 | Experimental in 2.19, needs append-only indices, and doesn't support filters on date fields. Every windowed query here has one. Worth a new look on 3.x |

Sources: OpenSearch 2.19 docs for [transforms](https://docs.opensearch.org/2.19/im-plugin/index-transforms/transforms-apis/),
[rollups](https://docs.opensearch.org/2.19/im-plugin/index-rollups/index/) and
[star-tree](https://docs.opensearch.org/2.19/search-plugins/star-tree-index/), and the AWS guide for
[transforms](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/transforms.html).

### Three traps

1. **Windows don't line up with buckets.** The benchmark moves each window by some seconds so that no text repeats, and most
   count queries must match exactly. A one-minute rollup alone would fail its answer check. The fix is to read whole minutes
   from the rollup and the two partial minutes at the ends from raw data, then add them.
2. **Percentiles and distinct counts don't add up.** A stored p95 per minute can't be combined into a p95 per hour. Store
   counts per duration band instead. Bands that grow by 10% should stay inside the benchmark's 10% tolerance
   (**derived**, to be checked). For distinct traces, count trace summaries.
3. **Traces cross window edges.** A trace summary counts all its spans, including those outside the window, so Q9, Q20 and
   Q23 can differ slightly from the raw answer. The size of the difference is not measured.

## 5. Every query, classified

Medians in milliseconds at the largest tier (`M-A`), from the benchmark's results page. "Not scored" means the benchmark
excluded the query for that system, because answers did not match or some runs failed.

| Class | Meaning | Queries | Expected effect on the Lucene engine | Cost |
|---|---|---|---|---|
| **A** | Counts and sums: rollup | 14 | Large on wide windows (Q12, Q15–Q17, Q40, Q41); none on Q7, Q11, Q18, Q22 | Low: few added documents, minutes of lag |
| **B** | Percentiles: rollup with duration bands | 3 | Large on Q19 and Q21, small on Q24 | Low to medium: bands multiply the documents |
| **C** | Per-trace summary | 3 | Large | Medium: about 15% more documents, and a wait for traces to complete |
| **D** | Joins: computed once, in the pipeline | 2 | Largest | Medium: a join job, and the same wait |
| **E** | Fields parsed from text: extract, then roll up | 6 | Large | Medium: ingest CPU, and patterns fixed in advance |
| **F** | Raw rows and text search | 16 | Little or none from compaction | Substring fields add disk |

| Query | Question | ClickHouse | Optimized | Lucene | Class | What helps |
|---|---|---|---|---|---|---|
| Q1 | Checkout spans, 10 min | 16 | 33 | 14 | F | None. Already a selective read |
| Q2 | Newest 100 warnings of a service | 20 | 105 | 21 | F | None. Already a selective read |
| Q3 | Any 10 logs | 23 | 86 | 21 | F | None |
| Q4 | All logs of one trace | 27 | 53 | 15 | F | None needed; nested logs per trace would save little on one id lookup |
| Q5 | Slowest 100 requests of an endpoint | 36 | 123 | 71 | F | Slim index of server spans only, sorted by duration |
| Q6 | Newest 1,000 logs, all fields | 103 | 160 | 8,037 | F | Index sort descending by time, trimmed `_source`; cause of the 8 s not known, profile first |
| Q7 | Errors by service, 1 h | 21 | 43 | 21 | A | `logs_minute`; no gain expected, already at ClickHouse's level |
| Q8 | Top 20 pods by errors, 7 d | 271 | 674 | 55 | A | `logs_pod_5m`; small gain, already faster than ClickHouse |
| Q9 | Biggest traces, 7 d | 4,665 | 14,128 (not scored: failures) | failed | C | `trace_summary`, sorted by span count |
| Q10 | Log rate per pod, 5 min buckets | 22 | 57 | 30 | A | `logs_pod_5m` |
| Q11 | Error timeline, 1 min buckets | 24 | 57 | 21 | A | `logs_minute`; no gain expected |
| Q12 | Log volume by service, 7 d | 804 | 1,023 | 2,055 | A | `logs_minute` |
| Q13 | Apdex per service | 36 | 89 | 79 | A | `spans_minute` with satisfied and tolerating counters |
| Q14 | Error rate by version, 24 h | 113 | 71 | 352 | A | `spans_minute` with version as a dimension |
| Q15 | Severity per service per day, 7 d | 816 | 1,309 | 11,698 (not scored: failures) | A | `logs_minute` |
| Q16 | Daily requests, mean duration, 7 d | 584 | 532 | 3,342 | A | `spans_minute` (count and sum) |
| Q17 | Total and error logs, 7 d | 254 | 482 | 10,288 (not scored: failures) | A | `logs_minute`; first try a plain DSL filter aggregation |
| Q18 | Distinct pods, 15 min | 16 | 45 | 15 | A | `logs_pod_5m`; no gain expected |
| Q19 | p50/p95/p99 by operation, 1 h | 61 | 107 | 338 (not scored: answers) | B | `spans_minute` with a duration histogram |
| Q20 | Distinct traces per service, 1 h | 85 | 371 | 370 (not scored: answers) | C | `trace_summary` with the list of services |
| Q21 | Requests, errors, p95, 6 h | 98 | 120 | 1,322 | B | `spans_minute` with a duration histogram |
| Q22 | Distinct pods with errors, 24 h | 59 | 225 | 22 | A | `logs_pod_5m`; no gain expected |
| Q23 | Distinct traces per day, 7 d | 1,228 | 2,408 | 5,569 | C | `trace_summary` |
| Q24 | Hourly p99 of an endpoint, 7 d | 92 | 199 | 114 | B | `spans_minute` with route as a dimension |
| Q25 | Error rate per namespace, JSON body | 45 | 83 | 4,699 | E | Extract the level at ingest, then `logs_minute` |
| Q26 | Count of a term, 1 h | 21 | 45 | 14 | F | None. Terms can't be listed in advance |
| Q27 | Newest 100 with a common token | 80 | 138 | 332 | F | Index sort descending by time (to test) |
| Q28 | Newest 100 with a phrase | 90 | 61 | 26 | F | None |
| Q29 | Term trend, 24 h | 49 | 153 | 24 | F | None |
| Q30 | Substring count by service, 24 h | 398 | 1,390 | failed | F | `wildcard` or n-gram field |
| Q31 | Regular expression count, 24 h | 692 | 1,292 | failed | F | `wildcard` field (to test) |
| Q32 | Newest 100 with a substring, 7 d | 229 | 71 | failed | F | `wildcard` or n-gram field |
| Q33 | First word of error logs | 25 | 118 | 29 | F | None |
| Q34 | Error logs by first word | 20 | 124 | 106 | E | Extract the first word at ingest |
| Q35 | Access-log status per minute | 74 | 83 | 1,571 | E | Extract status and type at ingest, then `logs_minute` |
| Q36 | Count by level inside the JSON body | 37 | 80 | 4,438 | E | Extract the level at ingest, then `logs_minute` |
| Q37 | Log patterns of a service, 7 d | 373 | 5,074 | failed | E | Pattern id at ingest, then count per pattern |
| Q38 | Access-log latency by path, 7 d | 51,618 | failed | failed | E | Extract method, path, duration at ingest, then a rollup |
| Q39 | One error log per pod | 27 | 89 | 22 (not scored: answers) | F | None |
| Q40 | Busiest pods, one sample row each | 95 | 918 | 35,460 | A | `logs_pod_5m` for the totals, one raw row per pod |
| Q41 | Slow operations of a service, 7 d | 132 | 182 | failed | A | `spans_minute` with a counter over 100 ms |
| Q42 | Service dependency calls, 1 h | 206 | 1,228 | 47,739 (not scored: answers) | D | `service_calls_minute`: caller, callee, count |
| Q43 | Error logs inside checkout requests | 47 | 85 | 1,601 | D | `trace_summary` with route and error-log count per service |
| Q44 | Several terms, 1 h | 22 | 43 | 15 | F | None |

The second set (`W01` to `W19`, one billion container logs) points the same way. Lucene had the lowest median on 16 of the
19 queries. The exceptions are the top 10 namespaces (W10: 672 ms against 101 ms) and rows per hour with a common token
(W11: 875 ms against 407 ms), which are aggregations, and the newest 100 rows with a common token (W15: 1,151 ms against
27 ms). A rollup would answer W10, but not W11 or W15.

### How close could it get?

`Q0`, which fetches 100 timestamps, took 19–21 ms on all three systems, so about 20 ms is the cost of a request in that setup.
A rollup query that reads thousands of small documents should land nearer to that than to today's figures: 2,055 ms for
Q12, 3,342 ms for Q16. That would be below ClickHouse's raw 804 ms and 584 ms. **This is a hypothesis, not a result.**

It needs an hourly level for the 7-day queries. A 7-day query over `logs_minute` can still read up to 1.2 million documents;
the same data per hour is at most about 20,000 (**derived**: 17 services × 7 severity texts × 168 hours). With
summary tables on both sides, expect both near the request cost, and a much smaller difference.

## 6. Minimal pipeline

Start with step 1. Each later step needs its own evidence.

1. **`logs_minute` and `spans_minute`, built by continuous transforms** from the raw indices. No new service to run.
   - `logs_minute`: minute, service, severity; count.
   - `spans_minute`: minute, service, operation, kind, status, duration band; count and duration sum. The band is a number
     added to each span at ingest. Version and route multiply the documents, so measure them before adding them.
   - `logs_pod_5m` is the same idea for pods, in 5-minute buckets.
   - An hourly copy of each, for windows longer than a day.
2. **`trace_summary` and `service_calls_minute`, built by one trace job.** It reads the spans of traces that have been quiet
   for some minutes, and writes one flat document per trace plus the caller-to-callee counts. A transform can't write the
   calls, because it can't join a span to its parent.
3. **Extraction of known fields at ingest** (level, HTTP status, path), then as dimensions in step 1.
4. **Mapping in YANG-DB:** `ServiceMinute` and `Trace` entities and a `Calls` relationship. The query names the summary, so an
   answer never changes silently. The response should say how fresh the summary is.
5. **Engine work, only if the spike passes:** F18 aggregation, so that Cypher can sum over buckets. Automatic routing from a
   raw query to a summary comes last, if at all: it has to handle trap 1.

**Keep the raw indices.** Class F needs them, and so does every summary that has to be rebuilt.

This is F38.2 (weighted edges from events) and F51.3 (materialized entities) applied to telemetry. F51.3 is already in the
[0.22.0 scope](RELEASE_0.22_PLAN.md), so this should feed that work and not start a second track.

## 7. Measurement plan

### Local, in a throwaway container

**Version note:** YANG-DB 0.11 and later run on OpenSearch 3.x; only 0.9 and 0.10 run on 2.19. So OpenSearch 2.19.7 can answer
whether compaction works, but not whether today's YANG-DB benefits. Part 2 needs 3.10.1.

**Part 1: OpenSearch 2.19.7 alone.** One node, a new volume, the generator's smallest tier (10 million logs and 10 million
spans) or a slice of it. The benchmark's Lucene index definitions were written for 3.9 and may need changes for 2.19.

| Measure | How |
|---|---|
| Latency, raw against summary | Same question in DSL both ways: Q12, Q16, Q17, Q21, Q9, Q42. Q7 is the control, where no gain is expected |
| Correctness | Against exact values computed from the raw data, with windows that start mid-minute |
| Write cost | Documents and bytes added; load rate with the transform on and off |
| Build time and freshness | Time for a full build, and from indexing a span to seeing it in the summary |
| Late data | Send spans for an old minute, and check that the bucket is corrected once |
| Nested documents per trace | Q9 and one whole-trace read, to confirm or refute section 4 |

Run with caches off and report the median and p95 of at least 20 runs, as the benchmark does.

**Part 2: YANG-DB `main` on OpenSearch 3.10.1**, only if part 1 passes. Map the summaries, ask for one service's minutes and
for the `Calls` edges, and use `?profile=true` to split OpenSearch time from engine time.

**Pass marks, for the owner to fix before the run.** Proposed, in line with [MATERIALIZED_GRAPH_VIEWS](MATERIALIZED_GRAPH_VIEWS.md):
at least 2× faster on four of the six target queries, summaries under a quarter of the raw size, and every exact query exact.

**Optional:** a local ClickHouse with raw tables and materialized views on the same data. Without it, the local run can't say
anything about ClickHouse.

### Needs AWS (not run, needs the owner's go-ahead)

- Any latency comparable with the benchmark's figures: its node types, three data nodes, 100 million rows or more.
- Whether a continuous transform keeps up with a production load rate, and what it costs the cluster.
- Transforms on Amazon OpenSearch Service with the permissions YANG-DB's role has.
- Whether YANG-DB works at all on the Optimized engine. The benchmark says that engine takes only PPL and SQL, and YANG-DB
  sends query DSL, so it probably doesn't.

## 8. Open questions for the owner

1. **Is the goal "repeated dashboards close to ClickHouse" or "any question close to ClickHouse"?** Compaction serves only the
   first. For the second, the better case for YANG-DB is multi-hop questions, which this benchmark barely covers.
2. **May derived results and the benchmark's figures be published?** [S9](S9_OTEL_ROOT_CAUSE_DEMO.md) left that open, and this
   page quotes them.
3. **Should F18 move up?** Without it, Cypher can read summary rows but can't add them up.
