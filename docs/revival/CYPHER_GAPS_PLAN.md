# Missing read-only Cypher: a ranked plan (DRAFT)

Status: **draft, 2026-12-30, for the owner. Nothing here is built or decided.** Proposed release: [0.24.0 scope](RELEASE_0.24.0_SCOPE.md).
Write clauses (`CREATE`, `MERGE`, `SET`, `DELETE`) are out: that is F6.

**What was checked.** About 100 queries went through the current Cypher translator on `main` (2026-12-30, Dragons ontology). The refusals below are
its messages. No query ran against an engine for this note, so "works" for aggregates rests on the benchmark runs
([AWS](../benchmarks/aws.html#agg-1m-standing), 1,000,000 rows) and existing tests.

**Sizes** are units on the [EFFICIENCY scale](agents/EFFICIENCY.md). `~` marks this note's guess; the others come from the ROADMAP's size tag or the
0.23.0 draft. Cost is units x $5-6 (known code), up to $10 a unit for new territory. All engine work is for Opus.

## The short version

1. **First stop the silent wrong answers (Q119).** A `WHERE` value that isn't a literal, such as `$x` or `b.name`, is read as text.
2. **Then the everyday query:** parameters, `AS`, `DISTINCT`, `ORDER BY` / `SKIP` / `LIMIT` on properties, `IS NULL`, `[:A|B]`.
3. **Then the bigger shapes:** a second `MATCH`, `OPTIONAL MATCH`, filtering groups with `WITH`, loops.

## What works today

- One `MATCH` with comma-separated tree patterns, directed or undirected hops, property maps, and `WHERE` with `AND`, `OR`, `NOT`.
- `RETURN *`, whole variables and properties.
- `count`, `sum`, `avg`, `min`, `max` and `count(DISTINCT)` with grouping, and with them `AS`, `ORDER BY n DESC`, `SKIP`, `LIMIT` (F18, 0.22.0).
- `shortestPath()`, and bounded variable-length paths `[:T*n..m]` of one type (F2.2).

## The ranked list

| # | Feature | Item | Units | Cost | Depends on | Risk of a wrong answer |
|--:|---|---|---:|---|---|---|
| 1 | Refuse values that aren't literals in `WHERE` | Q119 | ~1 | $5-6 | none | removes one |
| 2 | Parameters `$x` | new | ~2 | $10-12 | 1 | low |
| 3 | `ORDER BY`, `SKIP`, `LIMIT` on properties | F34.4b, 7.11e | ~4 | $20-24 | 4a for ordering by an alias | **high** |
| 4 | `RETURN` aliases and `DISTINCT` (4a), expressions (4b) | F39 | 3 (~1 + ~2) | $15-18 | design note | 4a low, 4b medium |
| 5 | More `WHERE` forms: `IS NULL`, `XOR`, ranges, `type(r)`, `p.x = q.y`, patterns | F42 | 3 | $15-18 | 1 | medium |
| 6 | Type union `[:A\|B]`, `RETURN p`, `length(p)` | F43 | 2 | $10-12 | none | medium |
| 7 | A second `MATCH` (7a), `OPTIONAL MATCH` (7b) | F41 | 5 (~2 + ~3) | $25-50 | design note | **high** |
| 8 | Filter groups: `WITH ... count(*) AS n WHERE n > 2` | F40, first slice | ~3 | $15-30 | F18 (done), 4a | medium |
| 9 | Loops: `(a)-->(b)-->(c)-->(a)` | Q6 | ~5 | $25-50 | design note; helped by F49 | **high** |
| 10 | More variable-length forms: `*0..`, type unions, aggregates over paths | F2.2 later phase | ~3 | $15-18 | 6 | medium |
| 11 | General `WITH` | F40, the rest | 8 for all of F40 | $40-80 for all of F40 | 3, 4, 8 | **high** |
| 12 | `UNION` | F44 | ~2 | $10-12 | 4a | low |
| 13 | `collect`, percentiles, whole nodes as grouping keys | after F18 | ~2 | $10-12 | F56 for approximate ones | low |

Not proposed: `CALL` (no procedures here) and `UNWIND` of literal lists. With item 2, `IN $list` covers the useful case (F44).

F18's pushdown for hops with derived ends (3 units) makes counts faster. It adds no Cypher, so it isn't ranked. The ROADMAP and the 0.23.0 draft put it before F39; this plan proposes F39 first, because users see it.
**F49** (constraints for the planner) blocks nothing here. Known unique keys could save work for `DISTINCT` and loops.
**Q35** is fixed: it made later clauses a refusal instead of being dropped. Items 7, 8 and 11 are the features behind that refusal.

## Each item

### 1. Refuse values that aren't literals (Q119)
- **Today:** `WHERE p.name = $x` filters on the text `{x}`. `p.name = q.name`, `toUpper('a')`, `1 + 2` and `null` are read as text too, and `IN $list` is an empty list. No refusal. On a relationship property the translator crashes. A number property should fail later, with an unclear error (read from the code).
- **Why it matters:** parameters are how applications send values. With `<>` or `NOT IN`, every row most likely comes back.
- **Also decide:** `=~` understands only `.*`; other patterns are compared as plain text. Refuse them or run them as real regular expressions.
- **When:** it is a silent error, so it fits the 0.23.0 bug list better than waiting for 0.24.0.

### 2. Parameters
- **Today:** the request already carries `parameters`, but only `knn()` reads them. `LIMIT $n` with an aggregate: `LIMIT must be an integer number, not an expression or a parameter`.
- **Why:** safe values without building query text, for the Python client, MCP agents and dashboards.
- **Slice:** values in `WHERE` and property maps, `IN $list`, `LIMIT` / `SKIP`. A missing parameter is refused by name. `GET /query/cypher/run` has no `parameters` yet. The V1 named parameters of `/query/call` are another mechanism; the Cypher translator doesn't use it.

### 3. `ORDER BY`, `SKIP`, `LIMIT` on properties
- **Today:** `LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored)`; `SKIP is not supported (it would be ignored)`; `this ORDER BY is not supported (it would be ignored)`. With an aggregate all three work.
- **Why:** "the 20 latest orders", paging a list of business entities, a cheap first look at the data. This is probably the first thing a new user types.
- **Slices:** (a) `LIMIT` alone, which stops reading early, ~1; (b) one node, sorted by OpenSearch, ~1; (c) hops, by keeping the best `SKIP + LIMIT` rows in the engine, ~2.
- **Wrong-answer risks:** missing values (Cypher sorts nulls last when ascending); analysed text fields; ties between pages; a traversal cut by a budget gives a top 10 of a part, so the answer must say so, as F18 does.

### 4. `RETURN` aliases, `DISTINCT`, expressions (F39)
- **Today:** `the alias in 'p.name AS n' is not supported without an aggregate`; `RETURN DISTINCT is not supported (the result already has no duplicate rows)`; `the expression 'toUpper(p.name)' is not supported`.
- **Why:** column names for reports and clients; "which countries appear" needs `DISTINCT`.
- **Note:** the `DISTINCT` message is right for whole elements. For `RETURN DISTINCT p.country` it is misleading: rows are one per match, so values can repeat. Until then, `RETURN p.country, count(*)` gives the distinct values.
- **Slices:** 4a aliases and `DISTINCT` on properties (the F18 `table` result can carry both); 4b a short list of functions (`toUpper`, `toLower`, `coalesce`, `size`, `type`, `id`, `labels`), arithmetic and `CASE`.

### 5. More `WHERE` forms (F42)
- **Today:** `The WHERE condition 'IS NULL(p.name)' is not supported`; the same for `XOR`, `1 < p.x < 5`, `5 > p.x`, `type(r) = 'own'`, `(p)-[:own]->()`.
- **Why:** "accounts with no owner", "sessions without an end date" and data quality checks.
- **Slices:** `IS NULL`, `IS NOT NULL`, ranges, a value on the left and `XOR` first: V1 already has `empty` and `not empty`. Then `p.x = q.y`. Pattern conditions last: `NOT (p)-[:own]->()` is the useful one and the hard one.
- **Risk:** Cypher's nulls. `p.x <> 'a'` leaves out nodes without `x` in Cypher; what we return must be checked and tested.

### 6. Type union and path values (F43)
- **Today:** `Relationship type union such as [r:own|know] is not supported: a relationship pattern can have only one type`; `the path variable 'p' is not supported`.
- **Why:** "any link between these two people", evidence paths for GraphRAG.
- **Label union:** `(n:A|B)` isn't openCypher 9. The refusal names what works: `WHERE n:A OR n:B`.
- **Risk:** row counts and undirected hops over two types with different end types.

### 7. A second `MATCH` and `OPTIONAL MATCH` (F41)
- **Today:** `The MATCH clause is not supported: only one MATCH clause is translated`; the same for `OPTIONAL MATCH`.
- **Why:** agents and tools write several `MATCH` clauses all the time. `OPTIONAL MATCH` is "the customer, with orders if there are any".
- **7a:** a second `MATCH` that shares a variable looks like one more comma pattern, **but isn't the same**: inside one `MATCH` a relationship can't be used twice, across two it can. Rewriting it to a comma would lose rows without an error.
- **7b:** the V1 model and planner already have an optional part. Whether it is right for Cypher isn't checked. Null rows also touch `count(x)` and `WHERE`.

### 8. Filter groups with `WITH`
- **Today:** `The WITH clause is not supported: only MATCH ... [WHERE ...] RETURN is translated`. The way around is `ORDER BY n DESC LIMIT k`.
- **Why:** "customers with more than 5 open claims", the usual fraud rule.
- **Slice:** one `WITH` with grouping keys and aggregates, one `WHERE` on its columns, then `RETURN`. The F18 design chose to leave this to F40, so that one fixed form doesn't become a second meaning. The slice needs the F40 design note first.

### 9. Loops
- **Today:** `Cyclic patterns are not supported: a relationship ends on (a), which the pattern already reaches`. A pattern that ends on a bound node without a loop is refused with the rewrite that works.
- **Why:** fraud rings, circular ownership, money that comes back.
- **Way around today:** match the open chain `(a)-->(b)-->(c)-->(d)`, return the ids and compare `a.id` with `d.id` in the client. Writing `WHERE a.id = d.id` doesn't work (Q119).
- **First version:** plan the open chain and check in the engine that the last node is the first, with the traversal budgets. New territory: the query is a tree inside the engine.

### 10. More variable-length forms
- **Today:** refused with their own messages: `*0..`, untyped, type unions, no upper bound, no filter on an end, and `an aggregate with a variable-length relationship is not supported`.
- **Why:** hierarchies that include the start node; "how many accounts within 3 hops".
- **Keep refused:** paths without an upper bound.

### 11 to 13
General `WITH` is the real multi-step pipeline (top 10 customers, then their orders). It is the largest item and rests on 3, 4 and 8. `UNION` and `collect` are small, and the client can do both today.

## Recommended order

1. **Item 1**, in 0.23.0 if the owner agrees.
2. **Items 2, 4 (4a, then 4b), 3, 5, 6**, one PR per slice, tests first. This is the 0.24.0 must-have.
3. **Items 7a, 8, 7b, 9, 10**, each behind a short design note.
4. **Items 11 to 13** after that.

Each slice compares its rows with an oracle that computes the expected rows from what is stored, as F2.2 did, updates its row in
[`cypher-coverage.yml`](../spec/cypher-coverage.yml), and re-runs the openCypher TCK check.

## What the compatibility page got wrong

The [page](../cypher-compatibility.html) was mostly right: aggregates, ordering them and variable-length paths were already there. Corrected with this note:

| Row | Said | Is |
|---|---|---|
| parameters | refused, "no handling found" | **wrong** (Q119); works in `knn()` |
| arithmetic; string, math and list functions; `CASE` | refused | **wrong** on the right of a `WHERE` comparison (Q119), refused elsewhere |
| comparisons, `IN`, `STARTS WITH`, `ENDS WITH`, `CONTAINS`, property maps | supported | partial: a property on the left, a literal on the right |
| `WHERE` | supported | partial: the forms of item 5 are refused |
| `=~` | partial, "accepted un-negated" | partial: only `.*` is understood |
| path variable | refused | partial: `MATCH p = ...` is accepted, `RETURN p` only for some paths |
| list literals | refused | partial: `IN ['a', 'b']` works |
| aliases, `ORDER BY`, `SKIP`, `LIMIT` | "with count" | with any of `count`, `sum`, `avg`, `min`, `max` |
| `XOR`, `IS NULL`, `UNION`, `CALL`, write clauses | no test, or a test that didn't cover them | refused, now with tests |

New rows: untyped relationships (Q41, still not verified), `(n:A:B)`, which matches **any** of the labels on purpose where openCypher means all, and `id()` / `type()` / `labels()`.
