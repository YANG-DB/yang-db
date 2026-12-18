# S9: incident blast radius and root cause on trace data already in OpenSearch (demo plan)

Status: **draft plan**, 2026-12-12. Nothing here is built or run. Thresholds in §5 are proposals: the maintainer fixes
them before the first run. Target release: **0.18.0** (with the showcase datasets; F2.2 variable-length paths is used
if it has landed, otherwise queries use fixed depths). Companion to [S8](S8_FINANCIAL_GRAPHRAG_DEMO.md), which covers
GraphRAG; this one covers observability.

**The claim to test.** *A team that already keeps its OpenTelemetry traces in OpenSearch can ask dependency,
blast-radius and root-cause-path questions of that data, as it is, with one short query each, where today they
hand-write PPL or DSL with client-side joins, or export the data to another system.*

**Why this case.** Spans are a graph (`ChildOf` by parent span id, `Calls` between services) sitting in the index
Data Prepper or the OTel collector already writes. OpenSearch Trace Analytics shows one trace at a time plus a service
map; what it does not offer (to be verified in step 0, §6) is ad hoc multi-hop questions across many traces.

**What this is not.** A claim that YANG-DB is faster than OpenSearch's own queries or than ClickHouse. Observability
workloads are scan and aggregate heavy, and that is where YANG-DB is weakest today (no aggregation, F18). The claim
is about **what can be asked, and how much code it takes**, with the speed cost measured and published.

## 1. What is built on, and what is new

| Piece | Status |
|---|---|
| S2: ontology `Span`/`Service`/`Trace`, `ChildOf`/`Of`/`In`/`Calls`, loader and five e2e queries on a 2,035-span sample ([examples/otel](https://github.com/YANG-DB/yang-db/tree/main/examples/otel)) | done |
| `shortestPath()` (F2.1), `?profile=true` (F3.1), `subgraph` cursor (F27), traversal budgets (F26), MCP server (F28), search inside Cypher (F34) | done |
| Variable-length paths (F2.2) | planned, 0.18.0 |
| Aggregations in graph queries (F18) | not started: a stated gap |
| Data at scale, planted incidents, a mapping for the OTel-native span fields, comparison harness | **new (this plan)** |

S2 uses Data Prepper's span format (`parentSpanId`, `serviceName`). The generator below writes OTel-native names
(`parent_span_id`, `service_name`, `duration_ns`, `span_attributes.*`), the shape of the AWS OpenTelemetry index
template. The new work includes a second index provider for that shape; showing that the same ontology maps onto both
formats is itself a point of the demo.

## 2. Data: the Improving benchmark generator, with planted incidents

The generator `obgen` in [Bit-Quill/observability-benchmark](https://github.com/Bit-Quill/observability-benchmark)
(Apache-2.0) turns a short capture of the OpenTelemetry Demo into logs and spans of any size. From its published
documentation:

- Deterministic: the same seed gives the same bytes, so a dataset can be regenerated rather than shipped.
- Spans and logs of 19 services; parent links resolve inside each trace; ids are keyed hashes.
- Tiers: XS 10 M spans, S 100 M, M 1 B. Tier M needs a 64+ vCPU host and about 140 GB of disk, so it is out of scope.
- **Scripted incidents with fixed windows** (relative to the dataset end), listed in each manifest:
  INC1 `payment` error burst (40% of its spans fail); INC2 `product-catalog` latency ×6, with every ancestor span
  stretched to match (a documented invariant); INC3 bad `cart` release `3.1.0-r2` (8% errors); INC4 a crash-looping
  `recommendation` pod; INC5 a noisy debug logger on `currency`.
- Checked invariants and a scrubber that removes the capture's identity from the data.

**Why this is good for a graph demo.** The incidents are ground truth: for INC1 we know which spans were made to fail
and, through the parent links, which upstream services and traces were affected. Scoring needs no human labelling.

**What has to be built.** Output is Parquet; OpenSearch needs bulk NDJSON. Either reuse the benchmark's own OpenSearch
loader (it loads these datasets into the service for its tests) or write a small Parquet→bulk converter. Step 1
decides which, after reading the loader.

**Permission and licence (check before use).** The benchmark was commissioned by AWS and performed by Improving.
The code is Apache-2.0, but whether Improving or AWS want derived demos published, and under what wording, is not
something the licence answers. Ask Global IT Services / the benchmark owners before publishing anything derived from
it. The published page must not carry the benchmark's comparative claims (OpenSearch vs ClickHouse), and generated
data stays out of the repo: the repo holds the loader, mapping and a small sample, as S2 does.

**Real data option.** OpenSearch Dashboards' "Sample Observability Logs, Traces, and Metrics" (8,033 spans, 15
services, Apache-2.0) is already what S2 samples from. It is real structure but small and with no planted incidents, so
it serves as the quick-start dataset, not the scored one.

## 3. Ontology (`examples/otel`, extended)

Keep S2's `Span`, `Trace`, `Service`; relationships `ChildOf` (Span→Span), `Of` (Span→Service), `In` (Span→Trace),
`Calls` (Service→Service, derived). Add the properties the incidents need: `status_code`, `duration_ns`, the
`service.version` and pod attributes, `status_message`. Add F46 AI context (descriptions, example questions) so an MCP
agent can write correct queries.

## 4. The queries (within today's limits: one `MATCH`, fixed length unless F2.2 is ready)

| # | Question | Shape |
|---|---|---|
| Q1 | Blast radius: which services sit within 2 hops downstream of `checkout`? | `Service-[Calls*2]->Service` (fixed hops, F2.2 later) |
| Q2 | INC1: which services called a failing `payment` span, directly and two levels up? | error `Span` → `ChildOf` ×1–3 → `Of` Service |
| Q3 | INC1: the full call chain of one failing trace, root to the failing span | trace-scoped ancestor chain, depth 1–5 (fixed per query, or `*1..5`) |
| Q4 | INC2: which ancestors of slow `product-catalog` spans were stretched? | slow `Span` → ancestors; checked against the documented invariant |
| Q5 | INC3: which callers received errors from `cart` release `3.1.0-r2` only? | `service.version` filter + upstream hop |
| Q6 | How are `frontend` and `currency` connected, shortest route? | `shortestPath()` |
| Q7 | Start from a text search on an error message, then expand to the call chain | `search.*` start (F34), then `ChildOf` hops |
| Q8 | Cost of Q2 and Q3 | `?profile=true`: searches, hits, time, planner estimate |
| Q9 | Q2 as an agent question: "who is affected by the payment errors?" | MCP: `get_ontology`, `run_cypher` |
| Q10 | Fan-out safety: a hop through the busiest service, with a budget | F26 `budget`, expect `truncated` or fast failure |
| Q11 | Incident context for an LLM: the affected subgraph of one trace | Q3 as a `subgraph` cursor (F27) |

**Known gaps, stated in the write-up:** no aggregation, so "error rate per service" and percentiles are not
answered (the PPL arm does these better, and the page says so); no variable-length paths before F2.2; a second
`MATCH` is refused; logs are a separate index, so log-to-span joins are out of scope for the first cut.

## 5. Comparison

Arms, same data and questions, scored on incident truth:

| Arm | What it is | Why |
|---|---|---|
| A. Trace Analytics UI | OpenSearch Dashboards' trace view and service map, driven by hand | what most teams have today; qualitative: which questions it can answer at all |
| B. PPL / DSL | hand-written queries, including 3.x PPL joins or subsearch if present, plus client-side joins where needed | the honest competitor on the same engine; the benchmark repo has PPL query styles to learn from |
| C. YANG-DB | Q1–Q11 | the claim |
| D. ClickHouse SQL (optional) | recursive CTE over the same spans, using the benchmark's own ClickHouse schema | what a team that left OpenSearch would write; costs an extra system to stand up |

Tiers: XS (10 M spans) on a single node or Docker if it fits, S (100 M) on a real cluster. Sharing the AWS account
and cluster with the S4 scale test (see [S4_LDBC_SCALE_TEST.md](S4_LDBC_SCALE_TEST.md)) saves cost.

**Measures, with proposed pass lines (fix before running):**

| Measure | Pass line for the claim |
|---|---|
| Correctness against incident truth (Q2–Q5) | C returns exactly the planted affected set; B equals it only with the extra code recorded |
| Query size: lines, round trips, client-side joins | C is one request per question; B's size reported next to it (no numeric line: report) |
| Questions answerable at all in A | table of yes/no per Q1–Q7 |
| p95 latency, XS | C within 3× of B on Q2/Q3, reported otherwise |
| p95 latency, S | reported; a slowdown beyond 10× B is recorded as a limit of the approach |
| OpenSearch operations per query | from `benchmarks/engine` and `?profile=true`; per-hop searches are the known cost |
| Hub safety (Q10) | fails fast or truncates, never degrades the cluster |
| Same ontology on two index formats | Q2 identical on Data Prepper and OTel-native mappings |

Losses are published. Expected: B and D win on anything that scans or aggregates, and possibly on deep chains; C
wins on questions A and B cannot ask in one query.

## 6. Steps

0. **Baseline facts** (small, Haiku, then check): what Trace Analytics and PPL (versions 2.19 and 3.x) can and cannot
   do for multi-hop questions, from the documentation and one live cluster. This sets the honest bar for arm B.
1. Read the benchmark's OpenSearch loader and the generator's output; choose reuse or a converter; confirm parent
   links and the span fields in the OpenSearch template. Record licence and permission answers. *(small–medium)*
2. Second index provider for the OTel-native fields; extend the S2 ontology; load XS; check Q1 on it. *(medium, Sonnet)*
3. Queries Q1–Q11 as e2e checks against the incident ground truth, in `docker/e2e`. *(medium, Sonnet; Opus for any
   engine bug, e.g. an empty `parent_span_id` on a root span must not create an edge)*
4. Arm B queries (PPL/DSL) and the scoring script; arm A write-up; run C on XS. *(medium, Sonnet)*
5. Scale to S on a cluster; measure; run `?profile=true`. If trace-scoped queries are slow, record whether the planner
   scopes by `trace_id` (a likely tuning point). *(medium–large, needs AWS)*
6. Optional arm D. *(medium)*
7. Example page in `docs/tutorial` and `docs/examples/otel`, recorded results, honest write-up. *(small, Sonnet)*
8. ROADMAP, the site's "Where the project is heading", dashboard snapshot and, if connection/permissions change,
   `docs/deploy/aws.md`, in each PR. Tests for each use case touched.

One PR per step 2–4, 7. Nothing merges without the maintainer's say-so.

## 7. Risks

- **Permission:** AWS-commissioned benchmark; reuse and publication need an answer from the owners (§2).
- **Speed at scale:** a search per hop over 100 M spans may be far slower than a PPL scan. The claim is deliberately
  about expressiveness; if the latency gap is large, say so plainly.
- **Mapping:** dotted attribute names (`span_attributes.http.route`) and an empty `parent_span_id` on roots may need
  engine or mapping work; Step 3 may find bugs.
- **Honest competitor:** PPL in 3.x may already answer some of these questions. Step 0 decides how much of the claim
  survives; narrow it if needed rather than pad the queries.
- **Generator-shaped data:** the data is amplified from one short capture, so call-chain shapes are those of one demo
  shop. The page says so, and the quick-start real sample has the same limit.
- **Cost:** scale runs need a cluster; one shared with S4 and S8 keeps it down.

## 8. Open questions for the maintainer

1. Ask the benchmark owners and Global IT Services before using the generator: who asks, and what answer is needed?
2. Pass lines in §5: accept, or change, before any run.
3. Arm D (ClickHouse): in scope, or skip?
4. Scale S (100 M) on a cluster: yes, or XS only for the first release?
5. Wait for F2.2 (0.18.0) or ship the fixed-depth version first?
