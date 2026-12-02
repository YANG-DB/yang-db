# Graph queries over data in OpenSearch: the AWS options, and when YANG-DB wins

Status: research note, 2026-12-02. Companion to the S4 test plan ([S4_LDBC_SCALE_TEST.md](S4_LDBC_SCALE_TEST.md)),
which is how each claim below gets tested. Product facts are from vendor documentation as of this date (sources at the
end). Anything marked *to verify* wasn't confirmed from a primary source.

**YANG-DB's position:** a graph query engine (Cypher, GraphQL, V1) over the indices an organisation already has in
OpenSearch. An ontology maps onto those indices; nothing is copied or reindexed, and full-text search works inside
graph patterns.

---

## 1. The options a customer on AWS has

| | Option | What it is | Where the data lives | Graph queries | Full-text search | Keeping data current | Cost model |
|---|---|---|---|---|---|---|---|
| 1 | **OpenSearch PPL `join` / `lookup`** | joins in OpenSearch's Piped Processing Language, on the Calcite engine; `join` stable since 3.0 | in place | one join per step, written by hand; a join's subsearch returns at most 50,000 rows by default | native | nothing to do | free, on the same domain |
| 2 | **OpenSearch PPL `graphlookup`** | recursive breadth-first traversal over one index (from-field → to-field, `maxDepth`); since 3.6, **experimental** | in place | one relationship, followed recursively; at most 100 start documents; not on Amazon OpenSearch Service's Optimized engine | native | nothing to do | free, on the same domain |
| 3 | **OpenSearch purpose-built graph views** | Security Analytics' correlation graph (findings across log types); Trace Analytics' service map | in place | fixed views for one use, not general queries | native | nothing to do | free |
| 4 | **Amazon Neptune Database** | managed graph database (openCypher, Gremlin, SPARQL) | **a copy** | full graph queries, variable-length paths | through OpenSearch: a Lambda poller reads Neptune Streams and writes to an OpenSearch domain | a pipeline into Neptune. There is no zero-ETL from OpenSearch to Neptune; OpenSearch's zero-ETL integrations are with DynamoDB, DocumentDB, Aurora and RDS | instances + storage + I/O |
| 5 | **Amazon Neptune Analytics** | in-memory graph analytics (openCypher, algorithms, vectors); the store behind Bedrock Knowledge Bases GraphRAG | **a copy**, held in memory | full, including algorithms, fast deep traversals | vector search; text through other services | reload or batch-load from S3; no autoscaling | memory capacity (m-NCU) per hour, 128 to 4,096 m-NCU |
| 6 | **Graph engines over data in place** | PuppyGraph (Redshift, Iceberg and S3 Tables, PostgreSQL, MySQL); the virtual-knowledge-graph pattern in AWS Prescriptive Guidance (Ontop, SPARQL over relational data) | in place, **but not OpenSearch**: no OpenSearch connector found for PuppyGraph (*to verify*) | full (Cypher, Gremlin, or SPARQL) | depends on the source | nothing to do | licence + compute |
| 7 | **Self-managed graph databases** on EC2 or EKS | Neo4j, TigerGraph, JanusGraph (which can use OpenSearch only as an index beside its own store; the DynamoDB storage backend is archived) | **a copy** | full | add-on, or OpenSearch beside it | a pipeline you build | instances + licence + your operations |
| 8 | **Application code** | one search per hop, written by hand | in place | whatever you write | native | nothing to do | developer time; extra round trips |

**What it means.** Options 1–3 and 8 keep the data in place, but they aren't a general graph query language: one
join or one recursive relationship at a time, with caps. Options 4, 5 and 7 are real graph databases, but they need a
second copy and a pipeline, and Neptune's own full-text search runs through OpenSearch anyway. Option 6 has the same
approach as YANG-DB (query in place), but not over OpenSearch. **YANG-DB is the only general graph query engine found
that runs directly on OpenSearch indices.** That's the gap it fills; whether it is the best choice there is what the
evidence must show.

---

## 2. Success table: when YANG-DB is the better choice, and why

Each row is a claim. "Evidence" names what would make it convincing, and the S4 test or workload that produces it
(see §3 for the full list).

| # | Situation | Why YANG-DB should win | Strongest alternative there | Evidence that would convince (S4 test) |
|---|---|---|---|---|
| W1 | Data already in OpenSearch; investigations that **start from a search and expand 1–3 hops** (security triage, fraud review, incident root cause) | search predicates inside the graph pattern, on the data where it is; no second system | Neptune + its OpenSearch full-text integration: two systems, and a pipeline *into* Neptune as well as Neptune Streams *out* to OpenSearch | workload B latency at SF100 against Neptune; the same queries written for each option, with lines of code (E1, E2) |
| W2 | **Several entity and relationship types** across many indices (events, entities, lookups) | an ontology maps them all; Cypher patterns across types; a planner chooses the order | PPL `join` (hand-written, one join per step, 50,000-row subsearch cap) and `graphlookup` (one relationship, 100 start documents) | the expressibility matrix: each workload A and B query in Cypher on YANG-DB, in PPL, and in hand-written code. Expressible or not, lines, results equal, latency (E2) |
| W3 | **New data must show up at once** (alerts, live operations, fraud in progress) | reads what OpenSearch has, after its refresh interval (1 s by default) | any copy (Neptune, Neptune Analytics, self-managed): as fresh as its pipeline | workload C: lag p50, p95 and max under LDBC's insert stream, and the insert rate at which each pipeline falls behind (E4) |
| W4 | **Large data, graph is not the main use**, cost matters | pays only for an engine and the extra domain capacity its queries need; no second copy held in memory or on instances | Neo4j Community on EC2 (cheapest graph database, but no HA); Neptune with a replica (HA, much more) | the measured uplift curve and the TCO model, checked against the actual AWS bill (E3, E6) |
| W5 | **Many teams or datasets, exploratory questions**: time to the first answer matters more than peak speed | point the mapping assistant at the indices; minutes to hours, no pipeline project | any copy-based option: export, convert, load, pipeline | workload E: a timed log per option, with hands-on hours and lines of code (E5) |
| W6 | **Data must not be copied** (regulated data, residency, retention rules): every copy is a compliance surface | one copy, under the domain's existing encryption, retention and access policies | copies need their own controls, audits and deletion handling | an architecture note and checklist (E9). **Conditional:** per-user authorisation needs F1 and F14 (today the engine reads with its own role) |
| W7 | **The query shape isn't known in advance** (analysts exploring, agents asking through MCP, F28) | general Cypher and GraphQL over the mapped graph; nothing to precompute | fixed views (correlation graph, service map) answer only their own question | a set of ad-hoc questions on the OpenTelemetry and Flights examples answered in YANG-DB that the built-in views can't answer (E2) |

### When YANG-DB is not the better choice

Stating these plainly is part of the case: it makes the wins above believable.

| # | Situation | Better choice | Why | Evidence (S4) |
|---|---|---|---|---|
| L1 | **Deep or unbounded traversals** and shortest paths at interactive speed | Neptune Analytics, Neptune, Neo4j | pointer-chasing in memory against a search per hop | workload D: the ratio to the fastest option, published (E1) |
| L2 | **Graph algorithms** over the whole graph (PageRank, communities, similarity) | Neptune Analytics | built in; YANG-DB has none yet (F11) | none needed: a stated gap |
| L3 | **Transactional graph writes** | Neptune Database | YANG-DB is read-only until F6–F9 | none needed: a stated gap |
| L4 | **GraphRAG over documents**, managed end to end | Bedrock Knowledge Bases with Neptune Analytics | extracts entities with an LLM, builds the graph and vectors, no code | none: complementary. YANG-DB can serve as the graph over OpenSearch data that already exists (F16, F28) |
| L5 | **Data isn't in OpenSearch** (Redshift, Iceberg in S3) | PuppyGraph, or a Neptune Analytics import | same in-place approach, on the right source | none: out of scope |
| L6 | **One self-referencing relationship, small fan-out** (a parent–child hierarchy, an org chart in one index) | PPL `graphlookup` (once it leaves experimental) | built in; no extra component | E2: the threshold, meaning the query shapes and sizes where `graphlookup` is enough |
| L7 | **Exactly the built-in view** (correlation of security findings, a service map) | OpenSearch Security Analytics, Trace Analytics | already there in Dashboards | none |

---

## 3. Evidence needed for the case to convince

What a sceptical buyer, reviewer or AWS solutions architect would ask for, in order of weight. Items E1–E7 are
produced by the S4 plan; E8–E12 need work outside it.

| # | Evidence | Convinces whom of what | Produced by |
|---|---|---|---|
| E1 | **A reproducible benchmark at scale** with thresholds fixed in advance and the losses published: SF100, 1.7 billion relationships, against Neptune, Neo4j, Neptune Analytics and native PPL | engineers: it's fast enough, and honest about where it isn't | S4 §2, workloads A, B, D |
| E2 | **An expressibility matrix**: every query of workloads A and B written for YANG-DB (Cypher), native PPL (`join`, `graphlookup`), Neptune (openCypher) and hand-written code; expressible or not, lines, identical results, latency | architects: why not just use PPL or code. This is the evidence against the cheapest alternative | S4 P1 (SF1) and P3 (SF100); PPL added as an option |
| E3 | **Measured cost, not list-price arithmetic**: the uplift curve (extra domain nodes against latency), the TCO per option, and Cost Explorer totals per tagged run | finance and managers: "cheapest" with the receipts | S4 §7–8 |
| E4 | **Freshness under load**: lag distributions for every copy-based option, and the insert rate where each pipeline falls behind | product owners for real-time use | S4 workload C |
| E5 | **Onboarding time**: a timed log from "indices exist" to the first correct graph answer, per option; a recorded walkthrough on real-format data (OpenTelemetry spans from Data Prepper, Flights) as well as LDBC | teams evaluating: effort to try it | S4 workload E; the existing example pages |
| E6 | **Impact on the existing search workload** (co-tenancy) | operators of a shared domain: graph queries won't hurt search | S4 §7 |
| E7 | **Correctness**: LDBC's validation results at SF0.1 and SF1 in CI, and identical answers across options at SF100 | everyone: fast and wrong doesn't count | S4 P1, P3 |
| E8 | **Failure and operations tests**: an engine task killed mid-query, a data node lost, a blue/green engine upgrade; what clients see and how long recovery takes | operators: it can run in production. *Gap today:* cursors and results live in engine memory, so a restart loses them; F35 (0.16.0) saves them in OpenSearch ([design](F35_DURABLE_CURSORS.md)) | to add to S4 P3 |
| E9 | **Security posture**: runs under a least-privilege role with fine-grained access control (`fgac-role.json`), SigV4, private networking; an architecture checklist for "no second copy" (encryption, retention, deletion) | security and compliance reviewers. *Gap:* per-user authorisation (F1, F14) | AWS guide, plus an F1/F14 design |
| E10 | **Independent reproduction**: the published stacks rerun by someone outside the project; each vendor invited to review its configuration before publishing | sceptics: it isn't a vendor benchmark | S4 P5 |
| E11 | **Real users**: two or three design partners running YANG-DB on their own OpenSearch data, with short case studies (problem, setup, cost, what they'd have done otherwise) | buyers: the strongest evidence; benchmarks alone rarely decide a purchase | outreach: the OpenSearch forum, AWS community, the credits application's network |
| E12 | **Staying power**: release cadence, CI on every change, tracking current OpenSearch (3.x), the AWS guide kept current | adopters: it will still be maintained next year | already visible (the release timeline, CI); keep it up |

**The three that decide most minds:** E2 (why not native PPL), E3 (cost with receipts) and E11 (someone like me uses
it). E1 earns the right to be heard; those three make the sale.

---

## 4. What this changes in the S4 plan

- **Add native PPL as an option** (`join`, and `graphlookup` where the domain's version has it). It's the cheapest
  alternative and the first a customer will try. It runs on the same domain at no extra cost, so it adds little to
  the budget. Check which PPL commands the Amazon OpenSearch Service version in use supports, and their limits (AWS
  documents some PPL commands as working only on single-primary-shard indices in the Optimized engine; *to verify*
  for standard domains).
- **Add failure tests** (E8) to P3.
- **Start design-partner outreach** (E11) in parallel with P1, not after publishing.

---

## Sources

- [OpenSearch: PPL lookup, join and subsearch (blog)](https://opensearch.org/blog/enhanced-log-analysis-with-opensearch-ppl-introducing-lookup-join-and-subsearch/)
- [OpenSearch: PPL graphLookup command](https://docs.opensearch.org/latest/sql-and-ppl/ppl/commands/graphlookup/)
- [OpenSearch: SQL and PPL settings](https://docs.opensearch.org/latest/sql-and-ppl/settings/)
- [Amazon OpenSearch Service: supported query languages](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/optimized-log-analytics-queries.html)
- [OpenSearch Security Analytics: correlation graph](https://docs.opensearch.org/3.8/security-analytics/usage/correlation-graph/)
- [Amazon Neptune: full-text search using Amazon OpenSearch Service](https://docs.aws.amazon.com/neptune/latest/userguide/full-text-search.html)
- [Amazon Neptune: enabling full-text search on existing databases](https://docs.aws.amazon.com/neptune/latest/userguide/full-text-search-cfn-enabling.html)
- [AWS: zero-ETL integrations with Amazon OpenSearch Service](https://aws.amazon.com/blogs/big-data/zero-etl-integrations-with-amazon-opensearch-service/)
- [Neptune Analytics: creating a graph from Amazon S3](https://docs.aws.amazon.com/neptune-analytics/latest/userguide/bulk-import-create-from-s3.html)
- [Neptune Analytics: cost optimization pillar (AWS Prescriptive Guidance)](https://docs.aws.amazon.com/prescriptive-guidance/latest/neptune-analytics-well-architected-framework/cost-optimization-pillar.html)
- [Amazon Bedrock Knowledge Bases GraphRAG, generally available](https://aws.amazon.com/about-aws/whats-new/2025/03/amazon-bedrock-knowledge-bases-graphrag-generally-available)
- [Amazon Bedrock: knowledge bases with Neptune Analytics graphs](https://docs.aws.amazon.com/bedrock/latest/userguide/knowledge-base-build-graphs.html)
- [AWS Prescriptive Guidance: semantic layer, virtual knowledge graph](https://docs.aws.amazon.com/prescriptive-guidance/latest/semantic-layer-agentic-ai-ontology-reasoning-virtual-knowledge-graph/knowledge-layer.html)
- [PuppyGraph](https://www.puppygraph.com/) and [PuppyGraph with Amazon S3 Tables](https://www.puppygraph.com/amazon-s3)
- [JanusGraph DynamoDB storage backend (archived)](https://github.com/amazon-archives/dynamodb-janusgraph-storage-backend)
