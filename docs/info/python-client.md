# The Python client

`yangdb` is a Python client for the YANG-DB REST API. It has a synchronous client (`YangDB`) and an asynchronous one
(`AsyncYangDB`) with the same methods, typed exceptions for every error the engine answers, and helpers for cursors,
traversal budgets, ranking, saved results and the catalog. It needs Python 3.11 or newer.

It is **not on PyPI yet** (that is the owner's decision, still open). Install it from the repository:

```
pip install "git+https://github.com/YANG-DB/yang-db#subdirectory=clients/python"
```

The code blocks on this page are run by the client's test suite against recorded engine answers, so they match the
client as it is. The examples use the Dragons tutorial data (see the [Dragons tutorial](../tutorial/sample/dragons/README.md)).

## Connect

`base_url` is the engine's root; the client adds `/fuse`.

<!-- docs-test: -->
```python
from yangdb import YangDB

db = YangDB("http://localhost:8888")                          # authentication off (the default)
db = YangDB("https://yangdb.example.com", api_key="ydb_...")  # sends Authorization: ApiKey ydb_...
db = YangDB("https://yangdb.example.com", auth=("operator", "secret"))  # HTTP basic
```

Pass `api_key` or `auth`, not both (a `ValueError`). With [authentication](auth.md) on, an API key with the `read`
role is enough for every call the client makes (queries, cursors, pages, saved results, catalog, version). A route that
needs `admin` (loading data, writing the catalog) is not offered by the client. `GET /fuse/health` stays open.

`YangDB` is a context manager and has `close()`; `AsyncYangDB` uses `async with` and `await db.close()`.

TLS stays on the load balancer; the client only has to trust it. `verify=` is httpx's: `True` (default), `False`, or the
path of a CA bundle for a private certificate. `timeout=` is httpx's too: a number of seconds or an `httpx.Timeout`.
The default is 30 seconds with a 5 second connect timeout. Every network method takes `timeout=` for one call, which is
how to give a long query more time:

<!-- docs-test: health version -->
```python
import httpx

db = YangDB("https://yangdb.example.com", api_key="ydb_...", verify="/etc/ssl/yangdb-ca.pem",
            timeout=httpx.Timeout(60.0, connect=5.0))
print(db.health())    # True when GET /fuse/health answers 200; False when the engine or the network is down
print(db.version())   # the engine's project version, a string such as "0.18.0"
```

## Run a query

`cypher()` runs a Cypher query and answers its first page; `v1()` does the same for a V1 query (the JSON form, see the
[V1 spec](../spec/v1/README.md)). Both return a `Result`: `query_id`, `cursor_id`, `first` (the first `Page`, or `None`),
`raw` (the answer as the engine sent it), and `pages()` and `rows()` to read on.

<!-- docs-test: cypher_run cypher_next_page_1 cypher_next_page_2 -->
```python
res = db.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons", page_size=2)
print(res.query_id, res.cursor_id)
for row in res.rows():                       # every page, first to last
    print([e["eType"] for e in row["entities"]])
```

A V1 query is a dict (or any object with `to_dict()`); its `ont` names the ontology:

<!-- docs-test: v1_run -->
```python
owners = {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}
res = db.v1(owners)
print(len(res.first.rows))
```

The first page is fetched in the same call (the default cursor is `paths`, page size 1000). `profile=True` asks for the
profile of the pages `pages()` reads later (`Page.profile`); the first page has none, because the engine's POST run
routes do not profile. `db.delete_query(query_id)` deletes a stored query; from engine 0.18.0 it needs an `admin` key (a `read` key raises
`Forbidden`) and an unknown id raises `NotFound`.

## Cursors and pages

A `Page` has `rows`, `truncated`, `profile`, `data` (the page's data as sent) and `raw` (the whole envelope). `rows` is
what the cursor type produces: assignments for `paths`, nodes then edges for `subgraph`, hits for `neighbourhood`. A Cypher [`count`, `sum`, `avg`, `min` or `max`](../tutorial/sample/dragons/cypher-count.md) gives one dict per group, by column name
(from client 0.22; an older client shows no rows for it, and no error). For a
`subgraph` page `data["rows"]` is a count, not the rows.

`Result.pages()` yields the first page, then calls `nextPageData` until the cursor runs dry. The end is the first page
**without rows** (no assignments, no nodes and edges, no hits), and that empty page is not yielded. One exception: a page
that is `truncated` (see budgets below) is yielded even without rows, and is the last, so a cut is never lost. (A truncated `count` is flagged on every page and read to its end.) Pages are
read with `deletePage=true`, so they are not read twice, and `nextPageData` is never retried.

To make the cursor yourself, ask for one on a stored query and read its pages:

<!-- docs-test: cypher_run cursor_create cursor_page_1 cursor_page_2 -->
```python
from yangdb import Cursor

res = db.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons")
ref = db.cursor(res.query_id, Cursor.paths())          # a second cursor on the same query
for page in db.pages(res.query_id, ref.cursor_id, page_size=100):
    print(len(page.rows), page.truncated)
```

`Cursor` has one constructor per type: `paths()`, `subgraph()`, `neighbourhood()` and `projection()`, each taking a
`Budget` (and `rank`, `knn`, `text`, `aggregate`, `tag`, `max_ids` where they apply). Other cursor types of the engine
(`graph`, `count`, `csv` and others) are not built by the client yet; `Cursor({"cursorType": "count"})` sends the dict as
it is.

A page of a `graph` cursor is one row, the whole graph so far, so keep only the last page `pages()` yields: the whole graph,
or what was found when it is `truncated`. `rows()` yields every such graph. This needs an engine from 0.22: on an older one `pages()` never ends for a `graph` cursor, unless a page is
`truncated` (KNOWN_ISSUES Q104). Any client version works.

The async client is the same with `await` and `async for`:

<!-- docs-test: cypher_run cypher_next_page_1 cypher_next_page_2 health -->
```python
import asyncio

from yangdb import AsyncYangDB


async def main():
    async with AsyncYangDB("http://localhost:8888") as adb:
        res = await adb.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons", page_size=2)
        async for page in res.pages():
            print(len(page.rows))
        print(await adb.health())


asyncio.run(main())
```

## Parameters and `knn`

`parameters` goes with a Cypher query and fills its `$name` placeholders. The engine does not turn text into a vector:
the caller brings it from the same model that embedded the stored data (read
[Query vectors](query-vectors.md) before building this). Check the length against the ontology first:

<!-- docs-test: papers_ontology cypher_run -->
```python
vec = embed("graph databases")          # your embedding function: the same model and version as the stored vectors
dim = db.knn_dimension("Papers", "Paper", "embedding")     # read from knn_vector(dim, ...) in the ontology
assert len(vec) == dim

res = db.cypher("MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN *",
                ontology="Papers", parameters={"v": vec})
```

`knn_dimension` raises `ValueError` when the entity type or the property does not exist or is not a `knn_vector`.
`Knn(field, vector, k)` is for the `neighbourhood` cursor, which takes the vector (and optional `text`) itself:

<!-- docs-test: neighbourhood_run -->
```python
from yangdb import Cursor, Knn

cursor = Cursor.neighbourhood(knn=Knn("embedding", vec, 5), tag="p", max_ids=1000)
res = db.cypher("MATCH (a:Author)-[:authored]->(p:Paper) RETURN *", ontology="Papers", cursor=cursor)
```

`GET /query/cypher/run` takes no `parameters` (an open item in the roadmap); the client always uses
`POST /fuse/query/cypher`, which does.

## Budgets and rank

A `Budget` lowers the engine's traversal caps for one cursor; it can never raise them (see
[Traversal budgets](../tutorial/sample/dragons/traversal-budgets.md)). `on_breach="fail"` (the default) refuses the
call, `"truncate"` returns what was found:

<!-- docs-test: budget_truncated_run -->
```python
from yangdb import Budget, Cursor

cursor = Cursor.paths(budget=Budget(max_nodes=3, max_edges_per_node=100, timeout_ms=5000, on_breach="truncate"))
res = db.v1(owners, cursor=cursor, page_size=100)
if res.first.truncated:
    print(res.first.data["truncated"])      # {"budget": "maxNodes", "limit": 3, "hop": "A"}
```

With `"fail"`, a run or a later page over the budget raises `BudgetExceeded`:

<!-- docs-test: budget_refused_run -->
```python
from yangdb import BudgetExceeded

try:
    db.v1(owners, cursor=Cursor.paths(budget=Budget(max_nodes=3)), page_size=100)
except BudgetExceeded as exc:
    print(exc.budget, exc.limit, exc.hop)   # maxNodes 3 A
```

`Rank` asks a `subgraph` cursor for the spreading-activation order (`decay`, `weight_property`, `top_k`; see
[Ranked neighbourhoods](../tutorial/sample/dragons/ranked-neighbourhoods.md)):

<!-- docs-test: subgraph_ranked_run subgraph_next_page_1 subgraph_next_page_2 -->
```python
from yangdb import Rank

res = db.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons",
                cursor=Cursor.subgraph(rank=Rank(weight_property="temperature")), page_size=100)
for page in res.pages():
    nodes = [row for row in page.rows if "score" in row]
```

## Saved results: projection and aggregate

A `projection` cursor saves the rows in the engine so they can be read back, and grouped, later:

<!-- docs-test: projection_run projection_read_1 projection_read_2 projection_read_3 aggregate_field projection_delete -->
```python
res = db.cypher("MATCH (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) RETURN *", ontology="Dragons",
                cursor=Cursor.projection())
rows = list(db.projection(res.query_id, page_size=6))      # follows the engine's `next` marker
by_gender = db.aggregate(res.query_id, tag="p2", field="gender", size=5)
print(by_gender["total"], by_gender["groups"][0]["values"])
db.delete_projection(res.query_id)
```

`projection()` reads page after page until the engine sends no `next`. `aggregate()` needs a `tag` (a variable of the
pattern) and a `field`; the engine can also answer without them (a summary of every tag), which the client does not
offer yet. It returns the engine's `data` dict. `Cursor.projection(async_=True)` saves in the background.

## Catalog

<!-- docs-test: catalog_ontologies catalog_ontology catalog_schema -->
```python
print(db.ontologies())                  # the names of the ontologies that have one
ont = db.ontology("Dragons")            # an Ontology: name, raw, entity_types, relationship_types, ...
print(ont.entity_types, ont.relationship_types)
print(ont.property_type("name"))
schema = db.schema("Dragons")           # the index-provider mapping, as a dict
```

## Errors

Every non-2xx answer, and a 2xx whose envelope carries an error, raises a subclass of `yangdb.YangDBError`. The error has
`status` (the HTTP status, `None` for a transport failure), `error_code`, `description` (the engine's text) and `raw` (the
decoded body).

| Exception | When | Extra fields |
|---|---|---|
| `BadRequest` | 400: an invalid query, a bad page request, a Cypher the translator refuses | |
| `Unauthorized` | 401: no key, or a wrong one, with authentication on | |
| `Forbidden` | 403: the key's role is too low for the route | |
| `NotFound` | 404: an unknown query, cursor or ontology | |
| `Conflict` | 409: a cursor in a state that refuses the call (for example one that another engine task holds), or a query id that another caller's query has | `retry_after`: seconds until asking again may continue the cursor; `None` when it does not help |
| `UnsupportedMediaType` | 415: the engine could not read the body; the answer is the web server's own `message`, `status`, `reason` | |
| `BudgetExceeded` | 422: a traversal budget ran out with `on_breach="fail"` (a subclass of `Unprocessable`) | `budget`, `limit`, `hop` |
| `NeighbourhoodTooLarge` | 422: a neighbourhood has more than `maxIds` nodes (a subclass of `Unprocessable`) | `limit`, `hop` |
| `Unprocessable` | any other 422 | |
| `ServerError` | 5xx: the engine failed (an invalid Cypher, an unknown cursor and a restored cursor answer 400, 404 and 409, not 500, since 0.18.0) | |
| `TransportError` | connect or read failure, or a timeout; httpx's exception is `__cause__` | |
| `VersionMismatchError` | `strict_version=True` and the engine is another major.minor | |

`budget`, `limit` and `hop` come from the structured fields of the engine's error on **0.18.0 and later**; against an
older engine the client reads them from the error text, which gives the same values. `VersionMismatchWarning` (a
`UserWarning`, not an error) is described under Versions.

<!-- docs-test: catalog_ontology_missing -->
```python
from yangdb import NotFound, YangDBError

try:
    db.ontology("NoSuchOntology")
except NotFound as exc:
    print(exc.status, exc.description)
except YangDBError as exc:               # the base of all the others
    print("failed:", exc)
```

## Retries and timeouts

`retries=2` (the default) retries a **GET** that failed to connect, or answered 502, 503 or 504, waiting 0.2 s, then
0.4 s, and so on. Nothing else is retried: not a `POST` (it would run the query twice), not a `DELETE`, and not
`nextPageData` (it deletes the page it read, so a retry could skip one). A read timeout is not retried. `retries=0`
turns it off.

## Versions

The client's `major.minor` follows the engine's: client 0.18.x talks to engine 0.18.x, and the patch moves on its own.
Before the first query, cursor or catalog call, the client reads `GET /fuse/version` (needs the `read` role when
authentication is on; `health()` and `version()` do not trigger the check). A different `major.minor` gives a
`yangdb.VersionMismatchWarning`; `strict_version=True` raises `VersionMismatchError` instead. An engine without the route
(before 0.18.0) gives one warning that its version is unknown. `check_version=False` skips all of it.

<!-- docs-test: version=0.17.1 catalog_ontologies -->
```python
from yangdb import VersionMismatchError

strict = YangDB("http://localhost:8888", strict_version=True)
try:
    strict.ontologies()
except VersionMismatchError as exc:
    print(exc)
```

## What it does not do yet

- **Not on PyPI.** It installs from the git subdirectory.
- **`yangdb._generated` is not usable from a plain install.** The package contains code generated from the engine's
  OpenAPI spec, but that code imports `httpx2`, which only the `generate` extra installs (`pip install -e
  "clients/python[generate]"`), and the hand-written client does not use it. Use `YangDB` and `AsyncYangDB`; this is a
  known problem and is not fixed yet.
- Cursor types `graph`, `count`, `csv` and `forwardPaths` have no constructor (`Cursor({...})` works), `aggregate()`
  without a tag and field is missing, and the `text/plain` `POST .../run` routes have no method (`cypher()` uses
  `POST /fuse/query/cypher`).
- The profile is read on later pages only, and only when asked for.
- The engine's `GET /fuse/internal/version` (admin only, a date) is not the version; the client uses `GET /fuse/version`.

## Contributors: regenerating from the spec

`clients/python/src/yangdb/_generated/` is generated from the engine's OpenAPI spec and is never edited by hand. After
the spec changes:

```
pip install "openapi-python-client==0.30.0"
clients/python/scripts/generate.sh
```

then commit the result: the Python client job in CI regenerates it and fails when it differs from the commit. Tests are
`pip install -e "clients/python[dev]"` then `pytest clients/python`; the unit tests replay answers the engine really sent
(`clients/python/tests/recorded/`, written by `record.py` in the Docker end-to-end job), and
`clients/python/tests/e2e/` runs against a live engine when `YANGDB_URL` is set. The code blocks of this page are run by
`clients/python/tests/unit/test_docs.py`: a block that cannot run offline is marked `skip`, the others name the recorded
answers they run against in the comment before them.

## See also

[REST API](api.md) · [Traversal budgets](../tutorial/sample/dragons/traversal-budgets.md) ·
[Query vectors](query-vectors.md) · [MCP server](mcp.md) · [AWS guide](../deploy/aws.md)
