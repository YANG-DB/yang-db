# YANG-DB on an existing Amazon OpenSearch Service domain

This guide adds a graph layer to an OpenSearch domain you already run on AWS. Your indices stay where they are and
stay as they are: YANG-DB runs next to the domain as a container, maps an ontology onto your indices, and answers
graph queries (Cypher) by sending ordinary searches to the domain.

Nothing is installed on the domain. Amazon OpenSearch Service doesn't accept custom plugins, and YANG-DB doesn't need
any.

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
| Reach a domain that uses IAM | Through the SigV4 signing sidecar. The engine itself sends no credentials yet (no SigV4, no basic auth): roadmap F1 |
| Protect the engine's API | Through the load balancer or an API gateway in front. The API has no authentication of its own: F1 |
| Map your existing indices without copying them | Yes, from **0.12.0**: the `Event`, `Field` and `Derived` mappings. With 0.11.0, the data must be in YANG-DB's own layout (one document per entity and per relationship) |
| Draft the ontology from your mappings | Yes, from **0.12.0**: the mapping assistant (`POST /fuse/mapping/suggest`, `tools/map_index.py`) suggests the ontology and index provider, checks them against the domain's data and registers them; with 0.11.0 you write them by hand |
| Save a query's results, page through them | Yes (`cursorType=projection`, then `GET /fuse/query/{id}/projection`) |
| Aggregate over saved results | Yes, from **0.13.0**, for any ontology: each saves to its own `projection_<ontology>` index. With 0.12.0, it fails with HTTP 500 for any ontology except the bundled Dragons one; reading them back works |
| Guards against a runaway query | None yet (F26) |
| One large query spread over several machines | Not yet; a query runs inside one task (F31) |
| Tested against a real Amazon OpenSearch Service domain | **Not yet.** The engine's calls are standard REST APIs that the service allows, but step 5's smoke test is the proof |

## Step 0. Look at the domain

Answer three questions before you start:

1. **Which OpenSearch version?** Pick the engine release for that major version (the
   [compatibility page](https://yang-db.github.io/yang-db/releases.html) lists them):
   - OpenSearch 3.x: 0.14.0, built against 3.10.1.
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

- **read** on your indices: search, get, scroll, point in time, mappings;
- **write** only on the engine's own indices: `.idgenerator`, `fuse_system`, and `projection*` for saved results
  (one `projection_<ontology>` index per ontology, created on its first save, since 0.13; `projection` before);
- since 0.16 `fuse_system` also holds one document per query and one per cursor (`kind: query` and `kind: cursor`;
  the query's chosen plan is saved with it), for every query, not only `_stored` ones, and the index mapping is
  versioned (`_meta.fuse_system_mapping_version`, now 2). They are written when a query or cursor is created, so the
  role needs `index` and `delete` on `fuse_system` (it already does). Set `fuse.resources.durable = false` to stop
  saving them; expired non-`_stored` query documents are not served but are removed only by the clean-up of F35.2;
- the cluster calls `_cluster/state`, multi-search, multi-get and bulk, and index templates (0.13 removes the
  `projection` template 0.12 wrote, once, before creating the first per-ontology index);
- delete by query on `projection*`, to delete saved results (since 0.13; `indices_all` in `fgac-role.json` covers it).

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
- **FGAC with the internal user database only (basic auth).** The engine can't send a user name and password yet
  (F1). Use IAM for the engine's role, or wait for F1.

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

**Or let the engine suggest the pair (0.12, ROADMAP F32).** `POST /fuse/mapping/suggest {"indices": ["your-index-pattern-*"]}`
reads your indices' mappings and runs aggregations on them. It answers with an ontology and an index provider to
review, with the reason for each element, and changes nothing. `POST /fuse/mapping/validate` checks a pair against your data the same way, and advises on index templates (keyword ids, `doc_values`), patterns for rolling indices and where queries should start.
`POST /fuse/mapping/register` checks it, then registers it. From a shell, `tools/map_index.py` does the same against your
engine's URL; the [guide](../tutorial/map-your-indices.md) walks through it. Neither needs a permission beyond those of the role
below (`read` and `indices:admin/mappings/get` on the indices you point it at). See the
[spec](../spec/mapping/SPEC.md).

## Step 3. Build the engine image

The engine reads its configuration only from the config file in the image, not from environment variables, and keeps
ontologies sent to its API in memory only. So build one image that carries both:

```bash
mkdir -p yangdb-image/ontology yangdb-image/indexProvider
cp Payments.json yangdb-image/ontology/
cp PaymentsIndexProvider.conf yangdb-image/indexProvider/

aws ecr create-repository --repository-name yangdb
aws ecr get-login-password | docker login --username AWS --password-stdin <account>.dkr.ecr.<region>.amazonaws.com

docker build -f docs/deploy/aws/Dockerfile \
  --build-arg BASE=ghcr.io/yang-db/yang.db:0.14.0 \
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

**Put authentication in front before anyone else uses it.** For example, an HTTPS listener with Cognito or OIDC
authentication on the load balancer, or an API Gateway private integration. Until F1, anyone who reaches the load
balancer can query everything the engine's role can read.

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

## Step 6. Run it

- **Sizing.** One query's working set lives in one task: every hop's results are held in memory until the rows are
  assembled. Raise `TaskMemory` (and the image's `--heapSize`, about three quarters of it) for deep queries over
  large indices.
- **More tasks.** `DesiredCount` adds tasks for more concurrent users. Sticky sessions keep a client on the task that
  holds its query's cursor.
- **Load on the domain.** The engine's work reaches the domain as searches, so watch the domain's search latency and
  thread pool queues, and its slow log, when you open the graph to more users.
- **Saved results** stay in their ontology's `projection_<ontology>` index until you delete them: `DELETE
  /fuse/query/{id}/projection` for one query, or `DELETE /fuse/projection?olderThan=7d` from a scheduled job to
  expire them. `GET /fuse/projection` lists them.
- **Metrics.** `GET /fuse/metrics` returns Prometheus text: `fuse_query_latency_seconds` (a timer per `language`),
  `fuse_cursors_open`, and `fuse_planner_cache_hit_rate` / `fuse_planner_cache_gets_total`. To scrape it from ECS,
  either run the CloudWatch agent as a sidecar with a `prometheus` scrape job on `localhost:8888/fuse/metrics`
  (metrics land in CloudWatch under the `CWAgent` namespace), or run an ADOT (OpenTelemetry) collector sidecar whose
  Prometheus receiver scrapes the same path and remote-writes to an Amazon Managed Service for Prometheus
  workspace (task role needs `aps:RemoteWrite`). The endpoint is not authenticated until F1; keep it off the public
  listener (a rule on the load balancer that only forwards `/fuse/query*`).
- **Upgrading.** Rebuild the image on a new `BASE` (or a changed ontology) and deploy it with a new tag.

## Keeping this guide current

AWS is a long-term target, so this guide changes with the engine. A change that touches any of the following
updates this guide, and the files in `docs/deploy/aws/`, in the same pull request:

| When a change touches… | Update |
|---|---|
| How the engine connects to OpenSearch (credentials, TLS, hosts, timeouts) or its config keys | Step 3 and the Dockerfile; the sidecar's role in the template (F1 makes it optional) |
| The OpenSearch APIs the engine calls (a new action in `RestBridgeClient`) | Step 1 and `fgac-role.json` |
| The indices the engine creates or writes (system indices, saved results, F31's stage indices) | Step 1, `fgac-role.json`, step 6 |
| Mappings onto existing indices (F20, F21) | Step 2 |
| The REST API: authentication (F1), multi-tenancy (F14), cursors and their state | Step 4's authentication note, step 6's "More tasks" |
| Saved results and their lifecycle (F22) | The status table, step 6 |
| Limits, metrics, scaling (F15, F26, F31) | Step 6; F31.2's AWS runners (EMR Serverless, Step Functions with Lambda) get their own section |
| A release, or a supported OpenSearch version | Step 0, step 3's `BASE`, the status table |

The status table at the top is the summary: move a line from "not yet" to "works" when the feature ships.

## Related

- [Releases and compatibility](https://yang-db.github.io/yang-db/releases.html)
- [IndexProvider: mapping an ontology onto indices](../info/components/IndexProvider.md)
- [Long-running queries and saved results](../tutorial/sample/dragons/long-running-queries.md)
- [The Flights example](../examples/flights/index.html): the schema, queries and saved results, live against an engine
  you point it at (CORS is open, so it can use yours from inside the VPC)
- [Roadmap](../revival/ROADMAP.md): F1 (credentials and API authentication), F20, F21, F22.3, F26, F31
