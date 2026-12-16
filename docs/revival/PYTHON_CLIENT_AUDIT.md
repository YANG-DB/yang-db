# F12: how well the OpenAPI spec matches the engine (Python client audit)

Audit done 2026-12-15 on `main` at `e8d4a715f` (engine `0.18.0-SNAPSHOT`), to decide what the Python client (F12,
0.18.0, [ROADMAP](ROADMAP.md)) can be generated from. Every number below was measured by a script or read in the code;
nothing was run against a live engine (statuses are read from the controllers and registrars, "not measured live").

## The specs

| File | Version | What it is | Served at |
|---|---|---|---|
| `distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json` | OpenAPI 3.1.0, `info.version` 0.10.0 | The API reference: 94 operations on 90 paths, 29 schemas | `/public/assets/swagger/openapi.json` (static file); `/swagger/openapi.json` and `/swagger/swagger.json` redirect to it; Swagger UI at `/swagger` (`FuseApp`, `SwaggerUiPage`) |
| `examples/dragons/ext/src/main/resources/dragons/playground/openapi.json` | OpenAPI 3.0.3 | The Dragons playground: 5 operations, the tutorial's example queries | `/dragons/swagger/openapi.json` (`DragonsPlaygroundRegistrar`) |
| `docs/spec/mapping/openapi.yaml` | OpenAPI | The mapping assistant (F32), 4 routes | not served |

The two JSON files are **not copies**: different OpenAPI versions, the playground is a 5-operation subset with examples.
The client is generated from the first one.

**What checks the spec today:** `V1QuerySchemaTest.openApiExamplesMatchSchema` validates two examples against the V1
JSON Schema; `DragonsPlaygroundRegistrarTest` and the e2e (`doc_queries.py`) read the playground's examples;
`RouteRolesTest` only checks the spec URLs are open. **No test validates the spec as OpenAPI, and none compares its
paths with the engine's routes.**

## Routes against spec paths

103 routes registered (fuse-service registrars, GraphQL and mapping extensions, Dragons extension; the Swagger, asset
and query-builder redirect routes are left out). All 94 spec operations exist in the engine. **9 routes are missing
from the spec:**

| Route | Severity |
|---|---|
| `POST /fuse/catalog/indexProvider`, `GET /fuse/catalog/indexProvider/{id}` | missing, small |
| `POST /fuse/mapping/suggest`, `/validate`, `/register`, `GET /fuse/mapping/plugins` (in `docs/spec/mapping/openapi.yaml` instead) | missing, small (merge the two specs) |
| `GET /fuse/metrics` (Prometheus text) | cosmetic (not a client call) |
| `POST /fuse/dragons/tutorial/load` (playground spec only; an example extension) | cosmetic |
| `GET /` (HTML home page) | cosmetic |

`POST /query/{id}` in the spec is the engine's `POST /fuse/query/:lang`: the path parameter is named `id` but is the
language (wrong, small: the generated method is `post_query_id`).

## Gaps, by severity

| # | Gap | Severity | Size |
|---|---|---|---|
| 1 | `components/schemas/Query` is `{"$ref": "/fuse/query/v1/schema"}`, a URL on the running engine. `openapi-spec-validator` fails on it; `openapi-python-client` drops 12 of 94 operations (every V1 body route: `POST /query`, `/query/v1`, `/v1/run`, `/v1/plan`, `/v1/traversal`, `/v1/validate`, `/v1/print`, `/query/call`, `/query/{id}`, and the 3 text routes of #4) and the `QueryRequest` model; `datamodel-code-generator` writes nothing | blocks generation | small: inline `docs/spec/v1/query.schema.json` (39 `$defs`) into `components/schemas` |
| 2 | Response bodies are placeholders: `QueryInfo`, `PlanInfo`, `TraversalInfo` are `{id: integer, name: string}`; the engine answers a `ContentResponse` envelope (`requestId`, `elapsed`, `renderElapsed`, `totalElapsed`, `external`, `data`, `error`, `profile`) around a `QueryResourceInfo` (`resourceId` and `resourceUrl` strings, `cursorStoreUrl`, `explainPlanUrl`, `asgUrl`, `cursorResourceInfos`, `error`). `Ontology` is `{id, name, query}`; the real one has `ont`, `entityTypes`, `relationshipTypes`... (its own example shows it). No schema mentions the envelope; the e2e reads `["data"]` 33 times | wrong | medium |
| 3 | 33 of 94 operations have no 2xx body schema; in the generated client 46 of 91 endpoints return `Response[Any]` | missing | medium |
| 4 | Success statuses: 18 operations are documented 200 but answer **201** (`POST /query`, `/query/call`, `/query/cypher`, `/query/sparql`, `/query/graphQL`, `/query/v1`, `/query/{lang}`, the 9 `/run` operations, cursor create, page create); the 3 deletes (query, cursor, page) are documented 204 but answer **202**. A generated client parses only the documented status, so a successful run comes back as `None` (or raises with `raise_on_unexpected_status`). `/v1/validate`, `/v1/plan`, `/v1/traversal`, `/v1/print` answer 200 (the registrar drops the controller's 201) | wrong | small |
| 5 | Error statuses: no operation documents 422, 409 or 500 (Q53 refusals are 422 on every route; Q55: `POST /query/v1/run` 400/422/500, `nextPageData` 404/409/422/400/500; page create 409/422 per [KNOWN_ISSUES](KNOWN_ISSUES.md) Q53, Q55). 401/403 are documented on the 4 `/auth` operations only, though every route answers 401 when `fuse.auth.enabled`. No shared error schema (`errorCode`, `errorDescription`) | missing | small |
| 6 | `CreateCursorRequest` is one flat schema with no `discriminator`; fields the Java classes read are missing: `consistent` (base), `async` (projection), `amount` (findPaths), `format` (graph: JSON/XML), `cursorRequest` (inner), `csvElements`, `withHeaders` (csv), `countTags` (graphHierarchy). Present and matching: the 13 `cursorType` values, `budget` (`TraversalBudget`: 5 fields), `rank` (`SubgraphRank`: 3 fields), `knn` (`field`, `vector`, `k`), `text`, `aggregate`, `maxIds`, `include`, `profile`, `createPageRequest` (`pageSize`, `fetch`). The generated model keeps unknown fields in `additional_properties`, so they round-trip untyped | missing | small |
| 7 | The `cursorType` query parameter has 4 different enums across 10 operations (4, 5, 6 or 12 values); none lists `neighbourhood`. Whether each route accepts all 13: not measured | wrong | small |
| 8 | `POST /query/{cypher,graphQL,sparql}/run` take a `text/plain` body; `openapi-python-client` 0.30.0 skips them ("Unsupported content type"). The `GET` forms generate | blocks generation (3 ops) | small: add an `application/x-www-form-urlencoded` or JSON form, or hand-write |
| 9 | Only 4 of 94 operations have an `operationId` (the auth ones); the generator names the rest from the path: `get_query_id_cursor_cursor_id_page_page_id_format_format_data`, `get_query_query_id_cursor_cursor_id_next_page_data`. Usable, not readable | cosmetic (blocks a pleasant API) | small |
| 10 | `Metadata` and `Properties` put `anyOf` under `properties`, so both generators make a field literally named `anyOf` | wrong | small |
| 11 | Query parameters: `findPath` documents `sourceId`, `targetEntity`, `targetId` optional, the handler reads them as required (`.value()`); `nextPageData` documents `deletePage` required, the handler defaults it to `true`; path parameter named `id` in the spec, `queryId` in the engine (names only, no effect on calls) | wrong | small |
| 12 | `info.version` says 0.10.0 (engine 0.18.0-SNAPSHOT); 14 summaries end in a space; tags mix cases (`Auth`, `GraphApi`, `query`) | cosmetic | small |

Auth matches: the spec's `basicAuth` (HTTP basic) and `apiKey` (header `Authorization: ApiKey ydb_<id>_<secret>`)
are the two schemes `Authenticator` accepts; there is no bearer scheme. The generated `AuthenticatedClient` sends
`Bearer` by default, so the client sets `prefix="ApiKey"` (a hand-written default).

## Validation and generation (measured)

Tools in a throwaway venv (not committed): `openapi-spec-validator` 0.9.0, `openapi-python-client` 0.30.0,
`datamodel-code-generator` 0.112.0.

| Input | Validator | openapi-python-client | datamodel-code-generator |
|---|---|---|---|
| Spec as it is | **fails** (`/fuse/query/v1/schema` unresolved) | 82 endpoints, 69 models; 12 operations dropped | no output (`$ref file not found`) |
| `Query` stubbed as `{type: object}` | OK | 91 endpoints, 78 models; 3 dropped (#8); 189 modules import | 49 classes |
| V1 JSON Schema inlined as `components/schemas` | OK | 91 endpoints; 26 `V1_*` models; one fails (`V1_Constraint`, duplicate model name); the spec's V1 example round-trips equal through `YangDBV1Query`; elements come back as a generic `V1Element` (no discriminator) | not run |

Script checks on the spec as it is: 94 `$ref`s, 0 broken, 1 external (#1); no duplicate paths; no duplicate
`operationId`s (4 exist); every schema has a type; every path parameter is declared.

## What to fix in the spec first

1. Inline the V1 JSON Schema (#1), and add a `discriminator` on the V1 element type so elements are typed.
2. Fix success statuses (#4) and add the error statuses with one error schema (#5).
3. Describe the `ContentResponse` envelope and the real `QueryResourceInfo`, `CursorResourceInfo`,
   `PageResourceInfo` and `Ontology` (#2), at least on the query, cursor, page and catalog routes.
4. Add `operationId`s, at least on the query, cursor, page, projection and catalog routes (#9).
5. Complete `CreateCursorRequest` (#6) and use one `cursorType` enum (#7).
6. Add a test that fails when a registered route is missing from the spec or the spec stops validating, so it does
   not drift again.

## Recommendation: hybrid

Generate the models and the request plumbing; hand-write the client a user calls.

- **Generation works once #1 is fixed**: 91 of 94 operations, a package that imports, the V1 query typed and
  round-tripping. Hand-writing 39 V1 types and 29 request/response models would duplicate what the spec already says.
- **The generated surface alone is not a usable client**: 46 of 91 endpoints return untyped data, success comes back as
  `None` on the 18 routes answering 201 until #4 is fixed, method names are path-derived, and the useful calls (run a
  Cypher query, read every page, walk a cursor, read a projection) each take more than one route.
- **Hand-written layer** (small): `YangDB(url, api_key=...)` with `cypher()`, `v1()`, `pages()` (an iterator over
  `nextPageData`), `projection()`, errors raised from the envelope's `error` with the HTTP status (`Refused`,
  `BudgetExceeded` for 422, `NotFound`, `Conflict`), and the `ApiKey` prefix.
- **Thin hand-written only** would be cheaper for the first release but leaves the V1 model and cursor requests as
  dicts, which is where users make mistakes.

Order: spec fixes 1 to 3 and 6 (small to medium), then generate, then the hand-written layer, then switch one e2e
script to it as its first test (the plan in the [ROADMAP](ROADMAP.md) F12 line).

## Not checked

- Statuses and bodies on a live engine (no engine was running; all from the code).
- Whether each `/run` route accepts every `cursorType`.
- The MCP server (`fuse-mcp`) is a client of these routes, not a route set; not audited here.
- Response schemas operation by operation beyond the ones named above.
