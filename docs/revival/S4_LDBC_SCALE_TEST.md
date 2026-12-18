# S4: the case for YANG-DB at scale, tested on LDBC SNB (plan)

Status: **plan**, 2026-12-02. Target release **0.17.0** ([release plan](ROADMAP.md#release-plan-set-2026-12-02)).
Owner: the maintainer. Nothing here is running yet.

**The claim to test.** *For an organisation whose large data already lives in OpenSearch, and that wants to query it
as a graph, YANG-DB is the cheapest practical way to do it.* "Practical" means it answers the queries people actually
run fast enough, stays current with the data, and doesn't add a second system to build and operate.

**How this plan makes that case.** Not by benchmarking YANG-DB alone. The same data, the same queries and the same
AWS account run on YANG-DB and on the alternatives a customer would really consider. The pass and fail thresholds
are fixed **in this document, before any run** (§2). The tests include the workloads where YANG-DB is expected to
lose (§4, D). Everything is published, including the losses. A case built this way survives a sceptical reader; a
case built from YANG-DB's best numbers alone doesn't.

**What this is not.** It is not an audited LDBC result. LDBC's fair use policies limit how results that weren't
audited may be described, so the published pages call these *experiments using LDBC SNB data and queries*, not
"LDBC SNB results". Check the exact wording in the fair use policies on [ldbcouncil.org](https://ldbcouncil.org/)
before publishing.

---

## 1. Who the claim is for, and who it isn't

**For:** teams that already run OpenSearch (or Amazon OpenSearch Service) as a system of record for events, logs,
traces, documents or entities, with hundreds of millions to billions of documents, who want to:

- start from a search ("this account", "posts mentioning X", "spans with this error") and expand a few hops;
- follow relationships with filters, 1 to 3 hops deep, and occasionally a bounded path;
- see new data in graph queries as soon as it's searchable;
- keep one copy of the data, one security model and one cluster to run.

**Not for** (and the tests show it with numbers rather than leaving it out):

- deep or unbounded traversals at interactive speed, graph algorithms over the whole graph (PageRank, communities);
- transactional graph writes (YANG-DB is read-only until F6–F9);
- data that doesn't live in OpenSearch and has no reason to.

The published result is a **decision guide** (§12): where YANG-DB is the cheapest practical option, and where a graph
database is the better buy.

---

## 2. Hypotheses and pass thresholds (fixed before the runs)

All at SF100 (1.7 billion relationships), on the target workloads A–C of §4.

| | Hypothesis | Passes when | Measured by |
|---|---|---|---|
| H1 | **Fast enough** | p95 ≤ 1 s for at least 80% of the queries in workloads A and B, at 16 concurrent clients | §7 latency |
| H2 | **Cheapest incremental cost** | YANG-DB's added monthly cost (engine + the extra OpenSearch capacity it needs, §8) is lower than every alternative that meets H1 with comparable availability, including that alternative's data pipeline | §8 TCO |
| H3 | **Current data** | a document written to OpenSearch appears in YANG-DB results within 2 s (p95), against the measured lag of each alternative's pipeline | workload C |
| H4 | **Quick to start** | from "data in OpenSearch" to the first correct graph query in under 1 working day, against the measured time for each alternative | workload E |
| H5 | **Doesn't hurt existing search** | the customer's existing search workload slows by no more than 20% (p95) while the graph workload runs | §7 co-tenancy |
| H6 | **Honest about the losses** | workload D's results are published, with the ratio to the fastest alternative | workload D |

**If a hypothesis fails,** the results are still published and the claim narrows to what was shown. For example:
"cheapest for workloads A and C, but not B", or "cheapest when the domain has spare capacity". The thresholds aren't
moved after the fact.

---

## 3. What YANG-DB is compared with

Each alternative is set up the way its own documentation recommends, and its configuration is published. Where LDBC
publishes a reference implementation for a system (for example Cypher queries and loaders), that implementation is
used, so nobody can say the competitor was tuned badly.

| | Option | Why a customer would pick it | Data | Queries | Availability |
|---|---|---|---|---|---|
| **A** | **YANG-DB on the existing OpenSearch domain** | no copy, no pipeline | stays in OpenSearch | Cypher (with search predicates) | the domain's own (multi-node, replicas) |
| B | **Amazon Neptune Database** (provisioned, openCypher) | AWS's managed graph database | copied: export, convert to Neptune's bulk-load CSV, load from S3; kept current by a pipeline | openCypher; full-text search through Neptune's OpenSearch integration (Neptune Streams), so OpenSearch stays in the picture anyway | writer, plus a reader replica for HA |
| C | **Neo4j Community on EC2** (self-managed) | the cheapest dedicated graph database | copied with `neo4j-admin database import`; kept current by a pipeline | Cypher | single node: Community has no clustering |
| D | **Amazon Neptune Analytics** (in-memory) | the fastest option for deep queries and algorithms | copied (loaded from S3) | openCypher, graph algorithms | managed |
| E | **Do it yourself on OpenSearch** (application code: one search per hop) | what many teams do today | stays in OpenSearch | hand-written, for 3 representative queries only | the domain's own |
| F | **Native OpenSearch PPL**: `join` (stable since 3.0) and `graphlookup` (experimental, 3.6) | built in, free, the first thing a customer tries | stays in OpenSearch | every workload A, B and D query that PPL can express; the rest recorded as "not expressible" | the domain's own |

- **D runs only workload D** and for a few hours: it is the performance ceiling, not a cost competitor at this size.
- **F costs nothing extra** (same domain). Its expressibility matrix against YANG-DB's Cypher is the evidence that
  answers "why not just use PPL?". Check which PPL commands the domain's OpenSearch version supports, and their limits
  (a join's subsearch returns at most 50,000 rows by default; `graphlookup` takes at most 100 start documents).
- The whole landscape of AWS options, and when YANG-DB is and isn't the better choice, is in
  [S4_COMPETITIVE_LANDSCAPE.md](S4_COMPETITIVE_LANDSCAPE.md).
- **E** shows what the engine adds over "just write code": latency, OpenSearch work per query, and lines of code.
- **Graph query engines that read data in place** (PuppyGraph is the best known) are the closest alternative in
  approach. Include one if it can read the same data and its licence allows publishing results.
- **Publishing terms.** AWS's Service Terms allow publishing benchmarks of AWS services under conditions (such as
  publishing what's needed to reproduce them): read the current clause before publishing. Neo4j Community is GPLv3,
  which has no benchmark restriction. Don't use a product whose licence forbids publishing benchmarks (a "DeWitt
  clause").
- **Set aside:** PostgreSQL with recursive queries (another copy of the data, the same pipeline problem as B and C,
  and LDBC already publishes results for it); Neo4j Enterprise and AuraDB (licence terms and prices aren't public for
  this purpose).

---

## 4. Workloads

| | Workload | What it shows | Queries | Expected |
|---|---|---|---|---|
| **A** | **Bounded graph queries** | the everyday case | LDBC Interactive short reads IS1–IS7; complex reads of fixed depth IC2, IC7, IC8, IC9, IC11 | YANG-DB meets H1 |
| **B** | **Search, then graph** | YANG-DB's strongest ground (F34) | an extension of LDBC, stated as such: full-text search on message content, tag names or person names as the start of IS/IC-style expansions. About 8 queries, written once and run on every option | YANG-DB meets H1; B and C need their full-text add-ons |
| **C** | **Freshness** | the cost of a copy | LDBC's insert stream (new posts, comments, likes, friendships) written to OpenSearch at a fixed rate, as the customer's application would. A probe query polls for each new item | YANG-DB ≈ the refresh interval (1 s). B and C: the lag of their pipeline |
| **D** | **Deep paths** | where YANG-DB is expected to lose | IC1 (KNOWS 1..3), IC13 (shortest path), IC14 if expressible, IC12 (subclass chain) | B, C and D faster; the ratio is published |
| **E** | **Onboarding** | the time to the first query | from "data in OpenSearch" to the first correct answer to IS1 and IC2: mapping or schema, export, convert, load, pipeline, first query | YANG-DB in hours; B and C in days |

Parameters for workloads A and D come from LDBC's curated substitution parameters for each scale factor. Workload
B's parameters are drawn the same way (frequent and rare terms) and published.

**Pipelines for B and C (workload C).** The customer's system of record is OpenSearch, which has no change stream.
So the alternatives get the simplest realistic pipeline: the ingestion path writes each new document to OpenSearch
**and** to a queue that a consumer applies to the graph database (`MERGE` in openCypher or Cypher). Its build time
counts in workload E, its lag and throughput limit in workload C, and its running cost in §8.

**Before workload D is fair:** YANG-DB needs F2 (variable-length paths, 0.15). Without it, D is recorded as "not
expressible", which is itself a result.

---

## 5. Data and loading

LDBC SNB Interactive v2 data sets (the scale factor is roughly the size of the CSV files in GiB):

| Scale factor | Nodes | Edges | Role |
|---|---:|---:|---|
| SF0.1 | ~0.3M | ~1.5M | CI: correctness against LDBC's validation results |
| SF1 | ~3M | ~17M | local development; query coverage on every option |
| SF10 | ~30M | ~170M | the AWS dress rehearsal: load rates, sizes, cost |
| SF30 | ~90M | ~0.5B | middle point of the curves |
| **SF100** | **255M** | **1.7B** | **where the hypotheses are tested** |
| SF300 / SF1000 | 738M / 2.4B | 5.1B / 17B | stretch, only with credits |

SF100–SF1000 from the Interactive v2 paper ([arXiv 2307.04820](https://arxiv.org/pdf/2307.04820)); the smaller ones
are scaled down and are to be confirmed. Data and substitution parameters come pre-generated from LDBC where
published; otherwise from the Spark datagen on short-lived Spot instances. Raw data is kept in S3, generated once.

**Graph model:** Person, Forum, Post, Comment, Tag, TagClass, Place, Organisation; KNOWS, HAS_CREATOR, LIKES,
REPLY_OF, CONTAINER_OF, HAS_MEMBER, HAS_MODERATOR, HAS_TAG, HAS_INTEREST, IS_LOCATED_IN, STUDY_AT, WORK_AT,
IS_PART_OF, HAS_TYPE, IS_SUBCLASS_OF.

**Loading for YANG-DB, as a customer's data already exists.**
1. A parallel bulk loader writes each LDBC CSV file into a plain OpenSearch index (one per entity type and one per
   relationship file; ids as `keyword`). `refresh_interval: -1` and no replicas during the load; restored afterwards,
   then a force-merge. This step stands in for the customer's existing ingestion and **doesn't count** in workload E.
2. The mapping assistant (F32) proposes the ontology over those indices; relationship indices map as event indices
   (F21). **This does count** in workload E, and it is the whole of YANG-DB's onboarding.
3. A snapshot to S3, so later runs restore in minutes.

**Loading for the alternatives** starts from the same OpenSearch indices (export with a scroll or point-in-time
reader to S3, then convert), because that is the customer's starting point. All of it counts in workload E.

**Sizing rules:** shards of 30–50 GB, and never near Lucene's 2^31-documents-per-shard limit (KNOWS, LIKES and
HAS_TAG need several shards at SF100).

---

## 6. AWS deployment

Built on the existing blueprint ([docs/deploy/aws.md](../deploy/aws.md): ECS Fargate engine and a SigV4 signing
sidecar), plus a benchmark stack under `docs/deploy/aws/`:

```
 VPC, one AZ for all measured components
 ├── Amazon OpenSearch Service domain (OpenSearch 3.x): r7g data nodes, 3 × m7g.large dedicated masters, gp3
 ├── ECS Fargate (ARM): YANG-DB engine + signing sidecar, internal load balancer          [option A]
 ├── Neptune Database cluster: writer (+ reader replica in the cost model)               [option B]
 ├── EC2: Neo4j Community on r7g.8xlarge, gp3                                            [option C]
 ├── Neptune Analytics graph, only during workload D                                     [option D]
 ├── EC2 (Spot): benchmark client; the export, convert and load jobs
 ├── SQS + Lambda: the pipeline into B and C for workload C
 └── S3: raw data, snapshots, exports, raw results
```

- One CloudFormation stack per option and scale factor; each run is `deploy → restore → warm up → run → collect →
  delete`.
- Private only; the client host is reached through SSM Session Manager.
- Each option runs on its own; only one option's workload runs at a time, so they don't share the client.

**The OpenSearch domain the customer already has.** The baseline domain is sized for **storage and the existing
search workload only**, by AWS's sizing guidance, as a customer would have sized it before wanting graph queries. At
SF100, first estimate: 6 × r7g.4xlarge.search with 300 GB gp3 each (SF10 corrects it). The capacity YANG-DB adds to
it is measured (§7), not assumed.

---

## 7. Measurements and monitoring

| Measure | How | Feeds |
|---|---|---|
| Latency p50, p95, p99 per query | client side, the `benchmarks/engine` harness extended with concurrency and LDBC parameters | H1, H6 |
| Throughput | queries per second at 1, 4, 16 and 64 concurrent clients, each step held for 10 minutes | H1, H2 |
| **Domain uplift** | run workloads A + B at 16 clients on the baseline domain; if H1 isn't met, add data nodes one at a time until it is. The nodes added are YANG-DB's extra capacity | H2 |
| **Co-tenancy** | a background search workload (plain full-text and filter queries at a fixed rate, standing in for the customer's existing use) runs throughout; its p95 with and without the graph workload | H5 |
| Freshness lag | per inserted item, the time from the write to its first appearance in a probe query; p50, p95, max; and the insert rate at which each pipeline falls behind | H3 |
| Onboarding time | wall-clock hours and hands-on hours per step, from a written log; lines of code and configuration per option | H4 |
| OpenSearch work per query | shard-level ops from `GET /_stats` around each query, and per step with F3 `?profile=true` (0.15) | explains latency |
| Correctness | each option's results compared with LDBC's validation results at SF0.1 and SF1, and with each other at SF100 | every hypothesis: a wrong answer doesn't count |
| Cost | tagged spend per option from Cost Explorer; the monthly model of §8 | H2 |

**Monitoring during the runs:**
- OpenSearch Service (CloudWatch): CPU, JVM memory pressure, search latency and rate, search thread-pool queue and
  rejections, EBS throughput and IOPS, free storage; search slow logs on.
- Engine: the F15 metrics endpoint (0.16) for query latency, OpenSearch calls, open cursors and heap; ECS Container
  Insights.
- Neptune: CloudWatch (CPU, buffer cache hit ratio, main request queue, volume I/O). Neo4j: its metrics and the EC2
  host's. Pipeline: queue depth and consumer lag.
- One CloudWatch dashboard per option, defined in the stack.
- **Stop rules:** a run is discarded and repeated if search rejections are above zero (unless finding that limit is
  the point of the run), JVM pressure stays above 85%, the client host's CPU is above 70%, or a pipeline's queue
  grows without bound during a latency run.

---

## 8. Cost model (TCO)

**What is compared:** the monthly cost a customer **adds** to get graph queries over data that is already in
OpenSearch, at SF100, meeting H1, and with comparable availability. The OpenSearch domain they already pay for isn't
counted for anyone. The capacity YANG-DB adds to it is.

On-demand prices, us-east-1, from the AWS Price List API on 2026-12-02 (OpenSearch Service, Fargate, Neptune). EC2
prices are approximate list prices. 730 hours a month.

| Item | Price |
|---|---:|
| r7g.4xlarge.search (OpenSearch data node) | $1.422 / h → $1,038 / month |
| Fargate ARM | $0.03238 per vCPU-hour, $0.00356 per GB-hour |
| Neptune db.r7g.4xlarge / db.r7g.8xlarge | $2.211 / $4.422 per hour |
| Neptune storage; I/O; backup | $0.10 per GB-month; $0.20 per million I/Os; $0.021 per GB-month |
| Neptune Analytics | $0.03 per m-NCU-hour (for example 512 m-NCU: $15.36 / h) |
| EC2 r7g.8xlarge (Neo4j host); gp3 for EC2 | about $1.71 / h; about $0.08 per GB-month |

**The model** (each line measured in the runs, then priced):

| Option | Added monthly cost |
|---|---|
| A YANG-DB | engine tasks (Fargate) + **uplift nodes** × $1,038 |
| B Neptune | writer + reader replica + storage + I/O + backup + pipeline (queue, consumer) + the full-text integration (Streams consumer) |
| C Neo4j on EC2 | host + storage + backups + pipeline + operating it yourself (hours × rate) |
| D Neptune Analytics | graph capacity (m-NCU) + pipeline |

**A first estimate, to be replaced by measured numbers:**

| Option | Assumption | ≈ Added per month |
|---|---|---:|
| A, no uplift | 1 engine task (16 vCPU, 64 GB) | **$545** |
| A, 3 uplift nodes | the same + 3 × r7g.4xlarge.search | **$3,660** |
| B | 2 × db.r7g.8xlarge, 500 GB, 2 billion I/Os, a small pipeline | ≈ $7,000 |
| C | r7g.8xlarge + 1 TB gp3, a small pipeline, 4 hours of operations a month at $100 / h | ≈ $1,800, **with no HA** |
| D | 512 m-NCU, if that holds SF100 | ≈ $11,200 |

What this already shows, and what the runs must settle:

- **Uplift is the number that decides H2.** With no uplift, YANG-DB is the cheapest option by a wide margin. Each
  added node costs $1,038 a month. Against Neptune with a replica, YANG-DB stays cheaper up to about 6 added nodes;
  against single-node Neo4j only up to about 1. So the co-tenancy and uplift measurements are the heart of the test,
  and finding a smaller engine (several 4-vCPU tasks instead of one large one) matters.
- **Against Neo4j Community the comparison isn't like for like:** it has no HA, and its pipeline and operations are
  yours. The page shows both numbers: price alone, and price with an HA alternative (B).
- **One-time costs are separate:** building the export and pipeline (from workload E's hands-on hours × a stated
  rate) against YANG-DB's mapping step. The site's calculator (§12) lets readers use their own rate.

---

## 9. Phases

| Phase | What | Where | Exit criterion |
|---|---|---|---|
| P0 | Prerequisites: F2 and F3 (0.15); F10, F15 and R10 (0.16); F1 SigV4 or the signing sidecar | releases | merged |
| P1 | SF0.1 and SF1 locally, every option: loaders, the F32 mapping, workloads A–E written for each, results compared with LDBC's validation results and with each other. Validation at SF0.1 in CI for YANG-DB | laptop, CI | the coverage table: per query and option, runs / differs / not expressible |
| P2 | SF10 on AWS for A, B and C: stacks, loads, snapshot, all measurements, dashboards | AWS, about 2 days | measured load rates, sizes, uplift method working; corrected SF100 sizing and cost |
| P3 | SF100: workloads A–E on A, B and C; workloads A, B and D on F; workload D on D. Failure tests on A: an engine task killed mid-query, a data node lost, an engine upgrade (with F35, a killed task's cursors continue on another task) | AWS, about 5–6 days | H1–H6 decided; every stop rule respected; recovery behaviour recorded |
| P4 | SF30 for the curve; SF300 or SF1000 if credits allow | AWS | the scaling curves |
| P5 | Publish (§12). Invite each vendor to review its configuration before publishing | site, docs | the pages live; raw data, scripts and stacks in the repo |
| alongside | Design partners: two or three teams running YANG-DB on their own OpenSearch data, for short case studies. Starts with P1, not after publishing | outreach | case studies ready for P5 |

---

## 10. Operations

- **Runbook** in `benchmarks/engine/ldbc/README.md`: one script per step, per option, so anyone can repeat a run.
- **No data loaded twice:** raw CSVs and exports in S3, one snapshot per scale factor (OpenSearch), and the
  equivalent for Neptune (cluster snapshot) and Neo4j (database dump).
- **Nothing runs unattended overnight:** a `DeleteAfter` tag on each stack, budget alarms at 50%, 80% and 100%, and
  a scheduled check that warns when a benchmark stack is older than 12 hours.
- **Tags on everything** (`project=yang-db`, `option=<a-e>`, `run=<sf>-<date>`), so Cost Explorer gives each run's
  cost per option.
- **Repeatability:** three runs per configuration on fresh restores; the median run and the spread are reported.
- **Versions pinned** per run: YANG-DB image digest, OpenSearch, Neptune engine and Neo4j versions, instance types,
  LDBC data and parameter versions.

---

## 11. Test budget and credits

On-demand, us-east-1, as in §8:

| | Stack hours | ≈ Cost |
|---|---:|---:|
| P2 SF10: YANG-DB domain and engine (≈ $1.50 / h), Neptune (db.r7g.xlarge-size), Neo4j host | 3 × 12 | ≈ $80 |
| P3 SF100, YANG-DB: baseline domain + engine (≈ $10.60 / h), plus uplift nodes while measuring them | 40 | ≈ $500 |
| P3 SF100, Neptune writer (db.r7g.8xlarge, $4.42 / h) with storage and I/O | 30 | ≈ $200 |
| P3 SF100, Neo4j host (≈ $1.71 / h) and storage | 30 | ≈ $60 |
| P3 workload D on Neptune Analytics (≈ $15.36 / h) | 6 | ≈ $100 |
| Export jobs, pipelines, S3, CloudWatch, data transfer within the AZ | | ≈ $150 |
| **P2 + P3** | | **≈ $1,100**, budget alarm at $1,500 |
| P4 SF30, and SF1000 for YANG-DB only | | ≈ $1,600–2,100 |

The largest unknowns are the load rates (exports and loads at SF100 can take a day each), measured at SF10 first.

### Credits for an open-source project

AWS has a promotional credits programme for open-source projects
([AWS Open Source blog](https://aws.amazon.com/blogs/opensource/aws-promotional-credits-open-source-projects/)).
What is known, and what to confirm before applying:

- **How to apply:** an application form sent by email. The sources disagree on the address: the AWS blog post gives
  `awsopen@amazon.com`, a third-party summary of a 2025 update gives `awsopensourcecredits@amazon.com`. Use the one
  on the AWS blog when you apply.
- **Who qualifies** (third-party summary, to confirm): an OSI-approved licence (YANG-DB is Apache 2.0); not
  dominated by a single vendor and not VC-funded; an active project. AWS favours projects that matter to AWS
  customers.
- **The pitch:** this test answers a question Amazon OpenSearch Service customers ask ("can we query our data as a
  graph without copying it?") with published, reproducible numbers on AWS. The infrastructure code and results are
  public, and Neptune is measured fairly alongside.
- **Terms:** amounts aren't published; credits expire (the blog says one year) and cover listed services only. The
  account needs a payment method. AWS's research-credits page says Free Tier accounts are no longer eligible for
  promotional credits from 2026-02-16, so apply from a regular paid account.
- **The ask:** about $3,500 covers P2–P4 with margin.
- **Other programmes:** AWS Activate is for startups and AWS Cloud Credit for Research for academic research; neither
  fits unless a university partner runs the experiment.

---

## 12. Presenting the case

**The page leads with the decision, not the benchmark.** A site page, `docs/graph-at-scale.md`, with an interactive
version under `docs/examples/ldbc/`:

1. **The answer in one table:** for each workload (A–E), which option is the cheapest that meets the bar, and by how
   much. Workload D shows a graph database winning, if it does.
2. **The decision guide:** "If your data is in OpenSearch, your queries start from a search or go up to 3 hops, and
   you want fresh data: YANG-DB, at $X a month added. If you need deep paths or algorithms over the whole graph:
   Neptune Analytics or a graph database, and here is what the copy costs you."
3. **A TCO calculator:** the reader enters data size, query rate, the spare capacity of their domain and their hourly
   rate. It uses the measured uplift curve, pipeline costs and today's AWS prices to show their monthly cost per
   option.
4. **The evidence**, one level down:
   - latency per workload and option (p50, p95, p99), and throughput against concurrency;
   - the uplift curve: latency against added data nodes;
   - co-tenancy: the existing search workload's p95 with and without graph queries;
   - freshness lag over time during the insert stream;
   - the onboarding log, with the hours and the lines of code for each option;
   - scaling from SF10 to SF100 (to SF1000 if run).
5. **The setup box** on every chart: versions, instance types, configuration of each option, scale factor, and the
   "not audited by LDBC" line.
6. **Raw results, scripts and CloudFormation stacks** in the repo (`docs/benchmark-results/ldbc/`,
   `benchmarks/engine/ldbc/`, `docs/deploy/aws/`), so anyone can rerun the comparison in their own AWS account, and an
   invitation to send corrections.

**Afterwards:** the AWS guide gets a sizing section from the uplift curve; a post on the OpenSearch community forum and
blog; a talk proposal (OpenSearchCon); the release timeline links the page from 0.17.0.

---

## 13. Risks

| Risk | What to do |
|---|---|
| **The results don't support the claim** | publish anyway, with the narrower claim the data supports (§2); it still sets the roadmap (F2, F18, F31) |
| Uplift is large (graph queries need much more OpenSearch capacity) | smaller and more engine tasks, R10, routing (7.9); F31 staged execution as the long-term answer; publish the uplift curve as it is |
| An alternative looks badly tuned | use the vendor's documented best practices and LDBC reference implementations, publish every configuration, invite vendor review before publishing |
| Licence terms forbid publishing | check AWS Service Terms and each licence before P3; leave out any product that forbids it |
| Load and export rates are too low | measured at SF10; bigger instances only for loading, then snapshots |
| Engine heap at SF100 | page sizes and limits, larger tasks; findings feed F31 |
| Cost overrun | budget alarms, `DeleteAfter` tags, the 12-hour check, snapshots instead of reloads |
| LDBC naming rules | the "experiments using LDBC SNB data" wording; fair-use check before P5 |
