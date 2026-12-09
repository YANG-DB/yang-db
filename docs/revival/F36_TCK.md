# F36.2 design note: translate-only openCypher TCK run (agreed)

Status: **agreed**, 2026-12-07: the user chose all four recommended options in section 7. Week plan task B3a, decision AQ2 (translate-only).
Implementation is B3b (`docker/tck/run_tck.py`), which starts only after this note is agreed.

## 1. What we measure, and what we don't

The runner sends the query of each read-only openCypher TCK scenario to YANG-DB's existing Cypher route, without a
cursor, so nothing executes. It records one of three outcomes:

| Outcome | Meaning |
|---|---|
| `accepted` | The query translates, rewrites and validates: the route returns 201 and no `error`. |
| `refused` | The route answers with an explicit refusal: the error matches the runner's refusal list (`Unsupported Cypher …`, `… is not supported`, the cycle validator of Q6). |
| `error` | Anything else: a parser `SyntaxException` on valid Cypher, a validator message outside the list, an exception class name, HTTP 5xx with no body, a timeout. A crash is always `error`, never `refused`. |

No `CREATE` adapter exists and no graph is loaded (AQ2). The TCK's `Given having executed:` setup steps and its
expected rows are ignored, so the TCK can never yield `wrong`. Result correctness stays with the evidence linked
from each row of [cypher-coverage.yml](../spec/cypher-coverage.yml) and with the e2e oracles.

**The published claim, word for word** (ROADMAP F36.2; the page F36.3, the release notes and the README use this
text and nothing stronger):

> Of the *N* read-only scenarios of the openCypher TCK 2024.3, YANG-DB's Cypher front end accepts *A*, refuses *R*
> with an explicit "unsupported" message and fails unexpectedly on *E* (per feature group below). "Accepted" means
> the query translates and passes validation; it does not mean the query returns the rows the TCK expects.

Never write "passes the TCK", "x% openCypher compliant" or "x% of the TCK" without the word *accepted* and the
sentence after it.

## 2. Which TCK, and how we get it

- **Release:** openCypher **2024.3** (tag `2024.3`, commit `677cbafabb8c3c5eed458fd3b1ec0daec8d67d23`, published
  2026-03-20), the latest. Its 220 `.feature` files under `tck/features/` take 1.8 MB.
- **License:** Apache 2.0, with a `NOTICE` file at the repository root. Either way we take it, we keep the license
  and the NOTICE text next to the files and say where they came from.
- **Recommended: fetch in CI** (decision D1). The Docker e2e job downloads the tag's tarball, checks the commit SHA
  above, and extracts only `tck/features/**/*.feature`, `LICENSE` and `NOTICE` into the job's temp directory. Nothing
  is vendored, so `docker/tck/` holds only the runner, its tests, the TCK ontology and `results.json`. The runner
  only parses the files as text; it never executes anything from them.
- **Alternative: vendor** the read-only `.feature` files under `docker/tck/features/` with `LICENSE` and `NOTICE`
  (about 1.7 MB in the repo, works offline, upgrades are one reviewed diff).

## 3. The read-only subset (counted 2026-12-07)

A scenario is read-only when the query under `When executing query:` contains none of `CREATE`, `MERGE`, `SET`,
`DELETE`, `REMOVE` (setup steps don't count). Outlines are expanded per `Examples` row. Scenarios whose expected
outcome is an error (`Then a SyntaxError … should be raised`) are counted apart: an engine refusing them is the
right answer, so they don't belong in the accepted share (decision D3).

| Group | All | Read-only | of which expect an error | **Measured** (read-only, no error expected) |
|---|---:|---:|---:|---:|
| clauses/call | 52 | 52 | 15 | 37 |
| clauses/create, delete, merge, remove, set | 280 | 0 | 0 | 0 |
| clauses/match | 381 | 380 | 241 | 139 |
| clauses/match-where | 34 | 34 | 2 | 32 |
| clauses/return | 63 | 59 | 8 | 51 |
| clauses/return-orderby | 35 | 35 | 4 | 31 |
| clauses/return-skip-limit | 31 | 31 | 16 | 15 |
| clauses/union | 12 | 12 | 4 | 8 |
| clauses/unwind | 14 | 12 | 0 | 12 |
| clauses/with | 29 | 28 | 4 | 24 |
| clauses/with-orderBy | 292 | 292 | 69 | 223 |
| clauses/with-skip-limit | 9 | 9 | 0 | 9 |
| clauses/with-where | 19 | 19 | 0 | 19 |
| expressions/aggregation | 35 | 35 | 7 | 28 |
| expressions/boolean | 150 | 150 | 118 | 32 |
| expressions/comparison | 72 | 72 | 1 | 71 |
| expressions/conditional | 13 | 13 | 0 | 13 |
| expressions/existentialSubqueries | 10 | 9 | 0 | 9 |
| expressions/graph | 61 | 55 | 17 | 38 |
| expressions/list | 185 | 181 | 59 | 122 |
| expressions/literals | 131 | 131 | 25 | 106 |
| expressions/map | 44 | 44 | 9 | 35 |
| expressions/mathematical | 6 | 6 | 1 | 5 |
| expressions/null | 44 | 44 | 0 | 44 |
| expressions/path | 7 | 7 | 2 | 5 |
| expressions/pattern | 50 | 49 | 18 | 31 |
| expressions/precedence | 121 | 121 | 0 | 121 |
| expressions/quantifier | 604 | 604 | 12 | 592 |
| expressions/string | 32 | 32 | 0 | 32 |
| expressions/temporal | 1004 | 986 | 0 | 986 |
| expressions/typeConversion | 47 | 47 | 22 | 25 |
| useCases (2 groups) | 30 | 30 | 0 | 30 |
| **Total** | **3,897** | **3,579** | **654** | **2,925** |

Two groups dominate: `temporal` (986) and `quantifier` (592) are 54% of the measured scenarios, and most of them are
expression-only queries (`RETURN date(...)`, `RETURN all(x IN ...)`) with no `MATCH`. So the page shows the numbers
**per group**, and the overall figure is printed with that caveat next to it. The write-keyword match is a whole-word,
case-insensitive scan of the query text; B3b's unit tests pin it on a few string-literal cases.

## 4. The route

There is no Cypher-only translate or validate route. The runner uses **`POST /fuse/query/cypher`**
(`QueryControllerRegistrar.java`, handler `postCypher`) with the body `{"query": …, "ontology": "TCK", "name":
"tck-<id>"}` and **no `createCursorRequest`**. Without a cursor request the driver's `create(...)`
(`QueryDriverBase.java`) transforms (Cypher → ASG), rewrites, validates and stores the query resource, and nothing
runs against OpenSearch. On success it answers 201 with a `QueryResourceInfo`; on failure the same object carries
`error` (a `FuseError` with `errorCode` and `errorDescription`). The runner then calls
`DELETE /fuse/query/<id>` so the 3,000 resources don't pile up. (`POST /fuse/query/v1/validate` takes V1 JSON, not
Cypher, so it doesn't fit.)

The runner classifies on `errorDescription`, not on the exception's short message: the spike showed
`getMessage()` gives only the title ("Unsupported Cypher RETURN"), while the description says which item.

**Ontology** (decision D2). The route validates labels, relationship types and properties against the named
ontology (`AsgOntologyEntityValidatorStrategy`, `AsgOntologyRelValidatorStrategy`, the property validators). TCK
queries use their own names (`:A`, `:ADMIN`, `:T`, `n.num`), so against Dragons nearly every `MATCH` scenario would
fail on names, and the numbers would measure the ontology, not the language. Recommended: B3b generates a **TCK
ontology** (`docker/tck/tck-ontology.json`) from the labels, relationship types and property keys that appear in the
read-only queries, and the runner registers it once with `POST /fuse/catalog/ontology`. That is schema, not data:
no `init`, no index, no document. Property types are `string` unless the queries compare the key with a number
(then `int`); B3b's tests pin the generator.

## 5. Output: `docker/tck/results.json`

```json
{
  "claim": "accepted = translates and validates; not a result-correctness claim",
  "tck": {"release": "2024.3", "commit": "677cbafabb8c3c5eed458fd3b1ec0daec8d67d23"},
  "engine": {"version": "0.15.0-SNAPSHOT", "commit": "<git sha>"},
  "route": "POST /fuse/query/cypher (no cursor)",
  "ontology": "TCK",
  "generated": "<ISO-8601 time>",
  "totals":   {"measured": 2925, "accepted": 0, "refused": 0, "error": 0},
  "negative": {"scenarios": 654, "rejected": 0, "accepted": 0},
  "groups": {
    "clauses/match": {"measured": 139, "accepted": 0, "refused": 0, "error": 0,
                      "negative": {"scenarios": 241, "rejected": 0, "accepted": 0}}
  },
  "scenarios": [
    {"id": "clauses/match/Match1.feature:[1]", "row": null, "group": "clauses/match",
     "query": "MATCH (n) RETURN n", "expects_error": false,
     "outcome": "accepted", "http": 201, "reason": "", "ms": 12}
  ]
}
```

- `id` is the feature path plus the scenario's `[n]` number; `row` is the `Examples` row (1-based) for outlines.
- `reason` is the first 200 characters of `errorDescription` (empty when accepted). For `error` the runner also sets
  `"kind": "parse" | "validation" | "crash" | "http"`.
- In `negative`, `rejected` means the route refused or failed, the expected answer; `accepted` there is a finding.
- The file is sorted by `id` so its diffs are reviewable.

Who reads it:
- **C1's yml** (`docs/spec/cypher-coverage.yml`): B3b adds an optional `tck:` list of group names to the rows they
  cover (for example `union` → `[clauses/union]`), and `.github/scripts/cypher_coverage.py` prints those groups'
  `accepted / measured` next to the row. A row's `status` doesn't change automatically: a row marked `supported`
  whose groups show mostly `refused` is a review flag, not an edit.
- **S1 (F36.3, `docs/cypher-compatibility.html`)** reads `totals`, `negative` and `groups`, prints the claim of §1
  above the table, and links each group to its feature files at the pinned commit. The F36.3 gate compares
  `accepted` per group with the committed `results.json` and fails when a group drops.

## 6. Spike: 10 scenarios by hand (2026-12-07)

The Docker stack was **down** (the Docker VM's disk image was not attached, so `:8888` didn't answer), and the
route needs the whole fuse-service, not only a test OpenSearch node. So the spike ran the route's first stage, the
`CypherTranslator`, in a throwaway JUnit test in `fuse-asg` with the Dragons ontology (the same set-up as
`CypherReturnTranslatorTest`; the test was deleted afterwards). Rewrite, validation and planning did not run.

| # | Scenario | Query | Outcome | Message |
|---|---|---|---|---|
| 1 | clauses/match Match1 [1] | `MATCH (n) RETURN n` | accepted | |
| 2 | clauses/match-where MatchWhere1 [1] | `MATCH (a)-[:ADMIN]-(b) WHERE a:A RETURN a.id, b.id` | accepted* | |
| 3 | clauses/with With1 [1] | `MATCH (a:A) WITH a MATCH (a)-->(b) RETURN *` | refused | Unsupported Cypher clause |
| 4 | clauses/unwind Unwind1 [1] | `UNWIND [1, 2, 3] AS x RETURN x` | refused | Unsupported Cypher clause |
| 5 | clauses/union Union1 [1] | `RETURN 1 AS x UNION RETURN 2 AS x` | refused | Unsupported Cypher clause |
| 6 | clauses/return-orderby ReturnOrderBy1 [1] | `UNWIND [true, false] AS bools RETURN bools ORDER BY bools` | refused | Unsupported Cypher clause |
| 7 | expressions/aggregation Aggregation1 [1] | `MATCH (n) RETURN n.name, count(n.num)` | refused | Unsupported Cypher RETURN |
| 8 | expressions/list List1 [1] | `RETURN [1, 2, 3][0] AS value` | refused | Unsupported Cypher RETURN |
| 9 | expressions/string String1 [1] | `RETURN substring('0123456789', 1) AS s` | refused | Unsupported Cypher RETURN |
| 10 | expressions/conditional Conditional1 [1] | `MATCH (a) RETURN coalesce(a.title, a.name)` | refused | Unsupported Cypher RETURN |

All 10 classified without judgement (the risk table in WEEK_PLAN §7 is 7 of 10): 2 accepted, 8 refused, 0
error. \*Scenario 2 is accepted only because the translator doesn't check names; on the route, against Dragons,
the ontology validator would reject `:A` and `:ADMIN`, which is why D2 recommends the TCK ontology. B3b repeats
these 10 on the running stack as its first acceptance check.

## 7. Decisions (agreed 2026-12-07: all recommended)

- **D1. Where the feature files come from.** (a) **Fetch the pinned 2024.3 commit in the CI job** (recommended: no
  third-party files in the repo, the SHA pins the content); (b) vendor the read-only files under
  `docker/tck/features/` with LICENSE and NOTICE.
- **D2. Which ontology the queries are validated against.** (a) **A generated TCK ontology, registered as schema
  only** (recommended); (b) Dragons, accepting that most `MATCH` scenarios fail on names; (c) a code change that
  skips ontology validation for the run (Opus, about +1 u, and the route would no longer be the users' route).
- **D3. Scenarios that expect an error (654).** (a) **Report them apart as `negative`, outside the accepted share**
  (recommended); (b) leave them out entirely.
- **D4. The route.** (a) **The existing `POST /fuse/query/cypher` without a cursor, then `DELETE`**
  (recommended, no engine change); (b) add a `POST /fuse/query/cypher/validate` route that stores nothing (Opus,
  about +1 u, $10).

## 8. B3b estimate

**2.5 u, Sonnet, about $6, 0.8 h** (plan: 2 u, $5). The extra 0.5 u is the TCK ontology generator and its tests
(D2a). It covers `docker/tck/run_tck.py` (Gherkin parsing, outline expansion, the read-only filter, the client,
classification, `results.json`), its unit tests (parsing, classification of accepted / refused / error from sample
responses, a crash is never `refused`), the fetch step and a report-only step in the Docker e2e job, and the first
numbers in ROADMAP F36 and the yml, worded as in §1. With D2b it is 2 u, $5.

Open for B3b to check on the live stack: whether `create(...)` without a cursor needs the ontology's indices for
planning (if so, the note gets a follow-up; `searchPlan` in the request body is the first thing to try), and the per-query time
(about 3,000 calls must fit the e2e job; the spike's translator calls took milliseconds).

## 9. F36.4 backlog from the first run (2026-12-08, internal: these counts stay in `docs/revival/`)

Source: `docker/tck/results.json` (engine at 2159473a9) and `docker/tck/buckets.json`. Counts are read-only scenarios
that expect no error, outside the two out-of-scope groups (`temporal`, `quantifier`; the user confirmed that list),
classified by the **first** refusal message the route gives. "With MATCH" counts the scenarios whose query has a
`MATCH`: the others are expression-only (`RETURN [1,2][0]`, `UNWIND [...] AS x RETURN x`) and say little about what
users run against a graph. Ordered by refused scenarios.

| # | What the route refuses | Refused | With MATCH | Becomes | Note |
|--:|---|---:|---:|---|---|
| 1 | `RETURN` aliases (`AS`), functions, arithmetic, literals, `DISTINCT`, `SKIP` | 457 | 93 | **F39** | `count`/`sum`/`avg` are F18 |
| 2 | `WITH` | 371 | 270 | **F40** | after F39 and F18 |
| 3 | `UNWIND` | 160 | 9 | F44 (decision) | almost all literal lists |
| 4 | `OPTIONAL MATCH` | 80 | 80 | **F41** | |
| 5 | a second `MATCH` | 37 | 37 | **F41** | |
| 6 | `CALL` | 36 | 2 | out-of-scope proposal | procedures |
| 7 | `ORDER BY`, `LIMIT` beyond the scored form | 24 | 24 | F34.4b (exists) | counts added there |
| 8 | `WHERE` forms: `type(r)`, ranges, `NOT` of a group, pattern predicate | 43 | 43 | **F42** | pattern predicate 21, others 22 |
| 9 | variable-length relationships | 21 | 21 | F2.2 (exists) | |
| 10 | cyclic patterns | 14 | 14 | Q6 (exists) | |
| 11 | `UNION` | 8 | 2 | F44 (decision) | |
| 12 | path variable (`RETURN p`, `p = (a)-->(b)`), relationship type union `[:A|B]` | 12 | 12 | **F43** | |

Errors (38 of the read-only run, all `bug` bucket): Q41 untyped relationship 23, Q42 parser 10, Q43 crashes and
validator messages 5 (23 + 10 + 5 = 38). Q44 is the 2 error-expecting scenarios that were accepted (the bug bucket's
other 2 of 40).

**Review of the Q35 bucket (flag, `buckets.json` unchanged).** The bucket maps 656 refusals to Q35 (`WITH` 371,
`UNWIND` 160, `OPTIONAL MATCH` 80, second `MATCH` 37, `UNION` 8), and that is too broad in two ways:
1. **Q35 is fixed.** It is the bug "later clauses were dropped without an error" and the refusal is its fix. The
   refusal is the intended behaviour; the gap is the feature behind it, which has no item. The rows read as
   "known bug open" and they are not.
2. **258 of the 656 have no `MATCH`**: literal-list `UNWIND ... WITH ... ORDER BY` scenarios (`with-orderBy` alone is
   223). They are the same case as the temporal and quantifier groups: queries over literals that users of a graph
   database do not write.
Proposal for the user to decide: map `WITH` to F40, `OPTIONAL MATCH` and `MATCH` to F41, `UNWIND` and `UNION` to
F44, `CALL` to out of scope (after the user agrees); and add a `with MATCH` counter to the report so the share of
graph queries is visible. Not applied here: the bucket list was agreed with the user.

**yml rows flagged: `match-single`, `match-comma`, `match-where` (`supported`).** TCK groups: `clauses/match` 6 of 139
accepted, `match-where` 5 of 32. What the refusals are, in `clauses/match`: second `MATCH` 36, `OPTIONAL MATCH` 32,
variable-length 16, `WITH` 12, path variable 10, cyclic 8, relationship type union 2, aliases 3; errors: untyped
relationship 11 (Q41), other 2. In `match-where`: `WHERE` forms 8, `OPTIONAL MATCH` 7, untyped relationship 6, other
errors 3, cyclic 1, pattern predicate 1, `WITH` 1. So the low acceptance is mostly **other clauses** (own rows:
`match-multi`, `optional-match`, F2.2, Q6), which the rows do not claim. Two parts are about the rows themselves:
Q41 (an untyped relationship in a plain `MATCH`) and the `WHERE` forms (F42). Proposal: (1) keep the three rows
`supported` until Q41 is verified (it may be the TCK ontology); (2) if Q41 is an engine bug, set `match-single` and
`match-comma` to `partial` with the note "typed relationships only"; (3) set `match-where` to `partial` now, with
the note "comparisons, IN, text operators, NOT; no pattern predicates, `type(r)`, `exists {}`" (F42), because its
own group has 8 refusals of the clause's own conditions; (4) split the TCK counts by "own clause" in the report
so a row's `accepted / measured` is not diluted by `WITH` and `UNWIND` scenarios. No yml edit in this PR: a status
change moves the public page, and wants the user's yes.

