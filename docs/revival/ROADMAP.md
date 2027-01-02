# YANG-DB Revival Roadmap

Living plan for bringing YANG-DB back to a maintained, promotable state. Update the checklists as work lands.
**Standing rule:** every merged PR updates this file and the site's roadmap table ("Where the project is heading",
[docs/index.html#roadmap](../index.html)) in the same PR: tick what it finished, move items between Done / Next /
Ideas, and add what it found.
Bugs referenced by ID (e.g. `L1`, `Q2`) are described in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).
Choices still to make: [OPEN_QUESTIONS.md](OPEN_QUESTIONS.md). Live progress and blockers of the running work: [STATUS.md](STATUS.md). Resume points per agent: [agents/](agents/README.md).

## Goals
1. Simpler to test-drive
2. Simpler to maintain
3. Smaller code footprint
4. Focused tests that don't depend on brittle static fixtures
5. Extensible by outside contributors

## Working principles
- **Modularize, don't rewrite.** Extract what doesn't belong in core, consolidate duplicates, formalize existing seams.
- **Stable before push.** A batch of work is pushed only when the definition of "stable" below holds.
- **Fix-on-sight is scoped.** Pre-existing breakage unrelated to the current task is flagged (`@Ignore` + comment, or an entry in KNOWN_ISSUES) rather than fixed inline.
- **Verify against stored data.** Query expectations are computed from what is actually in OpenSearch, not from source CSVs (the loader has corrupted data before).

## Definition of "stable"
1. `mvn clean test` passes **with the integration suites actually running** (non-zero test counts for the `*IT` classes — a suite that crashes in setup currently reports 0 tests and `BUILD SUCCESS`, see `T1`).
2. Every example query in the docs returns the correct result against the Docker quickstart stack loaded with the tutorial data (end-to-end doc-query suite, `S13`).

## Phase 0 — Quick wins ✅ (done 2026-11-20)
- [x] Onboarding aligned on OpenSearch 1.3.0; official images; healthcheck-gated startup
- [x] Legacy Elasticsearch 6.5.4 compose files and scripts removed; manual install guide marked legacy
- [x] Project README in [PROJECT.md](https://github.com/YANG-DB/yang-db/blob/main/PROJECT.md) (root `README.MD` is the maintainer's GitHub profile page and must stay)
- [x] `dev-opensearch` renamed to `main` (default branch)
- [x] Quickstart verified end-to-end with Docker

## Workstream — Stabilize ✅ done 2026-11-20 (full build 1,123 tests green, e2e doc-query suite 21/21)
Loader
- [x] `L1` relation endpoint types rewritten — fixed in `CSVTransformer`, test `CSVTransformerTest#testRelationKeepsSourceTypeWhenPairsShareDestination`
- [x] `L2` pre-1970 epoch-millis dates dropped — fixed in `DataLoaderUtils`, test `DataLoaderUtilsTest`
- [x] `L3` `INSERT` silently overwrites — fixed in `LoadUtils` and both loaders, IT `IndexProviderBasedCSVLoaderIT#testInsertDoesNotOverwriteButUpsertDoes`
- [x] `L4` time-partition buckets — numeric range buckets (inclusive upper bounds) across loader, query and stats, out-of-range dates fail loudly (`TimeSeriesBuckets`)

Test infrastructure
- [x] `T1` integration suite crashed when an OpenSearch was already running locally, and the build reported false green

Query engine
- [x] `Q1` undirected pattern `-[r]-` executes as `->`
- [x] `Q2` relationship endpoint type ignored (horses returned as dragons)
- [x] `Q3` edge whose endpoints share an id is dropped
- [x] `Q4` relationship ids concatenated without a delimiter; per-pair collapse even without `distinct`
- [x] `Q5` (label union rejected explicitly; untyped match fixed) untyped `match (p)` returns nothing; label union `(p:A | B)` is a syntax error — fix or document as unsupported
- [x] `A1` API renders Java `toString()` unless `Accept: application/json`

Tutorial data & docs
- [x] `D1` tutorial CSV defects (header/row mismatches, header typo, duplicate edge ids)
- [x] `D2` doc examples and claims that don't match reality (label union → `WHERE … OR …`, count semantics, cyclic example replaced)
- [x] `D3` dangling ids in tutorial relationship data — count examples rewritten to use `Know`
- [x] `Q6` cycle-closing pattern → explicit "Cyclic patterns are not supported" error, documented
- [x] `Q7` count filter returned nothing (planner reversed the counted relation)
- [x] `Q8` `WHERE p:A OR p:B` on an untyped node crashed
- [x] `A2` whole-file load failure easy to misread (fixed in bug-fix round 2)

Verification
- [x] `S13` end-to-end doc-query suite committed (`docker/e2e/`) and **passing**: run 4 (2026-11-20), all 21 checks
      on a freshly rebuilt image. `verify_and_mark.sh` publishes the result as the GitHub commit status `e2e/docker`.
- [x] `S14` full `mvn clean test` green with ITs running (1,120 tests, 0 failures) → batch pushed 2026-11-20 at
      the maintainer's request, before e2e run 3

### Parallel execution plan for the Stabilize workstream
The work splits into streams that touch different modules, so it can run as several agents, each in its own git
worktree. It can't be fully parallel: everyone needs a trustworthy test signal first, the embedded test node has fixed
ports, and the traversal-identity bugs share code and must stay together.

**Stage 0 — foundation (serial, lead)** ✅ done 2026-11-20 — full `mvn clean test`: 1,064 tests, 0 failures, ITs running
- [x] `T1` fix the reuse-running-cluster crash and make suite setup failures fail the build
- [x] Make the embedded test node's ports and data directory configurable (`fuse.test.http.port`, `fuse.test.transport.port`, `fuse.test.data.dir`; defaults 9200 / 9300 / `target/es`)
- [x] Run `L3`'s IT, commit `L3`

**Stage 1 — parallel streams (one agent per stream, separate worktrees)** ✅ done 2026-11-20 (streams A–E; E added for L4)

| Stream | Scope | Modules | Test ports | Notes |
|---|---|---|---|---|
| A — Cypher translator | `Q1` undirected, `Q5` untyped node / label union | `fuse-asg` | none (unit tests) | Decides whether `Q5` is fixed or documented as unsupported; reports the decision for stream D |
| B — Traversal identity | `Q2` endpoint type, `Q3` same-id drop, `Q4` relationship ids | `fuse-dv-unipop`, `fuse-dv-gta`, `fuse-dv-core` cursors | 9210 / 9310 | Critical path: largest and least certain; likely one shared root cause (identity by id only) |
| C — Service & loader | `A1` JSON-by-default rendering, `L4` partition buckets | `fuse-service`, `fuse-dv-core` load | 9220 / 9320 | Starts after `L3` is committed (shares `LoadUtils`) |
| D — Data, docs & e2e | `D1` CSV fixes, `S13` e2e suite in repo, engine-independent parts of `D2` | `docs/`, `docker/` | Docker stack (exclusive) | Queries.md updates wait for stream A's `Q5` decision |

**Stage 2 — integration (serial, lead)**
- [x] Merge streams one at a time (rebase on `main`, full `mvn clean test` with ITs running after each)
- [x] Rebuild the Docker image, run the e2e suite (`S13`) against freshly loaded tutorial data (run 4: all pass)
- [x] Finish engine-dependent `D2` docs, tick this checklist, push the batch (`S14`)

**Rules for agents**
- Work only in your own worktree and modules; don't edit ROADMAP.md / KNOWN_ISSUES.md (the lead updates them from reports).
- Every fix starts with a test that fails for the right reason; one commit per issue ID.
- Run module tests offline without installing (`mvn -o test -pl <module> -am`) so the shared `~/.m2` isn't written concurrently; pass your assigned test ports and a private data dir, e.g.
  `-Dfuse.test.http.port=9210 -Dfuse.test.transport.port=9310 -Dfuse.test.data.dir=/tmp/yangdb-es-B`.
- Never run ITs on the default ports while the Docker stack is up: the suite then *reuses* that cluster and resets its indices, wiping the demo data.
- `fuse-dv-stat` tests read port 9300 from config files, so they only run in Stage 2 (default ports, Docker stopped).
- "Done" = module tests green **with non-zero IT counts**, plus a short report: what changed, root cause, anything found out of scope.

**Expected gain:** stream B sets the pace; running A, C and D alongside it saves roughly their combined duration
(a large share of the workstream's wall-clock time), at the cost of several agents' worth of tokens and a serial
merge step. Beyond these four streams, more agents would mostly add merge conflicts.

## Phase 1 — Shrink the footprint ✅ done 2026-11-20 (PR #160, merged)
- [x] `fuse-domain` was already outside the default build (only `-P dragons-assembly` built it). Restructured, as
      the maintainer chose (in-repo examples, retire sys-tests):
  - `fuse-domain-dragons-assembly` → `distribution/` (it builds the quickstart image; artifactId unchanged)
  - `fuse-domain-dragons-ext` and `-datagen` → `examples/dragons/{ext,datagen}` (new aggregator `examples/pom.xml`,
    profile `examples`; artifactIds unchanged so IDE run configs keep working)
  - `fuse-domain-dragons-test` (`dragons-sys-test`, 19.4K LOC, 322/418 failing, not in CI) **retired**: deleted, kept in
    git history; the `docker/e2e` suite covers the same scenario and passes

### Follow-up — Dragons playground ✅ done 2026-11-20 (PR #161, merged)
- [x] `/dragons/swagger`: Swagger UI 5 page with every tutorial query as a named example, plus a one-click
      `POST /fuse/dragons/tutorial/load`. Its spec is the e2e suite's query list.
- [x] Tutorial main page `docs/tutorial/sample/dragons/README.md` (Docker setup through queries); the wiki links it

## Phase 2 — One source of truth for test fixtures ✅ done 2026-11-20 (PR #162, merged)
Phase 1 had already removed most of the copies this phase targeted (they lived in the retired sys-test module).
Scope chosen by the maintainer:
- [x] Remove dead fixtures. `fuse-test-framework/src/test/resources` (`dragons/`, `dragons_dual/`, `IndexDocs`,
      `schema`, `dragon_mapping.json`, 10 MB) can never be read: the module has no tests and publishes no test-jar.
      Also `dragons_mock.csv` (shipped in fuse-dv-stat's jar, unused) and a dead staging config. −52K lines.
- [x] fuse-dv-core's tests use the **shipped** `distribution/.../Dragons.json` through a Maven `testResource`
      (same classpath path, `schema/Dragons.json`) instead of keeping an identical copy.
- Deliberately kept:
  - the older lowercase Dragons test ontology (fuse-asg `Dragons_Ontology.json`, fuse-service `ontology/Dragons.json`),
    which 18 Cypher tests are written against. Migrating it fits Phase 3.
  - fuse-asg's generic `mapping/Dragons.json`
  - fuse-model's golden expected-output JSONs
  - fuse-dv-core's deliberate index-provider variants (Embedded / Nested / Single)

## Phase 3 — Structural assertions instead of golden JSON strings ✅ done 2026-11-21 (PR #163; bug fixes #164/#165)
Survey (2026-11-20): 95 `@Ignore`s. 9 date from the OpenSearch migration; ~85 are legacy (2017–2021), 70 of them
bare with no reason. The long JSON-literal assertions are concentrated in one IT (58) and a few unit tests.
Parallel streams, one agent and worktree each:
- [x] **F** (done: 5 tests re-enabled, all JSON literals replaced by structural checks derived from the ontology and configs, self-cleaning; 2 product bugs pinned as M1/M2) `OpensearchIndexProviderMappingFactoryIT` (fuse-dv-core): rewrite the 4 stale golden-JSON tests as
      structural assertions against real cluster output, then re-enable them
- [x] **G** fuse-dv-epb: 4 tests re-enabled. Both causes were test bugs: Mockito stubs returned `int` for a `long`, and a wrong `notInSet` histogram expectation (510 is correct). Suite: 433, 0 failures
- [x] **H** (done: `QueryDslAssert` helper in unipop and `JsonTreeAssert` in model; 5 and 3 deliberate breaks each caught; counts unchanged) brittle passing golden-string tests → structural assertions: `ConstraintSearchAppenderTest`,
      `Count/DistinctFilterQueryTranslatorTest` (fuse-dv-unipop) and `QueryTest` (fuse-model)
- [x] **I** triage report: [IGNORED_TESTS.md](IGNORED_TESTS.md). Of 86: 21 obsolete, 8 fixable, 52 keep-disabled, 5 unknown; 4 product bugs filed (Q9–Q11, P2). Actions await the maintainer
- Later (maintainer call): migrate the older lowercase Dragons test ontology (fuse-asg; deferred from Phase 2)

## Phase 4 — A real extension point ✅ done 2026-11-22 (PR #167, merged)
Maintainer's choices: extract **GraphQL**, into a top-level **`extensions/`** folder (default build, bundled in the distribution).
- [x] **A** (done: `fuse-extension-api`, ServiceLoader discovery, MapBinder languages, generic routes, A3 fixed) `fuse-extension-api`: a `YangDbExtension` SPI discovered by `ServiceLoader` (Guice modules and route
      registrars); languages in a `MapBinder<String, QueryTransformer>` instead of the hard-coded switch; generic
      `/fuse/query/{lang}` routes with today's URLs unchanged; fixes A3 (Dragons routes); a hello-world test extension
- [x] **Baseline**: GraphQL turned out not to work end to end through REST (G1–G3 in KNOWN_ISSUES); only its
      in-process unit tests pass. The maintainer chose to extract it **and make it work**.
- [x] **B** (done: `extensions/graphql` ships in the distribution; graphql-java out of core; G1–G3 fixed; GraphQL e2e GQ1–GQ3 pass live) move GraphQL (query translator, schema translation + routes, GraphQL cursor) to `extensions/graphql`,
      plugged in through the SPI. Fix G1 (a `Query` root generated for JSON-registered ontologies such as Dragons), G2
      (stateless schema import) and G3 (multi-document schemas). Add Dragons GraphQL queries to the e2e suite and the
      playground. Drop `graphql-java` from core if possible; the existing GraphQL unit tests move along and must
      still pass
      *(agent N: implemented, unit/REST tests green; e2e GQ1–GQ3 pending the lead's Docker run. graphql-java left
      core entirely.)*
- [x] A4: the Dragons clause routes are broken once registered (fixed in bug-fix round 2: the dead routes are removed)

## Phase 5 — Support a current OpenSearch: 2.19.x ✅ (merged 2026-11-23, PR #169; released as **[v0.9.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.9.0)**)
Conclusions, breaking-change catalog, data migration and rollback: **[OPENSEARCH_MIGRATION.md](OPENSEARCH_MIGRATION.md)**.
Execution plan with sub-steps, dependency graph, agent lanes and ports: **[OPENSEARCH_UPGRADE.md](OPENSEARCH_UPGRADE.md)**.
Starts after Phase 4 merges; the remote-client bridge (5.1) can start any time.
- [x] 5.0 (done: `os2-census.md`, 207 errors; new blocker: ANTLR 4.13.1 for Painless vs 4.7.2 for graphql-java) Spike: bump to 2.19.7 on a throwaway branch and census every compile error by module and cause (lead)
- [x] 5.1 (done) Remote-client bridge `AbstractClient` → `RestHighLevelClient`, swapped into the 4 remote construction sites (agent P)
- [x] 5.2 (done) Package relocations + the Client wrapper classes
- [x] 5.3 (done) Mapping-type removal: templates, loaders, search and term vectors (agent R)
- [x] 5.4 (done) Dependency alignment, including upgrading graphql-java for ANTLR 4.13: Lucene, netty/Jooby, Jackson, log4j, Docker images (agent S)
- [x] 5.5 (done: the fuse-service embedded node uses the bridge; Painless runs on ANTLR 4.13.1) Test harness on 2.x: embedded node, Painless, the reuse-cluster path through the bridge (agent T)
- [x] 5.6 Integration: full build green on 2.19.7, **1,249 tests, 0 failures** (lead)
- [x] 5.7 (Docker e2e **34/34 on OpenSearch 2.19.7**; **in-place upgrade rehearsed 2026-11-23**: data loaded with v0.8.0 on 1.3.0, cluster upgraded to 2.19.7 on the same volume, v0.9.0 returned identical results for all 28 queries plus the cursor checks, with no reload; see OPENSEARCH_MIGRATION.md §9) Verification: e2e on a 2.19 image, bridge IT against a remote cluster, 1.3 → 2.19 data upgrade (lead + agent U)
- [x] 5.8 (docs, upgrade guide and [release notes](../releases/v0.9.0.md) done; wiki updated 2026-11-23: Home + Revival 2026) Docs, wiki, upgrade guide, release notes → PR (lead)
- [x] 5.9 (done 2026-11-23) Release the OpenSearch 1.3 line before the switch: **[v0.8.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.8.0)**
  from branch `release/0.8.x` (cut from main `a24dd19fd`), notes in [docs/releases/v0.8.0.md](../releases/v0.8.0.md),
  distribution attached by the Release workflow (`.github/workflows/release.yml`), label `opensearch-1.3` for 1.3-line
  fixes. Phase 5 shipped as v0.9.0 from `release/0.9.x` (label `opensearch-2.19`); main moves on to `0.10.0-SNAPSHOT`.

## Bug-fix round 2 ✅ (2026-11-23; released as **[v0.9.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.9.1)** on 2026-11-24)
Every open issue in [KNOWN_ISSUES.md](KNOWN_ISSUES.md) fixed, each with a test that failed first: A2, A4–A10, C3, G4,
M1, M2, P2, Q11, Q13, plus T3 (a test suite that wiped a running OpenSearch). Four agents in parallel; handoff files
`agents/bugfix2-*.md`.

## Phase 6 — OpenSearch 3.x (JDK 21, Lucene 10) ✅ (released as **[v0.11.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.11.0)**, 2026-11-28)
Target: OpenSearch **3.10.1** (latest, 2026-11-28). Its REST client is compiled for Java 21, so the engine must run on
JDK 21 first. Stages, per [OPENSEARCH_UPGRADE.md](OPENSEARCH_UPGRADE.md#phase-6--opensearch-3x-after-phase-5-ships):
- [x] 6.0 **JDK 21** (2026-11-28), still on OpenSearch 2.19: build, all 1,358 tests and the engine run on JDK 21 (byte-buddy
      for Mockito, `--add-opens` in the start script); CI checks JDK 11 and 21; the Docker image runs on 21
- [x] 6.1 census: OpenSearch 3.10.1, every compile and test break listed (2026-11-28,
      [os3-census.md](os3-census.md)): 25 compiler errors after one scripted package rename; no dependency conflict
- [x] 6.2 fix the breaks; the bridge stays on the 3.10 REST client (HttpClient 5); compile for Java 21. All 1,358
      tests pass on 3.10.1; Docker e2e ALL PASS; benchmark equal to 2.19.7 (same 724 operations); 25/31 responses
      byte-for-byte identical, the rest in another order (Q9: another of the parallel edges). CI is JDK 21 only
- [x] 6.3 in-place upgrade rehearsal: data from 0.10.0 on 2.19 opened by 3.10.1, same results (2026-11-28: all 31
      responses byte-for-byte identical, no reload; [os3-census.md §4](os3-census.md#4-63-in-place-upgrade-rehearsal-2026-11-28))
- [x] 6.4 released as **v0.11.0** (2026-11-28): branch `release/0.11.x`, CI green on it (Build & test, Docker e2e);
      image `ghcr.io/yang-db/yang.db:0.11.0` = `latest` (amd64, arm64). Benchmark at scale 1 equal to 2.19.7 (724 ops);
      scale 10 against 0.10.0 (2026-11-29): same rows, same 1,374 OpenSearch operations, latency +5.7%;
      queries returning few rows take 7–50 ms longer (Q21; 2026-12-08: not reproduced by a bisect on amd64 and arm64
      runners, closed, see KNOWN_ISSUES Q21; the benchmark now records OpenSearch's own time per query). 2.19 stays on `release/0.10.x` (patch releases); `main` is 3.x
- [x] 6.5 PIT mode on 3.x: the `_id` sort works on a default 3.10.1 cluster (bench, e2e and `PointInTimeConsistencyIT`; 0 PITs left open)
- [ ] **Point in Time per cursor**: moved to Phase 7 as **7.8** (it runs on 2.19 already; 3.x keeps the same API).

## Phase 7 — Speed and efficiency (7.1–7.8 and the first round of 7.12 released in **[v0.10.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.10.0)**, 2026-11-28)
Goal: fewer round trips to OpenSearch, less data per round trip and less planning overhead per query, each change
shown by numbers rather than assumed. Every item must leave the e2e doc-query results unchanged
(`docker/e2e/doc_queries.py`): these change *how* the engine calls OpenSearch, never *what* a query returns.

What the code does today (checked 2026-11-23; corrected 2026-11-26 from the requests OpenSearch actually received,
captured with the search slow log for all 31 playground queries: check claims about requests that way, not by
searching the code):
- Every search was a scroll ([SearchHitScrollIterable](https://github.com/YANG-DB/yang-db/blob/main/fuse-dv/fuse-dv-unipop/src/main/java/com/yangdb/fuse/unipop/converter/SearchHitScrollIterable.java)),
  even one returning a handful of hits: 253 of 253 searches asked for `size: 10000` with a scroll, and each needed an
  extra, empty scroll request to see the end before the clear. Changed in 7.3.
- No multi-search: `msearch` appears only in the client wrappers, never in query execution, so each search of a
  traversal step is its own HTTP round trip.
- Nothing runs concurrently: an `OR` query splits into branches (see C3) that run one after another.
- `_source` **is** filtered (an earlier version of this list said it wasn't; that came from a code search for
  `fetchSource`, which missed `setFetchSource`). Every search sends an explicit `_source.includes` list: the element's
  ontology properties (`DefaultSelectionAsgStrategy` adds them all to the projection) plus the edge fields joins need;
  a property an edge already carries as a redundant field is left out of the far-end search, and GraphQL asks for
  exactly the selected fields. With no includes, `SearchBuilder` sends `_source: false`.
- Cypher `RETURN` selects nothing: the engine returns the whole matched pattern, every element with all its
  properties, whatever the `RETURN` lists (`RETURN d.name` still fetches and returns every field of `d`, and every
  other element of the path). 30 of the 31 documented queries use `RETURN *`. See Q15.
- The planner's cost estimates are live count queries, cached locally for 10 minutes and never using OpenSearch's
  request cache; the statistics module (`fuse-dv-stat`) exists but isn't the default cost source.

Items, in the recommended order:
- [x] 7.1 **Benchmark harness** ✅ (2026-11-24): `benchmarks/engine/bench.py` measures p50/p95 latency and OpenSearch ops
      per query for the 31 playground queries, at scale 1 (tutorial data) or N (`scale_data.py`: N disjoint copies;
      generated-data CSVs from `examples/dragons/datagen` don't match the loader's format). CI runs it after e2e and
      fails on more than 10% more OpenSearch work than `benchmarks/engine/baseline.json`. Results and the comparison
      v0.8.0 (OpenSearch 1.3) / v0.9.0 / v0.9.1 / main: [docs/benchmark.md](../benchmark.md). Found L5, Q14, A11.
- [x] 7.2 **Fetch only the projected fields**: already in place (see above; found 2026-11-26). The remaining gap is
      that Cypher `RETURN` doesn't project (Q15); making it project changes what the API returns, so it is a feature
      of its own (7.11), not a speed item, and the benchmark (all `RETURN *`) can't show a gain from it.
- [x] 7.3 **Plain search for small results** (2026-11-26): each search starts as a plain search; a page that isn't
      full is the whole result, so no scroll is opened, no empty follow-up is sent and nothing is cleared. Only after a
      full page does the same search continue as a scroll (hits already returned are skipped), and an opened scroll
      is cleared when exhausted or when the limit stops it (it used to stay open until its 10-minute timeout).
      OpenSearch's exact hit count also ends a full page that is the whole result, and the scroll leaves out the
      documents already returned. Measured: **−50% OpenSearch operations at scale 1, −43% at scale 10**, the same rows,
      latency within noise (Q9 at scale 10 +9%). Found and fixed on the way: A11 (clock steps) and S1 (start-up hang).
      Results: [docs/benchmark.md](../benchmark.md#phase-73-plain-search-for-small-results).
- [x] 7.4 **Fewer searches per step** (2026-11-26). The plan was one `msearch` per step; the slow log showed that
      every step already sends one search per bulk (ids in one `terms` query, partitions in one index list) and that
      steps depend on each other, so `msearch` has little to combine (about 6% of round trips: the planner's paired
      counts and two far-end searches of a multi-target relationship). The searches multiply with the bulk size
      (1,000 ids per search). Done instead: **growing bulks**, 1,000 doubling to 10,000 per step execution
      (`unipop.bulk.start` / `.multiplier` / `.max`; `start` and `multiplier` were in the config but unused).
      Measured at scale 10: **−33% OpenSearch operations for whole results, −28% and −6% latency for a 100-row first
      page**, same rows; a fixed 10,000 would have made first pages up to 5× slower.
      [docs/benchmark.md](../benchmark.md#phase-74-growing-bulks). The remaining `msearch` pairs could join 7.5.
- [~] 7.5 **Run independent work concurrently**: measured 2026-11-27, **deferred to Phase 6** (JDK 21 virtual
      threads). Comma patterns (Q6, QF, QG) are planned as one chain, each step needing the previous step's ids, so
      they have no parallel branches; the only independent work is `OR` branches (R10), which run back to back and
      cost the sum of the branches (38.6 ms = 20.5 + 19.0 at scale 1). Parallel branches would save at most the
      shorter branch: about 1% of the benchmark's latency, for a thread pool, cancellation and buffering.
- [~] 7.6 **Statistics-based cost estimates**: measured 2026-11-27, **not worth it**. Planning (parse, rewrite,
      plan) takes about 3–4 ms per query warm, 9% of the run including the HTTP round trip; with a cold count cache it
      costs at most about 2 ms more (a single-entity query with a new filter value; within noise with a
      relationship). Switching to statistics could change the plans chosen, for a gain of about 2 ms.
- [x] 7.7 **Evict idle queries** (2026-11-28; streaming part: see below). Measured first: a stored query holds
      its fetched pages (Q9 at scale 10: about 54 MB of heap), and the ttl was never enforced, so every query a client
      didn't delete stayed for good (Q14 was described wrongly as a 5-minute expiry). Now a query is removed after its
      ttl without use (default 5 minutes, checked every 30 s; a slowly paging client keeps it), and the store is
      thread-safe. Streaming: pages are already computed lazily (a 100-row first page of Q9 at scale 10 takes 0.22 s,
      the whole result 2.6 s, from 7.4), so what remains is the cursor's Point in Time (7.8).

- [x] 7.8 **Point in Time per cursor, opt-in** (2026-11-28). Measured first: a PIT holds one context per shard of
      its indices (one over all 19 graph indices: 57), and OpenSearch refused the 7th concurrent one
      (`search.max_open_pit_context`, 300 per node), so "one PIT per cursor for every query" would have failed the 7th
      query within 5 minutes. Built instead, with both modes kept: `opensearch.paging.mode = scroll` (default:
      unchanged) or `pit`, and a cursor request's `"consistent": true|false` overrides it. A consistent cursor opens
      one PIT on the indices its plan reads (lenient about indices that don't exist), every search of the cursor runs
      against it (no indices named, an `_index` filter instead), pages with `search_after` on `_doc, _index, _id`
      (OpenSearch 2.19 has no `_shard_doc`), and the PIT is released when the cursor is exhausted, deleted or expires.
      Verified: `PointInTimeConsistencyIT` (a write between two searches of a consistent cursor isn't seen; without a
      PIT it is), e2e ALL PASS in both modes, 0 PIT contexts left. Scale 10: default responses byte-for-byte identical
      to main; PIT mode −10% OpenSearch operations, latency within noise
      ([docs/benchmark.md](../benchmark.md#phase-78-point-in-time-opt-in)). Phase 6 note: the `_id` sort needs
      `indices.id_field_data.enabled` (on in 2.19, deprecated); still works on 3.10.1 (6.5).
- [ ] 7.9 **Route edge lookups to one shard** by source vertex id (`SearchBuilder` already supports routing): a hop
      touches one shard instead of all. Needs a reindex, so it comes last, and only if 7.1 shows hops dominate. *(large)*
- [ ] 7.10 **Try concurrent segment search** (an OpenSearch cluster setting) on the benchmark; helps large single
      searches at no code cost. *Correction (2026-12-07 review):* on 3.x it is already on in `auto` mode, which
      only goes concurrent for requests with aggregations; the traversal hot path stays sequential. The test is
      `mode: all` with `max_slice_count` 2 and 4 against `auto`, at scale 1 and 10, with node CPU. *(small)*
- [x] 7.11 **Cypher `RETURN` selects elements and properties** (Q15): return only the listed elements, and for
      `RETURN d.name` only those properties, fetching only them. A behaviour change of the API (fewer properties or
      elements per row), with its own tests and release note. *(medium)*
      Design note: [Q15_RETURN_PROJECTION.md](Q15_RETURN_PROJECTION.md), agreed 2026-12-03.
      **Done 2026-12-04 (for 0.14.0)** with 7.11a, 7.11b and 7.11d below; duplicate matches are 7.13.
  - [x] **7.11a (2026-12-03, for 0.14.0)** Translator records what `RETURN` lists (`AsgQuery.returnSpec`: tag to
        property names, empty = whole element; `RETURN *` = no spec) and refuses aliases, `RETURN DISTINCT`, functions,
        path variables, unknown variables and properties, `ORDER BY` / `SKIP` / `LIMIT` (Q34) and every clause after
        the first `MATCH` (Q35). No row changes; the benchmark warm-up no longer uses `LIMIT`. Unit
        `CypherReturnTranslatorTest`, e2e refusals next to Q33's.
  - [x] **7.11b (2026-12-03, for 0.14.0)** Rows contain only what `RETURN` lists, and OpenSearch fetches only that
        (7.11c merged into this step). `PathsTraversalCursor` (so paths, forward/find paths, inner, hierarchy
        flatten, csv, projection) drops unreturned entities and relationships and keeps only the listed properties;
        `CountTraversalCursor` counts returned elements only; `NewGraphHierarchyTraversalCursor` as the paths
        cursor; the graph, graph-hierarchy and projection cursors add an id-only stub for the unreturned end of a
        returned relationship; the CSV header and cells follow `RETURN` (an explicit `csvElements` still wins).
        `DefaultSelectionAsgStrategy` / `DefaultRelationSelectionAsgStrategy` project only the listed properties of
        a returned element and none for an unreturned one (its id is still fetched, `_source` is then `false`);
        filters and the join's redundant edge fields are untouched. `RETURN *`, V1 and GraphQL set no spec and are
        unchanged. Unit `ReturnProjectionCursorTest` and both selection-strategy tests; e2e
        `return_projection_check` (three RETURN rewrites of a sample of playground queries vs their `return *`
        rows, on paths, graph, csv and count); `bench.py --return-bytes` prints response and OpenSearch transport
        bytes for `RETURN *` vs a property.
  - [x] **7.11d (2026-12-04, for 0.14.0)** Docs and release warning: the reference page
        [cypher-return.md](../tutorial/sample/dragons/cypher-return.md) (supported forms, refusals with their error
        text, the score form, rows per cursor), every query on it run by `cypher_return_page_check`; the 0.14.0
        release-note text, with the "use `RETURN *`" migration, in `docs/releases/v0.14.0-draft.md` (7.13's section is
        in it too).
- [~] 7.12 **Profile the engine side** (measured 2026-11-27): OpenSearch is only 2–15% of a query's time on the
      tutorial data (Q9: 41 of 272 ms; Q5: 15 of 146 ms; Q2a: 1 of 60 ms); the rest is the engine's traversal and
      row assembly (Q9 ~170 ms) and JSON rendering (Q9 41 ms, 2.7 MB, about 900 bytes per relationship). Phase 7
      so far cut OpenSearch's work by a third to a half (7.3, 7.4); latency is in the engine. Next: profile Q9 and Q5
      at scale 10 with Java Flight Recorder, then fix the hot spots, measured with the benchmark.
      **First round done (2026-11-28):** the top cost was `String.format` in per-row text (`Assignment.getId` hashes
      the row's `toString`; `distinct` keys rows with `AssignmentDescriptor.print`), 15–20% of the CPU; replaced
      by concatenation of the same text. Responses byte-for-byte identical (ids included); **-12%
      latency at scale 10** (Q9 −10%, QG −19%, QA −21%). The profile is flat now; next candidates are small
      (string hashing in `UniGraphVertexStep`, OpenSearch JSON parsing).

- [x] 7.13 **One row per distinct match on every cursor** (OQ1, decided 2026-12-04, option B; for 0.14.0 with 7.11):
      the default cursor dropped some rows that `paths`, `csv` and `count` kept, so one query gave different row
      counts per cursor (QG: 412 rows against 618).
      **Done 2026-12-04 (for 0.14.0).** **Cause:** QG's raw rows never repeat a match (618 rows, 618 distinct by the
      element bound to each variable and by printed content). The 206 extra rows used one `Own` relationship as both
      `own1` and `own2` (so `p1` = `p2`, `d1` = `d2`); the default cursor dropped them by Cypher's relationship
      uniqueness (Q24), the others didn't. Its printed-content `distinct` removed nothing on any documented query.
      **Change:** `DistinctMatches` (fuse-dv-core, `executor.cursor`) is the one shared step: a path that uses a
      relationship twice is not a match, and two paths are the same match when every variable (tag) is bound to the
      same element (kind, type, id); the later one is dropped. `PathsTraversalCursor` uses it, so `paths`, the
      default cursor, `csv`, `graph`, `projection`, `inner`, `hierarchyFlatten` and GraphQL do; `count` and
      `graphHierarchy` call it on their own reads (`findPaths` keeps its own `distinct`). The default cursor's
      printed-content `distinct` is gone. **Paging:** one instance per cursor, so a repeat is dropped across pages,
      and a page is filled up from the traversal past dropped rows. A match is remembered as a 128-bit hash, at most
      1,000,000 per cursor (JVM property `fuse.cursor.distinctMatches.max`, about 80 MB); past that new matches are
      returned but not remembered, with one warning in the log. **Output:** csv, paths and count change only on rows
      that use one relationship twice (QG: 618 → 412 rows, count 1,236 → 824 `Person`s); the default cursor's
      `RETURN *` rows are the same set on every documented query, GraphQL's too (CI, hashes of the rows before and
      after; their order already varies from run to run for queries over Fire). CSV `RETURN` cells of an entity bound
      to two variables were empty for the second one; fixed. Unit `DistinctMatchesTest`, `CsvTraversalCursorTest`,
      two cursor tests in `ReturnProjectionCursorTest`; e2e `return_projection_check` is strict again (csv, paths
      and default `RETURN *` rows equal, every variant against that one baseline, no XFAIL). Found on the way:
      KNOWN_ISSUES Q37 (QG returns pairs its relationship doesn't join, and far fewer rows than it matches).
- [x] 7.14 **Q37: an undirected relationship between two nodes of one type bound both ends to the same node**
      (blocks 0.14.0, owner decision 2026-12-04). **Done 2026-12-04 (for 0.14.0).** A new e2e check validates every
      row of every documented Cypher query against its own pattern (`pattern_consistency_check`, strict): Q2a, Q2, Q5
      and QG broke it, all undirected between two nodes of one type. **Cause:** `UniGraphVertexStep` gave an edge read
      from one end's document to every end of it in the bulk, so `otherV` went back to the node the path was at.
      **Fix:** an undirected edge that records its other end goes only to the end it was read from. **Rows:** only the
      wrong ones go (QG 412 → 278, its real number of matches; Q2a 1,900 → 950; Q2 709 → 469; Q5 2,854 → 2,576); the
      elements each query returns are unchanged. The "far fewer rows" was a miscount (owners that are not stored
      Persons). Unit `DiscreteTraversalTest`, `TraversalIdentityIT`.

From the OpenSearch 3.9 / Lucene 10.5 feature review
([OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md](OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md), 2026-12-07). These
cut resources more than latency, since OpenSearch is 2–15% of a query's time (7.12). Order: 7.15, 7.16, 7.17,
7.10, 7.20, 7.18, 7.19. Each PR that changes index settings also updates `docs/deploy/aws.md`.
- [x] 7.15 **ZSTD stored-field codec** (S16 PR: `opensearch.index.codec` / `projection_codec`, `bench.py --codec-compare`, e2e settings check): `index.codec: zstd_no_dict` on entity and relation indices, `zstd` on
      saved-results indices, as config (k-NN indices opt out); add a store-size report to `bench.py`. Upstream
      measured −30% disk and +14% write throughput. New indices only. *(small)*
- [x] 7.16 **Bulk-load profile** (F10a PR: `load.profile.*`, original settings kept in a `.yangdb_load_profile` document and restored at service start after a crash): refresh off (and replicas 0) during a graph load, restore in `finally`, refresh only
      the loaded indices instead of `_all`, optional force merge after an initial load. Together with the L5
      batching fix. *(small–medium)*
- [ ] 7.17 **`_id` bloom filter** (`index.optimize_doc_id_lookup.fuzzy_set.enabled`): every write has a custom id,
      and in a fresh load most ids are new, which is the case the filter speeds up. Dynamic; watch heap on
      the 512 MB quickstart. *(small)*
- [ ] 7.18 **Derived source experiment** (`index.derived_source.enabled`) on entity and relation indices. Up to ~2×
      less storage upstream, but slower fetch and possible response differences. It ships only if the responses
      are byte-for-byte identical. *(medium)*
- [ ] 7.19 **Sort relation indices by source-vertex id** (`entityA.id`, the traversal key) instead of their own
      id, so the stored fields of a vertex's edges sit together. Same reindex as 7.9; only on evidence. *(medium)*
- [x] 7.20 **Shards and replicas from configuration** (S16 PR: `opensearch.index.shards` / `replicas`, quickstart 1 and 0; AWS sizes in `docs/deploy/aws.md`; was: `getSettings()` had a todo): the single-node quickstart
      creates 3 shards and 1 unassignable replica per index. *(small)*

Sequencing: 7.1 first. 7.2 and 7.3 are small and low-risk and can land before Phase 6; 7.4–7.6 are the big wins;
7.9 only on evidence.

## Workstream — V1 language specification ✅ done 2026-11-26 (PRs #196, #198; follow-ups below)
Publish V1 as a spec other tools can build on ([docs/spec/v1](../spec/v1/README.md)).
- [x] JSON Schema of the wire format for the core types, tested against the repo's fixtures, the docs, the Swagger
      examples and the engine's serializer output (`V1QuerySchemaTest`) (#196)
- [x] Rules beyond the schema, each with an example and the engine's answer, checked in CI (`rules.md`, `V1RulesTest`)
- [x] Serve the schema: `GET /fuse/query/v1/schema` (packaged from docs/spec/v1 into fuse-model)
- [x] `RelUntyped` and `WhereByConstraint` in the core; `HQuant` deprecated. Found Q16–Q20 on the way
- [x] Text form, print only: `V1TextPrinter`, `POST /fuse/query/v1/print`
- [x] API reference: Swagger 2.0 file → OpenAPI 3.1 (`openapi.json`, every served route), Swagger UI 5 at
      `/swagger` instead of jooby-apitool, V1 bodies `$ref` the served schema (rules page to here: #198)

Follow-ups (open):
- [x] Q16: `some` (OR) between property filters behaves as `all`; the biggest of the five, it gives wrong answers
      silently. Fixed in 0.10 (KNOWN_ISSUES Q16)
- [ ] Q17–Q20: where-by without `joinType`, `/validate` checking less than `/run` (fixed in 0.15: rewrites before
      validating, like `/run`), `RelUntyped` without `vTypes` (fixed in 0.15: means any relation, schema relaxed),
      cycles crashing (fixed for 0.16.0, PR #328: reported as `Ontology Contains Cycle`). When one is fixed, update its example's marker in rules.md (`V1RulesTest` will fail until then)
      and relax the schema where it guards against it (Q17, Q19)
- [ ] Specify more extension types as they get used (`CountComp`, `InnerQueryConstraint`, ...)
- [ ] ANTLR grammar for the text form, only if writing V1 by hand becomes a need (the printer's notation is the
      starting point)

## Phase 8 — Ongoing hygiene
- [ ] Q54, the Docker e2e failing now and then (2026-12-15): the bench's `PUT <index>__cmp` 400 was on every run (the copy
      dropped `index.knn`, so `knn_papers` was refused), fixed; scroll leaks fixed in the e2e scans (never cleared) and in
      the engine (a failed scroll page left its scroll open; a cursor delete cleared nothing, the scroll registry was never
      shared). The 429 on the F1a scroll and the one dropped connection are not explained: the scan now prints
      OpenSearch's error and retries a 429, and CI prints OpenSearch's scroll contexts, heap, breakers and rejections
      and the engine log around those steps (`docker/e2e/os_diagnostics.py`). First diagnostics run: parent breaker tripped 4 times on the 512 MB heap (leading cause of the 429; scroll contexts 0), so the e2e OpenSearch got a 1 GB heap; that still tripped 256 times (scale 10 load peaks at 762-782 MB), so now 2 GB, with `OS_DIAG` after the load step. Also fixed: the releases matrix (21 older rows lacked the 0.17.0 cell), the MCP doc line on the `subgraph` cursor, `style_guard.py --base origin/main`. Next: confirm `parent:0` over several runs
- [ ] Q54, the dropped connection seen a second time (2026-12-16, PR #402's run): OpenSearch clean, no engine error logged, the engine log tail had been cut by the end-of-rehearsal restart; the concurrency check now prints the window of its failures and CI prints the engine log of that window. Next: read it on the next occurrence
- [x] Stale root files removed (2026-12-18, branch `chore/remove-stale-root-files`): `dashboards/` (Kibana and Grafana samples from the Elasticsearch era, 2021), `.whitesource` (2019), `Jenkinsfile` (2018), `bitbucket-pipelines.yml` (2018), `elasticdump.command` (2021) and `wiki.md` (an old 2019 wiki copy; the live wiki is on GitHub). Nothing referenced them; CI is GitHub Actions. Flagged, not changed: `docker/dockerRunDevelop.sh` looks unused. If the Mend (WhiteSource) GitHub app is still installed, its scans stop.
- [x] Q55, error statuses for 0.17.1 (2026-12-15): `POST /query/v1/run` answered 201 for an error that was not a
      refusal, now 500 (400/422 for refusals); `GET .../nextPageData` answered 200 for every error, now 404 (unknown
      query), 409 (interrupted cursor), 422 (a later page over its traversal budget, as the first page, Q53), 400, 500.
      Client-visible; the body is unchanged (KNOWN_ISSUES Q55)
- [x] Q56, a new page of an unknown or expired query or cursor (2026-12-17): `POST /query/{id}/cursor/{cursorId}/page`
      answered 500 where `nextPageData` answers 404; now 404 with a `FuseError.NotFound` naming the query and cursor
      (`StandardPageController`, also through `createAndFetch`). No page on a cursor that is there stays 500. OpenAPI
      404 on the route, generated Python client regenerated, e2e `error_status_check` rows, Python client recordings
      `page_create_unknown_cursor` and `page_create_unknown_query` (KNOWN_ISSUES Q56). **Release-notes line
      (0.18.0):** "A new page (`POST .../cursor/{cursorId}/page`) of an unknown, deleted or expired query or cursor
      answers 404 instead of 500, as `nextPageData` does." Client-visible; no flag
- [x] `VectorMappingTest` failed when run after `TestSuiteIndexProviderSuite` in one JVM (2026-12-13; local, alphabetical
      order: `expected:<zstd_no_dict> but was:<null>`; CI's order hid it). Cause: the suite configures an empty codec for the
      embedded node (`IndexSettings.configure`, a static global) and never reset it. Fixed in both places: the suite resets in
      `@AfterClass`, the test in `@Before`
- [x] CI Maven cache falls back to the latest cache when a `pom.xml` changes (#199). Before, a changed POM meant
      ~600 MB from Maven Central in all three jobs at once, and HTTP 429 failures (#196's JDK 11 job)
- [x] CI survives Maven Central refusing the runner (2026-12-04, OQ2): the Maven cache is saved even when the build
      fails (`actions/cache/restore` + `save` with `if: always()`), downloads get a longer connect/read timeout and
      retry a request that got no answer, and a build that failed on a download is run again up to 3 times
      (`.github/scripts/mvn_retry.sh`; test failures are not retried). Also in `release.yml`
- [x] Cause of the 3 failed CI runs on #278 / #286 (2026-12-03): Maven Central answered the shared runner with 429, then
      "Network is unreachable", then not at all for 9 minutes, while downloading `maven-clean-plugin`; a failed run
      saved no cache, so the next one started cold and hit the same limit
- [x] Tutorial level 6, traversal budgets in full (2026-12-15): the four budgets (`maxFrontier` added) with the
  engine's caps and what a request may lower, a 422 refusal or a `truncated` page as the answer, and notes on how
  budgets are counted; level 6 also lists the `neighbourhood` cursor.
- [x] Zero-to-hero tutorial page (2026-12-14): [zero-to-hero.html](../zero-to-hero.html), eight interactive levels
      from "your indices are already a graph" to GraphRAG and MCP: a documents-to-graph animation, the quickstart as a
      replayable terminal with an engine check, the Dragons ontology with a logical/physical view, a pattern builder
      that writes Cypher, V1 JSON and curl from the ontology's allowed pairs, a quest board of the 15 Dragons queries
      (graph, rows, JSON), a step-through of parse/translate/plan/execute/rows, the five cursors, the F25 rank rule on
      its worked example with a decay slider, an F26 budget builder, and the S7 evidence. One check per level, XP kept
      in the browser. Runs live against an engine or on the recordings of the Dragons example page (it reads that
      page's `data.js` and `recorded.js`, so the two stay in step)
- [x] Site main page shortened (2026-12-01, from reader feedback): the mapping assistant moves up to right after the
      hero; Traces leads the examples, the hero graph and the query explorer; the feature grid, pipeline, layout
      diagram, AWS section, comparison table and benchmark chart move to
      [docs/info/overview.md](../info/overview.md) and the docs they summarised. About 40% shorter.
- [x] Agent efficiency playbook (2026-12-02): [agents/EFFICIENCY.md](agents/EFFICIENCY.md) with measured costs per unit
      of work, model choice per kind of task, and an estimate card every task starts with; a root `CLAUDE.md` so
      every session reads it; `.github/scripts/agent_cost.py` to recalibrate after each release
- [x] Terse replies (2026-12-03): `CLAUDE.md` asks for short replies with no recaps, since every reply is sent
      again with each later turn
- [x] Local agent dashboard (2026-12-06): agents report their status with one call to
      `.github/scripts/trace.py` (working / done / blocked, step, next, PR, estimate) into `.claude/traces/`;
      `python3 .github/scripts/dashboard.py` serves a live page on 127.0.0.1 (`docs/dashboard/index.html`) with the
      working agents, their next steps, the partly done ROADMAP items and their blockers, the next release's progress,
      and per completed release the cost, active hours and merged PRs from the transcripts (`agent_cost.py`), plus a Trends panel (cost by model, tokens by type, cost per PR or
      per active hour, per release from 0.8.0). `dashboard.py --snapshot` commits a static `docs/dashboard/data.json`
      so the page also works on GitHub Pages (banner, agents "last known"; soft CI check). See
      [COORDINATOR.md](agents/COORDINATOR.md#dashboard)
- [x] How-we-build page (2026-12-06): `docs/how-we-build.html`, an interactive walk through the agent workflow (lifecycle stepper,
      topology and trace protocol, model helper, estimate calculator, gates, branches and releases, version matrix, live
      numbers from the dashboard snapshot, lessons and limits), linked from the home and compatibility pages
- [x] How-we-build page, concise copy (2026-12-06): all text cut to short bullets; tests and measured line coverage called out
      as the CI/CD gate (no minimum enforced)
- [x] How-we-build page, estimation explainer (2026-12-06): "How estimation works" section (units, estimate card, model cost,
      ask-first rules, actual vs estimate, limits; complexity-aware inputs marked planned) with a size picker
- [ ] Clear the Dependabot backlog (the OpenSearch bump itself is Phases 5–6)
- [x] Groovy and test libraries out of the runtime (2026-12-02): the `-all` jar no longer carries Groovy 2.4
      (CVE-2020-17521), rest-assured, TinkerPop's test suite, JUnit or Mockito. `unipop-core` drops `gremlin-groovy`
      and `gremlin-test` (the test-suite provider in `src/main` is deleted); `FuseClient` makes its HTTP calls with
      the JDK's `HttpClient` instead of rest-assured; libraries that modules used without declaring are declared.
      Upgrading TinkerPop itself (3.2.5) was assessed and is not worth it yet: see
      [unipop-core/TINKERPOP_UPGRADE.md](https://github.com/YANG-DB/yang-db/blob/main/unipop-core/TINKERPOP_UPGRADE.md)
- [x] Resolve or retire the `dragons-sys-test` profile failures: retired in Phase 1
- [x] Prune stale remote branches (2026-11-26): 79 deleted. That's every branch already merged into `main`, the six
      2023–24 Dependabot branches, `upgrade-rehearsal`, `planning-opensearch-upgrade`, `release/0.1`–`0.4` and
      `master`. The last seven are kept as tags `v0.1`, `v0.2`, `v0.2.1`, `v0.3`, `v0.3.1`, `v0.4` and
      `archive/master-2019`.
- [ ] Review the 2017–2022 branches with work that isn't on `main` (keep, tag or delete): `develop`, `sql_support`,
      `develop-es7_4_2-support`, `pgql-lang`, `query-resource-monitor`, `materialize`, `common-tasks`, `graphql`,
      `gremlin-server` (reviewed for F4: nothing to keep), `elastic-7.3.0`, `version_0.5_release`, `Jan-2020-RC2-fix_April_2020`, `metrics-report`,
      `newStructure`, and the `feature/*` branches. Recent release branches (`release/0.8.x`, `release/0.9.x`,
      `release-0.9.1`) stay

## Release plan (set 2026-12-02)
Target releases for the open work. A target, not a promise: an item can move when it turns out larger than it looks,
and each feature still gets its design note before work starts. The site's [release timeline](../timeline.html) shows
the same plan. 0.23.0 was released 2027-01-01 (UTC); main is `0.24.0-SNAPSHOT` since the post-release PR.

**Reordered 2026-12-10:** GraphRAG moved ahead of the showcase datasets and the two swapped numbers (GraphRAG
is now 0.17.0, showcase datasets 0.18.0). GraphRAG is about half the size (core ~14 units, ~$90, against ~30 units,
~$210) and does not need F2.2; the AWS smoke test, nearly done, stays with the next release.

| Release | Theme | Items |
|---|---|---|
| **0.18.0** | Operations and agents | F12 (Python client, done: P1–P5 merged), F35.3b and F35.4b (a cursor continues after a restart; AWS blueprint without sticky sessions; M–L, sizing under way, needs its own go-ahead); MCP follow-ups (moved from 0.17.0 on 2026-12-14): a budget parameter on the tools (owner's decision 2026-12-17: a call may raise as well as lower the caps), a note that returned data is untrusted text, a tool next to the server that embeds text for a `knn` query (owner's decision 2026-12-17: Amazon Bedrock first, behind a provider interface so other providers can plug in later; **streamable HTTP moved to 0.19.0**, with AWS-based authentication to be confirmed), the S7 questions asked through MCP, and `fuse-mcp` itself in the AWS smoke test; small items: Q57, Q58, the AWS benchmark report. **Moved to 0.19.0 on 2026-12-17 (owner's decision):** F2.2 variable-length paths and the showcase datasets S3 IMDb, S4 LDBC SNB, S5 financial transfers / fraud, S6 ICIJ Offshore Leaks |
| **0.19.0** | Variable-length paths, showcase datasets, engine load and bigger runs | **Done (merged 2026-12-22 and 2026-12-23):** F2.2 variable-length paths (#496 to #499, #502, #505, #508), the MCP streamable HTTP transport (#515), the engine load report (#517), Q69 and Q70 (#511, #516), Q57 (#518), F51.1 (#483), the engine CSV load streaming (#493), the planner count cap (#488), the showcases S3 IMDb (#520), S4 LDBC SNB at SF0.1 (#519) and S5 fraud (#521) with written walkthroughs for IMDb (#522), LDBC (#523) and fraud (#524), and the AWS smoke runs on 3 data nodes and 10-million-row loads (#501 to #514). **Remaining:** release prep, the release itself, and optionally a 10-million-row AWS rerun that confirms #516 (not run; the AWS domain is deleted for now). The load-aware router was not built (only if measurements show least outstanding requests is not enough). **Narrowed 2026-12-22 (owner's decision):** the rest moved to 0.20.0 |
| **0.20.0** | Semantic layer, business entities, observability and the 1 TB run | F45 (SPARQL that standard tools can use), F47 (class hierarchies at query time), F48 (R2RML/RML import, RDF export), F49 (constraints in mappings that the planner uses), F51.3 (entities and relationships materialized with OpenSearch transforms, with F38), S6 ICIJ Offshore Leaks, S7 with vectors, OpenTelemetry support and S2 OpenTelemetry on spans (`Service` and `calls` derived from spans), and the 1 TB multi-node, multi-engine run on EC2. F51.2 and F50 later |
| **0.21.0** (released 2026-12-28, coverage 65.6%; main is `0.22.0-SNAPSHOT`) | Multi-engine | F35.3b and the slicing research (see [RELEASE_0.21_PLAN](RELEASE_0.21_PLAN.md)). Owner decision 2026-12-26: 0.21.0 is multi-engine only; the 0.20.1 patch was dropped by the owner and the engine fixes merged since 0.20.0 (Q60 read-back, Q86, Q87, Q89, Q92) ship with 0.21.0. **Merged:** F35.3b PR B (#579), PR C step 1 (#590) and step 2 (#593). **Not in 0.21.0:** the 8-check AWS verification (all "not run"; multi-engine is verified locally in Docker and by tests only, keep sticky sessions). **Remaining:** the tag, the release and the post-release PR. The projection split left 0.21.0 on 2026-12-27 (owner decision, see 0.22.0) |
| **0.22.0** (released 2026-12-29, coverage 66.6%; main was `0.23.0-SNAPSHOT` afterwards) | Aggregations, fixes and benchmark harnesses | Decided 2026-12-29. **Merged:** F18 slice 1 (#616, Cypher `count` with grouping, `ORDER BY`, `SKIP`, `LIMIT`, new result type `table`), slice 2 (#622, a count over one node counted by OpenSearch) and slice 3 (#627, `sum`, `avg`, `min`, `max` and exact `count(DISTINCT)`; decimal `sum` and `avg` use the fold); the fixes Q96b (#628), Q97 (#609), Q98 (#610), Q99 (#616), Q101 (#635), Q102 (#627), Q103 (#634), Q104 (#633), Q105 (#636) and Q106 (#639); the AWS harness (#619, #620: load streams, index shards, load sweep, partial results, aggregation benchmark ids) and the Google Cloud smoke harness (#615 10M, #624 up to 100M; the first 100M run of 2026-12-28/29 **failed** in its check phase, the rerun of 2026-12-29 passed, see the plan). **Not in 0.22.0 (later, 0.23+):** business entities and scale (F48, F49, F51.3, Terraform part 2, the 1 TB run), OpenTelemetry step 1, the F18 pushdown for hops with derived ends (then F39), the projection split across engines as a redesign (a projection index per engine, or a shared index with several shards, see [SLICING_5M](../benchmarks/SLICING_5M.md)), and F56 (sketches, an idea). **Release notes (written in the prep PR, [v0.22.0.md](../releases/v0.22.0.md)):** say that the `table` result type (`resultType: "table"`) needs **Python client 0.22 or later** (owner decision, 2026-12-29; `clients/python` reads `table` already in `results.py`, its `pyproject.toml` was `0.18.0.dev0` and is set to 0.22.0 in the release-prep PR), and that Python `pages()` ends on a `graph` cursor only against **engine 0.22 or later** (Q104). Also say that an older client shows no rows and no error for a count, and to finish a rolling upgrade before using counts (stub: [RELEASE_0.22_PLAN](RELEASE_0.22_PLAN.md)) |
| **0.23.0** (**released 2027-01-01 (UTC)**, tag `v0.23.0`, image `ghcr.io/yang-db/yang.db:0.23.0`; notes [v0.23.0.md](../releases/v0.23.0.md)) | Business entities and scale | **In the release (merged on main after 0.22.2):** the fixes Q111, Q119, Q120, Q129, Q131 and Q133 (Q82, Q90, Q108, Q109 and Q112 are on main too and were released in 0.22.2); Q110 (promise controllers removed, release note in [RELEASE_0.23.0_SCOPE](RELEASE_0.23.0_SCOPE.md)); F48 first slice (#672: R2RML/RML import route, N-Triples page format); F51.3 first slice (#671: design note, flights example) and engine slice (#674: four admin calls, off by default); F18 slice 4 (#673, #675: an aggregate over a hop to a derived end). **Left:** F48 (where to keep source IRIs, R2RML export, Turtle), F51.3 (decision 7, direct relationships; a refresh schedule; a managed-domain permission check), F49 (constraints the planner uses), F39, Terraform part 2, the 1 TB run, OpenTelemetry step 1, the projection split redesign (**owner decision 2026-12-27**), F56 sketches (idea), the join-transfer follow-ups ([JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md)), and open issues that ship open: Q95, Q121 to Q128, Q130, Q135 to Q137, Q150, Q152, Q153 (Q132, Q134, Q151, Q170, Q113, Q114, Q115 are fixed in 0.23.0) |
| **0.24.0** (next; draft scope; main is `0.24.0-SNAPSHOT`) | Cypher operations backfill | The everyday read queries still refused: parameters, aliases, `ORDER BY`, `IS NULL`, type unions; see [RELEASE_0.24.0_SCOPE](RELEASE_0.24.0_SCOPE.md) |
| **0.25.0** (draft scope, **owner decision 2026-12-31**) | SPARQL | F45: a coverage check, the Q36 projection fix, `CONSTRUCT` and `ASK`, a SPARQL 1.1 Protocol endpoint; see [RELEASE_0.25.0_SCOPE](RELEASE_0.25.0_SCOPE.md) |
| **later** | Bigger bets | F4 Gremlin, R10 (`OR` branches in parallel, on virtual threads; measured gain at most about 1% latency, so moved out of 0.16.0), F22.4 (graph queries over saved results), F13 (Dashboards graph view), the write path F6–F9 |

### Multi-cloud proof (added 2026-12-27, owner's direction)
The same checks and the same use cases on more than AWS, each cloud called supported only after a recorded run.
- [x] **Google Cloud first** ([guide](../deploy/gcp/README.md), [architecture](../deploy/gcp/architecture.md),
      [runbook](../deploy/gcp/smoke/README.md)): self-managed OpenSearch on GKE, since Google has no OpenSearch service of its own.
- [x] First GKE run at 1,000,000 rows (2026-12-27): 78 checks passed, 0 failed ([results](../benchmarks/gcp/README.md)).
- [x] The [Google Cloud report page](../benchmarks/gcp.html), generated from the result files (CI `--check`).
- [ ] Its cost, from the billing report; a second run for the spread; and a restart time that is really measured (the clock
      starts after the old pod is gone, so the run recorded 0 s).
- [x] 2026-12-29 **Aggregation benchmark in the Google Cloud harness**: `AGG_BENCH=1` (`AGG_ROWS`, `AGG_MINUTES`) of `gke.sh` runs the AWS smoke's `agg_bench.py`, unchanged,
      after checks that passed ([how to run](../deploy/gcp/smoke/README.md#aggregation-benchmark)); the report page shows it when a file has it.
- [x] The aggregation benchmark on Google Cloud, 1,000,000 rows (2026-12-30): the first run, with a 2g heap in a 4 GiB pod, **failed** after 12 of 37 cases (cause not established; the pod's state was not saved, Q117) ([results](../benchmarks/gcp/README.md#aggregation-benchmark-1000000-rows-failed-2026-12-30)). The harness now saves pods.txt, events.txt and the previous engine log and takes `ENGINE_MEM`. **The rerun with `ENGINE_HEAP=8g ENGINE_MEM=11Gi` passed**, 37 of 37 right, no pod restart ([results](../benchmarks/gcp/README.md#aggregation-benchmark-1000000-rows-rerun-with-an-8g-heap-passed-2026-12-30)); it does not establish the earlier cause. 10,000,000 rows not run.
- [ ] Oracle Cloud (OCI Search with OpenSearch): the same checks against a managed service. Not started.
- [ ] *(idea, 2026-12-29)* **Shared cloud benchmark spec; Oracle Cloud column**: one [spec](../benchmarks/CLOUD_BENCHMARK_SPEC.md) of tests, inputs, result keys and per-cloud status for AWS, Google Cloud and Oracle Cloud; the Google Cloud parity gaps are listed there as follow-ups, none built, plus an EKS port (G10, not tried) for a like-for-like self-managed comparison. Nothing run on Oracle Cloud.
- [ ] *(idea, 2026-12-29)* **Helm chart / operator for the engine**: package the engine for Kubernetes; a Helm chart is the cheaper first step. Not started; no estimate.
- [ ] 10,000,000 rows, the traces and LDBC showcases on each cloud, and one page with the runs side by side. Not started.
- [ ] **DataStax HCD (IBM), after Google Cloud** *(added 2026-12-27, owner's word; planned, nothing built or run)*: a use case and
      partner route, not another cloud. HCD 2.0.8 (2026-10-16) copies Cassandra table rows into an OpenSearch cluster the customer
      runs, one flat document per row, which other applications may query ([docs](https://docs.datastax.com/en/hyper-converged-database/2.0/integrations/opensearch.html)).
      HCD does not support DSE Graph ([migration guide](https://docs.datastax.com/en/hyper-converged-database/2.0/migrate/dse-to-hcd-20.html)).
      The case to prove: graph queries on the OpenSearch that HCD already fills, without another copy.
  - [ ] First, HCD's licence: may it run for a demo, and may results be published? Not confirmed. Neither is the partner program's cost.
  - [ ] The current engine on OpenSearch 3.9: HCD supports 3.7 to 3.9, `main` is built and tested on 3.10.1. An earlier engine
        passed the AWS smoke checks on 3.9 (2026-12-17).
  - [ ] The demo, on one machine: the fraud data in HCD tables, synced to OpenSearch 3.9, mapped with an index provider, and the
        fraud showcase's queries against the same oracle. Check HCD's default mapping (`text` with a `.keyword` sub-field).
  - [ ] Measure the queries, and the delay from a write in HCD to its row in a graph answer.
  - Open: DSE Graph users write Gremlin and YANG-DB takes Cypher, so their queries need rewriting; how many still use it is unknown.
- [ ] OpenRAG (IBM, OpenSearch 3.8) as a second demo: its chunks as a graph of documents, owners and access. An idea, not started.

### 0.19.0 (planned): engine load and routing (added 2026-12-17, owner's decision)

Load-aware routing between engine tasks, in steps; each step only if the one before shows it is needed. Step 1, least
outstanding requests measured in the smoke test (several engine containers on one runner), is built (see "Several engine
tasks on one runner" under the AWS smoke test).

- [x] **Engine load report** *(done 2026-12-23, #517; the JVM heap gauges are in `/fuse/metrics` since #482)*: per-node load gauges in `GET /fuse/metrics` and in the node heartbeat `fuse_node_info` (a `load` object): requests
      in flight, open cursors, CPU, heap, query latency p50 (an estimate over about two minutes). **Queue depth is omitted** (Jooby does not expose its queues). Nothing was measured on a deployment. #517 also times the fixed `/query/v1` routes (Q58).
      The original ask was: Today `/fuse/metrics` has the query timer per
      language (which misses `GET /query/cypher/run`, KNOWN_ISSUES Q58), open cursors and the planner cache, and no
      in-flight, CPU or heap gauge.
- [ ] **OpenTelemetry support** *(0.20.0, moved from 0.19.0 on 2026-12-22; added 2026-12-17; today none: the engine emits no OTel signals, only the Prometheus-format
      `/fuse/metrics`)*: traces for a query (request, plan, each OpenSearch call, cursor page) and the same metrics as
      OTLP, so one collector (an ADOT or OpenTelemetry Collector sidecar, see `docs/deploy/aws.md`) can send them to
      CloudWatch, X-Ray or any OTLP backend. Open questions: the OpenTelemetry Java agent against the SDK in code, span
      attribute names (no query text or row values by default), sampling, and the cost per request, not measured.
- [ ] **Engine CSV load streaming** *(added 2026-12-18, from the 750,000-row standing-domain run)*: stream the engine's CSV load (the engine heap decided the
      750,000-row result, see above). With it: an out-of-memory exit flag (the engine exits instead of staying half alive) and a heap gauge in the
      load report. The out-of-memory exit flag and the heap gauge are done (#482), and so is bounding the pages a cursor keeps; the CSV load streaming is done (#493).
- [x] **AWS smoke at 3 data nodes and on larger data** *(owner's decision 2026-12-18; done 2026-12-22 and 2026-12-23)*: three runs on 3 data nodes with 10,000,500-row loads, recorded in the benchmark report (#506, #509, #514); the latest passed 64 checks and failed 1, the 10,000,000-row projection, which #516 (Q70) now targets. **Not rerun:** a 10-million-row rerun to confirm #516 is optional and not run (the AWS domain is deleted for now). AWS cost not measured. Smoke fixes along the way: #501, #503, #504, #507, #510, #512.
- [ ] **1 TB multi-node, multi-engine run on EC2** *(0.20.0; planned)*: sized in [SIZING_1TB.md](../benchmarks/SIZING_1TB.md), redone on 2026-12-23 for 9 data nodes and 3 engines, one per AZ (#513: bytes per row from the 10M run, an extrapolation; Terraform part 1: VPC, OpenSearch VPC domain, engine role, budget). **Part 2 (engine and loader instances, the internal load balancer, an SSM-dispatched workflow) is still to do in 0.20.0.** Nothing has run on the 1 TB shape; AWS cost not measured.
- [x] **F2.2 variable-length paths, S3 to S5 and MCP streamable HTTP** stayed in 0.19.0 and are done (see below); **S6, S7 with vectors, F35.3b PR B and C** moved to 0.20.0 on 2026-12-22; F35.3b PR B and C moved on to 0.21.0 on 2026-12-25 (see the table above).
- [ ] **Load-aware router** *(not built; the load report is in)*: a router that weights engine nodes by that heartbeat, built only if measurements show that the
      load balancer's least outstanding requests is not enough.
- [ ] **AWS smoke runs on a cluster, after the 0.18.0 release** *(added 2026-12-17; not run so far)*: (1) several engine
      tasks: the `engine_tasks` input (2 or 3 engines behind a balancer) has run only as a one-runner rehearsal, never on
      AWS; (2) a multi-node OpenSearch domain (two or more data nodes, then multi-zone and dedicated masters): every
      AWS run so far used one data node. Each run needs the owner's explicit word and an estimate card first (AWS cost
      not measured).
- [ ] **AWS smoke run on separate Fargate tasks** (several engine tasks behind the real load balancer), a separate go-ahead from
      the owner; the one-runner run measures balancing, not scale-out.

### 0.17.0 gaps (reviewed 2026-12-14; 0.17.0 was released 2026-12-15 with the items below still open as noted)
What the plan above does not cover, from a review of main after #373. Checked against the ROADMAP and the code where stated.
- [x] **Evidence that graph retrieval helps** *(must)*: built and measured once (2026-12-14, S7 below,
      [`examples/openalex/evidence`](https://github.com/YANG-DB/yang-db/blob/main/examples/openalex/evidence/README.md)):
      30 relationship questions and 6 controls on a 2,000-paper OpenAlex set, plain k-NN documents against knn + pattern +
      subgraph from the same start, one CI run. Graph retrieval helped on relationships the documents do not hold
      (citations, co-author papers) and tied on what they do; truth uses the same edges the graph reads, one dataset and
      one run, so the notes may say it helped on this set, not in general. Bedrock comparison and an LLM in the loop open.
- [ ] **The new features on AWS** *(must)*: knn (F16), budgets (F26), the subgraph cursor (F27) and the MCP server (F28) have run
      only in the Docker rehearsal; the smoke test has not checked them on a managed domain, and run 8's projection at scale
      did not finish. The 0.16.0 release also shipped without the smoke test. Needs the role-and-workflow PR first
      (Run 9 above), then a run (the owner's fresh word and an estimate card). Run 9 checks the REST routes the MCP tools call; the `fuse-mcp` process itself moves to 0.18.0.
- [ ] **AWS benchmark report at three scales** *(must, built, waiting for real runs)*: the smoke test has scales `off` (reported as small),
      `medium` (one `m6g.large.search` node, 50 GB gp3, 250,000 rows) and `large` (same node, 100 GB, 1,000,000 rows); `huge` later is one
      more block in `smoke.sh` and one entry in `benchmark_report.py`. `smoke_checks.py --results-json` writes measured numbers only (no run
      id, endpoint, account, role or address; a test scans for them), the workflow uploads it as an artifact for 14 days and never prints
      it, a person commits it as `docs/benchmarks/aws/<scale>.json`, and `benchmarks/report/benchmark_report.py` renders
      [docs/benchmarks/aws.html](../benchmarks/aws.html) (CI `--check`). Open: no run is committed yet, so the page says "no run recorded
      yet"; the AWS cost of a run is not measured; huge.
- [x] **How an agent gets a query vector** *(decided 2026-12-14: out of scope for the engine; best practice for clients written, [query-vectors.md](../info/query-vectors.md))*: checked in `fuse-mcp` and `docs/info/mcp.md`: no embedding step
      and no mention of `knn` or vectors, so an agent that wants a similarity start must bring a vector from elsewhere.
      Options: document the pattern, let the tool take text and call a configured embedding model, or say it is out of scope.
- [x] **The MCP server and budgets** *(moved to 0.18.0, decided 2026-12-14: MCP is a large scope, F28 itself stays in 0.17.0)*: checked: the server has no budget parameter (F26 caps apply as the
      engine's configured caps only), and the docs now carry a note that data returned to an agent is untrusted text (done 2026-12-17; the server
      does not filter it). Decided 2026-12-17: a call may raise as well as lower the caps (below). The server's reported version now
      follows the pom (a test fails on drift). Moves to 0.18.0 with the other MCP follow-ups (the 0.18.0 row above).
      **Budget parameter in a PR (2026-12-17, branch `feat/mcp-budget-param`):** `run_cypher` takes an optional `budget`
      (`maxNodes`, `maxFrontier`, `maxEdgesPerNode`, `timeoutMs`, `onBreach`), sent in the cursor request of
      `POST /fuse/query/cypher` (the GET run route takes none); no budget keeps the GET call unchanged. The owner decided
      (2026-12-17) a call may raise as well as lower a limit; the engine's caps stay the ceiling, as today: the engine
      takes the lower of its cap and the value asked (`TraversalBudget.effective`), so a value above a cap runs at the cap,
      without telling the caller (flagged, engine unchanged). Zero, negative, fractional and unknown limits are refused
      before a call; a 422 breach is a tool error. The read tools (`explain_cypher`, the projection tools) run no
      traversal, so they take no budget. [mcp.md](../info/mcp.md#traversal-budgets).
- [x] **MCP agent guidance: help the agent write the Cypher** *(owner decision 2026-12-17: no English-to-Cypher in the server; the agent writes it; PR open, 0.18.0)*: the server now offers resources `yangdb://guide/cypher` (what the engine accepts and refuses, each point backed by a refusal test, with worked examples: one hop, two hops, filter, text search, count through `projection` + `aggregate_projection`, subgraph through `paths`), `yangdb://ontologies` and `yangdb://ontology/{ontology}` (the same data as `list_ontologies` and `get_ontology`, one implementation); an engine or guard refusal now arrives with the original text plus a `Hint:` line naming the nearest supported form. No model call, translator or provider. Still open: a `knn` example (needs `search_by_text`, not on main), and the cheat sheet follows the engine as F2.2 and F39 to F44 land.
- [ ] **Not in 0.17.0, to say so in the notes** *(small)*: several `MATCH` clauses, `WITH`, `OPTIONAL MATCH` (F39 to F41, Q35:
      a knn query is one `MATCH`); ordering multi-hop results by the knn score (F34.4b) and hybrid text-plus-vector
      scoring; variable-length paths (F2.2, planned for 0.18.0), the usual "everything within N hops" expansion; writes
      (F6) and streaming loads (F10); per-tenant or per-agent isolation (F14); cursors that survive a restart (F35.3b).
- [ ] **Open issues to list in the notes** *(small, 2026-12-14)*: Q52 is fixed (2026-12-15: a text condition AND-ed
      with `knn` is folded into the knn filter, so the k nearest among the matches come back; e2e checks it), Q53 is fixed (2026-12-15: a refused traversal budget answered HTTP 500 on
      `POST /query/cypher`; now 422 on every route, a client-visible status change to list in the notes) and Q54 (the Docker e2e fails now and
      then on steps that pass on a re-run: HTTP 429 on scroll in the auth step, one dropped connection in the concurrency
      check, a non-fatal 400 in the bench; cause not confirmed). Both Q52 and Q53 are fixed before the cut.
- [ ] **Release prep** *(about 2 units, Sonnet)*: poms, notes, site, timeline, tag and `release/0.17.x`; not scheduled yet.
      Dependabot alert #101 (micrometer-core DoS, high) is fixed by pinning 1.15.12 (was 1.13.6); no patched 1.13.x or 1.14.x exists.
- [ ] **Undecided**: F29 is built for 0.17.0 (2026-12-14, the `neighbourhood` cursor); F25 is in 0.17.0
      (spreading activation on the `subgraph` cursor; personalized PageRank not done); F52, F53 and F54 are ideas only.

When a release ships, its row moves into a "Release x.y.z ✅" section below and the timeline page gets a dated entry.

**Week of 2026-12-07:** 0.15.0 shipped on 2026-12-08 (`shortestPath()` only from F2; translate-only TCK numbers) and 0.16.0 on 2026-12-09
(F15, F35.1–F35.2, F10a, the F1 note), within $300 and at most 3 agents at once. Plan: [agents/WEEK_PLAN.md](agents/WEEK_PLAN.md).

### Merged since 0.18.0 was tagged (2026-12-18, one line each)
- [x] 2026-12-18 #445 release prep 0.18.0; #446 release date and coverage; #447 after the release: main to `0.19.0-SNAPSHOT`, site and docs.
- [x] 2026-12-18 #448 benchmarks moved to `benchmarks/` (`engine`, `report`), behaviour unchanged.
- [x] 2026-12-18 #449 AWS smoke: multi-node domain option (built, not run).
- [x] 2026-12-18 #450 benchmark page redesigned: interactive charts, run switcher, multi-engine panel.
- [x] 2026-12-18 #451 1 TB benchmark sizing plan ([SIZING_1TB.md](../benchmarks/SIZING_1TB.md); plan only, nothing run).
- [x] 2026-12-18 #452 stale root files removed.
- [x] 2026-12-18 #453 AWS smoke: bulk load in bounded requests, and a record of why a bulk load failed ([investigation](../benchmarks/BULK_LOAD_INVESTIGATION.md)).
- [x] 2026-12-18 #454 AWS smoke: `use_existing_domain` (a standing domain, never deleted).
- [x] 2026-12-18 #455 AWS smoke: a standing domain runs the medium or large workload, the engine version is checked, small-standing benchmark recorded.
- [x] 2026-12-18 #456 AWS smoke: `engine_image` input runs the published image instead of building.
- [x] 2026-12-18 #457 AWS smoke: `engine_heap` input.
- [x] 2026-12-18 #458 benchmarks: the large standing-domain run (750,000 rows, 2 GB engine heap) recorded, engine heap shown in the report.
- [x] 2026-12-19 #460 AWS smoke records storage: the size on disk of the `horse` index and bytes per row in `results.json` (measured after a refresh, before any force-merge; a failed read is an info row, never a failure).
- [x] 2026-12-19 #461 CI: scripts-only PRs (smoke scripts, benchmark report, `docs/benchmarks`) skip Build & test and Docker e2e, next to docs-only PRs.
- [x] 2026-12-19 #462 AWS smoke: a standing domain may have several data nodes; `data_nodes`, `zone_aware` and `dedicated_masters` declare its shape and the attach step refuses a mismatch; the domain is never created, resized or deleted.
- [x] 2026-12-18 **0.18.0 released** (image `ghcr.io/yang-db/yang.db:0.18.0`); the published-image e2e passed.
- [x] 2026-12-18 **AWS smoke findings.** Multi-engine run: 3 engines balanced on one runner (not scale-out). Standing-domain run: 750,000 rows
      loaded in 3 requests of 250,000 (one request failed twice before the load was chunked). A 1 GB engine heap was too small for the
      queries after that load; a 2 GB heap passed. The heap is inferred as the cause because the same checks passed when only the heap changed;
      no heap was measured. Recorded in the benchmark report (merged as #458).
- [x] 2026-12-19 **Q61** a large result no longer fills the engine heap: each search kept every hit it had read (javaslang
      `Stream.flatMap` keeps its source's head), so 2,000,000 rows filled a 2 GB heap in pages of 10,000; 8 places now read
      through an `Iterator` and a 300,000-row scan stays flat. Rerun on AWS 2026-12-19 (2,000,000 rows, 2 GB heap): 62 checks passed, 0 failed; the 2M projection saved 2,000,500 rows and read back in 2,001 pages; concurrency 50 of 50 right at 12.7 q/s. Counting Horse in pages of 10,000 still takes about 125 s. The benchmark report (`docs/benchmarks/aws.html`) now shows this run in place of the 750,000-row one.
- [x] **2,000,000-row run on the standing domain** (r8g.medium, 2 GB engine heap, before the Q61 fix): load 2,000,000 rows in 8 requests of 250,000, 97.0 s, 20,609 rows/s, 0 failed; the `horse` index held 146,351,013 primary bytes for 2,000,500 docs, 73.2 bytes per row (1 shard, 0 replicas, measured after refresh, before force-merge); 57 passed, 6 failed, 30 info. The six failures came from Q61 (search hits kept in memory), already fixed on main; the page-retention cost found on top of it is smaller but real, now bounded by #482.
- [x] 2026-12-22 #479 [why the 2,000,000-row run failed six checks](../benchmarks/LARGE_RUN_2M_FAILURES.md) (investigation, docs only; a cursor keeps every page it served until the query expires).
- [x] 2026-12-22 #480 F51.1 design note ([F51_1_FILTER_ENTITIES.md](F51_1_FILTER_ENTITIES.md)).
- [x] 2026-12-22 #482 engine cursor page memory: a cursor keeps its newest page and at most `fuse.cursor.keptPageBytes` (16 MiB by default) of earlier pages' rows, a released page is re-read from its saved copy or answers 404 with the reason, a finished read is released after `fuse.cursor.doneTtlMillis` (60 s), `/fuse/metrics` has the JVM heap gauges (`jvm_memory_*`), and the engine starts with `-XX:+ExitOnOutOfMemoryError`.
- [x] 2026-12-22 #483 **F51.1 filter entities**: a mapping of kind `Filter` (`of`, `query`) names a subset of an entity's documents (`CancelledFlight` of `Flight`); the query is ANDed into every search on it, checked against an allow-list at registration, and an older engine refuses a provider that carries one.
- [x] 2026-12-22 #485 the AWS smoke records failure messages (`checks.failure_messages`, UUIDs masked), so a failed check says why in the results file.
- [x] 2026-12-22 #486 standing-domain spin-up and tear-down workflows (`aws-domain-up`, `aws-domain-down`): an instance-type short list, domains named `yangdb-smoke-` plus a secret suffix.
- [x] 2026-12-22 #487 run ids and the deployer role name removed from public files.
- [x] 2026-12-22 #488 **planner count cap**: planner start counts are exact above 10,000 (the count asks OpenSearch for the exact hit total).
- [x] 2026-12-22 #491 the benchmark report, Cypher compatibility and AWS topology pages now carry the favicon.
- [x] 2026-12-22 #492 **F2.2 implementation plan** ([F2_2_IMPLEMENTATION_PLAN.md](F2_2_IMPLEMENTATION_PLAN.md)) with the owner's answers (all nine recommendations accepted): option B (a bounded `repeat()` plan op) behind a spike, option A as the fallback; Cypher semantics (all paths, relationships unique); an upper bound is required (`query.variableLength.maxHops`, default 5, allowed 1..8); a `maxPaths` budget (default 100,000, not measured, a starting value); a label and a filter on at least one end; positional intermediate tags; Cypher only in 0.19.0; the owner reviews the spike before PR 2. PR sequence: 1 spike, 2 translator, 3 plan op, codec and extenders, 4 GTA strategy, 5 `maxPaths`, 6 e2e, TCK and docs.
- [x] 2026-12-22 #493 **Engine CSV load streaming**: The CSV load reads, translates and sends one chunk at a time (`load.bulk.maxRows` rows). Heap measured in the PR for the stub-client harness only (not on the HTTP path, not on AWS); the HTTP body is still buffered by the web server; the answer still lists every stored id; a malformed CSV row mid-file now stores the earlier rows and adds a `CSV parse error` failure instead of a 400. Note (owner, 2026-12-22): the upload route is mostly a testing aid, since the common case is a user whose data is already in the indices.
- [x] 2026-12-22 #496 **F2.2 spike**: bulk `repeat()` over the discrete controllers works; option B (one unipop fix) chosen.
- [x] 2026-12-22 #497 F2.2 PR 2: the Cypher translator reads `[:T*n..m]`, marks the query, refuses what the plan lists, and adds the key `query.variableLength.maxHops` (default 5, allowed 1..8).
- [x] 2026-12-22 #498 F2.2 PR 3: the `RelationRangeOp` plan op, its plan codec, the four extenders and a cost rule.
- [x] 2026-12-22 #499 F2.2 PR 4: the GTA strategy, pruning and cursor tags; **variable-length paths run**.
- [x] 2026-12-22 #502 F2.2 PR 5: the `maxPaths` budget, counted per level of a variable-length relationship (default 100,000, not measured, a starting value).
- [x] 2026-12-22 #505 F2.2 PR 6a: an e2e oracle that lists every walk and compares the engine's rows one walk at a time (66 checks: forms, cursors, paging, budgets, refusals); fixes **Q66** (the graph cursor answered 500 on a level node) and **Q67** (a `maxFrontier` breach with `fail` answered 201 with rows missing; now 422, for every query).
- [x] 2026-12-22 #508 F2.2 PR 6b: the docs for variable-length paths and the cursor-by-budget table ([cypher-return.md](../tutorial/sample/dragons/cypher-return.md#variable-length-paths), [traversal-budgets.md](../tutorial/sample/dragons/traversal-budgets.md#budgets-on-a-variable-length-query)).
- [x] 2026-12-22 AWS smoke fixes for a standing domain: #501 (the composable template that hid the engine's mappings removed; the shard listing scoped), #503 (a stale template removed on an existing domain), #504 and #507 (query commas sent percent-encoded; `maxNodes` and `timeoutMs` raised for a bulk load; a 422 keeps budget, limit and hop).
- [x] 2026-12-22 #506 and #509 AWS smoke results of 2026-12-22 on 3 data nodes with 10-million-row loads, on the AWS results page.
- [x] 2026-12-23 #510 smoke: a failed projection keeps its cause; async projection with progress polling from 1,000,000 rows. #512 smoke: raises `opensearch.default_search_size` for a bulk load.
- [x] 2026-12-23 #511 **Q69**: a search with no limit of its own no longer ends in silence at `opensearch.default_search_size`; it follows the cursor's `onBreach`: HTTP 422 (budget `scanLimit`) or the first N rows flagged `truncated`. Exactly N rows with nothing left is complete.
- [x] 2026-12-23 #516 **Q70**: a long async projection no longer loses its query and scroll after the 300 s ttl (a busy cursor counts the query as used); the progress error keeps its causes. Not rerun at 10,000,000 rows on AWS.
- [x] 2026-12-23 #514 the third 3-node 10M run on the AWS results page: 64 passed, 1 failed (the projection #516 targets). Load 407.3 s (24,550 rows/s; the earlier runs 21,997 and 13,820, cause of the variance not known).
- [x] 2026-12-23 #513 1 TB plan redone for 9 data nodes and 3 engines, with Terraform part 1 (VPC, OpenSearch VPC domain, engine role, budget); part 2 is in 0.20.0.
- [x] 2026-12-23 #515 **MCP streamable HTTP** (spec 2025-11-25): `YANGDB_MCP_TRANSPORT=http` serves the tools at `/mcp`; off by default, loopback by default; the caller's key is checked with the engine's `whoami`. Follow-ups open as listed in the PR: the 2026-07-28 revision (stateless) is not implemented; its fallback was tried with real clients on 2026-12-24 (#547: three clients fall back to 2025-11-25) and found Q74.
- [x] 2026-12-23 #517 **engine load report**: in-flight requests, CPU, heap and latency p50 in `/fuse/metrics` and the heartbeat; queue depth omitted.
- [x] 2026-12-23 #518 **Q57**: the OpenAPI spec documents the 404 of the list-pages route.
- [x] 2026-12-23 #520 **S3 IMDb** showcase: loader (the repo ships no IMDb data), a generated stand-in, `CoStar` and `WorkedWith` computed by the loader, 13 queries, an e2e check and the page `docs/examples/imdb/`. #522 the written walkthrough.
- [x] 2026-12-23 #519 **S4 LDBC SNB** at SF0.1 (not the SF100 scale test; nothing measured or compared): loader, ontology (11 entity and 15 relationship types), 11 queries, three of them with variable-length paths, an e2e check and the page `docs/examples/ldbc/`. #523 the written walkthrough.
- [x] 2026-12-23 #521 **S5 fraud** showcase: a seeded generator with planted rings, a layering chain, smurfing and a device farm, 11 queries, an e2e check with budget cases, and the page `docs/examples/fraud/`.
- [x] 2026-12-23 #524 the **fraud written walkthrough** ([docs/tutorial/sample/fraud/README.md](../tutorial/sample/fraud/README.md)).
- [ ] Showcases S3 to S5: **e2e recorded results and preview images are still missing** for the three pages (no recorded answers committed for the pages; no e2e run against a real engine is recorded in these PRs' descriptions, which say Docker was down).

### Remaining for 0.19.0 (2026-12-23)
- [x] Release prep (this PR, `release/0.19.0-prep`): poms (26) and the MCP server version set to `0.19.0`, notes [v0.19.0.md](../releases/v0.19.0.md), the releases page (a 0.19.0 column and three rows), the timeline (planned 0.19.0 became the entry; the rest is a planned 0.20.0), the site's Done list, a stale line in the AWS guide. Not measured: coverage, AWS cost.
- [x] Date and coverage PR (this PR): release date 2026-12-23 and 63.9% line coverage (JaCoCo, CI coverage artifact of main 1c54816; +1.7 points against 0.18.1's 62.2%); `docs/coverage-history.json` has the 0.19.0 row.
- [x] The release itself: v0.19.0 tagged and published 2026-12-23 (branch `release/0.19.x`, image `ghcr.io/yang-db/yang.db:0.19.0`).
- [x] The post-release PR to main (this PR: `release/0.19.x` is already contained in main; main to `0.20.0-SNAPSHOT`, site, PROJECT.md and the AWS guide to 0.19.0). The published-image end-to-end run passed. `clients/python` recordings keep their recorded version.
- [x] 2026-12-28 **AWS slicing with shard counts**, 5,000,000 rows, 3 data nodes of r8g.2xlarge.search, OpenSearch 3.9, one round per case, no engine ([SLICING_5M](../benchmarks/SLICING_5M.md#second-run-more-shards-on-r8g2xlargesearch-2026-12-28), [page](../benchmarks/aws.html#ec2-shards-standing)). Rows/s with 1, 2, 4, 8 workers: PIT slice into an index per worker 54,219 / 51,431 / 104,866 / 195,189; load-order ranges into an index per worker 55,759 / 112,090 / 222,432 / 300,829; one shared index with 1 shard 56,186 / 105,939 / 144,909 / 150,406, 2 shards 58,249 / 114,519 / 221,281 / 303,116, 4 shards 56,208 / 113,328 / 224,064 / 235,127 (a dip at 8 workers, unexplained), 8 shards 57,031 / 113,591 / 224,451 / 304,174; 19,948 rows/s with 1 bulk in flight. Reading: a shared index with 2 or more primary shards scales like an index per worker, so the split may not need an index per engine; the [split design](F35_PROJECTION_SPLIT_DESIGN.md) records it. Domain CPU and write queue not measured; AWS cost not measured.
- [x] 2026-12-28 **AWS 20,000,000-row calibration**, 3 data nodes of r8g.2xlarge.search with 250 GB volumes, engine host m7g.2xlarge, 8g heap ([page](../benchmarks/aws.html#ec2-20m-standing)): 20,000,000 rows in 646.5 s (30,935 rows/s), 0 failed; 1 shard, 0 replicas, 71.6 bytes per row (71.9 after a 100,000-row projection; total store 1,432,676,465 bytes); the projection index 9.8 bytes per row; about 2 GB of 264 GB used on the busiest node; 4 checks passed, 0 failed. **Estimate, not measured:** 100 GB is about 1.4 billion rows at that size, about 12.5 to 13.5 hours on one stream ([LOAD_100GB_PLAN](../benchmarks/LOAD_100GB_PLAN.md) now uses the measured size). AWS cost not measured.
- [x] 2026-12-29 **Model prices**: Opus 5.6 and Sonnet 5.6 added to `agent_cost.py` and the [model table](agents/EFFICIENCY.md) (same prices as 5.5, from Anthropic's published pages); the cost report no longer leaves their calls unpriced.
- [x] 2026-12-29 **GCP 10,000,000-row smoke** (step 1 of the [Google Cloud plan](../benchmarks/GCP_BENCHMARK_PLAN.md)), self-managed OpenSearch 3.10.1 on GKE, 3 x n2-standard-4 ([results](../benchmarks/gcp/README.md#second-run-10000000-rows-2026-12-29)): SMOKE PASS, no failed check. 10,000,000 rows in 437 s (22,870 rows/s) in 40 requests of 250,000, 0 failed; 86.1 bytes per row right after the load (69.7 at the end of the run; the difference from AWS's 71.6 is not investigated); counting all rows in pages of 10,000 took about 485 s (1,002 pages); projection of 10,000 rows: 781 ms to read back against 1,568 ms to run again, aggregate 49 ms; of 100,010 rows: 6,152 ms against 7,115 ms, aggregate 71 ms; first page of 10 Horses 130 ms (median); after an engine restart the system counts were equal and cursors made before it were refused with 409. Steps 2 and 4 of the plan not run in this run (step 3 ran later, see the 100M entry); cost not measured.
- [x] 2026-12-29 **F18 slices 1 to 3** (#616, #622, #627), see F18 above. The aggregation benchmark ([AGG_BENCHMARK_PLAN](../benchmarks/AGG_BENCHMARK_PLAN.md), built in #614, #620) ran on AWS at 1,000,000 rows on 2026-12-29: 37 cases, all correct ([results](../benchmarks/aws.html#agg-1m-standing)). 10,000,000 and 100,000,000 rows **not run**; the Google Cloud harness is built and not yet run.
- [x] 2026-12-29 **Engine fixes in 0.22.0** ([KNOWN_ISSUES](KNOWN_ISSUES.md)): Q96b (#628) a `graph hierarchy` page size no longer counts earlier pages, so a client repeating one size reaches the end; Q97 (#609) a lowered `LIMIT` flags only the last page of a `graph` cursor; Q98 (#610) a page names its own cursor, not the query's latest; Q99 (#616, with its own branch) a hop returns both nodes with all their properties; Q102 (#627) a refusal thrown while a page is read answers its own 400 or 422, not 500. Open: Q100 (`default_search_size` cast to 32 bits); Q101 is fixed as an opt-in setting (see the next lines).
- [x] 2026-12-29 **AWS 40,000,000-row load sweep** (OpenSearch 3.9, 3 x r8g.2xlarge.search, 6 shards, engine host m7g.2xlarge, 8g heap; [page](../benchmarks/aws.html#ec2-sweep-40m-standing)): 10,000,000 rows per step in requests of 250,000: 1 stream 49,438 rows/s (202.3 s), 2 streams 90,907 (110.0 s), 4 streams 171,727 (58.2 s), 8 streams 259,939 (38.5 s). 0 failed rows, the domain count matched after each step, 0 write rejections; domain CPU 45% and heap 48% after 8 streams. **Go** (the rule was 90,000 rows/s at 4 or 8 streams). Engine CPU and heap were not measured; one run per step; cost not measured.
- [x] 2026-12-29 **AWS aggregation benchmark, 1,000,000 rows** ([page](../benchmarks/aws.html#agg-1m-standing), [plan and results](../benchmarks/AGG_BENCHMARK_PLAN.md#results-at-1000000-rows-aws-2026-12-29), [file](../benchmarks/aws/agg-1m-standing.json)): OpenSearch 3.9, 3 x r8g.2xlarge.search, engine on m7g.2xlarge with 8g heap (image 0.22.0), 6 shards, 1 load stream; 1,000,000 Horse rows and 1,000,000 edges of each of two types loaded in 238.2 s (Horse 24.1 s, 41,494 rows/s). 37 cases, all `ok` and correct against the OpenSearch reference; smoke part 5 passed, 0 failed, 13 info. Medians of 3 warm runs: counts 104 to 179 ms; pushdown 93 to 155 ms against 13.5 to 14.0 s folded in the engine; sum, avg, min, max 94 to 319 ms; one hop 40.0 s, two hops 62.7 s. The key of 1,000,000 values hits `maxGroups` 10,000 and is flagged truncated by design; its calibration read 1,001,963 distinct values against 1,000,000 expected (cause not stated in the file). **Two attempts failed before this pass:** a file not shipped to the instance (#643), then the calibration bug (#646). **10,000,000 and 100,000,000 rows not run;** the Google Cloud harness is built and not yet run. Not measured: engine heap peak, GC, bytes OpenSearch read, OpenSearch took time of the engine's own searches, cost.
- [x] 2026-12-29 **AWS 100 GB load** (1,400,000,000 rows, 8 streams, 6 shards, 0 replicas, same domain and engine host; [page](../benchmarks/aws.html#ec2-100gb-standing), [plan](../benchmarks/LOAD_100GB_PLAN.md#results-2026-12-29)): 5,309.2 s, 263,691 rows/s, 5,600 requests of 250,000, 0 failed rows; seconds per request p50 6.7, p95 9.6; the count matched at 140,000,000 rows (492.7 s) and 700,000,000 (2,564.9 s). Primary store 133.7 GB, 95.5 bytes per row right after the load (71.6 on AWS at 20M rows with 1 shard, 86.1 on Google Cloud at 10M; another shape, not investigated); the busiest node 17% full. Projection (a filter that picked 11,200,000 rows): write 405 s, normal run 622 s, read-back of 11,200 pages 1,311 s, first page p50 62 ms, aggregate p50 156 ms, 0 rejections. 7 checks passed, 0 failed, 13 info. The plan said 3.1 h for the load; it took 1.5 h. **Not measured:** engine CPU and heap, latency under load, cost. The aggregation benchmark ran separately, see the next entry.
- [x] 2026-12-29 **Sortable run table on the AWS benchmark page**: the row of run buttons is replaced by one "All runs" table (one row per run file; date, kind, rows, load rows/s, bytes per row, shards, OpenSearch, instance, checks, result, and optional columns), with sortable headers, a text filter, filters for kind, OpenSearch version and result, a column chooser, and a row click that shows that run's charts (the address keeps the run). Values come from the run files; a missing field is a dash. Generated by `benchmarks/report` ([page](../benchmarks/aws.html#runs)).
- [x] 2026-12-29 **More 0.22.0 fixes** ([KNOWN_ISSUES](KNOWN_ISSUES.md)): Q104 (#633) a `graph` cursor repeats the whole graph once on its first page without rows and then answers empty pages, so the Python client's `pages()` ends (**needs engine 0.22 or later**; against an older engine it still does not end); Q103 (#634) a search OpenSearch answered only in part (a failed shard, a time limit) is now an error, not a complete-looking answer (**changes answers**: a query over several indices where one cannot run it fails where rows were silently missing); Q101 (#635) the opt-in setting `load.bulk.inFlight` (1 to 8, default 1) keeps several bulks of one load in flight, **its gain not measured**; Q105 (#636) the `graphHierarchy` cursor keys entities by type and id (**changes answers** for ids shared by two types; it was not fixed in 0.16.0); Q106 (#639) `maxNodes` counts per page for a `graphHierarchy` plain scan too (only the `graph` cursor is excluded), so paged and one-page reads return the same rows, and a page with more nodes than `maxNodes` is still refused (422) or flagged truncated; #637 a flaky loader interrupt test fixed (failed bulks are listed by number).
- [x] 2026-12-29 **AWS harness** (#619, #620; built 2026-12-28, run on 2026-12-29: see the 40M sweep, the 100 GB load and the aggregation benchmark below): `load_streams` (1 to 8 load requests at once), `index_shards`, `load_sweep` (1, 2, 4, 8 streams in turn), partial results kept when a stream fails, and the aggregation benchmark's own row count `agg_rows` with ids above the load's range ([LOAD_100GB_PLAN](../benchmarks/LOAD_100GB_PLAN.md) PR 1).
- [x] 2026-12-29 **Google Cloud harness** (#615, #624): `gke.sh` takes `BULK_ROWS` up to 10,000,000 (run, see above) and up to 100,000,000 (plan step 3, partial: one OpenSearch pod, no slicing, a disk check before the first cloud call). **The first 100M run (2026-12-28/29) failed** in its check phase (100,000,500 documents loaded in about 74 minutes, no results file; probable cause the client pod running out of memory in the full count, not established; [plan](../benchmarks/GCP_BENCHMARK_PLAN.md#first-run-failed-2026-12-2829)). #645 wrote partial logs and capped the read-back (`READ_BACK_CAP`, default 10,000,000 rows). **The rerun passed (2026-12-29)** ([results](../benchmarks/gcp/README.md#third-run-100000000-rows-2026-12-29), [report](../benchmarks/gcp.html#gke-100m)): SMOKE PASS and FRAUD PASS, 100,000,000 rows in 3,889 s (25,714 rows/s) in 400 requests of at most 250,000, 0 failed; 100,000,500 documents, 9,041,433,370 bytes primary (90.4 bytes per row, 1 shard, 0 replicas); no write or search rejections; projections of about 100,000 rows: 54,668 ms normal run, 10,552 ms write, 4,867 ms read-back; the full count of every row is not measured (skipped above 10,000,000 rows); cluster deleted (from the harness output); engine image 0.20.0 with the #645 harness, so nothing about the 0.22.0 engine; cost and total wall time not measured; one OpenSearch pod, so 3 data nodes and slicing remain open.
- [x] 2026-12-29 #623 results: AWS K-shard slicing and the 20M calibration (above) and the GCP 10M smoke are on the benchmark pages. Dates are UTC: the GCP 10M run started on 2026-12-28 local time and ended on 2026-12-29 UTC.
- [x] 2026-12-29 #629, #630 [shared cloud benchmark spec](../benchmarks/CLOUD_BENCHMARK_SPEC.md): tests, inputs, result keys and per-cloud status for AWS, Google Cloud and Oracle Cloud, a self-managed Kubernetes column and the EKS port **G10** (idea, not tried; no cluster or manifest exists), and an operator note. Nothing run on Oracle Cloud or EKS.
- [x] 2026-12-29 #625 mapping tutorial: a section on mapping fields that are grouped, counted or summed ([map for aggregation](../tutorial/map-your-indices.md)). #626 F56 sketches added as an idea (above).
- [x] 2026-12-23 Home page (`docs/index.html`): cards and links for the IMDb, LDBC and fraud showcase pages next to Traces, Flights and Dragons (text-only cards: no preview images exist and none were faked; no recorded answers on the pages yet); the 0.19.0 line says released instead of "prepared, not tagged".
- [x] 2026-12-23 Home page: the IMDb, LDBC and fraud cards now show hand-made SVG illustrations (`docs/examples/assets/*-icon.svg`, marked as illustrations, not query output) instead of the type strip, and all six cards sit in one row on wide screens (3 by 2 below 1100 px, 2 columns on phones).
- [x] 2026-12-23 Stale "not ready" claims fixed: API auth (site and overview "Look elsewhere when" now name the true limit, no JWT/OIDC; overview AWS paragraph; PROJECT.md Security; ECS template), full-text in Cypher (overview), the MCP embedding and engine gauge notes (MCP docs, AWS guide).
- [ ] Optional: a 10-million-row AWS rerun that confirms #516 (needs its own go-ahead; not run; the AWS domain is deleted).
- [ ] 2026-12-23 **0.20.0 plan, a proposal for the owner** ([RELEASE_0.20_PLAN.md](RELEASE_0.20_PLAN.md)): candidates with units, models, cost and AWS need, waves, a date derived from the estimates, and the decisions to make. Nothing decided; all costs are estimates.
- Q60 (first part: an `Agg` reads back; the plan read-back part is fixed later, see #575 below), Q61, Q62, Q65, Q68 to Q74 are fixed on main in 0.20.0-SNAPSHOT (see "Merged since 0.19.0" below); Q64 to Q67, Q69 and Q70 were fixed earlier. **Q74** (the MCP HTTP server answered SDK-transport errors with a serialized Java exception) is fixed on main (#554); accepted risks are listed in KNOWN_ISSUES. Open owner decision: whether an unreadable partition date fails only its row (Q62). Decided 2026-12-26: `Agg` stays listed in the V1 schema.

### Merged since 0.19.0 (main was 0.20.0-SNAPSHOT until the release-prep PR; checked against `git log origin/main` and the PRs on 2026-12-24)
- [x] 2026-12-23 #531 claims review (stale auth and "not ready" claims), #536 the remaining stale claims (ECS blueprint wording, trust store, Cypher clause list, past-due plans), #532 KNOWN_ISSUES (Q71 to Q73, TS1).
- [x] 2026-12-23 #534 and #538 the 0.20.0 plan proposal ([RELEASE_0.20_PLAN.md](RELEASE_0.20_PLAN.md); nothing decided by the plan itself; #538 adds a research item, slicing one projection across engines).
- [x] 2026-12-23 #533 **projection phase timers**: `GET /fuse/query/{id}/projection/progress` also reports `readNanos`, `engineNanos` and `writeNanos` (new, additive); [PROJECTION_TIMING.md](../benchmarks/PROJECTION_TIMING.md). Measured on one local OpenSearch node, not AWS: a scan spent 61% of its time writing. Recommendation: no plugin now.
- [x] 2026-12-23 #535 **parallel bulk writes**: a projection keeps up to `fuse.projection.bulk.inFlight` bulks in flight (default 4; 1 waits for each bulk as before); a bulk refused with 429 is sent again. Local single node, 10,000 rows per bulk, medians of 3: scan of 1,000,500 rows 29.5 s to 15.9 s, traversal of 287,575 rows 21.9 s to 15.9 s. **AWS: not measured.**
- [x] 2026-12-23 #539 **AR1** (`fuse-test-framework` is test scope; the runnable server's `lib/` no longer carries it) and **TS1** (the six 5,000-row test configs documented; no test depends on them).
- [x] 2026-12-24 #537 **Q60**: a saved query whose ASG holds an `Agg` reads back; a posted `Agg` is refused with a message naming `FunctionRelProp`, not ignored. The decision on listing `Agg` in the V1 schema was made 2026-12-26: it stays listed. This PR did not make a new cursor work after a restart: see #575.
- [x] 2026-12-24 #540 **Q68** (a plain scan counts `maxNodes` per page) and **Q73** (a `LIMIT` above `opensearch.max_search_size` is flagged `truncated`, on the last page only); #541 **Q72** (an async projection runs under its cursor's budget; its progress says when rows were cut); #542 **Q62** (a CSV row that fails translation is reported in the load response); #544 **Q71** (the `fuse_node_info` heartbeat maps `data` as the object the engine writes); #546 **Q65** (the engine states its mappings and settings in the create request, so a composable template does not hide them; an index OpenSearch creates by itself on a first write and an index made before the upgrade still can be affected).
- [x] 2026-12-24 #548 **F47, class hierarchies only**: a query for a class matches its subtypes (`rdfs:subClassOf` as `parentType` on the entity type; `MATCH (a:Animal)` returns dragons and horses, each with its own type); a cycle in the hierarchy is refused with a 400. Relationship type and data property hierarchies are deferred (they need a new ontology field, and first the union of relationship types Cypher refuses today, Q9). Design note [F47_HIERARCHIES.md](F47_HIERARCHIES.md). Answers change for ontologies that already declare `parentType` (listed in the note). Open, unverified: Q79.
- [x] 2026-12-24 #543 **F35.4b docs**: the AWS blueprint without sticky sessions is written up in the AWS guide as **planned for 0.21.0, not built** (needs F35.3b PR B and C; its verification checklist is not run).
- [x] 2026-12-24 #545 **S6 ICIJ Offshore Leaks**: loader for ICIJ's CSV files, a **generated stand-in** in the repo (not ICIJ data, and not measured on the full database), 12 queries checked against an independent oracle (fuzzy start, variable-length paths, budgets), the page `docs/examples/icij/` with answers recorded from a real engine run, a [written walkthrough](../tutorial/sample/icij/README.md) and an e2e check.
- [x] 2026-12-24 #547 **MCP over HTTP checked with real clients**: the Python MCP SDK 2.3.0, the MCP Inspector CLI (2.13.0 and 2.20.0) and Claude Code 2.1.337 connected (auth none and engine auth); all three fall back from the 2026-07-28 revision to 2025-11-25. New **Q74** (fixed in #554): a protocol error written by the SDK transport (400, 404) was a serialized Java exception with a stack trace instead of a JSON-RPC error.
- [x] This PR: ROADMAP, the home page (an Offshore Leaks card, seven cards now), the timeline's S6 entry and the dashboard snapshot brought up to date; new open items flagged in KNOWN_ISSUES (Q75 to Q79). Not changed: `docs/deploy/aws/smoke/smoke.sh` still logs "a composable template hides the engine's mappings" for the standing-domain template deletion (a log and summary string, not a comment; true only for the two cases Q65 leaves).

- [x] 2026-12-24 #550 **F47 showcase page** `docs/examples/hierarchies/`: Animal above Dragon and Horse, 6 queries with recorded answers, the cycle refusal. Found while recording: an undirected hop from a class to another type is refused with a 500 where a 400 is right (**Q80**, open).
- [x] 2026-12-24 #551 **maxPaths cost measured** ([MAXPATHS_COST.md](../benchmarks/MAXPATHS_COST.md)): the default (100,000 partial paths per level per variable-length relationship) costs about 10 ns per path and does not show in query times; keep it on. It is **not a memory limit**: a `*1..3` paths query with 183,144 paths ran the 1 GB engine out of memory with the budget off or large, and two simultaneous queries each under the budget did too (3 of 3). Single local node, not AWS (**Q81**, open).
- [ ] 2026-12-24 Open candidates, **not decided, not built**: a cap across all running cursors, and a separate higher cap for `count` (from the maxPaths measurement).
- [x] 2026-12-24 #552 **recorded answers on the IMDb (13 of 13, generated stand-in), fraud (11 of 11, generated) and LDBC (10 of 11, real SF0.1) pages**, and preview images `docs/examples/assets/{imdb,fraud,ldbc,icij}-preview.jpg`. LDBC L10 is not recorded: 422 on the default maxPaths (**Q83**, open). `load_ldbc.py` got a User-Agent fix.
- [x] 2026-12-25 #554 **Q74 fixed**: the MCP HTTP gate answers an SDK-transport error (400, 404) with a clean JSON-RPC error instead of a serialized Java exception. Accepted risks: only `getWriter()` is intercepted; a thrown exception drops the held body; a non-`McpError` error body passing through unchanged is untested.
- [x] 2026-12-25 Owner decision: F35.3b PR B and C and the slicing research item move from 0.20.0 to a dedicated 0.21.0 (multi-engine); OpenTelemetry step 1 stays in 0.20.0 for now (decision pending; the sequencing constraint with F35.3b is gone). The 0.20.0 plan totals were reduced by the plan's own figures.
- [ ] 2026-12-24 New open items from the measurements: Q80 to Q84 (a 500 for a 400, merged: #555, see below; out of memory on large path queries; a possible `NullPointerException` on simultaneous first requests, unconfirmed; LDBC L10; loaders printing ok after an OpenSearch kill).
- [x] 2026-12-25 #555 **Q80** a query the validator refuses (for example `MATCH (k:Kingdom)-[o:OriginatedIn]-(a:Animal) RETURN *`) answers HTTP 400 with a readable message instead of 500, in V1, Cypher and the other languages, on the routes that create or run a query; the message also changed in `/validate` and `/plan`. `shortestPath()` probes kept 500 here (fixed afterwards in Q85, #563); `/plan`, `findPath`, `getVertex`, `getNeighbors` keep their status. The class hierarchies page now records the real 400.
- [x] 2026-12-25 The site's Done list is trimmed from 128 items to the 0.20.0 items, the 0.19.0 summary and a link to this file and the release timeline; every removed item is recorded in this file, docs/releases/ or the timeline. Checked in a headless browser: no page that fades content in on scroll left an element invisible (index, how-we-build, portfolio, timeline, zero-to-hero).
- [x] 2026-12-25 #563 **Q85 fixed**: a `shortestPath()` probe the validator refuses answers 400 (error code `Query`), was 500. Open follow-up: a probe that runs out of traversal budget answers 500 while the final page answers 422.
- [x] 2026-12-26 #560 post-release: main is `0.21.0-SNAPSHOT`; the 0.21.0 theme is multi-engine ([RELEASE_0.21_PLAN](RELEASE_0.21_PLAN.md)).
- [x] 2026-12-26 #562 `openapi_drift.py` skips `._*` (AppleDouble) files; **Q75 fixed** (`Error.budget` lists `maxPaths` and `scanLimit`; the Python client enum was edited by hand, no test ties the generated enum to the spec); **Q84 fixed** (the LDBC and OpenAlex loaders fail on failed rows); Q76 assessed, not fixed (depends on the Q62 decision; not reproduced).
- [x] 2026-12-26 #564, #565 the roadmap boxes on the site were invisible (the reveal animation never fired for the 22,600 px tall Done list); fixed. The Done list went from 128 items to 9; the rest lives in this file and the timeline. Other pages checked: no hidden blocks.
- [x] 2026-12-26 #566 favicon.ico, favicon.svg and apple-touch-icon on all 21 site pages; three generated pages' generators and tests updated.
- [x] 2026-12-26 #567 tutorial [logical entity to query](../tutorial/logical-entity-to-query.md): captured plans and searches from a local engine. It explains the repeated terms aggregations (**Q89**, fixed in #572).
- [x] 2026-12-26 #568 [multi-engine disjoint slices](../benchmarks/MULTI_ENGINE_DISJOINT.md), local, one OpenSearch node, medians of 3: a projection of 600,500 rows 21.5 s on 1 engine, 12.8 s as 2 slices (1.68x), 13.5 s as 3 (1.59x; OpenSearch near its CPU limit); an `OR` query with 2 branches 6.6 s to 4.0 s on 2 engines, with 3 branches 9.8 s to 6.9 s on 3 (the runs vary; do not trust 1.43). Every projection and `OR` run was row-exact. Overlapping `OR` branches returned 6,076 rows twice (exact only after the client removes repeats, so summed counts are wrong). Slices scattered over the index gained nothing (0.93x on 2 engines, 0.83x on 3); slices contiguous in load order gained 1.68x and 1.59x. Garbage collection was about a third of the single projection's time. Recommendation: do not build slicing before the N = 1, 2, 3 runs on AWS; a "run N projections at once" helper needs no engine change. Not measured: AWS, several nodes or shards, other CPU and heap settings. New open items: **Q89** (a Filter entity doubles the terms aggregations), **Q90** (range and prefix filters on `id` answer no rows); Q82 seen again; a delete that answers 500 after 30 minutes is tracked as Q88 (in the restart-fix PR).
- [x] 2026-12-26 #570 **Q86 fixed** (for a restart of the same container): `POST /fuse/catalog/indexProvider` and `POST /fuse/mapping/register` also write the provider to the `indexProvider` directory (temporary file plus atomic rename, no fsync), so a restart keeps it. Before, queries after a restart answered 201 with no rows. A name that is not a file name is refused (400), a provider that can't be written answers 500. New or multiple tasks still need baked files or a later shared store. New CI step `docker/e2e/provider_restart.py`. Behaviour change.
- [x] 2026-12-26 #571 site: favicon links relative (the project site lives under `/yang-db/`; #566's root-absolute links 404ed); a test fails on a root-absolute icon link. The favicon of the root CV site is a separate change in the repository YANG-DB.github.io (PR #2).
- [x] 2026-12-26 #572 **Q89 fixed**: a registered Filter entity (`CancelledFlight` of `Flight`) no longer doubles the `terms` aggregations of queries that start at a Derived entity; `DerivedVertexSearch.sources()` skips a relationship whose source is a Filter entity. Rows were already correct. Both relationships are still read once while planning and once while executing.
- [x] 2026-12-26 #573 site: "Where the project is heading" is now one compact card per item; details show on hover or select (with a test in `test_docs_only.py`).
- [x] 2026-12-26 #574 **Q92 fixed**: `POST /fuse/catalog/ontology` refuses a name that can't be a file name (400); the file is written atomically before the ontology is registered (500 when it can't be written); an ontology file the engine can't read now stops startup naming the file (it loaded as an empty ontology). JSON objects without `ont` (the shipped `mapping.json`, `OntologyStructure.json`) are skipped with a warning. Behaviour change; the OpenAPI spec and the Python client changed. Follow-ups, flagged not fixed, in KNOWN_ISSUES Q92.
- [x] 2026-12-26 #575 **Q60 fixed properly**: no saved plan was read back on a running engine. After a restart a new cursor on a saved query answered 409 for 11 of 11 queries tried on a live engine (and a V1 query's plan was not saved). The engine plans a copy of the ASG and `PlanCodec` (0.18.0, #433) only accepted nodes of the ASG itself; its tests ran the inner planner, which plans the ASG, so they passed. The same code is in the 0.18.0, 0.19.0 and 0.20.0 tags (read, not run), so **the 0.18.0 release-note claim that a new cursor works after a restart was wrong for those releases** (the notes are left as they were). Fixed: a new cursor on a saved query works after a restart or on another task; saved format still version 2. New CI step `docker/e2e/plan_restart.py`. **New race, for F35.3b PR B:** two tasks that each make a cursor on the same read-back query can give the same cursor id (a per-process counter) and overwrite each other's cursor document; read in the code, not reproduced. Keep sticky sessions.
- [x] 2026-12-26 #576 **Q87 fixed** (owner decision: fail loudly): a failed search is an error, not an empty 201: 400 for a missing index (naming the index, its types and the ontology), 500 with OpenSearch's message for any other failure; budget refusals stay 422; an empty existing index stays 201. Query, `/run`, page and `nextPageData` routes; the OpenAPI spec and the Python client changed. A search on nested types alone (Dragons `Profession`) stays empty on purpose. New CI step `docker/e2e/missing_index.py`.
- [ ] 2026-12-26 Open, found or flagged here: **Q88** (`DELETE /fuse/query/{id}` answers 500 once the engine has been up about as long as `fuse.cursor.timeout`; fixed for saved queries and cursors in 0.21.0, see the F35.3b PR B line; anything else it touches is not checked), **Q90** (range and prefix filters on `id` answer no rows without an error; fixed 2026-12-30), the toString of a count filter with `within` throws a `NullPointerException` (`AndCountFilterP`), `POST /fuse/mapping/register` ignores the answer of `addOntology`, a consistent (Point in Time) cursor answers 500 `invalid id: [null]` when none of its indices exist, plus the other Q92 follow-ups (KNOWN_ISSUES).
- [x] 2026-12-30 **Q111**: the dashboard's element count names a type whose search failed (`error` with the type and the message) instead of an empty object; the other types are still counted. **Q88**: ROADMAP and KNOWN_ISSUES now agree (fixed for saved queries and cursors; the rest not checked). Tested with a mock server, not on a cluster.
- [x] 2026-12-26 Owner decisions: **0.21.0 is multi-engine only** (F35.3b PR B and C, slicing helper research); business entities and scale (F48, F49, F51.3, Terraform part 2, the 1 TB run) and OpenTelemetry step 1 move to **0.22.0** ([RELEASE_0.22_PLAN](RELEASE_0.22_PLAN.md), stub); Q87 fail loudly (done, #576); Q60 read-back (done, #575). Still open: the Q85 budget follow-up.
- [x] 2026-12-26 Owner decision: the **0.20.1 patch is dropped**; fixes ship in 0.21.0.
- [x] 2026-12-26 #578 `scripts/private/` is git-ignored (local-only helper scripts).
- [x] 2026-12-26 #579 **F35.3b PR B**: a cursor on a Point in Time continues on another engine task or after a restart, every row once. While the holder's lease runs another task answers 409 with `Retry-After`; after it, the task takes the cursor over, replays the saved plan on the same snapshot, checks a hash of the rows already returned and reads on. Cursors that move: `paths`, `forwardPaths`, `csv`, `subgraph`, only on a Point in Time (the shipped config pages with scroll, so nothing moves until a client or the config asks for one). A movable cursor's id looks like `2-9f3c01ab`. The cursor-id race found in #575 is fixed (reproduced first: two engines made 16 cursors, 8 ids; now 16). **Q88** fixed for saved queries and cursors (the store kept the first request's client, which timed out; a saved query could not be read back or deleted on an engine up longer than a cursor timeout; see KNOWN_ISSUES). New CI step `docker/e2e/cursor_handover.py` (two engine containers, Docker only). Not run on AWS; keep sticky sessions on.
- [x] 2026-12-26 #584 research note [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md): how one hop's ids should travel (not a Bloom filter; roaring bitmaps only for numeric ids; measure real hops first). #585 [TELEMETRY_COMPACTION_RESEARCH](TELEMETRY_COMPACTION_RESEARCH.md): rollup indices help repeated counts, rates and percentiles, little for text search and raw reads; adding up rollup rows needs F18. Nothing built. #586 the 0.22.0 stub gains F18 and the join-transfer follow-ups.
- [x] 2026-12-26 #589 [F35_PR_C_DESIGN](F35_PR_C_DESIGN.md): which cursors that still answer 409 on another task should move; recommended order: fix the end of a cursor, then take over a projection; `count` and `graph` later; neighbourhood, inner queries and plans with a join stay 409. Estimates only.
- [x] 2026-12-26 #590 **F35.3b PR C step 1, Q96 fixed**: on a Point in Time a short page no longer ends the cursor, so a `graph` cursor and an async projection no longer delete their own snapshot after the first answer. The cursor says when it has ended. Found while reviewing: **Q97 open** (a `graph` page can be flagged `truncated` before the last page when the engine lowered the query's `LIMIT`; read in the code, not reproduced).
- [x] 2026-12-27 #593 **F35.3b PR C step 2**: another engine task takes over an async (or blocking) projection on a Point in Time: it runs the projection again from the first row on the same snapshot and overwrites the same document ids and row numbers; the drain holds the cursor's lease (409 with `Retry-After` for others); a second run that reads other rows or ends early leaves the projection `failed`, never `done`; saved rows carry their own cursor's id (two projections of one query no longer overwrite each other); the query's expiry moves with the heartbeat. A projection on scroll paging, and every other cursor kind, still answers 409 with the reason. `fuse_system` mapping version 7. Checked with two engines in Docker (`cursor_handover.py`); nothing on AWS. **Q98 open** (a page's `cursorId` of a `paths`, `count`, `forwardPaths` or promise cursor names the query's latest cursor, not its own).
- [x] 2026-12-27 #594 **slicing spike**: `docs/deploy/aws/smoke/slice_test.py` copies one index from a Point in Time with 1, 2, 4 and 8 worker processes in three cases (a slice per worker, a range of load order per worker, and one shared target index). Opt-in `slice_test` input of the engine-on-EC2 workflow. A measurement, not the feature; run on AWS on 2026-12-27, see the next entry.
- [x] 2026-12-26 AWS smoke harness: #581 runs longer than an hour renew their credentials (the second 10,000,000-row run failed from about one hour in on an expired token; see #583), #582 a manual projection-smoke workflow for the large projections (the main smoke keeps only 100,000 rows), #587 an engine-on-EC2 workflow (one instance runs the engine and the load, the runner only launches, polls and terminates it; results come back through SSM), #592 a `delay_minutes` input on the tear-down workflow (approve now, delete later, 0 to 270). Not changed: the account and role identifiers stay out of the repository.
- [x] 2026-12-26 and 2026-12-27 AWS results, all on a standing domain, recorded in `docs/benchmarks/aws/*.json` and [the benchmark page](../benchmarks/aws.html): #580 1,000,000 rows from the runner (66 checks passed, 0 failed; load 28,563 rows/s), #583 the partial 10,000,000-row run that failed on the expired token (47 passed, 17 failed; shown as a failed run), #588 the rerun of 10,000,000 rows (67 passed, 0 failed; load 17,224 rows/s), #591 the first engine-on-EC2 run at 1,000,000 rows (6 passed, 0 failed; load 29,366 rows/s) and #595 engine-on-EC2 at 100,000,000 rows (6 passed, 0 failed; load 30,764 rows/s; projections of 100,000 and 10,000,000 rows only, the rest not measured). One run each, AWS cost not measured.
- [x] 2026-12-27 **Correction:** this file (F31) and the AWS guide said Amazon OpenSearch Service doesn't accept custom plugins. AWS documents custom plugins for OpenSearch 2.15 and later; not verified on our side, and support on 3.9 is unknown. Both are corrected.
- [x] 2026-12-27 **AWS slicing measurement**, 5,000,000 rows, 3 data nodes of r8g.large.search (the reading holds for this smaller domain; not repeated on r8g.2xlarge.search), OpenSearch 3.9, engine host m7g.2xlarge, one round per case, no engine overhead ([SLICING_5M](../benchmarks/SLICING_5M.md)). Rows/s with 1, 2, 4, 8 workers: PIT slice into an index per worker 43,821 / 47,122 / 52,297 / 58,963; load-order ranges into an index per worker 46,557 / 90,224 / 100,754 / 133,626; load-order ranges into one shared index, as projections write today, 44,425 / 50,235 / 45,916 / 42,601. The write wait per page on the shared index grew from 64 ms to 1,692 ms; no bulk was rejected. Domain CPU and write queue not measured (no node-statistics permission). Reading, not proof: with one shared projection index, writers beyond 2 gain nothing; a gain needs an index per engine, a layout change.
- [x] 2026-12-27 **Owner decision:** the projection split across engines leaves 0.21.0 and moves to 0.22.0 as a redesign (a projection index per engine), based on that result ([RELEASE_0.22_PLAN](RELEASE_0.22_PLAN.md)).
- [x] 2026-12-27 Release prep (`release-prep/0.21.0`): poms (26) and the MCP server version set to `0.21.0`, notes [v0.21.0.md](../releases/v0.21.0.md) (proposed date 2026-12-28), the releases page (a 0.21.0 column, two rows and an upgrade card), the timeline (the planned 0.21.0 became the entry), the site's Done and Next lists. Not run on AWS: the 8-check multi-engine verification (all "not run"). The AWS smoke results (10,000,000 rows from the runner; 1,000,000 and 100,000,000 rows with the engine on EC2, the latter with a partial projection; slicing at 5,000,000 rows) are in the notes. Not measured: AWS cost. Open: Q97, Q98 (see [KNOWN_ISSUES](KNOWN_ISSUES.md)).
- [x] Date and coverage PR (this PR): release date 2026-12-28 (re-check on the tag day) and 65.6% line coverage (JaCoCo, CI coverage artifact of main e7bed36; +1.0 points against 0.20.0's 64.6%); `docs/coverage-history.json` has the 0.21.0 row.
- [x] The release itself: v0.21.0 tagged and released 2026-12-28 (image `ghcr.io/yang-db/yang.db:0.21.0`).
- [x] The post-release PR to main (this PR, `post-release/0.21.0`: main to `0.22.0-SNAPSHOT`, site, PROJECT.md and the AWS guide to 0.21.0). Next: **0.22.0**, business entities and scale and the projection split across engines; nothing built.
- [x] 2026-12-29 Release prep 0.22.0 (`release/0.22.0-prep`): poms (26) and the MCP server version set to `0.22.0`, the Python client set to `0.22.0` (`pyproject.toml`, `_version.py`, its smoke test; the 0.21.0 prep left it at `0.18.0.dev0`, this one follows the owner decision that `table` needs client 0.22), notes [v0.22.0.md](../releases/v0.22.0.md), the releases page (a 0.22.0 column, three rows and an upgrade card), the timeline (the planned 0.22.0 became 0.23.0, a 0.22.0 entry was added), the site's Done and Next cards. Not run on AWS: the multi-engine verification. The Google Cloud 100M run failed and is said so in the notes.
- [x] 0.22.0 released 2026-12-29 (tag `v0.22.0`, image `ghcr.io/yang-db/yang.db:0.22.0`).
- [x] Date and coverage plus post-release PR (this PR, `release/post-0.22.0`): release date 2026-12-29, 66.6% line coverage (JaCoCo, CI coverage artifact of the release commit; +1.0 points against 0.21.0's 65.6%) in `docs/coverage-history.json`, main to `0.23.0-SNAPSHOT` (poms and the MCP server version), PROJECT.md, the AWS guide and the site to 0.22.0. The Python client stays at `0.22.0` (same as the engine release; the 0.21.0 post-release did not touch it). Next: **0.23.0**, business entities and scale; nothing built.
- [x] 2026-12-29 Release prep 0.22.1 (`release/0.22.1`, patch for Q107, parallel loads stored wrong dates): poms (26) and the MCP server version set to `0.22.1` (main goes back to `0.23.0-SNAPSHOT` in the post-release PR), the Python client set to `0.22.1` (owner decision: client version = engine version), notes [v0.22.1.md](../releases/v0.22.1.md), a warning in the 0.22.0 notes, the releases page (a 0.22.1 column, a row and an upgrade card), the timeline and the site. Q108 (an ISO date with a zone may be an hour off if the engine starts in daylight saving time outside UTC) is recorded as open, not reproduced. A patch for 0.21.x and older is possible if asked; no date promised. Released 2026-12-29 (tag `v0.22.1`, image `ghcr.io/yang-db/yang.db:0.22.1`).
- [x] 2026-12-30 **Q110**: the promise controllers (`PromiseElementVertexController`, `PromiseElementEdgeController`, `PromiseVertexController`, `PromiseVertexFilterController`), the promise `M1ElasticUniGraphProvider` and two test configurations are deleted (the owner knew of no user); release note in RELEASE_0.23.0_SCOPE.md
- [x] Post-release PR 0.22.1 (`docs/post-release-0.22.1`): main to `0.23.0-SNAPSHOT` (26 poms and the MCP server version; the Python client stays `0.22.1`), 66.8% line coverage (JaCoCo, CI coverage artifact of the release commit; +0.2 points against 0.22.0's 66.6%) in `docs/coverage-history.json`, PROJECT.md, the AWS guide, the site and the notes to 0.22.1. Next: **0.23.0**, business entities and scale.
- [x] 2026-12-30 PR labeler on `pull_request` (the repository's Actions policy refuses `pull_request_target`, so every run ended in `startup_failure`): `.github/workflows/pr-labeler.yml` trigger changed, jobs skip pull requests from forks (read-only token), 2 tests added to `test_pr_labels.py`; labels were not added to PRs before this.
- [x] 2026-12-30 **Q90 fixed**: `<`, `<=`, `>`, `>=`, `STARTS WITH`, `ENDS WITH` and `CONTAINS` on a node's `id` search the stored `id` field (OpenSearch refuses them on `_id`, so the query failed). They are refused with a 400 on a relationship's id and where the types don't keep the id in one known field ([KNOWN_ISSUES](KNOWN_ISSUES.md)).
- [x] 2026-12-30 **Q82, requests in parallel** (`fix/q82-parallel-cypher`): shared lists in the Cypher and SPARQL registrars and a shared query field in the parameter strategy made parallel queries fail or, without an error, lose a condition or get another request's. Fixed, with parallel unit tests and an end-to-end check; 0.8.0 to 0.22.1 are affected ([KNOWN_ISSUES](KNOWN_ISSUES.md) Q82).
- [x] 2026-12-30 Q112 and Q108, two silent load errors (`fix/q112-csv-multiget-q108-dst`): a CSV relationship row whose side entity can't be read fails and is listed, instead of being stored without its copied fields; a date with a zone is stored right also when the engine starts in daylight saving time outside UTC (reproduced by a test first). See [KNOWN_ISSUES](KNOWN_ISSUES.md).
- [x] 2026-12-31 **0.22.2 released** (patch from `release/0.22.x`; tag `v0.22.2`, image `ghcr.io/yang-db/yang.db:0.22.2`, the Published image e2e passed): Q82, Q108, Q109, Q112 and Q90 backported from `main` ([notes](https://github.com/YANG-DB/yang-db/blob/release/0.22.x/docs/releases/v0.22.2.md)). The notes on the release branch give the release date as 2026-12-30; the GitHub release was published 2026-12-31 UTC. Post-release docs PR (this PR, `docs/0.22.2-released`): KNOWN_ISSUES, site, compatibility page, timeline, AWS guide and PROJECT.md to 0.22.2; `timeline.html` kept 0.14.0 to 0.22.2 in its planned list, so they showed as planned; moved to the released list. Next: **0.23.0**.
- [x] 2026-12-29 **0.23.0 scope** (was a draft; settled by what merged, see the release prep below) ([RELEASE_0.23.0_SCOPE.md](RELEASE_0.23.0_SCOPE.md)): candidates with status, size, cost and cloud need, a proposed cut line and the open questions; Q109 to Q118 filed in [KNOWN_ISSUES](KNOWN_ISSUES.md). Built and prepared as 0.23.0 (2026-12-31).
- [x] 2026-12-31 Release prep 0.23.0 (`release-prep/0.23.0`): poms (26), the MCP server version and the Python client set to `0.23.0` (main goes to `0.24.0-SNAPSHOT` in the post-release PR), notes [v0.23.0.md](../releases/v0.23.0.md) (each item with "am I affected / what to do": Q110 removal, Q119 refusals, Q120 409, F51.3, F48, F18 slice 4, Q115, Q113/Q114, Q170 and the consistent-cursor fixes with the `indices:admin/get` note, the open issues that ship open), the releases page (a 0.23.0 column, five rows and an upgrade card), the timeline, the site, KNOWN_ISSUES "fixed in 0.23.0" and the AWS guide. **Not tagged or published; no dashboard snapshot (the docs batch after the release carries it). Nothing run on AWS or Google Cloud; speed of the pushdowns not measured.** Next: **0.24.0**.
- [x] 2027-01-01 #678, #679, #680, #681 and #682, merged before the 0.23.0 tag (all in the release): #678 **Q170** a cursor's Point in Time is extended while its rows are read, so a slow reader no longer loses it; #679 **Q116, Q117, Q118** the partial-answer check in the direct benchmark scripts, a lost client pod found by label, the cleanup file; #680 **Q113, Q114** the sniffer client survives failed refreshes and a float stored as a double keeps its digits in aggregates; #681 **Q115** OpenSearch computes `sum` and `avg` of decimals (the last digits can differ); #682 **Q132, Q134, Q151** consistent cursors keep one snapshot and a filtered alias's filter, and count filters keep nodes with numeric ids (a custom role needs `indices:admin/get`).
- [x] 2027-01-01 **0.23.0 released** (tag `v0.23.0` on the #683 merge, image `ghcr.io/yang-db/yang.db:0.23.0`; the Release workflow and the Published image e2e passed). Post-release PR (this PR, `docs/post-release-0.23.0`): main to `0.24.0-SNAPSHOT` (26 poms and the MCP server version; the Python client stays `0.23.0`), release date in the notes, the releases page (0.23.0 is latest, a 0.24.0 main column), the timeline, the site, PROJECT.md, the AWS guide and STATUS, plus one dashboard snapshot. Next: **0.24.0**, the Cypher operations backfill.
- [ ] 2026-12-31 **0.25.0 scope, a draft for the owner: SPARQL** ([RELEASE_0.25.0_SCOPE.md](RELEASE_0.25.0_SCOPE.md)): owner decision, SPARQL (F45) gets its own release after 0.24.0; slices S1 (coverage check) to S7. Nothing built.
- [ ] 2026-12-30 **0.24.0 scope, a draft for the owner: Cypher operations backfill** ([RELEASE_0.24.0_SCOPE.md](RELEASE_0.24.0_SCOPE.md), ranked in [CYPHER_GAPS_PLAN.md](CYPHER_GAPS_PLAN.md)): read-only features only; the version number is a default. The compatibility page was checked against the translator and corrected; Q119 filed (a `WHERE` value that isn't a literal is read as text). Nothing decided or built.
- [x] 2026-12-30 **Q119: Cypher values that aren't literals are refused** (`fix/q119-refuse-nonliteral-values`): `$x`, another property, an expression or `null` in `WHERE` or a property map, `IN` without a list of literals, and `=~` with anything but `.*` used to be read as text, or crashed on a relationship. **Queries that were accepted are refused** (release note in [KNOWN_ISSUES](KNOWN_ISSUES.md)). `knn()` parameters and V1 named parameters are unchanged. Unit tests; the end-to-end check runs in CI.
- [x] 2026-12-30 **Q120: a new query can't take another caller's id** (#668): with authentication on, `POST /fuse/query/cypher` with the id of another caller's query replaced it; now a 409 (also for inner queries and `shortestPath()` probes). In no release yet ([KNOWN_ISSUES](KNOWN_ISSUES.md)).
- [x] 2026-12-31 #670 KNOWN_ISSUES: Q121 to Q128 filed, the follow-ups of the 0.22.2 audits (read from the code, not run on a cluster; Q121 `=~` matches, Q122 octal numbers, Q123 dates with an offset, Q124 `id` on `_id`, Q125 projection tags, Q126 dashboard count, Q127 shared state, Q128 test gaps).
- [x] 2026-12-31 #671 **F51.3 first slice**: [design note](F51_3_MATERIALIZED_ENTITIES.md) and `examples/flights/materialized` (`Carrier`, `Shift`, `Route` built from the sample flights by an OpenSearch transform and a script; queried like any type), a Docker e2e check, and Q129 filed. No engine change.
- [x] 2026-12-31 #672 **F48 first slice**: `POST /fuse/mapping/r2rml` imports an R2RML or RML mapping into an ontology and index provider (registers nothing; unsupported constructs are a 400), and `GET .../page/{pageId}/format/NTRIPLES/data` writes a graph page as N-Triples ([F48_R2RML_SUBSET](F48_R2RML_SUBSET.md)). Q130 filed (the GraphML export leaves out properties). Open owner decisions are in that note.
- [x] 2026-12-31 #673 and #675 **F18 slice 4**: an aggregate over a hop to a derived end is computed by OpenSearch (see F18). The work found Q131 (a hop lost matches whose id a document writes as a whole number or a boolean without quotes: fixed, on every hop; unquoted decimals are still lost from one end), Q133 (a null in an array of ids failed a hop: fixed), Q132 and Q134 (open, read from the code); #675 also sends several counts that OpenSearch computed differently from the engine to the engine.
- [x] 2026-12-31 #674 **F51.3 engine slice**: an `Event` entity with a `materialized` block is built by an OpenSearch index transform on request (`POST`, `.../refresh`, `GET` status, `DELETE` under `/fuse/catalog/indexProvider/{ontology}/materialized/{entity}`, admin role); off by default (`fuse.materialized.enabled`, else 403); `profile.materialized[]` gives the last run; a refresh adds and updates, never deletes. Q129 fixed first (an untyped node with an `Event` entity mapped by an alias or pattern). Not verified: permissions on a managed domain, transform cost and build times. Owner decisions 1 to 6 of the note approved; 7 (direct relationships) is not built.
- [x] 2026-12-30 **Q109: ids shared by two types** ([KNOWN_ISSUES](KNOWN_ISSUES.md)): saved projections, the `hierarchyFlatten` cursor and the join step match by type and id (a relationship's ends by id and tag), so a Person 0 and a Dragon 0 no longer mix (**changes answers** where two types share an id). The two end tags of an undirected relationship are no longer swapped when the plan goes back to an earlier entity. Rows saved before stay wrong until the projection runs again. Shown in unit tests, not on a running engine.

### Remaining for 0.20.0 (2026-12-25)
- [x] 2026-12-25 `release_coverage.py record --run <id>` read no file: `gh run download -n coverage -p coverage.json` put it in a `coverage/` folder. It now downloads by name only and looks in both places (unit test, no network); checked against a main CI run (64.6%).
- [x] Release prep (this PR, `release-prep/0.20.0`): poms (26) and the MCP server version set to `0.20.0`, notes [v0.20.0.md](../releases/v0.20.0.md), the releases page (a 0.20.0 column and three rows), the timeline (the planned 0.20.0 became the entry; what moved out went to "Later"), the site's Done and Next lists. OpenTelemetry, the 1 TB run part 2, S7 with vectors, F45, F48, F49 and F51.3 are not in 0.20.0; F35.3b PR B and C and projection slicing are planned for 0.21.0. Not run on AWS; not measured: coverage, AWS cost, the parallel-bulk gain on AWS.
- [x] Date and coverage PR (this PR): proposed release date 2026-12-26 (re-check on the tag day) and 64.6% line coverage (JaCoCo, CI coverage artifact of main 8272d57; +0.7 points against 0.19.0's 63.9%); `docs/coverage-history.json` has the 0.20.0 row.
- [x] The release itself: v0.20.0 tagged and published 2026-12-26 (branch `release/0.20.x`, image `ghcr.io/yang-db/yang.db:0.20.0`). Verified: the release workflow succeeded, the published-image end-to-end run succeeded, line coverage 64.6% (against 63.9% for 0.19.0).
- [x] The post-release PR to main (this PR, `post-release/0.20.0`: main to `0.21.0-SNAPSHOT`, site, PROJECT.md and the AWS guide to 0.20.0). Next: **0.21.0**, multi-engine (F35.3b PR B and C, projection slicing research), see [RELEASE_0.21_PLAN.md](RELEASE_0.21_PLAN.md); nothing built.

- [ ] 2026-12-19 **Q61 backport memo**: [Q61_BACKPORT_MEMO.md](Q61_BACKPORT_MEMO.md). The same `Stream.ofAll` code is on `release/0.8.x`, `0.9.x` and `0.10.x` (3 files read); plan: 0.10.2 for OpenSearch 2.19, a note for 0.8 and 0.9, point 0.11 to 0.17 users at 0.18.1. Waiting for the owner.

## Release 0.18.1 ✅ (patch of 0.18.0, released 2026-12-19)
- [x] Branch `release-0.18.1-picks` (PR into `release/0.18.x`): #463 (index-transform note), #464 (Q61 heap fix, tests, aws.md sizing, KNOWN_ISSUES) and #465 (Q61 verified on AWS, 2,000,000 rows); then the prep PR: poms (26) and the MCP server version `0.18.1`, notes [v0.18.1.md](../releases/v0.18.1.md), releases page, timeline, site. Left out: #466 (benchmark page for the 2M run; the 0.18.x branch has the older page and no standing-domain support, so the page stays on `main`).
- [x] Date and coverage (62.2%) PR; then the tag, release, published-image e2e (passed) and this post-release PR (#470) `v0.18.1`, GitHub release (builds `ghcr.io/yang-db/yang.db:0.18.1`), published-image e2e, post-release PR into `main`.

## Release 0.18.0 ✅ (Operations and agents, prepared 2026-12-17, released 2026-12-18)
- [x] Branch `release-prep-0.18.0` (PR into `release/0.18.x`): poms (26) and the MCP server version set to `0.18.0`, notes
      [docs/releases/v0.18.0.md](../releases/v0.18.0.md), the releases page, the timeline entry (planned 0.18.0 moved into 0.19.0), the site's
      Done list, the small-scale AWS result ([docs/benchmarks/aws/small.json](../benchmarks/aws/small.json), report re-rendered; AWS cost not measured).
- [x] Date (2026-12-18) and coverage (62.2% of lines, `docs/coverage-history.json`, from the CI coverage artifact of the release-prep run).
- [x] Tag `v0.18.0` on 19ca284f4 (`release/0.18.x`); GitHub release and image `ghcr.io/yang-db/yang.db:0.18.0` published 2026-12-18.
- [x] After the tag: PR to main (merges `release/0.18.x`, main to `0.19.0-SNAPSHOT`, site, PROJECT.md and the AWS guide to 0.18.0). `clients/python` recordings keep `0.18.0-SNAPSHOT` (the replay tests compare to the recorded value, not the pom).
- Merged since v0.17.1 (one line each):
  - [x] F12 Python client: spec audit #402, spec fixes #405 #406 #408, design #403, skeleton #407, client #409, recordings and live e2e #410, re-recorded #418, guide #412.
  - [x] Engine answers: unknown cursor 404, bad input 400, deletes need admin #414; restored cursor 409 and unknown projection 404 #415; new page of an unknown cursor 404 (Q56) #420; list-pages 404 missing from the spec flagged (Q57) #422.
  - [x] Q58 metrics timer counts the fixed cypher/sparql routes #439.
  - [x] F35.3b PR A: saved plan read back, a new cursor works after a restart (Q46) #433; Q60 flagged (an ASG with `Agg` can't be read back). **Correction 2026-12-26:** the cursor after a restart did not work on a running engine in 0.18.0 to 0.20.0 (the plan was never read back; 409). Fixed in 0.21.0 (#575, Q60). The release notes of 0.18.0 are unchanged.
  - [x] MCP: untrusted-data note and version from the pom #430, `run_cypher` budget #431, `search_by_text` with Amazon Bedrock #432, agent guidance #434, S7 without vectors #437, quickstart #442.
  - [x] AWS smoke: next-page error path #411, scale input #413, projection and Horse checks in pages and run 9 recorded #416 #419, results.json and report #417 #424, topology page #421, several engine tasks on one runner #423 #426, fake-key unit test #427, dropped connection asked once more (Q59) #428, `fuse-mcp` over stdio #436, lone 502 a warning #444, Q54 engine-log window #404.
  - [x] Planning and process: F2.2 design note #425, F2.2 and showcase datasets moved to 0.19.0 #429, OpenTelemetry on the roadmap #441, AWS multi-task and multi-node runs after 0.18.0 #443, merge and docs-batching rules #438, CI skips on docs-only PRs #440, roadmap batches #398 #435.
- [x] Carried to the next release, listed in the notes: Q54/Q59 (dropped connection, cause unconfirmed), Q60 (fixed since, see #575), the cursor-id race when two tasks make cursors on a read-back query (unverified), Q57, Q36, Q45, F35.3b PR B/C and F35.4b.
- [ ] **Moved to 0.19.0:** F2.2, S3 to S6, MCP streamable HTTP, S7 with vectors, OpenTelemetry, load gauges, load-aware router, AWS smoke on several engine tasks and on a multi-node domain. On 2026-12-22 S6, S7 with vectors and OpenTelemetry moved on to 0.20.0.

## Release 0.17.1 ✅ (patch of 0.17.0, prepared 2026-12-15, released 2026-12-16)
- [x] Branch `release-prep-0.17.1` (PR into `release/0.17.x`): poms (26) and the MCP server version set to `0.17.1`, notes
      [docs/releases/v0.17.1.md](../releases/v0.17.1.md), the releases page (pick box, platform table, matrix column,
      upgrade block) and the timeline entry. Contents: Q55 (error statuses, client-visible), Q54 in part (scroll leaks,
      bench `__cmp` 400, CI diagnostics, 2 GB e2e heap), the AWS guide's heap floor, docs fixes. Not included: AWS smoke
      run 9, the Q54 dropped connection, anything from 0.18.0.
- [x] Date (2026-12-16) and coverage (61.3% of lines, +0.1 points against 0.17.0's 61.2%; CI run 49724870456 on the release prep PR head, `coverage` artifact; `docs/coverage-history.json`).
- [x] Tag `v0.17.1` on 6e848f84e (`release/0.17.x`); GitHub release published 2026-12-16.
- [ ] **The 0.17.0 features are still NOT run on a real AWS domain** (run 9 is open); the notes say so.

## Release 0.17.0 ✅ (released 2026-12-15)
- [x] Branch `release-prep-0.17.0`: poms set to `0.17.0`, notes [docs/releases/v0.17.0.md](../releases/v0.17.0.md) with a
      "Known issues" list (Q54, Q36, Q45, F35.3b; Q52 and Q53 are fixed and listed as changes) and an explicit "Not in 0.17.0" list, the releases page
      (pick box, platform table, feature matrix, upgrade block) and the timeline entry (F25, F29 added).
- [x] `release/0.17.x` cut from main (94a59ff); release prep (#386) and the Q52 / Q53 fixes (#389) merged into it. Date
      (2026-12-15) and coverage (61.2% of lines, +1.5 points against 0.16.0's 59.7%) filled; the figure is from the CI run
      on #389, which tested the release branch's tree (the branch has no push run).
- [x] Tag `v0.17.0` on `43e2e8f` (the merge of #390 into `release/0.17.x`) and the GitHub release published with the notes as
      its body (2026-12-15); the release workflow built and pushed the image and the distribution and finished green.
- [ ] **The new features were NOT run on a real AWS domain** (run 9 is open, needs the owner's fresh word); the notes say so.
- [x] After the tag: PR to main (merges `release/0.17.x`, main to `0.18.0-SNAPSHOT`, site quickstart, download links, PROJECT.md
      and the AWS guide to 0.17.0).

## Release 0.16.0 ✅ (released 2026-12-09)
- [x] The release timeline page matches the released state (2026-12-10): F15 listed under 0.15.0, the V1 fixes under 0.16.0,
      the AWS smoke test under 0.17.0.
- [x] Branch `release/0.16.x` cut from main at da92d6caf (includes PR #340); PR `release-prep-0.16.0` to it sets the
      poms to `0.16.0` and carries the notes [docs/releases/v0.16.0.md](../releases/v0.16.0.md), the releases page and
      the timeline entry. Not merged, not tagged.
      Contents: F1a API authentication, F1b OpenSearch credentials, F35.1 to F35.4, Q39 (400), Q40, Q44 (**breaking**),
      Q36a (the `graph` cursor keeps a Person 0 and a Dragon 0 apart; **changes answers**; `graphHierarchy` only in 0.22.0, Q105), Q20, A14, 7.15 / 7.20 index
      settings, the F10a marker document, the published-image e2e, and the F37.3 / F37.5 / F37.6 gates.
- [x] The upgrade note for `fuse_system` is written from the code: the engine creates the version 5 mapping only for a
      new index and never updates an existing one; the put-mapping body is in the notes. What fails without it is
      **not verified** and the notes say so.
- [ ] **The AWS blueprint smoke test was NOT done for 0.16.0** and is in the 0.17.0 plan. SigV4 and the blueprint are
      untested on a real domain; the ZSTD codec is unchecked on Amazon OpenSearch Service. The notes say so and the
      sidecar stays the default.
- [x] The coverage line (59.7% of lines, measured from the CI run on the release commit, `record 0.16.0`), the release date
      (2026-12-09) and the known issues are in the notes and the timeline.
- [x] 0.16.0 is released (tag `v0.16.0` on `release/0.16.x`); after it, main is `0.17.0-SNAPSHOT`, and the site, PROJECT.md, the
      AWS guide and the timeline point at 0.16.0. The notes and the coverage line (59.7%) are on main.

## Release 0.15.0 ✅ (**[v0.15.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.15.0)**, 2026-12-08)
- [x] Published-image e2e: workflow `published-image-e2e.yml` runs the Docker e2e suite against `ghcr.io/yang-db/yang.db:<tag>`
      (run it after every release; first run on 0.15.0).
- [x] Branch `release/0.15.x` from main at 35b84fba5; poms at `0.15.0`; notes in
      [docs/releases/v0.15.0.md](../releases/v0.15.0.md); the Release workflow attaches the distribution and publishes
      `ghcr.io/yang-db/yang.db:0.15.0` and `latest`. OpenSearch 3.10.1, Java 21, a drop-in upgrade from 0.14 (the
      `fuse_system` mapping goes to version 2; a locked-down role needs the updated `fgac-role.json`). Headline: F2.1
      `shortestPath()`, F3.1 `?profile=true`, F35.1 queries, plans and cursors in `fuse_system`, F10a / 7.16 chunked
      loads and the bulk-load profile (no measurable benefit at scale 10 on one node), F36 compatibility page and
      translate-only TCK runner, F15 metrics, Q18, Q19. Known issue: Q39 (refusals answer 500, not 400).
- [x] After the release: main is `0.16.0-SNAPSHOT`; the site, the compatibility page, PROJECT.md and the AWS guide
      point at 0.15.0; the release timeline lists 0.15.0 as latest; the release notes are on main.
- [x] 0.15.0 shipped without PR #318 and #319 (they only touch `docs/benchmark` and the Q40 issue entry, and were
      merged to main after the branch was cut). Q40 is fixed for 0.16.0 (PR #327).
- [x] Q39 (for 0.16.0): a Cypher the translator refuses answers HTTP 400 with the same message, not 500 (a
      `FuseError.Refusal`; other errors stay 500). Client-visible status change; see KNOWN_ISSUES Q39.
- [x] Q36 (for 0.16.0): the `graph` cursor keeps a Person 0 and a Dragon 0 apart (it merged
      elements by id only). **Changes answers** for ids shared by two types. **Correction (2026-12-29):** the `graphHierarchy`
      cursor was not fixed then (the change went into a class no cursor type uses); it was fixed in 0.22.0, Q105 (#636). The tag-filter bullet is dead code
      (no effect); the SPARQL projection bullet is open (no projected fields at all). See KNOWN_ISSUES Q36.

## Release 0.14.0 ✅ (**[v0.14.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.14.0)**, 2026-12-04)
- [x] Branch `release/0.14.x` from main; poms at `0.14.0`; notes in [docs/releases/v0.14.0.md](../releases/v0.14.0.md);
      the Release workflow attaches the distribution and publishes `ghcr.io/yang-db/yang.db:0.14.0` and `latest`.
      OpenSearch 3.10.1, Java 21, a drop-in upgrade from 0.13 apart from the Cypher changes. Headline: 7.11 / Q15
      (`RETURN` returns what it lists; `RETURN *` keeps the old output), Q34 / Q35 (refused clauses), 7.13 (one row per
      distinct match), F34.4 (top matches by score), F34.3 (search tutorial), F22.3 (save progress), Q37.
- [x] After the release: main is `0.15.0-SNAPSHOT`; the site, the compatibility page, PROJECT.md and the AWS guide
      point at 0.14.0; the release timeline lists 0.14.0 as latest.

## Release 0.13.0 ✅ (**[v0.13.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.13.0)**, 2026-12-01)
- [x] Branch `release/0.13.x` from main; poms at `0.13.0`; notes in [docs/releases/v0.13.0.md](../releases/v0.13.0.md);
      the Release workflow attaches the distribution and publishes `ghcr.io/yang-db/yang.db:0.13.0` and `latest`.
      OpenSearch 3.10.1, Java 21, a drop-in upgrade from 0.12. Headline: F34.2 (full-text search in Cypher) and Q33
      (`NOT`), F34.1 (text filters, Q27–Q30, Q32), F22.3 (saved results per ontology; list, delete, expire), Q25, A13.
- [x] After the release: main is `0.14.0-SNAPSHOT`; the site, the compatibility page, PROJECT.md and the AWS guide
      point at 0.13.0; the search example page runs its full-text cases in Cypher.
- [x] A release timeline page on the site (`docs/timeline.html`): every release since 0.8.0 with what it added, each
      feature linked to its docs and example page; linked from the home page next to the compatibility page.

## Release 0.12.0 ✅ (**[v0.12.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.12.0)**, 2026-12-01)
- [x] Branch `release/0.12.x` from main; poms at `0.12.0`; notes in [docs/releases/v0.12.0.md](../releases/v0.12.0.md);
      the Release workflow attaches the distribution and publishes `ghcr.io/yang-db/yang.db:0.12.0` and `latest`.
      OpenSearch 3.10.1, Java 21, a drop-in upgrade from 0.11. Headline: F21 (existing indices as a graph), F32 (the
      mapping assistant), F22.1–F22.2 on 3.x, several ontologies per engine; fixes Q22, Q23, Q24, A12.
- [x] After the release: main is `0.13.0-SNAPSHOT`; the site, the compatibility page, PROJECT.md and the AWS guide
      point at 0.12.0.
- [x] Fixed for 0.13.0: A13, the SVG `visualize` endpoints, broken since Java 21 (0.11): the Docker image installs
      Graphviz, and without it they answer 503 instead of a 500 and then empty bodies.

## Phase 9 — Future ideas (from a comparison with JanusGraph, 2026-11-28)
Candidates for versions after the revival, not commitments: each needs the maintainer's go-ahead and a design note
before work starts. IDs `F1`–`F35` (and `S1`–`S7` for the showcase datasets) are for referring to them.

**How the two differ.** JanusGraph can't run on OpenSearch alone: it keeps the graph in a separate store (Cassandra,
ScyllaDB, HBase, BerkeleyDB) and uses OpenSearch only as an optional *mixed index* for full-text, geo and range
lookups (OpenSearch 2 and 3 through its Elasticsearch backend since 1.2.0). YANG-DB keeps everything in OpenSearch and
maps an ontology onto existing indices, so the data never moves. That is the reason YANG-DB exists, and none of the
ideas below should give it up.

| Area | JanusGraph | YANG-DB |
|---|---|---|
| Storage | Lists of each vertex's edges in a wide-column store; OpenSearch only for indexes | Documents in OpenSearch; joins done with `terms` lookups |
| Using existing data | No: data must be loaded into JanusGraph | Yes: the ontology maps onto existing indices |
| Query languages | Gremlin (full TinkerPop), reads and writes | Cypher, GraphQL, SPARQL, V1; read-only |
| Planning | Step by step, guided by indexes | Cost-based, using index statistics |
| Writes | Transactions (locking depends on the store) | Bulk CSV/JSON load API only |
| Indexes | Composite, mixed, **vertex-centric** (edges per vertex, for vertices with huge numbers of edges) | OpenSearch mappings; redundant fields on edges |
| Analytics | Spark graph computer, vertex programs (PageRank, connected components) | None |
| Path queries | `repeat()`, `shortestPath()` | Fixed-length patterns; cycles rejected (Q6, Q20) |
| Clients | Gremlin Server; drivers for Python, JS, .NET, Go; many visualizers | REST + OpenAPI, Java client |
| Security | Authentication on Gremlin Server | None; can't send OpenSearch credentials |
| Element TTL | Per vertex and edge label | None (only stored queries expire) |
| Profiling | `profile()` step, Dropwizard metrics | Benchmark harness; nothing per query in the API |

**Tier 1: high value, fits the design**
- [ ] F1 **Authentication, and OpenSearch credentials**: basic auth, API keys or JWT on the REST API; basic auth and
      AWS SigV4 towards OpenSearch. Today's lack of both rules out most real deployments. *(medium)*
      Design: [F1_AUTH.md](F1_AUTH.md) (agreed 2026-12-09).
      - [x] F1a **API authentication** *(0.16.0, medium)*: one deny-by-default filter declared first in `FuseApp`
            (it guards module routes such as `/sys/*` too); roles `read` and `admin` in one table, with a test that
            fails for any registered route without a role; basic-auth users in the config (PBKDF2-HMAC-SHA256,
            `tools/hash_password.py`, hashes from the environment); API keys `ydb_<id>_<secret>` in `fuse_system`
            (`kind: api_key`, SHA-256 only, mapping version 4), `POST/GET/DELETE /fuse/auth/keys`,
            `GET /fuse/auth/whoami`, revocation within `fuse.auth.keys.cacheSeconds`; `Authorization` header only;
            CORS allows `authorization` and `fuse.cors.origins` (`*` only while auth is off); the caller recorded as
            `owner` of query and cursor documents (enforcement is F14); `/fuse/internal/config` admin-only and
            redacted; hosts with `user:pass@` refused. Off by default; the CI Docker e2e job restarts the engine with
            auth on and runs `docker/e2e/auth_e2e.py`. Reference: [docs/info/auth.md](../info/auth.md). Follow-up:
            the per-user delay after failed passwords (the note's cut list).
      - [x] F1b **Credentials towards OpenSearch** (S8, 2026-12-09): `opensearch.auth.type = none | basic | sigv4` in
            `ClientFactory.remote`, so the graph cluster, the statistics cluster and the sniffer all get it. `none` is
            the default (today's behaviour). `basic`: a preemptive `Authorization: Basic` default header from
            `opensearch.auth.username` / `password` (password from `${?OPENSEARCH_PASSWORD}`). `sigv4`: AWS SDK v2's
            `AwsV4HttpSigner` with the default credentials chain, `opensearch.auth.region`, `opensearch.auth.service`
            (`es` or `aoss`); signed in the async HttpClient 5's exec chain (first handler), which reads the request
            body from the entity producer and sends a repeatable copy, so search, bulk NDJSON and gzip bodies are signed
            as sent (spike: tests against a stub server re-sign the received request with the SDK and compare). Hosts
            with `user:pass@` are refused; the client's settings and the start-up log line never hold the password;
            the shipped `logback.xml` pins the REST `tracer` and HttpClient 5's header/wire logs at INFO. The SDK adds
            21 jars, 3.95 MB. **Not tested against a real Amazon OpenSearch domain** (the blueprint smoke test needs an
            account), so the AWS blueprint keeps the SigV4 sidecar as its default. Not done: a CI node with the security plugin.
            The optional trust store (`opensearch.ssl.truststore.*`) is **not built and not planned**; `JAVA_OPTS` with
            `-Djavax.net.ssl.trustStore` is the way (AWS guide).
- [ ] F2 **Shortest path, then variable-length paths**, split on 2026-12-07 (decision AQ1 of the week plan):
      - [x] F2.1 **`shortestPath()`** *(0.15.0, medium)*: Cypher `MATCH [p =] shortestPath((a:L)-[:T*..n]-(b:L))
            WHERE <a filter> AND <b filter> RETURN p | * | ...` returns one shortest path (one row in total, or none).
            `allShortestPaths`, every `*` outside `shortestPath`, unbounded or over-max lengths, unanchored ends,
            untyped or mixed-type chains and `length(p)` are refused with the messages of [F2_PATHS.md](F2_PATHS.md)
            section 6 (Q38). The query driver runs a ladder of fixed-length rungs (k = 1..n hops, a page of one row
            each) and answers with the first rung that has a row, capped at one row (`QueryResource.maxRows`).
            Maximum `query.shortestPath.maxHops`, default 4, allowed 1..6. The rungs are built as the same fixed chain
            the translator emits for `(a)-[:T]-(:L)-...-(b)` (`AsgShortestPath.rung`), not through the V1 `RelPattern`
            rewrite, which would give every intermediate node the end node's tag. Count and projection cursors are
            refused with `shortestPath`. Checked by translator and driver unit tests and by e2e cases against a BFS
            oracle and the engine's own fixed-length chains (A3 of the [week plan](agents/WEEK_PLAN.md)).
            Docs (C4): a cost and error section on the Dragons Cypher page, a playground query on the Dragons example
            page, PROJECT.md limitations; refusals reach `/run` as HTTP 400 (Q39, fixed for 0.16.0); the V1 plan route validated before rewriting (Q40, fixed for 0.16.0).
      - [x] F2.2 **Variable-length paths** *(0.19.0, done 2026-12-22: #496 spike, #497, #498, #499, #502, #505, #508; moved from 0.18.0 on 2026-12-17)*: runs now. All paths, no relationship twice, bound 1..`maxHops` (default 5, 1 to 8) required, one relationship type, a label and a filter on at least one node, cursors `paths`, `forwardPaths`, `graph`, `csv`, `count`, Cypher only, budgets including `maxPaths`; the cost on a large graph is not measured. As planned: Cypher `-[*1..5]->`, typed and
            undirected variants, as a bounded breadth-first search with a visited set. Design note
            [F2_2_VARIABLE_PATHS.md](F2_2_VARIABLE_PATHS.md) and the implementation plan
            [F2_2_IMPLEMENTATION_PLAN.md](F2_2_IMPLEMENTATION_PLAN.md) (2026-12-22: the owner accepted all nine
            recommendations; the spike, #496, chose option B): recommended
            a bounded `repeat()` plan op over the existing hop (gated by a spike), Cypher relationship uniqueness
            (all paths), upper bound required (`query.variableLength.maxHops` default 5), F26 budgets plus a new
            `maxPaths`, one anchored end; about 8-9 u, an estimate.
- [ ] F3 **Query profiling**: `?profile=true` returns, per step, the searches, hits, time and the planner's estimate
      against the actual count (like Gremlin's `profile()`). Turns the Phase 7 slow-log analysis into a feature. *(small–medium)*
      Design note: [F3_PROFILE.md](F3_PROFILE.md) (A2 of the [week plan](agents/WEEK_PLAN.md); **agreed**
      2026-12-07, all four recommended decisions taken).
  - [x] F3.1 **`?profile=true` on the `/run` routes and `nextPageData`** *(0.15.0; A5, the cheaper variant)*: a
        `ProfilingClient` wraps the client that sends (under the logging and timeout decorators) and costs one
        `ThreadLocal` read per request when profiling is off. Requests are counted by kind as they are sent, with
        hits, total hits, client time and OpenSearch's `took`; the planner's count requests are its own part. Steps
        are the plan's entity and relationship ops, with the planner's estimate against the distinct elements the
        step produced. Attributed: the discrete M1/M2 controllers (entity search, relationship search, and the entity
        filter after a relationship). Everything else is `unattributed` (see the note's "What is unattributed").
        Phase times: translate, rewrite, plan, execute (cursor and page), rows (reading the page). A bad value is a 400;
        an error response still carries the profile. Schema: `docs/spec/profile.schema.json`. Tests: unit tests on
        the scope and the client (off path: the same request and listener objects reach the wrapped client), route
        tests with a counting test double (Cypher, SPARQL, the generic route, V1, `nextPageData`), an IT on an
        embedded node (per-step hits and actuals, totals equal what was sent, same rows), and an e2e check (rows
        equal, schema, sums, `/_stats` shard ops at least the search requests).
  - [x] F3.1b **Docs** *(C5)*: the reference page [docs/info/profile.md](../info/profile.md) (fields, what is
        `unattributed` today, a real example from the CI e2e run), the OpenAPI `profile` parameter, 400 and
        `QueryProfile` schema on every run route and `nextPageData`, a Dragons playground example (QPR), the
        benchmark page's "where a query spends its requests". The e2e `profile_check` already covered the documented
        query. No full profile JSON was recorded (the e2e prints a summary; Docker was down locally).
  - [ ] F3.2 **The deferred parts** *(small)*: attribute the derived-vertex
        searches made outside `DiscreteElementVertexController` and the reduce (count) steps, and add `inner[]` with one
        profile per inner query for composite and parameterized queries (and per `shortestPath()` rung).
- [ ] F4 **Gremlin front-end**, read-only first: the most-used graph language, and the way into JanusGraph's tools
      (Gremlin console, G.V(), graph-notebook, AWS Graph Explorer). *(medium–large)* **Plan:
      [F4_GREMLIN.md](F4_GREMLIN.md)** (design note, 2026-11-28). Gremlin text is translated into the ASG, as
      Cypher is, inside an `extensions/gremlin` module. It is never evaluated as Groovy, and raw Gremlin is never
      run on `FuseUniGraph` (the controllers would silently drop plain `has()` filters). A separate
      `gremlin-gateway` speaks the Gremlin Server protocol. The old `gremlin-server` branch has nothing to reuse.
  - [x] F4.0 Spike, done 2026-11-28 ([results](F4_GREMLIN.md#f40-spike-results-2026-11-28)):
        - The parser generated from the 3.8.2 `Gremlin.g4` with ANTLR 4.13.1 parses all 30 Dragons queries written
          in Gremlin.
        - TinkerPop's `gremlin-language` jar fails on our runtime (it is built with ANTLR 4.9.1).
        - Client requests recorded: drivers default to GraphBinary over WebSocket; graph-notebook uses GraphSON 3
          over WebSocket and sends text only; Graph Explorer uses HTTP POST with typed GraphSON 3.
        - Decided: a separate gateway built on `gremlin-util` 3.8, with its own Bytecode-to-text writer.
  - [ ] F4.1 `extensions/gremlin` skeleton: language `gremlin`, the generic `/fuse/query/gremlin[/run]` routes,
        syntax and unsupported-step errors with positions *(small)*
  - [ ] F4.2 Tier A translator: `V`/`hasLabel`/`has` with `P` and `TextP` predicates, `out`/`in`/`both`, edge steps,
        `as`/`select`/`values`/`valueMap`, `path`/`count`/`limit`/`dedup` *(medium)*
  - [ ] F4.3 `gremlin` cursor: results shaped as values, elements, maps, paths or counts *(small–medium)*
  - [ ] F4.4 Tests and docs: ASG equal to the Cypher translator's; Dragons Gremlin queries in e2e with the same rows
        as Cypher; tutorial page, playground, site, OpenAPI. **Gremlin over REST is usable from here.** *(medium)*
  - [ ] F4.5 Tier B: `where`/`not`/`and`/`or`, `match()`, `order`, `project`, `range`/`skip` *(medium)*
  - [ ] F4.6 `gremlin-gateway`: 3.x WebSocket `eval` and HTTP `/gremlin`, GraphBinary 1 and GraphSON 2/3; the
        console, notebooks and `client.submit` verified in e2e. **Existing Gremlin tools work from here.** *(medium–large)*
  - [ ] F4.7 Bytecode op, for code-built traversals from 3.x drivers *(medium)*
  - [ ] F4.8 TinkerPop 4 HTTP protocol, once 4.0 is GA *(small–medium)*
  - [ ] F4.9 AWS Graph Explorer: recognise its fixed schema, search and expansion queries and answer them from the
        ontology and pattern queries, as typed GraphSON 3 *(medium)*
- [ ] F5 **Indexes for vertices with very many edges**: sorted, filterable edges per vertex for hub vertices (nested
      documents, or routing per vertex as in 7.9), the counterpart of JanusGraph's vertex-centric index. *(large)*

**Tier 2: write path and data management**
- [ ] F6 **Write queries**: Cypher `CREATE` / `MERGE` / `SET` / `DELETE` and GraphQL mutations as bulk and update
      requests, checked against the ontology. Optimistic concurrency (`if_seq_no` / `if_primary_term`), not
      transactions with locking. *(large)*
- [ ] F7 **Schema rules enforced on write**: multiplicity (`ONE2MANY`, `SIMPLE`, …) and property cardinality
      (`SINGLE` / `LIST` / `SET`) declared in the ontology and checked by the loader. *(medium)*
- [ ] F8 **Index lifecycle API**: reindex when the ontology changes (`_reindex` and aliases), report index status,
      roll out mapping changes with no downtime. *(medium)*
- [ ] F9 **TTL per entity or relationship type**, through ISM policies on time-partitioned indices. *(small–medium)*
- [ ] F10 **Streaming and incremental loads**: chunked loads with backpressure instead of one bulk request per CSV,
      and an ingest endpoint for Kafka or Data Prepper. *(medium)*
      - [x] F10a chunked loads with backpressure (fixes L5): `load.bulk.maxRows` / `maxMb` (10,000 rows / 5 MB by
        default), retry of 429, per-chunk failures that keep the rows already loaded; CSV and graph loaders. A
        projection keeps up to `fuse.projection.bulk.inFlight` bulks in flight (default 4, #535, 0.20.0; before, it sent one and waited). CI loads 10 copies of the tutorial data with the profile on and off.
      - [ ] F10b the Kafka / Data Prepper ingest endpoint.

**Tier 3: analytics and ecosystem**
- [ ] F11 **Graph algorithms**: PageRank, connected components, degree and communities over a subgraph, in the engine
      or through Spark (opensearch-hadoop), with results written back as properties. *(large)*
- [ ] F12 **Client SDKs**, Python first, generated from the OpenAPI 3.1 spec. *(small–medium)* Scheduled for 0.18.0 (2026-12-16): the spec lags the engine in places (status codes were documented only with Q55; MCP tools cannot ask for `subgraph`), so fix the spec first, then generate, then add a hand-written layer for the cursors and paging. **Spec audit done 2026-12-15** ([PYTHON_CLIENT_AUDIT.md](PYTHON_CLIENT_AUDIT.md)): all 94 spec operations exist and 9 routes are missing; the external `$ref` to the V1 schema makes the spec fail validation and drops 12 operations from a generated client (91 of 94 generate once it is inlined); response bodies are placeholders, 18 routes answering 201 are documented 200, and 422/409/500 are not documented. **Spec items 1, 5, 6, 8 and 9 in a PR (2026-12-16, branch `feat/openapi-p1`)**: the V1 schema inlined into `components/schemas` (`V1_*`, a `discriminator` on the element `type`, the duplicate `V1_Constraint` renamed `V1_AnyConstraint`), `parameters` on `CypherQueryRequest`, 70 `operationId`s (query, cursor, page, projection, catalog, health, plan, graph API), `.github/scripts/openapi_drift.py --check` in CI (a route missing from the spec, a stale known-gap entry, a duplicate `operationId`, or a spec `openapi-spec-validator` rejects fails; 6 routes are listed as known gaps for item 11), and `GET /fuse/version` (READ role; the project version from a Maven-filtered file). `openapi-python-client` 0.30.0 now generates 92 of the spec's 95 operations (the 3 dropped are the `text/plain` `/run` routes, item 8 of the audit, not fixed), the V1 example round-trips equal and its elements come back typed. Flagged, not changed: `GET /fuse/internal/version` is admin-only and returns a year and month. Plan: hybrid (generated models, hand-written client). **Design written 2026-12-15** ([PYTHON_CLIENT_DESIGN.md](PYTHON_CLIENT_DESIGN.md)): package `yangdb` from `clients/python/`, `openapi-python-client` output committed with a regenerate-and-diff CI check and a route drift guard, a hand-written sync and async client with typed errors, 11 ordered spec items, about 22 units (~$125, ~7 h, estimates). **Spec items 2 and 3 in a PR (2026-12-16):** the 18 create/run routes are documented 201 and the 3 deletes 202, as the controllers answer; every operation documents its error statuses (400/401/403/404/409/422/500, from the controllers and `RouteRoles`) through shared responses and one `Error` schema; a refused budget's error now also carries `budget`, `limit` and `hop` as fields (a neighbourhood too large: `limit`, `hop`), text and statuses unchanged; `OpenApiStatusesTest` checks the documented statuses against the controllers and the route roles. **Spec items 4 and 7 in a PR (2026-12-16, branch `feat/openapi-p2-schemas`):** a `ContentResponse` envelope (`requestId`, the three zero-padded times, `external`, `data`, `error`, `profile`) and typed envelopes on the query, cursor, page and catalog routes, around the real `QueryResourceInfo`, `CursorResourceInfo`, `PageResourceInfo`, `StoreResourceInfo` and `Ontology` (its entity and relationship types, properties, enumerated and composite types, directives, `aiContext`), replacing the `{id, name}` placeholders there; `CreateCursorRequest` is a `oneOf` with a `cursorType` discriminator over 9 shapes and gains the 8 missing fields (`consistent`, `async`, `amount`, `format`, `cursorRequest`, `csvElements`, `withHeaders`, `countTags`); one `CursorType` enum (13 types, `neighbourhood` included) on the 9 `/run` operations (SPARQL runs ignore it; `neighbourhood` needs `tag`, which only a cursor body carries), and the `cursorType`/`pageSize` query parameters the engine ignored on cursor create are gone. `OpenApiSchemasTest` writes real engine objects with the renderer's mapper settings and validates them against the spec (networknt), and checks each schema's fields against the ones Jackson writes. `openapi-python-client` 0.30.0 still generates 92 of 95 operations. Flagged, not fixed: `findPaths` on a `/run` route builds a request with no `cursorType` (`FindPathTraversalCursorRequest()` does not set it); the remaining `QueryInfo` placeholders (profile, plan, visualize and graph API routes) are outside these items. **Package skeleton (P2, PR 2026-12-16, branch `feat/python-client-skeleton`):** `clients/python/` holds the `yangdb` package (Python 3.11+, Apache-2.0, version 0.18.0.dev0, installs from git, not on PyPI) with the `openapi-python-client` 0.30.0 output committed under `src/yangdb/_generated/`, `scripts/generate.sh` to regenerate it in one command, and a CI job "Python client" that regenerates and fails when the committed code is stale (run `clients/python/scripts/generate.sh` after any spec change); smoke tests, a test that the check detects a changed spec, and coverage that leaves out generated code. No public API yet (the hand-written client is P3). **Hand-written client (P3, PR 2026-12-16, branch `feat/python-client-layer`):** `yangdb.YangDB` and `yangdb.AsyncYangDB` (connect with an API key or basic auth, TLS and timeouts per client and per call; health, version, Cypher with parameters, V1, cursor requests with budgets, rank and knn, `pages()`, projection and aggregate, catalog, `knn_dimension`), `Result`, `Page`, `Cursor` and `Ontology` wrapper types that keep the raw answer, typed errors (`BadRequest`, `BudgetExceeded`, `NeighbourhoodTooLarge`, `Unauthorized`, `Forbidden`, `NotFound`, `Conflict`, `ServerError`, `TransportError`; the budget, limit and hop come from the error's fields, the message text is read only for an older engine), retries only for idempotent reads (never a POST or `nextPageData`), and a version check that warns when the engine's major.minor differs. Request building, error mapping and the retry policy are shared by the sync and async classes, and a test fails if their methods drift apart. The calls go through the shared httpx client with plain dicts, not the generated operations: the generated cursor request is a `oneOf` and several answers are plain text. Tests run against a mock engine, no live engine yet (recordings and the e2e step are P4). **Live engine (P4, PR 2026-12-16, branch `feat/python-client-e2e`):** the CI "Docker e2e" job records the engine's real answers for every route the client calls (`clients/python/tests/recorded/record.py`, auth off and then on; uploaded as the `python-client-recordings` artifact, keys and secrets stripped) and the recordings are committed under `clients/python/tests/recorded/data/`; `tests/unit/test_recorded.py` replays them through the sync and async client (each success path, each error status, the end of paging, GET retried and POST and `nextPageData` not); `tests/e2e/` ports `budget_check`, `ranked_subgraph_check` and the projection read-back and aggregate checks to the client and runs each next to the `doc_queries.py` check it ports; `auth_e2e.py`'s API-key case goes through the client. Client fixes from the recordings: the POST run routes send no profile (only `nextPageData?profile=true` does, beside `data`), neighbourhood pages hold `hits`, the error of a projection aggregate is nested one level deeper, a truncated page is yielded even without rows, and a 415 (the web server's own body) raises `UnsupportedMediaType`. A cursor on a query read back after a restart answers 409 (`Conflict`), as Q46 says. Flagged, not fixed (engine): `nextPageData` and the page route on a cursor read back after a restart answer 500 (the page route with an empty body), not the 409 of Q55 and F35.3a; an unknown ontology type and a Cypher syntax error answer 500, not 400; a read-role key can delete a query; an unknown query's projection and aggregate answer 200 with nothing; some catalog ontologies have no name. Flagged (client packaging): the generated code imports `httpx2`, which only the `generate` extra installs. **P5 documentation done (2026-12-16, branch `docs/python-client`):** [`docs/info/python-client.md`](../info/python-client.md) (install from git, connect, Cypher and V1, `parameters` and `knn`, cursors and pages sync and async, budgets and rank, projection and aggregate, catalog, the errors table, retries, versions, known limits, regenerating); pointers from `docs/info/api.md`, `mcp.md`, the AWS guide and the site; client snippets next to the `curl` examples in `query-vectors.md` and `traversal-budgets.md`; `tests/unit/test_docs.py` runs every python block of those pages against the recorded answers. **Re-recorded after the engine fixes (2026-12-17, branch `chore/python-client-rerecord`):** the recordings are the real answers of main's CI run (403 for a read key on delete, 404 unknown query, cursor, projection and aggregate, 400 invalid Cypher, 409 restored cursor); replay tests assert the new statuses. Open: P6, publishing to PyPI (owner decision).
      **Engine fixes from the recordings (PR 2026-12-16, branch `fix/engine-404-400-delete-write`):** `GET .../nextPageData` on a cursor id the query doesn't have answers 404 (`FuseError.NotFound`, was 500 "failed fetching next page"; a cursor saved in `fuse_system` is still found, so the restored-cursor answer is unchanged here); an entity or relationship type the ontology doesn't have (`Ontology.Accessor`'s `$entity$`, `entity$`, `eType$`, `$relation$`, `relation$`, `rType$`) is a `FuseError.Refusal`, so 400 on the Cypher and V1 routes (V1 translation errors now keep their kind), and every Cypher syntax error is a refusal with the parser's message (code `Cypher syntax error`), 400; `DELETE /fuse/query/*` (query, cursor, page) needs the `admin` role (`RouteRoles`; there is no separate write role, `admin` is the one above `read`), so a `read` key gets 403, and deleting an unknown query answers 404 (was 202 with `data: false`). OpenAPI: 403 on the three deletes. Tests: `OntologyAccessorUnknownTypeTest`, `QueryDriverBaseV1ErrorTest`, `CypherLabelUnionTranslatorTest`, `QueryDriverBaseNextPageErrorTest`, `RouteRolesTest`; e2e `error_status_check` (doc_queries.py) and the read-key delete checks in `auth_e2e.py`. The Python client recordings are not re-recorded here (`forbidden_delete_query`, `delete_query_unknown`, `next_page_unknown_cursor`, `cypher_unknown_type`, `cypher_syntax_error` will change). **Release-notes line (0.18.0):** "A `read` API key can no longer delete a query, a cursor or a page (`DELETE /fuse/query/*` answers 403; use an `admin` key), and deleting an unknown query answers 404 instead of 202. An unknown cursor on `nextPageData` answers 404, and an unknown entity or relationship type or a Cypher syntax error answers 400, instead of 500." No flag.
- [ ] F13 **Graph exploration in OpenSearch Dashboards**: a graph-view plugin calling the YANG-DB API (the old Kibana and Grafana sample files were removed 2026-12-18). *(large)*
- [ ] F14 **Multi-tenancy**: ontologies isolated per tenant, index-name prefixes, the caller's identity passed to
      OpenSearch security roles. Needs F1. *(medium)*
- [x] F15 **Metrics endpoint**: `GET /fuse/metrics` (Micrometer 1.13.6, Prometheus text): query latency per
      language, open cursors, planner cache hit rate. *(small)* Follow-up C2b, after F3 merges: the OpenSearch request
      counter, on the client chain F3 profiles.

**Tier 4: OpenSearch features JanusGraph can't offer**
- [x] F16 **Vector similarity in patterns**: `WHERE knn(d.embedding, $v, 10)` with OpenSearch k-NN, then expand from
      the matches (GraphRAG: retrieval by embedding followed by graph expansion). *(medium)* **Done 2026-12-11 (for
      0.17.0):** `MATCH (d:Doc)-[..]->(x) WHERE knn(d.embedding, $v | [..], k) RETURN ...` (also `search.knn`). The
      planner must start at the knn node (`KnnStartPlanValidator`); the start search is one scoring search of size k
      (the exact k nearest overall, not k per shard), with the node's other `AND`-ed conditions folded into the knn
      query's `filter`; expansion runs from those k. `ORDER BY search.score(d) DESC` works for a single-node knn
      query (F34.4 scope). `$v` comes from the new `parameters` of `POST /query/cypher`. Ontology type
      `knn_vector(dim[, space, engine])` generates the mapping and `index.knn`. Refused: under `OR`/`NOT`, on a
      relationship, two knn per query; a second `MATCH` clause is still refused (Q35), so the pattern goes in one
      `MATCH`. Open: `parameters` on `GET /query/cypher/run`, ordering multi-hop paths by the knn score (F34.4b),
      hybrid text + vector scoring. Checked against OpenSearch's own knn answers in e2e (`knn_check`).
- [x] F17 **Relevance-scored results**: keep `_score` from text matches and order paths by it. *(small–medium)* Done 2026-12-03 for the scoped form (a single node, `ORDER BY search.score(n) DESC [LIMIT k]`, 0.14.0), see F34.4. Open: ordering multi-hop paths by a node's score (F34.4b, 7.11e).
- [ ] F18 **Aggregations in graph queries**: Cypher `count` / `sum` / `avg` with grouping, pushed down as OpenSearch
      aggregations. *(medium)* **Slices 1 to 3 merged 2026-12-29 (0.22.0)**, design in [F18_AGGREGATIONS_DESIGN](F18_AGGREGATIONS_DESIGN.md):
      slice 1 (#616) `count` with grouping, `ORDER BY`, `SKIP`, `LIMIT` for any fixed-length pattern, computed by the engine's
      fold, answer type `table`; slice 2 (#622) a count over one node counted by one OpenSearch `composite` aggregation, only
      when the engine can show it equals the fold (else the fold, the log says why); slice 3 (#627) `sum`, `avg`, `min`, `max`
      and exact `count(DISTINCT)`, decimal `sum` and `avg` by the fold. A partial number says so (`truncated` with `effect` and
      `alternatives`). **Slice 4 merged 2026-12-31 (#673, fixes #675; on `main` for 0.23.0):** an aggregate over one hop to an entity derived from a field (`MATCH (f:Flight)-[:DepartsFrom]->(a:Airport) RETURN a.id, count(*)`) is computed by OpenSearch when it can be shown equal to the fold, else by the fold; speed not measured. **Open (0.23+):** F39; more hops, and conditions on the end, stay with the fold.
- [ ] F56 **Approximate aggregates with sketches (opt-in)** *(idea, 2026-12-28; after F18 slice 3)*: use Apache DataSketches
      (`datasketches-java`, Apache 2.0) inside the engine's own fold path, for results the owner asks to be approximate:
      an `approx_count_distinct` with a stated error bound, top-k groups in bounded memory for `ORDER BY count DESC LIMIT k`
      when there are more groups than `maxGroups`, percentiles, and an up-front estimate of the number of groups so the planner
      can say a result will be partial. Sketches merge, so they also fit slices, multi-engine and split projections. F18's
      `count(DISTINCT)`, `sum`, `avg`, `min`, `max` and `count` stay exact; an approximate result is always a new, named
      function and always flagged, never silent. Needs a stated reason for the new dependency and a check of its Java
      level against our build. Design note first. *(medium)*
- [ ] F19 **Cross-cluster graphs**: entities in different clusters, through cross-cluster search. *(medium)*
- [x] F20 **Ontology import from existing indices** (delivered by F32, below, 2026-11-30, released in **[v0.12.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.12.0)**): infer a draft
      ontology from live mappings and fields that look like foreign keys, next to the OWL and SQL-DDL importers.
      F32's mapping assistant does this and more: it finds links from the values, not just the field names, checks
      the draft against the data, and registers it (`POST /fuse/mapping/suggest`, `tools/map_index.py`, the
      [Map your indices](../map/index.html) page).
- [x] F21 **Map event indices directly** (done 2026-11-30, released in **[v0.12.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.12.0)**, 2026-12-01; F21.7 moved to F32): query denormalized event indices as a graph, with no reindexing. One document
      becomes a relationship, or an entity with relationships, and keyword fields become its ends. For example, a
      flight document links its `OriginAirportID` and `DestAirportID` airports. Entities can be derived from the
      distinct values of a field, with their properties taken from the same document (airport city, country,
      location).
      - **The gap today:** relationships must be separate documents with fixed `entityA.id` / `entityB.id` /
        `direction` fields, stored once per direction, so every OpenSearch sample dataset and most real log and trace
        indices need reshaping first.
      - **Shared work:** this pairs with F20, which infers the mapping, and the showcase datasets (S1, S2) are its
        test cases.
      - It is what makes the "your data never moves" pitch hold for the data AWS users already have. *(large)*
      - **Plan: [F21_EVENT_INDICES.md](F21_EVENT_INDICES.md)** (draft, 2026-11-28). The unipop edge schema already
        allows any id fields and an optional direction field. F21 adds `Field` / `Event` relationships (one stored
        document, expandable from either end) and `Derived` entities (no documents of their own; read through
        aggregations).
  - [x] F21.0 Spike (2026-11-29, [results](F21_EVENT_INDICES.md#f210-spike-results-2026-11-29)): Flight → Airport →
        Flights over the unchanged sample works in unipop after four small fixes (label from the index, Q22, an
        inverted check, a static-index partition field). Next: the schemas from mappings (F21.2–F21.3) and derived
        entities as starting points (F21.4)
  - [x] F21.1 Per-request ontology (2026-11-29): L6 fixed. Initialising, loading (CSV and JSON) and querying use the
        named ontology (`OntologySchemas`); the e2e suite loads and queries Flights next to Dragons
  - [x] F21.2–F21.3 (2026-11-30): the `Event` / `Derived` / `Field` mapping kinds, and `POST /fuse/catalog/indexProvider`.
        The unchanged flight sample answers Cypher through the planner (e2e: 200 / 200 / 56 / 8 rows). The planner
        never starts at a `Derived` entity; a typed `Derived` end is filtered in memory (`InMemoryConstraint`).
        Since 2026-11-30 also: `fields` renames and the vertex id from `idField` (#241)
  - [x] F21.4 (2026-11-30): a pattern can start at a `Derived` entity (`DerivedVertexSearch`: a `terms` aggregation
        per Field relationship, conditions narrowed in the search and checked in memory; count too). Planner
        statistics for derived entities are still the defaults
  - [x] F21.5 Flights (S1) on the raw sample, checked against the reshaped copy from `examples/flights` *(small–medium)*
    - [x] Same rows on both layouts (2026-11-30): FlightEvents speaks the Flights ontology's names (only `Route`, an
          aggregate, is missing in place) and reads Dashboards' own index, `opensearch_dashboards_sample_data_flights`
          (`load_flights.py --in-place`; after "Add sample data" it only registers the mapping). The e2e suite runs
          the example page's queries and more on both and compares the rows; identical on the 200-flight fixture and
          on the full 13,059-flight sample. Carrier ids are now the carrier name in both.
    - [x] The Flights example page in place (2026-11-30): a layout switch (reshaped copy / the index as it is), with
          the in-place ontology, indices, a panel showing which fields make which part of the graph, and recorded
          results of their own; live against an engine, counts included
  - [x] F21.6 Traces (S2) (2026-11-30): the span index Data Prepper writes, unchanged (`examples/otel`), in e2e and
        on an interactive page ([docs/examples/otel](../examples/otel/index.html)). Q24 (rows back to an entity were
        dropped by the default cursor) found and fixed on the way.
  - F21.7 (the "Map your existing indices" guide) moved to F32, the mapping assistant: the guide is written
    around it (F32.5).
- [ ] F22 **Materialized query results** (F22.1–F22.2 released for OpenSearch 2.19 in **[v0.10.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.10.1)**, 2026-11-29; for OpenSearch 3.x in **[v0.12.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.12.0)**, 2026-12-01): save a query's results in OpenSearch, then read them back, page through them
      and aggregate over them without running the query again. The write side exists already: the `projection`
      cursor (`IndexProjectionCursor`, [projection-and-count.md](../tutorial/sample/dragons/projection-and-count.md)).
      - **Checked 2026-11-28:** `cursorType=projection` writes one document per result row into the `projection`
        index. Each document holds `queryId`, `cursorId` and a timestamp, the row's entities nested by type, and each
        relationship nested under its source entity (`entityB.id` / `entityB.type`). The documented Know→FEMALE query
        stored 245 documents for 245 rows. The e2e suite now asserts the count and the shape; before, it only checked
        that the cursor responded.
      - **Was missing:** a way to read the results back through YANG-DB. After the projection, the cursor's pages are
        empty (`actualPageSize: 0`), and the "consumption API" the tutorial described was never built. F22.1 adds it.
  - [x] F22.1 Read-back API (2026-11-28, for 0.12.0): `GET /fuse/query/{id}/projection`. Rows get a `rowId` when they
        are written, numbering continues across cursors of the same query, and pages use `search_after` on `rowId`.
        `page=n` jumps with a range. Covered by a round-trip unit test and by e2e, which pages through every row and
        checks that `page=3` matches. Planned shape, now built:: `GET /fuse/query/{id}/projection?pageSize=&after=` returns the stored rows in the usual
        result format.
        - **Paging:** `search_after` on a stable sort key, so pages need no server-side state, can be any size and
          go arbitrarily deep, and survive restarts. The query never runs twice, which gives smart paging for free.
        - **Filtering and sorting:** by any projected property.
        *(small–medium)*
  - [x] F22.2 (2026-11-29, for 0.12.0) `GET /fuse/query/{id}/projection/aggregate?tag=&field=&size=`: per tag, rows and
        distinct elements; with a field, its top values and numeric stats. One search with nested aggregations;
        unit tests plus e2e, with expected numbers taken from the same query run normally. Planned as: Aggregations over saved results: counts and terms per tag or property ("slice and dice", which the
        projection index was designed for), as an endpoint or through the existing count cursor *(small–medium)*
  - [x] F22.3 Lifecycle:
        - [x] **Naming** (2026-12-01, for 0.13.0): one saved-results index per ontology, `projection_<ontology>`,
          created with the ontology's mapping on the first save (`ProjectionIndex`), so the aggregate call works for
          every ontology; before, it failed (HTTP 500, `nested path [Flight] is not nested`) for any ontology but
          Dragons. Rows saved by 0.12 in the shared `projection` index are still read; the 0.12 template is removed
          on the first save. Tests: `ProjectionIndexTest`, and e2e saves FlightEvents rows and aggregates them. A
          name the caller picks is still open.
        - [x] **Clean-up** (2026-12-01, for 0.13.0): `GET /fuse/projection` lists the queries with saved results
          (rows, ontology, index, creation time); `DELETE /fuse/query/{id}/projection` deletes one query's rows;
          `DELETE /fuse/projection?olderThan=7d&ontology=` expires old ones, called on a schedule (a TTL the engine
          enforces itself would need F9's scheduler). `SavedResultsStore`, and delete-by-query in the REST bridge.
          Tests: `SavedResultsStoreTest`, `RestBridgeClientTest`, `RestBridgeClientRemoteIT`, and e2e lists, expires
          and deletes saved FlightEvents rows.
        - [x] **Progress** (2026-12-03, for 0.14.0): `GET /fuse/query/{id}/projection/progress` reports `running` /
          `done` / `failed`, rows and pages (bulk batches) saved, bulk errors, start and finish time and the failure
          message, updated after every bulk write; 404 for a query this engine has no projection of. The record is
          an in-memory registry (`ProjectionProgressRegistry`, a Guice singleton), so a restart forgets it; durable
          state comes with F35. `"async": true` on the projection cursor request saves on a small daemon pool
          (2 threads, `fuse.projection.async.threads`) and answers at once; a failure there marks the record
          `failed` and leaves the pool running. Default stays blocking. Async needs a cursor request body: the
          `/query/<language>/run` shortcut takes no options and stays blocking. Records don't pile up: deleting a
          query or its saved rows removes its record, expiry (`DELETE /fuse/projection?olderThan=`) removes those
          finished before the cutoff, and at most 1,000 finished records are kept (oldest dropped first; running ones
          never). Tests:
          `ProjectionProgressRegistryTest`, and e2e checks `done` and rows == saved rows after a blocking projection
          and polls an async one to `done` with the same count as the query run normally.
        *(medium)*
  - [ ] F22.4 Query saved results as a graph: describe the projection index with an F21 mapping (entities nested by
        type, relationships nested with `entityB.id`), so a later query can run over a saved result set. Depends on
        F21. *(medium)*
  - [ ] F22.5 Known gaps:
        - queries with count filters (`WHERE count(k) > n`) project nothing (documented);
        - `type` is mapped as `text`;
        - date fields are stored inconsistently (`deathDate` as epoch-millis strings, `birthDate` formatted).
        *(small)*

**Concepts worth thinking about** (added 2026-11-30, from a review of graph retrieval over search indices). Each is less
settled than the items above: a direction to consider, with no plan yet. Where one overlaps an item above, it says how.
- [ ] F23 **Relationships stored once**: keep a relationship as a field on one end (a list of neighbour ids, or an
      event document as in F21) and answer the other direction with a `terms` query on that field's index, instead
      of storing an `.out` and an `.in` copy.
      - **Gains:** half the relationship documents and half the load work. It also removes a class of bugs the
        doubling causes: edge-id collisions on load, and choosing the wrong end's redundant fields (Q23).
      - **Cost:** the planner's statistics and the redundant-field pushdown assume both copies.
      - **Relation to F21:** a `Field` relationship is already stored once. This item asks whether it should become
        the default model. *(large)*
- [ ] F24 **More kinds of path query**, beyond F2's variable length and single shortest path:
      - k shortest paths;
      - weighted shortest path, using an edge property as the cost;
      - every simple path within a length range;
      - a set of start nodes and a set of end nodes in one request.
      A search from both ends at once keeps these affordable on graphs where the number of reachable nodes grows fast
      with depth. *(medium–large, after F2.2)*
- [x] F25 **Ranked neighbourhoods**: order the nodes a traversal reaches by how strongly they connect to the start
      nodes, not only list them.
      - **Scoring options:**
        - spreading activation: each hop multiplies the score by a decay and the edge's weight;
        - personalized PageRank computed only over the subgraph the query reached.
      - **Difference from F11:** F11 computes global scores in a batch job. This scoring runs per query, inside it.
      - **Use:** the ranking step of GraphRAG, together with F16 and F17. *(medium)*
      - **Done (2026-12-14, for 0.17.0), spreading activation only:** a `rank` field on the `subgraph` cursor request
        (`{decay, weightProperty, topK}`, class `SubgraphRank`); each node gets a `score` and nodes come best first.
        Start nodes (hop 0) score 1; activation flows along each edge read from the nearer end to the farther one (by
        hop), times `decay` and the edge's weight; paths add up. Computed in `SubgraphTraversalCursor` from the rows
        the traversal read (no extra request, no state beyond the cursor); budgets (F26) apply below it. Off by
        default: without `rank` the output is unchanged. Bad values answer 400 before the query runs. Docs:
        [ranked-neighbourhoods.md](../tutorial/sample/dragons/ranked-neighbourhoods.md); OpenAPI `SubgraphRank`; e2e
        `ranked_subgraph_check` (scores computed independently from the paths cursor's rows).
        Not done: personalized PageRank over the reached subgraph; seeding start nodes with their `knn` score
        (F34.4b); `rank` on the `GET .../run` routes and in the MCP server (F28); any measure of GraphRAG answer quality.
- [x] F26 **Traversal budgets**: per-request limits on nodes visited, frontier size, edges followed per node, and time,
      so that a hop through a node with millions of edges fails fast with a clear error (or returns a truncated,
      flagged result) instead of overloading the cluster.
      - **Defaults:** set in configuration, can be lowered per request.
      - **Relation to F5:** this is the safety net F5's indexes would make rarer. *(small–medium)*
      - **Done (2026-12-11, for 0.17.0):** caps `fuse.traversal.budget.{maxNodes,maxFrontier,maxEdgesPerNode,timeoutMs,
        onBreach}` (unset = none; the Docker config sets 5M / 1M / 100k / 600 s / `fail`); a cursor request's `budget`
        lowers them, never raises them. Counted on the lazy results where a hop reads OpenSearch
        (`DiscreteVertexController`, `DiscreteElementVertexController`, via `BudgetedSearch`), under a thread-local
        `BudgetScope` the page driver keeps per cursor: no extra request. `fail` answers 422 on the page route naming
        the budget and the hop; `truncate` stops the traversal and flags the result `truncated: {budget, limit, hop}`.
        Docs: [traversal-budgets.md](../tutorial/sample/dragons/traversal-budgets.md), AWS guide "Traversal budgets";
        e2e `budget_check`. Not covered: an async projection's background thread.
- [x] F27 **A subgraph result format**: return the distinct nodes and edges a query matched (each edge with its ends,
      type, properties and the hop it was reached at) instead of one row per assignment.
      - **Users:** the example pages and Dashboards (F13) would draw it directly, and it is a compact context for an
        LLM.
      - **Shape:** a new cursor type. *(small–medium)*
      - **Done (2026-12-11, for 0.17.0):** cursor type `subgraph` (`CreateSubgraphCursorRequest`,
        `SubgraphTraversalCursor` over the paths cursor with relationship-end stubs). Result `resultType: subgraph`:
        `rows`, `nodes[] {id, type, hop, tags, properties}`, `edges[] {id, type, hop, tag, source {id, type},
        target {id, type}, properties}`; `hop` is the pattern distance from the pattern's first node (an edge's: its
        farther end's); nearest first; each page sends only what earlier pages did not. Docs:
        [subgraph-cursor.md](../tutorial/sample/dragons/subgraph-cursor.md); OpenAPI enums; e2e `subgraph_check`.
        For F28 (G3's MCP server) this is the shape to expose.
- [x] F28 **An MCP server for agents**: expose the ontology catalog, Cypher run and explain, and the projection
      read-back and aggregate calls as tools.
      - **Why it suits YANG-DB:** the ontology tells an agent which types, properties and relationships exist, so it
        can write a correct query, which a schemaless store can't offer. Read-only first. *(small–medium)*
      - Done 2026-12-11: module `fuse-mcp` (MCP Java SDK 1.1.5, stdio), a thin client of the REST API; tools
        `list_ontologies`, `get_ontology` (with F46 `aiContext`), `run_cypher`, `explain_cypher`, `list_projections`,
        `read_projection`, `aggregate_projection`; write clauses refused before sending, page size capped. Guide:
        [mcp.md](https://github.com/YANG-DB/yang-db/blob/main/docs/info/mcp.md). Hook for the F27 `subgraph` result
        format: `YangDbTools.FORMATS`. Streamable HTTP is not done.
      - Follow-up (d), a tool next to the server that embeds text for a `knn` query (PR 2026-12-17, branch
        `feat/mcp-embed-tool`; owner decision 2026-12-17: Amazon Bedrock first, behind a pluggable interface):
        `search_by_text` (offered only with `YANGDB_EMBED_PROVIDER=bedrock`) embeds the text with Titan Text
        Embeddings V2 (1024 dims by default; 256/512; V1 1536), reads the field's `knn_vector(dim, ...)` from the
        ontology, refuses empty text, a write query, a query without exactly one `knn(<var>.<field>, $v, k)` and a
        dimension mismatch, and sends the vector as the parameter `v` on `POST /fuse/query/cypher`; the vector never
        reaches the agent. Credentials from the AWS default chain only (SigV4 with the SDK's signer, no Bedrock client
        jar); provider errors are tool errors with ARNs, account ids and key ids removed. Extension point:
        `EmbeddingClient` + `EmbeddingClients.fromEnvironment`. Tests use a fake provider only; not run against
        Bedrock. Does not match the S7 sample (MiniLM, 384 dims): it needs documents embedded with the same Titan model.
- [x] F29 **Search and aggregate inside a neighbourhood**: run a text, vector or aggregation query restricted to the
      nodes a traversal reached ("documents within two hops of X that mention Y", "facets of everything connected to
      this account").
      - **How:** the reached ids become a filter on an ordinary search.
      - **Relation to F18 and F22:** close to both, but applied to the traversal's frontier rather than to rows.
        *(medium)*
      - **Done (2026-12-14, for 0.17.0):** cursor type `neighbourhood` (`CreateNeighbourhoodCursorRequest`,
        `NeighbourhoodCursor` over the paths cursor). The request names a `tag` (a typed node the query returns) and
        optionally `text` (`match` on a field, or `query_string`), `knn` (field, vector, k) or `aggregate` (field, size:
        terms on the keyword field, stats for a number); text with knn, and knn with aggregate, are refused. The cursor
        drains the traversal, keeps the distinct ids under the tag (a node reached twice once), and sends one search to
        the tag's index with an `ids` filter (in the knn query's `filter` for knn). Result `resultType: neighbourhood`:
        `reached`, `total`, `hits[] {id, score, properties}`, `aggregation {field, values[], stats}`; the answer is the
        first page. Bounds: the F26 budgets on the traversal; `fuse.neighbourhood.maxIds` (default 10,000, at most
        65,536) on the filter, lowered by the request's `maxIds`; past it `onBreach` fail (422 on the page route) or
        truncate (the first ids, flagged `truncated: {budget: maxIds}`). A bad request is a 400 when the cursor is
        created (a cursor `Refusal` now maps to 400 on the cursor route and on query-and-run). Cost: one traversal plus
        one search (none for an empty neighbourhood); not measured. Docs:
        [neighbourhood-search.md](../tutorial/sample/dragons/neighbourhood-search.md), AWS guide "Traversal budgets";
        OpenAPI `CreateCursorRequest`; e2e `neighbourhood_check` (text, aggregation, caps and 400s on Dragons; knn on
        `knn_check`'s papers). Not done: paging the hits past the first page, hybrid text + vector, several tags, an
        untyped tag, the MCP server (F28) exposing it.
- [ ] F30 **Time-valid relationships and provenance**:
      - **Validity:** relationships carry a validity interval (`validFrom` / `validTo`), and a query can ask for the
        graph as of a date.
      - **Provenance:** relationships keep a pointer to the source they were derived from (the event document, a
        text passage), returned with results as evidence. Event indices (F21) have both naturally.
      *(medium)*
- [ ] F31 **Staged execution through OpenSearch**: an execution mode for deep or large queries in which each hop's
      output is written to an index instead of held in the engine's memory. OpenSearch becomes the storage and
      shuffle layer, and fuse becomes a pool of stateless workers (Spark's model, without building a cluster runtime).
      - **Why:** 7.12 measured that OpenSearch is only 2–15% of a query's time on the tutorial data; the rest is the
        engine's traversal and row assembly in one JVM, which also has to hold every hop's frontier. Staging bounds
        that memory and lets several engines share one query.
      - **What OpenSearch does and doesn't do:**
        - It has no general join: a `terms` lookup reads the ids from one document (capped by `max_terms_count`),
          and ingest pipelines can't look up other indices. Workers still expand each hop.
        - What it provides is everything around the joins:
          - **the shuffle:** rows written routed by the *next* hop's id;
          - **parallel reads:** sliced point-in-time searches, or local shards when workers sit next to the data nodes;
          - **recovery:** a query resumes from its last completed stage;
          - **aggregation over a stage:** as F22.2 does.
        - Transforms (composite aggregations written to a new index, run in the cluster) can precompute shortcut
          relationships, such as Flights' Airport → Airport `Route`, so that a deep query becomes a shallow one.
      - **Shape:**
        - **Choosing the mode:** the planner (or the caller) picks between the in-memory pipeline for small,
          interactive queries and staged execution. The same plan runs either way.
        - **Lean stage documents:** bindings (tag → id) and the join key only. Properties are fetched at the end,
          for the page returned.
        - **Temporary indices:**
          - one set per query, with no replicas;
          - refresh off while writing, and one refresh per stage;
          - dropped whole when the query is done, with a TTL as a fallback;
          - not the shared `projection` index with `delete_by_query`.
        - **Routing:** stage rows are routed by the next hop's join key; relationships are co-routed with their
          source entity (7.9, F5), so that workers mostly read local data.
        - **Workers:** a worker mode of the fuse service, deployable beside the data nodes (a sidecar or DaemonSet).
          Not an OpenSearch plugin, which would have to track every OpenSearch version. (Corrected 2026-12-27: this
          line said a plugin can't be installed on Amazon OpenSearch Service. AWS now documents custom plugins for
          OpenSearch 2.15 and later; not verified on our side, and support on 3.9 is unknown, see
          [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md).)
      - **Costs:**
        - Indexing is OpenSearch's most expensive operation, and each stage adds at least one refresh (about a
          second), so this is for heavy and batch queries, not interactive ones.
        - The load moves onto the user's cluster, which often serves production search too.
        - It needs write permission.
      - **Builds on:** F22 (saving rows), F22.3 (lifecycle), F22.4 (querying a saved result), 7.9 and F5 (routing),
        F26 (budgets). Batch analytics stay with F11.
  - [ ] F31.0a **Large id sets: test plan and candidate approaches** (plan only, nothing run): where each query shape holds
        ids and rows, four ways to hold less or spill, and the measurements that choose between them; F31.0 is its scratch-index
        arm. See [LARGE_ID_SETS_PLAN](LARGE_ID_SETS_PLAN.md). *(plan; L0 and L1 are 5 units)*
  - [ ] F31.0 Spike: one deep query with a large frontier (Dragons, 3–4 hops at scale 10), in memory and staged;
        compare latency, the engine's peak heap and the cluster's load. Go on only if staging wins for large
        frontiers. *(small–medium)*
  - [ ] F31.1 Staged execution in a single engine: lean stage indices, streamed hop by hop, late fetching of
        properties *(medium–large)*
  - [ ] F31.2 Several workers per query: sliced reads, rows routed by join key, a coordinator that tracks the
        stages and resumes them *(large)*
  - [ ] F31.3 Planner choice between in-memory and staged execution, from estimated frontier sizes *(medium)*
  - [ ] F31.4 Shortcut relationships precomputed by transforms, used by the planner when they exist *(medium)*
- [x] F32 **Mapping assistant** (done 2026-11-30, released in **[v0.12.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.12.0)**, 2026-12-01; follow-ups in F33 and Q25): make "query my indices as a graph" a guided job instead of hand-written JSON, for
      any data in OpenSearch. Point it at the indices that make up the schema (names or patterns, any number); it
      recognises how each one is laid out, suggests one ontology and index provider across them, checks them against
      the data before anything is registered, and says what to change. It takes in F20 (inferring a draft) and the
      guide that was F21.7.
      - **Why:** every mapping so far was written by hand: Dragons, flights and traces each needed several rounds, and
        a mistake shows up as an empty result. The assistant should get a user there in one go, whatever their data
        looks like.
      - **Every layout the engine reads,** recognised from the mappings and sampled documents, and mixed freely in one
        schema:
        - **YANG-DB's own layout:** entity indices with a `type` field, relationship documents with `entityA` /
          `entityB` / `direction`, redundant fields, time partitions (`idx_fire_500`, `idx_fire_1000`, …), nested
          entities. Recognising it rebuilds an index provider for data that was loaded by YANG-DB (Dragons).
        - **Event indices** (F21): one document per event, with what it connects inline (flights, spans, logs).
        - **Normalized indices:** one index per kind of thing, pointing at each other by key fields (orders →
          customers, tickets → users).
        - **Nested objects and arrays** inside documents: entities stored as nested fields, and relationships to every
          value of an array field.
      - **Reference examples,** each a golden test (F32.6) and a worked case in the guide:
        - **Dragons** (`docker/e2e/load_tutorial.py`): YANG-DB's layout, with time-partitioned relationships, a nested
          entity and redundant fields;
        - **Flights** (`examples/flights`): one event index, with derived airports and carriers and renamed fields;
        - **OpenTelemetry** (`examples/otel`): spans keyed by `spanId`, a relationship from a span to its parent in
          the same index, derived services and traces; with the service map and logs, a schema across indices.
      - **Several indices, one schema:** the graph usually spans indices (spans, the service map and logs share
        `traceId` and `serviceName`; orders point at a customers index). The selection is a list of indices and
        patterns (`otel-v1-apm-span-*`, `logs-*`), and the suggestions cover the links between them.
      - **Suggestions** (each with a confidence and the reason, from each index's mapping and a sample of documents),
        for example:
        - an `Event` entity per index or pattern, with `idField` the keyword field whose values are unique (`spanId`,
          `FlightNum`);
        - `Derived` entities from keyword fields with repeating values that look like keys (`serviceName`,
          `OriginAirportID`, `Carrier`);
        - `Field` relationships where one field's values are another entity's ids (`parentSpanId` → `spanId`), or the
          ids of a derived entity, within an index or across indices (`logs.traceId` → the spans' traces), found by
          the overlap of sampled values;
        - one entity for a key that appears in several indices (`serviceName` in spans and in the service map: one
          `Service`, derived from both);
        - redundant properties of a derived entity: fields that always have one value per id (`OriginCityName` per
          `OriginAirportID`);
        - property names (`fields` renames) and types, from the index mapping.
      - **Checks before registering** (errors stop it; warnings explain):
        - every field exists and has a type the engine can search (keyword for ids and target fields, not text), in
          every index a pattern matches: conflicting types across them are reported;
        - `idField` values are unique, and how many documents lack one;
        - coverage: the share of `targetIdField` values that match an entity, also across indices (dangling parents,
          logs whose trace isn't in the span indices);
        - one value per id for redundant properties;
        - distinct values per derived entity against the 10,000-value limit;
        - smoke queries: a count per type and one hop per relationship, with the numbers shown.
      - **Recommendations:** mapping changes for future indices (keyword sub-fields, `doc_values`), an index pattern
        for rolling indices (`otel-v1-apm-span-*`), selective entities to start queries from, and the size of what a
        query will read.
      - **UX:** the same flow as an API, a CLI and a page: pick an index, see the suggested graph drawn, edit it, run
        the checks, register, run the first queries. The page follows the example pages (connect to your engine, or
        try it on recorded samples).
  - [x] F32.0 Spike (2026-11-30, [design note and results](F32_MAPPING_ASSISTANT.md)): a stdlib prototype recovers
        Dragons (all entities and relationships, nested, time partitions, redundant fields), flights (Flight, one
        Airport from both sides with its properties) and OTel (Span, the parent link, Service, Trace) from the indices
        alone, and links spans and logs across indices; under a second each. It found the limits: an entity like
        Carrier can't be told from a value like the weather by statistics, noisy data needs "nearly determined"
        properties, geo fields need document samples, and names stay suggestions.
  - [x] F32.1 Suggest API (2026-11-30): `POST /fuse/mapping/suggest` in a new extension, `extensions/mapping`,
        with a plugin interface of its own (rules by phase, namers; checks and recommenders defined for
        F32.2/F32.3), a [spec](../spec/mapping/SPEC.md) and an [OpenAPI definition](../spec/mapping/openapi.yaml).
        Golden tests on OTel, flights, YANG-DB's layout and spans + logs; e2e registers the suggested OTel mapping
        unchanged and gets the hand-written mapping's answers.
  - [x] F32.2 Validate API (2026-11-30): `POST /fuse/mapping/validate` (a pair, or a registered one) and `POST
        /fuse/mapping/register` (validates first; 409 on an error unless forced; then registers and initialises).
        Seven built-in checks, as plugins: ontology-match, indices, fields, unique-ids, link-coverage, derived,
        counts. Tests: the hand-written mappings and every suggestion pass; a text id, a non-unique id, a wrong
        target field, a missing index, a type missing from the ontology, an orphan Derived entity and dangling
        links are caught. e2e validates OtelTraces, sees a broken pair refused, and registers the suggestion.
  - [x] F32.3 Recommendations (2026-11-30): the validate and register reports carry `recommendations` from four
        built-in recommenders, as plugins: `index-mappings` (a text id: use its `.keyword` sub-field, or a keyword
        template for future indices; `doc_values` for aggregated fields), `index-patterns` (rolling indices listed by
        name → `logs-*`), `start-points` (vertices per type, small types to start at, selective filters and date
        ranges for large ones) and `query-size` (documents per hop back over each Field relationship, average and
        busiest). Each has the numbers and, where it is a change, the patch or template. `Recommender` now takes
        the checks' `CheckContext`.
  - [x] F32.4 CLI and page (2026-11-30):
        - **CLI:** `tools/map_index.py` (suggest, validate `--apply`, register, queries, plugins).
        - **Page:** [Map your indices](../map/index.html): pick indices, see the graph with its evidence, answer the
          choices, rename, run the checks, register, run a first query per relationship; live or on six recorded
          samples. "Watch it build" replays a suggestion stage by stage (read, detect, link, derive, name), with
          what each stage looks for and the evidence for every element it adds. Featured on the site's main page,
          right after the hero (since 2026-12-01; before that, at the top of Learn).
        - **API:** suggest takes `choices` (answers to alternatives, both ways: a kept property made an entity, or an
          entity kept a property) and `renames` (types and properties; the `renames` rule).
        - **Found on the way and fixed:**
          - indices with dynamic mappings: ids, links and source reads through `.keyword` sub-fields, in the engine
            (`MapHelper`, `_source` includes) and the assistant (id-like names, properties typed `text`);
          - a key field set aside in a small index now links to a Derived entity when its values are its ids
            (a service map's `destination.domain`);
          - fields constant in an index are no evidence of a key;
          - `Derived` values were read from a multi-source relationship's first source only.
        - **Opened:** [Q25](KNOWN_ISSUES.md). A relationship type from several source types was followed from its
          target end through the first only, so the assistant makes one type per source. **Fixed in the engine for
          0.13.0** (2026-12-01), and the assistant makes one type for every source again (one `HasService` with a
          pair per source, 2026-12-01, for 0.13.0; sources that don't carry the same redundant fields stay apart, as
          `SpanHasTrace` and `LogHasTrace`); the page's "Traces, logs, service map" sample is re-recorded.
  - [x] F32.5 Guide (2026-11-30): [Map your existing indices](../tutorial/map-your-indices.md): the four steps, then
        traces, traces + logs + service map, flights, a normalized shop, indices without a mapping and Dragons as
        worked cases.
  - [x] F32.6 Golden tests (2026-11-30):
        - **e2e, `mapping_golden_check`** (15 checks), from the indices alone:
          - OTel, flights and Dragons match their hand-written mappings, and the registered suggestions return the
            same rows;
          - spans + logs + service map find their links;
          - the shop follows every value of its array;
          - indices without a mapping hop and filter exactly;
          - seeded mistakes are caught: a text id, a non-unique `idField`, a wrong target field, a missing index.
        - **Unit tests:** 41 in the module, normalized and dynamic layouts included. The sample data is
          `examples/mapping/load_samples.py`.
- [ ] F33 **Nested objects of event indices as entities**: `nested` fields inside event documents (a span's events
      and links, an order's line items) read as entities of their own, with a relationship to their document, and
      suggested by the mapping assistant (which only notes them today). Needs the engine to read and filter nested
      objects of `Event` entities. *(medium–large)*
- [ ] F34 **Search inside graph queries**: text filters that work in every position of a pattern, through Cypher.
      - **Found 2026-12-01:** of 22 text-filter cases in e2e (`text_filter_check`), only Cypher `=~` and V1 `match`,
        `query_string` and `like` work; `CONTAINS` and seven V1 operators fail the query (Q27), `STARTS WITH` and
        `ENDS WITH` return nothing on text fields (Q28, Q29), `match_phrase` is wrong (Q30), and Cypher has no
        full-text predicates (Q31).
      - [x] F34.1 Fix the operators (2026-12-01, for 0.13.0): Q27–Q30 fixed; then Q32, found on the way (a filter on a
            hop's target moved onto relationship fields the loader never stored, under the wrong field name). All 24
            e2e text-filter cases pass. *(medium)*
      - [x] F34.2 (2026-12-01, released in **[v0.13.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.13.0)**) Full-text predicates in Cypher, mapped to the V1 operators: proposed as `search.match`,
            `search.match_phrase`, `search.query_string`, `search.fuzzy` (the OpenSearch query names), with `NOT`;
            design note [F34_SEARCH_IN_CYPHER.md](F34_SEARCH_IN_CYPHER.md) (agreed 2026-12-01) *(medium)*
            - [x] F34.2a (2026-12-01, for 0.13.0) Fix Q33 first: Cypher drops every `NOT` and any `WHERE` condition it doesn't recognise,
                  without an error. Done: `NOT` of a single condition becomes the operator's negation (`NotExpression`);
                  `NOT` of `=~`, a label or a count, and any condition no strategy handles, fail the query with a message
                  naming it. Tests: `CypherNotTranslatorTest`, seven Cypher `NOT` cases and three refusals in e2e
                  *(small–medium)*
            - [x] F34.2b (2026-12-01, for 0.13.0) The predicates, and `not match_phrase` / `not query_string`
                  operators. Done: `SearchFunctionExpression` builds a filter with the V1 operator; a wrong name, an
                  options map, a whole variable or a non-string value fail with a message. Q31 fixed. Tests:
                  `CypherSearchTranslatorTest` (13), `ConversionUtilTextTest`, `ExactConstraintTransformationStringOpsTest`
                  *(medium)*
            - [x] F34.2c (2026-12-01) e2e: Cypher cases in `text_filter_check` mirroring the V1 ones: each function,
                  each under `NOT`, `OR`, the start and the target of a hop, two hops out; and two refusals *(small)*
            - [x] F34.2d (2026-12-01) Docs: PROJECT.md, spec, site, playground. Done: PROJECT.md Cypher notes, V1
                  spec (the two new operators), the playground's T1–T4 (search, two hops, fuzzy, `NOT`; checked in e2e),
                  the search page labels its Cypher forms "from 0.13" and e2e runs each of them. The page's cases keep
                  running V1 until 0.13 is released (so they work on 0.12 engines); the release switches them *(small)*
      - [x] F34.3 (2026-12-03, for 0.14.0) Examples: a "Search inside graph queries" tutorial page, a section of the Dragons example page
            (guilds whose description mentions a word → their members → the dragons they own), playground queries;
            then the traces example's span names and attributes *(medium)*.
            Done: [docs/examples/search-tutorial](../examples/search-tutorial/index.html), six steps (a word, a hop,
            two hops, `NOT`, fuzzy, ordinary filters) with a workbench; a "Search" query on the Dragons page (QS);
            the playground already carried the same queries (F34.2d); the Traces page's "Search span names" group
            (O7–O11). e2e runs every query (`page_truth` for the tutorial and Dragons page, `otel_check` for traces).
            Gap: the Traces ontology maps only the span's name, service, kind and times, not its attributes, and the
            name is a keyword field, so search there is whole-value `search.match` / `search.fuzzy` plus the string
            operators, not word search; attributes and word search need a mapping change (not done).
            - [x] The search + graph example page, `docs/examples/search` (2026-12-01): 17 use cases on the Dragons
                  data, full-text through V1 and string operators through Cypher, each with the Cypher it becomes
                  with F34.2; e2e checks every case against OpenSearch's own answer (`text_filter_check`). When
                  F34.2 lands, the V1 cases switch to Cypher.
      - [x] F34.4 With F17 (relevance-scored results): order rows by the text match's score *(small–medium)*. **Done 2026-12-03 (scoped form, for 0.14.0):** `MATCH (n:T) WHERE <conditions incl. a search.match / match_phrase / query_string / fuzzy on n> RETURN n [or n.prop, ...] ORDER BY search.score(n) DESC [LIMIT k]` runs as one scoring OpenSearch search (search predicates in `must`, the other conditions in `filter`, `sort _score desc, _index, _id`, `size` = k, at most 10000); every other ORDER BY / SKIP / LIMIT stays refused (Q34), and `RETURN search.score(n)` is refused for now. How it's carried: `AsgQuery.scoreOrder` -> `TranslationContext` -> a `scoreOrder` step on the start search -> `DiscreteElementVertexController`. Checked against OpenSearch's own top-k, in order (`docker/e2e/doc_queries.py`, `CypherScoreOrderTest`, `ScoreOrderTraversalTest`).
      - [ ] F34.4b Scoring beyond one node: order rows of a multi-hop pattern by the score of one of its nodes, general `ORDER BY` / `SKIP`, `RETURN search.score(n)` (a read-only `_score`): with 7.11e *(medium)*
- [ ] F35 **Queries, cursors and pages that survive a restart** (for 0.16.0): cursors and result pages live in the
      memory of the engine task that made them, so a restart loses every open query and several engine tasks need
      sticky sessions. Save them in the `fuse_system` index instead. Design note:
      [F35_DURABLE_CURSORS.md](F35_DURABLE_CURSORS.md) (agreed 2026-12-02).
      - [x] F35.1 Every query, its chosen plan, and cursor documents (today only `_stored` queries are saved) *(small)*
            Done on `feat/f35-1-save-queries`: `kind: query` for every query (with `plan`, `storageType`) and `kind: cursor`
            (request, state) in `fuse_system`, mapping version 2, setting `fuse.resources.durable`. Cursors are listed
            by `PersistentResourceStore`; the iterator is not rebuilt until F35.3.
      - [x] F35.2 Finished pages written and read back by any engine task, with F22.3's expiry *(small–medium)*
            Done on `feat/f35-2-shared-pages`: each finished page is saved as `kind: page` (rows as JSON, sizes,
            `expiresAt` = page time + the query's ttl; none for `_stored` queries) in `fuse_system`, mapping version 3.
            The page driver reads a page from its cursor, else from the saved pages, so another engine task (or a
            restarted one) serves `GET .../page/{id}` and its data; deleting a page, cursor or query deletes the saved
            copies; `DELETE /fuse/projection?olderThan=` also deletes expired pages. Best-effort: a failed save is
            logged and the page still returned. Pages over `fuse.resources.pageMaxBytes` (default 512 KB of JSON)
            are not saved: the first CI run, which saved every page, tripped the 512 MB OpenSearch node's circuit
            breaker in the benchmark (100,000-row pages). Tests: `PersistentResourceStoreIT` (two engines on one node, expiry),
            `ResourceStoreFactoryTest`, `PageDriverBaseSavedPagesTest`, `PersistentResourceStorePageCapTest`, `ExpirePagesTest`. Not done: listing a
            cursor's pages from another task, a put-mapping for an existing version-2 index, and the clean-up of
            expired query and cursor documents.
      - [x] F35.3a Queries and cursors are listed and described after a restart, and an interrupted cursor says so
            *(small–medium)*. Done on `feat/f35-3-restart`:
            - A query read back from `fuse_system` comes with its saved cursors. `GET .../cursor` lists them and
              `GET .../cursor/{id}` shows a new `state`: `open`, `done` (it returned a page shorter than asked for),
              `running_elsewhere` (another engine task served it a page within `fuse.resources.cursorLeaseMillis`,
              default 30 s) or `interrupted`.
            - `GET .../cursor/{id}/page` lists a cursor's saved pages, and the saved pages are served as in F35.2.
            - Asking an interrupted cursor for a page answers **409** with the reason, not 404 and not an empty page.
            - Cursor documents carry `engine` (an id the engine task draws when it starts) and `heartbeat` (renewed
              by every page): mapping version 5.
            - Query and cursor documents carry `expiresAt`. Expired ones are not served, and the clean-up deletes
              them with their pages.
            - Deleting a cursor deletes its saved document and pages, and deleting a query deletes its cursor
              documents. Before, both stayed in `fuse_system` and would have been listed again after a restart.
            - `DELETE` of an unknown cursor answers 404 (it threw).
            - New cursor ids continue after the saved ones.
            - Tests: `PersistentResourceStoreIT` (restart: new stores over the same node; lease; delete; expiry;
              a cursor saved before F35.3a), `CursorDriverBaseTest`, `PageDriverBaseSavedPagesTest`,
              `ResourceStoreFactoryTest`, `StandardPageControllerInterruptedTest`.
            - Not done: a new cursor on a restored query (refused with 409 in F35.4, Q46; replay is F35.3b);
              documents written before F35.3a have no `expiresAt` (handled in F35.4).
            - **Fixed 2026-12-17 (branch `fix/engine-cursor-409-projection-404`, found by the F12 P4 recordings):**
              the 409 above never reached a client whose query id has a hyphen (`rec-restore`, `smoke-persons`):
              when the engine's first write created `fuse_system`, OpenSearch gave it a dynamic mapping where the
              ids are analysed text, so the term query for the query's cursors found none after a restart, and
              `nextPageData` and `POST .../page` answered 500 (the page route with an empty body). Now
              `PersistentResourceStore` creates the index with its mapping before its first write, and matches ids
              on the field or its `.keyword` sub-field, so an index already created that way keeps working (no
              reindex). Both routes answer 409. Also: `GET .../projection` and `.../projection/aggregate` on a query
              id the engine doesn't know (no saved rows, no query, no projection here) answer 404 (error under
              `error.error`, as their 400s), not 200 with nothing; OpenAPI documents the 404. Tests:
              `PersistentResourceStoreIT` (hyphenated id, index made by the first write and a dynamically mapped
              one), `ProjectionRoutesTest`, `OpenApiStatusesTest`; e2e: `projection_unknown_query_check`
              (doc_queries.py) and the restart rows of the AWS smoke checks, now judged (409 on both routes; run in
              the CI rehearsal). The Python client recordings are not re-recorded here (`next_page_restored_cursor`,
              `page_create_restored_cursor`, `projection_read_unknown_query`, `aggregate_unknown_query` will change).
              **Release-notes line (0.18.0):** "A cursor read back after a restart now answers 409 on
              `nextPageData` and on `POST .../page` for every query id (it answered 500 for ids with a hyphen when
              the engine had created `fuse_system` itself), and reading or aggregating the saved results of an
              unknown query answers 404 instead of 200 with nothing." No flag; compatible as 0.17.1.
      - [ ] F35.3b *(moved to 0.17.0, decided 2026-12-09; with the showcase datasets to 0.18.0, 2026-12-10)* A cursor continues mid-stream after a restart: replay the saved plan on the same Point in Time and
            skip the rows already returned; an owner-and-heartbeat lease so another task can take it over
            *(medium–large; needs a separate go-ahead)*. The saved plan JSON has never been read back: the plan's
            operators need deserializers first.
            - [x] **PR A, the plan read back (branch `feat/f35-3b-plan-codec`, 2026-12-17):** the chosen plan is saved in
              `fuse_system` in a compact form (`PlanCodec`, field `plan`, `"version":2`): each op as its class and the
              `eNum` of the ASG node it wraps, composite ops (optional, count, union, nested plans) with their inner
              ops; a node the planner made outside the ASG (a reversed relation, a filter with redundant properties)
              is written whole. Read back, each op is attached to **the same node** of the ASG read back (its parent
              links restored), with the global cost and the F2.1 row cap (`maxRows`). So a query read back after a
              restart, or on another engine task, gets its plan, and a **new cursor on it is created** instead of the
              Q46 409; the engine task keeps the query in memory with the cursor, so its pages are served there. Still
              409 ("post the query again"): queries saved before this change (no version), plans with a join
              (`EntityJoinOp`: its translation needs the per-step costs, not saved), any op the codec doesn't know,
              and queries with inner queries. Not in this PR: continuing a cursor that was open before the restart
              (the replay on the same Point in Time, PR B), so sticky sessions stay. Tests: `PlanCodecTest` (each op
              class, nodes outside the ASG, refusals, old and other versions), `PlanCodecPlannerTest` (the plans the
              rule-based redundant DFS planner chooses for a chain, a redundant filter, a quantifier and an optional
              read back on the same nodes), `PlanCodecTranslationTest` (the Gremlin translation of the plan read back
              equals the original's), `PersistentResourceStorePlanTest`, `CursorDriverBaseTest`,
              `ResourceStoreFactoryTest`, `StandardCursorControllerStatusTest`, and `PersistentResourceStoreIT` (CI
              only: a new cursor after a restart; a plan saved before still 409). Coverage delta: not measured.
              Flagged, not fixed: an ASG holding an `Agg` element can't be read back at all (Q60).
              **Release-notes line (0.18.0):** "A query read back after a restart, or on another engine task, now
              gets its saved plan back: a new cursor on it is created instead of answering 409. Queries saved by an
              earlier version, plans with a join, and queries with inner queries still answer 409 ('post the query
              again'). A cursor that was open before the restart still answers 409 on its next page, so keep sticky
              sessions." No flag; the `plan` field of `fuse_system` query documents changes format, older documents
              are still read.
      - [x] F35.4 Expired queries, cursors and pages are deleted by a background sweep *(small)*. Done on
            `feat/f35-4-expiry-cleanup`: each engine task runs a sweep every `fuse.resources.sweepMinutes` (default
            60, 0 = off) that deletes the `fuse_system` documents past `expiresAt` (the same search and bulk delete as
            `?olderThan=`; delete-by-query needs a module an embedded node lacks); several tasks may sweep at once. A
            query document written before F35.3a expires at creation time plus its ttl; `_stored` queries never; a
            cursor written before F35.3a is left (no ttl stored). Q46 and Q47 fixed on the same branch (below).
            Tests: `PersistentResourceStoreIT` (legacy queries, stored never deleted, three engines at once; CI only,
            the embedded node does not start locally), `PersistentResourceStoreSweepTest`, `CursorDriverBaseTest`,
            `StandardCursorControllerStatusTest`.
      - [ ] F35.4b The AWS blueprint without sticky sessions; AWS guide and docs *(small; needs F35.3b first: until a
            cursor continues on another task, a load balancer must keep a client on its task)*. **Docs done (#543,
            2026-12-24):** the AWS guide says what can be removed once F35.3b PR B and C land, what must still hold and an
            8-row verification checklist; **planned for 0.21.0, not built, nothing run.** The template is unchanged.
      - [ ] F35.5 Checkpoints per hop, with F31's stage indices *(with F31)*

- [ ] F36 **Cypher coverage and compatibility table**: no such table exists today (checked 2026-12-04); support is
      only implied by unit tests, e2e cases and scattered notes in PROJECT.md. Publish one page that says, per
      openCypher feature, whether YANG-DB runs it, refuses it with an error, or silently differs, with a percentage
      for the whole language, checked in CI so it can't go stale.
      - [x] F36.1 Inventory (done 2026-12-07: 55 rows in `docs/spec/cypher-coverage.yml`, evidence checked in CI by `.github/scripts/cypher_coverage.py`; rows with `none` evidence are unverified): list every clause, expression, operator, function and pattern form of openCypher 9
            (`MATCH`, `OPTIONAL MATCH`, `WHERE`, `RETURN`, `WITH`, `UNWIND`, `ORDER BY` / `SKIP` / `LIMIT`, `UNION`,
            variable-length paths, aggregates, list / map / string / math functions, `CASE`, parameters, write
            clauses) as rows in `docs/spec/cypher-coverage.yml`, each with status `supported` / `partial` /
            `refused` / `wrong` and a linked test or Q-number. Seed it from the translator's visitors and
            `KNOWN_ISSUES` (Q1, Q5, Q15, Q34, Q35). *(small–medium, Sonnet)*
      - [x] F36.2 Measure instead of assert, translate-only (decision AQ2 of the week plan): run the openCypher TCK
            feature files (Gherkin, read-only subset) against the Docker e2e stack's translation route with a small
            runner, and classify each scenario's query as `accepted` (translates), `refused` (explicit "unsupported"
            message) or `error` (a crash or unexpected message; Q34/Q35 make "refused" reliable). `CREATE` is out of
            scope because OpenSearch ingests data elsewhere, so no graph is loaded. **The first published numbers
            claim only** how many scenarios per feature group YANG-DB accepts or refuses at translation; **they do
            not claim** that an accepted query returns the TCK's rows. Result correctness stays with the rows'
            linked tests and the e2e oracles, and needs a loader from `CREATE` (F6) or a test adapter, not planned.
            *(small–medium, Opus for the note, Sonnet for the runner)*
            Design note [F36_TCK.md](F36_TCK.md) (agreed 2026-12-07): TCK 2024.3 fetched in CI, 2,925 read-only
            scenarios measured (654 that expect an error reported apart), `POST /fuse/query/cypher` without a cursor
            against a generated schema-only TCK ontology, `docker/tck/results.json`; spike 2 accepted / 8 refused / 0
            error of 10. All four recommended decisions taken; runner B3b about 2.5 u, Sonnet, $6.
            **Runner landed (PR #308, 2026-12-07; the run itself stays open until that PR merges):**
            `docker/tck/run_tck.py` (+ `test_run_tck.py`), a report-only step in the Docker e2e job (the whole run
            takes about 20 s), `docker/tck/results.json` committed, `tck:` groups on 32 rows of
            `docs/spec/cypher-coverage.yml` (`cypher_coverage.py --tck` prints them). **First numbers, first CI run
            (engine at commit 2159473a9):** of the 2,925 read-only scenarios of the openCypher TCK 2024.3, YANG-DB's
            Cypher front end accepts 46, refuses 2,841 with an explicit "unsupported" message and fails unexpectedly
            on 38 (26 validation messages, 10 parser messages, 2 crashes). "Accepted" means the query translates and
            passes validation; it does not mean the query returns the rows the TCK expects. Of the 654 scenarios that
            expect an error, 652 are rejected and 2 accepted (`Return7` [2], `Comparison1` [17]: findings). By group,
            accepted / measured: string 20/32, match 6/139, graph 6/38, match-where 5/32, return 5/51, comparison
            4/71; every other group 0 accepted. Most refusals are the RETURN-item and WITH/UNWIND restrictions (Q35),
            and `temporal` (986) and `quantifier` (592) are 54% of the scenarios and all refused, so read the per-group
            table, not the total. Review flag, not an edit: `match-single`, `match-comma` and `match-where` are
            `supported` while 6/139 and 5/32 of their TCK scenarios are accepted (the TCK queries mostly `RETURN`
            expressions). The 38 errors are F36.4 candidates.
            **Buckets** (`docker/tck/buckets.json`, editable; `run_tck.py --rebucket docker/tck/results.json`
            recomputes them): *out of scope by design* (refusals in `expressions/temporal` and
            `expressions/quantifier`: 1,578), *planned gap* (other refusals, 1,263, mapped to a roadmap item by the
            reason: F2.2 21, Q6 14, Q35 656, F36.4 572), *bug* (every `error`, plus the 2 error-expecting scenarios
            that were accepted: 40). These numbers are internal: the public site and release notes say only that
            the TCK is measured in CI, translate-only, report-only.
      - [ ] F36.3 *(in PR, `docs/f36-3-compat-page`)* Generate the page `docs/cypher-compatibility.html` from the yml and the TCK result, with the overall
            percentage and a per-clause table; CI fails if a row's linked test disappears or the TCK numbers drop.
            Link it from the site, PROJECT.md and the Cypher tutorials. *(small, Sonnet)* In the PR: `.github/scripts/cypher_compat_page.py` generates the page from the yml only (the public page carries no TCK counts, percentages or group figures, by decision; it explains the TCK run and its three buckets in words), CI fails if the committed page is stale or a linked test disappears (`cypher_coverage.py --check`); the "TCK numbers drop" gate stays with F37.
      - [ ] F36.4 Use it to drive the backlog: every `refused` / `wrong` row that users are likely to hit becomes a
            Q-number or an F-item, ordered by TCK scenarios unlocked. Write queries (F6) and paths (F2.1, F2.2) rows flip
            as those land. *(ongoing)*
            - [x] F36.4a Backlog written (2026-12-08, [F36_TCK.md](F36_TCK.md) section 9): every refused group users are
              likely to hit has an item, ordered by refused scenarios: F39 `RETURN` aliases and expressions (457),
              F40 `WITH` (371), F41 `OPTIONAL MATCH` and a second `MATCH` (117), F42 `WHERE` forms (43), F43 path
              variables and relationship type union (12), F44 `UNION` and `UNWIND` (decision), plus the existing
              F34.4b (`ORDER BY`, 24), F2.2 (21) and Q6 (14). The 38 errors are Q41 (untyped relationship, 23, verify
              against Dragons first), Q42 (parser, 10), Q43 (crashes, 5) and Q44 (two accepted invalid queries; fixed for 0.16.0, PR #330: **breaking**, string values must be quoted).
              Review flags for the user, nothing changed yet: the Q35 bucket (656) is too broad, and
              `match-single`, `match-comma`, `match-where` in the yml.
            - [ ] F36.4b Work the backlog (ongoing): re-run the TCK after each item and tick it here with the
              per-group change; Q41 first (it may be the TCK ontology, not the engine).

- [ ] F37 **Test and coverage gate on every change**: tests are the gate against bugs, and so far that is a practice,
      not a rule. CI runs the tests and publishes JaCoCo line coverage (55.8% on 2026-12-06), but nothing fails
      when a change is untested or coverage falls. Make it a gate: every use case an agent touches, new or existing,
      leaves the PR with tests and measured coverage.
      - [x] F37.1 Rule: every PR adds or updates tests for each use case it touches, **including existing code it
            changes**; when that code has no coverage, write characterization tests first, then change it. Put it in
            CLAUDE.md, the agent template (`docs/revival/agents/README.md`) and the estimate card (tests are part of
            the size); each agent's report states the coverage delta. *(small, Sonnet)*
      - [x] F37.2 Diff-coverage gate in CI: JaCoCo coverage of the lines a PR changes must be at least 80% (the
            threshold is a first guess; tune it on the first runs), and total line coverage may not fall below the
            baseline on `main`. Fails the PR, with the uncovered changed lines in the step summary.
            *(medium, Opus for the diff mapping)* Built, tuned on the last 5 merged Java PRs (threshold stays 80%); report-only until the lead makes it blocking.
      - [x] F37.3 Ratchet: raise the baseline each release; show coverage per release in the release notes, the
            dashboard trends and `docs/how-we-build.html`. *(small, Sonnet)* Built: `release_coverage.py` records
            line coverage per release in `docs/coverage-history.json` (0.15.0: 57.7%, from the CI run of its tag
            commit; 0.14.0 and earlier not measured), refuses a release more than 0.1 below the highest recorded,
            prints the release-notes line; CI checks the file; the dashboard trends draw it. Rule in COORDINATOR.md
            "Release coverage". The 0.16.0 notes take their line from `record 0.16.0` + `note 0.16.0`.
      - [x] F37.5 Style guard in CI: Spotless (or similar) with `ratchetFrom origin/main`, so only the lines a PR
            changes must follow the style and the old code is never mass-reformatted. The first rules (match
            neighbours, don't reformat unrelated lines, `.editorconfig`) are in CLAUDE.md already. *(small–medium, Sonnet)*
            Built as `.github/scripts/style_guard.py` (blocking CI step "Style guard", stdlib Python, nothing added to the
            Maven build) instead of Spotless: Spotless's `ratchetFrom` checks whole changed files, not changed lines,
            and 29 Java files still have tab indents, so it would fail PRs for lines they did not touch. Rules: no tab
            indent, LF, no brace alone on its line, final newline; trailing whitespace, indent width and line length
            are not checked. Dry run on the last 5 merged PRs in the PR body.
      - [ ] F37.4 Backfill: use the per-module coverage report to list the least-covered code that changes most often
            (translator, planner, executors) and add tests there first, as Q-numbers or F-items. *(ongoing)*
      - [ ] F37.6 Complexity-aware gates (starts after F37.2; JaCoCo already reports cyclomatic complexity per method,
            so no new tool). Cognitive complexity (PMD or SonarJava) only if this proves useful. Halstead and the
            Maintainability Index are not used. *(about 2 units, Sonnet)*
            - [x] Estimate card input: `complexity.py touched` lists the complexity of the methods a task will touch; a
              method above 15 raises the unit count and moves the task to Opus.
            - [x] Risk-weighted diff coverage: in `diff_coverage.py`, a changed method above 15 needs 90% of its
              changed lines covered (the F37.2 gate stays 80% for the rest); same report-only status as F37.2.
            - [x] Backfill ranking for F37.4: `complexity.py rank` = complexity × commits touching the file (git
              history) × share of the method's lines not covered.
            - [ ] Complexity per release next to coverage in the dashboard trends (not built; belongs with F37.3).
            - [x] No hard complexity cap on old code; the gate looks at changed methods only. Not built: a limit on
              complexity *growth* of a changed method, which needs the base branch's report (CI only builds the PR's).
            - Limits: JaCoCo gives a method's first line only, so a changed line is credited to the nearest method
              above it in the file; lambdas and inner classes blur this. Cognitive complexity still not added.

- [ ] F38 **Materialized graph views** *(proposal, not scheduled; needs scope, a spike and a cost card per case)*:
      derived indices built from the user's existing indices to make graph queries cheaper to run and to aggregate over.
      Part of it is already planned (F22 saved results, F22.4, F31, and F31.4 shortcut relationships). Six cases, safest
      first, with hypotheses, risks and what to measure in [MATERIALIZED_GRAPH_VIEWS.md](MATERIALIZED_GRAPH_VIEWS.md).
      Append-only indices, star-tree and build-and-swap aliases are part of the question (OpenSearch review, 7.15–7.20).
      Notes on what index transforms and rollups can and cannot do for joins (2026-12-19): section 6 of that document.
  - [ ] F38.0 Spike and cost card: build one view by hand per case (Flights, LDBC at scale, an event dataset), run the
        target queries both ways, and record storage multiple, build time, cluster load, latency, OpenSearch operations
        and the break-even; fix the go / no-go thresholds first *(small–medium)*
  - [ ] F38.1 Degree and statistics summary (cannot change answers; feeds planner estimates and the F3 profile)
        *(small–medium)*
  - [ ] F38.2 Weighted edges from event logs: `(a, b, time bucket) → count, sum, first/last seen`; the append-only and
        star-tree candidate *(medium)*
  - [ ] F38.3 Edge indices from reference fields, routed with the source entity *(medium)*
  - [ ] F38.4 Saved-result reuse for repeated heavy queries, opt-in, age shown in the response *(small–medium)*
  - [ ] F38.5 Neighbour properties copied onto edges, opt-in per slow-changing property *(medium)*

- [ ] F39 **Cypher `RETURN` expressions** *(from F36.4; 457 refused TCK scenarios, 93 with a `MATCH`)*: aliases
      (`RETURN d.name AS n`), functions, arithmetic, `DISTINCT`, `SKIP`, computed in the engine over the rows the
      cursor returns; `count` / `sum` / `avg` stay with F18. Today every alias and expression is refused with a
      message (Q15, 7.11). *(medium, Opus for the design; needs a note first)*
- [ ] F40 **Cypher `WITH`** *(from F36.4; 371 refused, 270 with a `MATCH`)*: pass variables and computed values from
      one `MATCH ... RETURN` stage to the next, with grouping and `LIMIT`. After F39 and F18. *(large, design note
      first)*
- [ ] F41 **Cypher `OPTIONAL MATCH` and several `MATCH` clauses** *(from F36.4; 80 + 37 refused, all with a `MATCH`)*:
      a second `MATCH` that shares variables with the first (a join), and `OPTIONAL MATCH` (a left join, nulls for
      no match). Today both are refused (Q35). *(medium–large, planner work)*
- [ ] F42 **More `WHERE` forms in Cypher** *(from F36.4; 43 refused)*: pattern predicates (`WHERE (n)-[:R]-()`,
      `exists { ... }`, which Q42 shows is also a parser gap), `type(r) = 'X'`, ranges and `NOT` over a group. *(medium)*
- [ ] F43 **Path variables and relationship type union** *(from F36.4; 12 refused)*: `p = (a)-->(b) RETURN p`
      (shares the path result of F2.1) and `[:A|B]`. *(small–medium)*
- [ ] F44 **`UNION`, `UNWIND` and `CALL`: decide scope** *(from F36.4; 8, 160 and 36 refused, only 2, 9 and 2 with a
      `MATCH`)*: `UNION` of two patterns is feasible; `UNWIND` of a list is mostly a literal-list case; `CALL` is
      procedures. Proposal: build `UNION`, take `UNWIND $list` only as an `IN` filter, and call `CALL` out of scope;
      to be confirmed by the user. *(small, a decision)*

**Semantic-web and semantic-layer ideas** (from a comparison with [Ontop](https://github.com/ontop/ontop) and
[Apache Ossie Converters](https://github.com/apache/ossie-converters), 2026-12-10). Ontop is the closest analogue
to YANG-DB: a virtual knowledge graph over data that stays in its source (relational databases there, OpenSearch
here), queried with SPARQL through R2RML mappings, with RDFS / OWL 2 QL reasoning done by rewriting the query.
Ossie is not a query engine: it is a hub-and-spoke interchange format for BI semantic layers (datasets,
relationships, metrics, `ai_context`) with converters to dbt, Cube, Tableau, Snowflake, Power BI and others.
Listed in the order recommended.
- [ ] F45 **SPARQL that standard tools can use** *(0.25.0, owner decision 2026-12-31; was 0.20.0, moved from 0.19.0 on 2026-12-22; scope: [RELEASE_0.25.0_SCOPE](RELEASE_0.25.0_SCOPE.md))*: fix the open SPARQL projection bullet of Q36 first, then publish a
      coverage table like F36's (Ontop covers almost all of SPARQL 1.1), then `CONSTRUCT` and `ASK`, then an endpoint
      that follows the W3C SPARQL 1.1 Protocol (content negotiation, standard result formats), so RDF clients and
      editors can talk to YANG-DB. *(medium; Opus, changes query answers)*
- [ ] F53 **YANG-DB as an agent's memory** *(idea, 2026-12-11; after 0.17.0; needs a go-ahead and an estimate)*: persistent memory
      for AI agents kept as a graph in OpenSearch, the way [NeptuneMemory](https://github.com/aws/neptune-memory) (AWS, Apache-2.0,
      an MCP server over Neptune Analytics: episodes, decisions and what followed, versioned procedures, tasks and scopes, shared
      across agents with provenance) keeps it in Neptune. Read from its README only; its design is not studied.
      - **What YANG-DB would bring:** the same store holds the text, the vectors and the links, so recall is one pattern:
        `knn` finds the memories like the question (F16) and the pattern follows decision to outcome to task; the subgraph
        result (F27) is the context handed to the agent; the ontology (F46) types the memory (Episode, Decision, Task,
        Procedure, Scope, Agent) and tells the agent what it may ask; budgets (F26) bound a recall. It runs on any OpenSearch,
        including one the team already pays for, where NeptuneMemory needs a Neptune Analytics graph (about $0.48 an hour at
        the smallest size, by its README) plus S3 Vectors.
      - **What is missing, said plainly:** (1) **writes**: the engine reads graphs over indices and loads data in bulk;
        it has no Cypher `CREATE` and no write tools, so the memory service must write documents and link documents itself
        (a thin write layer, with ids that the patterns can join on); (2) **chains**: "what led to this decision" is a
        variable-length path (F2.2, not built); (3) **freshness**: OpenSearch shows a write after its refresh (about a
        second), so a memory written now is not guaranteed readable in the same turn, and there are no transactions;
        (4) **embeddings** must come from a model the service calls; (5) **provenance, versioning, ratings and handoffs**
        are product work, and so is per-agent isolation (the API keys of F1a are a start). NeptuneMemory is a whole product;
        this must not grow into a copy of it.
      - **Value:** moderate and unproven. The case is the OpenSearch footprint, and memory a team can also query as a graph.
        It is not a better memory than a dedicated service, and nothing is measured.
      - **Plan (small, in order):** (a) after F2.2: a memory ontology and a minimal write layer (`remember`, `relate`) as MCP
        tools next to F28's read tools *(2 units)*; (b) a recall task set (decisions made in earlier sessions, what a later
        session needs to know), answered with plain vector recall and with the graph, compared with intervals *(2 units)*;
        (c) only if (b) shows a gain: multiple agents on one memory, and what isolation needs *(decide then)*.
        Stop after (b) if the graph adds nothing.
- [ ] F52 **A graph step for agent retrieval** *(idea, 2026-12-11; after 0.17.0; needs a go-ahead and an estimate)*: add a graph
      rung to AWS's [agent-retrieval sample](https://github.com/aws-samples/sample-agent-retrieval-with-opensearch) (a retail
      assistant over OpenSearch Serverless: keyword, vector, hybrid, rerank, agent, memory, MCP) and measure what it adds.
      - **Where it could help:** that sample's agent has one tool, a hybrid product search, so it answers "find a product".
        It cannot answer questions that follow relationships: "accessories that go with what Bob bought", "other products
        from the brands of the three best matches", "what this shopper's past orders have in common". YANG-DB's `knn`
        (F16) finds the starting products by similarity and the pattern expands from them; the subgraph result (F27) is the
        compact context for the agent; the MCP server (F28) with the ontology's AI context (F46) lets the agent write a
        correct pattern instead of query DSL; budgets (F26) keep an agent's query from running away. The shopper's memory
        could also be a graph (shopper, bought, product) that the same patterns read.
      - **Where it would not help, said plainly:** the sample's headline score (NDCG@5 on 8,939 ESCI queries) judges one
        product list per query. Few of those queries follow a relationship, and the ESCI data has no co-purchase or
        compatibility links, so the score would likely not move, and a graph step must not be sold on it. It needs its own
        question set that does follow relationships, and a catalog with real links (product to brand, category, bundle or
        "bought together"), built or found first.
      - **Unknowns to settle before any promise:** (1) does the engine's REST bridge and SigV4 signing work against
        OpenSearch **Serverless** (service `aoss`)? Only a managed *domain* has been tested (the AWS smoke test); Serverless
        restricts some index and settings calls the bridge uses (Q49/Q50). (2) Is a second tool worth its tokens and latency
        for the agent: measure answer quality and cost with and without it. Neither is measured.
      - **Plan (small, in order):** (a) a spike: run the engine against a Serverless collection and write down what fails
        *(1 unit)*; (b) a relationship-rich retail sample and a 30 to 50 question set where the plain search is expected to
        fall short, with the answers checked by hand *(2 units)*; (c) the MCP tool added to that sample's agent, compared
        with and without, reported with intervals and what it cost *(2 units)*. Stop after (a) or (b) if the answer is no.
- [ ] F54 **Search that learns from use** *(idea, 2026-12-14; after 0.17.0 and F16's hybrid scoring; needs a go-ahead
      and an estimate)*: use what past queries showed to rank later results better and to pick better plans. The building
      blocks ship with OpenSearch: the [Learning to Rank plugin](https://github.com/opensearch-project/opensearch-learning-to-rank-base),
      User Behavior Insights (UBI, a log of queries and the results people used) and the Search Relevance Workbench.
      - **The rule:** learning may change the **order** of ranked or approximate results (`knn`, GraphRAG retrieval) and
        **how fast** a query runs. It must never change what an exact Cypher query returns.
      - **Plan (in order; each step only if the one before shows a gain):**
        (a) **Feedback log** *(small)*: record, UBI-style, which results of a `knn` or subgraph query were used: clicked,
        or cited by an agent through the MCP server (F28). Nothing can be learned without it.
        (b) **Learned re-ranking for retrieval** *(medium)*: re-score the `knn` hits and the F27 subgraph nodes with an
        LTR model over features such as vector similarity, BM25 score, hop distance, node degree and type, and past use;
        run as the plugin's rescore step. Measured on S7 (OpenAlex) against plain `knn` with intervals.
        (c) **Planner cost feedback** *(medium–large, new territory)*: record the real row counts of each plan step and
        correct the statistics behind the cost-based planner for later queries (adaptive query optimization); fewer bad
        starting points also means fewer F26 budget breaches. Measured as plan time and the runtime of the e2e query set.
        (d) **Remembered translations** *(small, with F28 and F46)*: keep question-to-pattern pairs that ran and were
        accepted, and offer them as examples next to the ontology's `exampleQuestions`.
      - **Unknowns:** whether the LTR plugin is available on Amazon OpenSearch Service and Serverless at our version;
        how much feedback a deployment needs before a model beats the plain score; privacy of the feedback log
        (it holds questions, so it needs a retention setting).
- [ ] GTM1 **Sales and product site: content** *(draft, 2026-12-21; design and build later)*: the page copy for "graph
      queries and evidence paths over OpenSearch, for AI agents": hero, problem, pillars, how it works, five use cases
      with an honest status each, measured proof only, a comparison, the design-partner program, a partner section,
      the engagement form's fields and an FAQ. Open: the placeholders marked `[TBD]` (pricing, contact, privacy, form
      routing). [docs/sales/site-content.md](../sales/site-content.md)
      - [x] **Home page built (2026-12-21):** `site/` holds a static home page from that copy (plain HTML and CSS, no build
        step; light and dark; form, `llms.txt`), checked by `.github/scripts/site_check.py`. To publish: a form endpoint,
        a contact email, a privacy notice and the domain (a separate repository or host, since the project site already
        uses this repository's Pages). Next: subpages per use case, a design-partner page, a partners page, a real query
        screenshot or recording.
      - [x] **Contact function (2026-12-21):** `site-functions/` (Firebase Cloud Function, Node 22): validates the form again,
        spam trap, 5 requests an hour per address (stored only as a salted hash), saves a lead in Firestore, optional email
        through the Firestore mail extension; 18 tests. Publishing is on Firebase Hosting (owner's decision); its
        `firebase.json` stays out of git. Never deployed or run in the emulator yet.
        [site/README.md](https://github.com/YANG-DB/yang-db/blob/main/site/README.md)
      - [x] **Privacy notice (2026-12-21):** `site/privacy.html`, a standard notice for the contact form (what is stored,
        salted IP hash, Google Firebase as processor, 24-month retention, rights), linked from the form and footer. The
        owner must confirm the responsible party and the retention period; it is not legal advice.
      - [x] **Sub-pages (2026-12-21):** one page per use case (`site/use-cases/*.html`, each with its honest status, what exists
        today and what does not) and `site/design-partners.html` (program, ask, what is not supported yet); the form
        preselects from `?interest=` and `?usecase=`; `site_check.py` now covers every page.
- [ ] F55 **AWS storage tiers and managed offerings** *(research, 2026-12-19; needs a go-ahead and an estimate per
      item)*: how YANG-DB can use Graviton, UltraWarm, cold storage, managed storage (OR1/OR2/OM2), OpenSearch Serverless,
      zero-ETL and S3 Tables (Iceberg) to cost less and scale further. A graph hop is many small lookups in sequence, so
      tiers pay off for data the planner can exclude (time partitions), not data it must walk. Directions, in suggested
      order: F55.1 Graviton by default (arm64 ECS tasks, Graviton nodes, measured price per query); F55.2 tier-aware
      planner and an ISM template that moves old time partitions to UltraWarm; F55.3 a zero-ETL quickstart (DynamoDB or
      DocumentDB through OpenSearch Ingestion, then the mapping assistant); F55.4 managed storage measured for bulk loads;
      F55.5 a Serverless compatibility mode (with F52); F55.6 Iceberg export and F31 offload to EMR Serverless; F55.7
      cold partitions brought back on demand; F55.8 federated hops through direct query on S3. AWS service facts are
      unchecked: each item confirms them first and records them in the AWS guide.
      [F55_AWS_STORAGE_TIERS.md](F55_AWS_STORAGE_TIERS.md)
      - **Strategy (2026-12-19):** YANG-DB as a graph and evidence-path layer over existing OpenSearch data. P0: a
        completeness contract and partition catalog (F55.2a: an answer says when it is incomplete or pending, through
        F26 budgets and F35 cursors), the zero-ETL quickstart (F55.3) and Graviton (F55.1). P1: tier-aware routing
        (F55.2b, after a warm-tier benchmark), Iceberg and F31 (F55.6), optimized storage (F55.4), Serverless (F55.5).
        Deferred: F55.7, F55.8. Each step has a measured condition before the next.
        [F55_STRATEGY.md](F55_STRATEGY.md)
- [x] F46 **AI context on the ontology** *(0.17.0, with F28)*: optional descriptions, synonyms, instructions and example questions on
      entity types, relationship types and properties (Ossie's `ai_context`), returned with the ontology. Feeds the
      MCP server (F28) and text-to-query prompts. *(small)*
      Done 2026-12-11: `aiContext` `{description, synonyms[], instructions, exampleQuestions[]}` on `EntityType`,
      `RelationshipType` and `Property`, optional and omitted when empty; in the Dragons ontology; tests in
      `AiContextTest` and `CatalogOntologyAiContextTest`.
- [ ] F47 **Class and property hierarchies at query time** *(class hierarchies done 2026-12-24, #548; relationship and data-property hierarchies (`rdfs:subPropertyOf`) deferred; 0.20.0, moved from 0.19.0 on 2026-12-22)*: keep `rdfs:subClassOf` and `rdfs:subPropertyOf` from
      OWL import (first check what `OWLToOntologyTransformer` keeps today) and expand a type in a pattern into the
      union of its subtypes, as Ontop does for RDFS / OWL 2 QL. Builds on the label union of Q5.
      *(medium; Opus, changes query answers)*
- [ ] F48 **Standard mappings in and out, and an RDF export** *(first slice merged 2026-12-31, #672, for 0.23.0; design [F48_R2RML_SUBSET](F48_R2RML_SUBSET.md); left: where to keep the source IRIs (an optional `iri` on ontology types, the owner decides), export of a mapping as R2RML, Turtle; moved from 0.19.0 on 2026-12-22)*: import R2RML, or RML for JSON sources (a closer fit
      for documents), into YANG-DB's mappings (F21); export the mapped graph as N-Triples or Turtle, like
      `ontop materialize` (today only CSV, JSON and XML convert into RDF, `CsvToRdfConverter` and its siblings).
      *(medium)*
- [ ] F49 **Constraints in mappings that the planner uses** *(0.20.0, moved from 0.19.0 on 2026-12-22)*: declare unique keys, foreign keys, not-null and
      cardinality on mapped indices (Ontop's lens constraints), so the planner can drop redundant joins and choose
      better plans. Design note first. *(medium–large; Opus, changes query answers)*
- [ ] F50 **Ossie interchange and metrics**: export the ontology as an Ossie model (indices as datasets, relationship
      types as relationships) and import dbt or Cube semantic models into an ontology; named metrics on the ontology
      give F18 a declarative home. Keep unknown extensions so a round trip loses nothing, with a round-trip test
      matrix in the style of Ossie's `interop/` (also for OWL and the GraphQL schema). Export as SHACL shapes is a
      follow-up for F7. *(medium)*

- [ ] F51 **Logical entities defined by a query** *(F51.1 in 0.19.0, done; F51.3 in 0.20.0; proposed 2026-12-10)*: a business entity or
      relationship type defined as a query over indices rather than as one index, the Global-As-View pattern of
      virtual knowledge graphs. Prior art: R2RML's `rr:sqlQuery` logical tables and Ontop lenses, RML logical sources,
      Ossie / Cube / LookML derived datasets, SQL:2023 property graphs over views (Oracle), and Elasticsearch /
      OpenSearch transforms, which their docs call "entity-centric indices". Examples: "VIP Customer" (customers with
      `tier: gold`), "Session" (log events per user and time window), "Service" and "calls" (from OpenTelemetry spans,
      S2), "shares device" between accounts (S5). The hard parts: a stable ID for a derived entity (a key template such
      as `session:{user}:{bucket}`), pushing a filter on the entity down into its query, planner statistics, and
      freshness. Design note first.
  - [x] F51.1 **Filter entities** *(small–medium; done 2026-12-22, #483, design #480)*: a mapping carries a DSL `query` fragment, filter context only,
        ANDed into every search on that entity; statistics from `_count`. Safe for answers, covers most business
        subsets.
  - [ ] F51.2 **Aggregated entities, virtual** *(medium–large, later)*: a composite aggregation plus a key template,
        paged at query time; read-only, for small result sets. Only if a dataset needs it.
  - [ ] F51.3 **Aggregated entities and derived relationships, materialized** *(first slice #671 and engine slice #674 merged 2026-12-31, for 0.23.0; left: decision 7, direct relationships, and a refresh schedule; medium–large, new territory; with
        F38)*: the same definition run as an OpenSearch transform into an entity-centric index, refreshed on a
        schedule, then mapped like any index; the transform's lifecycle is managed by the engine.

**Ideas not to adopt:** a separate storage backend like JanusGraph's (it would undo YANG-DB's reason to exist), and
full transactions with locking (OpenSearch can't support them; F6 uses optimistic concurrency).

**Showcase datasets** (from the review of the OpenSearch Playground, 2026-11-28). These are graph demos on data
OpenSearch users already have: preinstalled on playground.opensearch.org, and one click away under "Add sample data"
in any Dashboards, including Amazon OpenSearch Service.
- [ ] S1 **Flights** (`opensearch_dashboards_sample_data_flights`: 13,059 flights, 156 airports, 4 carriers). The
      model is `(Airport)<-[DepartsFrom]-(Flight)-[ArrivesAt]->(Airport)` and `(Flight)-[OperatedBy]->(Carrier)`,
      plus a derived `(Airport)-[Route]->(Airport)` with flight counts and prices.
      - **Queries it shows off:** one-stop connections, routes that avoid bad weather, delays per hub.
      - **Prototype:** `examples/flights/` with an extraction loader (it reshapes the data until F21 exists).
      - **Then:** e2e queries, the site's query explorer and a playground tab. The example page
        ([docs/examples/flights](../examples/flights/index.html), 2026-11-30) has the schema, the indices, live
        queries and the projection walkthrough. One-stop connections work from 0.12.0 (Q23 fixed).
- [x] S2 **OpenTelemetry traces** (showcase, 2026-11-30: `examples/otel`, five structural queries in e2e; interactive page
      [docs/examples/otel](../examples/otel/index.html); Q24, found while recording it, is fixed) (`otel-v1-apm-span-sample` and `-service-map-sample` on the Playground; "Sample
      Observability Logs, Traces, and Metrics" in Dashboards 2.x/3.x: 8,033 spans, 1,592 traces, 15 services). The
      model is `(Service)-[Calls]->(Service)`, `(Span)-[ChildOf]->(Span)`, `(Span)-[In]->(Trace)` and
      `(Span)-[Of]->(Service)`.
      - **Why it matters:** the index format is the one Data Prepper writes, so a demo that works on the sample works
        on users' real trace data.
      - **Path depth:** deep call chains need variable-length paths (F2.2).

**More showcase datasets** (proposed 2026-12-02, S3 to S5 planned for **0.19.0** (moved from 0.18.0 on 2026-12-17), S6 and S7 with vectors for **0.20.0** (moved 2026-12-22); see the [release plan](#release-plan-set-2026-12-02)). S1 and S2 cover transport and observability, and Dragons covers a
synthetic social graph. These add well-known public data from other domains, each chosen for a kind of graph question
the existing examples don't ask. Each one follows the S1/S2 pattern: a loader under `examples/<name>/`, 5–10 queries in
e2e, an interactive page under `docs/examples/<name>/`, and queries that use paths, patterns, `NOT` and `search.*`.
- [x] S3 **IMDb** *(done 2026-12-23, #520; walkthrough #522; e2e recorded results and preview image still missing)* (entertainment; the [IMDb non-commercial datasets](https://developer.imdb.com/non-commercial-datasets/),
      ~10M titles, ~15M people). The model is `(Person)-[ActedIn {character, order}]->(Title)`,
      `(Person)-[Directed|Wrote|Produced]->(Title)`, `(Episode)-[EpisodeOf {season, number}]->(Series)` and
      `(Title)-[HasGenre]->(Genre)`.
      - **Queries it shows off:** degrees of separation between two actors (the Kevin Bacon game, needs F2.1 `shortestPath()`), co-star
        networks, actor–director pairs that recur, actors who never worked with a given director (`NOT`), text search
        on titles and character names inside a pattern.
      - **Licence:** personal and non-commercial use, no redistribution. The loader downloads the TSVs itself; the repo
        ships no IMDb data, and e2e uses a small generated fixture with the same shape.
      - **Size:** load a subset by default (titles with more than N votes, roughly 50k titles and their people); the
        full set is an opt-in stress test. Popular actors with thousands of edges test fan-out *(medium)*
- [x] S4 **LDBC Social Network Benchmark** *(SF0.1 example done 2026-12-23, #519; walkthrough #523; the SF100 scale test below is not started; recorded results and preview image still missing)* (benchmark; [LDBC SNB](https://ldbcouncil.org/benchmarks/snb/)). The graph
      counterpart of TPC-H: a data generator with scale factors (SF0.1, SF1, SF10…) and a published set of queries
      (Interactive and BI workloads). Persons, forums, posts, comments, tags, places and organisations.
      - **Plan:** [S4_LDBC_SCALE_TEST.md](S4_LDBC_SCALE_TEST.md) (2026-12-02): the case that YANG-DB is the
        cheapest practical way to query large OpenSearch data as a graph, tested at SF100 against Amazon Neptune,
        Neo4j on EC2, Neptune Analytics and hand-written code, with pass thresholds fixed in advance (latency, added
        cost, freshness, onboarding, impact on existing search) and the deep-path workload where YANG-DB is expected
        to lose. Test budget ≈ $1,100 for SF10–SF100; AWS open-source credits.
      - **Landscape:** [S4_COMPETITIVE_LANDSCAPE.md](S4_COMPETITIVE_LANDSCAPE.md) (2026-12-02): the AWS options for
        graph queries over OpenSearch data (native PPL `join` / `graphlookup`, Neptune, Neptune Analytics, in-place
        engines, self-managed), when YANG-DB is and isn't the better choice, and the evidence each claim needs.
      - **Why it matters:** numbers that can be compared with other graph databases, and data that grows on demand.
        It is what would make [docs/benchmark.md](../benchmark.md) credible outside the project.
      - **Scope:** start with the Interactive "short reads" (IS1–IS7) and a few complex reads that fit today's
        language; record which queries need F2.2 (variable-length paths) or aggregates, and track them as gaps.
      - **Overlap:** a social graph like Dragons; the reason to add it is the benchmark, not the domain *(medium–large)*
- [x] S5 **Financial transactions / fraud** *(done 2026-12-23, #521; walkthrough #524; recorded results and preview image still missing)* (finance; [LDBC FinBench](https://ldbcouncil.org/benchmarks/finbench/), or
      [PaySim](https://www.kaggle.com/datasets/ealaxi/paysim1) as a smaller start). The model is
      `(Account)-[Transfer {amount, ts}]->(Account)`, `(Person|Company)-[Owns]->(Account)`, `(Loan)-[DepositTo]->(Account)`,
      `(Medium)-[SignIn]->(Account)`.
      - **Queries it shows off:** money that goes round in a cycle, multi-hop transfer chains inside a time window,
        accounts that share a device or a guarantor, fan-in/fan-out of transfers. This is where graph queries beat SQL
        most clearly.
      - **Why it fits OpenSearch:** transaction logs already live in OpenSearch for many users, so a mapping onto an
        event index (like S1 and S2) is the realistic case *(medium)*
- [x] S6 **ICIJ Offshore Leaks** (merged 2026-12-24, #545, in 0.20.0-SNAPSHOT: a generated stand-in, 12 queries, page, walkthrough, e2e; not measured on the full database) (investigation; [Offshore Leaks Database](https://offshoreleaks.icij.org/pages/database),
      ODbL licence, ~800k entities). The model is `(Officer)-[OfficerOf]->(Entity)`, `(Intermediary)-[IntermediaryOf]->(Entity)`,
      `(Entity|Officer)-[RegisteredAddress]->(Address)`, and `SameAs` links between records.
      - **Queries it shows off:** "how are these two companies connected?", officers shared across jurisdictions, entities
        registered at the same address, fuzzy name search (`search.fuzzy`) as the starting point of a path.
      - **Licence:** ODbL needs attribution, and the data names real people; the page says where it comes from and
        avoids featuring private individuals in its examples *(medium)*
- [ ] S7 **Documents and entities for GraphRAG** (0.17.0; [OpenAlex](https://openalex.org), CC0): a topic-sized subset of
      papers with their abstracts, authors, institutions, topics and citations. Abstracts are embedded with an open model
      into a `knn_vector` field of the same index.
      - **Queries it shows off:** "papers similar to this question, and the authors and institutions two hops from them",
        hybrid keyword + vector starting points (F34 + F16), the subgraph returned as an LLM's context (F27), and the same
        questions asked by an agent through the MCP server (F28).
      - **Why not S6:** the Offshore Leaks database holds entities and links but not the leaked documents' text, so it
        has nothing to embed.
      - [x] **Dataset, loader and sample** (2026-12-11, `examples/openalex`, [page](https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/openalex-graphrag.md)):
        `fetch_openalex.py` (topic subset from the OpenAlex API, abstracts rebuilt from the inverted index, optional
        `--embed` with all-MiniLM-L6-v2), ontology `OpenAlex` (Paper, Author, Institution, Topic; authored,
        affiliated_with, has_topic, cites), `load_openalex.py`, a 200-paper sample with embeddings (~0.37 MB) and
        Python tests in CI. **Run on a live engine 2026-12-12** (image built from main): the loader
        had two bugs (the index body's `_comment` key made OpenSearch refuse it, so `embedding` was mapped `float`; and the
        index file typed only `embedding`, so on a fresh cluster `year` and `citedByCount` were mapped as text, which cannot
        be sorted and compares numbers as strings: CI's e2e caught it; both fixed, tested) and `embedding` is now an ontology `knn_vector(384)` property; `knn` and one and two hops from it match
        OpenSearch's own answers and the CSVs. e2e: `openalex_check` (knn, a year filter, a text match (Q52), one and two hops) and
        `openalex_subgraph_check` (F27 subgraph equals the expected nodes and edges; F26 `maxNodes` refuses or truncates).
        **Found:** `knn AND search.match` applied the text after the k nearest (Q52, fixed 2026-12-15: folded into the knn filter); a refused budget answered HTTP 500 (Q53, fixed
        2026-12-15: 422 on every route). Was open: the
        ontology has no vector property type, so `embedding` lives only in `mappings/paper-index.json` (TODO F16)
      - [ ] **Queries on it**: the knn start, one and two hops, and the F27 subgraph are done and in e2e; the hybrid start (knn AND a text match) is fixed and in e2e (Q52); the same questions through F28 (MCP) are open (moved to 0.18.0, 2026-12-14). The **evidence** below: answer quality measured once; Bedrock comparison open
      - [x] **Evidence: graph retrieval against plain vector retrieval** (built and measured once, 2026-12-14,
        [`examples/openalex/evidence`](https://github.com/YANG-DB/yang-db/blob/main/examples/openalex/evidence/README.md)):
        a fixed 2,000-paper copy (committed, ~3.7 MB, with each paper's own byline in `paper-docs`), 30 relationship
        questions and 6 controls with ground truth from the data's edges, checked by hand; `run_evidence.py` asks each
        question as plain k-NN documents and as knn + pattern + subgraph cursor from the same k nearest papers, scores
        precision and recall with bootstrap intervals and times both; unit tests need no engine; CI runs it on a manual
        run only (Docker e2e job). **Measured** (one CI run, OpenSearch 3.10.1, run 49359239473): relationship F1 0.77
        graph against 0.31 vector at k = 1 (difference 0.46, interval 0.30 to 0.63), 0.55 against 0.25 at k = 5; ties on
        authors, topics and the controls; both fail together when knn misses the paper (7 of 30 at k = 1); graph request
        median 57 to 69 ms against about 3 ms. Truth uses the same edges the graph reads, one dataset, one run
      - **Evidence still to collect:** cost and data freshness against Amazon Bedrock Knowledge Bases' GraphRAG (Neptune
        Analytics), as in S4; the same questions through an LLM and through F28 *(medium)*
- [ ] S8 **Second-order exposure from news, GraphRAG on one OpenSearch** (draft plan 2026-12-12,
      [S8_FINANCIAL_GRAPHRAG_DEMO.md](S8_FINANCIAL_GRAPHRAG_DEMO.md); builds on S7, F16, F26, F27, F28): real 13F holdings and GLEIF
      ownership as the skeleton, a fictional-name Tier 1 with a synthetic supplier layer and planted events (scored against
      known answers), and a Tier 2 on real names with LLM-extracted supplier edges (hand-checked precision, no recall claim).
      Compared with a keyword alert, vector-only RAG and the AWS Neptune reference pipeline. Needs S7 run on a live engine
      first; thresholds and the Neptune arm await the maintainer *(large)*
- [ ] S9 **Incident blast radius and root cause on trace data in OpenSearch** (draft plan 2026-12-12,
      [S9_OTEL_ROOT_CAUSE_DEMO.md](S9_OTEL_ROOT_CAUSE_DEMO.md); extends S2): the Improving benchmark's `obgen` data with its
      five planted incidents as ground truth, a second index provider for the OTel-native span fields, queries Q1–Q11
      against Trace Analytics, PPL/DSL and optionally ClickHouse. The claim is expressiveness, not speed. Needs
      permission from the benchmark owners before any use of the generator, and F2.2 is optional *(large)*
- **Order within 0.18.0:** S3 first (the best-known data, and a natural graph), then S5 and S6 (new domains), then S4,
  whose queries that need aggregates (F18) are recorded as gaps.
- **Reviewed and set aside (2026-12-02):**
  - **NYC Taxi trips:** a fact table rather than a graph: ~265 zones as nodes and hundreds of millions of trips as
    edges between them, the same origin–destination shape as S1. Useful only as an edge-volume stress test for the
    benchmark suite.
  - **TPC-H / TPC-DS:** relational star schemas built for aggregates and joins, not traversals; S4 gives the same
    "standard benchmark with a scalable generator" with queries meant for graphs.
- **Reviewed and set aside (2026-11-28):**
  - **eCommerce:** only 46 customers, and the products sit in an array inside each order.
  - **Web logs:** randomly generated, so any pattern a query finds is noise.
  - **Jaeger:** 379 spans; a smaller copy of S2.
  - **The Playground's security audit logs:** visitor IP addresses, and not loadable elsewhere.
  - **The VPC flow and CloudTrail integration samples:** 22 and 50 documents, too small.

**AWS readiness** (blueprint: [docs/deploy/aws.md](../deploy/aws.md), 2026-11-30). The engine can run next to an
existing Amazon OpenSearch Service domain today, as an ECS task with a SigV4 signing sidecar. To call it supported:
- [ ] F1: SigV4 and API authentication in the engine (the sidecar and a gateway stand in until then; design: [F1_AUTH.md](F1_AUTH.md))
- [x] F22.3: aggregates over saved results for any ontology (an index per ontology, for 0.13.0)
- [ ] Smoke test of the blueprint against a real domain (3.x and 2.19), and the resulting permission list folded
      back into `docs/deploy/aws/fgac-role.json`
      - [x] Built, **not yet run** (2026-12-09): the manual workflow `aws-smoke.yml` (environment `aws-smoke`, OIDC
            role, runbook [docs/deploy/aws/smoke/README.md](../deploy/aws/smoke/README.md)) creates a one-node
            domain, creates the FGAC role from `fgac-role.json`, runs the engine with `opensearch.auth.type = sigv4`
            as the engine role, loads the Dragons data, compares counts with the domain's `_count`, exercises
            `fuse_system` and `DELETE /fuse/projection?olderThan=`, and always deletes the domain. It checks the
            engine's SigV4 and the role only; the blueprint stack ([yangdb-ecs.yaml](../deploy/aws/yangdb-ecs.yaml): the ECS service, the sidecar and the internal load balancer; the template creates no NAT gateway, your subnets bring NAT or VPC endpoints) is **not** part of it. That template is written but has not been deployed or verified in an ECS task, and no release is scheduled for that check.
            It cannot run until the GitHub environment `aws-smoke` and the secret `AWS_SMOKE_ROLE_ARN` exist.
            First attempt (2026-12-09, 2.19) failed at the build step (`MVN` unset in the workflow) before any AWS call: no
            domain, no cost. Fixed; the role ARN is now a masked secret, because a variable shows the account ID in
            the public run log.
            Second attempt (2026-12-10): the OIDC login worked; `create-domain` was refused because the access policy file
            had line breaks (AWS checks it against `.*`); the script now writes it on one line. No domain was created.
            Third attempt (2026-12-10): same refusal, because the file still ended with a line break; the script now
            writes none, and the test checks the exact output. No domain was created.
            Fourth attempt (2026-12-10, 2.19), the first to reach the engine: SigV4 against a real domain, the FGAC role
            from `fgac-role.json` (0 responses of 403), the tutorial load (0 problems), the count of every type, the
            `fuse_system` query / cursor / page documents, the next page and `DELETE /fuse/projection?olderThan=` all
            passed; the domain was deleted and verified gone. Two checks failed (one hop MemberOf 551 stored / 83 from
            the engine, Own 963 / 96): the tutorial CSVs hold edges to vertices that are not in them, the engine answers
            only complete relationships (83 and 96 are exactly the CSV edges with both vertices), so the check was
            wrong, not the engine; it now compares with that number.
            Fifth attempt (2026-12-10, 2.19, after the hop fix and the rehearsal were merged): **passed**, all 15 checks and
            the teardown (no domain left); about 36 minutes, 17 of them waiting for the domain. Proved: SigV4 against a
            real domain, the `fgac-role.json` role (no 403 in the engine log), the load, counts, the two hops, `fuse_system`
            documents, the next page, saved results and their delete. Not proved: 3.x, the ZSTD codec, large bulk loads
            (429 advice stays derived), the ECS / ALB / NAT stack, IAM-only and basic-auth domains, a minimal permission
            list. AWS spend not measured.
      - [x] Rehearsal (2026-12-10): `smoke_checks.py --local-opensearch` runs the same checks on the CI Docker OpenSearch in
            the Docker e2e job, no AWS and no signing, so a flaw in a check shows in CI first (the hop flaw would have). It
            checks the checks, not SigV4 or the role. Green in CI on its PR (#351).
      - [x] First clean run on 2.19 (2026-12-10); the result is in `docs/deploy/aws.md`
      - [x] Production rows (2026-12-10, **run on AWS, 2.19, passed**; rehearsed in CI; the results are in `docs/deploy/aws.md`): latency (p50/p95), 10 concurrent
            workers, an engine restart (what survives; whether an old cursor continues is reported, F35.3b), the engine's index
            settings, a service probe as the master user (`index.codec` zstd / zstd_no_dict / best_compression / default,
            shards, force-merge) and credential renewal (a second engine on `credential_process`, expiry at minute 15,
            renewal at minute 5, about 18 more minutes, workflow input `credential_renewal`). The workflow takes 3.9 (the latest the service offers) as
            `opensearch_version`.
            Measured (run 6, one-node `t3.small.search`, about 48 minutes): 50 of 50 concurrent one-hop queries right (6.2 per
            second); engine healthy again 6 s after a restart, `fuse_system` documents and counts unchanged, the pre-restart
            cursor still answered its next page; all four codecs accepted with 2 shards and a force-merge; 17 of 17 queries
            answered across the first credentials' expiry (renewal by `credential_process`); latency p50 / p95 616 / 1,214 ms
            (count), 533 / 981 ms (one hop), 328 / 414 ms (first page). The probe's own check of left-over throw-away indices
            said 1, not understood yet. AWS spend not measured.
      - [x] Q48 (2026-12-10): the concurrency row's first CI runs had 9 and 11 of 50 answers with no rows. Engine bug, not
            the check: `/run` scanned the classpath for its cursor type on every call, and concurrent scans closed each
            other's jar; the failure went out as a 2xx answer with the error inside. Fixed (one scan; such a failure is now
            HTTP 500) and the row now counts an answer holding an error as an error. See KNOWN_ISSUES Q48.
      - [x] Bulk load and minimal role (2026-12-10, built, not yet run on AWS): `--bulk-rows` loads generated Horse rows in one request
            (100,000 on AWS, 20,000 in the CI rehearsal, which reloads the tutorial data afterwards) and reads the write and
            search thread-pool `rejected` counters; `--phase minimize` (input `minimize_permissions`, off by default) takes each
            permission of the engine role away in turn and reports which break a small suite. Not shown needed is not shown unneeded.
      - [x] Run 8 on OpenSearch 3.9 (2026-12-11, owner's word): the checks passed except the projection test at 10,000 and 100,000 rows (HTTP 500):
            the engine role lacked `indices:data/read/scroll/clear` and the failed clear failed the answer (Q51, fixed: the engine logs
            and goes on). Probe and minimize steps were skipped because the checks step failed, so those are still unmeasured. The
            1,000-row case: normal run 615 ms, projection run 1,669 ms, full read-back 777 ms, first page 189 ms against 324 ms re-run.
            Still to do: grant the scroll permissions and `fuse_node_info` in `fgac-role.json`, let probe/minimize run after a failed step, rerun.
      - [ ] Run 9 and what comes with it (planned 2026-12-11, not started; each needs the owner's word, an estimate card, and a fresh
            word for the run itself, which spends their money):
            - [x] **Role file** (built 2026-12-14, not yet run on AWS): add `indices:data/read/scroll` and `indices:data/read/scroll/clear` (cluster permissions) and the
                  `fuse_node_info*` index to `docs/deploy/aws/fgac-role.json` (the smoke script builds the role from it), and say so in
                  `docs/deploy/aws.md`; a test per entry. The engine already survives a refused clear (Q51), so the grant is for tidiness
                  (no scroll left open until its keep-alive) and to stop the 403 every 30 s on `fuse_node_info`.
            - [x] **The 0.17.0 features in the smoke checks** (2026-12-14, built, not yet run on AWS; rehearsed in CI with
                  `--feature-checks`): knn on 200 generated documents with a 16-dimension `knn_vector` (the 5 nearest to three known
                  vectors, nearest first, against a brute-force cosine order computed in the script), traversal budgets (`onBreach: fail`
                  refused naming budget and hop, `truncate` flagged), the subgraph cursor on the tutorial data (edge count equals the CSV
                  count), and the engine routes fuse-mcp calls (catalog list and get with `aiContext`, cypher run, explain, projection list,
                  read-back and aggregate). Not covered: the fuse-mcp process itself, a knn index with a faiss or nmslib engine, hybrid
                  text and vector search (the Docker e2e checks it, Q52), the 422 status on the cursor page route (covered since the Q53 fix: the check requires 422 on `POST /query` and the page route).
                  The engine role's index list gained `smoke_knn`.
            - [x] **Workflow** (built 2026-12-14, not yet run on AWS): make the probe, minimize and renewal steps run after a failed checks step (`!cancelled()`-style;
                  teardown stays `always()`), with a wiring test. Run 8 lost them to one failing check.
            - [x] **Large scale input** (built 2026-12-16, not yet run on AWS): the workflow takes `scale` (off | large). Large is one `m6g.large.search` node
                  with 100 GB gp3, a 1,000,000-row bulk load and projections of 100,000 and 1,000,000 rows, then the latency, concurrency and budget checks again
                  (`--rerun-after-bulk`). Off is unchanged (tests pin the cluster config and the arguments). Timeout stays 120 minutes. AWS cost not measured.
            - [x] **The next-page check read the wrong place** (fixed 2026-12-17, PR `fix/smoke-next-page-error`): the engine puts a page's error at `data.error`;
                  the smoke check read only the top level, so a failed page could pass. One helper, `answer_error`, now looks at both places for the
                  fuse_system next-page check and the check after a restart; 5 tests. The same top-level-only reads remain on the projection,
                  delete and bulk-load checks (flagged, not changed: no known failing answer there yet).
            - [x] **Run 9 on 3.9** (2026-12-17, owner's word; `minimize_permissions` on, renewal off): 51 checks, 50 passed, 1 failed (the projection
                  at 100,000 rows, a flaw in the check, see the next item). The MCP routes passed (`get_ontology` with `aiContext`, `run_cypher`,
                  `explain_cypher`, list, read and aggregate of a projection). Bulk load of 100,000 Horse rows (4.7 MB): all loaded, 0 failed, 55 s,
                  1,829 rows/s. Projection of about 1,000 rows: saved rows equal the normal run (1,010), read back in 2 pages in 532 ms, the write
                  1,326 ms against 1,261 ms for the normal run, pays off after 0.1 reuse; of about 10,000 rows: 10,500 rows, 11 pages in 3,957 ms, write
                  3,448 ms against 5,188 ms, pays off after 0.0 reuse; the aggregate over saved rows took p50 308 ms and 235 ms against 1,261 and
                  5,188 ms to run the query again. Latency on the tutorial data, p50: count of Dragon 530 ms, one hop MemberOf 479 ms, first page of
                  10 Persons 395 ms. The 3 knn queries, the budgets and the subgraph passed. After an engine restart: healthy again after 6 s,
                  `fuse_system` documents unchanged (query 154, cursor 168, page 150), Dragon count 1,000; the cursor made before the restart answers
                  HTTP 500 (the 409 answer is in PR #415, not merged). Minimal-role scan: without `indices_all` the suite stops at a saved projection
                  with HTTP 500 (guess: the projection index needs it; not confirmed); every other single-permission removal listed still passed.
                  The run's teardown started deleting the domain; the owner checks in the console that it finished. AWS cost not measured.
            - [ ] **Projection check at 100,000 rows** (fails in run 9: the normal run counted 0 rows, 100,500 were stored, and the read-back
                  stopped on a page without `assignments`): the cause was not confirmed (no raw answer kept). Most likely the one page of 200,000 rows
                  asked for the normal run. Fix in PR `fix/smoke-projection-100k`: the normal run is read in pages of 10,000 until a page without
                  rows, a page without rows ends the read-back, and a page that is not a page of rows (error, truncated, no `results`) is a fail row
                  that names its keys; 4 tests. The scale `large` targets (100,000 and 1,000,000) use the same code. Not run on AWS since; the projection
                  write still asks for one large page.
            - [x] **Run at scale `large` with 500,000 bulk rows on 3.9** (2026-12-17, owner's word; one `m6g.large.search` node, `--bulk-rows 500000`,
                  main with #414, #415 and #416): every check passed but 3. Bulk load of 500,000 Horse rows (23.8 MB) in 44 s, 11,338 rows/s, 0 failed.
                  Projection of about 100,000 rows: 100,500 saved, read back in 101 pages in 25.2 s, the write 19.3 s against 10.9 s for the normal
                  run. Of about 500,000 rows: 500,500 saved, 501 pages in 124.1 s, the write 82.0 s against 34.7 s, the aggregate p50 298 ms against
                  34.7 s to run the query again, the first page read p50 198 ms against 516 ms to re-run it. The projection index: 75,549,637 bytes,
                  1,204,000 documents (nested ones included). No write or search rejections. Latency on the tutorial data, p50: count of Dragon
                  600 ms, one hop MemberOf 566 ms, first page of 10 Persons 356 ms; 10 workers, 50 queries all right at 13.9 queries/s. After the
                  restart: healthy after 6 s, the `fuse_system` counts equal before and after. The teardown deleted the domain (the owner checks the
                  console). Not measured: AWS cost, engine memory. The 3 failures and their fixes (PR `fix/smoke-scale-reads-restart-aws`):
                  - `check_scale_reads`: HTTP 500 (no body kept). It counted the 500,500 Horses with one page of 100,000 rows asked of
                    `/query/cypher/run`, the mistake #416 fixed in the projection check. Now the count reads pages of 10,000 (2 runs, the count must
                    equal the domain's), and a failed read is a fail row with the status and the start of the engine's answer.
                  - The cursor made before the restart answered 404 (next page) and 500 (new page), where the Docker rehearsal answers 409.
                    Most likely cause, from the code: the check asked for the cursor of `smoke-persons`, the query of the `fuse_system` check made
                    at the start of the run. It is `_volatile` with the default ttl of 5 minutes, and at scale the restart comes far later, so the
                    engine read the query back as expired and answered as for an unknown query (404 on nextPageData; 500 on the page route,
                    whose unknown-query answer was then still 500; 404 since KNOWN_ISSUES Q56). The rehearsal restarts within the 5 minutes. Not proven: the
                    run kept no answer body. Now the check makes its own query, with a ttl of an hour, just before the restart and refreshes
                    `fuse_system` first; each row shows the status, the start of the engine's answer and what `fuse_system` holds for the query
                    and cursor (storage type, age against ttl, cursor state); the tutorial query's two answers are info rows (expected 404 at
                    scale). The run page also shows the engine log from the restart on (errors and warnings, then the last 80 lines, words that
                    could name the domain or account removed, `log_tail.py`). 12 tests. Needs an AWS run to confirm (the owner decides).
            - [x] **Several engine tasks on one runner** (built 2026-12-17, PR `feat/smoke-multi-task`, not yet run on AWS; owner's decision:
                  least outstanding requests, option A, smoke only): workflow input `engine_tasks` (1, 2 or 3, default 1; 1 is the usual run,
                  unchanged, tests pin its docker command and arguments). With 2 or 3, that many engine containers on one Docker network and
                  nginx `least_conn` in front (`docs/deploy/aws/smoke/balancer.sh`, the closest local match to the load balancer's least
                  outstanding requests, an approximation; no stickiness, no retry). New rows: a saved page made on task 1 read on task 2; the
                  next page and a new page of that cursor asked on task 2 (409 expected, F35.3a; the row shows the real answer); next pages
                  through the balancer (answered against 409, info); the same 100-query load on task 1 and through the balancer, side by side
                  (queries/s, p50, p95; measured, no scaling claim); requests per engine from the balancer's `X-Upstream-Addr` header; each task's
                  `/fuse/metrics` before and after (the first CI rehearsal found the query timer absent: Q58, the engine does not time
                  `GET /query/cypher/run`; flagged, not fixed). All
                  containers share the runner's CPU: balancing, not scale-out. The other checks stay on task 1. `results.json` key `multi_task`,
                  a small table in the benchmark report; the CI Docker e2e job rehearses the two-engine flow. No engine code changed.
            - [x] **The two-engine rehearsal's "99 of 100 right"** (PR `fix/smoke-rehearsal-99-of-100`, 2026-12-17): the load rows
                  now say what each wrong answer was (status and body, relationship count, or exception; `not_right` in
                  `results.json`). The one wrong answer was a connection closed with no HTTP answer that never reached the
                  engine (its log has one request fewer, no error), not wrong rows: KNOWN_ISSUES Q59, cause not found (Docker's
                  port proxy or the engine's Jooby/Netty server). The concurrency and load checks now ask such a request once
                  more and say so in the row (`asked_again`); anything with an answer is never asked again. 5 tests.
            - [ ] **Fold the measured permission list into `fgac-role.json`** once a minimize run has executed (blocked on run 9).
            - [ ] **Request-size limit and in-place upgrade:** the ~10 MB request limit of small instance types against the bulk
                  size, and an in-place upgrade 2.19 to 3.9 with the checks run before and after (about 4 units, own PR).
            - [ ] **To look at:** the bulk load took 29 s in run 8 against 14 s in run 7 for the same rows (not investigated);
                  runs 6 to 8 leave logs to delete (`gh api -X DELETE repos/YANG-DB/yang-db/actions/runs/<id>/logs`) and the run
                  pages to check in a browser.
      - [x] AWS topology page (2026-12-17, docs only): `docs/deploy/aws-topology.html` draws the Fargate and OpenSearch layout and the call sequence of a
            query and its next page, with who calls what; linked from the guide's "More tasks" bullet, which now says scaling is by `DesiredCount`
            only, with no autoscaling policy and no per-task throughput measured.
      - [x] Q57 flagged (2026-12-17, docs only): `GET .../cursor/{cursorId}/page` answers 404 for an unknown cursor but the spec documents no 404; spec-only fix to decide.
      - [x] **Run at scale `medium` with 500,000 bulk rows on 3.9** (2026-12-17, owner's word; one `m6g.large.search` node, 50 GB gp3, main with #419; renewal and minimize off): all 58 checks passed, 0 failed, 35 info rows. Bulk load of 500,000 Horse rows in 33 s, 15,167 rows/s. Projection of about 100,000 rows: 100,500 saved, read back in 101 pages in 11.4 s, the write 14.5 s against 7.5 s for the normal run, aggregate p50 131 ms, first page read p50 69 ms against 460 ms to re-run. Of about 500,000: 500,500 saved, 501 pages in 55.5 s, the write 56.4 s against 24.0 s, aggregate p50 121 ms, first page read p50 70 ms against 249 ms to re-run. Projection index 76,250,421 bytes, no write or search rejections. Latency on the tutorial data, p50: count of Dragon 265 ms, one hop 234 ms, first page of 10 Persons 145 ms; 10 workers, 50 queries all right at 19.0 queries/s (24.0 with the bulk rows loaded). The paged count of 500,500 Horses (#419) took p50 24.4 s over 52 pages. Restart: healthy after 6 s, `fuse_system` counts equal before and after. The cursor made just before the restart (own 1-hour query) answered 409, as on Docker. The 5-minute `smoke-persons` cursor answered 404 on the next page and 500 on a new page, with the store holding neither its query nor its cursor document: that confirms the 500k-run restart failures were an expired query (Q56, fixed in #420), not an AWS difference; whether the sweep deleted the documents or they only stopped being served is not distinguished. Recorded in `docs/benchmarks/aws/medium.json` and the report. Not measured: AWS cost, engine memory, 1M-row time.
      - [x] Smoke unit test fix (2026-12-17): `test_engine_with_one_task_starts_exactly_the_usual_container_and_no_balancer` checked that the fake key "AK" is absent from the docker log, which failed whenever the random temp directory name held "AK" (seen in CI on #425); the fake values are now long and unique.
      - [x] Run 7 on OpenSearch 3.9 (2026-12-10, owner's word; renewal and minimize off): the checks passed, including a 100,000-row load in one
            request (4.7 MB, 0 failed, 14 s, 7,194 rows/s), 50 of 50 concurrent hop queries right, latency p50 / p95 604 / 790 ms (count of
            Dragon), 584 / 807 ms (one hop), 347 / 382 ms (first page of 10), a restart healthy after 6 s with the `fuse_system` documents
            unchanged, and all four codecs accepted. The probe step failed on a flaw in the check: the thread-pool call's `filter_path`
            failed the SigV4 signature (HTTP 403), so rejections under the load were not read; and "probe indices left: 1" counted the empty
            JSON list `[]` as one index. Fixed in the smoke-probe PR; domain deleted and verified. Spend not measured.
      - [x] Projection at scale (2026-12-10, built, not yet run on AWS): `--projection-sizes` runs the same query on the generated Horse rows
            normally, with the projection cursor (the write), read back in pages and aggregated, and reports each time, that rows saved equal
            rows of the normal run, the saved index's size on disk (probe) and how many reuses repay the write, derived from the measured
            times. CI runs 1,000 and 10,000 rows in the rehearsal; the workflow runs 1,000, 10,000 and 100,000. Not covered: a zstd projection index
            on AWS (the engine's codec is set at its start).
      - [x] Q49 and Q50 (2026-12-10, engine bugs seen in the smoke work's logs): on a remote cluster (the REST bridge, so every
            AWS domain) the bulk-load profile never applied: the bridge had no update-settings call, `LoadProfile` logged
            `UnsupportedOperationException: indices:admin/settings/update` and the load ran with the domain's refresh interval,
            leaving a marker document behind. The bridge now sends `PUT /<index>/_settings` and `POST /<index>/_forcemerge` through
            the same REST client as its other calls (basic auth and SigV4 included). And the traversal strategies shared by every
            query were published in two unlocked steps on first use, so a query racing the first one could run with
            `PathRetractionStrategy`; now built once under a lock. See KNOWN_ISSUES Q49, Q50. Not yet seen on AWS: a load with
            the profile on a domain.
      - [ ] Run those on 2.19 and on 3.9 (minimize_permissions still to run, on the owner's word); then fold the measured result into `fgac-role.json`; the ECS / ALB /
            sidecar stack, IAM-only and basic-auth domains and multi-node stay open
- [x] 0.12.0 released, so that the Event / Derived / Field mappings come in a published image (and 0.13.0, with
      aggregates over saved results for any ontology)
- **Standing rule:** AWS is a long-term target. A feature that changes how the engine connects, what it calls or
  writes in OpenSearch, its API's authentication, mappings, saved results or scaling updates the guide in the same
  PR ([the checklist](../deploy/aws.md#keeping-this-guide-current)).

**Suggested order:** F1, F3 and F15 (small, unblock real users); then F2 and F16 (the clearest positioning: graph and
vector search over the OpenSearch data you already have); then F4; then the write path (F6–F10). The target release
for each is in the [release plan](#release-plan-set-2026-12-02).

Sources: [JanusGraph changelog](https://docs.janusgraph.org/changelog),
[JanusGraph Elasticsearch/OpenSearch index backend](https://docs.janusgraph.org/index-backend/elasticsearch/).

## Dev environment notes
- JDK 11 + Maven; Docker via colima on macOS. Quickstart: [docker/README.md](https://github.com/YANG-DB/yang-db/blob/main/docker/README.md).
- Homebrew's Maven runs on Homebrew's newest JDK (27 on 2026-11-26), where Mockito-based tests fail
  (`Could not modify all classes [class java.lang.Object, ...]`). Set `JAVA_HOME` to the JDK 11 first.
- With the repo open in VS Code, its Java extension compiles into the same `target/` folders and leaves broken classes
  that an incremental Maven build reuses ("Unresolved compilation problem", or a type with no package). Build with
  `clean`.
- Stacked PRs: merge the base, retarget the stacked PR to `main`, then merge it. Merged right after its base, #197
  went into the base's branch instead of `main` and had to be re-landed (#198), as #164 did before (#165).
- Full tutorial load sequence: `GET /fuse/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId` → `POST /fuse/catalog/ontology` (Dragons.json) → `GET /fuse/load/ontology/Dragons/init` → `POST /fuse/load/ontology/Dragons/csv/load?directive=INSERT&type=vertex|edge&label=<Type>` per CSV.
- With the Docker stack up, run tests on other ports (see the agent rules above) or stop it first (`docker compose -f docker/docker-compose-os.yml stop`, data volumes are kept).
- On external (non-APFS) drives macOS writes `._*` sidecar files that break git and Maven; delete them before building and set `git config core.fileMode false`. They also block OpenSearch from deleting index folders, so keep the test node's data off such drives with `-Dfuse.test.data.dir=/tmp/...`.
