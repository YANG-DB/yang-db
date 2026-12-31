# Release 0.25.0 scope: SPARQL (DRAFT)

Status: **draft, 2026-12-31, for the owner to approve. Nothing here is built or started; no date and no budget is set.**
**Owner decision 2026-12-31:** SPARQL gets a release of its own, **0.25.0**, after 0.24.0 ([Cypher backfill](RELEASE_0.24.0_SCOPE.md)).
The item is F45 in the [ROADMAP](ROADMAP.md). Sizes and costs below are the lead's guesses, marked `~`; nothing was measured.

## Goal

A SPARQL client or editor can send a read query to YANG-DB and get a right answer, or a clear refusal, and **no query returns a wrong answer
without an error**. Read-only: SPARQL Update stays out (F6).

**How to read the tables.** Size is in units ([scale](agents/EFFICIENCY.md)). A `~` marks a guess. No slice needs a cloud run to be built.

## What SPARQL is today (checked in the code and docs, 2026-12-31)

- **A translator** in `fuse-asg/.../translator/sparql` that turns a SPARQL query into the same plan as Cypher and V1. It has classes for
  projection, filter, union, joins and property paths; the union and path ones are marked todo in the code. Whether each answers right is **not measured**.
  Nothing in it handles `OPTIONAL`, `ORDER BY`, `LIMIT`, `DISTINCT` or `GROUP BY`, and nothing refuses them, so they may be dropped without an error (a hypothesis for S1, read from the code only).
- **Routes:** `POST /fuse/query/sparql` (create) and `GET` or `POST /fuse/query/sparql/run`. They return YANG-DB's own result formats, not the
  W3C SPARQL result formats.
- **Tests:** one class, `SparqlSimpleSelectQueryTranslatorTest`: 24 tests, 19 of them ignored ([IGNORED_TESTS](IGNORED_TESTS.md)). They check the
  translation; none runs a query against an engine. The six files `q1` to `q6` in `fuse-asg/src/test/resources/sparql` are used by no test.
- **No coverage table exists** for SPARQL (the Cypher one is [cypher-coverage.yml](../spec/cypher-coverage.yml)).
- **Q36, SPARQL projection bullet: open.** Every SPARQL query has no projected fields ([KNOWN_ISSUES](KNOWN_ISSUES.md) Q36).
- **F45 is not built.** F48 (R2RML/RML import, N-Triples export of one page) is merged and shares RDF code with F45.

## Slices, in this order

| Slice | What | Status today | Units | Model | Depends on |
|---|---|---|---|---|---|
| **S1** SPARQL coverage check | A measured query set run through the translator, the same method as [CYPHER_GAPS_PLAN](CYPHER_GAPS_PLAN.md) and the [Cypher compatibility page](../cypher-compatibility.html). It says what works, what is refused, and what answers wrongly. | not built | ~2 | Sonnet | none |
| **S2** Fix Q36 and any silent wrong answer S1 finds | Projection runs after the pattern, keeps the selected variables, maps a selected property variable to its tag. Every form S1 finds answering wrongly is fixed or refused here. Tests first. | Q36 open | - | Opus | S1 |
| **S3** Ranked gap plan | What S1 found, ranked by risk of a wrong answer and by how often tools use it, with units. Replaces S4 to S6 below if it disagrees. | - | - | Opus | S1, S2 |
| **S4** `CONSTRUCT` and `ASK` | A graph of triples, and a yes or no. Shares RDF code with F48. | not built | - | Opus | S2 |
| **S5** SPARQL 1.1 Protocol endpoint | One endpoint that follows the W3C protocol: content negotiation and the standard result formats (JSON, XML, CSV and TSV for `SELECT`, JSON and XML for `ASK`; N-Triples and Turtle for `CONSTRUCT`). | not built | - | Opus | S4 |
| **S6** `FILTER`, `OPTIONAL`, `UNION`, `ORDER BY`, aggregates | The refused ones, built in the order S3 sets. | per S1 | - | Opus | S3 |
| **S7** Release work | Poms, notes, compatibility page, tutorial and MCP guide. | - | - | Sonnet | all |

**My guess for all of F45: ~8 to 12 units, ~$45-70, mostly Opus. S1 is about ~2 units of Sonnet.**

**The rule for the page.** Like the [Cypher page](../cypher-compatibility.html), the SPARQL page lists each feature as supported, partial or refused, with a linked test, and publishes no pass rate or counts.
A SPARQL row is not "supported" without a test that compares the rows with what is stored in OpenSearch, not with the engine's own output.

## Main risks

- **Wrong answers without an error.** Most of its tests are ignored, and the rest check the plan, not the rows. S1 may find several. They are fixed or refused before any new feature (S2 before S4).
- **Names.** F48 keeps the short name of a class (`Employee`); SPARQL needs the whole IRI ([F48 note](F48_R2RML_SUBSET.md)). A protocol endpoint has to settle that, and it may be a breaking change.
- **Size.** ~8 to 12 units is a guess made before S1. If S1 shows a large share of its query set answering wrongly, S6 grows and 0.25.0 may need splitting.

## Questions for the owner

1. **One release or two?** Is one SPARQL release enough (S1 to S7), or split: 0.25.0 = S1 to S3 and the fixes (a table and right answers), and the next = S4 to S6 (`CONSTRUCT`, `ASK`, the protocol endpoint)?
2. **Cut line:** if split is not chosen, is the protocol endpoint (S5) must-have, or does it follow 0.25.0?
3. **Names:** SPARQL needs full IRIs where the mapping import keeps short names. Accept a change in how SPARQL names classes and properties, if S1 shows it is needed?

## Release notes (draft, to be completed at S7)

- SPARQL `SELECT` queries return their projected fields (Q36). **Changes the `csv` columns** of SPARQL queries: say so in the notes.
- A SPARQL coverage page lists what works, what is refused and what was found to answer wrongly.
- Queries that answered wrongly and now are refused, if S1 finds any, are listed by name.
