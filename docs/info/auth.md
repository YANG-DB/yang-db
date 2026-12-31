## API authentication: users, API keys, roles

The engine's REST API can ask every caller for credentials: basic auth for a few operators configured in the engine,
and API keys for programs. It is **off by default** (`fuse.auth.enabled = false`): the quickstart and any engine without
these keys answer everyone, as before. Available from 0.16.0 (ROADMAP F1a). Design:
[F1_AUTH.md](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/F1_AUTH.md). Deploying on AWS:
[the AWS guide, step 4](../deploy/aws.md#step-4-deploy).

Credentials travel in clear over HTTP. Terminate TLS in front of the engine (a load balancer or a proxy) and keep its
port private.

### Turning it on

```hocon
fuse.auth.enabled = true
fuse.auth.users = [
  { name = "admin", role = "admin", passwordHash = ${?YANGDB_ADMIN_PASSWORD_HASH} }
]
fuse.auth.openPaths = [ "/fuse/health" ]   # the default; add "/fuse/metrics" to let a scraper in without credentials
fuse.auth.keys.enabled = true              # the default: API keys in fuse_system
fuse.auth.keys.cacheSeconds = 60           # the default; 0 looks a key up on every request
fuse.cors.origins = [ "*" ]                # the default; with authentication on, "*" is ignored: list your origins
```

- **Password hashes** are PBKDF2-HMAC-SHA256, `pbkdf2-sha256$<iterations>$<salt>$<hash>`. Make one with
  `tools/hash_password.py` (it asks for the password; 600,000 iterations by default).
- **Secrets come from the environment** (`${?VAR}`), never from `-D` properties: the start script prints its command
  line, and `ps` shows it.
- **Start-up checks:** a user without a usable hash (an unset variable, say), an unknown role, or authentication on with
  no user and keys off stops the engine at start-up; it never starts open by mistake. A host in `opensearch.hosts` that
  carries credentials (`https://user:pass@host`) is refused too.

### Sending credentials

```
Authorization: Basic <base64(user:password)>
Authorization: ApiKey ydb_<id>_<secret>
```

Only the `Authorization` header is read (no `X-API-Key`, no query parameter). A request without valid credentials gets
**401** with `WWW-Authenticate: Basic realm="yang-db"` and the engine's JSON error body
(`{"errorCode": "Unauthorized", ...}`); a valid principal without the route's role gets **403**.

### Roles

| Role | May |
|---|---|
| `read` | queries and everything that reads: `/fuse/query*` (every language, cursors, pages, projections and their aggregations; not deleting), `GET /fuse/catalog/*` (except the status of a materialized entity, `.../materialized/{entity}`: `admin`), `/fuse/dashboard/*`, `GET /fuse/projection`, `/fuse/metrics`, `/fuse/auth/whoami` |
| `admin` | everything: also `/fuse/load/*`, `/fuse/dragons/tutorial/load`, `POST/PUT/DELETE /fuse/catalog/*`, `/fuse/mapping/*`, ontology registration (`/fuse/sql|sparql|graphql/ontology/*`), `/fuse/internal/*`, `/fuse/idgen*`, deleting projections, deleting a query, a cursor or a page (`DELETE /fuse/query/*`, from 0.18.0: a `read` key gets 403), `/sys/*` (thread dump, Jooby metrics, ping), `/fuse/auth/keys*` |

Open without credentials: `OPTIONS` (CORS preflight), `GET /fuse/health` (the Docker and load-balancer health checks),
and the static pages and API description: `/`, `/swagger*`, `/redocly*`, `/public/**`, `/assets/**`,
`/queryBuilder/*`, `/dragons/swagger*`. Swagger UI's "try it out" then needs credentials (the *Authorize* button).

A route the engine's role table doesn't name needs `admin` (deny by default), and a test fails until it is named.

### API keys

| Call | Role | Answer |
|---|---|---|
| `POST /fuse/auth/keys` `{"name": "etl", "role": "read", "expires": "2027-06-30"}` | admin | 201: `{"id", "name", "role", "created", "createdBy", "expires", "active", "key"}`; the `key` is shown **once** |
| `GET /fuse/auth/keys` | admin | every key, revoked and expired ones included, without hashes |
| `DELETE /fuse/auth/keys/{id}` | admin | 200 `{"id", "revoked": true}`; 404 for an unknown id |
| `GET /fuse/auth/whoami` | any | `{"name", "role", "type": "basic" or "api_key", "keyId"}`; `{"name": "anonymous", "authenticated": false}` with authentication off |

- **Format:** `ydb_<id>_<secret>`: `id` is 16 hex characters, `secret` 32 random bytes in base64url. The `ydb_` prefix
  lets secret scanners (GitHub's custom patterns, for example) find a leaked key.
- **Stored** in `fuse_system` as `kind: api_key` (document `api_key:<id>`): name, role, creator, created, expires,
  revoked, lastUsed, and the SHA-256 of the secret, never the secret. Query listings never show these documents.
- **`expires`** takes a date (the key works through that day, UTC) or an instant (`2027-06-30T12:00:00Z`).
- **Revocation** keeps the document, for audit, and reaches every engine task within `cacheSeconds`; the task that
  revoked forgets the key at once. `lastUsed` is written at most once per `cacheSeconds` per key.
- **Rotation:** create a new key, move the client, revoke the old one (or give it an `expires` for the overlap). There
  is no in-place regeneration, so a rotation never breaks a client by surprise.

### What else changes with authentication on

- **CORS:** `Access-Control-Allow-Headers` includes `authorization`. With authentication on, only the origins listed in
  `fuse.cors.origins` get `Access-Control-Allow-Origin` (the request's own origin, with `Vary: Origin`). Since 0.16 the
  engine no longer installs Jooby's own CORS handler, which echoed any origin with `Access-Control-Allow-Credentials:
  true`; one handler sets the CORS headers, on errors too, whether authentication is on or off.
- **`GET /fuse/internal/config`** is `admin` only, and always hides every value whose key matches
  `password|secret|passwordHash|token|key` (any case), whole sub-trees included.
- **The owner of a query:** query and cursor documents carry the caller's name in `owner`. Every `read` principal still
  sees every query (owner-only access is F14).
- **A query id belongs to its creator** (since 0.23.0, Q120): creating or calling a query with the id of a query another
  caller created answers **409**, for an `admin` too. Your own id can be used again and replaces your query. The id is
  free once that query expires or an `admin` deletes it (with several engine tasks, one that still holds the query in
  memory refuses the id until its copy expires). The caller is the user name or the key's name, so two keys of
  one name count as one caller.
- **Logs:** the access log line names the caller (user name or key name) and never the `Authorization` header; a
  failed attempt logs the user name or key id and the client address, never the secret.

### Not in this release

JWT and single sign-on (put Cognito or OIDC on the load balancer meanwhile), per-ontology permissions and owner-only
access (F14), a delay after repeated failed passwords (counters per task, a follow-up), credentials towards OpenSearch
(F1b: basic auth and SigV4; the SigV4 sidecar until then).
