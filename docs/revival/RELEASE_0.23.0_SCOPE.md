# Release 0.23.0 scope: business entities and scale (DRAFT)

Status: **prepared 2026-12-31 (release-prep PR; not tagged, not published).** The scope was settled by what merged; the table below is the original draft, with status refreshed. Items marked merged are in the prepared release; the notes are [v0.23.0](../releases/v0.23.0.md). Items and their status come from the
[ROADMAP](ROADMAP.md) and [KNOWN_ISSUES](KNOWN_ISSUES.md).

## Goal

A business entity such as "Session" or "Service" can be kept as an index and queried like any other type (F51.3), standard mappings can be
imported (F48), and answers stay right and fast at scale. **The worst wrong answers without an error are fixed first.**

**How to read the tables.** Size is in units ([scale](agents/EFFICIENCY.md)). Cost is an estimate: from the
[0.20.0 plan](RELEASE_0.20_PLAN.md) or the item's design note where one gives it, else units x $5-6 (Opus, known code) or $3 (Sonnet).
A size marked ~ is this draft's own guess. Cloud bills are **not measured** and not included. **Cloud = yes: each run needs the owner's word.**

## Must have

| Item | Status today | Units | Model | Cost | Depends on | Cloud |
|---|---|---|---|---|---|---|
| The worst bugs, table below, rows 1 to 6 | all fixed (rows 1 to 5 released in 0.22.2; row 6 on `main`) | ~9 | Opus | $45-54 | tests first | no |
| **F51.3** materialized entities | **first slice (#671) and engine slice (#674) merged 2026-12-31**; left: decision 7 (direct relationships), a refresh schedule, a managed-domain permission check; owner decisions 1 to 6 approved | 5 | Opus | $37-75 | design note; F38 spike | no (a managed-domain check is open) |
| **F48** R2RML/RML import, RDF export | **first slice merged 2026-12-31 (#672)**: import route, N-Triples page format; left: source IRIs (owner decision), R2RML export, Turtle | 3 | Opus import, Sonnet export | $12-25 | a written subset of R2RML; shares RDF code with F45 (not built) | no |
| Release work | - | 2 | Sonnet | ~$6 | all of the above | no |

**Total: about 19 units, about $100-160.** Reason for the line: it is the smallest set that starts the theme and removes the worst known silent errors. Rows 7 and 8 are silent too, but need an unusual mapping or a configuration we don't ship.

## Should have, in this order

| Item | Status today | Units | Model | Cost | Depends on | Cloud |
|---|---|---|---|---|---|---|
| Aggregation benchmark at 10M, then 100M (AWS); 1M, then 10M (Google Cloud) | harness built; only AWS 1M has run | not estimated | Sonnet, Haiku watches | not estimated | hop cases are skipped at 100M; 100M loaded rows plus 100M benchmark rows don't fit the default Google Cloud disk | **yes** |
| **F35.3b** 8-check AWS verification | all 8 "not run"; keep sticky sessions until then | not estimated | Sonnet, Haiku watches | not estimated | two Fargate tasks behind a balancer | **yes** |
| **F18** pushdown for hops with derived ends | **merged 2026-12-31 (#673, #675)**; speed not measured | 3 | Opus | $15-18 | 0.22 slices (done) | no |
| **F39** `RETURN` expressions | not built | 3 | Opus | $15-18 | design note; after the F18 pushdown | no |
| **Q115** decimal `sum` / `avg` in OpenSearch | **merged 2026-12-31 (#681)**; speed not measured | ~2 | Opus | $10-12 | question 3 | no (a measurement: yes) |
| **OpenTelemetry** step 1 | not built | 3 | Opus | $22-45 | new dependency; agent or SDK is open | no |
| **F49** constraints for the planner | not built; changes plans | 5 | Opus | $37-75 | design note | no |
| Join transfer, step 0: measure | not run | 3 | Sonnet; Opus reads | $15-18 | none | no |
| Smaller bugs: table below, rows 7 to 12 | done in the prepared release (Q110 removed; Q113 to Q116, Q118 fixed; Q117 partly) | ~5 | Opus 3, Sonnet 2 | $21-24 | none | no |

Reason: useful, but the release stands without them. The cloud checks come first because they are mostly built and test what is already released.

**Cypher candidates, no commitment.** The ranked list of missing read-only Cypher is in [CYPHER_GAPS_PLAN](CYPHER_GAPS_PLAN.md), and most of it is proposed for the next
release, [0.24.0](RELEASE_0.24.0_SCOPE.md). For 0.23.0 it suggests one small bug, **Q119**: a `WHERE` value that isn't a literal, such as `$x`, was read as text without an error; **fixed 2026-12-30 (#667)**, such queries are now refused. Q120 (a new query took another caller's id with auth on) is **fixed (#668)**: 409.

## Later

| Item | Status today | Units | Model | Cost | Depends on | Cloud |
|---|---|---|---|---|---|---|
| Split projection across engines | designed; row order A decided (#632); not built | 10 | Opus | $80-140 | re-estimate: the first run is done and favours one index with several shards | **yes** |
| Terraform part 2 | part 1 merged, never applied | 3 | Sonnet | $7-14 | none to write | **yes** to apply |
| The 1 TB run | sized, not run | 2 (agent side) | Sonnet, Haiku watches | ~$6 | Terraform part 2; [sizing questions](../benchmarks/SIZING_1TB.md) | **yes** |
| Join transfer, steps 1 to 4 | research only | 5, 1, 8, 5 | Opus | $25-50, $5-6, $40-80, $25-50 | step 0's result; owner's approval | no |
| **F56** sketches | idea | 3 | Opus | not estimated | design note; new dependency | no |
| Google Cloud / EKS [parity gaps](../benchmarks/CLOUD_BENCHMARK_SPEC.md) G1-G10 | G4 built, not run; the rest open | G1, G6, G8, G9: 1 each; G2, G3, G7, G10: 3 each; G5: 8 | Sonnet | not estimated | G5 before G6 | **yes** to run |

Reason: the largest cost and cloud time, and most wait for a measurement or a decision.

## Bugs, ranked by how wrong the data can get

"Reproduced" means someone saw it happen; "code" means it was only read.

| # | Bug | Effect | Evidence | Units |
|---|---|---|---|---|
| 1 | Q90 range and prefix filters on `id` | the query failed | **fixed 2026-12-30** | ~2 |
| 2 | Q109 ids shared across types | wrong rows in saved projections | reproduced by tests, **fixed** 2026-12-30 | ~2 |
| 3 | Q112 failed read during a CSV load | copied fields missing, later filters miss rows | code; **fixed** 2026-12-30 | ~1 |
| 4 | Q108 ISO dates with a zone | stored an hour off outside UTC | reproduced by a test, **fixed** 2026-12-30 | ~1 |
| 5 | Q82 parallel Cypher requests | errors, and wrong answers without an error | **fixed** 2026-12-30, with tests | done |
| 6 | Q111 dashboard count | a failed type shows no number | code; **fixed** 2026-12-30 (#658) | ~1 |
| 7 | Q114 `float` in the ontology, `double` in the index | sums differ from the 8th digit | reproduced by a test, **fixed** 2026-12-31 (#680) | ~1 |
| 8 | Q110 promise controller | failed search looks empty; no shipped configuration | decided: deleted (see Release notes: removed) | ~0 |
| 9 | Q113 `SnifferFuseClient` | stops finding engines after one error | reproduced by tests, **fixed** 2026-12-31 (#680) | ~1 |
| 10 | Q116 direct scripts | a test can be wrong about its expected value | code; **fixed** 2026-12-31 (#679) | ~1 |
| 11 | Q117 Google Cloud harness | long wait, leftover file; 100M cause unknown | one part run, the rest code; **partly fixed** 2026-12-31 (#679), the two causes stay open | ~1 |
| 12 | Q118 test gap | none today | code; **fixed** 2026-12-31 (#679) | in row 11 |
| - | Q115 decimal `sum` / `avg` | right but slow | code; decimals not measured; **fixed** 2026-12-31 (#681) | see above |

**Not ranked here, older and still open:** Q94 (`mapping/register` says "registered" when the ontology was not written) and the SPARQL part of Q36 (goes with F45, which isn't in this draft).

Q88 is fixed for saved queries and cursors (0.21.0). KNOWN_ISSUES doesn't say what remains, while the ROADMAP still lists it as open: close it, or name the rest.

## Questions for the owner

1. **Cut line:** is "silent errors, F51.3 and F48" the right must-have, or is F49 or OpenTelemetry worth more than F48? Should Q94, Q36 or F45 (SPARQL) come in?
2. **Cloud runs:** which are approved: aggregations at 10M / 100M on AWS, at 1M / 10M on Google Cloud, the 8-check verification? Each needs your word and its own estimate.
3. **Q115:** may OpenSearch add decimals if the docs say the last digits can differ? For everyone, or opt-in? Answered: yes, with the caveat in the docs; built for everyone, see Release notes: changed.
4. **Q110:** answered: delete them (nobody known uses them); done.
5. **Q108 and Q90:** if Q108's test shows wrong stored dates, or Q90 is easy to fix, do they go out earlier as 0.22.2? Answered: both were released in 0.22.2 (2026-12-31).
6. **Size:** is a must-have of about 19 units fine, and is there a target date or a budget cap?
7. **1 TB run:** does it stay after 0.23.0?

## In 0.23.0 (merged on `main` after 0.22.2, 2026-12-31)

Q111, Q119, Q120 and Q129 fixed (Q82, Q90, Q108, Q109 and Q112 are on main too and were released in 0.22.2); Q110 removed; F48 first slice (#672); F51.3 first slice (#671) and engine slice (#674); F18 slice 4 (#673, #675, with Q131 and Q133 fixed). Follow-ups filed: Q121 to Q128 (#670), Q130, Q135 to Q137, Q150, Q152, Q153. Also fixed since: Q113 and Q114 (#680), Q115 (#681), Q116 to Q118 (#679), Q132, Q134 and Q151 (#682), Q170 (#678). Q150 ships open by the owner's decision. Not built: F49, F39, OpenTelemetry, Terraform part 2, the 1 TB run, the cloud checks. SPARQL (F45) has its own release, [0.25.0](RELEASE_0.25.0_SCOPE.md).

## Release notes: changed (final text in [v0.23.0](../releases/v0.23.0.md))

- **`sum` and `avg` of decimals are computed by OpenSearch** (KNOWN_ISSUES Q115), like those of whole numbers; before, the engine read every match. **The last digits can differ** from exact decimal arithmetic, from 0.22's answer and between two runs. Don't compare them with `=`; for money, store whole cents in a `long`. If the numbers nearly cancel out, the engine still adds them itself. Speed for decimals: not measured.

## Release notes: removed (final text in [v0.23.0](../releases/v0.23.0.md))

- **The "promise" controllers** (KNOWN_ISSUES Q110) are removed: `PromiseElementVertexController`, `PromiseElementEdgeController`, `PromiseVertexController` and `PromiseVertexFilterController`, with the appenders, contexts and converters only they used, the `promise` `M1ElasticUniGraphProvider` that wired them, and their tests. `PromiseVertexController` turned any failed search into an empty answer.
- **Nothing shipped used them.** No distribution or example configuration named the `promise` provider; only two test configurations did (`application.engine2.dev.conf`, `application.engine2.dev.M2.conf` in `fuse-service/src/test/conf`), which are removed too. The standard path (`discrete`) is unchanged.
- **If you used them:** a configuration with `<assembly>.unigraph_provider` (for example `Dragons.unigraph_provider`) = `com.yangdb.fuse.executor.ontology.promise.M1ElasticUniGraphProvider` no longer starts. Switch it to `com.yangdb.fuse.executor.ontology.discrete.M1ElasticUniGraphProvider` (and the `discrete` plan translator), or stay on 0.22.x.
