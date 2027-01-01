# YANG-DB

[![CI](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fyang-db.github.io%2Fyang-db%2Fcoverage-badge.json)](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml?query=branch%3Amain)
[![CodeQL](https://github.com/YANG-DB/yang-db/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/YANG-DB/yang-db/actions/workflows/codeql.yml)
[![Docs site](https://github.com/YANG-DB/yang-db/actions/workflows/pages.yml/badge.svg)](https://yang-db.github.io/yang-db/)

[![Latest release](https://img.shields.io/github/v/release/YANG-DB/yang-db)](https://github.com/YANG-DB/yang-db/releases/latest)
[![OpenSearch 3.10.1](https://img.shields.io/badge/OpenSearch-3.10.1-005EB8?logo=opensearch&logoColor=white)](https://yang-db.github.io/yang-db/releases.html)
[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](https://yang-db.github.io/yang-db/releases.html)
[![Docker image](https://img.shields.io/badge/docker-ghcr.io%2Fyang--db%2Fyang.db-2496ED?logo=docker&logoColor=white)](https://github.com/YANG-DB/yang-db/pkgs/container/yang.db)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

[![Last commit](https://img.shields.io/github/last-commit/YANG-DB/yang-db/main)](https://github.com/YANG-DB/yang-db/commits/main)
[![Contributors](https://img.shields.io/github/contributors/YANG-DB/yang-db)](https://github.com/YANG-DB/yang-db/graphs/contributors)
[![Stars](https://img.shields.io/github/stars/YANG-DB/yang-db?style=flat)](https://github.com/YANG-DB/yang-db/stargazers)

**Project site:** [yang-db.github.io/yang-db](https://yang-db.github.io/yang-db/): an interactive query explorer, interactive examples ([Dragons](https://yang-db.github.io/yang-db/examples/dragons/), [Flights](https://yang-db.github.io/yang-db/examples/flights/) and [OpenTelemetry traces](https://yang-db.github.io/yang-db/examples/otel/)), the architecture, notes for Amazon OpenSearch Service users and a quickstart. Which release runs on which OpenSearch and Java, and what each can do: [releases and compatibility](https://yang-db.github.io/yang-db/releases.html).

**YetAnotherNonNativeGraph-DB** — a graph query engine that adds an ontology-driven property-graph layer on top of
[OpenSearch](https://opensearch.org/) indices. Model your domain as entities and relationships, map them onto
existing (or generated) OpenSearch indices, and query them as a graph, without moving the data into a separate
graph database.

- **Logical ontology over physical indices** — entities, relationships and enumerations are mapped onto OpenSearch
  indices through an index provider (static, time-partitioned, unified, nested, or redundant layouts).
  See [IndexProvider](docs/info/components/IndexProvider.md).
- **Several query front-ends** — the native V1 query language, plus Cypher, GraphQL and SPARQL translators
  (read queries; coverage differs, see [Limitations](#limitations)). Ontologies are defined as JSON and registered
  through the catalog API.
- **Cost-based planning** — queries are compiled into an execution plan using index statistics, then translated
  into TinkerPop graph traversals executed against OpenSearch.
- **REST API with Swagger UI**, paged cursors, and query-result projections.
- **Saved results** — a long query can save its results in OpenSearch, then be read back page by page and
  aggregated later without running again (0.10.1 on OpenSearch 2.19; 0.12.0 on 3.x). See the
  [long-running queries tutorial](docs/tutorial/sample/dragons/long-running-queries.md).

> **Status (2026):** the project is being revived after a few quiet years. `main` builds against
> OpenSearch **3.10.1** (JDK 21). The latest release is
> [0.23.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.23.0) (OpenSearch 3.10.1, Java 21; materialized business entities (off by default), R2RML and RML import, counts over a hop to a derived end computed by OpenSearch, Cypher values that were read as text now refused (Q119), a 409 when a query takes another caller's id (Q120), consistent-cursor fixes; client-visible changes are in the notes), after [0.22.2](https://github.com/YANG-DB/yang-db/releases/tag/v0.22.2) (OpenSearch 3.10.1, Java 21; a patch: parallel queries, dates with a zone, shared ids, CSV loads and id filters, see the notes), after [0.22.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.22.1) (a patch for Q107: loads in parallel could store wrong dates, every release up to 0.22.0 is affected) and [0.22.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.22.0), which brought counts and aggregates in Cypher (`count`, `sum`, `avg`, `min`, `max` with grouping, a new `table` result type that needs Python client 0.22 or later), a search OpenSearch answered only in part is now an error, and fixes Q96b to Q99 and Q101 to Q106 (client-visible, see the notes; the multi-engine check is not run on AWS); 0.21.0 brought multi-engine cursors (a cursor on a Point in Time continues on another engine task or after a restart; verified locally in Docker, **not** on AWS, so keep sticky sessions on), a failed search is now an error instead of an empty answer (client-visible, see the notes), and fixes Q60 and Q88; 0.20.0 brought class hierarchies at query time, a faster projection write (parallel bulks), the ICIJ Offshore Leaks showcase, and fixes Q60 to Q62, Q65, Q68 to Q74 (client-visible, see the notes; nothing in it has run on AWS); 0.19.0 brought variable-length Cypher paths (`[:T*n..m]`), the MCP server over streamable HTTP, an engine load report, a streamed CSV load, and the IMDb, LDBC and fraud showcase pages (see the notes; paths, MCP over HTTP and the load report have not run on AWS); 0.18.0 (patch 0.18.1) brought the Python client, the MCP server with a traversal budget, text search with Amazon Bedrock, a cursor that works after an engine restart, and error statuses that say what they are (client-visible, see the notes; the AWS smoke test ran at small and medium scale, not every new fix on AWS); 0.17.0 (patch 0.17.1) brought GraphRAG on OpenSearch: `knn` vector search as the start of a pattern, traversal budgets, subgraph, ranked and neighbourhood cursors, and a read-only MCP server for agents (not yet run on a real AWS domain, see the notes); 0.16.0 brought API authentication, credentials towards OpenSearch, queries, cursors and pages that survive a restart, and quoted string values in Cypher (breaking); 0.15.0 brought `shortestPath()` and `?profile=true`, and 0.14.0
> made Cypher `RETURN` return only what it lists, 0.13.0 brought full-text search inside graph queries, and 0.12.0 your existing indices as a graph, with a [mapping assistant](docs/tutorial/map-your-indices.md). For OpenSearch 2.19, use
> [0.10.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.10.1) (branch `release/0.10.x`); [0.8.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.8.0)
> is the last on OpenSearch 1.3. Each has a ready-built distribution attached. The full build is green (about 1,300 tests, integration suites
> included; each [CI run](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml) shows the exact count), and
> every documented tutorial query passes end to end on Docker
> ([e2e suite](docker/e2e/README.md)). A stabilization pass fixed the tutorial data loader, relationship identity and direction, time
> partitions and JSON responses. Progress and open issues are in [docs/revival/](docs/revival/ROADMAP.md).

## Requirements

| | |
|---|---|
| Java | **JDK 21** for building, testing and running: the code compiles to Java 21, as OpenSearch 3.x's client does. CI builds and tests on it on every pull request, and the Docker image runs the engine on Temurin JDK 21. Releases up to 0.10.x also run on JDK 11 |
| Maven | 3.6 or later (CI uses 3.9) |
| OpenSearch | **3.x** (tested against 3.10.1) for 0.11, 0.12, 0.13, 0.14, 0.15, 0.16, 0.17 and `main`; 2.19 for 0.9 and 0.10; 1.3 for the 0.8 line. See [Limitations](#limitations) |
| Docker | with `docker compose`, for the quickstart |
| Python 3 | standard library only, for the data loader, the e2e suite and the benchmark |

## Quickstart

Run the prebuilt image (published to the GitHub container registry for each release from 0.9.1 on) next to
OpenSearch 3.10.1 and OpenSearch Dashboards:

```bash
cd docker
YANGDB_IMAGE=ghcr.io/yang-db/yang.db YANGDB_TAG=0.23.0 docker compose -f docker-compose-os.yml up -d
curl http://localhost:8888/fuse/health
```

On OpenSearch 2.19, run 0.10.1 instead: `OS_VERSION=2.19.7 OSD_VERSION=2.19.7 YANGDB_TAG=0.10.1` with the same command.

Or build the image yourself from this checkout (JDK 21 and Maven); it runs on OpenSearch 3.10.1. The build takes a couple of minutes once Maven has
downloaded the dependencies. Measured disk use: about 0.8 GB for the Maven repository, 0.9 GB for the build, and
about 5 GB of images (OpenSearch 2 GB, Dashboards 2.4 GB, YANG-DB 0.8 GB):

```bash
cd docker
./buildDocker.sh Dragons
docker compose -f docker-compose-os.yml up -d
```

Load the Dragons tutorial data and check every documented example query against it (Python 3, standard library only):

```bash
python3 docker/e2e/doc_queries.py --load --reset
curl -H 'Accept: application/json' \
  'http://localhost:8888/fuse/query/cypher/run?ontology=Dragons&cypher=MATCH%20(d:Dragon)%20RETURN%20*'
```

Then try the **Dragons playground** at http://localhost:8888/dragons/swagger: one click loads the tutorial data,
and every tutorial query is ready to run from a list. The full API reference (OpenAPI 3.1) is at http://localhost:8888/swagger. Full details in [docker/README.md](docker/README.md),
and the [Dragons tutorial](docs/tutorial/sample/dragons/README.md) walks through creating the ontology,
[loading data](docs/tutorial/sample/dragons/load-data.md) and
[querying it](docs/tutorial/sample/dragons/query-the-data.md).

## Building from source

```bash
mvn clean install                          # core modules, with tests (JDK 21)
mvn clean install -P core,dragons-assembly # also builds examples/ and the distribution into distrib/dragon
mvn clean install -DskipTests -P core,dragons-assembly   # the distribution only, about 2 minutes
```

**Tests.** `mvn test` runs the unit tests *and* the integration tests: classes named `*IT` and the suites start an
embedded OpenSearch node in the same Maven run (surefire runs every test class; there is no separate failsafe
`verify` step). The embedded node uses ports 9200/9300 by default, and the suites refuse to run if an OpenSearch is
already listening there, to protect its data: stop it, or pick free ports with
`-Dfuse.test.http.port=19200 -Dfuse.test.transport.port=19300`. CI runs `mvn clean test` and the Docker end-to-end
suite on every pull request and shows the test counts and the line coverage in each run's summary. Every ignored test
states its reason, which CI checks: see [IGNORED_TESTS.md](docs/revival/IGNORED_TESTS.md).

**Coverage.** Every test JVM runs the JaCoCo agent. After `mvn test`, `bash .github/scripts/coverage.sh` merges the results
of all modules into one report in `coverage/` (HTML, XML, and `coverage.json` with the percentages), so code that one
module's tests exercise in another module counts too. The coverage badge at the top shows the line coverage of the
latest CI run on `main` that passed: the site's deployment publishes it (`docs/coverage-badge.json`).

| Module | What it contains |
|---|---|
| [`fuse-model`](fuse-model/README.md) | The shared data model: ontology, index provider, V1 query, ASG, plans, REST requests, results |
| [`fuse-extension-api`](fuse-extension-api/README.md) | The plugin contract (`YangDbExtension`, `QueryLanguages`) |
| [`fuse-core`](fuse-core/README.md) | Contracts and the query lifecycle (`QueryDriverBase`), ontology providers, schema importers (OWL, SQL DDL), Java client |
| [`fuse-asg`](fuse-asg/README.md) | Cypher and SPARQL → ASG translators, ASG rewrite and validation |
| [`fuse-dv`](fuse-dv/README.md) | The OpenSearch data view: schema-aware rewrites (`asg`), the cost-based planner (`epb`), plan → traversal (`gta`), traversal execution (`unipop`), drivers, cursors and loaders (`core`), offline statistics (`stat`) |
| [`unipop-core`](unipop-core/README.md) | The TinkerPop graph that runs traversal steps through controllers |
| [`fuse-opensearch-client`](fuse-opensearch-client/README.md) | The REST bridge: the `Client` interface over OpenSearch's REST API |
| [`fuse-service`](fuse-service/README.md) | REST server and Swagger UI |
| [`fuse-geojson`](fuse-geojson/README.md) | GeoJSON support |
| [`fuse-test`](fuse-test/README.md) | Test framework with an embedded OpenSearch node |
| [`extensions/graphql`](extensions/graphql/README.md) | The GraphQL language, as a plugin |
| [`extensions/mapping`](extensions/mapping/README.md) | The mapping assistant: suggests an ontology and index provider for existing indices, as a plugin |
| [`fuse-mcp`](fuse-mcp/README.md) | The MCP server for AI agents: a read-only client of the REST API, run next to the agent |
| [`distribution`](distribution/README.md) | Assembles the runnable engine (with the Dragons sample configuration) into `distrib/dragon`; the Docker image is built from it. Built with `-P dragons-assembly` |
| [`examples/dragons`](examples/dragons/README.md) | The Dragons sample domain: the `DragonsModule` service extension (`ext`) and the tutorial data generator (`datagen`). Not part of the default build |

Each module has a `README.md` in its folder (linked above) describing its purpose, responsibilities and place in the
architecture. How the modules work together, and the path of a query through them, are explained in the
[architecture tutorial](docs/tutorial/architecture/README.md).

## Documentation

- [Project overview](yang-db-high-level.md)
- **[Architecture tutorial](docs/tutorial/architecture/README.md)**: [the modules](docs/tutorial/architecture/modules.md) and
  [the life of a query](docs/tutorial/architecture/query-lifecycle.md), from text to results
- Older component notes: [Architecture](docs/info/components/architecture.md) · [Ontology](docs/info/components/ontology.md) ·
  [Query language](docs/info/components/query_language.md) · [Execution planner](docs/info/components/execution_planner.md)
- [REST API](docs/info/api.md)
- **[Run on Amazon OpenSearch Service](docs/deploy/aws.md)**: a graph layer next to an existing domain (ECS, SigV4 sidecar, CloudFormation)
- **[Long-running queries](docs/tutorial/sample/dragons/long-running-queries.md)**: run once, keep the results in OpenSearch, page and aggregate them
- **[Releases and compatibility](https://yang-db.github.io/yang-db/releases.html)**: OpenSearch, Java, Docker images and features by release
- **[Benchmark](docs/benchmark.md)**: latency and OpenSearch work per query, compared across releases and OpenSearch versions
- [Revival roadmap](docs/revival/ROADMAP.md) · [Known issues](docs/revival/KNOWN_ISSUES.md) ·
  [Live status](docs/revival/STATUS.md)

### Cypher support notes
- Which openCypher features work, and which are refused, feature by feature with a linked test: [Cypher compatibility](https://yang-db.github.io/yang-db/cypher-compatibility.html) (generated from [cypher-coverage.yml](docs/spec/cypher-coverage.yml)).
- Node label union `(n:A|B)` is not supported (openCypher 9 grammar). Use `MATCH (n) WHERE n:A OR n:B`.
- Cyclic patterns, which close a loop back to an already-matched node, are rejected with an explicit error.
- `RETURN` accepts `*`, whole pattern variables (`RETURN p, o`), properties of them (`RETURN d.name`, checked against
  the ontology) and the legacy `distinct(x)`. What it lists is recorded on the query (`AsgQuery.returnSpec`) and the
  answer holds only that (7.11b; `RETURN *` is everything, as before). Elements that aren't listed are still matched
  and filtered, but not returned and not fetched from OpenSearch. Per cursor, for
  `MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p, d.name`: `paths`, `forwardPaths`, `findPaths`, `inner` and
  `hierarchyFlatten` rows have `p` with all properties and `d` with only `name` (ids, types and tags always), no `o`;
  `graph`, `graphHierarchy` and `projection` hold those elements, and a returned relationship (`RETURN o`) brings its
  unreturned ends in as id-only entities, so no edge dangles; `csv` columns follow `RETURN` (`p.id`, `p.<each
  property>`, `d.name`; an explicit `csvElements` wins); `count` counts the returned elements only. Every cursor returns one row per distinct match (7.13): a path that uses one relationship twice is not a match, and a match that comes again (every variable bound to the same element) is dropped, across pages. It refuses, with `Unsupported Cypher RETURN`, aliases (`AS`), `RETURN DISTINCT`,
  functions and expressions, path variables, unknown variables or properties, and `ORDER BY` / `SKIP` / `LIMIT`
  (they used to be silently ignored, Q34), except `ORDER BY search.score(n) DESC [LIMIT k]` on a pattern of one node
  with a search predicate. Accepted: one non-optional `MATCH` with its `WHERE` (several comma-separated patterns, fixed
  hops, `shortestPath` and `[:T*n..m]` below) and one `RETURN`. Refused with `Unsupported Cypher clause` (Q35), the
  tests prove it for these: a second `MATCH`, `OPTIONAL MATCH`, `WITH`, `UNWIND`, `UNION`; the translator refuses any
  other clause the same way (it accepts only the first `MATCH` and the `RETURN`). Open gaps in valid Cypher: untyped
  relationships `-[r]->` may fail validation (Q41), `exists { … }` and `CALL … YIELD *` fail to parse (Q42), and a few
  patterns crash instead of running or being refused (Q43), see
  [KNOWN_ISSUES](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/KNOWN_ISSUES.md).
- Text filters (ROADMAP F34): `CONTAINS`, `STARTS WITH`, `ENDS WITH` and `=~` compare the whole value,
  case-sensitive (on 0.12.0 and earlier only `=~` works, and a text filter on a hop's target can return nothing:
  KNOWN_ISSUES Q27–Q29, Q32).
- Full-text search (from 0.13): `search.match(x.p, 'words')`, `search.match_phrase`, `search.query_string` and
  `search.fuzzy` run OpenSearch's query of the same name on the property's analysed text, at any position in a
  pattern, and combine with `AND`, `OR` and `NOT`:
  `MATCH (d:Dragon)<-[:Own]-(p:Person)-[:MemberOf]->(g:Guild) WHERE search.match(g.description, 'tenetur') RETURN *`.
  They take a property and a string; options such as `{fuzziness: 1}` are not supported yet. V1 has the same
  filters as operators (`match`, `match_phrase`, `query_string`, `fuzzy eq` and their `not` forms).
- Top matches by relevance (0.14): `MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC LIMIT 5` returns the best matches first, from one scoring OpenSearch search. The pattern is one node with at least one search predicate joined by `AND`; its other conditions only filter. `LIMIT` is optional (1 to 10000; without it, the 10000 best). `ASC`, `SKIP`, any other `ORDER BY`, more than one node and `RETURN search.score(n)` are refused (returning the score is not supported yet).
- Vector similarity (0.17, F16): `MATCH (d:Doc)-[:About]->(t:Topic) WHERE knn(d.embedding, $v, 10) RETURN *` finds
  the 10 nearest documents to the vector by OpenSearch k-NN (one scoring search of size 10, the exact 10 nearest
  overall; the node's other `AND`-ed conditions become the knn query's `filter`, so they are the 10 nearest among the
  matches), and the pattern expands from them. The vector is a `$parameter` (send `"parameters": {"v": [...]}` with
  `POST /query/cypher`) or a list literal (`[0.1, 0.2, ...]`, also on `/query/cypher/run`); `k` is 1 to 10000.
  `search.knn(...)` is the same function. `ORDER BY search.score(d) DESC [LIMIT n]` orders a single-node knn query by
  similarity. One knn per query, on a node, not under `OR` or `NOT`. The field is an OpenSearch `knn_vector`; an
  ontology property of type `knn_vector(384)` (or `knn_vector(384, l2, faiss)`) generates that mapping (default
  `cosinesimil`, `lucene`) and `index.knn: true`. Only one `MATCH` clause is translated, so write the whole pattern in
  it.
- `NOT` of a single condition is its negated filter: `NOT d.name CONTAINS 'rax'`, `NOT p.height > 180`,
  `NOT (a OR b)`. `NOT` of `=~`, of a label or of a count filter is refused, and so is any `WHERE` condition the
  translator can't express, such as an unknown function; before 0.13 they were dropped without an error (Q33).
  A value in `WHERE` or in a property map must be a literal (`'a'`, `5`, `-5`, `true`, and a list of them after `IN`):
  a parameter, another property, an expression or `null` is refused, and so is a `=~` pattern with any
  regular-expression syntax but `.*`; up to 0.22.2 they were read as text without an error (Q119).
  Like `<>`, a negated filter also keeps the nodes that don't have the property.
- A count filter (`WHERE count(r) > n`) counts all of the start node's relationships; row filters on the far end
  only restrict which neighbours are returned.

## Limitations

- **OpenSearch versions.** 0.11.x, 0.12.x, 0.13.x, 0.14.x, 0.15.x, 0.16.x, 0.17.x and `main` run on OpenSearch **3.x** (built and tested against 3.10.1, JDK 21); 0.9.x and
  0.10.x run on **2.19.x** (tested against 2.19.7). All of them use the REST API. 0.8.x runs on 1.3 (transport client). Elasticsearch is no longer
  supported; the last Elasticsearch-based code is the frozen `master` branch.
- **Query languages.** All front-ends are **read-only**: data is loaded through the load API (CSV files or a JSON graph), not
  through queries.
  - **Cypher** is the main language: `MATCH … WHERE … RETURN` over node and relationship patterns, with property
    filters, `AND`/`OR` and count filters. Only `MATCH` queries are translated: no write clauses
    (`CREATE`, `MERGE`, `SET`, `DELETE`), no label unions `(n:A|B)`, no cyclic patterns (see the notes above). Paths: only `shortestPath((a:L)-[:T*..n]-(b:L))` (0.15, one path, n up to `query.shortestPath.maxHops`, default 4, same-label ends both filtered, count cursor refused); general variable-length paths `[:T*n..m]` (0.19.0, Cypher only): all paths, nodes may repeat, a relationship once per path, one row per path, the upper bound required (`*` and `*n..` refused) and at most `query.variableLength.maxHops` (default 5, allowed 1 to 8), a label and a filter on a node of the pattern, the paths, forwardPaths, graph, csv and count cursors (projection, subgraph and neighbourhood refused), limited by the `maxPaths` and other traversal budgets (the cost on a large graph is not measured); `allShortestPaths` is refused. Refusals reach `/run` as HTTP 400 with the right message (0.16.0; KNOWN_ISSUES Q39).
  - **GraphQL** (an extension): queries against a schema generated from the ontology; no mutations.
  - **SPARQL**: `SELECT` over triple patterns, translated against the ontology. It is the least tested front-end:
    it isn't part of the e2e suite, and 19 of its translator tests are ignored (9 use predicates the test ontology
    lacks, 4 have invalid SPARQL text, 6 expect a different translation or fail against the current translator; the reasons are on each test).
  - **V1**, the native JSON query format, covers what the planner supports. "SQL support" is a DDL importer that turns
    table definitions into an ontology; it doesn't run SQL queries.
- **Consistency.** By default each search of a query sees the index as it is when that search runs, so a query's
  steps and later pages can see writes made in between. For one snapshot per query, set `opensearch.paging.mode = pit`
  in `application.conf`, or send `"consistent": true` in a cursor request: the query then reads an OpenSearch Point in
  Time (it holds a server-side context per shard while the cursor has pages left; OpenSearch allows 300 per node).
- **Security.** Since 0.16 the REST API can ask for credentials (`fuse.auth.enabled = true`, off by default): basic
  auth for operators, API keys (`Authorization: ApiKey ydb_...`) for programs, roles `read` and `admin`; see
  [API authentication](docs/info/auth.md). It serves plain HTTP, so terminate TLS in front of it; there is no
  multi-tenancy and no per-owner access yet (F14). It connects to OpenSearch over HTTP or HTTPS
  (`https://host:port` in `opensearch.hosts`) and can send credentials since 0.16
  (`opensearch.auth.type = basic` or `sigv4`, default `none`; see the [AWS guide](docs/deploy/aws.md#credentials-towards-opensearch-f1b)). The quickstart disables the OpenSearch security plugin: for local use only.
- **Scale.** Each query keeps its results in the engine's memory until it's deleted or unused for its TTL (5 minutes by default),
  and a single CSV load is one bulk request. Measured numbers are in the [benchmark](docs/benchmark.md); open issues
  in [KNOWN_ISSUES.md](docs/revival/KNOWN_ISSUES.md).

## Related repositories

- [YANG-DB/knowledge-graph](https://github.com/YANG-DB/knowledge-graph) (formerly `open-graph`): an earlier
  experiment with a knowledge-graph engine on OpenSearch, last updated in March 2023 and not maintained. This
  repository, `yang-db`, is the active project.

## Contributing

Contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md).
Open pull requests against `main`; `master` is a frozen 2019 snapshot.

## License

[Apache License 2.0](LICENSE)

## Maintainer

YANG-DB is created and maintained by **Lior Perry** —
[LinkedIn](https://www.linkedin.com/in/lior-perry-yang-db/) · [Portfolio](https://yang-db.github.io/yang-db/portfolio.html) ·
[OpenSearch community](https://opensearch.org/author/lior-perry/)
