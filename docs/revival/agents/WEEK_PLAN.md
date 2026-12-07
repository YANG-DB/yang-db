# Week plan, 2026-12-07 to 2026-12-13: ship 0.15.0, start 0.16.0

The lead follows this file and dispatches from it. Decided by the user: **budget $300** API-equivalent (as
`agent_cost.py` reports it), **at most 3 agents at once**, scope **0.15.0** (F2, F3, F36.1–F36.2, F37.1–F37.2),
then the first **0.16.0** items. Rules: [CLAUDE.md](https://github.com/YANG-DB/yang-db/blob/main/CLAUDE.md),
[EFFICIENCY.md](EFFICIENCY.md), [COORDINATOR.md](COORDINATOR.md), [ROADMAP](../ROADMAP.md).

**Start of the week (lead, in order):** 1. send the questions of §4 in one AskUserQuestion; 2. spawn the D1 tasks of
§2; 3. report the D1 checkpoint (§7) in the evening.

## 0. Calibration (data, not guesses)

| Source | Planned | Measured | $ / unit | Notes |
|---|---|---|---|---|
| 0.14.0 (14 units, 20 PRs) | $94 at $6.7/u | **$62.41** | **$4.46** | Opus $43, Sonnet $19; $3.12 per PR; 5.6 active h (0.40 h/u) |
| 0.13.0 (15 PRs) | — | $63.38 | — | all Opus; $4.23 per PR |
| Nov 29–Dec 1 window (55 u) | — | $275 | $5.0 | EFFICIENCY §2 |
| Last week, Nov 30–Dec 7 | — | **$309.73** | — | Opus $282 (91%), Sonnet $28, Haiku ~$0; subagents $36; cache reads 54%; 3,704 calls; per day $144 / $72 / $38 / $45 / ~0 / $7 |

**Rates used in this plan:**
- **Opus, known code: $4.5/u** (0.14.0 measured).
- **Opus, new territory: $8/u** (EFFICIENCY's $10, scaled by 0.14.0 coming in 34% under plan). Range ×0.7–1.5.
- **Sonnet: $2.5/u** (same tokens per unit, half the price, +10% for extra turns).
- **Haiku: ~$0.1** per CI-log summary or search.
- **Time:** 0.35 active h/u.

**Shift away from Opus.** Last week was 91% Opus; this plan is **80% Opus, 19% Sonnet, 1% Haiku**.
- **20 units on Sonnet:** $50 instead of $90 on Opus, a **$40 saving**.
- **CI watched by background `gh pr checks --watch`, failed logs summarised by Haiku:** about $8 saved (no Opus polling).
- **Opus agents search through Explore on Haiku:** about $15 saved (an estimate, ~10% of Opus agent cost).
- **Total ≈ $63** (21% of the week), plus **$15** if the lead runs on Sonnet (§4, AQ3).
- **Cache reads (54%):** one task per session, and the lead starts a fresh session each morning.

## 1. Budget

**Totals:** committed $200.5 + stretch $54.5 = **$255 planned (85%)**; **reserve $45 (15%)** for CI reruns, review
fixes, F2 overrun and the release. If the reserve is untouched on Sat evening, S8 F1b ($16) may draw it down to
$29: then **$271 (90%)**.

| Id | Task | Lane | Units | Model | $ | Active h | Day |
|---|---|---|---|---|---|---|---|
| — | This plan + D1 morning (spent) | lead | — | Opus | 10 | — | D1 |
| A1 | F2 design note | A | 1 (new) | Opus | 8 | 0.4 | D1 |
| A2 | F3 design note | A | 1 | Opus | 4.5 | 0.3 | D1 |
| A3 | F2a variable-length paths | A | 4 (new) | Opus | 32 | 1.4 | D2–D3 |
| A4 | F2b `shortestPath()` | A | 2 (new) | Opus | 16 | 0.7 | D4–D5 |
| A5 | F3 `?profile=true` | A | 2 | Opus | 9 | 0.7 | D4 |
| A6 | F35.2 pages any task can read | A | 2 | Opus | 9 | 0.7 | D6 |
| A7 | F1 design note | A | 1 (new) | Opus | 8 | 0.4 | D6 |
| B1 | F37.1 test rule | B | 1 | Sonnet | 2.5 | 0.35 | D1 |
| B2 | F37.2 diff-coverage gate | B | 3 | Sonnet (AQ3) | 7.5 | 1.0 | D1–D2 |
| B3a | F36.2 design note + spike | B | 1 (new) | Opus | 6 | 0.4 | D2 |
| B3b | F36.2 TCK runner | B | 2 (new) + | Opus | 18.5 | 0.8 | D3 |
| B4 | F10a loads in chunks (L5) | B | 2 | Sonnet | 5 | 0.7 | D5 |
| C1 | F36.1 Cypher coverage inventory | C | 2 | Sonnet | 5 | 0.7 | D1 |
| C2 | F15 metrics endpoint | C | 1 | Sonnet | 2.5 | 0.35 | D2 |
| C3 | F35.1 save queries, plans, cursors | C | 1 | Sonnet | 2.5 | 0.35 | D3 |
| C4 | F2 docs, tutorial, e2e | C | 2 | Sonnet | 5 | 0.7 | D4–D5 |
| C5 | F3 docs, playground, e2e | C | 1 | Sonnet | 2.5 | 0.35 | D4 |
| C6 | Release 0.15.0 + post-release PR | C | 2 | Sonnet | 5 | 0.7 | D5–D6 |
| R | Unanchored Opus review: F2a, F3, F2b, F35.2 | lead | — | Opus | 10 | — | D3–D6 |
| W | CI watch (background) + Haiku log summaries | lead | — | Haiku | 2 | — | daily |
| L | Lead: dispatch, merges on the user's word, rebases, reports | lead | — | Opus (AQ3) | 30 | ~0.5/day | daily |
| **Committed** | | | **31 u** | | **200.5** | **~11** | |
| S1 | F36.3 compatibility page | B | 1 | Sonnet | 2.5 | 0.35 | D4 |
| S2 | F37.3 coverage ratchet | B | 1 | Sonnet | 2.5 | 0.35 | D6 |
| S3 | Q20 V1 cycle reported, not a crash | A | 1 | Opus | 4.5 | 0.35 | D6 |
| S4 | F35.3 cursor continues after a restart | A | 3 | Opus | 13.5 | 1.0 | D7 |
| S5 | F35.4 AWS blueprint without sticky sessions | C | 1 | Sonnet | 2.5 | 0.35 | D7 |
| S6 | F1a API auth: basic + API keys (needs A7 agreed) | C | 3 (new) | Opus | 24 | 1.0 | D7 |
| S7 | F37.6 complexity-aware gates | B | 2 | Sonnet | 5 | 0.7 | D7 |
| **Stretch** | | | **12 u** | | **54.5** | | |
| S8 | F1b SigV4 / basic auth to OpenSearch (reserve only) | C | 2 (new) | Opus | 16 | 0.7 | D7 |

| Lane | Committed | Stretch | Model mix |
|---|---|---|---|
| A Engine | $86.5 | $18 | Opus |
| B Gates, CI, TCK | $39.5 | $10 | Sonnet + Opus (B3) |
| C Docs, service edges, release | $22.5 | $26.5 | Sonnet + Opus (S6) |
| Lead, reviews, CI, planning | $52 | — | Opus + Haiku |
| **All** | **$200.5** | **$54.5** | Opus $203, Sonnet $50, Haiku $2 |

**Daily burn and checkpoint.** Cumulative plan, from `agent_cost.py --since 2026-12-07 --total`:

| Day | D1 Mon 7 | D2 Tue 8 | D3 Wed 9 | D4 Thu 10 | D5 Fri 11 | D6 Sat 12 | D7 Sun 13 |
|---|---|---|---|---|---|---|---|
| Day $ | 38 | 32 | 45 | 31 | 27 | 33 | 50 |
| Cumulative $ | 38 | 70 | 115 | 146 | 173 | 206 | 255 |

- The lead runs `python3 .github/scripts/agent_cost.py --since 2026-12-07 --total` every morning and after each merge
  batch.
- **Over by more than 20%** (actual above 1.2× cumulative): cut the next items on the cut list (§6) until the
  remaining plan fits, and tell the user in that day's report.
- **Under by more than 20% on D4:** pull stretch items forward, in §6 order.
- **An agent at 1.5× its estimate** reports `blocked`; the lead then decides between finishing, splitting and cutting.

## 2. Lanes, ownership, order

**Lanes:** one agent per lane at a time, so at most 3 at once. Haiku helpers are subagents inside a lane, and CI
watches are background shell commands, not agents.

| Lane | Owns (only this lane edits) | Ports / data dir | Q-numbers for new issues |
|---|---|---|---|
| **A Engine** (Opus) | `fuse-asg`, `fuse-model` query/ASG classes, the Cypher translator (`extensions/cypher` or its current module), `fuse-dv/*` planner (epb), executors and cursors (`fuse-core` executor, `unipop-core`), V1 ASG builder | 9230 / 9330, `/tmp/yangdb-es-A` | Q38–Q41 |
| **B Gates, CI, TCK** | `.github/` (workflows, scripts), `CLAUDE.md`, `docs/revival/agents/README.md`, `docs/how-we-build.html`, `docker/tck/` (new), the loader (`LoadUtils` and its tests) for B4 | 9210 / 9310, `/tmp/yangdb-es-B`; TCK stack: compose project `yangdb-tck`, 9260 / 8898 | Q42–Q45 |
| **C Docs, service edges, release** | `docs/` (tutorials, examples, spec, site pages, releases), `docker/e2e/`, `fuse-service` routes and metrics (not the query execution path), the `fuse_system` store (F35.1), poms at release time | 9220 / 9320, `/tmp/yangdb-es-C` | Q46–Q49 |

- **Cross-lane edits:** a change outside your lane is reported to the lead, who either reassigns it or sequences it.
  - F3 (A) and F15 (C) both touch `fuse-service`: F15 must not edit the query controller or the executor; it
    instruments through a separate listener. If it has to touch the same file, it waits for F3 to merge.
  - New dependencies go into the root pom only from C2 (Micrometer); anyone else asks first.

**Dependency graph:**
```
B1 F37.1 ─────────────────────────────▶ (rule for every later PR)
B2 F37.2 gate ──merge before──▶ A3 F2a, A5 F3, A4 F2b merge (they rebase and must pass it)
A1 F2 note ─agreed─▶ A3 F2a ─▶ A4 F2b ─▶ C4 F2 docs/e2e ─▶ (0.17 S3 IMDb degrees of separation)
A2 F3 note ─agreed─▶ A5 F3 ─▶ C5 F3 docs
C1 F36.1 ─▶ B3a TCK note ─agreed─▶ B3b runner ─▶ S1 F36.3 page
{B1,B2,C1,B3b,A3,A5,(A4)} merged + CI/e2e green ─▶ C6 release 0.15.0 ─▶ post-release PR
F35 note (agreed 12-02) ─▶ C3 F35.1 ─▶ A6 F35.2 ─▶ S4 F35.3 ─▶ S5 F35.4
A7 F1 note ─agreed─▶ S6 F1a ─▶ S8 F1b
C2 F15, B4 F10a: independent
```
- **Gate before the feature PRs (decided):** F37.2 merges in batch 2, before F2a, F3 and F2b. They are the largest
  answer-changing changes of the release, and a gate that lands after them would miss exactly the code it exists for.
  The gate is cheap, lands on D2–D3, and its threshold is tuned on the last 5 merged PRs before it goes live.
- **Design notes:** each feature gets its note first (ROADMAP release plan). It is merged as "Design (agreed)" only on
  the user's word, as #281 was. F35 already has its note.

**Day by day** (each line: lane A | lane B | lane C; lead items after the bar):

| Day | A Engine | B Gates / TCK | C Docs / service / release | Lead |
|---|---|---|---|---|
| D1 Mon 7 | A1 F2 note, then A2 F3 note | B1 F37.1, then B2 F37.2 | C1 F36.1 inventory | §4 questions; batch 1 to the user in the evening |
| D2 Tue 8 | A3 F2a (after the F2 note is agreed) | B2 done; B3a TCK note + spike | C2 F15 | merge batch 1 on the user's word |
| D3 Wed 9 | A3 F2a → PR; review R | B3b TCK runner → PR | C3 F35.1 | batch 2 (F37.2 first) |
| D4 Thu 10 | A5 F3 → PR; start A4 F2b | S1 F36.3 page | C5 F3 docs; start C4 F2 docs | batch 3; check the release condition |
| D5 Fri 11 | A4 F2b → PR | B4 F10a | C4 done; C6 release prep | batch 4; **target: cut 0.15.0** |
| D6 Sat 12 | A7 F1 note, A6 F35.2, S3 Q20 | S2 F37.3 | C6 post-release PR | last day to cut 0.15.0 |
| D7 Sun 13 | S4 F35.3 | S7 F37.6 | S5 F35.4, S6 F1a (if A7 agreed), S8 if the reserve allows | week report; EFFICIENCY calibration row; next week's draft |

- **Within lane A:** the next task starts from `origin/main` when its files don't overlap the open PR. Otherwise it
  starts from that PR's branch and rebases after the merge.
  - F2b starts from F2a's branch.
  - F3 starts from `main`.

**Shared-file rules:**
- `docs/revival/ROADMAP.md`: each PR edits only its own item's lines. The lead alone edits the release-plan table,
  the "Release x ✅" sections and the order of items.
- `docs/index.html`: each PR adds or edits only its own `<li>` (Done at the end of the list, Next only on release).
- **On a rebase conflict** in these two files, keep both sides. Never drop another PR's line.
- `docs/dashboard/data.json`: never hand-merge it. After a rebase, run
  `git checkout origin/main -- docs/dashboard/data.json && python3 .github/scripts/dashboard.py --snapshot`, and
  commit.
- `docs/deploy/aws.md` (F15, F10a, F35.x, F1, the release): edit only your own section; on a conflict, keep both
  sides.
- **Lead only:** `STATUS.md`, `KNOWN_ISSUES.md` numbering (lanes use their Q range), `agents/lead.md`,
  `agents/README.md`, and this file.
- **Rebase order** = the merge order in the batch (§5). After each merge, the lead rebases the next PR (mechanical),
  or messages its agent if code conflicts.
- **Docker:** the lead is the only writer of the `dragons-graph` stack. Agents send read-only queries or run their own
  ports and compose project.

## 3. Tasks

**How to spawn:**
- Agent tool: `subagent_type: general-purpose`, `isolation: "worktree"`, `model` as listed, `name` = the agent name.
- Prompt = the **common block** with the task's fields filled in, followed by the task's **brief**.
- Every PR goes to `main` unless noted.

**Common block** (paste, fill `{…}`):
```
You are agent {name}, lane {lane}, on YANG-DB: an ontology-driven graph query engine over OpenSearch 3.10.1, Java 21,
Maven; repo /Volumes/X9 Pro/projects/yang-db. Work only in your own git worktree.
FIRST: `git fetch origin && git checkout -B {branch} {base, default origin/main}`. Read CLAUDE.md,
docs/revival/agents/EFFICIENCY.md, docs/revival/agents/COORDINATOR.md §6–§9 and docs/revival/agents/WEEK_PLAN.md
task {id}. Post your estimate card in your first report. The plan says {units} u, {model}, ~${usd}; if your card is
more than 25% higher, report blocked and wait for the lead.
Edit only: {modules}. Anything else: ask the lead. Tests on your own ports:
-Dfuse.test.http.port={http} -Dfuse.test.transport.port={transport} -Dfuse.test.data.dir=/tmp/yangdb-es-{X}.
Docker: read-only queries to :8888/:9200; the lead is the only writer.
Rules:
- Tests (F37.1): add or update tests for every use case you touch, including existing code you change. Code you
  change that has no coverage gets characterization tests first. Put the coverage delta in the PR body (CI step
  summary, or `bash .github/scripts/coverage.sh` before/after).
- Build narrowly: export JAVA_HOME=/opt/homebrew/opt/openjdk@21 inside every script;
  `mvn -o -q -pl <module> -am install -DskipTests`, then `-Dtest='<Class>, !**/._*'`. Run long builds in the
  background. Delete `._*` files before git and Maven.
- Search with an Explore subagent on model haiku. Read line ranges, not whole files. Keep tool output short.
- In the same PR:
  - ROADMAP: your item's lines only.
  - docs/index.html: your own <li> only.
  - docs/deploy/aws.md if you touch connection, auth, indices, mappings, scaling or releases.
  - `python3 .github/scripts/dashboard.py --snapshot`.
  - `python3 .github/scripts/doc_links.py` must pass.
  - New issues: your lane's Q-numbers ({qrange}).
- Commits end with "Co-Authored-By: Claude {Opus|Sonnet} 5.5 <noreply@anthropic.com>". The PR body ends with
  "🤖 Generated with [Claude Code](https://claude.com/claude-code)" and states the estimate against the actual
  (`python3 .github/scripts/agent_cost.py --since <start day> --total`).
- Push your branch and open the PR with `gh pr create --base {base branch, default main}`. Never push main, never merge.
- Final report ≤250 words: PR URL, what changed, tests (fail-before / pass-after), coverage delta, estimate against
  actual, open questions.
Reporting: report your status to the dashboard with ONE command, no extra text around it:
  python3 .github/scripts/trace.py --agent <your-name> --task "<task, <=100 chars>" --model <opus|sonnet|haiku> \
    --status <working|done|blocked> --step "<what you are doing now>" [--next "<next step>"] [--est <USD>] \
    [--blocker "<why, <=120 chars>"] [--pr <PR URL>]
Report: at start (with --est from your estimate card); after each major step, and at least every 5 minutes of work;
on every status change; when blocked (--status blocked --blocker "..."); and a final --status done --pr <URL>.
```
Lane fields:
- **A:** http 9230, transport 9330, X=A, Q38–Q41.
- **B:** http 9210, transport 9310, X=B, Q42–Q45.
- **C:** http 9220, transport 9320, X=C, Q46–Q49.

**Gates on every PR:**
- CI `Build & test` and `Docker e2e` (including the benchmark: at most 10% more OpenSearch operations).
- `ignored_tests.py` and `doc_links.py`.
- The snapshot check (soft).
- **After B2 merges:** diff coverage ≥ 80% and total coverage ≥ the main baseline.
- Answer-changing PRs (marked ★): an Opus review that isn't anchored on the author (task R) and the Docker e2e.

### Lane A: Engine (Opus)

**A1 `weekplan-a1-f2-note`.** F2 design note.
- **Branch:** `docs/f2-design`. **Estimate:** 1 u new, Opus, $8, 0.4 h. **Gate:** the user agrees.
- **Goal:** `docs/revival/F2_PATHS.md`, deciding:
  - Cypher forms: `-[*a..b]->`, `-[:T*a..b]-`, `shortestPath(...)`, `allShortestPaths` (refused or not).
  - Semantics, per the §4 AQ1 answer.
  - The engine max hop count and its config key.
  - How a variable hop becomes ASG (a new element or a repeat quantifier) and the plan (bounded BFS over hops, one
    search per frontier batch, a visited set per path).
  - Cursor output: paths, CSV, count, `RETURN` of a path variable.
  - Limits and errors (Q34-style refusals), interaction with Q6/Q20 cycles, cost per hop, and the e2e oracle.
- **Acceptance:**
  - The note has a "decisions for the user" list of at most 5 items.
  - A cost estimate for A3 and A4 (escalate if more than 30% over plan).
  - ROADMAP F2 links the note.
- **Brief:** "Write the F2 design note per WEEK_PLAN A1. Read ROADMAP F2, Q6, Q20, F36, the Q15 note
  (docs/revival/Q15_RETURN_PROJECTION.md) as the pattern for a design note, and the Cypher translator's
  relationship-pattern code (Explore/haiku to find it). No code changes."

**A2 `weekplan-a2-f3-note`.** F3 design note.
- **Branch:** `docs/f3-design`. **Estimate:** 1 u, Opus, $4.5, 0.3 h. **Gate:** the user agrees.
- **Goal:** `docs/revival/F3_PROFILE.md`, deciding:
  - The `?profile=true` contract on `/fuse/query/{cypher,v1,…}/run` and on cursor or page calls.
  - The per-step record: ASG element, plan step, OpenSearch requests, hits, ms, the planner's estimate against the
    actual count.
  - Where the counters hook in (the executor's search calls), and zero overhead when it is off.
  - The response shape and JSON Schema.
- **Acceptance:** fields specified with an example response; the A5 estimate.
- **Brief:** "Write the F3 design note per WEEK_PLAN A2. Read ROADMAP F3, Phase 7 (7.12 slow-log analysis) and
  docs/benchmark.md for what is already counted. No code changes."

**A3 ★ `weekplan-a3-f2a`.** F2a variable-length paths.
- **Branch:** `feat/f2a-var-length-paths`. **Estimate:** 4 u new, Opus, $32 ($22–48), 1.4 h.
- **Gates:** the F2 note agreed; F37.2.
- **Goal:** `-[*a..b]->` and typed or undirected variants run as the note says; unbounded or over-max forms are
  refused with an explicit error.
- **Acceptance:**
  - Unit tests on the translator (ASG) and the planner.
  - An executor IT on the Dragons fixtures: for every e2e case, the rows equal the union of the fixed-length
    patterns a..b (the oracle), with the note's uniqueness rule.
  - Refusal tests.
  - Characterization tests for the existing hop code it changes.
  - e2e cases in `docker/e2e/doc_queries.py` checked against the oracle.
  - Benchmark: existing queries keep their OpenSearch ops.
  - Diff coverage ≥ 80%.
- **Brief:** "Implement F2a per docs/revival/F2_PATHS.md (agreed). Lane A modules only. Build the oracle check
  first and make it fail, then implement. Keep `shortestPath` out (A4)."

**A4 ★ `weekplan-a4-f2b`.** F2b `shortestPath()`.
- **Branch:** `feat/f2b-shortest-path`, from F2a's branch until F2a merges.
- **Estimate:** 2 u new, Opus, $16, 0.7 h. **Gates:** F2a merged; F37.2.
- **Goal:** `shortestPath((a)-[*..n]-(b))` as a BFS that stops at the first depth reaching `b`.
- **Acceptance:**
  - The IT oracle: the minimum length among the F2a rows; one path or all, per the note.
  - Unreachable gives 0 rows.
  - The max-hop refusal.
  - e2e cases.
  - Diff coverage ≥ 80%.
- **Brief:** "Implement F2b per F2_PATHS.md on top of F2a; reuse F2a's BFS; tests first."

**A5 ★ `weekplan-a5-f3`.** F3 query profiling.
- **Branch:** `feat/f3-profile`. **Estimate:** 2 u, Opus, $9, 0.7 h. **Gates:** the F3 note agreed; F37.2.
- **Goal:** `?profile=true` returns the per-step profile of the note.
- **Acceptance:**
  - With profile on, the rows are the same as with it off.
  - The profile's request count equals the requests actually sent (counted by a test double).
  - With it off: no extra allocations on the hot path, and the benchmark ops are unchanged.
  - Unit tests and an IT; an e2e check that the profile sums match.
  - Diff coverage ≥ 80%.
- **Brief:** "Implement F3 per docs/revival/F3_PROFILE.md (agreed). Lane A modules plus the query route parameter in
  fuse-service; don't touch metrics (lane C, F15)."

**A6 ★ `weekplan-a6-f35-2`.** F35.2 finished pages that any engine task can read.
- **Branch:** `feat/f35-2-shared-pages`. **Estimate:** 2 u, Opus, $9, 0.7 h. **Gates:** C3 merged; aws.md.
- **Goal:** finished result pages are written to and read back from `fuse_system`, with F22.3's expiry, per
  [F35_DURABLE_CURSORS.md](../F35_DURABLE_CURSORS.md).
- **Acceptance:**
  - An IT where two engine instances share one node: one makes the pages, the other reads them.
  - Expiry tested.
  - The e2e rows are unchanged.
  - The AWS guide section updated.
- **Brief:** "Implement F35.2 per the F35 note; build on F35.1's store (lane C's code: read it, change it only
  through the lead)."

**A7 `weekplan-a7-f1-note`.** F1 design note.
- **Branch:** `docs/f1-design`. **Estimate:** 1 u new, Opus, $8, 0.4 h. **Gate:** the user agrees.
- **Goal:** `docs/revival/F1_AUTH.md`:
  - API auth (per §4 AQ4: basic and API keys first, JWT later) on the Jooby routes.
  - Where the keys live, and their hashing and rotation.
  - Towards OpenSearch: basic auth and SigV4 through the REST client.
  - Config, a threat model, and the impact on the AWS guide and the Dashboards plugin.
  - Estimates for S6 and S8.
- **Brief:** "Write the F1 design note per WEEK_PLAN A7; read ROADMAP F1, F14 and docs/deploy/aws.md. No code."

**S3 ★ `weekplan-s3-q20`.** Q20: a V1 cycle is reported, not a crash.
- **Branch:** `fix/q20-v1-cycle`. **Estimate:** 1 u, Opus, $4.5.
- **Acceptance:** a test that fails first (StackOverflowError), then `/run` and `/validate` give the cycle error;
  docs/spec/v1/rules.md rule 3 is updated.
- **Brief:** "Fix KNOWN_ISSUES Q20: detect `next` cycles in the V1 ASG builder before recursion. Reuse F2's
  visited-set helper if it fits."

**S4 ★ `weekplan-s4-f35-3`.** F35.3: a cursor continues after a restart.
- **Branch:** `feat/f35-3-restart-cursor`. **Estimate:** 3 u, Opus, $13.5.
- **Acceptance:**
  - An IT that kills and restarts the engine mid-cursor: the next page continues with no duplicates and no gaps on
    the same Point in Time.
  - A lease test: a second task takes the cursor over after the heartbeat expires.
  - aws.md updated.
- **Brief:** "Implement F35.3 per the F35 note, on F35.1 and F35.2."

### Lane B: Gates, CI, TCK

**B1 `weekplan-b1-f37-1`.** F37.1 test rule (Sonnet).
- **Branch:** `docs/f37-1-test-rule`. **Estimate:** 1 u, $2.5.
- **Goal:** the ROADMAP F37.1 text goes into CLAUDE.md "Rules", `agents/README.md` (rules) and EFFICIENCY §1 (the
  estimate card gets a `Tests:` line: the use cases touched and the tests that cover them, counted in the size).
  The COORDINATOR brief template gets "report the coverage delta".
- **Acceptance:** `doc_links.py` passes; the wording matches neighbours (short bullets).
- **Brief:** "Do F37.1 exactly as ROADMAP F37.1 says; docs only."

**B2 `weekplan-b2-f37-2`.** F37.2 diff-coverage gate (Sonnet per §4 AQ3, Opus otherwise).
- **Branch:** `ci/f37-2-diff-coverage`. **Estimate:** 3 u, $7.5 ($13.5 on Opus).
- **Goal:** `.github/scripts/diff_coverage.py` and a CI step after Coverage:
  - Inputs: `coverage/coverage.xml` (merged JaCoCo, from `coverage.sh`) and
    `git diff -U0 origin/<base>...HEAD -- '*/src/main/**/*.java'`.
  - Map each changed line to the `<sourcefile>`/`<line nr mi ci>` entries; only executable lines count.
  - Fail if diff coverage < 80% or total line coverage < the baseline in `docs/coverage-badge.json` on main (minus 0.1
    for noise).
  - The step summary lists the uncovered changed lines per file.
  - A PR with no executable Java changes passes.
- **Acceptance:**
  - `test_diff_coverage.py` (unittest, like `test_dashboard.py`) with fixture XML and diffs: partial lines, renamed
    files, deleted-only, non-Java.
  - The PR body has a dry run over the last 5 merged PRs (their diff coverage), and the threshold is justified from it.
  - Documented in COORDINATOR (gates) and `how-we-build.html` (gates list).
- **Brief:** "Implement F37.2 to the spec in WEEK_PLAN B2. Python stdlib only."

**B3a `weekplan-b3a-tck-note`.** F36.2 design note and spike (Opus).
- **Branch:** `docs/f36-2-tck-design`. **Estimate:** 1 u new, $6. **Gates:** C1 merged; the user agrees.
- **Goal:** `docs/revival/F36_TCK.md`:
  - Which openCypher TCK release, and the license (Apache 2.0: vendor the read-only `.feature` files under
    `docker/tck/features/` with NOTICE, or fetch them in CI).
  - Count the read-only scenarios per feature group (a Haiku subagent does the counting).
  - How "Given" graphs are loaded, per §4 AQ2.
  - The pass / refused / wrong mapping, and the output JSON consumed by C1's yml and S1.
  - A spike: 10 scenarios run by hand, with their results.
- **Brief:** "Write the F36.2 note and spike per WEEK_PLAN B3a; read ROADMAP F36 and docs/spec/cypher-coverage.yml."

**B3b ★ `weekplan-b3b-tck`.** F36.2 TCK runner (Opus).
- **Branch:** `test/f36-2-tck-runner`. **Estimate:** 2 u new + spike carry-over, $18.5, 0.8 h. **Gate:** the note
  agreed.
- **Goal:** `docker/tck/run_tck.py` runs the subset against the e2e stack and writes `docker/tck/results.json`
  (per scenario and per group: pass, refused, wrong, error).
  - A CI job step in the Docker e2e job, report-only.
  - The first numbers go into ROADMAP F36 and the yml.
- **Acceptance:**
  - Runner unit tests (Gherkin parsing, result comparison: unordered rows, typed values).
  - A wrong answer is "wrong", never "refused".
  - The run takes < 5 min in CI.
- **Brief:** "Implement the TCK runner per docs/revival/F36_TCK.md (agreed)."

**B4 `weekplan-b4-f10a`.** F10a: loads in chunks with backpressure; fixes L5 (Sonnet).
- **Branch:** `feat/f10a-chunked-loads`. **Estimate:** 2 u, $5.
- **Goal:** `LoadUtils.load` sends bulks of at most N rows / M MB (config keys, defaults from the 7.4 growing-bulk
  numbers), retries 429 / `rejected_execution_exception` with backoff, and reports per-chunk failures without
  failing the rows already loaded.
- **Acceptance:**
  - Unit tests on the chunking and the retry (a fake client).
  - An IT loading the 10× tutorial copies (`docker/bench/scale_data.py`) with no rejection.
  - Characterization test of today's single-bulk behaviour first.
  - aws.md: bulk sizes per instance type.
  - KNOWN_ISSUES L5 closed (the lead edits the entry).
- **Brief:** "Implement F10a per WEEK_PLAN B4; the Kafka / Data Prepper ingest endpoint is NOT in scope."

**S1 `weekplan-s1-f36-3`.** F36.3 compatibility page (Sonnet).
- **Branch:** `docs/f36-3-compat-page`. **Estimate:** 1 u, $2.5.
- **Acceptance:**
  - `docs/cypher-compatibility.html` is generated from the yml and `results.json` by a script, with the overall
    percentage.
  - CI fails if a linked test disappears or the TCK pass count drops.
  - Linked from the site, PROJECT.md and the Cypher tutorials.

**S2 `weekplan-s2-f37-3`.** F37.3 ratchet (Sonnet).
- **Branch:** `ci/f37-3-ratchet`. **Estimate:** 1 u, $2.5.
- **Acceptance:** the baseline is raised at release; coverage per release in the dashboard trends and in the 0.15.0
  notes (if not yet cut, in the post-release PR).

**S7 `weekplan-s7-f37-6`.** F37.6 complexity-aware gates (Sonnet).
- **Branch:** `ci/f37-6-complexity`. **Estimate:** 2 u, $5.
- **Acceptance:** per ROADMAP F37.6 bullets 1–3 and 5, from JaCoCo's complexity counters; tests in
  `test_diff_coverage.py`.

### Lane C: Docs, service edges, release (Sonnet unless noted)

**C1 `weekplan-c1-f36-1`.** F36.1 inventory.
- **Branch:** `docs/f36-1-cypher-coverage`. **Estimate:** 2 u, $5.
- **Goal:** `docs/spec/cypher-coverage.yml`, one row per openCypher 9 clause, expression, operator, function and
  pattern form (the ROADMAP F36.1 list).
  - Fields: `id`, `feature`, `group`, `status` (`supported` / `partial` / `refused` / `wrong`), `evidence` (a test
    class, an e2e case id or a Q-number), `note`.
  - Seed it from the translator's visitors (Explore/haiku) and KNOWN_ISSUES Q1, Q5, Q15, Q34, Q35.
- **Acceptance:** a small check (`.github/scripts/cypher_coverage.py --check`, plus its unittest) verifies that
  every evidence link exists and runs in CI; the summary counts go in the PR body.

**C2 `weekplan-c2-f15`.** F15 metrics endpoint.
- **Branch:** `feat/f15-metrics`. **Estimate:** 1 u, $2.5.
- **Goal:** `GET /fuse/metrics` (Prometheus text, Micrometer) exposing:
  - query latency (a timer per language);
  - OpenSearch requests (a counter);
  - open cursors (a gauge);
  - the planner cache hit rate.
- **Acceptance:**
  - Unit tests per meter.
  - An IT scraping it after a query.
  - The Micrometer version pinned, with its license noted.
  - aws.md: scraping it (CloudWatch agent or AMP).
  - The F3 route files are not edited (see §2).

**C3 `weekplan-c3-f35-1`.** F35.1: save every query, its plan, and its cursors.
- **Branch:** `feat/f35-1-save-queries`. **Estimate:** 1 u, $2.5.
- **Goal:** per the F35 note, every query, its chosen plan and its cursor documents are saved in `fuse_system`, not
  only `_stored` queries.
- **Acceptance:**
  - An IT reads them back after the service restarts.
  - The e2e rows are unchanged.
  - The mapping is versioned.
  - aws.md (the new documents in `fuse_system`).

**C4 `weekplan-c4-f2-docs`.** F2 docs, tutorial and e2e.
- **Branch:** `docs/f2-paths`. **Estimate:** 2 u, $5. **Gate:** F2a merged (F2b part after F2b merges).
- **Acceptance:**
  - A Cypher paths page in `docs/tutorial/sample/dragons/`, patterned on `cypher-return.md`: forms, limits, errors,
    cost per hop.
  - Playground examples.
  - The F36 yml rows flipped.
  - Every documented query is in the e2e suite.
  - PROJECT.md limitations updated.

**C5 `weekplan-c5-f3-docs`.** F3 docs.
- **Branch:** `docs/f3-profile`. **Estimate:** 1 u, $2.5. **Gate:** F3 merged.
- **Acceptance:** a reference page with an example profile, the OpenAPI spec, a playground example, an e2e case, and a
  benchmark.md paragraph on using it.

**C6 `weekplan-c6-release`.** Release 0.15.0 and the post-release PR (steps in §5).
- **Branches:** `release-prep-0.15.0` (base `release/0.15.x`), then `post-release-0.15.0`.
- **Estimate:** 2 u, $5.
- **Brief:** "Do the 0.15.0 release prep and the post-release PR exactly as WEEK_PLAN §5. Pattern: PRs #271 and
  #272 (0.13.0) and #292, and docs/releases/v0.14.0.md."

**S5 `weekplan-s5-f35-4`.** F35.4.
- **Branch:** `docs/f35-4-no-sticky`. **Estimate:** 1 u, $2.5. **Gate:** S4 merged.
- **Acceptance:** the blueprint (`docs/deploy/aws/`) without sticky sessions, and the AWS guide.

**S6 ★ `weekplan-s6-f1a`.** F1a API authentication (Opus).
- **Branch:** `feat/f1a-api-auth`. **Estimate:** 3 u new, $24. **Gates:** the F1 note agreed; §4 AQ4.
- **Acceptance:**
  - Auth off by default, so 0.15 behaviour is unchanged.
  - Basic auth and API keys on every route except health.
  - 401 and 403 tests.
  - e2e with auth on.
  - aws.md and PROJECT.md updated.

**S8 ★ `weekplan-s8-f1b`.** F1b: SigV4 and basic auth to OpenSearch (Opus; uses the reserve).
- **Branch:** `feat/f1b-opensearch-auth`. **Estimate:** 2 u new, $16.
- **Acceptance:** config-selected; a unit test signs a request; an IT with basic auth against a secured node;
  aws.md.

## 4. Ask-first items: one AskUserQuestion at the start (4 questions)

- **AQ1. F2 paths (large, new territory, about $48 on Opus, range $35–80): which path semantics?**
  - **Recommended: Cypher's.** No relationship repeats within a path, and `*` needs an upper bound no higher than an
    engine max (default 6, configurable). Unbounded forms are refused.
  - A node visited set: no node repeats. Cheaper, but it differs from Cypher on cycles, so the TCK reports it as
    "wrong".
  - Cypher semantics, but only `shortestPath()` this week. Cheaper, about $30, but less of the 0.15 theme.
- **AQ2. F36.2 TCK (new territory): TCK scenarios build their graph with `CREATE`, which YANG-DB can't run (no write
  path). How do we measure?**
  - **Recommended: an adapter, about $24.5.** A test-only adapter turns each scenario's `CREATE` into a generated
    ontology plus bulk documents, then runs the read query, so we get real pass / refused / wrong numbers.
  - Translate only, about $10: it counts accepted against refused, with no "wrong" numbers.
  - Defer F36.2 to 0.16, so 0.15 ships with F36.1 only.
- **AQ3. Cheaper models: each saves 25% or more on its line. Pick any (multi-select).**
  - **Recommended:** the lead runs on Sonnet with this plan as its spec, and any judgement on code (reviews, code
    conflicts) goes to an Opus subagent. Saves about $15.
  - **Recommended:** F37.2 on Sonnet to the B2 spec, not Opus. Saves $6.
  - **Recommended:** F35.1 and F10a on Sonnet from the agreed F35 note and the B4 spec. Already planned; untick to
    put them on Opus (+$6).
- **AQ4. Scope calls this week (multi-select).**
  - **Recommended:** ship 0.15.0 without `shortestPath()` if F2b hasn't merged by Fri 12-11 12:00; it then comes in
    0.15.1.
  - **Recommended:** defer the AWS blueprint smoke test: it needs a real AWS domain on your account, at your cost.
  - **Recommended:** move R10 (`OR` branches in parallel) out of 0.16 to later: 7.5 measured a gain of at most about
    1% latency.
  - F1a API auth may start on Sun if you agree the F1 note on Sat. The F1 scheme is basic auth plus API keys; JWT
    comes later.

**Defaults, applied unless the user objects in the same reply:**
- three lanes at once (decided);
- F37.2 is a hard gate from the day it merges;
- the TCK feature files are vendored with their Apache 2.0 NOTICE;
- design notes are merged only as "agreed".

## 5. Merge and release protocol

**The lead never merges on its own.** It hands batches to the user. On the user's word "merge", it merges that
batch with `gh pr merge <n> --merge`, in the listed order. After each merge it rebases the next PR (§2 shared-file
rules) and waits for its CI.

| Batch | When | PRs, in merge order | Needs |
|---|---|---|---|
| 0 | D1 | this plan (`docs/week-plan`) | merge |
| 1 | D1 evening | B1 F37.1, A1 F2 note, A2 F3 note, C1 F36.1 | merge + "notes agreed" (or changes) |
| 2 | D3 | B2 F37.2, B3a TCK note, C2 F15 | merge + "agreed" |
| 3 | D4 | A3 F2a, B3b TCK runner, C3 F35.1, A5 F3 | merge |
| 4 | D5 | A4 F2b, C4 F2 docs, C5 F3 docs, S1 F36.3, B4 F10a | merge |
| 5 | D5–D6 | C6 release prep (to `release/0.15.x`) | merge, then "release" |
| 6 | D6 | post-release PR, A7 F1 note, A6 F35.2, S2, S3 | merge + "agreed" |
| 7 | D7 | S4, S5, S6, S7, (S8) | merge (may slip to next week) |

**CI watch:**
- The lead runs `gh pr checks <n> --watch --fail-fast` as a background command per PR, and is notified when it ends.
- **On a failure:** if `gh run view <id> --log-failed | tail -80` shows an infra cause (HTTP 429, "Could not transfer
  artifact", runner lost, GitHub 5xx), run `gh run rerun <id> --failed`, at most twice.
- **Otherwise,** a Haiku subagent summarises the failed log in 5 lines, and the lead forwards it to the owning agent
  with SendMessage, or to a fresh agent in the same branch.

**Release 0.15.0.**
- **Cut it this week when** all of these hold, by **Sat 12-12 18:00** (target Fri 12-11):
  - B1, B2, C1, B3b (or its §4 AQ2 fallback), A3 F2a and A5 F3 are merged;
  - A4 F2b is merged, or deferred under §4 AQ4;
  - `main` CI is green: Build & test, Docker e2e and the benchmark gate;
  - the user says "release".
- **Slip if** F2a isn't merged by Sat 18:00. Paths are the theme, so there is no 0.15.0 without them. Report it and
  carry the release to next week.

**Release steps:**
1. On the user's "release" word: the lead creates `release/0.15.x` from the `origin/main` merge sha and pushes it
   (`git push origin <sha>:refs/heads/release/0.15.x`; it isn't `main`).
2. C6 (Sonnet) works on a branch `release-prep-0.15.0` from `release/0.15.x`:
   - poms `0.15.0-SNAPSHOT` → `0.15.0`; `grep -r 0.15.0-SNAPSHOT --include=pom.xml` must be empty;
   - `docs/releases/v0.15.0.md`, patterned on v0.14.0.md: headline paths, profiling, the compatibility numbers,
     the coverage gate, upgrade notes, and the coverage figure;
   - `docs/releases.html` and `docs/timeline.html` entries;
   - a PR to `release/0.15.x` (CI runs on PRs to `release/**`).
3. On the user's "merge": a merge commit, then `gh workflow run ci.yml --ref release/0.15.x`. Watch it, and it must
   be green.
4. Then `gh release create v0.15.0 --target release/0.15.x --latest --title "0.15.0: Paths" --notes-file docs/releases/v0.15.0.md`.
5. The Release workflow attaches the distribution and publishes `ghcr.io/yang-db/yang.db:0.15.0` and `latest`.
   Watch it, then the lead runs the Docker e2e against the published image (`doc_queries.py --load --reset`).
6. C6 opens the post-release PR, `post-release-0.15.0` to `main`, patterned on #292:
   - poms `0.16.0-SNAPSHOT`;
   - the site, the compatibility page, PROJECT.md and the AWS guide point at 0.15.0;
   - the timeline shows it as latest;
   - ROADMAP gets "Release 0.15.0 ✅", and its row leaves the plan table;
   - an EFFICIENCY calibration row (`agent_cost.py --since 2026-12-04 --until <release day> --total`);
   - a fresh snapshot.

## 6. Cut list and stretch

**Cut, first to last** (when §1's checkpoint says the plan is over):
1. S8 F1b.
2. S7 F37.6.
3. S6 F1a (keep the A7 note).
4. S5 F35.4, then S4 F35.3.
5. S3 Q20.
6. S2 F37.3.
7. S1 F36.3.
8. A6 F35.2.
9. A7 F1 note.
10. B4 F10a.
11. C3 F35.1.
12. C2 F15.
13. F2b → 0.15.1 (§4 AQ4).
14. B3b → the translate-only fallback (saves about $12).

Never cut: F37.1, F37.2, F36.1, F2a, F3, the release.

**Stretch, in order of value per dollar** (pulled forward when under plan):

| # | Item | $ | Why it's worth it |
|---|---|---|---|
| 1 | S1 F36.3 page | 2.5 | publishes the 0.15 numbers |
| 2 | S2 F37.3 ratchet | 2.5 | locks coverage gains in |
| 3 | S3 Q20 | 4.5 | crash → error; next to F2's cycle code |
| 4 | S4 F35.3 | 13.5 | core of 0.16 restart safety |
| 5 | S5 F35.4 | 2.5 | completes F35 for the AWS blueprint |
| 6 | S6 F1a | 24 | the main 0.16 blocker for real deployments |
| 7 | S7 F37.6 | 5 | gate quality |
| 8 | S8 F1b | 16 | from the reserve only |

Not this week: R10 (§4 AQ4), the AWS smoke test (needs the user's domain), F10b (the ingest endpoint).

## 7. Risks and the daily report

| Risk | Sign | Response |
|---|---|---|
| F2 is new territory: overrun (range $35–80) | A3 is at 1.5× estimate | split, or move F2b to 0.15.1; use the reserve |
| TCK loading harder than the spike | B3a spike under 7/10 runnable | translate-only fallback |
| The F37.2 gate blocks F2a on old untested code | diff coverage < 80% from touched legacy lines | characterization tests (counted in A3); the user may waive once, logged in the PR |
| CI infra (Maven Central refusals, 429) | infra text in the failed log | rerun failed jobs at most twice (§5) |
| The user's review latency | a batch waits more than 12 h | agents continue on non-overlapping next tasks; never stack across lanes |
| Long sessions inflate cache reads | a day's $ above plan with few PRs | one task per session; the lead starts fresh daily |
| External drive `._*` and Docker conflicts | phantom git or Maven errors | COORDINATOR §9; the lead is the only Docker writer |
| Release workflow or image fails | red Release run | fix on `release/0.15.x` with a PR; re-tag only on the user's word |

**End-of-day report** (the lead sends it to the user, terse):
```
D<n> <date>  spent today $<x>, week $<y> / plan $<z> (<±%>)
Merged: <PRs>   Open, waiting for you: <PRs, batch n>   Blocked: <item: why>
Decisions needed: <none | list>
Tomorrow: A <task> | B <task> | C <task>   Cuts/pulls: <none | items>
```
