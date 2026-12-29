# Counting in Cypher: `RETURN` with `count`

From 0.22.0 a `RETURN` can count and group what the pattern matched. The answer is a table of plain values, not the
matched nodes. It works for any pattern of fixed length: one node, one hop or many.

The end-to-end check (`cypher_count_page_check` in `docker/e2e/doc_queries.py`) runs every query of this page on the Dragons
tutorial data. It compares the answers with counts made from the tutorial's CSV files.

## Count

How many dragons are there?

```cypher
MATCH (d:Dragon) RETURN count(*) AS dragons
```

```json
{"resultType": "table", "columns": ["dragons"], "rows": [[1000]]}
```

## Count per group

Every item that isn't a count is a **grouping key**. How many dragons of each color, the most common first:

```cypher
MATCH (d:Dragon) RETURN d.color, count(*) AS dragons ORDER BY dragons DESC, d.color
```

The first of the eight rows is `["GRAY", 137]`.

Patterns with relationships work the same way. Which three dragons fired most often, and at how many different dragons?

```cypher
MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a.id, a.name, count(*) AS fires, count(DISTINCT b) AS targets ORDER BY fires DESC LIMIT 3
```

| a.id | a.name | fires | targets |
|---|---|--:|--:|
| 10 | Declan Valryon | 276 | 71 |
| 2 | Duane Ghiscar | 262 | 64 |
| 9 | Lexie Caraxes | 196 | 48 |

**Put the id in the keys.** `RETURN a.name, count(*)` adds up two dragons with the same name. This is what Cypher says,
but it is seldom what you want.

Two hops, the guilds whose members own the most dragons:

```cypher
MATCH (g:Guild)<-[m:MemberOf]-(p:Person)-[o:Own]->(d:Dragon) RETURN g.id, g.name, count(DISTINCT d) AS dragons ORDER BY dragons DESC, g.id LIMIT 3
```

## What you can write

| Form | Meaning |
|---|---|
| `count(*)` | the matches in the group |
| `count(x)`, a node or relationship of the pattern | the same as `count(*)` |
| `count(x.p)` | the matches where the property has a value |
| `count(DISTINCT x)`, `count(DISTINCT x.p)` | the different elements, or the different values; exact |
| `x.p` | a grouping key. Elements without the property are one group, with the key `null` |
| `AS name` | the column's name. Without it, the column is named by its text, such as `count(*)` |
| `ORDER BY` | one or more returned columns, by name or written as in the `RETURN`; `null` comes last, or first with `DESC` |
| `SKIP n`, `LIMIT n` | whole numbers; they apply to the groups, after ordering |

```cypher
MATCH (d:Dragon) RETURN d.color AS color, count(d.name) AS named ORDER BY color SKIP 2 LIMIT 3
```

- **Order.** Groups that `ORDER BY` leaves equal come in the order of their keys, and so do all groups without an `ORDER BY`.
- **No matches.** A count without keys answers one row with 0. A count with keys answers no rows.
- **Dates.** A date key is ISO 8601 in UTC, such as `1968-12-22T02:11:40.000Z`, however the document stores it. The format is read from
  the index's mapping; if the pattern's indices write the property in different formats, the key is the stored text. Plain rows
  (`RETURN d.birthDate`) always show the stored text.
- **Numbers.** A number is the key the index holds: `1.9` in a field of whole numbers is `1`, and an empty text is `null`.
- **Arrays.** A property that holds several values is one key, not one per value.
- **Pages.** The first page computes all the groups; later pages read them from memory.
- **Cursors.** The default, `paths` and `forwardPaths` cursors answer a count. Any other is refused with HTTP 400.

## Who counts: OpenSearch or the engine

For **one node**, OpenSearch counts the groups in one search and the engine reads no documents. This is the case for
`MATCH (d:Dragon) WHERE d.power > 50 RETURN d.color, count(*)`. The traversal budgets and scan limits below don't apply then.

The engine reads the matches and counts them itself, with the same result, when:

- the pattern has a relationship, or there is a `count(DISTINCT ...)`;
- a key is `d.id` or `d.type`, a `float`, an enum, a point or a vector;
- the node's type has subtypes, lives in several indices, or is derived from a field;
- the index may hold another value than the document: arrays of several values, `ignore_above`, `normalizer`, `null_value`, `copy_to`,
  malformed values, or a text without a `keyword` sub-field;
- a document has its own routing value;
- a key is a text like `1.10` or `1e5`, or a whole number of 2^53 or more;
- there are more groups than `fuse.aggregate.maxGroups`.

To see which way a count took, run it with [`profile=true`](../../../info/profile.md): the node's step has one `count` request and no
`search` when OpenSearch counted. If it could have but didn't, the engine's log says why.

**After a mapping change, index the old documents again.** OpenSearch doesn't find a value that was stored before its field was mapped, or while
`ignore_above` was lower. Such documents count as having no value, as they do in a `WHERE`.

## What is refused

These answer HTTP 400 with the code `Unsupported Cypher RETURN`:

| Query (after the `MATCH`) | Do this instead |
|---|---|
| `RETURN avg(d.power)`, and `sum`, `min`, `max`, `collect` | [save the matches and aggregate them](projection-and-count.md) |
| `RETURN d, count(*)` | group by `d.id` and the properties you need |
| `RETURN count(*) + 1` | compute it yourself |
| `RETURN d.color, count(*) ORDER BY d.power` | order by a returned column |
| `RETURN DISTINCT d.color, count(*)` | leave out `DISTINCT`: each group is one row already |

Also refused: `RETURN *` with a count, and a count with `shortestPath()`, with a variable-length relationship or with
`count(...)` in the `WHERE`.

```cypher
MATCH (d:Dragon) RETURN avg(d.power)
```

```cypher
MATCH (d:Dragon) RETURN d, count(*)
```

```cypher
MATCH (d:Dragon) RETURN count(*) + 1
```

```cypher
MATCH (d:Dragon) RETURN d.color, count(*) ORDER BY d.power
```

```cypher
MATCH (d:Dragon) RETURN DISTINCT d.color, count(*)
```

## When a limit is hit: a partial answer

When the engine reads the matches to count them, the time grows with the matches, not with the groups. When a limit stops it, you get the
numbers so far **and a flag on every page**. The flag says what was cut, what that does to the numbers, and how to get the
full answer:

```json
{"resultType": "table",
 "truncated": {
   "budget": "maxGroups", "limit": 10000,
   "effect": "only the first 10000 groups found are counted and the others are missing, so ORDER BY with LIMIT can leave out a group that belongs in the answer",
   "alternatives": ["raise fuse.aggregate.maxGroups (at most 65535)", "group by a property with fewer values", "..."]},
 "columns": ["a.id", "n"], "rows": [ ... ]}
```

Always check for `truncated` before you use a count.

| `budget` | Limit | Setting | What a partial answer holds |
|---|---|---|---|
| `maxGroups` | 10,000 groups | `fuse.aggregate.maxGroups`, at most 65,535 | the groups found first, each counted to the end |
| `maxMatches` | 1,000,000 matches | `fuse.cursor.distinctMatches.max`, a JVM property | the matches read so far. Not checked for one node type in one index, read by document id, without `DISTINCT` |
| `maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `timeoutMs` | [traversal budgets](traversal-budgets.md) | `fuse.traversal.budget.*` | the matches read so far. `maxNodes` does not limit a count over one node type |
| `scanLimit`, `limitCap` | rows one search reads | `opensearch.default_search_size`, `opensearch.max_search_size` | the matches read so far |
| `derivedValues` | 10,000 values of an entity derived from a field | none | the matches of those values |

**To be refused instead of getting a partial answer**, send `"budget": {"onBreach": "fail"}` in the cursor request. The call then answers
HTTP 422 naming the limit. `GET /fuse/query/cypher/run` takes no budget, so use the `POST`:

```bash
curl -s -XPOST localhost:8888/fuse/query/cypher -H 'Content-Type: application/json' -d '{
  "id": "fires", "name": "fires", "ontology": "Dragons",
  "query": "MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a.id, count(*) AS n",
  "createCursorRequest": {"cursorType": "paths", "budget": {"onBreach": "fail"},
                          "createPageRequest": {"pageSize": 100}}}'
```

The engine's own `fuse.traversal.budget.onBreach` does not change the default for a count: without `onBreach` in the request, a
partial answer is flagged, not refused. A search that OpenSearch answered only in part (a failed shard, or a timeout) is always an error.

## From Python

The rows are dicts by column name. This needs a `yangdb` client released with engine 0.22 or later: an older client shows **no
rows and no error** for a table.

```python
res = db.cypher("MATCH (d:Dragon) RETURN d.color AS color, count(*) AS n", ontology="Dragons")
if res.first.truncated:
    print(res.first.data["truncated"]["effect"])
for row in res.rows():
    print(row["color"], row["n"])
```
