# F34.2: Full-text search predicates in Cypher (design note)

Status: **agreed** (2026-12-01): the names, field rules and steps below; decisions [at the end](#decisions-2026-12-01). Roadmap: [ROADMAP.md, Phase 9, F34](ROADMAP.md).
Issue it closes: [KNOWN_ISSUES Q31](KNOWN_ISSUES.md). Prerequisite found while writing it: [Q33](KNOWN_ISSUES.md).
Step IDs are `F34.2a`–`F34.2d`. **F34.2a–c are done** (2026-12-01): Q33 is fixed, so `NOT` works and an unhandled
condition is an error; the four predicates work as designed below, checked against OpenSearch in e2e. F34.2d is done
too: the playground has search queries, and the search page shows each case's Cypher form, run in e2e.

## Goal

Let a Cypher query use OpenSearch's full-text search as a filter at any position in a pattern, the same way it
already uses `CONTAINS` or `=`:

```cypher
MATCH (d:Dragon)<-[:Own]-(p:Person)-[:MemberOf]->(g:Guild)
WHERE search.match(g.description, 'tenetur')
RETURN p, d
```

V1 already has these filters (`match`, `match_phrase`, `query_string`, `fuzzy eq`). F34.1 made them correct, and
the e2e suite checks them against OpenSearch. Cypher has only the string operators (`CONTAINS`, `STARTS WITH`,
`ENDS WITH`, `=~`). Those compare the whole value exactly and are case-sensitive, so they can't search for words.

**Out of scope here:** ordering by relevance (F34.4 with F17, done later for one node, see below), highlighting, searching several fields at once, and
choosing analyzers.

## What the code does today (spike, 2026-12-01)

- **The parser already accepts the syntax.** The openCypher front-end parses `search.match(g.description, 'x')`,
  `search.match_phrase(…)`, bare `match(…)`, a third map argument (`{fuzziness: 2}`), and `search.score(p)` in
  `ORDER BY`. No grammar change is needed.
- **A WHERE expression that no strategy handles is dropped without an error.** `WHERE text.match(p.name, 'abc')`
  turns into a query for every `Person`. The new predicates must not work this way. Q33 covers the general case.
- **`NOT` is dropped for every operator** (`NOT p.name = 'abc'`, `NOT p.age > 3`, `NOT d.name STARTS WITH 'a'`).
  `CypherUtils.reWrite` keeps the `Not` (the DNF rewrite pushes it down to single conditions), but no expression
  strategy accepts a negated condition. This is also Q33. `NOT search.match(…)` depends on fixing it.
- The WHERE strategies are a list of `ExpressionStrategies` in `M1CypherAsgStrategyRegistrar`. Each one checks the
  wrapped openCypher expression type. A function call reaches them as a `FunctionInvocation` with a namespace and
  arguments. `BaseFunctionExpression` exists, but it builds `FunctionEProp` (a `count`/`distinct`-style function
  key), not a filter on a property. The new strategy should build a plain `EProp` on the property, as
  `ContainsExpression` does, so that everything downstream of the ASG (the exact-field rewrite, moving filters to
  redundant fields, `ConversionUtil`, `TextQueryTranslator`) handles it as it handles the V1 operator.
- `ContainsExpression` is registered twice (lines 72–73). It is harmless today, because the second copy adds the
  same filter again, but it should be removed in F34.2a.

## Proposed names

| Cypher | V1 operator | OpenSearch query | Matches |
|---|---|---|---|
| `search.match(x.p, 'tenetur modi')` | `match` | `match` | any of the words, after analysis (lower-cased, tokenised) |
| `search.match_phrase(x.p, 'tenetur velit')` | `match_phrase` | `match_phrase` | the words next to each other, in order |
| `search.query_string(x.p, 'tenetur AND NOT modi')` | `query_string` | `query_string`, `default_field` = p | Lucene query syntax: AND/OR/NOT, `*`, `"…"` |
| `search.fuzzy(x.p, 'teneter')` | `fuzzy eq` | `fuzzy` | a term within edit distance AUTO |
| `NOT search.match(…)` | `not match` | `must_not` + `match` | |
| `NOT search.fuzzy(…)` | `fuzzy ne` | `must_not` + `fuzzy` | |
| `NOT search.match_phrase(…)` | *new* `not match_phrase` | `must_not` + `match_phrase` | the translator already has `UNMATCH_PHRASE` |
| `NOT search.query_string(…)` | *new* `not query_string` | `must_not` + `query_string` | the translator already has `UN_QUERY_STRING` |

F34.4 (done 2026-12-03, scoped): `ORDER BY search.score(n) DESC [LIMIT k]` over a query of one node with a search predicate runs as one scoring search (search predicates in `must`, other conditions in `filter`, sorted by `_score` descending then `_index`, `_id`; size k, at most 10000). `ASC`, `SKIP`, other orderings, several nodes and `RETURN search.score(n)` stay refused; ordering multi-hop patterns and returning the score are left to 7.11e (F34.4b).

### Why these names

1. **They are the names users already know.** Each function has the name of its V1 operator and of the OpenSearch
   query it runs. OpenSearch's own SQL and PPL use the same names for their relevance functions (`match`,
   `match_phrase`, `query_string`). The people YANG-DB is for already use OpenSearch, so there is nothing new to
   learn, and the docs can link to OpenSearch's documentation for what each query does.
2. **The `search.` namespace says what the function does.** It runs an OpenSearch search on the analysed field. The
   string operators (exact, case-sensitive, on the keyword field) don't. The roadmap draft used `text.`, but that
   reads like string helpers: in Neo4j's APOC, `apoc.text.*` are in-memory string functions. A namespace also keeps
   these functions apart from the `MATCH` keyword and from built-in functions that openCypher or GQL may add later.
3. **A predicate, not a procedure.** Neo4j runs full-text search as `CALL db.index.fulltext.queryNodes('idx', 'q')`.
   That call returns a set of nodes. It can't filter the far end of a hop, and it can't be combined with `AND` and
   `OR`. In YANG-DB every text field is already searchable, so there is no index name to pass. A predicate in
   `WHERE` works at any position in a pattern, and that position is the point of F34.

### Alternatives considered

- **`text.match(…)`** (the roadmap draft): see reason 2 above.
- **Bare `match(…)`**, as in OpenSearch SQL. It parses, but `WHERE match(…)` next to a `MATCH` clause is confusing,
  and it leaves no room for the related functions to come (`search.score`).
- **A new operator** (for example `g.description ~ 'tenetur'`): it isn't in the openCypher grammar, so it would
  need parser changes, and it doesn't scale to four kinds of query.

## Arguments

- **First argument:** a property of a node or relationship variable in the pattern (`g.description`, `r.note`). The
  ontology must know the property. A whole variable (`search.match(g, 'x')`, meaning every field) is an error for
  now. Searching several fields is a possible later step (`multi_match`).
- **Second argument:** a string literal.
- **A third argument** (an options map such as `{operator: 'and'}`, `{fuzziness: 1}`, `{minimum_should_match: 2}`)
  is **an error in the first version** (decided: later). Supporting it means `Constraint` has to carry options from the ASG down to
  `TextQueryTranslator`. That is a separate step, worth doing once someone needs it.
- Any other shape (a wrong number of arguments, a non-literal query, an unknown `search.*` name) is an error that
  names the expression and lists the four functions.

## Field rules

- **The search runs on the analysed field, never on the keyword sub-field.** The exact-field rewrite
  (`ExactConstraintTransformationAsgStrategy`) moves only the equality and string operators. The new operators must
  stay out of its list, and a unit test should pin that down.
- **A keyword-only field:** OpenSearch runs `match` on a keyword field as a whole-value term query. That is allowed,
  and the docs will say so. The alternative, an error, would need the field's mapping at translation time, which
  the Cypher translator doesn't have.
- **A filter on the target of a hop** may be moved onto the relationship's redundant field (Q32). This gives the
  same answer only if that field is analysed the same way, as it is in the Dragons mapping (text plus keyword).
  **Decided:** keeping the copy consistent is the mapping author's responsibility. The planner doesn't check it.
  This is documented in
  [IndexProvider.md, Redundancy](../info/components/IndexProvider.md). The e2e cases cover the Dragons layout.

## Combining

- `AND` / `OR`: through the existing DNF rewrite, as for the string operators. Nothing new is needed.
- `NOT`: only after Q33.

## Steps

- **F34.2a: fix Q33.** A WHERE expression that no strategy handles fails the query with a message that names it.
  `NOT` of a single condition becomes the operator's negation where one exists (`=`→`ne`, `>`→`le`,
  `CONTAINS`→`not contains`, `STARTS WITH`→`not starts with`, `ENDS WITH`→`not ends with`, `IN`→`not in set`),
  and is an error where none exists (`=~`: there is no `not like`). Remove the duplicate `ContainsExpression`.
  Translator unit tests cover each case. *(small–medium)*
- **F34.2b: the predicates.** Add a `SearchFunctionExpression` strategy that builds an `EProp`/`RelProp` with the
  V1 operator. Add the `not match_phrase` and `not query_string` operators through `ConversionUtil`, which already
  has the `TextPredicate` negations. Add ASG-shape unit tests for each function, alone, under `NOT`, in `OR`, and on
  a relationship property. *(medium)*
- **F34.2c: e2e.** Extend `text_filter_check` with Cypher cases that mirror the V1 ones: one entity, the source
  of a hop, the target of a hop (through the redundant fields), the far end of a two-hop pattern, `NOT` and `OR`.
  The expected answers come from OpenSearch, as now. *(small)*
- **F34.2d: docs.** Cover the new functions in the PROJECT.md Cypher notes, in `docs/spec` (the string operators
  next to the search predicates, and when to use which), in the site's comparison row, and in the playground
  queries. F34.3 then builds the tutorial on top of this. The AWS guide doesn't change, because these are the query
  types V1 already sends. *(small)*

## Decisions (2026-12-01)

1. **Namespace:** `search.` (not `text.`).
2. **Redundant fields mapped differently from their originals:** the mapping author is responsible, and the planner
   doesn't check. Documented in [IndexProvider.md, Redundancy](../info/components/IndexProvider.md).
3. **Options map:** later, when someone needs it. Until then a third argument is an error.
