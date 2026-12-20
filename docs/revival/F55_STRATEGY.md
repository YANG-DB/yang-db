# F55 strategy: what to build first, and how to know it worked (2026–2027)

**Status:** research recommendation, 19 December 2026. It orders the directions in
[F55_AWS_STORAGE_TIERS.md](F55_AWS_STORAGE_TIERS.md) and sets a condition for each step. Nothing is scheduled: each
item still needs the maintainer's go-ahead and an estimate. Priorities are judgements, not benchmark results. No
code-level compatibility audit and no production benchmark has been done for this recommendation.

## Recommendation

Position YANG-DB as a **graph and multi-hop retrieval layer over the OpenSearch data customers already have**, not as
another search engine and not as a replacement for AWS's analytics services. The outcome to demonstrate: connect
entities across existing indices, retrieve the evidence, and return explainable paths that say how fresh and how
complete the answer is.

The first bet is the **DynamoDB-to-OpenSearch graph quickstart (F55.3)**. It rests on the **completeness contract and
partition catalog** (the first half of F55.2) and on measured infrastructure defaults (F55.1, F55.4). Check
Serverless (F55.5) before promising it. Build Iceberg/F31 (F55.6) as a gated analytical extension. Defer F55.7 and
F55.8.

## Strategic alignment

OpenSearch's published 2026 roadmap has four themes: search modernization, observability and analytics, scalability
and resiliency, and community and platform. It highlights agentic retrieval, hybrid search, multi-format execution and
automated tiering. These are intentions, not delivery dates, and 2027 here is a planning horizon, not an OpenSearch
commitment.

AWS markets OpenSearch Service for AI and agentic retrieval, search and observability. Its public customer stories
(Adobe for citation retrieval, DoorDash for AI support, Prime Video for discovery, Sonos for telemetry, Zurich for log
retention) show where demand is. They are **not a revenue ranking**: no public revenue breakdown by segment exists,
so the priorities below go by published use cases and how well a graph fits.

## Priorities

| Item | Priority | Effort and model | Recommendation |
|---|---|---|---|
| F55.2a Completeness contract and partition catalog | P0 | Medium, Opus (planner) | A cached catalog per partition (time range, tier, availability, size, freshness watermark). An answer that can't cover all relevant history says so: incomplete or pending, never silently shorter |
| F55.3 Zero-ETL quickstart | P0 | Small to medium, Sonnet (docs, blueprint) | A reproducible DynamoDB → OpenSearch Ingestion → mapping assistant → Cypher reference, with freshness and delete behaviour measured |
| F55.1 Graviton | P0 | Small (about a day), Sonnet | Benchmark arm64 against x86 for engine tasks and domain nodes; make arm64 the default where it wins; keep x86 |
| F55.2b Tier-aware routing | P1 | Medium, Opus | Only after a warm-tier benchmark shows a need. Pruning helps only time-partitioned indices, and most existing indices mapped through `Event` or `Field` are not partitioned by time |
| F55.6 Iceberg and F31 offload | P1 | Large, Opus | A prototype over closed (immutable) historical partitions |
| F55.4 Optimized storage | P1 | Small (measurement), Sonnet | Compare the OR/OM families against the baseline at equal monthly cost |
| F55.5 Serverless | P1 | Medium, Opus | Test next-generation Serverless's APIs and costs before choosing a tenancy model |
| F55.7 Cold rehydration | Deferred | | Asynchronous operations; much of it would come from F55.2a's "pending" answer plus F35 cursors |
| F55.8 Per-hop direct query on S3 | Deferred | | Each dependent hop would wait on an asynchronous job |

## Target segments

| Segment | What the graph adds | Priority | Example outcome | Existing work |
|---|---|---|---|---|
| Agentic enterprise retrieval and RAG | Links between documents, entities and provenance | 1 | Evidence paths and citations for an answer | S7 evidence, F52, [S8](S8_FINANCIAL_GRAPHRAG_DEMO.md) |
| Observability and operations | Links between services, deployments, logs and dependencies | 2 | Incident impact and root cause | [S9](S9_OTEL_ROOT_CAUSE_DEMO.md) |
| Commerce and product discovery | Products, categories, sellers and inventory | 3 | Explainable related products | F52 (agent retrieval sample) |
| Financial services and risk | Accounts, transactions and counterparties | 4 | Relationship investigation with history | [S8](S8_FINANCIAL_GRAPHRAG_DEMO.md), showcase datasets |
| Media and content discovery | Content, metadata and entities | 5 | Related content | |

The priorities are proposals for YANG-DB, not AWS's ranking. Regulated use cases need governance, data controls and
validation for each customer. In observability YANG-DB competes with existing trace and topology tools, so it has to
show value they don't give. In RAG, compare against hybrid retrieval alone: the graph expansion must improve the
evidence enough to pay for itself.

## Architecture

- **Keep the graph model independent of physical storage.** Stable source ids, a stable identity for each
  relationship, and explicit delete handling.
- **Partition catalog:** time range, tier, availability, estimated size, freshness and a watermark per partition,
  cached by the engine.
- **Completeness contract:** batch lookups per tier and bound fan-out, concurrency and time with the existing **F26
  traversal budgets** (which already answer 422 when exceeded). If relevant history can't be read within the budget,
  the answer says it is incomplete or pending. A pending answer is read later through the **F35 durable cursors** and
  saved results, not a new mechanism.
- **Two sets of tier capabilities.** Hot/UltraWarm/cold on the traditional instances, and hot/writable warm on the
  optimized instances, for which AWS documents no cold tier. Don't assume the two behave the same.
- **Zero-ETL is managed ingestion, not zero duplication** and not transactional graph consistency. Test updates,
  deletes, stable ids, lag and recovery. With the `Event` and `Field` mappings the engine reads the ingested indices
  directly, so deletes arrive through Ingestion. Reconciliation is needed only for **derived** data: F38 views, saved
  results, and data in YANG-DB's own layout, which stores each relationship twice.
- **Iceberg and F31:** start with immutable closed partitions. Check the native publishing prerequisites, Iceberg
  reader versions and snapshot semantics. Don't promise Athena compatibility without checking the current support
  matrix.
- **Serverless:** check every API the engine uses (ids, bulk, pagination, refresh, mappings) against next-generation
  Serverless as it is now, not against the older limits. Compare shared and dedicated collections on isolation and
  cost.

## Steps and the condition for each

1. **Foundation.** Measure hot-only correctness and cost as the baseline. Benchmark ARM against x86. Define the tier
   catalog and the completeness contract.
2. **Customer demo.** Publish the DynamoDB quickstart with a connected-entity example, freshness measurements and
   delete handling, and show an agent retrieving evidence paths.
3. **Tiered execution.** Benchmark hot and warm on first and repeated runs, mixed-tier queries, fan-out, and p95 and
   p99. The answers must be identical to the baseline's and complete.
4. **Deployment options.** Compare optimized storage and Serverless at equal monthly spend, with realistic idle and
   burst loads. Adopt either only on a measured benefit.
5. **Analytical extension.** Compare F31 on Spark with indexed execution over closed historical partitions. Go ahead
   only where end-to-end cost or latency improves and the snapshot results are correct.

## What to measure

Cost per completed traversal, p50, p95 and p99 latency, throughput under concurrency, ingestion lag, indexing cost,
storage cost, warm and cold cache behaviour, and whether the result is complete. Count the engine, OpenSearch,
ingestion, storage requests and analytical compute. Compare with the hot-only baseline and with retrieval that uses
no graph. Set the latency and freshness targets for each customer before testing. **Claim no savings without
measurements.**

## Risks

- Hops across tiers can multiply latency. Batch and prune, but never change what a query means.
- Updates and deletes across tiers can give inconsistent answers. Define a watermark and a reconciliation contract.
- OpenSearch's own roadmap features may overlap with YANG-DB. Differentiate on graph semantics and evidence paths,
  and work with them on interoperability.
- Don't commit to one collection per tenant, or to an instance family, without the workload's economics.

## Sources

None of these were checked when this note was added to the repository. Confirm each before relying on it.

- [F55 research note](F55_AWS_STORAGE_TIERS.md)
- [The 2026 OpenSearch roadmap](https://opensearch.org/blog/the-2026-opensearch-roadmap-four-pillars-for-ai-native-innovation/)
- [Amazon OpenSearch Service](https://aws.amazon.com/opensearch-service/)
- [AWS customer stories](https://aws.amazon.com/opensearch-service/customers/)
- [Writable warm tier on optimized instances](https://aws.amazon.com/about-aws/whats-new/2025/12/writeable-warm-tier-opensearch-optimized-instances/)
- [Inside the OpenSearch Service optimized engine](https://aws.amazon.com/blogs/big-data/inside-the-amazon-opensearch-service-optimized-engine/)
- [Next-generation OpenSearch Serverless](https://aws.amazon.com/blogs/aws/introducing-the-next-generation-of-amazon-opensearch-serverless-for-building-your-agentic-ai-applications/)
- [Optimized log analytics](https://aws.amazon.com/about-aws/whats-new/2026/07/amazon-opensearch-service-optimized-log-analytics/)
