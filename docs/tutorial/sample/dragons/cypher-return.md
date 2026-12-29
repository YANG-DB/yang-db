# Cypher `RETURN`: what you get back

From 0.14.0 a Cypher query returns what its `RETURN` clause lists, and OpenSearch fetches only that. Before, every
query returned the whole matched pattern with every property of every element, whatever `RETURN` said.

**Moving from 0.13 or earlier:** use `RETURN *` to keep the output you have today. It is unchanged.

Which Cypher features work and which are refused: [Cypher compatibility](../../../cypher-compatibility.html).

Every query on this page is run against the Dragons tutorial data by the end-to-end check
(`cypher_return_page_check` in `docker/e2e/doc_queries.py`), which also fails if a query is added to the page and not
to the check. Run them from the playground (`http://localhost:8888/dragons/swagger`, `GET /query/cypher/run`) or with
`curl`; the rows below are described for the default cursor (`cursorType` not given), the other cursors are in
[the table below](#what-each-cursor-returns).

## What `RETURN` supports

Three forms, and any mix of them. To count, add up and group, see [Counting and aggregating in Cypher](cypher-count.md). The example pattern: person 69 owns dragon 1.

**`RETURN *`**: every element of the pattern, with all its properties (as before).

```cypher
MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) RETURN *
```

One row: `p` (Pattie Luettgen, every property), `o` (the `Own` relationship) and `d` (Evert Vermithrax, every property).

**Whole variables**: the listed elements with all their properties; the others are matched and filtered but not
returned.

```cypher
MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) RETURN p, d
```

One row with `p` and `d`, no `o`.

```cypher
MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) RETURN o
```

One row with `o` only (on the graph cursors its two ends come back as id-only entities, see below).

**Properties**: only those properties of the element (its id, type and tag always come with it), and OpenSearch
fetches only those fields. The property must exist for that type in the ontology.

```cypher
MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) RETURN d.name
```

One row with `d` only, holding `name` = `Evert Vermithrax`: no `p`, no `o`, none of the dragon's other properties.

**A mix**: whole variables and properties together.

```cypher
MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) RETURN p, d.name
```

One row: `p` with every property, `d` with `name` only, no `o`.

## What is refused

A query with a `RETURN` item or a clause the engine can't run fails with an error instead of being answered with the
item or clause ignored, as 0.13 did silently (KNOWN_ISSUES Q34, Q35). The error code is `Unsupported Cypher RETURN`
or `Unsupported Cypher clause`, and the description says what and ends with what is supported (`Supported: RETURN *,
whole pattern variables (RETURN p, o), properties of pattern variables (RETURN d.name), counts, sums, averages, minimums and
maximums (RETURN p.id, count(*) AS n).`). Over HTTP the status is 400.

| Query | Error description (start) |
|---|---|
| `RETURN d.name AS dragon` | 'd.name AS dragon' is not supported without an aggregate |
| `RETURN DISTINCT d` | RETURN DISTINCT is not supported (the result already has no duplicate rows) |
| `RETURN toUpper(d.name)` | the expression 'toUpper(d.name)' is not supported |
| `RETURN d.nonsense` | 'd.nonsense': the type of 'd' has no property 'nonsense' in the ontology |
| `RETURN zzz` | 'zzz' is not a variable of the MATCH pattern |
| `RETURN d LIMIT 1` | LIMIT is not supported without ORDER BY search.score(n) DESC (it would be ignored) |
| `RETURN d ORDER BY d.name` | this ORDER BY is not supported (it would be ignored) |
| `RETURN d SKIP 1` | SKIP is not supported (it would be ignored) |
| a second `MATCH` | The MATCH clause is not supported: only one MATCH clause is translated |
| `WITH`, `OPTIONAL MATCH`, `UNWIND`, `UNION` | The WITH clause is not supported: only MATCH ... [WHERE ...] RETURN is translated |

Also refused: path variables (`MATCH x = (...) RETURN x`) and `RETURN *` combined with other items. To list several
patterns, separate them with commas inside one `MATCH`. With a [count, sum, avg, min or max](cypher-count.md) in the `RETURN`, `AS`, `ORDER BY`, `SKIP` and
`LIMIT` are accepted.

```cypher
MATCH (d:Dragon) RETURN d.name AS dragon
```

```cypher
MATCH (d:Dragon) RETURN DISTINCT d
```

```cypher
MATCH (d:Dragon) RETURN toUpper(d.name)
```

```cypher
MATCH (d:Dragon) RETURN d.nonsense
```

```cypher
MATCH (d:Dragon) RETURN zzz
```

```cypher
MATCH (d:Dragon) RETURN d LIMIT 1
```

```cypher
MATCH (d:Dragon) RETURN d ORDER BY d.name
```

```cypher
MATCH (d:Dragon) RETURN d SKIP 1
```

```cypher
MATCH (d:Dragon) MATCH (p:Person) RETURN d
```

```cypher
MATCH (d:Dragon) WITH d RETURN d
```

## The top matches by score

The one `ORDER BY` that is accepted puts the best full-text matches first:

```cypher
MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC LIMIT 5
```

Up to five best-scoring guilds, best first (the tutorial data has three guilds that mention the word, so three rows), from one scoring OpenSearch search (checked against OpenSearch's own top
k, in order). The rules:
- the pattern is a single node with at least one `search.*` predicate, joined to its other conditions with `AND`;
- `DESC` only; `LIMIT k` is optional, 1 to 10,000 (without it, the 10,000 best);
- `SKIP`, `ASC`, any other `ORDER BY`, more than one node, and `RETURN search.score(g)` (the score itself) are refused.

```cypher
MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) ASC LIMIT 3
```

```cypher
MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g.name, search.score(g)
```

See [search inside graph queries](https://yang-db.github.io/yang-db/examples/search-tutorial/index.html).

## The shortest path between two nodes

`shortestPath()` returns one shortest path between two anchored nodes (F2.1):

```cypher
MATCH p = shortestPath((a:Person)-[:Know*..4]-(b:Person)) WHERE a.name = 'Braden Heaney' AND b.name = 'Evert Weber' RETURN p
```

The answer is one row, or no rows when there is no path within n hops. The row holds the path's nodes and
relationships, so its length is the number of relationships in it. `RETURN p` and `RETURN *` both return the whole
path; `RETURN a.name, b.name` returns only the listed items. When the end filters match several nodes, the query
returns one shortest path over all the (a, b) pairs, not one per pair. The engine tries 1 hop, then 2, and so on up
to n, and stops at the first length that has a path.

The rules:
- one `MATCH` whose only pattern is the `shortestPath(...)`, with `WHERE` and `RETURN`;
- the length is `*..n` or `*1..n`, with n no higher than the engine maximum: `query.shortestPath.maxHops`, default
  4, allowed 1 to 6;
- both ends have the same label, each has at least one filter (in `WHERE` or inline, `{name: '...'}`), and they are
  different variables;
- exactly one relationship type, joining that label to itself (`Know` between people, `Fire` or `Freeze` between
  dragons), with no relationship variable and no relationship properties;
- `->`, `<-` and `-` all work, and every hop follows the direction you write.

Refused, each with an explicit message:
- `*` anywhere outside `shortestPath(...)` is a general variable-length path: see
  [Variable-length paths](#variable-length-paths) for what runs and what is refused;
- `allShortestPaths(...)`;
- for `shortestPath`: an unbounded length (`*`, `*2..`), a lower bound other than 1, or an n over the maximum;
- a `shortestPath` with other patterns beside it, and `length(p)`, `nodes(p)`, or `p` returned next to other items;
- **the count cursor** (`cursorType=count`): it would count every path of the shortest length between the matching
  ends, not the one shortest path the query returns. Use the paths or csv cursor instead: they return the single
  shortest path (one row, or none when there is no path within n). A count of 1 or 0 for `shortestPath()` may come
  in a later release. The projection cursor is refused too.

What it costs: the engine runs one fixed-length query per length, from 1 hop up to n, one probe per hop count, and stops
at the first length that returns a row. A path of length k costs k probes, and "no path within n" costs n. Each probe
is an ordinary fixed-length query, so a longer rung searches more: it follows k hops from the anchored end, and the
number of walks it can explore grows with the node degree to the power k. That is why the maximum is small (default 4).
The repo has no measured per-length numbers yet; the benchmark harness and `?profile=true` (F3) are where they will
come from.

When a query is refused, `/run` answers **HTTP 400** with the message (from 0.16.0; 0.15.0 answered 500, KNOWN_ISSUES
Q39). Other errors stay 500.

```cypher
MATCH allShortestPaths((a:Person)-[:Know*..3]-(b:Person)) WHERE a.name = 'Braden Heaney' AND b.name = 'Evert Weber' RETURN *
```

## Variable-length paths

`[:T*n..m]` follows a relationship type from n to m hops (F2.2, 0.19.0). The queries below are plain code blocks on
purpose: the page check runs only the `cypher` blocks.

```
MATCH (a:Person)-[:Know*1..3]-(b:Person) WHERE a.name = 'Braden Heaney' RETURN *
MATCH p = (a:Person)-[:Know*..2]->(b:Person) WHERE a.name = 'Braden Heaney' RETURN p
MATCH (a:Person)-[:Know*2]->(b:Person) WHERE a.name = 'Braden Heaney' RETURN b
MATCH (a:Person)-[:Own]->(d:Dragon)-[:Fire*1..2]->(e:Dragon) WHERE a.name = 'Braden Heaney' RETURN *
```

Semantics:
- **All paths.** The answer is every path of n to m relationships from the matching start nodes, not the shortest. A
  node may appear more than once on a path; a relationship may not (a path never uses the same relationship twice).
- **One row per path.** Two paths that use the same relationships in a different order are two rows. An undirected
  `-[:Know*1..3]-` follows each relationship in either direction.
- **Directions.** `->`, `<-` and `-` all work, and every level follows the direction you write.
- **Bounds.** The upper bound is required: `*` and `*n..` are refused. `*m` is exactly m, `*..m` is 1 to m, `*n..m` is n
  to m. A lower bound of 0 is refused. `MATCH p = ...` works for these paths. The upper bound is at most the engine's maximum, `query.variableLength.maxHops`
  (default 5, allowed 1 to 8).
- **Anchored.** At least one node of the pattern needs a label and a filter (in `WHERE` or inline), so the walk
  starts from a bounded set of nodes.
- **One relationship type** for the relationship that has the `*`.
- **The rows.** `RETURN *` and `RETURN p` keep every node and relationship of the path. The elements between the ends
  are tagged by position: `<relTag>_r<i>` for the relationship at level i and `<relTag>_n<i>` for the node it
  reaches (`<relTag>` is the relationship's tag in the query). `RETURN a, b` returns only the listed variables.
- **Cursors.** `paths`, `forwardPaths`, `graph`, `csv` and `count` run. The `count` cursor counts paths (each pattern variable once per
  path), not nodes. The other cursors are refused; the e2e runs `projection`, `subgraph` and `neighbourhood`.
- **Cypher only.** The V1 query language is unchanged.
- **Budgets.** The [traversal budgets](traversal-budgets.md) (`maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `maxPaths`, `timeoutMs`) apply, and `maxPaths` is made for this feature; the
  [cursor by budget table](traversal-budgets.md#budgets-on-a-variable-length-query) says what each cursor answers.

Refused, always HTTP 400 with the message's start (the Docker e2e `variable_length_check` runs each):

| Query form | Message (start or part) |
|---|---|
| `[:Know*]` (no upper bound) | `Variable-length relationships need an upper bound` |
| `[:Know*1..9]` over the maximum | `is over the engine maximum 5 (query.variableLength.maxHops)` (the number is the configured maximum) |
| `[:Know*0..2]` | `Zero-length relationships` |
| `[*1..2]` (no relationship type) | `need exactly one relationship type` |
| no node with a label and a filter | `need a label and a filter on at least one node` |
| the `projection`, `subgraph` or `neighbourhood` cursor | `the projection cursor is not supported with variable-length relationships` (the cursor's name) |

Also refused: a type union `[:A|B*1..2]`, `RETURN r` for the relationship that has the `*`, and path functions such as
`length(p)`.

What it costs: each level reads the relationships of the level before, so the paths a query can hold grow with the node
degree to the power m. `maxPaths`, `maxFrontier`, `maxNodes` and `timeoutMs` stop a query that grows too wide. The cost
on a large graph is not measured: the tutorial's `Know` graph is small.

## What each cursor returns

For `MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p, d.name`:

| Cursor (`cursorType`) | Result |
|---|---|
| default, `paths`, `forwardPaths`, `findPaths`, `inner`, `hierarchyFlatten` | rows with `p` (all properties) and `d` (`name` only); ids, types and tags always; no `o` |
| `graph`, `graphHierarchy`, `projection` | the same elements merged by type and id. A returned relationship (`RETURN o`) brings its unreturned ends as id-only entities, so no edge dangles |
| `csv` | columns follow `RETURN`: `p.id`, `p.<each property>`, `d.name`; an explicit `csvElements` wins |
| `count` | counts the returned elements only (here `Person` and `Dragon`, not `Own`) |

`RETURN *`, V1 and GraphQL are unchanged: GraphQL already fetched and returned only the fields it selected.
