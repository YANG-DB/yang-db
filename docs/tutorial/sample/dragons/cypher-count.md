# Counting and aggregating in Cypher: `count`, `sum`, `avg`, `min`, `max`

From 0.22.0 a `RETURN` can count, add up and group what the pattern matched. The answer is a table of plain values, not the
matched nodes. It works for any pattern of fixed length: one node, one hop or many.

The end-to-end check (`cypher_count_page_check` in `docker/e2e/doc_queries.py`) runs every query of this page on the Dragons
tutorial data. It compares the answers with numbers computed from the tutorial's CSV files.

## Count

How many dragons are there?

```cypher
MATCH (d:Dragon) RETURN count(*) AS dragons
```

```json
{"resultType": "table", "columns": ["dragons"], "rows": [[1000]]}
```

## Count per group

Every item that isn't an aggregate is a **grouping key**. How many dragons of each color, the most common first:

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

## Sum, average, smallest and largest

`sum`, `avg`, `min` and `max` take a number property, and `min` and `max` also a date. The three colors with the strongest dragons
on average:

```cypher
MATCH (d:Dragon) RETURN d.color, avg(d.power) AS average, min(d.power) AS weakest, max(d.power) AS strongest ORDER BY average DESC LIMIT 3
```

| d.color | average | weakest | strongest |
|---|--:|--:|--:|
| GRAY | 54.43065693430657 | 10 | 95 |
| GREEN | 53.203252032520325 | 10 | 93 |
| BLACK | 52.66942148760331 | 10 | 91 |

Without a key, the whole pattern is one row. A date is answered in ISO 8601 in UTC:

```cypher
MATCH (p:Person) RETURN sum(p.height) AS height, min(p.birthDate) AS first, max(p.birthDate) AS last
```

The property can be one of a relationship. The three dragons that fired most often, and how hot:

```cypher
MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a.id, a.name, count(*) AS fires, avg(f.temperature) AS average, max(f.temperature) AS hottest ORDER BY fires DESC LIMIT 3
```

| a.id | a.name | fires | average | hottest |
|---|---|--:|--:|--:|
| 10 | Declan Valryon | 276 | 373.15942028985506 | 694 |
| 2 | Duane Ghiscar | 262 | 393.58396946564886 | 700 |
| 9 | Lexie Caraxes | 196 | 392.0255102040816 | 700 |

**A node that is in several matches is added several times.** In this pattern `sum(b.power)` adds a dragon once for each time it was fired at, as
Cypher says. `sum(DISTINCT b.power)` would drop equal *values*, not equal nodes, and is refused.

## What you can write

| Form | Meaning |
|---|---|
| `count(*)` | the matches in the group |
| `count(x)`, a node or relationship of the pattern | the same as `count(*)` |
| `count(x.p)` | the matches where the property has a value |
| `count(DISTINCT x)`, `count(DISTINCT x.p)` | the different elements, or the different values; always exact |
| `sum(x.p)` | the sum: a whole number for `int` and `long`, else a decimal. 0 when no match has a value |
| `avg(x.p)` | the average of the matches that have a value, always a decimal. `null` when none has |
| `min(x.p)`, `max(x.p)` | the smallest or largest number or date. `null` when no match has a value. `min(DISTINCT x.p)` is the same |
| `x.p` | a grouping key. Elements without the property are one group, with the key `null` |
| `AS name` | the column's name. Without it, the column is named by its text, such as `count(*)` |
| `ORDER BY` | one or more returned columns, by name or written as in the `RETURN`; `null` comes last, or first with `DESC` |
| `SKIP n`, `LIMIT n` | whole numbers; they apply to the groups, after ordering |

```cypher
MATCH (d:Dragon) RETURN d.color AS color, count(d.name) AS named ORDER BY color SKIP 2 LIMIT 3
```

- **Order.** Groups that `ORDER BY` leaves equal come in the order of their keys, and so do all groups without an `ORDER BY`.
- **No matches.** Without keys the answer is one row: 0 for `count` and `sum`, `null` for the others. With keys it has no rows.
- **Missing values.** A match without the property is left out of `count(x.p)`, `sum`, `avg`, `min` and `max`. It doesn't count as 0.
- **Large sums.** A sum of whole numbers outside the 64-bit range answers HTTP 422, as does a decimal sum outside the range of a double. `avg` still
  answers.
- **Decimals: the last digits of a `sum` or `avg` can differ** (after 0.22.2) from exact decimal arithmetic, and between two runs of one query.
  OpenSearch adds them as 64-bit doubles and rounds on the way.
  - If the numbers have one sign, such as prices, expect a difference from about the 15th significant digit on. With both signs it can start earlier,
    but stays below a billionth of the sum: if the numbers nearly cancel out, the engine reads the documents, adds the stored doubles itself and rounds once, at the end.
  - Don't compare a decimal sum with `=` in your code. Two groups whose sums should be equal may differ in the last digit, so add a key to the
    `ORDER BY` and don't rely on which of them a `LIMIT` keeps.
  - For money, store whole cents in a `long`: whole numbers are added exactly.
  - A property of the ontology type `float` is added as 32 bits, about 7 digits per value: ten times `0.1` is `1.0000000149011612`. The digits above are
    about the sum of these 32-bit values. Use `double` to avoid that. If your own mapping holds the property as a `double`, the
    engine reads the documents and adds the 64-bit values.
- **Values that aren't one number.** `sum`, `avg`, `min` and `max` answer HTTP 422 if a matched document holds several different values in the
  property, a text that isn't a number, or a date that can't be read. This includes most dates of a `date_nanos` field. The message shows the value. They never skip it silently.
- **Dates.** A date key, `min` or `max` is ISO 8601 in UTC, such as `1968-12-22T02:11:40.000Z`, however the document stores it. The format is read from
  the index's mapping; if the pattern's indices write the property in different formats, the key is the stored text, and `min` and `max` answer HTTP 422. Plain rows
  (`RETURN d.birthDate`) always show the stored text.
- **Numbers.** A number is the key the index holds: `1.9` in a field of whole numbers is `1`, and an empty text is `null`.
- **Arrays.** A property that holds several values is one key, not one per value.
- **Pages.** The first page computes all the groups; later pages read them from memory.
- **Cursors.** The default, `paths` and `forwardPaths` cursors answer an aggregate. Any other is refused with HTTP 400.

## Who counts: OpenSearch or the engine

For **one node**, OpenSearch computes the groups in one search and the engine reads no documents. This is the case for
`MATCH (d:Dragon) WHERE d.power > 50 RETURN d.color, count(*)`. The traversal budgets and scan limits below don't apply then.

The same holds for **one hop to an entity derived from a field** (after 0.22.2), such as the airport of a flight:
`MATCH (f:Flight)-[:DepartsFrom]->(a:Airport) RETURN a.id, count(*)`. A text property of the derived entity can stand beside its `id` if only this
relationship, from this type, gives the entity: `c.id, c.name` of a carrier, but not `a.name` of an airport, which flights also arrive at.

The engine reads the matches and computes the numbers itself, with the same result but for the last digits of decimals, when:

- the pattern has any other relationship, or there is a `count(DISTINCT ...)`;
- in a hop to a derived entity: there is a condition on that entity, its properties are used in any other way than the one above, it has several values of one, or a document holds several of its ids;
- in such a hop from an event entity with an `idField`: its own properties are used (`avg(f.price)`, `WHERE f.price > 100`), because two documents
  may share an id. The same if the event index has a field named `type`, or a
  `dynamic` setting other than `true` or `strict` in its mapping, because a document may then have a `type` that the mapping doesn't show;
- a key is the node's `d.id` or `d.type`, a `float`, an enum, a point or a vector;
- the node's type has subtypes, lives in several indices, or is derived from a field;
- the index may hold another value than the document: arrays of several values, `ignore_above`, `normalizer`, `null_value`, `copy_to`,
  malformed values, or a text without a `keyword` sub-field;
- a document has its own routing value;
- a key is a text like `1.10` or `1e5`, or a whole number of 2^53 or more;
- there are more groups than `fuse.aggregate.maxGroups`;
- there is a `min` or `max` of a `float`. `sum` and `avg` of whole numbers and (after 0.22.2) of `float`s and `double`s, and `min` and `max` of whole
  numbers, `double`s and dates, are computed by OpenSearch;
- in any one group, the decimals of a `sum` or `avg` have both signs and nearly cancel out (the sum is 0, or about a million times smaller than the
  numbers together), or their sum passes the range of a double. All groups are then read from the documents, so a `sum` of a balanced ledger is slow;
- a sum of whole numbers, or one of the numbers, reaches 2^53 (about 9 × 10^15), from where a double can't hold every whole number.

To see which way an aggregate took, run it with [`profile=true`](../../../info/profile.md): the node's step has one `count` request and no
`search` when OpenSearch computed it. If it could have but didn't, the engine's log says why.

**After a mapping change, index the old documents again.** OpenSearch doesn't find a value that was stored before its field was mapped, or while
`ignore_above` was lower. When OpenSearch computes, such documents count as having no value, as they do in a `WHERE`. When the engine reads the
documents, it does see the value, so until you index them again the same number can differ between a query over one node and one over a relationship.

## What is refused

These answer HTTP 400 with the code `Unsupported Cypher RETURN`:

| Query (after the `MATCH`) | Do this instead |
|---|---|
| `RETURN collect(d.name)`, and `stDev`, `percentileCont` | return the property itself and page the rows |
| `RETURN sum(d.name)`: a string, or a date in `sum` or `avg` | `count(d.name)`, or `min` and `max` for a date |
| `RETURN sum(DISTINCT d.power)`, `avg(DISTINCT ...)` | group by the property and add its keys |
| `RETURN d, count(*)` | group by `d.id` and the properties you need |
| `RETURN count(*) + 1` | compute it yourself |
| `RETURN d.color, count(*) ORDER BY d.power` | order by a returned column |
| `RETURN DISTINCT d.color, count(*)` | leave out `DISTINCT`: each group is one row already |

Also refused: `RETURN *` with an aggregate, and an aggregate with `shortestPath()`, with a variable-length relationship or with
`count(...)` in the `WHERE`.

```cypher
MATCH (d:Dragon) RETURN collect(d.name)
```

```cypher
MATCH (d:Dragon) RETURN sum(d.name)
```

```cypher
MATCH (d:Dragon) RETURN sum(DISTINCT d.power)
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

When the engine reads the matches, the time grows with the matches, not with the groups. When a limit stops it, you get the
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

Always check for `truncated` before you use a number. When matches are missing, a count is too low, and a `sum`, `avg`, `min` or `max`
can be wrong in either direction.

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
