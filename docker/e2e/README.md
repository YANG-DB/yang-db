# End-to-end doc-query suite

Checks that every example query in the Dragons docs returns the right result against the
[quickstart stack](../README.md). Python 3, standard library only.

```bash
docker compose -f docker/docker-compose-os.yml up -d          # or `start` if the containers exist
python3 docker/e2e/doc_queries.py --load --reset               # load the tutorial data, then run every query
```

- `load_tutorial.py` runs the documented init sequence - `idgen/init` → `POST catalog/ontology` (Dragons.json) →
  `load/ontology/Dragons/init` → `csv/load?directive=INSERT` for every CSV in
  [docs/tutorial/sample/dragons/csv](../../docs/tutorial/sample/dragons/csv) - and then compares the stored document
  counts with the CSV row counts. `--reset` drops the Dragons indices first (`INSERT` rejects ids that already exist,
  so a reload needs it). Run it on its own to just load the data.
- `doc_queries.py` computes each query's expected result from the documents **stored in OpenSearch** (not from the
  CSVs), runs the query through `/fuse/query/cypher/run` (the GraphQL examples through `/fuse/query/graphQL/run`), and
  compares the number of distinct entity ids per type and of distinct relationship ids. It also checks the cursor types
  (`count`, `graph`, `csv`, `forwardPaths`, `projection`, `subgraph`; the `projection` check writes into `projection_dragons`, and a second one saves FlightEvents rows into
  `projection_flightevents` and aggregates them: one saved-results index per ontology, F22.3; the `subgraph` check
  compares its distinct nodes and edges, and their hops, with the `forwardPaths` rows of the same query, F27; the
  `neighbourhood` check searches, aggregates and runs knn among the dragons around one person, each answer computed
  from the stored documents or by OpenSearch over the same ids, F29). The fraud check (`fraud_check`, S5) generates
  [examples/fraud](../../examples/fraud)'s transfers, loads them and runs the fraud page's queries against an oracle
  computed from the generated rows, variable-length ones row for row, then the traversal budgets on its payment hub. The
  Offshore Leaks check (`icij_check`, S6) does the same for [examples/icij](../../examples/icij)'s generated stand-in
  (fuzzy name start, fixed patterns, same-company paths, budgets on a nominee company).
  Without `--load` it runs against whatever data is loaded. `--only Q2 QE` runs a subset.

Output per query: `PASS`, `FAIL` or `ERROR`. A failure caused by an open issue in
[KNOWN_ISSUES.md](../../docs/revival/KNOWN_ISSUES.md) prints the issue ids, e.g. `FAIL (known: Q1, Q4)`.
`PASS (vacuous: expected nothing)` means the expected result is empty, so the check proves little. The exit code
is non-zero if anything is not passing, known or not.

**Expected failures.** The text-filter check (`text_filter_check`) runs cases that open issues still break. Each one
names its issues and prints `XFAIL (Q27)` without counting as a failure. When a fix makes it pass, it prints `XPASS` and
does count, so the fix PR also removes the marker and closes the issue.

The same check runs every use case of the search example page
([docs/examples/search/data.js](../../docs/examples/search/data.js)), each against its expected answer computed from
OpenSearch (`page_truth` in `doc_queries.py`). A case added to the page without an expected answer fails.

Options: `--fuse` (default `http://localhost:8888/fuse`), `--opensearch` (default `http://localhost:9200`).

## The example pages' recordings
`record_example_pages.py` runs every query of the example pages ([docs/examples](../../docs/examples)) against a
running engine, fails if one errors or returns nothing, and records the results into each page's `recorded.js`, which
the page shows to visitors without an engine. Run it after changing a page's queries, with Dragons and Flights loaded:

```bash
python3 docker/e2e/load_tutorial.py --reset && python3 examples/flights/load_flights.py --reset
python3 examples/otel/load_otel.py --reset && python3 examples/fraud/load_fraud.py --reset
python3 examples/icij/load_icij.py --reset
python3 docker/e2e/record_example_pages.py
```
It writes into each ontology's `projection_<ontology>` index and deletes what it wrote.
The class hierarchies page (`hierarchies`, F47) first registers its ontology with `register_animals.py`, and each of its
class queries is also run for each subtype and must return the same rows together.

## A query on a missing index is an error (Q87)
`missing_index.py` queries a small ontology with no index provider, with one that names a missing index, and with that
index empty and then closed, and with the name as an alias of two indices of which one has no active shard (Q103: a
partial answer is an error; the cluster is red until the check ends). Run it once per engine: the provider stays registered.

```bash
python3 docker/e2e/missing_index.py
```

## The engine builds materialized entities (F51.3)
`materialized_entities.py` checks that the four calls are refused while `fuse.materialized.enabled` is unset, turns it on with
`--enable-cmd`, and then builds, refreshes and drops entities on the real OpenSearch, a rebuild behind an alias included. The
command is in the script's docstring.

## A restart keeps a posted index provider (Q86)
`provider_restart.py` registers a small ontology and its index provider, restarts the engine and requires the same
provider and the same rows:

```bash
python3 docker/e2e/provider_restart.py --restart-cmd "docker restart dragons-graph"
```

## A restart keeps the plans of saved queries (Q60)
`plan_restart.py` saves queries with count filters, `distinct` and no aggregation on the tutorial data, restarts the
engine and requires a new cursor on each to return the same rows:

```bash
python3 docker/e2e/plan_restart.py --restart-cmd "docker restart dragons-graph"
```

## A cursor continues on another engine (F35.3b)
`cursor_handover.py` needs a second engine on the same OpenSearch. It opens cursors on a Point in Time on the first and
reads them on from the second: refused with 409 and a `Retry-After` while the first engine's lease runs, then continued
with exactly the rows one engine returns alone; again after a restart of the first engine. It also checks that two
engines never give the same cursor id, and that on one engine a graph cursor and an async projection keep their Point in
Time until the last of 10,500 rows (Q96), as does a graph hierarchy cursor asked for one page size until a page without
rows (Q96b), under a `maxNodes` below all the rows (Q106); the graph cursor ends with one too, after it repeated its graph once (Q104). Then it kills the first engine while it runs an async projection: the second engine refuses it while the lease runs,
then runs it again to `done`, with the documents one engine alone writes. A projection whose snapshot changed ends
`failed`. CI starts OpenSearch with `OS_KEEP_ALIVE_INTERVAL=1s`, so a Point in Time the engine did not extend is gone
when the second engine asks (Q170); with OpenSearch's default of a minute it may still be there. The case waits out the lease (30 s by default) several times, and restarts the engine it killed:

```bash
docker run -d --name dragons-graph-2 --network opensearch-graphdb-dragons-demo -p 8890:8888 yangdb/yang.db:Dragons
python3 docker/e2e/cursor_handover.py --other http://localhost:8890/fuse --restart-cmd "docker restart dragons-graph" --kill-cmd "docker kill dragons-graph"
docker rm -f dragons-graph-2
```

## In CI
The same suite runs on every pull request as the **Docker e2e** job of [CI](../../.github/workflows/ci.yml). On a
failure, the job uploads the suite output and the YANG-DB and OpenSearch container logs as the `e2e-logs` artifact.

## With API authentication on (F1a)
`auth_e2e.py` checks the engine with `fuse.auth.enabled = true`: health open, 401 without or with wrong credentials,
401 on `/sys/*` and `/fuse/metrics`, an admin creates a `read` key, the key runs documented queries, 403 for it on
admin routes, 409 for another caller's query id, the config answer redacted, a revoked key refused. CI's Docker e2e job runs it last: it recreates the
engine container with `YANGDB_ADMIN_PASSWORD_HASH` set (`tools/hash_password.py`), appends `auth_on.conf` to its config
and restarts it. Every script here sends the `YANGDB_AUTH` environment variable, when set, as the `Authorization`
header (`ApiKey ydb_...` or `Basic ...`), so the suite also runs against an engine with authentication on:

```bash
YANGDB_E2E_ADMIN_PASSWORD=... python3 docker/e2e/auth_e2e.py
YANGDB_AUTH="ApiKey ydb_..." python3 docker/e2e/doc_queries.py   # needs an admin key with --load
```

## Marking a commit as verified on Docker
`verify_and_mark.sh` runs the suite with `--load --reset` and publishes the result as a GitHub **commit status**
named `e2e/docker` on the current commit. It shows as ✓ or ✗ next to the commit on GitHub, like a CI check, so
anyone can see which commit was verified end to end and with what result.

```bash
docker/buildDocker.sh Dragons && docker compose -f docker/docker-compose-os.yml up -d --force-recreate fuse
docker/e2e/verify_and_mark.sh             # needs `gh` logged in, and HEAD pushed
docker/e2e/verify_and_mark.sh --no-mark   # run without publishing
```
Only mark a commit when the running image was built from it.

The list of queries is **not** in this folder: `doc_queries.py` reads it from the Dragons playground spec,
[examples/dragons/ext/src/main/resources/dragons/playground/openapi.json](../../examples/dragons/ext/src/main/resources/dragons/playground/openapi.json)
(the examples of the `cypher` parameter, each with `x-doc` and `x-known`). Every query offered at `/dragons/swagger` is
therefore verified here. The suite also checks that the playground page and spec respond, and with `--load` that
`POST /fuse/dragons/tutorial/load` reloads exactly the tutorial data.

When a query is added or changed in the docs, update the spec's examples and `expectations()` in `doc_queries.py` to match.
Only `--load` deletes data: with `--reset` it drops the Dragons indices before loading, and its playground check
(`POST /fuse/dragons/tutorial/load?reset=true`) drops and reloads them again at the end, on the stack you point it at.
