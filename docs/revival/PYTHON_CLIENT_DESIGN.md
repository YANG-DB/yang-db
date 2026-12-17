# F12: Python client design

Design for the Python client (F12, 0.18.0, [ROADMAP](ROADMAP.md)), written 2026-12-15 on top of the
[spec audit](PYTHON_CLIENT_AUDIT.md). Decisions, each with its reason. Dollar and hour figures are **estimates** from
the calibration in [EFFICIENCY.md](agents/EFFICIENCY.md) (S = 1 unit, M = 3 units, $5-6 and ~0.32 h per unit on code
the project knows), not measurements. Nothing here was run against a live engine.

**Shape: hybrid**, as the audit recommends. Models and request plumbing are generated from the fixed OpenAPI spec;
the client a user calls is hand-written on top.

## 1. Package

| Decision | Choice | Reason |
|---|---|---|
| Distribution name | `yangdb` (fallback `yangdb-client`) | Short and matches the import. **PyPI availability was not checked (offline): check it before the first publish.** |
| Import name | `import yangdb` | One name for install and import. |
| Location | `clients/python/` (new top-level folder) | F12 is "client SDKs"; later languages sit beside it, and it stays out of the Maven reactor. |
| Layout | `src/yangdb/` with `client.py`, `aio.py`, `cursors.py`, `errors.py`, `_version.py`, and `_generated/` (generator output, not edited by hand); `tests/unit/`, `tests/e2e/`, `tests/recorded/` | `src` layout stops tests importing the working tree by accident; `_generated` marks code nobody edits. |
| Min Python | 3.11 | 3.9 and 3.10 are past end of life (Oct 2025, Oct 2026); confirm the generator's own minimum in P2. |
| License | Apache-2.0 | Matches the repository's `LICENSE`. |
| Build backend | `hatchling`, `pyproject.toml` only | No `setup.py`; one file. |
| Runtime dependencies | `httpx`, `attrs`, `python-dateutil` | What `openapi-python-client` generated code imports (confirm from its generated `pyproject.toml` in P2); no pydantic, no numpy. |
| Test dependencies | `pytest`, `pytest-asyncio`, `respx` (httpx mocking) | Recorded responses replay through `respx` without a network. |

## 2. Generation

| Decision | Choice | Reason |
|---|---|---|
| Generator | `openapi-python-client` (0.30.0, pinned) | The audit measured 91 of 94 operations, 26 typed `V1_*` models and a V1 example that round-trips equal; it also writes the httpx plumbing. `datamodel-code-generator` wrote nothing on the spec as it is and only models (49 classes) on the stubbed one: no plumbing, so the hybrid would hand-write every request. |
| Input | `distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json`, the served spec | One source: what Swagger UI shows is what the client is built from. |
| Generated code | **committed** under `clients/python/src/yangdb/_generated/` | Reviewable diffs when the spec changes; installs from git without the generator. |
| Regeneration | `clients/python/scripts/generate.sh`: runs the pinned generator with a config (`project_name_override`, `package_name_override=yangdb._generated`, `class_overrides` for `V1_Constraint`'s duplicate name) and moves the output into place | One command, same result on every machine. |
| Drift guard, client side | CI job "Python client": regenerate, then `git diff --exit-code clients/python/src/yangdb/_generated` | Fails when the spec changed and the generated code was not refreshed. |
| Drift guard, engine side | `.github/scripts/openapi_drift.py --check` plus `test_openapi_drift.py`, run in the CI step that runs the other script checks: lists every `app.get/post/put/delete("...")` in the registrars and fails when a route is not in the spec (allowlist: `GET /`, `GET /fuse/metrics`, the Swagger/asset redirects, `POST /fuse/dragons/tutorial/load`), and fails when `openapi-spec-validator` rejects the spec | The audit's item 6. A script, like `cypher_coverage.py --check`, avoids booting the app in a unit test. |

## 3. Hand-written API

Sync `yangdb.YangDB` and async `yangdb.AsyncYangDB` (same methods, `async def`, `async for`). Both wrap one
`httpx.Client` / `httpx.AsyncClient` and the generated `AuthenticatedClient`; both are context managers.

```python
class YangDB:
    def __init__(self, base_url: str, *, api_key: str | None = None, auth: tuple[str, str] | None = None,
                 timeout: float | httpx.Timeout = 30.0, retries: int = 2, verify: bool | str = True,
                 check_version: bool = True) -> None: ...
    # base_url is the engine root, e.g. "http://localhost:8888"; the client adds "/fuse".
    # api_key -> header "Authorization: ApiKey ydb_<id>_<secret>"; auth -> HTTP basic. Not both.

    def health(self) -> bool: ...                                   # GET /fuse/health
    def version(self) -> str: ...                                   # GET /fuse/version (spec work item 9)

    def cypher(self, query: str, *, ontology: str, parameters: dict | None = None,
               cursor: Cursor | None = None, page_size: int = 1000, profile: bool = False) -> Result: ...
                                                                    # POST /fuse/query/cypher with createCursorRequest
    def v1(self, query: V1Query | dict, *, cursor: Cursor | None = None,
           page_size: int = 1000, profile: bool = False) -> Result: ...   # POST /fuse/query (V1 body)
    def delete_query(self, query_id: str) -> None: ...              # DELETE /fuse/query/{id}

    def cursor(self, query_id: str, cursor: Cursor) -> CursorRef: ...    # POST /fuse/query/{id}/cursor
    def pages(self, query_id: str, cursor_id: str, *, page_size: int = 1000,
              delete_page: bool = True) -> Iterator[Page]: ...      # GET .../nextPageData until the end

    def projection(self, query_id: str, *, page_size: int = 1000) -> Iterator[dict]: ...
                                                                    # GET /fuse/query/{id}/projection, follows `after`
    def aggregate(self, query_id: str, *, tag: str, field: str, size: int = 10) -> dict: ...
                                                                    # GET /fuse/query/{id}/projection/aggregate
    def delete_projection(self, query_id: str) -> None: ...

    def ontologies(self) -> list[str]: ...                          # GET /fuse/catalog/ontology
    def ontology(self, name: str) -> Ontology: ...                  # GET /fuse/catalog/ontology/{id}
    def schema(self, name: str) -> dict: ...                        # GET /fuse/catalog/schema/{id}
    def knn_dimension(self, ontology: str, entity: str, field: str) -> int: ...  # reads knn_vector(dim, ...)

class Result:                         # one run: the query, its cursor and the first page
    query_id: str; cursor_id: str | None; first: Page | None
    def pages(self, page_size: int | None = None) -> Iterator[Page]: ...   # first page, then nextPageData
    def rows(self) -> Iterator[dict]: ...                                   # flattened over pages()

class Page:
    rows: list; truncated: bool; profile: dict | None; raw: dict   # raw keeps the ContentResponse envelope

# Cursor builders over the generated CreateCursorRequest
Cursor.paths(budget: Budget | None = None)
Cursor.subgraph(budget: Budget | None = None, rank: Rank | None = None)
Cursor.neighbourhood(knn: Knn | None = None, text: str | None = None, max_ids: int | None = None,
                     budget: Budget | None = None)
Cursor.projection(async_: bool = False, budget: Budget | None = None)
Budget(max_nodes=None, max_frontier=None, max_edges_per_node=None, timeout_ms=None, on_breach="fail")
Rank(decay=None, weight_property=None, top_k=None)
Knn(field: str, vector: Sequence[float], k: int)
```

`pages()` ends at the engine's end-of-cursor signal. **Which signal that is (an empty page or a flag) was not checked
for this design; P3 reads it from the cursor code and pins it with a recorded test.**

**No embedding.** The client never turns text into a vector and ships no model: the engine does not, and the caller
brings the vector ([query-vectors.md](../info/query-vectors.md)). `knn_dimension()` reads the field's
`knn_vector` dimension so the caller can check its vector; the client does not check on its own (example 4).

### Examples

```python
import yangdb

# 1. Connect: API key (or auth=("user", "pass")), check the engine answers
db = yangdb.YangDB("http://localhost:8888", api_key="ydb_<id>_<secret>")
assert db.health()

# 2. Cypher, every row over every page
res = db.cypher("MATCH (p:Person)-[:own]->(d:Dragon) RETURN p, d", ontology="Dragons", page_size=500)
for row in res.rows():
    print(row)

# 3. V1 query (the generated model, or a plain dict)
q = {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}
res = db.v1(q, cursor=yangdb.Cursor.paths())

# 4. knn in a pattern: the caller's vector as a parameter, with a budget
vec = my_embed(question)                     # same model and version as the stored vectors
assert len(vec) == db.knn_dimension("KnnPapers", "Paper", "embedding")
res = db.cypher("MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN *",
                ontology="KnnPapers", parameters={"v": vec},
                cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=10_000)))

# 5. Budgets: refused, or truncated
try:
    db.v1(q, cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3)))
except yangdb.BudgetExceeded as e:
    print(e.budget, e.limit, e.hop)          # "maxNodes", 3, "A"
page = db.v1(q, cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3, on_breach="truncate"))).first
print(page.truncated)                        # True

# 6. Ranked subgraph, walked page by page
ref = db.cursor(res.query_id, yangdb.Cursor.subgraph(rank=yangdb.Rank(decay=0.5, top_k=5)))
for page in db.pages(res.query_id, ref.cursor_id, page_size=100):
    handle(page.rows)

# 7. Neighbourhood with knn, async
async with yangdb.AsyncYangDB("http://localhost:8888", api_key=key) as adb:
    ref = await adb.cursor(qid, yangdb.Cursor.neighbourhood(knn=yangdb.Knn("embedding", vec, 3)))
    async for page in adb.pages(qid, ref.cursor_id):
        ...

# 8. Projection: save, read back, aggregate; catalog
res = db.v1(q, cursor=yangdb.Cursor.projection())
for row in db.projection(res.query_id):
    ...
print(db.aggregate(res.query_id, tag="B", field="color", size=5))
print(db.ontology("Dragons").entity_types)
```

## 4. Errors, retries, timeouts

Every non-2xx answer, and a 2xx whose envelope carries an error, raises. The text is taken from the first of: the
envelope's `error.errorDescription`, `data.errorDescription`, `data.error.errorDescription`, the first cursor/page
`error` (the four places [traversal-budgets.md](../tutorial/sample/dragons/traversal-budgets.md) lists).

| Exception (all subclass `yangdb.YangDBError`, which keeps `status`, `error_code`, `description`, `raw`) | When |
|---|---|
| `BadRequest` | 400 (Q55: an invalid V1 run, a bad page request) |
| `BudgetExceeded(Unprocessable)` with `budget`, `limit`, `hop` | 422 whose text matches `traversal budget exceeded: <budget>=<limit> at hop '<hop>'` (`BudgetBreach.message()`) |
| `NeighbourhoodTooLarge(Unprocessable)` with `limit`, `hop` | 422 with `neighbourhood too large: more than maxIds=<n> ... under '<hop>'` |
| `Unprocessable` | any other 422 |
| `Unauthorized` / `Forbidden` | 401 / 403 (any route when `fuse.auth.enabled`) |
| `NotFound` | 404 (Q55: unknown query or cursor on `nextPageData`) |
| `Conflict` | 409 (Q55: page create or `nextPageData` on a cursor in a state that refuses it) |
| `UnsupportedMediaType` | 415: the body could not be read (the web server's `message`/`status`/`reason` body; added in P4 from the recording) |
| `ServerError` | 5xx: the engine failed |
| `TransportError` | connect/read failures and timeouts from httpx, wrapped |

The engine sends the budget name, limit and hop as `budget`, `limit` and `hop` fields of the error (owner question 3,
done with spec work item 3; a neighbourhood too large has `limit` and `hop`); the client reads the fields and falls back
to parsing the text for an older engine.

- **Retries:** only idempotent reads (`GET` health, version, catalog, projection, aggregate), on connect errors, 502,
  503, 504; exponential backoff, `retries=2` by default. **Never** retried: any `POST` (run, cursor, page create) and
  `nextPageData` (it deletes the previous page by default, so a retry can skip one).
- **Timeouts:** `httpx.Timeout(30.0, connect=5.0)` by default, settable per client and per call (`timeout=`). A
  traversal's own limit is `Budget.timeout_ms`, separate from the HTTP timeout; the docs say to set the HTTP timeout
  above it.

## 5. Spec fix list (ordered)

Each item is a PR or part of one; it updates the spec, the regenerated client, and the drift test. S = 1 unit
(~$5-6, ~0.3 h), M = 3 units (~$15-18, ~1 h): **estimates**.

| # | Work item (audit gap) | Size | Estimate | Model |
|---|---|---|---|---|
| 1 | Inline `docs/spec/v1/query.schema.json` into `components/schemas`, add a `discriminator` on the V1 element `type`, rename the duplicate `V1_Constraint` (#1) | S | ~$6, 0.3 h | Sonnet |
| 2 | Success statuses: 201 on the 18 create/run routes, 202 on the 3 deletes (#4) | S | ~$6, 0.3 h | Opus (statuses read from controllers) |
| 3 | Error statuses (400/401/403/404/409/422/500) on every route that answers them, one `Error` schema (`errorCode`, `errorDescription`) (#5, Q53, Q55) | S | ~$6, 0.3 h | Opus |
| 4 | `ContentResponse` envelope and the real `QueryResourceInfo`, `CursorResourceInfo`, `PageResourceInfo`, `Ontology` on query, cursor, page and catalog routes (#2, #3 for those routes) | M | ~$17, 1 h | Opus (must match the Java serialization) |
| 5 | `parameters` on `CypherQueryRequest`: the engine reads it (`CreateJsonQueryRequest.getParameters`, F16), the spec omits it (found while writing this design) | S | ~$6, 0.3 h | Sonnet |
| 6 | `operationId`s on query, cursor, page, projection, catalog, health routes (#9) | S | ~$6, 0.3 h | Sonnet |
| 7 | Complete `CreateCursorRequest` (the 8 missing fields), a `cursorType` discriminator, one `cursorType` enum with `neighbourhood`; check which `/run` routes accept which type (#6, #7) | M | ~$17, 1 h | Opus |
| 8 | Drift guard: `openapi_drift.py --check` + test in CI (audit item 6) | S | ~$6, 0.3 h | Sonnet |
| 9 | Engine version route: `GET /fuse/version` (READ role) returning the build's project version. Today `GET /fuse/internal/version` is admin-only and returns a `year_month` date string (`StandardInternalsController.getVersion`, month counted from 0), not the version: flagged, not fixed here. Touches `RouteRoles`, so `docs/deploy/aws.md` too | S | ~$6, 0.3 h | Sonnet (Opus review) |
| 10 | Cosmetics: `info.version` filtered from the build, `Metadata`/`Properties` `anyOf` (#10), parameter names and required flags (#11, #12) | S | ~$6, 0.3 h | Sonnet |
| 11 | Missing routes (`indexProvider`, merge the mapping spec) (audit table) | S | ~$6, 0.3 h | Sonnet; after the first release |

Not fixed: the three `text/plain` `POST .../run` routes (#8). The client uses `POST /fuse/query/cypher` (JSON, carries
`parameters`) instead.

## 6. Tests

- **Unit, recorded responses** (`tests/unit/`, replayed with `respx`): each method's success path; each exception row
  in section 4 from a recorded body (the Q53/Q55 422, 404, 409, 500, 401, 403); `pages()` ending; retry on GET and no
  retry on POST; the `ApiKey` and basic headers; `knn` dimension check. Recordings come from the Docker engine in P4
  (`tests/recorded/record.py`), keys stripped, so they are real bodies, not hand-written ones.
- **Live e2e in CI** (`tests/e2e/`): a step in the existing "Docker e2e" job, after `doc_queries.py --load`, runs
  `pytest clients/python/tests/e2e` against the same engine. The first consumers are ports of three existing checks to
  the client: `budget_check` (refusal and truncate, every route), `ranked_subgraph_check` (rank, pages) and
  `projection_read_check` with `projection_aggregate_check` (projection, aggregate). The originals stay in
  `doc_queries.py`; both must agree.
- **Auth e2e:** `auth_e2e.py`'s API-key case calls `db.health()` and one `cypher()` through the client.
- **Coverage plan:** `pytest --cov=yangdb --cov-config` excluding `_generated/`; target 85% of the hand-written code,
  reported in the PR (the Java coverage delta is unaffected). Generated code is covered by the e2e only.

## 7. Docs, versioning, publishing

- **`docs/info/python-client.md`** outline: install; connect (API key, basic, TLS); Cypher and V1; parameters and
  `knn` (link to query-vectors.md, no embedding); cursors and pages (sync and async); budgets and `rank`; projection
  and aggregate; catalog; errors table; retries and timeouts; versions; regenerating from the spec (contributors).
  Site: one line under the API docs in `docs/index.html`, and the "Done" entry when it ships.
- **Versioning:** the client's `major.minor` follows the engine's: client 0.18.x talks to engine 0.18.x; the patch
  moves on its own. On the first call (unless `check_version=False`) the client reads `GET /fuse/version` (work item
  9) and warns (`yangdb.VersionMismatchWarning`) on a different `major.minor`; `strict_version=True` raises instead.
  Against an engine without the route (before 0.18.0) it warns once that the version is unknown.
- **Publishing (OWNER DECISION, not done):** PyPI through GitHub Actions trusted publishing on a release tag
  (`python-v0.18.0`), needs the owner's PyPI account, the project name reserved, and a trusted-publisher entry for
  this repository. Until then the client installs from git: `pip install "git+https://github.com/YANG-DB/yang-db#subdirectory=clients/python"`.

## 8. Risks and owner questions

**Risks**
- The spec drifts again between work item 8 and the release: the drift guard covers routes and validity, not body
  shapes. Mitigation: the e2e reads real bodies through the generated models.
- Generated models reject bodies the spec describes wrongly (item 4): until fixed, `Page.raw` keeps the dict.
- `openapi-python-client` output changes between versions: pinned, bumped on purpose only.
- Error text parsing breaks if `BudgetBreach.message()` is reworded: a unit test pins the pattern on both sides.

**Questions only the owner can answer**
1. Name: `yangdb` on PyPI (if free), and do you want it published at all in 0.18.0, or git-install only?
2. Trusted publishing: will you create the PyPI project and the trusted-publisher entry for this repository?
3. Should the engine put `budget`, `limit` and `hop` as fields in the error body (a small engine change, Opus), so
   clients stop parsing text? And unify the four places the error text lives?
4. Is a new `GET /fuse/version` route acceptable (READ role, so it needs a key when auth is on), or should the version
   go into `GET /fuse/health`, which is open but answers plain text today?
5. Async client in the first release, or sync only first (saves about one unit)?

## Build plan

| Phase | Work | Units | Model | Estimate |
|---|---|---|---|---|
| P1 | Spec items 1-3, 5, 6, 8, 9 (blocking) | 7 | Opus 2, 3; Sonnet the rest | ~$40, 2.2 h |
| P2 | Items 4, 7; package skeleton, generator config, generate, CI regenerate-and-diff | 7 | Opus 4, 7; Sonnet skeleton | ~$40, 2.2 h |
| P3 | Hand-written layer, sync and async, errors, retries | 3 | Sonnet (Opus reviews errors) | ~$17, 1 h |
| P4 | Recordings, unit tests, e2e step and the three ported checks, auth e2e | 3 | Sonnet | ~$17, 1 h |
| P5 | `docs/info/python-client.md`, site, ROADMAP, item 10 | 2 | Sonnet | ~$11, 0.6 h |
| P6 | Publish to PyPI | - | owner | owner decision |

```
Task:         F12 Python client, from spec fixes to a tested client and docs
Size:         22 units, above L (spec items 1-10: 14; package, client, tests, docs: 8); item 11 (1 unit) after the release
Plan:         P1-P2 Opus for statuses, errors, bodies, cursor request; Sonnet for everything else
Estimate:     ~$125, ~7 active hours; range $110-220 (the upper end at $10/unit: a Python package is new territory here)
Parallel:     P1 Sonnet items (1, 5, 6, 8, 9) and the Opus items (2, 3) run as two agents; P3 can start on the
              item-1 spec while item 4 is in progress; P5 alongside P4. About 30% sooner, ~10% more cost.
Cheaper:      sync only (-1 unit); skip items 10 and 11 (-2 units, already left to the end)
```

The ROADMAP's earlier "$15-30, Sonnet" figure for F12 priced the client alone; the spec fixes the audit found are most
of the work.
