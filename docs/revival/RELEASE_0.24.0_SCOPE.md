# Release 0.24.0 scope: Cypher operations backfill (DRAFT)

Status: **draft, 2026-12-30, for the owner to approve. Nothing here is decided, built or started; no date and no budget is set.**
**The version number is a default the owner can change:** 0.23.0 keeps [business entities and bug fixes](RELEASE_0.23.0_SCOPE.md), and this
is the next release after it. Details of every item: [CYPHER_GAPS_PLAN](CYPHER_GAPS_PLAN.md).
**SPARQL (F45) is not in this release:** the owner decided on 2026-12-31 that it gets its own, [0.25.0](RELEASE_0.25.0_SCOPE.md).

## Goal

The read queries people and agents write every day run, or are refused with a clear message, and **none returns a wrong answer without
an error**. Read-only: `CREATE`, `MERGE`, `SET` and `DELETE` stay out (F6).

**How to read the tables.** Size is in units ([scale](agents/EFFICIENCY.md)). Cost is an estimate: units x $5-6 (Opus, known code), up to $10 for new
territory, or $3 (Sonnet). A size marked ~ is this draft's own guess. No item needs a cloud run to be built. "Plan" is the item's number in the plan.

## Must have, in this order

| Item | Plan | Status today | Units | Model | Cost | Depends on | Cloud |
|---|--:|---|---|---|---|---|---|
| **Q119** refuse `WHERE` values that aren't literals | 1 | fixed 2026-12-30 | ~1 | Opus | $5-6 | drop here if it ships in 0.23.0 | no |
| **Parameters** `$x` in `WHERE`, property maps, `IN`, `LIMIT` | 2 | only `knn()` reads them | ~2 | Opus | $10-12 | Q119 | no |
| **F39** `RETURN` aliases, `DISTINCT`, then expressions | 4 | refused | 3 | Opus | $15-18 | design note; drop here if it ships in 0.23.0 | no |
| **F34.4b** `ORDER BY`, `SKIP`, `LIMIT` on properties | 3 | refused without an aggregate | ~4 | Opus | $20-24 | F39 aliases | no |
| **F42** `IS NULL`, `XOR`, ranges, `type(r)`, `p.x = q.y`, pattern conditions | 5 | refused | 3 | Opus | $15-18 | Q119 | no |
| **F43** type union `[:A\|B]`, `RETURN p`, `length(p)` | 6 | refused | 2 | Opus | $10-12 | none | no |
| **Cypher e2e and regression suite** | - | not built as one suite | ~2 | Sonnet | ~$6 | grows with each item | no |
| **Compatibility page upkeep** | - | corrected 2026-12-30 | ~1 | Sonnet | ~$3 | each item | no |
| Release work | - | - | 2 | Sonnet | ~$6 | all of the above | no |

**Total: about 20 units, about $90-105.** Reason for the line: these are the forms of an ordinary one-`MATCH` query, and none needs a new kind of plan.

**The suite.** For each new feature: Docker e2e cases whose expected rows are computed from what is stored in OpenSearch, not from the engine; one case per
refusal that stays; nulls, ties, paging and a traversal cut by a budget; and the existing Cypher cases, unchanged. A feature isn't done without them.

**The page.** Each PR changes its row in `cypher-coverage.yml` with a linked test and regenerates the page. The release re-runs the openCypher TCK check, checks
Q41 (untyped relationships) on Dragons, and updates the Cypher tutorials and the MCP guide.

## Should have, in this order

| Item | Plan | Status today | Units | Model | Cost | Depends on | Cloud |
|---|--:|---|---|---|---|---|---|
| **F41** a second `MATCH` | 7a | refused | ~2 | Opus | $10-20 | design note | no |
| **F40, first slice** filter groups with `WITH ... WHERE` | 8 | refused | ~3 | Opus | $15-30 | F40 design note; F39 aliases | no |
| **F41** `OPTIONAL MATCH` | 7b | refused; V1 has an optional part | ~3 | Opus | $15-30 | design note | no |
| **Q6** loops such as `(a)-->(b)-->(a)` | 9 | refused | ~5 | Opus | $25-50 | design note; helped by F49 | no |
| **F2.2, later phase** `*0..`, type unions, aggregates over paths | 10 | refused | ~3 | Opus | $15-18 | F43 | no |
| **F18** pushdown for hops with derived ends | - | not built | 3 | Opus | $15-18 | drop here if it ships in 0.23.0 | no (a measurement: yes) |

**About 19 units, about $95-166.** Reason: valuable, but the first four change how a query is planned, and the most likely mistake is a wrong answer.

## Later

| Item | Plan | Units | Why later |
|---|--:|---|---|
| **F40** general `WITH` | 11 | 8 for all of F40 | the largest item; needs the ones above |
| **F44** `UNION` | 12 | ~2 | two queries do the same today |
| `collect`, percentiles, whole nodes as grouping keys | 13 | ~2 | the client can do it |
| **F44** `UNWIND`, `CALL` | - | - | proposed as out of scope |
| **F6** write clauses | - | - | a separate decision |

## Main risks

- **New answers that are wrong without an error.** Ordering with missing values, a second `MATCH` rewritten as a comma, and `OPTIONAL MATCH` with `count` are the likely ones. Tests first, then an oracle.
- **Queries that used to answer are refused** now that Q119 is fixed. They gave wrong answers, but a client may notice: it needs a release note.
- **Speed.** Ordering over hops reads every row. Budgets apply, and the answer must say when it is partial. Not measured.

## Questions for the owner

1. **Version:** is 0.24.0 right, or should this be 1.0.0, or come before the business entities of 0.23.0?
2. **Q119:** fix it in 0.23.0, with the other silent errors (recommended), or here?
3. **F39 and the F18 pushdown** are should-have in the 0.23.0 draft: leave them there or move them here (recommended for F39)? Today the ROADMAP puts the pushdown before F39; this draft reverses that.
4. **Cut line:** should a second `MATCH` or filtering groups be must-have? Agents often write both. A second `MATCH` adds ~2 units, filtering groups ~3.
5. **Loops:** is fraud a main use case for this release? If so, loops move up, at about 5 units and the highest risk.
6. **`(n:A:B)`** matches any of the labels; openCypher means all. Keep it, or change it (a breaking change)?
7. **`CALL` and `UNWIND`:** confirm out of scope (F44)?
