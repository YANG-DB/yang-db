# Long-running graph queries: save the results in the engine

Some graph questions are expensive: they cover many hops and touch large parts of the graph, and they take minutes,
not milliseconds. You usually want their answer more than once. You page through it, slice it, hand it to another
team, or compare it with yesterday's.

The usual setup runs the query in a batch job and copies the results into another store: a database, files, a cache.
That adds a system to run and secure, and it adds a copy that goes stale.

YANG-DB doesn't need one. A query run with the `projection` cursor **saves its results in OpenSearch itself**, in the
ontology's saved-results index (`projection_dragons` here), next to the data it was computed from. You can then read the results back page by page,
aggregate them, or query them with plain OpenSearch, for as long as you keep them, without running the query again.

This tutorial walks through the whole cycle on the Dragons data:

1. [Start the query and save the results](#1-start-the-query-and-save-the-results)
2. [Watch the progress](#2-watch-the-progress)
3. [Read the saved results back](#3-read-the-saved-results-back)
4. [Summarise them](#4-summarise-them)
5. [Use them from OpenSearch directly](#5-use-them-from-opensearch-directly)
6. [Clean up](#6-clean-up)

It needs YANG-DB **0.10.1** (OpenSearch 2.19) or **0.12.0** (OpenSearch 3.x) or later, with the tutorial data loaded
([README.md](README.md), steps 1–2). The examples use `localhost:8888` for YANG-DB and `localhost:9200` for
OpenSearch. Send `Accept: application/json` with every YANG-DB request.

---

## 1. Start the query and save the results

Create the query with `POST /fuse/query/cypher`, and ask for a `projection` cursor in the same request:

```bash
curl -s -XPOST localhost:8888/fuse/query/cypher \
  -H 'Accept: application/json' -H 'Content-Type: application/json' -d '{
    "id": "know-female-2026-11-29",
    "name": "who knows women",
    "ontology": "Dragons",
    "query": "Match (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) return *",
    "createCursorRequest": {
      "cursorType": "projection",
      "maxExecutionTime": 3600000,
      "createPageRequest": { "pageSize": 1000 }
    }
  }'
```

| Field | Why |
|---|---|
| `id` | Your own name for this run. You know it before the run starts, so you can watch its progress (step 2) and find its results later. Use a new id for every run, for example with the date in it. |
| `cursorType: projection` | Save every result row in the `projection` index instead of returning it. |
| `maxExecutionTime` | How long the run may take, in milliseconds. The default and the minimum is 10 minutes (600,000); here it is 1 hour. A run that goes over stops with a timeout error, and the rows saved until then stay in the index. |
| `createPageRequest` | Starts the run. Without it the cursor is only created, and nothing is saved. `pageSize` is how many rows are fetched and written per batch. |

The request returns when the last row is saved. The response's `resourceId` is your `id`.

Each saved row is one OpenSearch document holding:
- the row's entities, in nested arrays named after their type (`Person`);
- each relationship, nested under its source entity (`Person.Know`, with `entityB.id` and `entityB.type`);
- `queryId`, `cursorId`, the creation `timestamp`, and `rowId`, the row's number in result order.

## 2. Watch the progress

Rows are written in batches while the query runs. From another terminal, count them:

```bash
curl -s localhost:9200/projection_dragons/_count -H 'Content-Type: application/json' \
  -d '{ "query": { "term": { "queryId": "know-female-2026-11-29" } } }'
```

The count grows until the run finishes. With the tutorial data it ends at **245**. There's no progress or completion
notification in the API yet (ROADMAP F22.3); counting is the way to follow a run today.

## 3. Read the saved results back

```bash
curl -s 'localhost:8888/fuse/query/know-female-2026-11-29/projection?pageSize=100' -H 'Accept: application/json'
```

```json
{ "data": { "queryId": "know-female-2026-11-29", "total": 245, "pageSize": 100, "returned": 100, "next": 99,
            "results": { "assignments": [ { "entities": [ ... ], "relationships": [ ... ] }, ... ] } } }
```

The rows come back in the same format as a normal cursor page. To read on, pass `next` as `after`. When `next` is
missing, you have read the last row:

```bash
curl -s 'localhost:8888/fuse/query/know-female-2026-11-29/projection?pageSize=100&after=99' -H 'Accept: application/json'
curl -s 'localhost:8888/fuse/query/know-female-2026-11-29/projection?pageSize=100&page=3'   -H 'Accept: application/json'
```

`page` jumps straight to a page. This is where saving pays off:
- **Nothing is held on the server between pages.** Each page is one OpenSearch search (`search_after` on the row
  number). Readers can come back an hour later, after a restart, from another client, and read in any order.
- **A deep page costs the same as the first.**
- **The query never runs again.** The results stay readable after the query itself is gone, even if you delete it
  (`DELETE /fuse/query/know-female-2026-11-29`).

`pageSize` can be 1 to 10,000.

## 4. Summarise them

```bash
curl -s 'localhost:8888/fuse/query/know-female-2026-11-29/projection/aggregate' -H 'Accept: application/json'
```

There is one group per tag of the query (`p1`, `p2`, `k`), each with:
- `rows`: how many saved rows the tag appears in;
- `distinct`: how many different elements it matched.

With the tutorial data, `p2` appears in all 245 rows but matches only **49** different women.

Add a field to see its most frequent values. A numeric field also gets statistics:

```bash
curl -s 'localhost:8888/fuse/query/know-female-2026-11-29/projection/aggregate?tag=p2&field=height' -H 'Accept: application/json'
```

```json
{ "tag": "p2", "type": "Person", "rows": 245, "distinct": 49,
  "values": [ { "value": 180, "rows": 30, "distinct": 6 }, { "value": 174, "rows": 20, "distinct": 4 }, ... ],
  "stats": { "count": 245, "min": 158.0, "max": 203.0, "avg": 174.9, "sum": 42850.0 } }
```

This runs inside OpenSearch as one search. No rows are read into YANG-DB.

## 5. Use them from OpenSearch directly

The saved rows are ordinary OpenSearch documents. Everything that works on an index works on them:
- **OpenSearch Dashboards:** create an index pattern for `projection_dragons` (or `projection*`), then filter on `queryId` in Discover. Charts
  work on the root fields (`queryId`, `timestamp`); Dashboards' support for nested fields is limited, so use
  aggregations for those.
- **Aggregations** beyond what the summary API offers (`nested` on `Person`, a filter on `Person.tag`, then any
  metric). See [projection-and-count.md](projection-and-count.md).
- **Other tools** that read OpenSearch: export, alerting, a notebook.

The saved results take the same security, snapshots and lifecycle policies as the rest of your cluster. There's
nothing extra to run.

## 6. Clean up

Saved results stay until you remove them. See what is saved, newest first:

```bash
curl -s 'localhost:8888/fuse/projection?ontology=Dragons' -H 'Accept: application/json'
```

Each entry has the `queryId`, the `ontology` and `index`, the number of `rows`, and `created`, the query's creation
time. To delete one run:

```bash
curl -s -XDELETE 'localhost:8888/fuse/query/know-female-2026-11-29/projection' -H 'Accept: application/json'
```

The answer says how many rows were `deleted`. To expire old runs, delete every run created more than a given time ago,
of one ontology or of all; call it from a scheduled job to keep saved results for a week:

```bash
curl -s -XDELETE 'localhost:8888/fuse/projection?olderThan=7d' -H 'Accept: application/json'
```

`olderThan` takes `30m`, `12h`, `7d` or `2w`; without it the call is refused, so nothing is deleted by accident. To drop
everything an ontology saved, delete its index in OpenSearch: `curl -XDELETE localhost:9200/projection_dragons`. (Before
0.13 there was no API: delete by query on the index, `POST projection/_delete_by_query` with the `queryId`.)

---

## Good to know

- **Count filters aren't supported yet.** A query with a count filter (`WHERE count(k) > n`) saves nothing with the
  projection cursor.
- **Property values are stored as text.** The index mapping still types them (`height` is an integer), so
  aggregations and range filters work, but `_source` shows strings.
- **Rows can be appended to a run.** A second projection cursor on the same `id` appends its rows and continues the
  numbering. To keep runs apart, give each run its own `id`.
- **One index per ontology.** Saved results go to `projection_<ontology>`, created with that ontology's mapping on its
  first save, so the summary API works for any ontology (since 0.13). Rows saved by 0.12 and before, in the shared
  `projection` index, are still read back; their summaries work for the Dragons ontology only, as before.
- **What's next** (ROADMAP F22.3–F22.4):
  - an asynchronous start with progress reporting;
  - running graph queries over a saved result set, using F21's mappings.
