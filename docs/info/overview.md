# YANG-DB at a glance

What YANG-DB does, and where it fits among graph tools. This material used to sit on the
[project site](https://yang-db.github.io/yang-db/); the site now keeps only the short version and links here.

## Features

- **Ontology-driven model.** Entities, relationships, properties and enums are defined in JSON and registered through
  the catalog API. The [mapping assistant](../tutorial/map-your-indices.md) suggests one from the indices you already
  have; OWL and SQL DDL importers can also generate a starting ontology.
- **Four front-ends.** Cypher is the main language. GraphQL queries a schema generated from the ontology, SPARQL
  handles `SELECT` over triples, and V1 is the native JSON format with a [published spec](../spec/v1/README.md).
- **Cost-based planner.** Counts from the indices decide where a pattern starts and which way it is walked, so the
  selective end goes first.
- **Physical layouts.** Static, time-partitioned, unified, nested and redundant, plus event, derived and field
  mappings for indices that are used as they are (logs, traces, flights). Each type maps to the index layout it
  already has, and a filter on a partition field skips partitions that can't match. See
  [IndexProvider](components/IndexProvider.md).
- **Paged cursors, saved results.** Results come back as paths, a graph or projections, page by page, with an opt-in
  Point in Time snapshot. A long query can also save its results in OpenSearch once, then be paged and aggregated
  later, with no second store. See [long-running queries](../tutorial/sample/dragons/long-running-queries.md).
- **REST + OpenAPI 3.1.** Every operation is a REST call, with a Swagger UI. See the [REST API](api.md).
- **Explain everything.** Each query exposes its parsed V1 form, its abstract syntax graph and the plan the engine
  chose, as REST resources you can inspect or visualize.
- **Pluggable.** Query languages and service modules are extensions. GraphQL itself ships as a plugin, built on the
  same contract you would use for your own.

## How a query runs

Every front-end compiles to the same abstract syntax graph, so the planner, the traversal and the execution against
OpenSearch are shared by all four languages:

1. **Query text**: Cypher, GraphQL, SPARQL or V1 JSON, sent to the REST API.
2. **ASG**: an abstract syntax graph, checked against the ontology and rewritten.
3. **Plan**: cost-based; index counts choose the start and the direction of each hop.
4. **Traversal**: the plan becomes a TinkerPop traversal, run by `unipop` controllers.
5. **OpenSearch**: bulked `terms` searches over REST, scrolling only past 10,000 hits.
6. **Cursor**: paged results as paths, a graph or projections, kept for a TTL.

The [life of a query](../tutorial/architecture/query-lifecycle.md) follows one query through every module.

## Compared with other graph tools

YANG-DB isn't a replacement for a native graph database. It's for when the data is already in OpenSearch and you'd
rather query it there than copy it somewhere else.

| | YANG-DB | Amazon Neptune | Neo4j | JanusGraph |
|---|---|---|---|---|
| Where the graph lives | Your existing OpenSearch indices | Neptune's own managed storage | Neo4j's native graph store | Cassandra, ScyllaDB, HBase or BerkeleyDB; OpenSearch as an optional index |
| Data must be loaded or synced | **No**: the ontology maps onto the indices | Yes (bulk loader from S3, or writes) | Yes (import or writes) | Yes |
| Query languages | Cypher, GraphQL, SPARQL, V1 | Gremlin, openCypher, SPARQL | Cypher | Gremlin |
| Writes through queries | No; bulk load API (planned: F6) | Yes | Yes, with transactions | Yes |
| Variable-length paths | Yes, in Cypher: `[:T*n..m]` with an upper bound, all paths (0.19.0) | Yes | Yes | Yes (`repeat()`) |
| Graph algorithms | Not yet (planned: F11) | Neptune Analytics | Graph Data Science library | Spark graph computer |
| Full-text and aggregations | Aggregations over saved results; full-text filters through V1 (`match`, `match_phrase`, `query_string`, fuzzy) and Cypher string operators from 0.13.0; full-text predicates in Cypher (`search.match` and others) from 0.13.0 and `search.score` ordering from 0.14.0; [use cases](https://yang-db.github.io/yang-db/examples/search/) | Through an OpenSearch integration | Full-text indexes | Through the mixed index |
| License | Apache 2.0 | Managed service | GPLv3 Community; commercial Enterprise | Apache 2.0 |

**A good fit when**
- the data is already in OpenSearch and is the source of truth;
- you need multi-hop questions over it: who owns what, which accounts share a device, which hosts an alert touched;
- you want graph queries on the same cluster as your search and dashboards;
- copying the data into a second store is too costly, too slow or not allowed.

**Look elsewhere when**
- you need transactional writes through the query language;
- your questions are unbounded paths or graph algorithms such as shortest path, PageRank or community detection;
- you need JWT or single sign-on (OIDC) on the API: it takes basic auth and API keys only ([API authentication](auth.md));
- the graph doesn't otherwise belong in OpenSearch.

## Performance

Graph queries run as a few batched searches, not a flood of round trips. Version 0.10 sends 61% fewer requests to
OpenSearch than 0.9.1 (1,374 against 3,543 for the 31 tutorial queries) with the same results, and 12% lower summed
p50 latency. Method and per-query numbers: [benchmark.md](../benchmark.md).

## On Amazon OpenSearch Service

YANG-DB runs next to a managed domain as one more service in your VPC, over HTTPS. The blueprint signs requests with a
SigV4 sidecar, and since 0.16.0 the engine can sign them itself (`opensearch.auth.type = sigv4`). The full guide, with what fits today and
what to plan for: [deploy/aws.md](../deploy/aws.md).
