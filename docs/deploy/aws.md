# YANG-DB on an existing Amazon OpenSearch Service domain

This guide adds a graph layer to an OpenSearch domain you already run on AWS. Your indices stay where they are and
stay as they are: YANG-DB runs next to the domain as a container, maps an ontology onto your indices, and answers
graph queries (Cypher) by sending ordinary searches to the domain.

Nothing is installed on the domain, and YANG-DB doesn't need a plugin. (Amazon OpenSearch Service now documents custom
plugins for OpenSearch 2.15 and later; we have not verified that on our side, and nothing here depends on it.)

```
            Your VPC
 ┌──────────────────────────────────────────────────────────────────────┐
 │  users, apps ──► internal load balancer ──► ECS Fargate task          │
 │                  (add authentication)       ┌──────────────────────┐  │
 │                                             │ yangdb      :8888    │  │
 │                                             │   │ HTTP             │  │
 │                                             │   ▼                  │  │
 │                                             │ sigv4-proxy :8080    │──┼──► OpenSearch domain (HTTPS)
 │                                             └──────────────────────┘  │    your indices: read
 │                                              signs with the task role │    the engine's indices: write
 └──────────────────────────────────────────────────────────────────────┘
```

Files used below, all in [docs/deploy/aws/](https://github.com/YANG-DB/yang-db/tree/main/docs/deploy/aws):

| File | What it is |
|---|---|
| [yangdb-ecs.yaml](aws/yangdb-ecs.yaml) | CloudFormation: the ECS service, the signing sidecar, the internal load balancer, IAM roles, security groups |
| [Dockerfile](aws/Dockerfile) | Builds your engine image: a released image, pointed at the sidecar, with your ontology and index mapping |
| [fgac-role.json](aws/fgac-role.json) | A fine-grained access control role for the engine: read your indices, write only its own |

## What works today, and what doesn't yet

| Need | Status |
|---|---|
| Reach a domain that uses IAM | Through the SigV4 signing sidecar (the blueprint's default). From **F1b** (0.16.0) the engine can sign itself: `opensearch.auth.type = sigv4`, see [Credentials towards OpenSearch](#credentials-towards-opensearch-f1b). Not yet tested against a real domain, so the sidecar stays the default |
| Reach a domain with FGAC's internal users (basic auth) | From **F1b**: `opensearch.auth.type = basic`, the password from an environment variable |
| Protect the engine's API | Yes, from **0.16.0** (F1a), off by default: basic auth for operators and API keys (`Authorization: ApiKey ydb_...`) for programs, roles `read` and `admin`; see step 4. TLS stays on the load balancer |
| Map your existing indices without copying them | Yes, from **0.12.0**: the `Event`, `Field` and `Derived` mappings. With 0.11.0, the data must be in YANG-DB's own layout (one document per entity and per relationship) |
| Draft the ontology from your mappings | Yes, from **0.12.0**: the mapping assistant (`POST /fuse/mapping/suggest`, `tools/map_index.py`) suggests the ontology and index provider, checks them against the domain's data and registers them; with 0.11.0 you write them by hand |
| Reuse an R2RML or RML mapping | Yes, from **0.23.0**, for [a subset](../revival/F48_R2RML_SUBSET.md): `POST /fuse/mapping/r2rml` turns it into an ontology and index provider and refuses what it doesn't support. It reads the indices' mappings only, so it needs no new permission |
| Save a query's results, page through them | Yes (`cursorType=projection`, then `GET /fuse/query/{id}/projection`) |
| Aggregate over saved results | Yes, from **0.13.0**, for any ontology: each saves to its own `projection_<ontology>` index. With 0.12.0, it fails with HTTP 500 for any ontology except the bundled Dragons one; reading them back works |
| Count, sum, average and group in Cypher (`RETURN d.color, count(*), avg(d.power)`) | Yes, from **0.22.0**: [Counting and aggregating in Cypher](../tutorial/sample/dragons/cypher-count.md). OpenSearch computes the groups of one node type, and (after 0.22.2) of one hop to an entity derived from a field; for any other pattern with relationships the engine reads the matches, under the traversal budgets. A `sum` or `avg` of decimals is computed by OpenSearch too (after 0.22.2; before, by the engine), and its last digits can differ from exact decimal arithmetic. No new permission is needed. **Finish a rolling upgrade before you use it**: an older task that reads a saved query with an aggregate answers plain rows |
| Load a large CSV through the engine | Yes, from **0.15.0**: each posted file is sent in chunks (10,000 rows / 5 MB by default), rejected chunks are retried, and the loaded indices are refreshed once at the end. Needs write on the indices it loads and the settings calls listed in step 1 |
| Smaller indices (ZSTD codec), shards and replicas from config | Yes, from **0.16.0**, for **new** indices only: see "Index settings" below. Whether your domain's OpenSearch version allows the ZSTD codecs is **unchecked** |
| Guards against a runaway query | Yes, from **0.17.0** (F26): traversal budgets cap the nodes, frontier, relationships per node and time of one cursor; see [Traversal budgets](#traversal-budgets) |
| One large query spread over several machines | Not yet; a query runs inside one task (F31) |
| Tested against a real Amazon OpenSearch Service domain | **Partly (2026-12-10).** One run of the smoke test on OpenSearch 2.19, a single-node domain with fine-grained access control, passed: the engine signed its own calls (SigV4) as an IAM role mapped to the `fgac-role.json` role, loaded the Dragons data, answered counts and one-hop queries, saved and deleted results, and its log showed no `403`. A second run the same day added production rows, all measured (one-node `t3.small.search`, through the engine with SigV4): 50 of 50 concurrent one-hop queries right with 10 workers (6.2 queries per second), a restart of the engine healthy again after 6 s with the `fuse_system` documents and counts unchanged, credentials renewed without a restart (17 of 17 queries answered across the first credentials' expiry; renewal went through `credential_process`, not the ECS task-role provider), and latency p50 / p95 of 616 / 1,214 ms for a count, 533 / 981 ms for a one-hop query and 328 / 414 ms for a first page of 10. A third run on OpenSearch 3.9 (the latest the service offers, per the owner) passed the same checks and loaded 100,000 generated rows in one request (4.7 MB, none failed, 14 s) with latencies like 2.19's (604 / 790 ms for a count). **Not yet checked:** write-queue rejections under the load (that read failed on a flaw in the check, fixed since; the 429 advice is derived), the ECS / ALB / NAT stack and the sidecar, IAM-only and basic-auth domains, and a minimal permission list (the existing role is enough; nothing was removed to find the minimum) |

## Step 0. Look at the domain

Answer three questions before you start:

1. **Which OpenSearch version?** Pick the engine release for that major version (the
   [compatibility page](https://yang-db.github.io/yang-db/releases.html) lists them):
   - OpenSearch 3.x: 0.22.2, built against 3.10.1.
   - OpenSearch 2.x: 0.10.1, built against 2.19.
   - OpenSearch 1.3: 0.8.0.

   A different minor version within the same major version usually works over REST; step 5 confirms it.
2. **How is access controlled?** VPC access or public; an IAM access policy; fine-grained access control (FGAC) on or
   off. This guide assumes VPC access with IAM, the most common setup. Notes for the others are in step 1.
3. **What do your documents describe?** For each index you want in the graph, decide which of these it is:
   - **entities**: one document per thing (a customer, a device);
   - **events**: one document that links several things (a flight links two airports and a carrier; a payment links
     two accounts) → the `Event` mapping;
   - **references**: a keyword field holding another entity's id → the `Field` mapping;
   - **values worth treating as entities**: an airport code, a service name, a user id that has no document of its
     own → the `Derived` mapping.

## Step 1. Access for the engine

The engine gets one IAM role (the stack creates it and prints its ARN as `TaskRoleArn`). It needs:

- **read** on your indices: search, get, scroll, point in time, mappings, and `indices:admin/get` (in
  the shipped `fgac-role.json`), which from 0.23.0 a consistent cursor on two or more indices or aliases needs (Q151). **A custom role
  without it loses those cursors**, also when going on with one that an older engine opened, so add it before you upgrade;
  the target index of a transform you run yourself ([F51.3](../revival/F51_3_MATERIALIZED_ENTITIES.md)) needs no more. Letting the
  engine run it needs [the permissions below](#materialized-entities);
- **write** only on the engine's own indices: `.idgenerator`, `fuse_system`, and `projection*` for saved results
  (one `projection_<ontology>` index per ontology, created on its first save, since 0.13; `projection` before);
- since 0.15 `fuse_system` also holds one document per query and one per cursor (`kind: query` and `kind: cursor`;
  the query's chosen plan is saved with it), for every query, not only `_stored` ones, and the index mapping is
  versioned (`_meta.fuse_system_mapping_version`: 2 in 0.15, 5 since 0.16: 3 adds the pages, 4 the API keys and
  owners, 5 a cursor's `engine` and `heartbeat`). They are written when a query or cursor is created, so the
  role needs `index` and `delete` on `fuse_system` (it already does). Set `fuse.resources.durable = false` to stop
  saving them. Expired non-`_stored` query documents are not served: a next page (`nextPageData`) or a new page
  (`POST .../page`) of such a query answers 404, as for an unknown query (the new page answered 500 before 0.18,
  Q56). From F35.3a, query and cursor documents carry
  `expiresAt` and the saved-results clean-up deletes them with their pages. From 0.18 the engine checks that
  `fuse_system` exists and creates it with its mapping before its first write (`indices_all` on `fuse_system*` covers
  both); before, a first write could let OpenSearch create it with a dynamic mapping, where a query id with a hyphen
  was not matched, so its cursors were not found after a restart. An index created that way keeps working, no reindex;
- since 0.16 (F35.4) every engine task also sweeps `fuse_system` itself, every `fuse.resources.sweepMinutes` minutes
  (default 60; 0 switches the sweep off, and then only `DELETE /fuse/projection?olderThan=` deletes). It deletes the
  query, cursor and page documents whose `expiresAt` has passed, with the same search and bulk delete as the
  clean-up call (no extra permission; delete-by-query is not used because an embedded test node lacks it). Each task
  starts its first sweep after a random part of the interval, so several tasks (scaling out) don't sweep together;
  they may overlap, which is harmless: deleting a document another task already deleted is not an error. A query
  document written before F35.3a has no `expiresAt`, so the sweep expires it at its creation time plus its `ttl`
  (with its cursors and pages). A `_stored` query, and a document without a storage type (written before F35.1),
  never expire. A cursor written before F35.3a is left until its query is deleted: it carries no ttl and can't be told
  from a stored query's cursor;
- since 0.16 (F35.2) `fuse_system` also holds each finished result page (`kind: page`, its rows as returned, mapping
  version 3), written once per page, so any engine task can read a page another task made (`GET .../page/{id}` and
  `.../data`). A page of a non-`_stored` query expires its query's `ttl` after it was made; the saved-results
  clean-up (`DELETE /fuse/projection?olderThan=`, run on a schedule) deletes expired pages too, by search and bulk
  delete (no extra permission). Deleting a query or a cursor deletes its pages. Only pages whose rows fit
  `fuse.resources.pageMaxBytes` (default 524288, 512 KB of JSON) are saved: a larger page is still returned, only not
  saved, so each write stays small next to the domain's heap (a 100,000-row page is many MB; 0 saves no page). Saved
  pages grow the index with the rows clients fetch: size `fuse_system` for that, or set
  `fuse.resources.durable = false`. An existing `fuse_system` index keeps its older mapping (version 2 to 6): the
  new fields are mapped dynamically, which works, and the mapping isn't updated;
- since 0.16 (F35.3a) a cursor's document records the engine task that holds its iterator (`engine`, an id each task
  draws when it starts) and when that task last served it a page (`heartbeat`). That is one more small update to
  `fuse_system` per page; the `index` permission covers it. After a restart, or on another task, the cursor is still
  listed and described with a `state`:
  - `done`: it returned its last page;
  - `running_elsewhere`: another task served it a page within `fuse.resources.cursorLeaseMillis` (default 30000), or
    still runs its projection on a Point in Time;
  - `failed` (0.21.0): its projection failed, so rows may be missing from the saved results;
  - `interrupted`: anything else.

  Its saved pages are listed and served. Since 0.21.0 (F35.3b) a cursor on a **Point in Time** also continues there:
  while the other task's lease runs, a next page is refused with **409** and a `Retry-After` header; after it, the task
  that is asked takes the cursor over and returns the next rows. Any other cursor, such as one on the default scroll
  paging, still answers **409** with the reason, and its client re-posts the query. Which cursors move, and what that
  costs: "Without sticky sessions" below. Within the lease time after the old task's last page, a cursor shows
  `running_elsewhere`, even if that task is gone. The cursor's document also records its position (`pointInTime`,
  `queryCreated`, `pagesReturned`, `rowsDigest`, and `firstRow` for a projection; no rows), in mapping version 7. The
  permissions are the same: the document is read, updated and indexed as before. Since 0.21.0 (F35.3b, the
  plan read back; in 0.18.0 to 0.20.0 the plan was not saved, Q60) a query document also carries its chosen plan in a compact form (field `plan`, `"version":2`, and
  `maxRows`), so a **new** cursor on a query read back after a restart, or on another task, is created there instead
  of answering 409; that task then holds the new cursor. Queries saved by an earlier version, plans with a join and
  queries with inner queries still answer 409. Nothing changes in the permissions: the same `index` and `read` on
  `fuse_system`;
- since 0.16 (F1a) `fuse_system` also holds the API keys (`kind: api_key`, document id `api_key:<id>`): name, role,
  creator, times, and only the SHA-256 of the key's secret, never the secret. They are kept there even with
  `fuse.resources.durable = false`, and a query listing never shows them. With authentication on, query and cursor
  documents carry the caller's name in `owner` (any `read` principal still sees every query until F14). Since 0.23.0 a
  new query can't take the id of another caller's query (409, Q120): the engine reads `fuse_system` for that before it
  creates a query, so with authentication on a failure to read it fails the query. The same `index` and `read` on
  `fuse_system` cover all of it;
- a CSV load of relationships reads the entity indices (a multi-get, for the fields copied onto the relationship), so the
  role needs read there too. Since 0.23.0 a row whose entity can't be read fails and is listed in the answer (Q112);
  before, it was stored without those fields;
- the cluster actions `indices:data/read/scroll` and `indices:data/read/scroll/clear`: an answer of more than one page opens a
  scroll and the engine clears it when it has read the rows. Run 8 on a managed domain showed the role without the clear
  action; the engine now logs a warning and still answers (Q51), but the scroll then stays open until its keep-alive ends, so
  `fgac-role.json` grants both. The engine also writes its node heartbeat to `fuse_node_info` every 30 s, so the same file
  grants `indices_all` on `fuse_node_info*` (run 8's log showed a `403` every 30 s without it). Since 0.19 the heartbeat
  document (id: the task's address) has a `load` object with the same gauges as `/fuse/metrics`, read when it is
  written: `requestsInFlight`, `cursorsOpen`, `processCpu`, `systemCpu`, `heapUsedBytes`, `heapMaxBytes`,
  `queryLatencyP50Seconds`, next to `updateTime`; one search on `fuse_node_info` shows every task's load, at most 30 s
  old (the heap is the JVM's heap used and maximum; a CPU key is left out while the JVM has no value for it). The
  heartbeat is written only with `fuse.node_status_reporter = com.yangdb.fuse.executor.resource.PersistantNodeStatusResource`
  (the default keeps it in memory). If `fuse_node_info` was created by an engine before 0.20 and the log shows its heartbeat rejected
  (`data` mapped as a keyword, Q71), delete the index: the next heartbeats create it again. Nothing reads it yet (no load-aware router); the permissions are unchanged;
- optional, to let the smoke test record the size on disk and each node's disk used percent (`_stats/store`, `_cat/allocation`) after the
  bulk load and after each projection: `indices:monitor/stats` on the same indices and `cluster:monitor/nodes/stats` (the smoke's role
  and `fgac-role.json` have both since 2026-12-28; the engine itself never needs them, and a refused read is recorded as "not measured",
  never as a failure);
- the cluster calls `_cluster/state`, multi-search, multi-get and bulk, and index templates (0.13 removes the
  `projection` template 0.12 wrote, once, before creating the first per-ontology index);
- delete by query on `projection*`, to delete saved results (since 0.13; `indices_all` in `fgac-role.json` covers it);
- to load data through the engine (`/fuse/load/...`), on each index it loads (the ones named by the ontology's index
  provider), not only the engine's own: `write`, plus `indices:admin/settings/update`, `indices:admin/mapping/put`,
  `indices:monitor/settings/get`, `indices:admin/mappings/get`, `indices:admin/refresh*`, `indices:admin/create` (the
  load's init call creates the indices; the 2.19 smoke run loaded the data with this role and saw no `403`) and, only when
  `load.profile.forceMerge = true`, `indices:admin/forcemerge`. The bulk-load profile (since 0.15) sets
  `index.refresh_interval: -1` (and replicas 0 when above 0) on those indices for the length of the load, keeps the
  old values in one document per index in the `.yangdb_load_profile` index (the role needs `indices_all` on it, like `.idgenerator`), and puts them back when the load ends or, after a
  crash, when the engine next starts. Set `load.profile.enabled = false` if the role may not change settings: the load
  then runs, slower, with the domain's own refresh interval. Before the Q49 fix (after 0.16.0) the engine's REST client
  could not send `PUT /<index>/_settings`, so on any remote domain the profile was never applied (the log shows
  `UnsupportedOperationException: indices:admin/settings/update`) and a `.yangdb_load_profile` document was left per
  loaded index; the engine puts those indices' recorded settings back at its next start.

How to grant that depends on the domain:

- **FGAC on (recommended).** Create a role from [fgac-role.json](aws/fgac-role.json), with your index patterns in place
  of `your-index-pattern-*`, and map the task role's ARN to it as a backend role:

  ```
  PUT _plugins/_security/api/roles/yangdb_engine          (body: fgac-role.json)
  PUT _plugins/_security/api/rolesmapping/yangdb_engine
  { "backend_roles": ["<TaskRoleArn>"] }
  ```

  The domain's access policy must also allow the role (`es:ESHttp*` on the domain), unless it already allows all
  principals and leaves access to FGAC.
- **FGAC off, IAM access policy.** Add the task role to the domain's access policy. IAM can't tell a read from a write
  (searches are POSTs too), so the read-only rule for your indices then rests on the role's resource paths only.
  Prefer FGAC.
- **FGAC with the internal user database only (basic auth).** From F1b: create an internal user for the engine, map
  it to the role above, and set `opensearch.auth.type = basic` (see
  [Credentials towards OpenSearch](#credentials-towards-opensearch-f1b)). Before F1b, use IAM for the engine's role.

### Credentials towards OpenSearch (F1b)

The engine reaches OpenSearch with one identity, its own. Set it in the engine's config (`application.conf`); the
graph cluster, the statistics cluster and the sniffer all use the same keys:

```hocon
opensearch.auth.type = none          # none (default: no credentials) | basic | sigv4
# basic: FGAC's internal user database, or a self-managed cluster with the security plugin
opensearch.auth.username = "yangdb"
opensearch.auth.password = ${?OPENSEARCH_PASSWORD}
# sigv4: IAM. Credentials come from the AWS SDK's default chain (the ECS task role, environment, profile), never config
opensearch.auth.region = ${?AWS_REGION}
opensearch.auth.service = es         # es (OpenSearch Service) or aoss (OpenSearch Serverless)
```

- **Secrets:** the password comes from an environment variable. On ECS, put it in AWS Secrets Manager and pass it with
  the task definition's `Secrets` (`OPENSEARCH_PASSWORD`), never in the image or as a `-D` property (the start script
  echoes its command line). A host written as `https://user:password@host` is refused at start-up.
- **Hosts:** use `https://` hosts with `basic`; over plain `http` the engine logs a warning, since the password would
  cross the network readable. With `sigv4`, point `opensearch.hosts` at the domain's endpoint
  (`https://vpc-...es.amazonaws.com:443`) instead of the sidecar's `http://localhost:8080`, and drop the sidecar.
- **What's signed:** every request, body included (searches, bulk loads, gzip when compression is on), with
  `x-amz-content-sha256` set, which OpenSearch Serverless requires.
- **Logs:** the start-up line names the type, the user or the region, never the password; the client's settings drop
  the password; the shipped `logback.xml` keeps the REST client's `tracer` and HttpClient 5's header and wire logs at
  INFO, since at DEBUG or TRACE they would print the credentials. `GET /fuse/internal/config` is `admin` only and
  hides `opensearch.auth.password` (F1a's redaction).
- **Tested once:** in-engine SigV4 worked against a real OpenSearch 2.19 domain (2026-12-10, the smoke test, single
  node, fine-grained access control). Not yet on 3.x, IAM-only domains or inside the ECS task; the blueprint keeps the
  sidecar until those are checked.
- **Private CA:** the engine uses the JVM's trust store (fine for Amazon OpenSearch Service). For a self-managed
  cluster with its own CA, pass `-Djavax.net.ssl.trustStore=...` in `JAVA_OPTS`; an `opensearch.ssl.truststore.*` key
  is not built and not planned, so `JAVA_OPTS` is the way.
- **IAM role:** with `sigv4` the task role signs, so the role grants of step 1 apply unchanged.

## Step 2. Describe your data

Two files, named after your ontology (here `Payments`):

- `ontology/Payments.json`: the entity types, relationship types and their properties
  ([ontology](../info/components/ontology.md)).
- `indexProvider/PaymentsIndexProvider.conf`: which index plays which role, as JSON
  ([IndexProvider.md](../info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)).

A complete, tested pair maps the OpenSearch flights sample, the same data that Dashboards' "Add sample data" installs:
[FlightEvents.json](https://github.com/YANG-DB/yang-db/blob/main/examples/flights/event/FlightEvents.json) and
[FlightEvents-indexProvider.json](https://github.com/YANG-DB/yang-db/blob/main/examples/flights/event/FlightEvents-indexProvider.json).
Each flight document is an `Event` linking two `Derived` airports and a carrier. It reads the index Dashboards creates,
`opensearch_dashboards_sample_data_flights`, as it is: after "Add sample data" on your domain, register the pair and
query (`examples/flights/load_flights.py --in-place` does both, and creates the index first where it is missing). The
e2e suite checks that it returns the same rows as the reshaped copy (ROADMAP F21.5).

The fields that link documents should be `keyword` fields.

**Named subsets (0.19, ROADMAP F51.1).** A `Filter` entity, such as `CancelledFlight` of `Flight`, reads its base's
indices with a query ANDed in, so it needs no index and no permission beyond the base's. Two operational rules:
upgrade every engine task to 0.19.0 or later before registering a provider with one (the provider carries
`minEngineVersion`, and older engines refuse it), and bake it into the image (Step 3) or register it on every task, as
any provider: a posted one is lost when ECS replaces the task. See
[IndexProvider.md](../info/components/IndexProvider.md#filter-entities-since-0190).

**Or let the engine suggest the pair (0.12, ROADMAP F32).** `POST /fuse/mapping/suggest {"indices": ["your-index-pattern-*"]}`
reads your indices' mappings and runs aggregations on them. It answers with an ontology and an index provider to
review, with the reason for each element, and changes nothing. `POST /fuse/mapping/validate` checks a pair against your data the same way, and advises on index templates (keyword ids, `doc_values`), patterns for rolling indices and where queries should start.
`POST /fuse/mapping/register` checks it, then registers it. From a shell, `tools/map_index.py` does the same against your
engine's URL; the [guide](../tutorial/map-your-indices.md) walks through it. Neither needs a permission beyond those of the role
below (`read` and `indices:admin/mappings/get` on the indices you point it at). See the
[spec](../spec/mapping/SPEC.md). Fields you will group, count or sum need a mapping chosen for it (keyword, `ignore_above`, number types,
`doc_values`): [Map for aggregation](../tutorial/map-your-indices.md#map-for-aggregation).

## Step 3. Build the engine image

The engine reads its configuration only from the config file in the image, not from environment variables, and keeps
ontologies and index providers sent to its API on the task's own disk: they survive a restart of the same container
(index providers since 0.21), not the replacement of the task, and a second task does not have
them. New or multiple tasks still need baked files or a later shared store. A task that has the ontology but not its
index provider answers queries with 400 `no index provider is registered for ontology ...` (since 0.21; before, 201 with
no rows), and a search the domain refuses (403, 429) answers 500 instead of no rows. Since 0.21 a broken file in `ontology/`
(not valid JSON, or an unknown top-level field) stops the task at startup with the file's name in the log, as one in
`indexProvider/` does; before, it was loaded as an empty ontology. So build one image that carries both:

```bash
mkdir -p yangdb-image/ontology yangdb-image/indexProvider
cp Payments.json yangdb-image/ontology/
cp PaymentsIndexProvider.conf yangdb-image/indexProvider/

aws ecr create-repository --repository-name yangdb
aws ecr get-login-password | docker login --username AWS --password-stdin <account>.dkr.ecr.<region>.amazonaws.com

docker build -f docs/deploy/aws/Dockerfile \
  --build-arg BASE=ghcr.io/yang-db/yang.db:0.22.2 \
  -t <account>.dkr.ecr.<region>.amazonaws.com/yangdb:payments-1 yangdb-image
docker push <account>.dkr.ecr.<region>.amazonaws.com/yangdb:payments-1
```

Build for the platform the task runs on (`--platform linux/amd64`, or `linux/arm64` with an ARM task).

## Step 4. Deploy

```bash
aws cloudformation deploy \
  --stack-name yangdb \
  --template-file docs/deploy/aws/yangdb-ecs.yaml \
  --capabilities CAPABILITY_IAM \
  --parameter-overrides \
    VpcId=vpc-0123 \
    PrivateSubnetIds=subnet-aaa,subnet-bbb \
    DomainArn=arn:aws:es:<region>:<account>:domain/<domain> \
    DomainEndpoint=vpc-<domain>-<id>.<region>.es.amazonaws.com \
    DomainSecurityGroupId=sg-0456 \
    EngineImage=<account>.dkr.ecr.<region>.amazonaws.com/yangdb:payments-1
```

Then grant the printed `TaskRoleArn` access as in step 1. The stack creates:

- an ECS cluster and a Fargate service (1 vCPU, 4 GB by default) in your private subnets, with no public address;
- the task: the engine and the [SigV4 signing proxy](https://github.com/awslabs/aws-sigv4-proxy) as a sidecar. The
  engine sends plain HTTP to `localhost:8080`; the sidecar signs each request with the task role and forwards it to
  the domain over HTTPS. Pin the sidecar's image version (`SigV4ProxyImage`) for production;
- an **internal** load balancer on port 80, health-checked on `/fuse/health`, with sticky sessions;
- security groups: the load balancer from `AllowedCidr`, the engine from the load balancer, and (when you pass
  `DomainSecurityGroupId`) HTTPS from the engine to the domain;
- a CloudWatch log group, `/yangdb/<stack>`, with both containers' logs.

Private subnets need a route to ECR and CloudWatch Logs: a NAT gateway, or VPC endpoints.

**Turn on the engine's authentication before anyone else uses it** (0.16.0, F1a; off by default, so the engine
answers anyone who reaches it until you do). Reference: [API authentication](../info/auth.md).

1. Make the admin's password hash without starting the engine: `tools/hash_password.py` (PBKDF2-HMAC-SHA256).
2. Store the hash in AWS Secrets Manager and hand it to the task through the task definition's `Secrets`
   (`YANGDB_ADMIN_PASSWORD_HASH`), never in the image and never as a `-D` property (the start script echoes its
   command line, and `ps` shows it). The task's execution role needs `secretsmanager:GetSecretValue` on that secret.
3. In the engine's config:

   ```hocon
   fuse.auth.enabled = true
   fuse.auth.users = [ { name = "admin", role = "admin", passwordHash = ${?YANGDB_ADMIN_PASSWORD_HASH} } ]
   fuse.cors.origins = [ "https://your-app.example" ]   # with auth on, "*" is ignored
   ```

   A user whose hash is missing (the secret not passed, say) stops the engine at start-up instead of leaving it open.
4. Create API keys for programs with the admin user: `POST /fuse/auth/keys {"name": "etl", "role": "read"}` answers
   the key (`ydb_<id>_<secret>`) once. Send it as `Authorization: ApiKey ydb_...`. `GET /fuse/auth/keys` lists them,
   `DELETE /fuse/auth/keys/{id}` revokes one; a revocation reaches every task within `fuse.auth.keys.cacheSeconds`
   (60 by default). Rotate by creating a new key, moving the client, then revoking the old one. The
   [Python client](../info/python-client.md) takes the key as `YangDB("https://<load balancer>", api_key="ydb_...")`
   through the load balancer's HTTPS; a `read` key covers every call the client makes (queries, cursors, saved
   results, catalog and the version check) except deletes: from 0.18.0, deleting a query, a cursor or a page
   (`DELETE /fuse/query/*`) needs an `admin` key, as deleting saved results always did; a `read` key gets 403.

`GET /fuse/health` stays open, so the load balancer's health check needs no change. `GET /fuse/version` (the engine's
project version, a plain string; the Python client reads it to check it matches) needs the `read` role, so it takes a key
like the query routes unless you list it in `fuse.auth.openPaths`. (`GET /fuse/internal/version` is admin-only and
answers a year and month, not the version.) `/sys/*` (thread dump, Jooby
metrics), loading, registration, key management and `GET /fuse/internal/config` need `admin`; the config answer hides
every value whose key looks like a password, secret, token or key. Credentials travel in clear over HTTP: keep the
HTTPS listener on the load balancer and the engine's port private. Cognito or OIDC on the load balancer, or an API
Gateway, still work in front of it if you want single sign-on (JWT in the engine is later).

## Step 5. Smoke test

From inside the VPC (`API` is the stack's `ApiUrl` output):

```bash
API=http://internal-yangdb-....elb.amazonaws.com/fuse

curl -s $API/health
curl -s $API/catalog/ontology/Payments | head -c 300        # your ontology is loaded

# one entity type: compare with GET <index>/_count on the domain
curl -s -G "$API/query/cypher/run" --data-urlencode "cypher=MATCH (a:Account) RETURN *" \
  --data-urlencode "ontology=Payments" --data-urlencode "cursorType=count"

# one hop, then two (pageSize keeps the answer short)
curl -s -G "$API/query/cypher/run" --data-urlencode "ontology=Payments" --data-urlencode "pageSize=10" \
  --data-urlencode "cypher=MATCH (a:Account)-[p:Paid]->(b:Account) RETURN *"
```

Then save one query's results and read them back (`cursorType=projection`, then `GET $API/query/<id>/projection`).

Check the engine's log for `403` or `security_exception`: each one names a permission the role is missing. That is
also how to confirm that the service allows every call the engine makes on your domain version.

The smoke test's `scale=large` input sizes its domain as one `m6g.large.search` data node with 100 GB of gp3 and loads 1,000,000 generated rows; per the AWS quotas page that instance takes gp3 from 10 GiB to 1 TiB and 10 MiB per HTTP request, and the engine's load chunks (10,000 rows / 5 MB) stay under that. That input was run on a standing domain, not the one-node shape above: 1,000,000 rows on 2026-12-26 (66 checks passed, 0 failed), and 10,000,000 rows on 2026-12-23 and 2026-12-26. The first 10,000,000-row run of 2026-12-26 is partial and failed (47 passed, 17 failed): every check after the session credentials expired (about an hour in) failed; the credential fix is merged (#581). Its rerun the same day passed (67 passed, 0 failed) with every measure taken. Numbers: [the benchmark page](../benchmarks/aws.html). Use them as the measuring stick for your own sizing, with that caveat.

- **A standing smoke domain** (the smoke workflow's `use_existing_domain` input, built 2026-12-18, not yet run) skips the create and delete waits (its node count, zone awareness and dedicated masters are declared in the inputs and checked against the real domain; the run never resizes it), but it bills every hour and cannot be stopped (a domain cannot be paused; look the price up for your region); the create-and-delete run stays the release check. Setup: [aws/smoke/README.md](aws/smoke/README.md#run-against-a-standing-domain-use_existing_domain-input-built-2026-12-18-not-yet-run-on-aws).
- **The standing domain's spin-up and tear-down** (workflows `aws-domain-up.yml` and `aws-domain-down.yml`, built 2026-12-21, not yet run) create and delete it from GitHub instead of by hand: the name is `yangdb-smoke-` plus the environment secret `AWS_SMOKE_EXISTING_DOMAIN` (the secret holds the suffix only), the domain is tagged `yangdb-standing=true` so no sweep of `yangdb-smoke-*` domains touches it, the node type is one of `r8g.medium.search`, `r8g.large.search` (default), `r8g.xlarge.search`, `r8g.2xlarge.search`, and the tear-down needs `confirm=delete` (optional `delay_minutes`, 0 to 270: approve now, delete later). IAM: the `yangdb-smoke-*` statement covers it; **check** `es:ListTags` (new: the tag is read with it; without it the per-run create refuses and the sweep skips), `es:AddTags` and `es:CreateDomain`. Details and the policy: [aws/smoke/README.md](aws/smoke/README.md#spin-up-and-tear-down-the-standing-domain-workflows-aws-domain-upyml-and-aws-domain-downyml-built-2026-12-21-not-yet-run-on-aws).
- **A published engine image** (the smoke workflow's `engine_image` input, built 2026-12-18, not yet run) runs a release (`ghcr.io/yang-db/yang.db:<X.Y.Z>`) instead of building the checked-out ref; engine changes after that release are not tested, and the fuse-mcp process row is skipped. See [aws/smoke/README.md](aws/smoke/README.md#run-with-a-published-image-engine_image-input-built-2026-12-18-not-yet-run-on-aws).

A ready-made version of this test, against a real domain it creates and deletes for you, is in
[aws/smoke/README.md](aws/smoke/README.md): a manual GitHub workflow that runs the engine with
`opensearch.auth.type = sigv4`, loads the Dragons data, compares the engine's counts with the domain's `_count`, and
lists every `403`. It does not deploy the blueprint stack ([yangdb-ecs.yaml](aws/yangdb-ecs.yaml): the ECS service, the sidecar and the internal load balancer; the template creates no NAT gateway, your subnets bring NAT or VPC endpoints). That template is written but has not been deployed or verified in an ECS task, and no release is scheduled for that check. It was built on 2026-12-09 and
passed its first clean run on 2026-12-10 (OpenSearch 2.19) and a second with the production rows the same day. It now also measures latency, concurrency, an engine
restart, the index settings, which `index.codec` values the service accepts and credential renewal (measured in that second run, see the table at the top); the workflow takes `3.9` (the latest OpenSearch the service offers, per the owner) as the version. A run on 3.9 (2026-12-10) passed the
checks, including a 100,000-row load in one request (0 failed, 14 s) and 50 of 50 concurrent queries right; its probe step failed on a flaw in the
check (a signature on one call), fixed since, so thread-pool rejections under that load are not measured. A leave-one-out run over the engine role's
permissions (off by default) is built, not yet run. Run 8 found that larger answers (over one page) open a scroll and the engine role needs `indices:data/read/scroll/clear` to close it; without it the engine now logs a warning and still answers (Q51), but grant it in the role. A projection test is built too, first run partly failed on that, it saves query results of 1,000, 10,000 and 100,000 rows into the `projection_dragons` index and measures the write, the read-back, an aggregate and its size on disk, so the cost of keeping results can be set against re-running the query.

## Step 6. Run it

- **Sizing.** One query's working set lives in one task. Since Q61 (KNOWN_ISSUES) a query read page by page holds
  about one page of rows, the hits of one search request (`opensearch.scroll_size`, 1,000) and one bulk per hop, not
  every row it has returned: before the fix each search kept every hit it had read until its last one, so a
  2,000,000-row `MATCH (h:Horse) RETURN *` filled a 2 GB heap (`Java heap space`) even in pages of 10,000, and the
  engine stayed unusable until restarted. What still grows with the rows of one cursor is its set of matches already
  returned, used to drop repeated matches: at most 1,000,000 per cursor (about 80 MB, JVM property
  `fuse.cursor.distinctMatches.max`). An open cursor keeps it until its query is deleted or its `ttl` (default 5
  minutes) runs out, so delete a large query when you are done with it. The fix is not yet re-measured on AWS: the
  smoke test's large scale reruns it. Raise `TaskMemory` (and the image's `--heapSize`, about three quarters of it)
  for many concurrent large cursors.
  Since 0.19 a cursor also bounds the pages it has served: besides its newest page it keeps at most
  `fuse.cursor.keptPageBytes` of earlier pages' rows (default 16 MiB of JSON, about 2 to 3 times that in heap); the
  oldest pages' rows are released first. A released page stays listed; reading it again is served from its saved
  copy in `fuse_system` (pages up to `fuse.resources.pageMaxBytes`), else answers 404 saying why. -1 keeps every page
  (as before). Before, a cursor kept every page until its query was deleted or expired: about 0.5 KB of heap per row
  served, measured with synthetic rows in `PageDriverBaseKeptPagesTest`. A query whose cursors were all read to the
  end (each answered the empty page after its last rows) expires after `fuse.cursor.doneTtlMillis` idle (default
  60000) when that is shorter than its `ttl`; its saved pages are still served afterwards.
- **Heap exhaustion.** `start-fuse-service.sh` (the image's entrypoint) starts the JVM with
  `-XX:+ExitOnOutOfMemoryError`: an engine out of heap exits and ECS starts a new task, instead of answering errors
  until restarted. Watch the heap in `/fuse/metrics`: `jvm_memory_used_bytes{area="heap"}` against
  `jvm_memory_max_bytes{area="heap"}` (one series per heap pool: sum them).
- **More tasks.** `DesiredCount` adds tasks for more concurrent users. Sticky sessions keep a client on the task that
  holds its query's cursor: required for cursors on the default scroll paging, and worth keeping for the others
  (see "Without sticky sessions" below).
  Today's scaling is by `DesiredCount` only: no autoscaling policy ships in the blueprint, and nothing here measures
  throughput per task. Each task is independent and shares state only through `fuse_system`. A load-aware router is not built: first the
  load balancer's least outstanding requests, then per-task load gauges in `/fuse/metrics` and the heartbeat (built
  in 0.19.0, see "Metrics" below), and a load-aware router only if that is not enough (section 4 of the page below). The picture of the layout and the call
  sequence: [topology, call sequence and planned routing](aws-topology.html).
- **Load on the domain.** The engine's work reaches the domain as searches, so watch the domain's search latency and
  thread pool queues, and its slow log, when you open the graph to more users.
- **Saved results** stay in their ontology's `projection_<ontology>` index until you delete them: `DELETE
  /fuse/query/{id}/projection` for one query, or `DELETE /fuse/projection?olderThan=7d` from a scheduled job to
  expire them. `GET /fuse/projection` lists them.
- **Metrics.** `GET /fuse/metrics` returns Prometheus text: `fuse_query_latency_seconds` (a timer per `language`),
  `fuse_cursors_open`, `fuse_planner_cache_hit_rate` / `fuse_planner_cache_gets_total`, and (0.19) Micrometer's JVM
  memory gauges `jvm_memory_used_bytes` / `jvm_memory_max_bytes` / `jvm_memory_committed_bytes`, tagged `area`
  (`heap`, `nonheap`) and `id` (the memory pool). The 0.19 load report adds, per engine task: `fuse_requests_in_flight`
  (HTTP requests being served, every method, the scrape itself included), `fuse_query_latency_p50_seconds` (median
  query latency over the last 2 minutes, every language, an estimate; 0 with no query) and Micrometer's
  `process_cpu_usage` / `system_cpu_usage` (0 to 1), `system_cpu_count` and `system_load_average_1m`. There is no
  queue-depth gauge: requests wait in the web server's (Netty's) executor queues, which Jooby does not expose, and a
  request counts as in flight only once it runs. The query timer covers the fixed `cypher`, `sparql` and `v1` routes
  (`POST` and `run`, Q58) and the `/query/{lang}` ones; the generic `POST /fuse/query` is not timed. Since 0.19 the
  older Codahale request timer (`request`, `responses.NNN`) counts every method, not only `GET`. The same gauges go
  into the node heartbeat, see below. To scrape it from ECS,
  either run the CloudWatch agent as a sidecar with a `prometheus` scrape job on `localhost:8888/fuse/metrics`
  (metrics land in CloudWatch under the `CWAgent` namespace), or run an ADOT (OpenTelemetry) collector sidecar whose
  Prometheus receiver scrapes the same path and remote-writes to an Amazon Managed Service for Prometheus
  workspace (task role needs `aps:RemoteWrite`). With authentication on (0.16), the endpoint needs a `read`
  principal: give the scraper an API key (`Authorization: ApiKey ...`) or basic auth, or open it with
  `fuse.auth.openPaths = [ "/fuse/health", "/fuse/metrics" ]` if the scraper can send no credentials (whether the
  CloudWatch agent's Prometheus scrape can is not verified). With authentication off, keep it off the public listener
  (a rule on the load balancer that only forwards `/fuse/query*`).
- **MCP server for agents** (0.17, [guide](../info/mcp.md)). `fuse-mcp` runs next to the agent (a laptop, Claude Desktop)
  and calls the engine's REST API only; it never talks to the domain. Point `YANGDB_URL` at the engine's load balancer
  over HTTPS and give it a `read` API key (`YANGDB_API_KEY`; with authentication on it needs that role for
  `/fuse/query*` and `GET /fuse/catalog/*`; it creates and deletes a short-lived stored query to explain a plan; from 0.18.0 the delete needs `admin`, so with a
  `read` key it is refused and the query expires on its own after a minute). The smoke test (built 2026-12-17, not yet run on AWS) also starts the
  `fuse-mcp` process on the runner and drives it over stdio; it reaches the engine over plain HTTP on localhost and holds no AWS credential, as here
  (the engine, not `fuse-mcp`, signs for the domain). Its
  Cypher guard refuses writes before they are sent, and the key's `read` role refuses them again at the engine.
  **`search_by_text` (0.18.0)** embeds text with Amazon Bedrock next to the server (`YANGDB_EMBED_PROVIDER=bedrock`,
  [guide](../info/mcp.md#search-by-text-amazon-bedrock)). It is the only part of `fuse-mcp` that calls AWS. The
  credentials come from the SDK's default chain of the machine running `fuse-mcp`, not the engine's task role, and
  need one action on the model, in a placeholder policy like this one (replace the region and keep the model you
  configure):

  ```json
  {
    "Version": "2012-10-17",
    "Statement": [{
      "Effect": "Allow",
      "Action": "bedrock:InvokeModel",
      "Resource": "arn:aws:bedrock:<region>::foundation-model/amazon.titan-embed-text-v2:0"
    }]
  }
  ```

  The model must also be enabled in the account's Bedrock console. The stored vectors must come from the same
  model and dimension (1024 by default); the OpenAlex sample's 384-dimension vectors do not match. Not run on AWS yet.
  **MCP over HTTP (0.19.0, not run on AWS yet).** With `YANGDB_MCP_TRANSPORT=http`, `fuse-mcp` serves remote
  agents at `/mcp` as its own task ([guide](../info/mcp.md#mcp-over-http-streamable-http-0190)). Off by default and
  bound to `127.0.0.1` by default. To serve it behind the load balancer:
  - **Connection.** Set `YANGDB_MCP_HTTP_HOST=0.0.0.0` in the container and `YANGDB_MCP_HTTP_ALLOWED_HOSTS` to the
    public name (`mcp.example.com,mcp.example.com:443`; required off loopback, the server will not start without it);
    any other `Host` is refused with `421`. TLS stays on the load
    balancer, as for the engine. An agent's GET stream is a long-lived SSE response, so the load balancer's idle
    timeout bounds it (the client reopens it; the right timeout is not measured).
  - **Authentication.** A remote client sends the engine's own credential (`Authorization: ApiKey ydb_...`, a key
    made with `POST /fuse/auth/keys`); `fuse-mcp` checks it with the engine's `GET /fuse/auth/whoami` on every request
    and answers `401` otherwise. This needs the engine's authentication on (step 4): with it off every request is
    refused, and `YANGDB_MCP_HTTP_AUTH=none` will not start on a non-loopback host. The tools call the engine with
    `fuse-mcp`'s own `read` key (`YANGDB_API_KEY`, from Secrets Manager like the engine's secrets), so the caller's
    key is checked, not forwarded. No IAM or SigV4 is involved between the agent and `fuse-mcp`.
  - **Sessions are in memory** in one task. With more than one `fuse-mcp` task, a client whose next request reaches
    another task gets `404` and has to initialize again: run one task, or turn on the target group's stickiness (not
    tested). There is no unauthenticated route, and a health check that sends the task's IP as `Host` gets `421`;
    whether to match on that code or add an open health route is an open question.
- **Size of one load request (the engine's side).** The CSV load route (`POST /fuse/load/ontology/{id}/csv/load`)
  reads, translates and sends the rows one chunk (`load.bulk.maxRows`) at a time, so the documents and index
  requests no longer pile up for the whole file. What still grows with the request: the posted text itself (the HTTP
  server receives the whole body, up to `netty.http.MaxContentLength`, before the engine sees it; the `csv/upload`
  route spools the file to disk instead) and the id of every stored row, which the answer lists (about 50 bytes of
  heap a row). Measured in a unit test against a stub domain: 500,000 rows needed more than 512 MB of heap before and
  64 MB after; 2,000,000 rows load in 256 MB, nearly all of it the ids for the answer. Before this change, with the
  image's 1 GB heap (`--heapSize`), the smoke test loaded 500,000 generated rows in one request on `m6g.large.search`,
  and 750,000 in one request failed with no row stored ([investigation](../benchmarks/BULK_LOAD_INVESTIGATION.md));
  not rerun on AWS since. Posting a large load in several requests (the smoke test sends 250,000 rows per request at
  scale medium and large) still keeps the posted text and the answer small.
- **Bulk sizes for loads** (`load.bulk.maxRows`, `load.bulk.maxMb`, `load.bulk.retries`, `load.bulk.backoffMs`).
  The defaults, 10,000 rows and 5 MB per bulk, five retries after a 429 with a doubling backoff from 200 ms, are
  starting points that fit every row of the table, **not measured limits for each instance type**. The table
  derives the room an instance has from the rule that a domain node's JVM heap is half its memory (at most 32 GiB)
  and OpenSearch's default indexing pressure of 10% of the heap for requests in flight (`indexing_pressure.memory.limit`);
  a bulk is held in memory about twice (coordinating and primary), so divide accordingly.

  | Instance (examples) | Memory | Heap | In-flight limit (10%) | Advice |
  |---|---|---|---|---|
  | `t3.small.search` | 2 GiB | 1 GiB | about 100 MB | for trying it out only: see the heap floor below; one load at a time; lower `maxMb` to 2 if you see 429s |
  | `m6g.large.search` | 8 GiB | 4 GiB | about 400 MB | defaults |
  | `r6g.xlarge.search` and larger | 32 GiB and up | 16 GiB and up | about 1.6 GB and up | defaults; raise `maxMb` toward 15 only after the domain's `ThreadpoolWriteRejected` metric stays at 0 |

  The engine retries a rejected chunk, so a few 429s slow a load down but don't fail it; many 429s in the domain's
  metrics mean fewer parallel loads or a smaller `maxMb`. The 512 MB heap of the Docker quickstart (a 51 MB limit)
  is the tightest case: a 5 MB bulk is well under that limit, and CI loads 10 copies of the tutorial data against it (`benchmarks/engine/load_profile.py`).
- **Rows with dates: one load request at a time up to 0.22.0.** Those engines can store wrong dates without an error when
  two loads, or a load and a projection, run at once ([KNOWN_ISSUES](../revival/KNOWN_ISSUES.md) Q107, which also says what to do with data already loaded so).
- **Several bulks in flight in one load** (`load.bulk.inFlight`, 1 by default, at most 8). With 1 a load waits for each
  bulk before it reads on. With more, one load asks for up to that many bulks of indexing pressure on the domain and
  holds as many in the engine's heap (5 MB of source text each by default; the heap they take is more, not measured). The engine opens at most 10 connections to
  one endpoint, and all loads, projections and queries share them, so with several loads at once keep the sum below
  that. Rows are then not stored in the file's order: keep 1 when a file repeats an id and the last row must win. Go
  back down when `ThreadpoolWriteRejected` rises. The effect on load time is **not measured**. No new permission is
  needed.
- **Bulk writes of a projection** (`fuse.projection.bulk.inFlight`, 4 by default). A projection keeps up to 4 bulks of
  one page each in flight and retries a 429 with `load.bulk.retries` and `load.bulk.backoffMs`. The page size is the
  bulk size (`load.bulk.maxRows` and `maxMb` don't apply), so one projection asks for up to 4 pages of indexing
  pressure on the domain and holds up to 4 in the engine's heap. The engine opens at most 10 connections to one
  endpoint (the OpenSearch client's default): two background projections, the most that run at once, can hold 8 of them,
  and other queries share the rest. Lower it to 1 or 2 on a small domain or when
  `ThreadpoolWriteRejected` rises. Faster on one local node ([measured](../benchmarks/PROJECTION_TIMING.md)); the
  effect on an AWS domain is **not measured**. No new permission is needed.
- **Heap floor: plan for a 2 GiB JVM heap or more on the data nodes** (an instance with 4 GiB of memory or more, since the
  heap is half the memory). In YANG-DB's own CI (one Docker OpenSearch node, no AWS domain), loading 10 copies of the
  tutorial data and then running the e2e queries on a 512 MB heap tripped the parent circuit breaker 4 times, and on a
  1 GB heap 256 times (the load peaked at 762 to 782 MB); a tripped breaker answers HTTP 429, which showed up as
  the occasional failure of a scan (Q54). CI now runs that node with 2 GB. Not measured: which instance types or load
  sizes a real domain needs, or the breaker count at 2 GB over many runs. Watch the domain's `ParentBreakerTripped`
  (or the `breakers.parent.tripped` node stat) and `JVMMemoryPressure` metrics; if the breaker trips, add heap before
  lowering `maxMb`.
- **Upgrading.** Rebuild the image on a new `BASE` (or a changed ontology) and deploy it with a new tag.

### Without sticky sessions (F35.3b, F35.4b)

**Status: built for 0.21.0, checked in Docker, not run on AWS.** From 0.21.0 a cursor on a Point in Time continues on
another engine task, or after a restart. Verified: two engine containers on one OpenSearch 2.19 container, without a load
balancer (`docker/e2e/cursor_handover.py`, in CI): no row missing or repeated against a run on one engine, a live
lease refused, an expired one taken over, the same after a restart of the first engine, and an async projection whose
engine was killed halfway run to its end by the other, with the same documents. **Not verified:** everything
that needs AWS, see the checklist below (all items: not run). Until it is run, **keep the target group's
stickiness on** (the template does, `stickiness.type` `lb_cookie`) for production traffic.

**How it works.** The cursor's document in `fuse_system` holds its Point in Time, the pages it returned so far and the
task that holds it. A task that is asked for the next page of a cursor it doesn't hold:

- answers **409** while the holder's lease runs, with `Retry-After` (seconds) and `retryAfterSeconds` in the error. The
  Python client gives it as `Conflict.retry_after`;
- else takes the cursor over, runs the saved plan again on the same snapshot, reads past the pages already returned,
  checks that they hold the same rows, and returns the next page
  ([design](../revival/F35_DURABLE_CURSORS.md)). The former holder, if it is still there, is then refused in its turn.

A **projection** is run again from its first row instead, on the same snapshot, and overwrites the rows saved before.
The client restarts it by asking the same cursor for a page again: no task picks it up by itself. If the second run
reads other rows, the projection ends `failed`. `GET .../projection/progress` is answered only by the task that runs it
(`404` elsewhere), so without stickiness poll the cursor's `state`: `running_elsewhere` or `open` while it runs, then
`done` or `failed`; `interrupted` means that its task is gone and a page request restarts it. This holds on a Point in
Time only: a projection on scroll paging shows `interrupted` on the other tasks 30 s after it started, although it
runs. Rows that OpenSearch refused don't change the state: `done` says that every row was read, and only the progress
record counts the refused ones (`errors`), so compare the number of saved rows when that matters.

**What can then be removed.** The design keeps stickiness as an optimisation (a client usually stays on the task that
holds its iterator, which avoids a replay), so removing it is a choice, not a requirement:

| Setting | In the template | Without it, from 0.21.0 |
|---|---|---|
| Target group `stickiness.enabled` (and `stickiness.type`, `stickiness.lb_cookie.duration_seconds`) in `TargetGroupAttributes` | on | may be turned off when every cursor reads a Point in Time; leaving it on stays valid, and is faster |
| Session affinity in your own proxy or client | needed for cursors on scroll paging | not needed for cursors on a Point in Time |

The template is **not** changed here, and no template parameter for this is specified in the design: the change is a
future edit of the `TargetGroupAttributes` block.

**What must still hold.**

- The cursor uses **Point in Time**: `"consistent": true` on the cursor request, or `opensearch.paging.mode = pit` for
  the engine. The shipped configuration uses `scroll`, whose cursors stay on their task and answer `409` elsewhere.
- It is a `paths`, `forwardPaths`, `csv`, `subgraph` or `projection` cursor, on a query without inner queries and whose
  plan has no join. Other cursors (graph, count, find paths, neighbourhood) answer `409` with the reason; their saved
  pages are still read.
- The Point in Time has not expired: it stays open for the query's `ttl` after its last
  extension, by a search, a page or a heartbeat (Q170: the engine extends it with a search for no rows, at most every 10 seconds, so a
  long read of saved rows no longer lets it expire; it needs only `read`; at most 10 seconds before the last page). The query has not expired either: such
  a cursor moves the expiry of its `_volatile` query with every page and heartbeat, and one `ttl` after the last one
  another task answers `404`. Set a `ttl` longer than the lease plus a client's longest pause; for a projection, longer
  than it takes to notice that its task is gone.
- **A client waits for the lease.** Without stickiness, each page that lands on another task than the one before waits
  up to `fuse.resources.cursorLeaseMillis` (default 30000) and then costs a second reading of all earlier pages. So a
  long cursor spread over tasks is slow. Stickiness avoids both; a lower lease shortens the wait, at one more small
  write for each third of a lease that a cursor is being read. Keep it well above the clock difference between tasks,
  since each compares the other's heartbeat with its own clock, and above a long garbage collection.
- After a task dies or is replaced, its cursors wait for the rest of the lease in the same way.
- Post each query under its own id. A query posted again under the same id is another query: a cursor of the first one
  answers `409` elsewhere.
- A page larger than `fuse.resources.pageMaxBytes` is not saved: `GET .../page/{id}/data` on another task than the one
  that made it answers `404`. `nextPageData` returns the rows in one call and avoids it.
- The engine tasks share the one `fuse_system` index on the domain; the permissions are the same (`index` and `read`).
- Cursor ids are unique across tasks and restarts from 0.21.0: a cursor that can move, or that is made on a query read
  back, has an id such as `2-9f3c01ab`; others keep plain numbers. Read the id from the answer that creates the cursor.
- Other session state is separate: `fuse-mcp` keeps its sessions in memory in one task (see the MCP bullet above), so
  its stickiness is not covered by this change.

**Load balancer settings to prefer.**

- **Algorithm: least outstanding requests** (target group attribute `load_balancing.algorithm.type` =
  `least_outstanding_requests`). It sends each new request to the task with the fewest requests in flight, so a task
  busy with a long scan or a deep traversal gets fewer new ones, where round robin ignores that. Query cost differs a lot between a
  point lookup and a deep traversal (no measurement here), so a count of requests in flight should track load better than turns. It is not in the template
  today. Measured only with an nginx `least_conn` approximation on one CI runner, not with the AWS load balancer, and
  its combination with stickiness is not checked: with stickiness on, a stuck client stays where it is, whatever the
  algorithm.
- **Health check:** `/fuse/health` as today. Choose the interval, the healthy and unhealthy thresholds and the timeout
  from the time an engine needs to start and answer (the template's `HealthCheckGracePeriodSeconds: 180` is the
  service's start-up allowance); the guide has no measured values for them, so measure first (checklist below).
- **Deregistration delay:** with stickiness off, a draining task should be given at least the time of its longest
  in-flight request; a cursor on a Point in Time that is open on it is taken over by another task after the lease. No value is
  recommended: it is to be set from the checklist's measurement.

**Verification checklist for the AWS session (all items: not run).** Use at least two engine tasks on Fargate behind the
real load balancer, stickiness off, cursors on a Point in Time, with a 0.21.0 build.

| # | Check | Measure | Pass when | Result |
|---|---|---|---|---|
| 1 | Page on another task | read page 1 of a Point-in-Time cursor, send page 2 to a different task (use the task id each task draws at start, in the cursor document's `engine`) | page 2 equals the rows of a run on one task, none missing, none repeated | not run |
| 2 | Kill a task mid-cursor | stop the task that holds a cursor between pages; the client keeps asking for the next page | the client continues the same cursor, after a retry while the lease runs out, if one is needed; rows identical to an uninterrupted run | not run |
| 3 | Rolling deploy | replace the tasks with a new task definition while clients read cursors | no client re-posts a query; none gets a `409` except one with a `Retry-After`, or for an expired Point in Time | not run |
| 4 | Two tasks race for one cursor | send the same page request to two tasks at once after the lease has passed | exactly one takes it; the answers do not return different rows for one page | not run |
| 5 | Expired Point in Time | wait past the keep-alive, then ask a next page | `409` with the reason and no `Retry-After`; saved pages still read | not run |
| 6 | Cost of a recovered page | time the first page after takeover against a normal page, and the domain's search count for it | both recorded, no target set in advance | not run |
| 7 | Spread | count requests per task under load, with the algorithm on `least_outstanding_requests`, then on round robin | the per-task shares and each task's `fuse_requests_in_flight` recorded | not run |
| 8 | Health and draining | stop a task under load; watch target health and the client's failed requests | time to deregister, and the requests that failed, recorded; then set the deregistration delay from them | not run |

Until a run fills the Result column, treat the guidance on removing stickiness as untested.

## Index settings

The engine creates its indices with `index.codec`, shards and replicas taken from the config file (ROADMAP 7.15, 7.20).
They apply to **new** indices only: shards and codec cannot change on an index that exists, so an existing domain's
indices keep what they have until you reindex.

| Key | Engine default | Quickstart config | Meaning |
|---|---|---|---|
| `opensearch.index.codec` | `zstd_no_dict` | `zstd_no_dict` | `index.codec` of entity and relation indices; `""` sets none (the domain's default applies) |
| `opensearch.index.projection_codec` | `zstd` | `zstd` | the same for the saved-results indices (`projection_*`, 1 shard) |
| `opensearch.index.shards` | 3 | 1 | primary shards of an entity or relation index |
| `opensearch.index.replicas` | 1 | 0 | replicas of every index created |

**A composable index template over the engine's indices.** The engine keeps its mappings and settings (types, shards, codec,
replicas) in legacy `_template`s, which OpenSearch ignores, silently, once a composable `_index_template` matches the index. Up to
0.19 such an index was created without them (a keyword field became `text`, shards and replicas fell back to the domain's defaults)
and the engine's reads could come back empty. Since 0.20 the engine states them in the create request (it reads the templates
back, `indices:admin/template/get`, already in `fgac-role.json`), so they win over a composable template; a setting or field only
yours has is added, and a field yours maps as a leaf where the engine has an object fails the creation with an error. Two cases remain, so still keep such templates off the entity, relation and `projection*` index names: an index
OpenSearch creates by itself on a first write, and an index created before the upgrade (reindex it). The standing smoke domain had
such a template for replicas; it is deleted at spin-up and at the start of every smoke run on a standing domain, see the smoke README.

**The codec on Amazon OpenSearch Service 2.19: checked (2026-12-10).** `zstd` and `zstd_no_dict` exist in OpenSearch since 2.9
(upstream docs). On a real 2.19 domain the smoke test created an index with each of `zstd`, `zstd_no_dict`, `best_compression`
and `default` (2 shards, 0 replicas), read the codec back and force-merged each: all accepted. Other versions of the service
(3.x) are unchecked. If index creation fails with an unknown or disallowed codec, set
`opensearch.index.codec = ""` and `opensearch.index.projection_codec = ""` (or `default` / `best_compression`, which
every version has) and report it. A snapshot restored into a cluster that lacks the codec fails, so keep the target on
the same or a newer version. The ZSTD codecs are not allowed on k-NN indices; the engine sets none on them.

**Vector properties (k-NN, F16, 0.17).** `knn(d.embedding, $v, 10)` in Cypher runs the k-NN plugin's `knn` query, so
the field must be mapped as `knn_vector`. An ontology property of type `knn_vector(384)` makes the engine generate
`{"type": "knn_vector", "dimension": 384, "method": {"name": "hnsw", "space_type": "cosinesimil", "engine": "lucene"}}`
and `index.knn: true` on that entity's index, with no codec (the zstd codecs are not allowed on k-NN indices);
`knn_vector(384, l2, faiss)` picks another space type and engine. Amazon OpenSearch Service ships the k-NN plugin on
every OpenSearch version (nothing to install); the `lucene` engine needs 2.x or later, `faiss` and `nmslib` are
available too (nmslib is deprecated upstream in 2.19+, and `faiss` on UltraWarm or cold storage is not searchable).
For an index you map yourself (an existing index under an `Event` mapping), declare the property with the same type
in the ontology and keep `dimension` equal to your embedding model's. The engine searches the vectors over REST only;
a knn query is a plain search, so the **read** permission of Step 1 covers it. k-NN graphs live off-heap on
the data nodes: size their memory per AWS's k-NN guidance (roughly 1.1 x (4 x dimension + 8 x M) bytes per vector
for HNSW, M = 16 by default). Not yet checked on a real domain: the [smoke test](aws/smoke/README.md) now creates a `smoke_knn` index with 16-dimension vectors and checks the nearest-neighbour order (the engine role of the smoke test is given that index; the role of Step 1 is unchanged, as it names your own indices).

**Shards and replicas by size.** These are starting points taken from general OpenSearch sizing practice (about 10 to
30 GiB of primary data per shard for search workloads), not measured on YANG-DB data; check them against AWS's
sizing guidance for your domain.

| Primary data in the graph indices | Shards per entity / relation index | Replicas |
|---|---|---|
| Tutorial or demo, one data node | 1 | 0 (a replica cannot be assigned on one node, so 1 turns the cluster yellow) |
| Up to about 30 GiB per index, two or more data nodes | 1 | 1 |
| About 30 to 300 GiB per index | 1 shard per 10 to 30 GiB, no more than the data nodes' vCPUs together | 1 (2 for Multi-AZ with standby) |

Relations are stored twice (one document per end), so count the relation indices at twice the CSV size. Measured
store sizes with and without the codec are in the pull request that added the setting (`bench.py --codec-compare`).

## Partial answers from the domain
From **0.22.0** a query fails with HTTP 500 (`Incomplete search, ...`) when OpenSearch could answer only part of a search: a
shard without an active copy (a red index), a shard that failed or rejected the search under load, or a search that timed
out (for example under the cluster setting `search.default_search_timeout`). Before, the rows of the other shards came back
as if they were all. A lost node doesn't cause it while a replica of each shard is active, so keep at least one replica on
domains with more than one data node. An open scroll or Point in Time reads the shard copies it started on, so its next page
can still fail when their node is lost: run the query again. There is no setting to turn it off (KNOWN_ISSUES Q103).

## Materialized entities

The engine can build an entity's index from another index with an OpenSearch transform
([IndexProvider.md](../info/components/IndexProvider.md#materialized-entities), F51.3). It is off by default: set
`fuse.materialized.enabled = true` in `application.conf`, and add these permissions to the engine's role. `fgac-role.json`
doesn't have them, because nothing else needs them:

```json
{
  "cluster_permissions": ["cluster:admin/opendistro/transform/*", "cluster:admin/ingest/pipeline/*", "cluster:monitor/health"],
  "index_permissions": [
    { "index_patterns": ["<the indices to build, and their aliases>"], "allowed_actions": ["indices_all"] },
    { "index_patterns": ["<the source indices>"], "allowed_actions": ["read", "indices:admin/mappings/get", "indices:monitor/health"] }
  ]
}
```

The list is from the plugin's source and **has not been tried on a domain**; a missing permission shows in the call's error, or
in the status's `failure`, since the transform runs with the engine's role. A transform reads its whole source at each run, and
its cost is not measured: run it outside peak hours first. On several engine tasks, set the key and register the provider on each;
the calls keep no state in the engine, so any task can answer them.

## Traversal budgets

From 0.17.0 (F26) the engine caps what one cursor's traversal may read, so that a hop through a node with millions of
relationships fails fast (or returns a truncated, flagged result) instead of loading the domain. The keys go in the
engine's `application.conf`; a cursor request's `budget` can lower them, never raise them. Details:
[traversal-budgets.md](../tutorial/sample/dragons/traversal-budgets.md).

| Key | Engine default | Quickstart config | Recommended on a managed domain |
|---|---|---|---|
| `fuse.traversal.budget.maxNodes` | none | 5,000,000 | 1,000,000 on `t3`/`m6g.large`; 5,000,000 on `r6g.xlarge` and larger |
| `fuse.traversal.budget.maxFrontier` | none | 1,000,000 | 100,000 to 1,000,000, the same ratio. The levels of a variable-length relationship `[:T*n..m]` are one hop, so their frontiers add up against this cap |
| `fuse.traversal.budget.maxEdgesPerNode` | none | 100,000 | 10,000 for interactive and agent (MCP, F28) traffic; 100,000 for batch |
| `fuse.traversal.budget.maxPaths` | 100,000 | 100,000 (the default) | 100,000, not measured: a starting value until a run. The partial paths one variable-length relationship holds at one level (F2.2, 0.19.0), over the cursor; 0 turns it off |
| `fuse.traversal.budget.timeoutMs` | none | 600,000 | 30,000 for interactive and agent traffic, under the load balancer's idle timeout (60 s by default); longer only for batch tasks |
| `fuse.traversal.budget.onBreach` | `fail` | `fail` | `fail`; clients that prefer a partial answer ask for `truncate` per request |

These recommendations are starting points derived from the domain sizes above (a hop reads its frontier's
relationships in scroll pages of `opensearch.scroll_size`), not measured on a domain; check the domain's
`SearchLatency` and `ThreadpoolSearchRejected` metrics and lower the caps if a single query moves them. A breach is
answered with HTTP 422 (on the page route and on the routes that fetch a first page, `POST /fuse/query` and the `/run` routes) and does no harm to the domain: the hop stops reading at the cap.
Before 0.19.0 a `maxFrontier` breach with `onBreach: fail` was not refused: the call answered 201 with the hop's rows
missing and no `truncated` flag (Q67; by the same code path a `timeoutMs` breach at the start of a hop, not measured).
On an older engine, treat `maxFrontier` as a silent cap, not a refusal.

`maxNodes` adds up over all the pages of one cursor for a traversal. For a plain scan (one type, no relationship) it counts
per page since 0.20.0, so a paged read or a projection of a type of any size no longer answers 422 at the 5,000,001st node
(KNOWN_ISSUES Q68), and `maxNodes` need not be raised for it; a `graphHierarchy` cursor counts it per page too since 0.22.0 (Q106). It still bounds a `graph` cursor, whose page is the whole graph so
far, and a count that has to read every row in one call.
Before 0.20.0, raise it for a domain that holds more rows than that and is read whole. The smoke test raises `maxNodes`,
`timeoutMs` and `opensearch.default_search_size` for a bulk load, see [the smoke README](aws/smoke/README.md).

A second limit caps a large read: `opensearch.default_search_size` (engine default and the shipped Dragons config:
10,000,000) is the most rows one search of a step reads when the step has no limit of its own, such as a scan of a type
or a hop without a `LIMIT`. Until 0.19.0 the search ended at that count without an error or a flag, so a read or count
of more rows answered exactly 10,000,000 (KNOWN_ISSUES Q69, found by the 10,000,500-row smoke run). Now it follows the
cursor's `onBreach`, like a budget: HTTP 422 `scan limit reached: more than opensearch.default_search_size=...` with
`fail` (the default, also for a cursor with no budget), or the first 10,000,000 rows flagged
`truncated: {"budget": "scanLimit", ...}` with `truncate`. Exactly 10,000,000 rows is complete and not flagged. A count
the planner pushes into one search (the hit total) is not capped. For a domain whose types hold more rows than that and
are read whole, raise `opensearch.default_search_size` in the engine's `application.conf` (and `timeoutMs`; before 0.20.0
also `maxNodes`); how many rows one engine task reads within its heap and time is not measured. A projection with
`"async": true` follows the cursor's budget too since 0.20.0 (KNOWN_ISSUES Q72): past the cap its progress ends `failed`, or
`done` with `truncated` when the cursor asked for `truncate`. Before, it always failed there, and no traversal budget applied to
it: an async projection that follows relationships past `maxNodes`, `maxFrontier`, `maxEdgesPerNode` or `maxPaths` used to finish,
and now ends `failed` with the default `onBreach: fail` (the rows written until then stay in the index). Raise the cap that its
`error` names. Its `timeoutMs` counts per page read, not over the whole save.

`opensearch.max_search_size` (1,000,000,000 by default) is the most rows a `LIMIT` returns. A larger `LIMIT` is lowered to
it, and since 0.20.0 the last page says so when rows were left out: `truncated: {"budget": "limitCap", ...}`, never a refusal
(KNOWN_ISSUES Q73). Only a deployment that lowers the key can meet it.

A projection that runs longer than its query's `ttl` (default 5 minutes) failed before 0.19.0 (KNOWN_ISSUES Q70): the
query expired under it, since only client calls count as use and polling `/projection/progress` is not one, and its
expiry cleared the scroll the projection was still reading. The 10,000,500-row smoke run's background projection stopped
at 4,230,000 rows after about 310 s, `failed` with an `OpenSearch exception [type=se...` text cut short by the smoke. The
cause is read from the code; the full error of that run was not recorded. Now a query whose projection is still running
does not expire, and its `ttl` counts again from when the projection ends. A failed background projection's `error`
now carries the causes under the top error (a failed search says only `all shards failed` at the top), and the engine
log has the whole stack (`projection of query ... failed`). Nothing to change in the domain or the role: the scroll's own
keep-alive (`opensearch.scroll_time`, 600000 in the image) is renewed with every page.

The planner also reads `maxNodes` (F2.2, 0.19.0): it caps its cost estimate of a variable-length relationship
`[:T*n..m]` at that value. The pattern-estimator configurations use it; the shipped count-based configuration doesn't.

For a variable-length query, `maxNodes` is cumulative over the cursor (every level and page add up) and `maxPaths` is counted per hop
and level, after paths that reuse a relationship are dropped. Which values suit a domain is not measured: the local runs used 50 on the
tutorial's small `Know` graph only.

The longest variable-length relationship the engine accepts is a query setting, not a budget:
`query.variableLength.maxHops` (F2.2, 0.19.0), default 5, allowed 1 to 8; any other value stops the engine at start.
A pattern with a larger upper bound, or none (`*`, `*n..`), is refused with HTTP 400. Not measured on a
domain: each level reads its frontier's relationships, so a deep pattern on a dense graph is held back by `maxPaths`,
`maxFrontier` and `timeoutMs`, not by this setting.

The `neighbourhood` cursor (F29, 0.17.0) adds one more cap: `fuse.neighbourhood.maxIds` (default 10,000, at most
65,536), the distinct ids it puts in the `ids` filter of its one search. It uses the same `onBreach` and the same 422.
The search is an ordinary read of the tag's index, covered by the `read` action group of step 1's role (`fgac-role.json`).
Recommended: keep the default for interactive and agent traffic. Not measured on a domain. Details:
[neighbourhood-search.md](../tutorial/sample/dragons/neighbourhood-search.md).

## Sizing

How big a domain you need depends on your data and your queries, and this guide does not give a rule. What we have is a
[benchmark report](../benchmarks/aws.html): the AWS smoke test at three domain sizes, small (one `t3.small.search` node, 10 GB),
medium (one `m6g.large.search` node, 50 GB) and large (the same node, 100 GB), each with the rows it loaded, the time to load them,
saving results and reading them back, query latency, concurrent queries and an engine restart. Read it as one sample per size, taken
in one region on one day, on a single node with one engine in front of it.

**Plan a data size (calibrate first).** Bytes per row is a measurement of your rows, not a constant. The smoke records it after the bulk load
and after each projection (`storage` in results.json: primary and total store bytes, bytes per row primary and total, replicas, each node's disk
used percent) for its generated Horse rows only. To size a large load, run about 20,000,000 rows first, then turn the measured
`bytes_per_row_primary` into a row count with `python3 docs/deploy/aws/smoke/size_plan.py --target-gb <GB> --from-results results.json --nodes <n> --volume-gb <gb>`.
The plan must keep primary plus replica copies under the low disk watermark: OpenSearch stops allocating to a node at 85% disk used, so
primary + replicas has to fit in 85% of data nodes x volume_gb (the tool says whether it does, in GB of 1024^3 bytes), and merges, the
saved-results index and the translog need room on top. Steps and caveats: [the smoke README](aws/smoke/README.md#plan-a-data-size-calibrate-with-a-20m-row-run-first).
No bytes-per-row figure from a 20,000,000-row run exists yet (not measured).

**1 TB plan and its Terraform (written 2026-12-22, never applied).** [SIZING_1TB.md](../benchmarks/SIZING_1TB.md)
sizes a 1 TiB run for a variable data-node count (worked example: 9 x `r8g.xlarge.search`, 250 GiB gp3, 3 dedicated
masters, 3 AZs). [aws/terraform/1tb](aws/terraform/1tb/README.md) builds its network (VPC, one private subnet per AZ,
one NAT gateway), the domain as a **VPC domain** (encryption at rest and node-to-node, HTTPS only, an IAM access
policy naming the engine role, FGAC off: see the README for why), the engine's EC2 role and instance profile (the
Step 1 HTTP actions plus SSM, no keys, no SSH) and a budget alarm. State and tfvars stay out of git. Engines, loaders,
the load balancer and the run workflow are a later part.

**The engine on EC2 (workflow `aws-engine-ec2-smoke.yml`, built 2026-12-26, first run 2026-12-27: 1,000,000 rows, passed).** The recorded runs had the engine on a GitHub runner,
outside AWS. This manual workflow starts one Graviton instance that runs the engine and the load against the standing smoke domain, brings the numbers back
and terminates the instance. The engine signs with the **instance profile** through the SDK's default chain, the setup of Step 1 on EC2. If your engine runs
in a container on EC2 with bridge networking, set the instance's metadata hop limit to 2, or the container cannot read those credentials. The deployer role needs `ec2:RunInstances`, `ec2:TerminateInstances`,
`ec2:DescribeInstances`, `ec2:CreateTags`, `iam:PassRole` on the engine role, `ssm:SendCommand`, `ssm:GetCommandInvocation`,
`ssm:DescribeInstanceInformation` and `ssm:GetParameter`; the engine role needs `AmazonSSMManagedInstanceCore` and a trust statement for
`ec2.amazonaws.com`. Policies, setup and how the instance is always ended:
[the smoke README](aws/smoke/README.md#the-engine-on-ec2-workflow-aws-engine-ec2-smokeyml-built-2026-12-26-first-run-2026-12-27). Its opt-in `slice_test` input (not yet run on AWS) also measures whether one
projection cut into slices would be faster. Its `load_streams` (1 to 8 parallel load requests), `index_shards` (primary shards of every index the engine creates, `opensearch.index.shards`) and `load_sweep` inputs (built 2026-12-28; the 40,000,000-row sweep and the 100 GB load ran on 2026-12-29, see [the results](../benchmarks/LOAD_100GB_PLAN.md#results-2026-12-29)) are described in [the smoke README](aws/smoke/README.md#parallel-load-streams-load_streams-index_shards-load_sweep); `opensearch.default_search_size` must stay at or below 2,147,483,647, because the engine casts it to a 32-bit integer ([Q100](../revival/KNOWN_ISSUES.md)). Its opt-in `agg_bench` input (run on AWS once, at 1,000,000 rows, 2026-12-29: 37 cases, every answer equal to OpenSearch's, see [the results](../benchmarks/aws.html#agg-1m-standing); 10,000,000 and 100,000,000 rows not run; two attempts failed before it; own row count `agg_rows`, ids above the load's) times the Cypher aggregate functions at scale and checks each answer against OpenSearch
([plan](../benchmarks/AGG_BENCHMARK_PLAN.md)). AWS cost: not measured.

**Scaling out (more engine tasks).** The smoke test's `engine_tasks` input (2 or 3, built 2026-12-17, not yet run on AWS)
runs that many engine containers behind nginx `least_conn`, the closest local match to the load balancer's "least
outstanding requests" algorithm (an approximation), without stickiness. All of them run on **one GitHub runner and share its
CPU**, so it measures how load is spread and what a cursor does on another task (a saved page is served, a next page is
refused with 409, F35.3a), not how throughput grows with tasks: the same load on one task and through the balancer is shown
side by side, with no scaling claim. Each task's share is counted from a header the balancer adds; `GET /fuse/metrics` is scraped too, but
its query timer misses `GET /query/cypher/run` (KNOWN_ISSUES Q58) and when this run was made it had no in-flight, CPU or heap gauge
(0.19.0 added them, the engine load report, #517; not yet read by a smoke run). Separate Fargate
tasks are a later run. Its cursors use the default scroll paging, so these 409s stay from 0.21.0 on too; a cursor on a Point in
Time that continues on another task is not part of the smoke test yet. Keep sticky sessions (Step 6, "More tasks").

What it does **not** measure: the AWS cost of a run or of a domain, multi-node, multi-zone or dedicated-master domains (the smoke test's `data_nodes`, `zone_aware` and `dedicated_masters` inputs are built, with their checks, but not yet run on AWS), UltraWarm
or other storage tiers, your own mappings and query mix, and anything bigger than large (a huge size is planned). Until a run is
recorded the page says so and shows no numbers. Check the domain's real price in the
[AWS pricing calculator](https://calculator.aws/) for your region. The smoke test's own runbook, including how a result is
produced and committed: [smoke/README.md](aws/smoke/README.md).

## Keeping this guide current

AWS is a long-term target, so this guide changes with the engine. A change that touches any of the following
updates this guide, and the files in `docs/deploy/aws/`, in the same pull request:

| When a change touches… | Update |
|---|---|
| How the engine connects to OpenSearch (credentials, TLS, hosts, timeouts) or its config keys | Step 3 and the Dockerfile; the sidecar's role in the template (F1 makes it optional) |
| The OpenSearch APIs the engine calls (a new action in `RestBridgeClient`) | Step 1 and `fgac-role.json` |
| The indices the engine creates or writes (system indices, saved results, F31's stage indices) | Step 1, `fgac-role.json`, step 6 |
| Loading: bulk size, retries, index settings changed around a load (F10a, 7.16) | Step 1's load permissions, step 6's bulk sizes |
| Mappings onto existing indices (F20, F21) | Step 2 |
| The REST API: authentication (F1), multi-tenancy (F14), cursors and their state | Step 4's authentication note, step 6's "More tasks" |
| Saved results and their lifecycle (F22) | The status table, step 6 |
| Limits, metrics, scaling (F15, F26, F31), or the smoke test's scales | Step 6, "Sizing"; F31.2's AWS runners (EMR Serverless, Step Functions with Lambda) get their own section |
| A release, or a supported OpenSearch version | Step 0, step 3's `BASE`, the status table |

The status table at the top is the summary: move a line from "not yet" to "works" when the feature ships.

## Related

- [Releases and compatibility](https://yang-db.github.io/yang-db/releases.html)
- [IndexProvider: mapping an ontology onto indices](../info/components/IndexProvider.md)
- [Long-running queries and saved results](../tutorial/sample/dragons/long-running-queries.md)
- [The Flights example](../examples/flights/index.html): the schema, queries and saved results, live against an engine
  you point it at (CORS is open, so it can use yours from inside the VPC)
- [Roadmap](../revival/ROADMAP.md): F1 (credentials and API authentication), F20, F21, F22.3, F26, F31
- [F55 research: storage tiers and managed offerings](../revival/F55_AWS_STORAGE_TIERS.md): Graviton, UltraWarm,
  cold storage, managed storage, Serverless, zero-ETL and S3 Tables, as research directions (not tested here)
