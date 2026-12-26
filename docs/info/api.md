## YANG-DB REST API

### API reference
Once the engine has started, open the API reference (OpenAPI 3.1, the spec file is
`distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json`):

    http://localhost:8888/swagger
    http://localhost:8888/redocly/redocly

V1 query bodies are specified by a JSON Schema, served at `GET /fuse/query/v1/schema`; see
[docs/spec/v1](../spec/v1/README.md).

### Clients

- **Python:** [the Python client](python-client.md) (`pip install` from the repository, not on PyPI yet) wraps these
  routes in a synchronous and an asynchronous client: Cypher and V1 runs, cursors and pages, budgets, saved results,
  the catalog, and one exception per error status.
- **Agents:** the [MCP server](mcp.md) (read-only).
- Anything else: the routes below, or a generated client from the OpenAPI spec.


YangDb has multiple API endpoints that serve different purposes:

### Management
Allows to query the version & configuration info (`[GET] /fuse/internal/version`, `[GET] /fuse/internal/config`)
and the service health (`[GET] /fuse/health`).

Allows to initiate a DB sequencer used to generate unique ids to the newly generated graph elements
(`[GET] /fuse/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId`; run it once - a second call fails with
"already exists").

### Catalog
Allows insert & query information regarding the catalog & schema - ontology & indices.

The creation of logical ontologies inside the schema model is done here.

 * Add an ontology (V1 ontology JSON) to the catalog / list or get catalog ontologies:

    [POST] http://localhost:8888/fuse/catalog/ontology
    [GET]  http://localhost:8888/fuse/catalog/ontology
    [GET]  http://localhost:8888/fuse/catalog/ontology/{id}

   The POST answers 200, or 400 when the ontology's name (`ont`) is empty, starts with `.` or contains `/` or `\` (since
   0.21): the name is also the name of its file.

 * List or get the physical schemas (index provider):

    [GET]  http://localhost:8888/fuse/catalog/schema
    [GET]  http://localhost:8888/fuse/catalog/schema/{id}

 * Transform a schema written in another language into a V1 ontology (the body is the schema text):

    [POST] http://localhost:8888/fuse/graphql/ontology/{id}   (GraphQL IDL; from the extensions/graphql plugin)
    [POST] http://localhost:8888/fuse/sparql/ontology/{id}    (OWL)
    [POST] http://localhost:8888/fuse/sql/ontology/{id}       (SQL DDL)


### Query

This is the main query API used to question the Data held by the engine. 

The API supports creating queries in the following languages:

* V1 query language (default language) - `[POST] /fuse/query/v1`, `/fuse/query/v1/run`; also
  `[GET] /fuse/query/v1/schema` (the [JSON Schema](../spec/v1/README.md)) and `[POST] /fuse/query/v1/print`
  (the query as one line of text)
* Cypher query language - `[POST] /fuse/query/cypher`, `[GET] /fuse/query/cypher/run`
* GraphQL language (the extensions/graphql plugin) - `[POST] /fuse/query/graphQL`, `[GET] /fuse/query/graphQL/run`
* SparQL language - `[POST] /fuse/query/sparql`, `[GET] /fuse/query/sparql/run`

Add `profile=true` to any `/run` route or to `nextPageData` to get a per-step profile of the call (OpenSearch requests,
hits, time, the planner's estimate against the real count) in a `profile` field: see [Profiling a query](profile.md).

`[POST] /fuse/query/v1/run` answers 201 with the first page. An error is not 201 (since 0.17.1, KNOWN_ISSUES Q55):
400 for a refused query, 422 for a refused traversal budget and 500 when the engine failed, with the error in `data`,
as on the other `/run` routes.

A search that fails is an error, not an answer without rows (since 0.21, KNOWN_ISSUES Q87; before, 201 with no rows). On
the query, `/run`, page and `nextPageData` routes:

| What happened | Status |
|---|---|
| The query matches nothing, or its index is empty | 201 (200 for `nextPageData`), no rows |
| The query names an index that does not exist | 400; the message names the index, its types and the ontology, and says when no index provider is registered for it |
| A traversal budget ran out (`onBreach: fail`) | 422 |
| OpenSearch refused or failed the search (403, 429, a timeout, a closed index) | 500 with OpenSearch's message |

A type stored only inside another type's documents (`nested`) has no index, so a query on it alone answers no rows. A
consistent cursor (`"consistent": true`) skips a missing index when the query has others, and
answers 500 `invalid id: [null]` when none exists.
`POST /fuse/query/call` and the GraphApi routes put any error in the body and still answer 2xx.

There is no SQL query endpoint. Every registered language also answers on `[POST] /fuse/query/{lang}` and
`[GET|POST] /fuse/query/{lang}/run`; an unknown `{lang}` returns 404 with the list of available languages.

Send `Accept: application/json` with every request: without it the query and load endpoints currently answer with a
Java object name (e.g. `QueryResourceInfo@48764515`) instead of JSON.

Each query (in any language) is verified and translated into intermediate language that is used to plan the actual traversal path.

Once a query was created, it needs to define a cursor resource - which is a view on the query results.

#####Cursor
The view (projection) can be of multiple types:

 - Paths (Assignments)
 - Graph 
 - Table (CSV)
 - Projection: saves every result row into the ontology's saved-results index (`projection_<ontology>`), to read back later (see Saved results below)

Each of the cursors is the responsible for the data fetching, the page resource is the data holder .

### Plan

The plan API enables the user to understand the execution path taken for the query
(`[GET] /fuse/query/{queryId}/plan`, `/plan/print`, `/plan/visualize`; `[GET] /fuse/query/{queryId}/asg` for the
rewritten query).

The `visualize` endpoints (`/fuse/catalog/ontology/{id}/visualize`, a query's, its ASG's and plan's, and a page of
results') return an SVG drawn by Graphviz's `dot` command. The Docker image includes it. Elsewhere, install Graphviz;
without it they answer 503 with a message saying so.

It is also possible to get the generated traversal used to traverse the data - tinkerpop graph traversal
(`[POST] /fuse/query/v1/traversal` with a V1 query).

### Cursor

The cursor API is the resource which is responsible to fetch the actual data in bulks (pages) and project the results in the requested view
(`[POST] /fuse/query/{queryId}/cursor`).

- Paths - view the data as a list of assignments.

- Graph - view the data as a subgraph.

- Table - view the data as a table (csv)

### Page

The page holds the results in the projected pattern, each page holds a constant number of elements
When fetching the last page it can return a lower number or results or zero elements signaling all the elements
matching the query fetched pattern .

A page can be read again by id (`[GET] /fuse/query/{queryId}/cursor/{cursorId}/page/{pageId}` and `.../data`) until
its query is deleted or expires. Since 0.19 the engine keeps a cursor's newest page and, besides it, at most
`fuse.cursor.keptPageBytes` of earlier pages' rows (default 16 MiB of JSON): an older page is then read from its saved
copy (pages up to `fuse.resources.pageMaxBytes`, when `fuse.resources.durable` is on), and a page with no saved copy
answers 404 with the reason. Read each page when it is returned, or raise the setting (-1 keeps every page). A query
whose cursors were all read to the end (each answered the empty page after its last rows) leaves the engine's memory
after `fuse.cursor.doneTtlMillis` idle (default 60000) when that is shorter than its `ttl`; a durable engine still
serves its saved pages after that, as after a restart.

### Data

This is the actual data structure.

`[GET] /fuse/query/{queryId}/cursor/{cursorId}/nextPageData` allows fetching the next page while allowing deletion of the former page is needed.
It answers 200 with the page's rows. An error is its HTTP status, with the error in `data.error` (since 0.17.1,
KNOWN_ISSUES Q55; before, every error answered 200): 404 for an unknown query, 409 for a cursor read back after a
restart (it has no iterator), 422 when the page runs out of its traversal budget (`onBreach: fail`, as the first page),
400 for another refusal and 500 when the engine failed.

### Saved results (projection)

A cursor of type `projection` runs the query to the end and saves each result row as a document in the ontology's
saved-results index, `projection_<ontology>` (lower-cased; created with the ontology's mapping on its first save, since
0.13), numbered in result order (`rowId`). `[GET] /fuse/query/{queryId}/projection?pageSize=&after=&page=` reads
them back, in the same row format as a cursor page:
- `after`: continue from the previous page's `next`;
- `page`: jump to a 1-based page.

Paging uses `search_after` on the row number, so it keeps no state on the server, costs the same at any depth, and
works after the query itself has expired.

`[GET] /fuse/query/{queryId}/projection/aggregate?tag=&field=&size=` summarises them without reading the rows:
- per tag, the rows it appears in and the distinct elements it matched;
- with `field`, the field's most frequent values, plus statistics for numeric fields.

A large projection can be watched while it runs (since 0.14). `[GET] /fuse/query/{queryId}/projection/progress`
answers `state` (`running`, `done` or `failed`), `rows` and `pages` (bulk batches) saved so far, `errors` (documents
the bulk writes refused), where the time went (`readNanos` waiting for searches, `engineNanos` in the engine,
`writeNanos` waiting for the bulk writes; see [what they cover](../benchmarks/PROJECTION_TIMING.md)), `startedAt`,
`finishedAt` and `error`: why it failed and, when `errors` is above 0, why documents were refused (up to 10 different
causes, also on a `done` projection: refused documents don't stop it; a bulk that failed as a whole counts as one error).
`truncated` (since 0.20) names the budget or cap that cut a `done` projection short, as on a page; without it every row was read. It answers 404 for a query this
engine has not projected: the record is kept in memory, so a restart forgets it. By default the request that creates
the projection cursor waits until every row is saved. With `"async": true` in the cursor request it answers at once
and the rows are saved on a background thread (2 threads, `fuse.projection.async.threads`); poll the progress call
until `state` is `done`. Async needs the cursor created with a body (`POST /fuse/query` with `createCursorRequest`, or
`POST /fuse/query/{queryId}/cursor`); `/query/<language>/run` stays blocking.

A projection reads its next page while up to 4 bulk writes are in flight (`fuse.projection.bulk.inFlight`; 1 waits for
each write before reading on). A bulk that OpenSearch refuses because it is busy (HTTP 429) is sent again, up to
`load.bulk.retries` (5) times with a doubling wait from `load.bulk.backoffMs` (200 ms). `rows` counts only rows
OpenSearch has confirmed. See [the measurements](../benchmarks/PROJECTION_TIMING.md).

Saved rows stay until you delete them (since 0.13):
- `[GET] /fuse/projection?size=&ontology=` lists the queries with saved results, newest first: `queryId`, `ontology`,
  `index`, `rows` and `created` (the query's creation time);
- `[DELETE] /fuse/query/{queryId}/projection` deletes one query's rows and answers how many (`deleted`);
- `[DELETE] /fuse/projection?olderThan=7d&ontology=` deletes the rows of every query created more than `olderThan`
  ago (`30m`, `12h`, `7d`, `2w`). Call it on a schedule to expire saved results. Without a valid `olderThan` it answers
  400 and deletes nothing.

Plain OpenSearch aggregations work on the index too. See
[Projection & Count Cursors](../tutorial/sample/dragons/projection-and-count.md).

### GraphApi
This is the standard graph api that is used to ask a set of typical graph queries and operations against the DB

 - find path between vertices
 - get a specific vertex including its properties
 - get a specific vertex including its properties & neighbors

(`[GET] /fuse/query/graph/api/findPath`, `/getVertex`, `/getNeighbors`)
 
   

### Dashboard

This API allows viewing statistical information regarding the amount of graph elements, types and creation times
(`[GET] /fuse/dashboard/entities/{ontology}`, `/fuse/dashboard/created/{ontology}`, `/fuse/dashboard/count`)

### Init

This API is used to generate the physical schema according to the index provider instruction used with the ontology
logical schema.

This API enables both the creation of the indices mapping templates as well as the actual indices
(`[GET] /fuse/load/ontology/{id}/mapping` creates the index templates, `[GET] /fuse/load/ontology/{id}/indices` the
indices; both read the ontology's index provider from the catalog).

### Load
This API is used for initialization of the indices according to the physical ontology;

- init will initialize the tables and tables templates - `[GET] /fuse/load/ontology/{id}/init`
- drop will drop the tables - `[GET] /fuse/load/ontology/{id}/drop`
- load will load a logical graph model or a CSV file into the DB according to the logical ontology -
  `[POST] /fuse/load/ontology/{id}/graph/load`, `[POST] /fuse/load/ontology/{id}/csv/load?type=vertex|edge&label=<type>`

The `directive` parameter of the load / upload calls is `INSERT` (rejects elements whose id already exists) or
`UPSERT` (overwrites them).

A CSV row that doesn't fit the ontology (a relationship between types it doesn't connect) is not loaded; it is listed with its number and the reason (`row 2 was not loaded: ...`) in the
`failures` of the `Transformation` part of the answer, and the other rows load.

### Upload

- upload will load a file/zipfile containing logical graph model into the DB according to the logical ontology -
  `[POST] /fuse/load/ontology/{id}/graph/upload`, `[POST] /fuse/load/ontology/{id}/csv/upload`
