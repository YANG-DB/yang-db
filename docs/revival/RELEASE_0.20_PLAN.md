# Release 0.20.0 plan: a proposal for the owner to decide on

Status: **proposal, 2026-12-23**. Nothing here is decided. Every cost is an **estimate** from the project's own
calibration ([EFFICIENCY.md](agents/EFFICIENCY.md)), not a measurement; where a number was never measured the text says
"not measured". Sources: the 0.20.0 row and the open items of the [ROADMAP](ROADMAP.md), the open entries of
[KNOWN_ISSUES](KNOWN_ISSUES.md), the [0.19.0 notes](../releases/v0.19.0.md), the
[projection timing](../benchmarks/PROJECTION_TIMING.md) and the [1 TB sizing](../benchmarks/SIZING_1TB.md). The lane
and budget rules come from the [week plan](agents/WEEK_PLAN.md) (at most 3 agents at once, a report at 1.2x the plan).

**Changed 2026-12-25 (owner decision).** F35.3b PR B and C ("a cursor continues on another engine task") and the research
item "split one projection into slices across engines" are **moved out of 0.20.0 into 0.21.0** (see
[RELEASE_0.21_PLAN](RELEASE_0.21_PLAN.md)). Sections 2 to 4 below still list them for the record, marked **moved to
0.21.0**, and the totals in section 4 were reduced by exactly what this plan states for them (5 units, $50, range
$37-75, 1.6 hours for F35.3b; the optional slicing prototype was never in the 45 units). The F35.4b guide is written
and stays; its verification run needs PR B and C, so it moves with them. The OpenTelemetry step 1 stays in 0.20.0 for
now (decision pending); it was sequenced after F35.3b because both touch `fuse-service`, and that constraint is gone.

## 1. Theme proposal

**"Prove and operate what 0.19.0 shipped (cursors that survive a restart, OpenTelemetry, faster projection writes,
bigger AWS runs), and open the semantic layer with SPARQL and class hierarchies."**

Why:
- 0.19.0 shipped much that was **verified by tests only**: variable-length paths, the MCP HTTP transport, the Q70
  fix and anything behind a load balancer were not run on AWS; the `maxPaths` default and the MCP-over-HTTP
  heap were not measured (see the 0.19.0 notes). Before more features pile on, the next release should turn those
  claims into measurements or fix them.
- The roadmap row for 0.20.0 holds about **65 units** (about $405, about 11 days at the last release's pace). That is
  more than 0.19.0 and it mixes three kinds of work (semantic layer, operations, a multi-day AWS run). The
  recommended cut keeps the parts that share code and evidence, and moves the heaviest new-territory parts (F48,
  F49, F51.3, the 1 TB run) to a **0.21.0 "business entities and scale"** release. The owner moved them to 0.20.0 on
  2026-12-22; this is a request to reconsider with the arithmetic in section 4.

## 2. Candidates

**How the numbers are built** (all from EFFICIENCY.md, section 2; labelled estimates):
- Units: small 1, small to medium 2, medium 3, medium to large 5, large 8, plus 2 for the release.
- Rate: **$5.5 per unit** for work on code the project knows or mixed Opus and Sonnet work, **$10 per unit** for
  new territory (the doc's own "$5-6" and "$10" rates), **$3 per unit** for pure Sonnet pattern work (half the $5.5
  rate, following the price table: Sonnet $2 / $10 against Opus $4 / $20; my rounding, not a measured rate).
- Range: x0.75 to x1.5 of the base, the spread EFFICIENCY.md uses for its planned releases.
- Active hours: 0.32 hours per unit (the all-time average in the calibration table; the windows ran 0.23 to 0.42).
- AWS cost of a run is **not measured** anywhere in the project and is not in these numbers.

"AWS" below means: needs a real AWS account, so the owner's explicit word and an approval click for each run. No
agent runs anything on AWS on this plan's authority. Models: **O** Opus (engine, planner, executors, anything that
changes query answers), **S** Sonnet (docs, patterns, tests to a spec), **H** Haiku (watching, inventories). Fable
is not used; it needs a question to the owner first.

### 2a. Hardening and evidence (the 0.19.0 loose ends)

| Id | What the user gets | Units | Models | Base cost (range) | Hours | Depends on | Risk | AWS | Rec. |
|---|---|---|---|---|---|---|---|---|---|
| Q-fix bundle: Q68 (1), Q73 (1), Q72 (2), Q71 (1), Q65 (1), Q62 (1), Q60 (2) | A bulk read no longer hits `maxNodes` (Q68, after the decision); a `LIMIT` above the search cap is no longer lowered in silence (Q73); an async projection works past the default search size (Q72); a correct heartbeat mapping (Q71); the engine's mappings survive a composable template (Q65); a CSV row that fails is reported (Q62); a saved query with an aggregate can be read back (Q60). Q72, Q71, Q73 were read in the code, not reproduced: reproduce first | 9 | O (S for the tests) | 9 x $5.5 = $50 ($37-74) | 2.9 | Q68 and Q73 need the owner's decisions (section 5) | Q68 and Q73 change answers, so each needs characterization tests first | no | **in** |
| TS1 and AR1: test configs, and the test framework on the production classpath | A slimmer runnable server (AR1: a `test` scope, check the jar list before and after); documented test configs (TS1) | 2 | S | 2 x $3 = $6 ($4-9) | 0.6 | none | low | no | **in** |
| Stale-claims sweep: the ECS / ALB / NAT "planned for 0.17.x" line in the AWS guide, the `opensearch.ssl.truststore.*` "planned, not built" line, the PROJECT.md "any clause other than the first MATCH" line | Docs that say what is true today. Each claim is checked against the engine first (Haiku inventory), then reworded; none of the three is built. A truststore key is not built here unless the owner asks | 1 | H then S | $3 ($2-5) | 0.3 | none | the PROJECT.md clause line may be stale or right: check, do not assume | no | **in** |
| Recorded e2e answers and preview images for the IMDb, LDBC and fraud pages | The three showcase pages show real answers and images, not illustrations | 2 | S (H watches the run) | 2 x $3 = $6 ($4-9) | 0.6 | a running local engine (the Docker container has one writer: do not overlap with another lane's run) | low | no | **in** |
| `maxPaths` always-on cost, measured locally | Whether the default of 100,000 is right: today "not measured". Local data only (Dragons, LDBC SF0.1); a large-graph figure needs AWS and is added in the AWS session | 2 | O | 2 x $5.5 = $11 ($8-17) | 0.6 | a running engine | the local data is small, so the result may say little | no (large graph: yes) | **in** |
| MCP HTTP: try the fallback with a real client | The 0.19.0 notes say the fallback "has not been tried with a real client". A real-client check, written up. The 2026-07-28 stateless revision is **not** in this item | 1 | S | $3 ($2-5) | 0.3 | none | the client may expose gaps that need work: then size again | no | **in** |
| MCP stateless revision (2026-07-28) | Newer MCP clients without a handshake | 2 | S | 2 x $3 = $6 ($4-9) | 0.6 | none | the spec moves | no | **out** (wait for a client that needs it) |
| Research: split one projection into disjoint slices run on several engines | An answer, with numbers, to: can one large index projection be split into N disjoint slices, run in parallel on several YANG-DB engines, and produce the same target index faster, in proportion to N, until a measured limit? Why: on the local single node ([PROJECTION_TIMING](../benchmarks/PROJECTION_TIMING.md) and parallel bulks #535) the scan write phase was 61% of the time, and 4 bulks in flight made a scan about 1.9x and a traversal about 1.4x faster; a cursor lives on the engine that created it, so one projection cannot use a second engine; whether the engine or OpenSearch limits a projection on the real 3-node cluster is not measured. Sub-questions: (1) where is the limit at N=1 on the 3-node domain with parallel bulks (engine read and traversal, or OpenSearch write)? If OpenSearch, slicing does not help. (2) How to slice with no overlap and nothing missed: a plain scan by shard, id range or hash of id; a traversal by slicing the starting nodes (check variable-length paths, `maxPaths` and patterns that revisit nodes); invariant, testable: the union of the slices equals the single projection, row for row. (3) The per-slice overhead (re-plan, re-read of the start nodes). (4) Where slices write: one shared target index from N engines, or N staging indices merged later; projection row ids unique across slices. (5) Coordination: a coordinator creates the slices, tracks progress and failure and gives one combined result; when one slice fails, what happens to the others and to the partial index (ties to F35.3b). (6) Routing: sticky sessions pin a cursor to an engine, so slices need pinning to different engines: is the unbuilt load-aware router needed, or is one slice per engine address enough? (7) Is it worth it against simply running many unrelated projections at once, which needs no new code? Method: first a local prototype that cuts one plain scan into N id-range slices run as N concurrent projections against one local node (tests sub-question 2 and the equality invariant with no new engine code); then the AWS window already in the plan: 3-node domain, N = 1, 2, 3 engines, 10M rows, scan and traversal, medians of 3, recording read, engine and write time per slice with the #533 timers. Hypotheses, written before measuring: **H1** a scan scales to about 2 engines, then OpenSearch limits it; **H2** a traversal scales further than a scan, since less of its time is writing; **H3** slicing a traversal by starting node gives the same rows for simple patterns but not for patterns that revisit nodes. Done when: the equality invariant is tested, the speed-up per N is measured with its limit named, and the recommendation is one of: build slicing, build only a "run these N projections at once" helper, or do nothing | 2 (local prototype; optional, not in the 45) | O | 2 x $5.5 = $11 ($8-17) (estimate) | 0.6 | the AWS window (item "10M rerun and a 100M-row run") for the N = 1, 2, 3 runs; parallel bulks merged (#535) and the #533 timers | the local prototype may say little about the cluster; patterns that revisit nodes may break the equality invariant | **yes** for the N = 1, 2, 3 runs: the owner's explicit word and an approval click for each | **moved to 0.21.0** (owner, 2026-12-25) |

### 2b. Operations and scale

| Id | What the user gets | Units | Models | Base cost (range) | Hours | Depends on | Risk | AWS | Rec. |
|---|---|---|---|---|---|---|---|---|---|
| Parallel bulk writes in the projection (PR in flight) | A faster projection: the benchmark measured 2.5 times the throughput with 4 bulks in flight against 1, **without the engine**; with the engine: not measured. Needs a cap on bulks in flight, a retry of a refused bulk, progress and errors right when bulks finish out of order | 3 | O | 3 x $5.5 = $16.5 ($12-25) | 1.0 | none; part of it may be spent already | out-of-order progress and error reporting | no (the effect at scale: in the AWS session) | **in** |
| F35.3b PR B and C: a cursor continues after a restart | A cursor that was open before a restart (or on another engine task) continues on the same Point in Time, skipping rows already returned; an owner-and-heartbeat lease so another task can take it over. Today it answers 409 and needs sticky sessions | 5 | O | 5 x $10 = $50 ($37-75) | 1.6 | Q60 (an `Agg` plan can't be read back); PR A is merged (#433) | the hardest item: Point-in-Time expiry, the lease, two tasks racing (the cursor-id race is unverified) | no for the engine work (two engines locally); the no-sticky check is in F35.4b | **moved to 0.21.0** (owner, 2026-12-25) |
| F35.4b The AWS blueprint without sticky sessions | A load-balancer setup and guide that need no stickiness | 1 | S | $3 ($2-5) | 0.3 | F35.3b | the guide is only trusted after a run | **yes** for the verification run | docs done; the verification run **moves to 0.21.0** with F35.3b PR B and C |
| OpenTelemetry, step 1 (OTel-1) | Traces for a query (request, plan, each OpenSearch call, cursor page) and the metrics as OTLP, one collector to CloudWatch, X-Ray or any backend. Off by default; no query text or row values by default | 3 | O | 3 x $10 = $30 ($22-45) | 1.0 | none | new dependency; the cost per request is **not measured**; open questions: SDK in code against the Java agent, span names, sampling | no (the collector works locally; the AWS sidecar is documented only) | **in** |
| 10M rerun and a 100M-row run on the 3-node domain | A measured answer for the Q70 fix at 10,000,000 rows (not rerun after the fix), the first 100M figure, bytes per row at that scale (SIZING_1TB open question 2), and the AWS legs of the items above: parallel bulks, variable-length paths, MCP behind a balancer, no-sticky cursors | 2 (agent side) | S (H watches) | 2 x $3 = $6 ($4-9) plus the AWS bill, **not measured** | 0.6 | parallel bulks, Q68 and Q73 decided and merged | the 10M runs earlier loaded at 21,997, 13,820 and 24,550 rows per second on the same shape, cause unknown, so a single number proves little | **yes**: one standing-domain window, owner's word and approval clicks | **decide**, recommend **in** |
| Terraform part 2 for the 1 TB run (engines, loaders, internal load balancer, SSM workflow) | The test harness for the 1 TB shape. Part 1 was never applied | 3 | S | 3 x $3 = $9 ($7-14) | 1.0 | none to write; validating it needs AWS | unapplied infrastructure code is untested code | **yes** to apply | **out** (with the run, to 0.21.0) |
| The 1 TB multi-node, multi-engine run | Evidence at 1 TB on 9 data nodes and 3 engines | 2 (agent side) | S (H watches) | 2 x $3 = $6 plus the AWS bill, **not measured** | 0.6 | Terraform part 2, the 100M figure, a decision on the 12 open questions in the sizing doc | the load alone is arithmetic 89 to 159 hours at the 10M-run rates (7.9 billion rows; the sizing doc says arithmetic, not a forecast), so days of calendar and an open-ended bill | **yes** | **out** (0.21.0, after the 100M figure); if the owner insists, a 1% to 10% slice only |
| Load-aware router | Routing by node load | not sized | O | n/a | n/a | the 100M run showing least outstanding requests is not enough | not built | yes | **out** until measured |

### 2c. Semantic layer and showcases

| Id | What the user gets | Units | Models | Base cost (range) | Hours | Depends on | Risk | AWS | Rec. |
|---|---|---|---|---|---|---|---|---|---|
| F45 SPARQL that standard tools can use | Fix the open SPARQL projection bullet of Q36, a coverage table, `CONSTRUCT` and `ASK`, and a W3C SPARQL 1.1 Protocol endpoint (content negotiation, standard result formats) so RDF clients can connect | 3 | O | 3 x $10 = $30 ($22-45) (the endpoint is new for the codebase, so the new-territory rate) | 1.0 | Q36 projection first | scope creep: the coverage table sets the line; the protocol part may need splitting | no | **in** |
| F47 Class and property hierarchies at query time | A type in a pattern expands to the union of its subtypes (`rdfs:subClassOf`, `rdfs:subPropertyOf`) as Ontop does for RDFS / OWL 2 QL | 3 | O | 3 x $5.5 = $16.5 ($12-25) | 1.0 | first check what `OWLToOntologyTransformer` keeps today; builds on the label union of Q5 | changes query answers; a deep hierarchy makes a wide union (cost not measured) | no | **in** |
| F48 R2RML / RML import, RDF export | Existing standard mappings imported into F21 mappings; the mapped graph exported as N-Triples or Turtle | 3 | O for import, S for export | 3 x $5.5 = $16.5 ($12-25) | 1.0 | F45 and F47 (shared RDF code) | the import covers a subset of R2RML: the subset needs a written line | no | **decide**, recommend **out** (0.21.0) |
| F49 Constraints in mappings that the planner uses | Unique keys, foreign keys, not-null and cardinality on mapped indices; the planner drops redundant joins | 5 | O | 5 x $10 = $50 ($37-75) | 1.6 | a design note first | new territory; changes plans and so answers | no | **out** (design note only in 0.20.0 if the owner wants; 0.21.0 build) |
| F51.3 Entities and relationships materialized with OpenSearch transforms (with F38) | A business entity or derived relationship kept in an entity-centric index, refreshed on a schedule, mapped like any index | 5 | O | 5 x $10 = $50 ($37-75) | 1.6 | a design note; F38 spike | new territory; stable ids, freshness, the transform's lifecycle | no (local; a managed-domain check is optional) | **out** (0.21.0) |
| OTel-2 S2 on spans: `Service` and `calls` derived from spans | The OpenTelemetry showcase with derived entities | 2 | S | 2 x $3 = $6 ($4-9) | 0.6 | F51.3 | none beyond F51.3 | no | **out** with F51.3 |
| S6 ICIJ Offshore Leaks | A showcase on investigation graphs: shared officers, shared addresses, fuzzy-name start points | 3 | S (the S3 to S5 pattern) | 3 x $3 = $9 ($7-14) | 1.0 | none | ODbL needs attribution; the data names real people, so the page avoids featuring private individuals | no | **in** |
| S7 with vectors, and the MCP embedding | The OpenAlex questions with vector start points, asked through MCP; a model that embeds the question next to the server (the Bedrock provider exists since #432) | 3 | O for the design check, S for the loader and page | 3 x $5.5 = $16.5 ($12-25) | 1.0 | [MCP_EMBEDDING_NEXT.md](MCP_EMBEDDING_NEXT.md) (design only, nothing built) | which provider by default; embedding cost per request not measured | no for an open local model; **yes** if the Bedrock path is run | **in** (local model); Bedrock run **decide** |
| JWT / OIDC authentication | Authentication without a gateway | 8 | O | 8 x $10 = $80 ($60-120) | 2.6 | an owner decision on the need | not built; large | no | **out** until someone needs it |

Not carried: Q59 and Q54 (a dropped connection, cause not found) stay open and out until they recur with a log; Q36,
Q41 to Q43 and Q45 (open Cypher gaps, the JMX default) are not sized here: **decide** whether any joins the Q-fix bundle
(one unit each is the usual size for a refusal fix, my guess).

## 3. Waves, order and parallelism

Three lanes at most, as in the week plan: **A** Engine (Opus), **B** gates, CI, service edges and AWS runs, **C**
docs, showcases, release. The Docker container has one writer: lanes take turns when a run needs it, or use the
lane ports in the week plan.

| Wave | Lane A (Opus, engine) | Lane B | Lane C (Sonnet, docs) |
|---|---|---|---|
| **1** (days 1-3) | Q-fix bundle (Q60 first), then finish the parallel bulk writes | TS1, AR1; `maxPaths` local measurement; MCP HTTP real-client check | stale-claims sweep; recorded answers and previews for IMDb, LDBC and fraud (needs the engine: take turns with B) |
| **2** (days 3-6) | ~~F35.3b PR B, then PR C~~ (moved to 0.21.0) | OpenTelemetry step 1; then F45 (Q36 projection first) | S6, then S7 with vectors |
| **3** (days 5-8) | F35.4b docs; then F47 | F45 finish; the optional **AWS session** (after the engine fixes and the parallel bulk merge are on main, with the owner's word) | S7 finish; release prep notes |
| **4** (days 8-10) | self-audit and fixes | release gate: full build, Docker e2e, coverage delta | release prep (poms, notes, site, timeline), the release itself, post-release PR |
| **After the AWS window** | ~~Research: split one projection into slices~~ (moved to 0.21.0) | ~~N = 1, 2, 3 engine runs~~ (moved to 0.21.0) | |

Formerly lane A's F35.3b and lane B's OpenTelemetry both touched `fuse-service`; with F35.3b moved to 0.21.0 that
constraint is gone (the OpenTelemetry decision is pending). F45 and F47
share RDF and OWL code: F47 starts after F45's translator work merges. The AWS session is one window: domain up,
all AWS checks in one go, domain down, to share the unmeasured cost.

## 4. Total cost and calendar

| Scope | Units | Base cost | Range | Active hours (0.32 per unit; windows 0.23 to 0.42) |
|---|---|---|---|---|
| **Recommended "in"** (sections 2a to 2c, plus the 10M and 100M session as agent work, plus 2 release units) | 40 | **$212** | **$160-319** | **~12.4** (range: re-estimate) |
| The whole roadmap row for 0.20.0 as the owner set it (the "in" set plus F48, F49, F51.3, OTel-2, Terraform part 2, the 1 TB run agent side) | 60 | $355 | $267-533 | ~19.4 |

The slicing research prototype (local, 2 units, $11, range $8-17, estimate) was optional and never in the totals; it moved
to 0.21.0 with the research item.

**What changed on 2026-12-25:** the table above had 45 units, $262, range $197-394, about 14 hours and, for the whole
roadmap row, 65 units, $405, range $304-608, about 21 hours. F35.3b PR B and C (5 units, $50, range $37-75, 1.6
hours, as the plan states) were subtracted; range ends were subtracted end to end (low from low, high from high), and
the hours range of the recommended scope is not recomputed (re-estimate). Dependent figures below (cap, report line,
calendar) were not redone: re-derive them when the owner confirms the scope.

Arithmetic for the recommended scope: Q-fix 50 + TS1/AR1 6 + stale sweep 3 + recordings 6 + `maxPaths` 11 + MCP 3 +
parallel bulks 16.5 + ~~F35.3b 50 (moved to 0.21.0)~~ + F35.4b 3 + OpenTelemetry 30 + AWS agent side 6 + F45 30 + F47 16.5 + S6 9 + S7 16.5 +
release 2 x $3 = ~~$262.5~~ **$212.5** after the move. Not in these numbers: the owner's review time, the AWS bill (not measured), CI minutes
(free for this public repository), and the 1 TB run.

**Calendar, derived, not invented.** The last window measured with the cost tool, 2026-12-18 to 2026-12-23 (0.18.1 and 0.19.0), cost
$224.12 over 6 days, about $37 a day, with 3 lanes (the tool reports 84 calls of a model it does not price, so this is a lower bound; subagents were
$183). At that pace:
- base $262 (before the move): about 7 days; range $197-394: about 5 to 11 days. For $212 and the new range: re-estimate.
- **Proposed release date:** start day plus 10 days (between the base and the high end, because AWS approval waits
  and review are not in the cost). If the owner decides on 2026-12-24, that is **2027-01-03**; every day of delay in the decision moves it by a day.
- With the full roadmap row ($405 base, about 11 days, range 8 to 16): 2027-01-08 or later, and still without the 1 TB
  load, which alone is days of waiting.
- The week plan's rule applies: at 1.2x of the plan (about $315) the lead cuts from the bottom of the list below.

**Cut list if cost runs over (first to go):** S7 vectors (Bedrock run), S6, the `maxPaths` local measurement, F47, then
F45's protocol endpoint (keep the coverage table and `CONSTRUCT`/`ASK`).

## 5. Decisions for the owner

1. **Scope.** The recommended cut (about 40 units after the F35.3b move) against the roadmap row (60 units). Note: this item proposes the name 0.21.0 "business entities and scale" for F48 and the others; the owner has since named 0.21.0 for the multi-engine work, so the 1 TB run and the rest need another release name: open. **Recommend the cut**: F48,
   F49, F51.3, OTel-2, Terraform part 2 and the 1 TB run become 0.21.0 "business entities and scale".
2. **Q68** (nodes counted across a whole cursor). **Recommend** counting per page for a scan with no anchor, one
   type and no hop (the cap exists for hops through huge fan-outs), and keeping the cursor-wide count for anything
   with a hop. The row cap (`maxRows`) still bounds the read.
3. **Q73** (a `LIMIT` above `opensearch.max_search_size` is lowered in silence). **Recommend** returning the rows
   with `truncated` set, as Q69 does, over refusing: it keeps existing clients working and states the fact.
4. **One AWS session** after the engine fixes and the parallel bulk merge: the 10M rerun, the 100M run, the no-sticky
   cursor check, variable-length paths and MCP HTTP behind a real balancer. **Recommend yes**, as one standing-domain
   window, with a budget and a dead-man timer. Each run still needs the owner's word and an approval click.
5. **The 1 TB run.** **Recommend 0.21.0**, after the 100M figure and after the 12 open questions in the sizing doc
   (region, quotas, vertices only or edges, keep the index) are answered. The load is arithmetic 89 to 159 hours.
6. **OpenTelemetry design.** **Recommend** the OpenTelemetry SDK with explicit spans (not the Java agent), OTLP export off
   by default, no query text or row values, head sampling configurable; the per-request cost is measured locally
   before it is called cheap.
7. **JWT / OIDC.** **Recommend** out, and keep saying so in the docs (the limit is named on the site); ask whether anyone
   needs it. SigV4 to the domain and a gateway in front are today's answers.
8. **Truststore key** (`opensearch.ssl.truststore.*`, "planned, not built"). **Recommend** reword to "not built, not
   planned"; build it (small) only if a self-managed-cluster user asks.
9. **Other open Cypher gaps** (Q41 to Q43): any in 0.20.0? **Recommend** no; they are refusals, not wrong answers.
10. **Budget and date.** **Recommend** a $300 cap (about 1.15x the base) with a report at $315, and the release date
    from section 4.
11. **Research: split one projection into disjoint slices run on several engines.** **Moved to 0.21.0 (owner, 2026-12-25).** Earlier text: decide after the AWS window. The
    local prototype (about 2 units, estimate $11) can run before it; the N = 1, 2, 3 runs use the AWS session already
    in the plan, with the owner's word and an approval click each.

## 6. Risks

- **The estimates are not measurements.** The calibration table ends at 0.15.0 and no row exists for 0.16.0 to
  0.19.0: hours per unit and the 0.19.0 units delivered are **not computed**. The measured $224 for 6 days is one data
  point and excludes unpriced calls.
- **F35.3b was the largest single risk** (moved to 0.21.0; 5 units, new-territory rate): replay on the same Point in Time, its
  expiry, a lease and two tasks racing. It starts after Q60; if it overruns 1.5x it reports blocked and the lead
  decides between finishing, splitting (PR B alone) and cutting.
- **AWS is gated and unmeasured.** The session needs the owner's word and clicks each time; the bill is not
  measured; the three earlier 10M runs varied by almost a factor of 2 for an unknown cause, so one 10M or 100M
  run does not settle a question.
- **Query-answer changes** (F45, F47, Q68, Q73) can break clients: each ships with characterization tests first and a
  line in the release notes.
- **Reading-only issues.** Q71, Q72 and Q73 were read in the code, not reproduced; one may turn out not to be a bug,
  which lowers the bundle.
- **One Docker container, one writer.** Recordings, local measurements and e2e runs queue behind each other; this is the
  most likely cause of lane idling.
- **Holiday calendar and review time** are not in the estimate; the date moves one for one.
- **Scope pressure.** The roadmap row grew as items moved in; the cut list in section 4 is the guard.
