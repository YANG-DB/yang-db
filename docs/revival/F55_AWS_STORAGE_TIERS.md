# F55: YANG-DB on AWS's storage tiers and managed offerings (research directions)

Status: **research only** (written 2026-12-19). Order, priorities and the condition for each step:
[F55_STRATEGY.md](F55_STRATEGY.md). Nothing here is scheduled. Each point needs the maintainer's go-ahead,
an estimate and, for engine changes, a design note before work starts. The AWS service facts below were **not**
checked against current AWS documentation when this note was written: the first step of each item is to confirm them
and record the result in [docs/deploy/aws.md](../deploy/aws.md).

## The question

How can YANG-DB use Amazon OpenSearch Service's offerings to cost less and to run faster, leaner and larger? The
offerings considered: Graviton instances, UltraWarm, cold storage, managed storage (OR1/OR2/OM2, S3-backed segment
replication), OpenSearch Serverless, zero-ETL integrations, and S3 Tables (Iceberg).

## The constraint that decides most answers

A graph hop is many small, selective lookups (`terms` on ids and edge filters) in sequence, and each hop's latency
adds up. That fits hot, local storage. It fits poorly with anything that fetches segments from S3 on demand. A tier
pays off for **data the planner can exclude**, not for data a traversal must walk.

What the engine already has to build on:

- **Time-partitioned indices that the planner prunes:** `TimeSeriesIndexPartitions` and the time-field predicate in
  `PromiseEdgeIndexAppender` skip partitions outside a query's time filter.
- **REST and SigV4**, with `opensearch.auth.service = aoss` for OpenSearch Serverless.
- **Docker images for linux/amd64 and linux/arm64** from every release.
- **Planned:** F31 staged execution (deep queries run hop by hop outside the engine, with EMR Serverless named as an
  AWS runner).

## Directions, in suggested order

| ID | Direction | Fit | Effort | Expected gain |
|---|---|---|---|---|
| F55.1 | Graviton by default | Very good | Small | Cheaper engine tasks and domain nodes |
| F55.2 | Tier-aware planner and partitions (UltraWarm) | Good for time-partitioned graphs | Medium (planner) | Old history at near-S3 cost |
| F55.3 | Zero-ETL quickstart (DynamoDB / DocumentDB → OpenSearch → graph) | Strategic | Small to medium (docs, blueprint) | A graph over operational data with no pipeline code |
| F55.4 | Managed storage (OR1/OR2/OM2) for loading | Good for writes | Small (measurement) | Cheaper, faster bulk loads |
| F55.5 | OpenSearch Serverless compatibility mode | Dev, bursty and small tenants | Medium | No sizing; one collection per tenant |
| F55.6 | Iceberg export (S3 Tables) and F31 offload | Analytics, deep queries | Large | Big queries leave the search cluster |
| F55.7 | Cold-storage rehydration on demand | Archive | Medium | Years of history, answered later rather than never |
| F55.8 | Federated hops through direct query on S3 | Research | Large | Hops over data never indexed |

### F55.1 Graviton by default

- **Point:** the image already ships for arm64. Make arm64 the default in the ECS blueprint
  (`RuntimePlatform: CpuArchitecture: ARM64` in `yangdb-ecs.yaml`), and recommend Graviton data nodes (r7g/r8g, c7g,
  m7g, or2/om2) in the sizing table.
- **Research:** measure the same `bench.py` suite and the AWS smoke test on x86 and arm64 tasks and nodes, then
  report price per query, not only latency.
- **Unknowns:** current Fargate arm64 pricing in the target regions; whether any JNI dependency lacks an arm64 build.

### F55.2 Tier-aware planner and partitions (UltraWarm)

- **Point:** recent partitions stay hot and older ones move to UltraWarm through an ISM policy the engine ships as a
  template. Partition pruning already exists. What's new is giving the cost model each index's tier (hot or warm), so
  a traversal starts from the hot side and expands into warm partitions only when the time filter needs them.
- **Research:**
  - How do warm partitions slow a one-hop and a two-hop query (first and repeated runs, cache warm and cold)?
  - Should there be a latency budget per tier (F26 traversal budgets)?
  - Can the planner read the tier cheaply (index settings or `_cat/indices`, cached)?
- **Unknowns:** UltraWarm's requirements (dedicated masters, instance types) and which search features it limits;
  UltraWarm indices are read-only, so loads must target hot partitions. **Update (2026-12-19, unchecked):** AWS
  announced a writable warm tier on the optimized instances (no cold tier documented there), so treat
  hot/UltraWarm/cold and hot/writable warm as two separate sets of capabilities.

### F55.3 Zero-ETL quickstart

- **Point:** OpenSearch Ingestion copies DynamoDB or DocumentDB (or S3) into OpenSearch. The mapping assistant
  (`/fuse/mapping/suggest`) and the Event/Field mappings then turn those indices into a graph. This matches the
  project's premise: your data stays where it lands, and nothing is copied again.
- **Research:** a blueprint with a DynamoDB table, a pipeline and the engine; which document shapes the assistant
  handles well; and how fresh the graph is (pipeline delay plus refresh).
- **Unknowns:** how Ingestion names indices and ids, and whether they are stable enough to serve as graph keys.

### F55.4 Managed storage (OR1/OR2/OM2)

- **Point:** relations are stored twice (one document per end), so YANG-DB writes about twice the data. With
  segment replication, replicas copy segments instead of indexing again, and S3 holds the durable copy. Bulk loads
  and write-heavy tenants should gain.
- **Research:** load the S4 or LDBC data and run the e2e query set on or2 against r7g at the same price. Measure
  load time, query latency and cost per month.
- **Unknowns:** the minimum OpenSearch version and the replica rules on these instance families; the cost of the
  extra S3 requests.

### F55.5 OpenSearch Serverless compatibility mode

- **Point:** an `aoss` mode that leaves out what Serverless ignores or refuses: shard and codec settings, and the
  cluster-level calls. It also needs to tolerate a refresh delay of a few seconds (a "save results, then aggregate"
  flow has to wait). One collection per tenant fits a multi-tenant offering. F52 (agent retrieval) already depends on
  this.
- **Research:** list every OpenSearch call the engine makes and check each against Serverless's supported APIs,
  especially scroll, point-in-time, `_refresh` and custom `_id` (search collections). Then run the e2e suite on a
  Serverless collection.
- **Unknowns:** the minimum OCU charge against a small provisioned domain for a steady load; where they break even.
  **Update (2026-12-19, unchecked):** AWS announced next-generation Serverless; test against it as it is now, not
  against the older limits listed above.

### F55.6 Iceberg export (S3 Tables) and F31 offload

- **Point:** export vertices, edges and saved results (`projection_*`) as Iceberg tables for Athena, Spark or a
  bulk load into Neptune Analytics. Use the same tables as the store between stages of F31, so deep multi-hop joins
  run on EMR Serverless and leave the search cluster alone.
- **Research:** the table layout (one per entity type and relation type, partitioned like the indices); an export
  route or job; and the point at which an F31 stage on Spark beats the engine (measured, not assumed).
- **Unknowns:** whether OpenSearch Ingestion or a direct OpenSearch-to-S3-Tables path can do the export without
  engine code.

### F55.7 Cold-storage rehydration on demand

- **Point:** cold indices can't be searched until they're moved back to warm. When a query's time range reaches a
  cold partition, the engine starts the move and answers "pending" with a query id. The answer is read later through
  the existing cursor and projection flow.
- **Research:** how long a move takes for typical partition sizes; how the answer says which partitions were
  pending; and the permissions involved.
- **Depends on:** F55.2.

### F55.8 Federated hops through direct query on S3

- **Point:** a hop over data kept only in S3 is translated into an asynchronous direct-query SQL/PPL job instead of
  an index search, so the graph reaches data that was never indexed.
- **Research:** which hops can be translated (filters on a single relation), how slow they are, and how they combine
  with F31 stages.
- **Unknowns:** the direct-query API's limits and cost model. Large and speculative: last in the order.

## How this would be offered

The combined pitch: **"a graph over the OpenSearch data you already have, priced by tier."** Hot recent subgraphs
answer interactively, warm history answers more slowly, cold history answers on request, deep analytics runs on
Iceberg, and all of it runs on Graviton. The AWS guide would gain a "Storage tiers" section once F55.2 lands.
