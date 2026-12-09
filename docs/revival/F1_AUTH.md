# F1: API authentication, and credentials towards OpenSearch (design note)

Status: **agreed**, 2026-12-09: the user accepted all twelve recommendations in "Open questions" below as decided. S6 and S8
(F1a, F1b) may start. Target release **0.16.0** (production
readiness). Implemented by F1a (API authentication, week-plan task S6) and F1b (basic auth and SigV4 towards
OpenSearch, task S8). See the [ROADMAP](ROADMAP.md) F1 entry and the [week plan](agents/WEEK_PLAN.md) §4 AQ4.

Decided before this note (AQ4): **basic auth and API keys first, JWT later.**

## The problem

- **The engine's API has no authentication.** Anyone who reaches port 8888 can run queries, load and drop data
  (`/fuse/load/ontology/:id/drop`), register ontologies, read the whole configuration (`GET /fuse/internal/config`
  returns the full `Config`, see `StandardInternalsDriver.getConfig()`) and take a thread dump (Jooby's `Metrics`
  module, installed with `.threadDump()` in `FuseApp`). The [AWS guide](../deploy/aws.md) works around it with a
  load-balancer rule or an API gateway in front.
- **The engine sends no credentials to OpenSearch.** Every client is built by `ClientFactory.remote(...)`
  (`fuse-opensearch-client`), which configures hosts and timeouts only. A domain that uses IAM needs the SigV4 signing
  sidecar of the AWS blueprint; a cluster that uses the security plugin's internal users (basic auth) can't be used at
  all.

## What the code looks like today (read for this note)

| Piece | Where | Relevant fact |
|---|---|---|
| The app | `fuse-service/.../services/FuseApp.java` | Jooby **1.6.9** (`jooby-netty`). The constructor installs, in order: `Scanner`, the request logger, the `Metrics` module (`/sys/...`), the cache, Swagger and asset redirects, `Quartz`, `CorsHandler`, the assets, then the registrars: `LoggingJacksonRenderer`, `BeforeAfter`, `Cors`, `Home`, `Health`, `Metrics`, the extension modules, the scanned `AppControllerRegistrarBase` subclasses, the extensions' registrars, `QueryLanguageRoutes` |
| Open routes today | `HealthAppRegistrar`, `MetricsAppRegistrar`, `HomeAppRegistrar` | `GET /fuse/health` (the Docker `HEALTHCHECK` and the ECS load balancer's `HealthCheckPath` both use it), `GET /fuse/metrics` (F15), `GET /` |
| CORS | `CorsAppRegistrar` | `Access-Control-Allow-Origin: *`; `Allow-Headers` lists `x-requested-with, origin, content-type, accept` only, **not `authorization`**; `OPTIONS` ends the request |
| Request hooks | `BeforeAfterAppRegistrar` | `app.before(...)` binds the external-metadata headers and clears the MDC: the natural neighbour of an auth filter |
| Routes | 18 registrars in `services/appRegistrars`, plus the extensions (`graphql`, `mapping`, Dragons playground) | Prefixes: `/fuse/query*`, `/fuse/catalog/*`, `/fuse/load/*`, `/fuse/internal/*`, `/fuse/idgen*`, `/fuse/dashboard/*`, `/fuse/projection`, `/fuse/sql|sparql|graphql/*`, `/fuse/mapping/*`, `/fuse/dragons/tutorial/load` |
| OpenSearch clients | `ClientFactory.remote(List<HttpHost>, Settings)` | The one place every REST client is built (`RestClient.builder` → `RestHighLevelClient` → `RestBridgeClient`). Callers: `executor/opensearch/ClientProvider`, `SnifferFuseClient`, `epb/.../ElasticClientProvider` and `stat/es/client/ClientProvider` (the statistics cluster, with its own host keys), `ElasticEmbeddedNode` |
| HTTP client | root `pom.xml` | OpenSearch 3.x REST client on **HttpClient 5** (async) |
| Config | `FuseUtils.loadConfig` | `ConfigFactory.parseFile(file)`, then Jooby's `conf(config)` |
| System index | `SystemResourceKind` | `fuse_system` documents carry `kind` (`query`, `cursor`; `node` in `fuse_node_info`); mapping version 2 in `_meta` |
| Start script | `distribution/resources/scripts/standard/start-fuse-service.sh` | **echoes the whole `java` command line**, `-D` properties included |

## Part 1 (F1a): authentication on the API

### One filter, deny by default

A single Jooby filter, `use("*", "*", authFilter)`, declared **first** in the `FuseApp` constructor, before the
`Metrics` module and the assets. Jooby 1.x runs routes in declaration order, so the filter guards every route declared
after it, including extension routes added later. Deny by default: a new route is protected without anyone
remembering to protect it. Whether every route registered by a module (`Metrics`, `Scanner`) really runs after a
filter declared first is **not verified**; S6's first test is that `/sys/thread-dump` answers 401.

The filter:
1. lets `OPTIONS` through (CORS preflight carries no credentials);
2. lets the **open paths** through (below);
3. reads `Authorization`: `Basic <base64(user:password)>` or `ApiKey <key>`; anything else, or nothing, is **401**
   with `WWW-Authenticate: Basic realm="yang-db"` and the engine's usual JSON error body;
4. checks the principal's role against the route (below); a mismatch is **403**;
5. puts the principal on the request (`req.set(Principal.class, ...)`) and in the MDC (`user`), so logs and later
   features (owner of a query, F14) can use it.

`CorsAppRegistrar` adds `authorization` to `Access-Control-Allow-Headers`, or browser pages on another origin can't
send a key.

### Open paths

| Path | Default with auth on | Why |
|---|---|---|
| `OPTIONS *` | open | CORS preflight |
| `GET /fuse/health` | open | the Docker `HEALTHCHECK` and the load balancer's health check send no credentials |
| `GET /fuse/metrics` | **protected** (`read`), can be opened | Prometheus and the ADOT collector can send basic auth or a header; whether the CloudWatch agent's Prometheus scrape can is not verified, hence the switch |
| `GET /`, `/swagger*`, `/redocly*`, `/public/**`, `/assets/**`, `/queryBuilder/*` | open | static pages and the API description, no data; Swagger UI's "try it out" then needs a key |
| `/sys/*` (Jooby metrics, thread dump, ping) | `admin` | a thread dump shows internals |

### Roles

Two roles, attached to each user and each key:

| Role | May |
|---|---|
| `read` | everything that reads or queries: `POST /fuse/query*`, cursors, pages, projections (read and aggregate), `GET /fuse/catalog/*`, `/fuse/dashboard/*`, the language routes (`/fuse/query/:lang/run`, Cypher, SPARQL, SQL, GraphQL, V1), `/fuse/metrics` |
| `admin` | everything: also `/fuse/load/*`, `/fuse/dragons/tutorial/load`, catalog and mapping registration (`POST/PUT/DELETE /fuse/catalog/*`, `/fuse/mapping/*`), `/fuse/internal/*`, `/fuse/idgen*`, `DELETE` of projections, `/sys/*`, key management |

The route → role table lives in one class with a test that walks every registered route (Jooby's route list) and fails
if a route has no entry; new routes then need a deliberate choice. Creating a query is `read` even though it writes a
document to `fuse_system`: that write is the engine's bookkeeping, not the caller's data.

### Basic auth users

Configured, not stored: a short list in the engine's config, for operators and for bootstrapping the first API key.

```hocon
fuse.auth.enabled = false                 # default: today's behaviour, no credentials asked
fuse.auth.users = [
  { name = "admin", role = "admin", passwordHash = ${?YANGDB_ADMIN_PASSWORD_HASH} }
]
fuse.auth.openPaths = [ "/fuse/health" ]  # the defaults above; add "/fuse/metrics" to open it
fuse.auth.keys.cacheSeconds = 60          # proposal, see the open questions
```

- **Hashing: PBKDF2-HMAC-SHA256** from the JDK (no new dependency), stored as `pbkdf2-sha256$<iterations>$<salt>$<hash>`.
  The iteration count follows OWASP's current advice at implementation time and is recorded in the hash, so it can rise
  later. Python's `hashlib.pbkdf2_hmac` produces the same format, so a small `tools/hash_password.py` makes hashes
  without starting the engine.
- A slow hash on every request costs CPU on every call. Successful checks are cached in memory (Caffeine is already a
  dependency) keyed by a SHA-256 of the header value, for the same `cacheSeconds`.
- Comparisons use `MessageDigest.isEqual` (constant time).
- `fuse.auth.enabled = true` with no user and no key store is a start-up error, not an open engine.

### API keys

For programs: scripts, the Dashboards plugin (F13), other services.

- **Format:** `ydb_<id>_<secret>`. `id` is a short random identifier (the document id); `secret` is 32 bytes from
  `SecureRandom`, base64url. The `ydb_` prefix lets secret scanners (GitHub's custom patterns, for example) find
  leaked keys. Sent as `Authorization: ApiKey ydb_...`.
- **Where they live: `fuse_system`, `kind: api_key`**, beside F35.1's `query` and `cursor` documents (a new
  `SystemResourceKind.API_KEY`; mapping version 3). Document id `api_key:<id>`. Fields: `name`, `role`,
  `secretHash`, `created`, `createdBy`, `expires` (optional), `revoked` (time, optional), `lastUsed`.
- **Hashing: SHA-256 of the secret.** The secret is random, not chosen by a person, so a fast hash is enough: no
  dictionary to try, and the space is too large to search. The secret is shown once, in the creation answer, and never
  stored or logged.
- **Lookup:** a `GET` of `api_key:<id>`, cached per id for `cacheSeconds`. `lastUsed` is written at most once per
  cache period per key, so a busy key doesn't write on every request.
- **Endpoints (admin):**
  - `POST /fuse/auth/keys` `{ "name": "...", "role": "read", "expires": "2027-06-30" }` → `{ "id": "...", "key": "ydb_..." }`
  - `GET /fuse/auth/keys` → the list, without hashes
  - `DELETE /fuse/auth/keys/{id}` → revoked (the document stays, with `revoked`, for audit)
  - `GET /fuse/auth/whoami` (any principal) → name and role, for clients to check a key
- **Rotation:** create a new key, move the client, revoke the old one; or give the old key an `expires` for an
  overlap. No in-place regeneration, so a rotation never breaks a client by surprise.
- **Revocation** reaches every engine task within `cacheSeconds` (each task caches separately).
- **Independent of `fuse.resources.durable`:** keys always go to `fuse_system`, even when query and cursor documents
  are kept in memory.
- **The query listings must not show keys.** `SystemResourceKind.filter(kind)` also matches legacy documents with no
  `kind`; key documents always carry one, so a `query` listing never includes them. S6 adds a test that
  `GET /fuse/query` lists no `api_key` document.

### Owner of a query

The principal's name is written on the `query` and `cursor` documents (`owner`). F1a **records** it; it does not
restrict who may read another principal's queries (that is F14). Until then, every `read` key sees every query, as
today.

### Keeping secrets out of logs and answers (F1a and F1b)

- `GET /fuse/internal/config` becomes `admin` only and **redacts** every value whose key matches
  `password|secret|passwordHash|token|key` (case-insensitive) before answering.
- Secrets come from **environment variables** (HOCON `${?VAR}`), never `-D` properties: the start script echoes its
  `java` command line, and `-D` values also show in `ps`. Whether `${?VAR}` substitution is resolved by the current
  load path (`parseFile` then Jooby's `conf`) is **not verified**; S6 checks it first and, if not, resolves it
  explicitly in `FuseUtils.loadConfig`.
- The request logger (`RequestLogger().extended()`) writes the NCSA extended format (referer and user agent, not
  `Authorization`), per Jooby 1.x's documentation; S6 tests it rather than trusting it.
- Failed attempts are logged with the user name or key id and the client address, **never the secret**.

## Part 2 (F1b): credentials towards OpenSearch

All in `ClientFactory.remote(List<HttpHost>, Settings)`, so every client gets them: the graph cluster, the
statistics cluster, the sniffer.

```hocon
opensearch.auth.type = none          # none | basic | sigv4; default none (today)
opensearch.auth.username = "yangdb"
opensearch.auth.password = ${?OPENSEARCH_PASSWORD}
opensearch.auth.region = ${?AWS_REGION}
opensearch.auth.service = es         # es (OpenSearch Service) or aoss (Serverless)
opensearch.ssl.truststore.path = ""  # optional, for a cluster with a private CA
opensearch.ssl.truststore.password = ${?OPENSEARCH_TRUSTSTORE_PASSWORD}
```

The statistics cluster uses the same keys (see the open questions).

### Basic auth

A preemptive `Authorization: Basic` default header on the `RestClientBuilder` (`setDefaultHeaders`), rather than
HttpClient 5's challenge-response credentials provider, which would first send each new connection's request without
credentials. Needs `https://` hosts in `opensearch.hosts`; `ClientFactory.toHttpHost` already accepts a scheme. A host
with credentials in it (`https://user:pass@host`) is refused at start-up, because `ClientFactory` logs its host list.

### SigV4

- **Credentials never in config:** the AWS SDK v2 default chain (the ECS task role, environment, profile). The
  dependency is new; its size in the engine jar is to be measured and reported in the PR.
- **Signing on an async HttpClient 5 is the risk.** SigV4 signs a hash of the request body, and an HttpClient 5 async
  request interceptor sees the body's details, not its bytes. Options, in order of preference:
  1. sign inside the client's exec chain (`HttpAsyncClientBuilder.addExecInterceptorFirst`), buffering the body,
     which `RestHighLevelClient` builds in memory anyway (to be confirmed in code);
  2. sign in `RestBridgeClient`, where each request is still a `Request` with its entity, by building the low-level
     request ourselves;
  3. keep the sidecar.

  S8 starts with a time-boxed spike on option 1 and reports before building the rest.
- **Testing without AWS:** unit tests against a fixed clock and fixed credentials, comparing the signature with the
  SDK signer's own output; the real proof is the AWS blueprint smoke test (deferred under AQ4, it needs a domain at
  the user's cost). Until that test runs, the blueprint keeps the sidecar as its default and documents in-engine SigV4
  as an option.

### TLS to OpenSearch

Today's client uses the JVM's default trust store: fine for Amazon OpenSearch Service (public CA), not for a
self-managed cluster with its own CA (the security plugin's demo certificates, for instance). F1b adds the optional
trust store above. No "trust everything" switch.

### Logs

- The OpenSearch REST client's request tracer (logger `tracer`, TRACE level) writes requests as `curl` commands.
  Whether it includes headers is **not verified**. S8 makes sure the shipped `logback.xml` keeps it below TRACE, and adds a test that
  runs a request with the tracer at TRACE and checks the password and the signature are not in the captured output.
- `ClientFactory`'s start-up line logs the auth **type**, never its values.

## Multi-tenancy and ontology scoping

Out of scope: that is F14 (ontologies per tenant, index prefixes, the caller's identity passed to OpenSearch security
roles). F1 prepares it: the principal on every request, the owner on query and cursor documents, and key documents
that can take an `ontologies` field later. Passing the caller's identity on to OpenSearch (impersonation) is F14 too;
in F1 the engine reaches OpenSearch with **one** identity, its own.

## Threat model

| Threat | F1 protects? | How, or what does |
|---|---|---|
| Anyone on the network runs queries, loads or drops data | **yes** | the filter, roles |
| A reader key used to load, drop or read the config | **yes** | `admin` role |
| Credentials or config read through `/fuse/internal/config` | **yes** | admin only, redaction |
| A stolen copy of `fuse_system` gives working keys | **yes** | only hashes are stored |
| Passwords sniffed on the wire | **no** | TLS. The engine serves plain HTTP; terminate TLS at the load balancer (the blueprint's listener) or a proxy, and keep the engine's port private. Basic auth and API keys over plain HTTP are readable by anyone on the path |
| Replay of a captured request | **no** | bearer credentials can be replayed until revoked or expired; TLS is the defence. SigV4 to OpenSearch is signed with a time and expires (AWS's rule), which F1b inherits |
| Key leakage (in a repo, a log, a shell history) | **partly** | the `ydb_` prefix for scanners, revocation, expiry, `lastUsed` to spot unused keys; no automatic detection |
| Brute force of basic-auth passwords | **partly** | PBKDF2 slows offline attacks; online, each engine task keeps a per-user and per-address counter with a growing delay. Counters are per task, not shared |
| Brute force of API keys | **yes** in practice | 32 random bytes |
| Request floods, rate limits | **no** | the load balancer, AWS WAF or an API gateway in front |
| One caller reading another's queries and saved results | **no** | F14 (owner recorded from F1a) |
| JWT, single sign-on, OIDC | **no** | later (AQ4) |
| JMX | **no** | the start script turns on remote JMX **without authentication** when `jmxEnabled` is set (off by default). Outside F1; flagged, not changed |

## Impact on other parts

- **Docker quickstart and CI e2e:** `fuse.auth.enabled = false` and `opensearch.auth.type = none` by default, so the
  quickstart (`docker/docker-compose-os.yml`, OpenSearch with its security plugin disabled) and every existing e2e
  step keep working unchanged. S6 adds, inside the existing **Docker e2e** job, a second engine start with auth on and
  a short suite: 401 without credentials, 401 with a wrong key, 200 with a key, 403 for a `read` key on an admin
  route, health open, a revoked key refused, plus a few documented queries through a key. The Python e2e scripts read
  an optional `YANGDB_AUTH` environment variable for the header. S8 adds, if CI time allows, an OpenSearch node with
  the security plugin and basic auth; otherwise a unit test against a stub server.
- **[AWS guide](../deploy/aws.md):** the rows "Reach a domain that uses IAM" and "Protect the engine's API"; step 1's
  "FGAC with the internal user database only (basic auth)" becomes possible; secrets from AWS Secrets Manager into the
  task's environment (the task definition's `Secrets`), never in the image; `/fuse/metrics` no longer needs the
  load-balancer rule once auth is on; the health check stays open. Both PRs update it.
- **Dashboards plugin:** there is none yet: `dashboards/` holds a Kibana saved-objects file and a Grafana dashboard, and
  the graph-view plugin is F13 (later). When it comes, it calls the engine from the Dashboards **server** with an API
  key from its server config, never from the browser. F1 needs nothing for it now.
- **Example pages and the site** call the engine from the browser; with auth off nothing changes. With auth on they
  need a key field (later; noted, not in S6).
- **PROJECT.md and the API description** (`/swagger`): the `Basic` and `ApiKey` security schemes, so Swagger UI can
  send credentials.

## Steps and sizes

The totals are the week plan's; the split inside each is an estimate, not a measurement.

- **F1a (S6), 3 u, $24, Opus:**
  - the filter, open paths, roles table and its every-route test, CORS header; 401/403 tests;
  - basic users from config, PBKDF2, the cache, `tools/hash_password.py`;
  - API keys: `kind: api_key`, mapping version 3, the endpoints, revocation, the "not in query listings" test;
  - `owner` on query and cursor documents; `/fuse/internal/config` redacted and admin only;
  - the auth-on step in the Docker e2e job; the AWS guide and PROJECT.md.

  If it grows past 3 u, the cut is: keys' `lastUsed` and the failed-attempt delay move to a follow-up.
- **F1b (S8), 2 u, $16, Opus:**
  - `opensearch.auth.*` in `ClientFactory`; basic auth by default header; trust store; refuse credentials in host URLs;
  - the SigV4 spike, then the signer with the SDK default chain; signature tests against the SDK;
  - the tracer log test; the AWS guide (in-engine SigV4 as an option, the sidecar still the default).

  Risk: if the SigV4 spike fails on async HttpClient 5, F1b ships basic auth and TLS, and SigV4 stays with the sidecar
  until option 2 is built (its size to be estimated after the spike).

## Not verified for this note

- That a filter declared first guards the routes installed by Jooby modules (`Metrics`' `/sys/*`, `Scanner`).
- That `${?VAR}` substitution is resolved on the current config load path.
- That Jooby's extended request log omits `Authorization`, and that the OpenSearch REST tracer omits headers.
- That `RestHighLevelClient` request bodies are in-memory and replayable for signing; the size of the AWS SDK modules.
- Whether the CloudWatch agent's Prometheus scrape can send credentials.
- Anything against a real Amazon OpenSearch Service domain.

## Decisions (2026-12-09: all twelve recommendations agreed)

1. **`/fuse/metrics` with auth on:** protected or open? *Recommend:* protected by default (`read`), with
   `fuse.auth.openPaths` to open it.
2. **Swagger, the home page and static assets:** open? *Recommend:* open; they hold no data.
3. **Two roles (`read`, `admin`) enough for 0.16.0?** *Recommend:* yes; a `load` role (load without admin) only if
   someone asks.
4. **Basic-auth users in config, or in `fuse_system` like keys?** *Recommend:* config, few users (operators and
   bootstrap); everything programmatic uses keys.
5. **Owner-only access to queries and saved results:** now or in F14? *Recommend:* record the owner now, enforce in
   F14, and say so in the AWS guide.
6. **Revocation delay (`fuse.auth.keys.cacheSeconds`):** *Recommend:* 60 s, configurable; 0 means a lookup per
   request.
7. **CORS with auth on:** keep `Access-Control-Allow-Origin: *`? *Recommend:* a configured origin list
   (`fuse.cors.origins`), `*` kept as the default only while auth is off.
8. **SigV4: the AWS SDK signer or our own?** *Recommend:* the SDK's (maintained, tested), accepting the dependency;
   report the jar growth.
9. **The AWS blueprint's default before the smoke test:** *Recommend:* keep the sidecar until the smoke test passes
   with in-engine SigV4, then switch.
10. **The statistics cluster's credentials:** the same `opensearch.auth.*` keys? *Recommend:* yes; a separate set only
    if someone runs statistics on another cluster.
11. **Key header:** `Authorization: ApiKey` only, or also `X-API-Key`? *Recommend:* `Authorization` only; one way.
12. **JMX without authentication** in the start script (opt-in): a separate KNOWN_ISSUES entry? *Recommend:* yes,
    flagged, not part of F1.
