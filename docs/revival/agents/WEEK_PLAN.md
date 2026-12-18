# Week plan, 2026-12-07 to 2026-12-13: ship 0.15.0, start 0.16.0

The lead follows this file and dispatches from it. Decided by the user: **budget $300** API-equivalent (as
`agent_cost.py` reports it), **at most 3 agents at once**, scope **0.15.0** (F2.1 `shortestPath()`, F3, F36.1–F36.2
translate-only, F37.1–F37.2), then the first **0.16.0** items. The four ask-first questions are answered (§4,
Decisions 2026-12-07). Rules: [CLAUDE.md](https://github.com/YANG-DB/yang-db/blob/main/CLAUDE.md),
[EFFICIENCY.md](EFFICIENCY.md), [COORDINATOR.md](COORDINATOR.md), [ROADMAP](../ROADMAP.md).

**Start of the week (lead, in order):** 1. spawn the D1 tasks of §2; 2. report the D1 checkpoint (§1) in the
evening. The lead runs on Sonnet with this plan as its spec; code judgement (reviews, conflicts) goes to an Opus
subagent (task R).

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

**Shift away from Opus.** Last week was 91% Opus; this plan is **66% Opus, 33% Sonnet, 1% Haiku** (§4, AQ3).
- **28 units on Sonnet** (16 committed, 12 stretch): $70 instead of $126 on Opus, a **$56 saving**.
- **The lead on Sonnet:** $15 instead of $30, a **$15 saving**.
- **CI watched by background `gh pr checks --watch`, failed logs summarised by Haiku:** about $8 saved (no Opus polling).
- **Opus agents search through Explore on Haiku:** about $15 saved (an estimate, ~10% of Opus agent cost).
- **Total ≈ $94** saved against an all-Opus plan.
- **Cache reads (54%):** one task per session, and the lead starts a fresh session each morning.


## 1. Budget

**Totals:** committed $138 + stretch $117 = **$255 planned (85%)**; **reserve $45 (15%)** for CI reruns, review
fixes, a shortestPath() overrun and the release. The reserve is not spent on new scope. The money freed by the
smaller F2 (about $34) and the translate-only F36.2 (about $15) and the Sonnet lead ($15) went to stretch items by
value per dollar (§6).

| Id | Task | Lane | Units | Model | $ | Active h | Day |
|---|---|---|---|---|---|---|---|
| — | This plan + D1 morning (spent) | lead | — | Opus | 10 | — | D1 |
| A1 | F2.1 `shortestPath()` design note | A | 1 (new) | Opus | 6 | 0.4 | D1 |
| A2 | F3 design note | A | 1 | Opus | 4.5 | 0.3 | D1 |
| A3 | F2.1 `shortestPath()` | A | 2 (new) | Opus | 16 | 0.8 | D2–D3 |
| A5 | F3 `?profile=true` | A | 2 | Opus | 9 | 0.7 | D4 |
| A6 | F35.2 pages any task can read | A | 2 | Opus | 9 | 0.7 | D6 |
| A7 | F1 design note | A | 1 (new) | Opus | 8 | 0.4 | D6 |
| B1 | F37.1 test rule | B | 1 | Sonnet | 2.5 | 0.35 | D1 |
| B2 | F37.2 diff-coverage gate | B | 3 | Sonnet | 7.5 | 1.0 | D1–D2 |
| B3a | F36.2 translate-only design note + spike | B | 0.5 (new) | Opus | 4 | 0.25 | D2 |
| B3b | F36.2 translate-only TCK runner | B | 2 | Sonnet | 5 | 0.7 | D3 |
| B4 | F10a loads in chunks (L5) + 7.16 bulk-load profile | B | 3 | Sonnet | 7.5 | 1.0 | D5 |
| C1 | F36.1 Cypher coverage inventory | C | 2 | Sonnet | 5 | 0.7 | D1 |
| C2 | F15 metrics endpoint | C | 1 | Sonnet | 2.5 | 0.35 | D2 |
| C3 | F35.1 save queries, plans, cursors | C | 1 | Sonnet | 2.5 | 0.35 | D3 |
| C4 | F2.1 docs, tutorial, e2e | C | 1 | Sonnet | 2.5 | 0.35 | D4 |
| C5 | F3 docs, playground, e2e | C | 1 | Sonnet | 2.5 | 0.35 | D4 |
| C6 | Release 0.15.0 + post-release PR | C | 2 | Sonnet | 5 | 0.7 | D5–D6 |
| R | Unanchored Opus review of ★ PRs and code conflicts (A3, A5, A6, Q-fixes) | lead | — | Opus | 12 | — | D3–D6 |
| W | CI watch (background) + Haiku log summaries | lead | — | Haiku | 2 | — | daily |
| L | Lead: dispatch, merges on the user's word, rebases, reports | lead | — | Sonnet (AQ3) | 15 | ~0.5/day | daily |
| **Committed** | | | **26.5 u** | | **138** | **~9.3** | |
| S1 | F36.3 compatibility page | B | 1 | Sonnet | 2.5 | 0.35 | D4 |
| S15 | Q19 V1 `RelUntyped` with no `vTypes` keeps the relation | A | 1 | Opus | 4.5 | 0.35 | D3 |
| S13 | Q18 V1 `/validate` rewrites like `/run` | A | 1 | Opus | 4.5 | 0.35 | D4 |
| S14 | Q21 small queries 7–50 ms slower than on 0.10 | A | 3 | Opus | 13.5 | 1.0 | D5 |
| S12 | Q36 smaller result-shape bugs | A | 2 | Opus | 9 | 0.7 | D5 |
| S10 | F37.5 style guard (ratchet from `origin/main`) | B | 2 | Sonnet | 5 | 0.7 | D5 |
| S2 | F37.3 coverage ratchet | B | 1 | Sonnet | 2.5 | 0.35 | D6 |
| S7 | F37.6 complexity-aware gates | B | 2 | Sonnet | 5 | 0.7 | D6 |
| S3 | Q20 V1 cycle reported, not a crash | A | 1 | Opus | 4.5 | 0.35 | D6 |
| S9 | F36.4 backlog from the translation numbers | C | 2 | Sonnet | 5 | 0.7 | D6 |
| S4 | F35.3 cursor continues after a restart | A | 3 | Opus | 13.5 | 1.0 | D7 |
| S16 | 7.15 ZSTD codec + 7.20 shards and replicas from config (OpenSearch review, PR #298) | B | 2 | Sonnet | 5 | 0.7 | D6–D7 |
| S5 | F35.4 AWS blueprint without sticky sessions | C | 1 | Sonnet | 2.5 | 0.35 | D7 |
| S6 | F1a API auth: basic + API keys (needs A7 agreed) | C | 3 (new) | Opus | 24 | 1.0 | D7 |
| S8 | F1b SigV4 / basic auth to OpenSearch (after S6) | C | 2 (new) | Opus | 16 | 0.7 | D7 |
| **Stretch** | | | **27 u** | | **117** | | |

| Lane | Committed | Stretch | Model mix |
|---|---|---|---|
| A Engine | $52.5 | $49.5 | Opus |
| B Gates, CI, TCK | $26.5 | $20 | Sonnet + Opus (B3a) |
| C Docs, service edges, release | $20 | $47.5 | Sonnet + Opus (S6, S8) |
| Lead, reviews, CI, planning | $39 | — | Sonnet lead, Opus reviews, Haiku |
| **All** | **$138** | **$117** | **Opus $168 (66%), Sonnet $85 (33%), Haiku $2 (1%)** |

**Daily burn and checkpoint.** Cumulative plan, from `agent_cost.py --since 2026-12-07 --total`:

| Day | D1 Mon 7 | D2 Tue 8 | D3 Wed 9 | D4 Thu 10 | D5 Fri 11 | D6 Sat 12 | D7 Sun 13 |
|---|---|---|---|---|---|---|---|
| Day $ | 34 | 21 | 27 | 28 | 42.5 | 44 | 58.5 |
| Cumulative $ | 34 | 55 | 82 | 110 | 152.5 | 196.5 | 255 |

- The lead runs `python3 .github/scripts/agent_cost.py --since 2026-12-07 --total` every morning and after each merge
  batch.
- **Over by more than 20%** (actual above 1.2× cumulative): cut the next items on the cut list (§6) until the
  remaining plan fits, and tell the user in that day's report.
- **Under by more than 20% on D4:** pull the D6–D7 items forward, in §6 order.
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
B2 F37.2 gate ──merge before──▶ A3 shortestPath, A5 F3 merge (they rebase and must pass it)
A1 F2.1 note ─agreed─▶ A3 F2.1 ─▶ C4 F2.1 docs/e2e ─▶ (0.17: S3 IMDb degrees of separation; F2.2 variable-length)
A2 F3 note ─agreed─▶ A5 F3 ─▶ C5 F3 docs
C1 F36.1 ─▶ B3a TCK note ─agreed─▶ B3b translate-only runner ─▶ S1 F36.3 page ─▶ S9 F36.4
{B1,B2,C1,B3b,A5} merged + (A3 by Fri 12:00) + CI/e2e green ─▶ C6 release 0.15.0 ─▶ post-release PR
F35 note (agreed 12-02) ─▶ C3 F35.1 ─▶ A6 F35.2 ─▶ S4 F35.3 ─▶ S5 F35.4
A7 F1 note ─agreed Sat─▶ S6 F1a (Sun) ─▶ S8 F1b
C2 F15, B4 F10a + 7.16, S10, S12–S16: independent
```
- **Gate before the feature PRs (decided):** F37.2 merges in batch 2, before shortestPath and F3. They are the
  largest answer-changing changes of the release, and a gate that lands after them would miss exactly the code it
  exists for. The gate is cheap, lands on D2–D3, and its threshold is tuned on the last 5 merged PRs before it goes
  live.
- **Design notes:** each feature gets its note first (ROADMAP release plan). It is merged as "Design (agreed)" only on
  the user's word, as #281 was. F35 already has its note.

**Day by day** (each line: lane A | lane B | lane C; lead items after the bar):

| Day | A Engine | B Gates / TCK | C Docs / service / release | Lead |
|---|---|---|---|---|
| D1 Mon 7 | A1 F2.1 note, then A2 F3 note | B1 F37.1, then B2 F37.2 | C1 F36.1 inventory | batch 1 to the user in the evening |
| D2 Tue 8 | A3 F2.1 (after the note is agreed) | B2 done; B3a TCK note + spike | C2 F15 | merge batch 1 on the user's word |
| D3 Wed 9 | A3 → PR; S15 Q19; review R | B3b TCK runner → PR | C3 F35.1 | batch 2 (F37.2 first) |
| D4 Thu 10 | A5 F3 → PR; S13 Q18 | S1 F36.3 page | C5 F3 docs; C4 F2.1 docs (after A3 merges) | batch 3; check the shortestPath gate |
| D5 Fri 11 | S14 Q21, S12 Q36 | B4 F10a, S10 F37.5 | C6 release prep | batch 4; **shortestPath gate Fri 12:00**; **target: cut 0.15.0** |
| D6 Sat 12 | A7 F1 note, A6 F35.2, S3 Q20 | S2 F37.3, S7 F37.6, S16 7.15 + 7.20 | C6 post-release PR, S9 F36.4 | last day to cut 0.15.0; ask the user to agree the F1 note |
| D7 Sun 13 | S4 F35.3 | S16 (rest) | S5 F35.4; S6 F1a (if A7 agreed Sat); S8 F1b (if S6 is on plan) | week report; EFFICIENCY calibration row; next week's draft |

- **Within lane A:** the next task starts from `origin/main` when its files don't overlap the open PR. Otherwise it
  starts from that PR's branch and rebases after the merge.
  - F3 starts from `main`.
- **B4 (7.16) and S16 (7.15 + 7.20)** edit code lane A owns (`DefaultGraphInitiator`, `ElasticIndexProviderMappingFactory`,
  both in `fuse-dv-core`). Lane B reports it to the lead, who sequences them after A3 and A5 have merged, and the
  edits stay inside the loader and the index-settings method. Both PRs update their own section of `docs/deploy/aws.md`.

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

**A1 `weekplan-a1-f2-note`.** F2.1 `shortestPath()` design note.
- **Branch:** `docs/f2-design`. **Estimate:** 1 u new, Opus, $6, 0.4 h. **Gate:** the user agrees.
- **Goal:** `docs/revival/F2_PATHS.md`, scoped to `shortestPath()`, with a short "F2.2 later" list of what is left
  (general `*a..b`, mid-chain variable length, all-paths semantics, unbounded forms). It decides:
  - Forms: `shortestPath((a)-[:T*..n]-(b))` with and without `p =`; `allShortestPaths` refused; `*` anywhere else
    refused with an explicit message. Today `StepPatternCypherTranslatorStrategy` never reads a relationship's
    length: the note confirms what `[*1..3]` does now (if it is silently one hop, it is a Q34-class bug, and A3 turns
    it into a refusal).
  - The approach, after a spike on Dragons: the ladder or the BFS executor of §4 "shortestPath() feasibility".
  - The engine max hop count and its config key; the endpoint rule (each end has a label and at least one filter);
    direction and relationship-type rules; the cost per length.
  - Output: one path per row on the paths cursor, CSV, count 1 or 0; `RETURN p` / `length(p)` refused (Q34-style) unless
    the note allows them.
  - Errors, interaction with Q6/Q20, and the e2e oracle.
- **Acceptance:**
  - A "decisions for the user" list of at most 4 items.
  - A confirmed cost for A3 (escalate if more than 30% over plan).
  - ROADMAP F2.1 links the note.
- **Brief:** "Write the F2.1 design note per WEEK_PLAN A1 and §4 'shortestPath() feasibility'. Read ROADMAP F2, Q6, Q20,
  the Q15 note (docs/revival/Q15_RETURN_PROJECTION.md) as the pattern for a design note, and the Cypher translator
  (fuse-asg/.../translator/cypher, Explore/haiku to find the relationship-pattern code). No code changes."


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

**A3 ★ `weekplan-a3-f2`.** F2.1 `shortestPath()`.
- **Branch:** `feat/f2-shortest-path`. **Estimate:** 2 u new, Opus, $16 ($12–24; $24–36 if the note picks the BFS
  executor), 0.8 h. **Gates:** the F2.1 note agreed; F37.2. **Merge by Fri 12-11 12:00** to make 0.15.0 (§5).
- **Goal:** `shortestPath((a)-[:T*..n]-(b))` returns one shortest path, as the note says; every other `*` form is
  refused with an explicit error.
- **Acceptance:**
  - Unit tests on the translator (ASG) and the planner or driver.
  - An executor IT on the Dragons fixtures, with an oracle: the length is the smallest k for which the fixed-length
    pattern of k hops (today's translator) returns a row; unreachable gives 0 rows.
  - Refusal tests: `*` outside `shortestPath`, `allShortestPaths`, unbounded, over the max, endpoint rule.
  - Characterization tests for the existing translator code it changes.
  - e2e cases in `docker/e2e/doc_queries.py` checked against the oracle.
  - Benchmark: existing queries keep their OpenSearch ops.
  - Diff coverage ≥ 80%.
- **Brief:** "Implement F2.1 per docs/revival/F2_PATHS.md (agreed). Lane A modules only. Build the oracle check first
  and make it fail, then implement. General variable-length paths are F2.2 and out of scope."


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
- **Brief:** "Fix KNOWN_ISSUES Q20: detect `next` cycles in the V1 ASG builder before recursion. Reuse a
  visited-set helper if F2.1 adds one."

**S4 ★ `weekplan-s4-f35-3`.** F35.3: a cursor continues after a restart.
- **Branch:** `feat/f35-3-restart-cursor`. **Estimate:** 3 u, Opus, $13.5.
- **Acceptance:**
  - An IT that kills and restarts the engine mid-cursor: the next page continues with no duplicates and no gaps on
    the same Point in Time.
  - A lease test: a second task takes the cursor over after the heartbeat expires.
  - aws.md updated.
- **Brief:** "Implement F35.3 per the F35 note, on F35.1 and F35.2."

**S12 ★ `weekplan-s12-q36`.** Q36: smaller result-shape bugs.
- **Branch:** `fix/q36-result-shape`. **Estimate:** 2 u, Opus, $9.
- **Acceptance:** each sub-bug listed in KNOWN_ISSUES Q36 has a test that fails first, then passes; the e2e rows
  that change are listed in the PR body.

**S13 ★ `weekplan-s13-q18`.** Q18: V1 `/validate` rewrites before validating, like `/run`.
- **Branch:** `fix/q18-v1-validate`. **Estimate:** 1 u, Opus, $4.5.
- **Acceptance:** a test that fails first (a query valid only after rewriting), then `/validate` and `/run` agree.

**S14 ★ `weekplan-s14-q21`.** Q21: queries that return few rows are 7–50 ms slower than on 0.10.
- **Branch:** `perf/q21-small-query-latency`. **Estimate:** 3 u, Opus, $13.5.
- **Acceptance:** the cause found with the benchmark harness (bisect 0.10 → 0.11) and written in KNOWN_ISSUES; fixed
  if the fix is local, otherwise a Q-number with the plan; benchmark ops unchanged.

**S15 ★ `weekplan-s15-q19`.** Q19: V1 `RelUntyped` with no `vTypes` drops the relation.
- **Branch:** `fix/q19-reluntyped`. **Estimate:** 1 u, Opus, $4.5.
- **Acceptance:** a test that fails first, then the relation is kept; docs/spec/v1 updated if the rule text changes.


### Lane B: Gates, CI, TCK

**B1 `weekplan-b1-f37-1`.** F37.1 test rule (Sonnet).
- **Branch:** `docs/f37-1-test-rule`. **Estimate:** 1 u, $2.5.
- **Goal:** the ROADMAP F37.1 text goes into CLAUDE.md "Rules", `agents/README.md` (rules) and EFFICIENCY §1 (the
  estimate card gets a `Tests:` line: the use cases touched and the tests that cover them, counted in the size).
  The COORDINATOR brief template gets "report the coverage delta".
- **Acceptance:** `doc_links.py` passes; the wording matches neighbours (short bullets).
- **Brief:** "Do F37.1 exactly as ROADMAP F37.1 says; docs only."

**B2 `weekplan-b2-f37-2`.** F37.2 diff-coverage gate (Sonnet, AQ3).
- **Branch:** `ci/f37-2-diff-coverage`. **Estimate:** 3 u, Sonnet, $7.5.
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

**B3a `weekplan-b3a-tck-note`.** F36.2 translate-only design note and spike (Opus).
- **Branch:** `docs/f36-2-tck-design`. **Estimate:** 0.5 u new, $4. **Gates:** C1 merged; the user agrees.
- **Goal:** `docs/revival/F36_TCK.md`:
  - Which openCypher TCK release, and the license (Apache 2.0: vendor the read-only `.feature` files under
    `docker/tck/features/` with NOTICE, or fetch them in CI).
  - Count the read-only scenarios per feature group (a Haiku subagent does the counting).
  - **Translate-only (AQ2):** no `CREATE` adapter and no data is loaded. The runner sends each scenario's query to
    the existing translation / validate route (the note names it) and records `accepted`, `refused` (an explicit
    "unsupported" message) or `error` (a crash or an unexpected message). There is no `wrong` from the TCK.
  - The output JSON consumed by C1's yml and S1, and the exact claim of the published numbers (see ROADMAP F36.2).
  - A spike: 10 scenarios run by hand, with their classification.
- **Brief:** "Write the F36.2 translate-only note and spike per WEEK_PLAN B3a; read ROADMAP F36 and
  docs/spec/cypher-coverage.yml."

**B3b `weekplan-b3b-tck`.** F36.2 translate-only TCK runner (Sonnet).
- **Branch:** `test/f36-2-tck-runner`. **Estimate:** 2 u, $5, 0.7 h. **Gate:** the note agreed.
- **Goal:** `docker/tck/run_tck.py` runs the subset against the e2e stack's translation route and writes
  `docker/tck/results.json` (per scenario and per group: accepted, refused, error).
  - A CI job step in the Docker e2e job, report-only.
  - The first numbers go into ROADMAP F36 and the yml, worded as in ROADMAP F36.2.
- **Acceptance:**
  - Runner unit tests (Gherkin parsing, classification of accepted / refused / error from sample responses).
  - A crash is "error", never "refused".
  - The run takes < 3 min in CI.
- **Brief:** "Implement the translate-only TCK runner per docs/revival/F36_TCK.md (agreed). Never claim result
  correctness."


**B4 `weekplan-b4-f10a`.** F10a: loads in chunks with backpressure; fixes L5 (Sonnet).
- **Branch:** `feat/f10a-chunked-loads`. **Estimate:** 3 u, $7.5 (2 u F10a + 1 u for the 7.16 load profile).
- **Goal:** `LoadUtils.load` sends bulks of at most N rows / M MB (config keys, defaults from the 7.4 growing-bulk
  numbers), retries 429 / `rejected_execution_exception` with backoff, and reports per-chunk failures without
  failing the rows already loaded. Also **7.16** (OpenSearch review, PR #298): around a graph load set
  `index.refresh_interval: -1` (and replicas 0 when the configured count is above 0), restore both in a `finally`
  and at service start, then refresh only the loaded indices instead of `_all`. The force merge stays optional
  and off by default.
- **Acceptance:**
  - Unit tests on the chunking and the retry (a fake client).
  - An IT loading the 10× tutorial copies (`benchmarks/engine/scale_data.py`) with no rejection.
  - Characterization test of today's single-bulk behaviour first.
  - aws.md: bulk sizes per instance type.
  - KNOWN_ISSUES L5 closed (the lead edits the entry).
  - 7.16: a failed load leaves the settings restored (test); the scale-10 IT records load time, segment count
    (`_cat/segments`) and heap with and without the profile, and the PR body gives the numbers.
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

**S10 `weekplan-s10-f37-5`.** F37.5 style guard (Sonnet).
- **Branch:** `ci/f37-5-style-guard`. **Estimate:** 2 u, $5.
- **Acceptance:** Spotless (or similar) with `ratchetFrom origin/main` in CI, so only changed lines are checked; no
  mass reformat; a dry run on the last 5 merged PRs in the PR body; documented in CLAUDE.md and `how-we-build.html`.

**S16 `weekplan-s16-index-settings`.** 7.15 ZSTD codec + 7.20 shards and replicas from config (Sonnet).
- **Branch:** `feat/index-settings-zstd`. **Estimate:** 2 u, $5. Source: the
  [OpenSearch 3.9 / Lucene 10.5 review](../OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md) (PR #298, which merges first).
- **Goal:** one change to the index-settings method in `ElasticIndexProviderMappingFactory` (`getSettings()`):
  `index.codec` from config (default `zstd_no_dict` on entity and relation indices, `zstd` on saved-results indices,
  k-NN indices opt out), and shard and replica counts from config (quickstart: 1 shard, 0 replicas). New indices only.
- **Acceptance:**
  - Unit tests on the settings JSON for each index kind; a docker e2e case creates the indices on the pinned
    OpenSearch image and loads the tutorial data (this also proves the codec is available in the image).
  - `bench.py` reports store size per index; the PR body gives the size with the default and with `default` codec.
  - `docs/deploy/aws.md` says what is known about the codec on Amazon OpenSearch Service (unchecked in the review:
    say so if it is still unchecked) and the shard and replica defaults by size.
  - The single-node quickstart cluster is green, not yellow.
- **Cross-lane:** the file is lane A's; see the shared-file rules.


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

**C4 `weekplan-c4-f2-docs`.** F2.1 `shortestPath()` docs, tutorial and e2e.
- **Branch:** `docs/f2-shortest-path`. **Estimate:** 1 u, $2.5. **Gate:** A3 merged.
- **Acceptance:**
  - A `shortestPath()` section in `docs/tutorial/sample/dragons/`, patterned on `cypher-return.md`: the form, limits,
    errors, cost per length.
  - A playground example.
  - The F36 yml rows flipped (`shortestPath` supported; general variable length stays `refused`, F2.2).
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

**S9 `weekplan-s9-f36-4`.** F36.4 backlog from the translation numbers (Sonnet).
- **Branch:** `docs/f36-4-backlog`. **Estimate:** 2 u, $5. **Gate:** S1 merged.
- **Acceptance:** every `refused` row users are likely to hit becomes a Q-number (Q46–Q49) or an F-item, ordered by
  refused TCK scenarios per group; ROADMAP F36.4 updated.


## 4. Decisions (2026-12-07)

The user answered the four ask-first questions. They are decided; nothing is open.

- **AQ1. F2 scope: only `shortestPath()` this week** (the third option). F2 splits into **F2.1 `shortestPath()`**
  (0.15.0, lane A: A1, A3, C4) and **F2.2 variable-length paths** (`-[*a..b]->`, typed and undirected variants,
  mid-chain, all paths; **0.17.0**, ahead of S4 LDBC and S5 fraud chains that need it; no design note this week).
  Semantics for what F2.1 returns are Cypher's: one shortest path, no relationship repeats; `allShortestPaths` is
  refused. Saved: about $34 (the old F2 notes and implementation cost $56, F2.1 costs $22).
- **AQ2. F36.2: translate-only.** `CREATE` is out of scope because OpenSearch ingests data elsewhere, so there is no
  `CREATE` adapter and no result-correctness numbers this week. Cost: $9 (B3a + B3b) instead of $24.5, a $15.5 saving.
  The first published numbers claim only **accepted by translation / refused with an explicit message / unexpected
  error**, per feature group, for the read-only TCK scenarios; they do **not** claim that an accepted query returns
  the right rows. Correctness stays covered by the rows' linked tests (the yml evidence) and the e2e oracles.
- **AQ3. Models** (CLAUDE.md, by cost): the lead runs on Sonnet ($15 instead of $30); F37.2 (B2), F35.1 (C3) and F10a
  (B4) on Sonnet; so do the translate-only runner (B3b), F37.3–F37.6, F36.3–F36.4 and the docs. Opus stays on design
  notes (A1, A2, A7, B3a), the translator, planner and executor work (A3, A5, A6, S4), answer-changing fixes
  (S3, S12–S15), F1a/F1b and the unanchored reviews (R). Split: **Opus $168 (66%), Sonnet $85 (33%), Haiku $2 (1%)**;
  against an all-Opus plan it saves about $71 (§0).
- **AQ4. Scope calls (all four accepted):**
  - 0.15.0 ships without `shortestPath()` if A3 isn't merged by **Fri 12-11 12:00**; it then comes in 0.15.1.
  - The AWS blueprint smoke test is deferred (it needs a real AWS domain at the user's cost); it stays in 0.16.0.
  - R10 (`OR` branches in parallel) moves out of 0.16.0 to later: 7.5 measured a gain of at most about 1% latency.
  - F1a API auth (basic auth plus API keys; JWT later) may start on **Sun** if the user agrees the F1 note on **Sat**.

**shortestPath() feasibility (A1 confirms with a spike; for the lead and the user).**
- **Is it possible without general variable-length support? Not with nothing, but it needs far less.** The translator
  builds a tree of fixed elements, one `Rel` per relationship pattern, and `StepPatternCypherTranslatorStrategy` does
  not read a pattern's `*` range at all; the planner has no repeat. A shortest path has an unknown number of hops, so
  something must iterate over the length. It does **not** need: `*a..b` enumeration of all paths, uniqueness rules over
  all paths, ranges, unbounded forms, variable length in the middle of a chain, or a repeat quantifier in the ASG.
- **Approach 1 (the ladder, planned): $16 ($12–24).** The translator expands `shortestPath((a)-[:T*..n]-(b))` into
  n ordinary fixed-length queries of 1..n hops (anonymous intermediate nodes) and a small driver in the run path runs
  them in order and stops at the first that returns a row. It reuses the planner, executors and cursors unchanged.
  Limits: the intermediate nodes need a type, so it works when the relationship joins a type to itself
  (`Person-Know->Person`) or the pattern's ends have the same type; otherwise refused. Cost grows as n(n+1)/2
  searches, so the default max is 4 hops (config key set in A1). The risk is the driver: whether the run path can host
  "try each length" is what the spike checks first.
- **Approach 2 (a BFS executor): $24–36.** A dedicated ASG element, a plan step and a bounded BFS executor, one
  search per frontier batch (n searches, a visited set). Used only if the spike shows approach 1 can't be hosted or
  costs more than 10% extra OpenSearch operations on the benchmark. This is the "general variable-length machinery"
  minimum, and it is also the first piece of F2.2.
- **Risk, stated plainly:** if neither fits $24 by Fri 12:00, `shortestPath()` goes to 0.15.1 (AQ4) and 0.15.0 ships
  with F3, the compatibility numbers and the gates. The release does not wait for it.

- **AQ5. OpenSearch review picks (2026-12-07, user: "add them").** From the
  [3.9 / Lucene 10.5 review](../OPENSEARCH_39_LUCENE_105_FEATURE_REVIEW.md) (PR #298): **7.16** bulk-load profile joins
  **B4** (+1 u, +$2.5), and **7.15 ZSTD + 7.20 shards/replicas from config** become stretch **S16** ($5). The $7.5 comes
  from **S11 F37.4 backfill**, which leaves this week (the plan total stays $255; the reserve is untouched). The review
  mostly saves disk, load time and heap, so none of it blocks 0.15.0. PR #298 merges early (batch 1 or 2) so the
  other PRs rebase over its ROADMAP and site lines. Check in S14 (Q21) whether the planner's count queries hit the
  request cache (`_nodes/stats/indices/request_cache`): the review's open question 1.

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
| 1 | D1 evening | B1 F37.1, A1 F2.1 note, A2 F3 note, C1 F36.1 | merge + "notes agreed" (or changes) |
| 2 | D3 | B2 F37.2, B3a TCK note, C2 F15 | merge + "agreed" |
| 3 | D3–D4 | A3 F2.1 shortestPath, B3b TCK runner, C3 F35.1, A5 F3, S15 Q19 | merge |
| 4 | D4–D5 | C4 F2.1 docs, C5 F3 docs, S1 F36.3, S13 Q18, B4 F10a, S10, S12 Q36, S14 Q21 | merge |
| 5 | D5–D6 | C6 release prep (to `release/0.15.x`) | merge, then "release" |
| 6 | D6 | post-release PR, A7 F1 note, A6 F35.2, S2, S3, S7, S9 | merge + "agreed" |
| 7 | D7 | S4, S5, S6, S8, S16 | merge (may slip to next week) |


**CI watch:**
- The lead runs `gh pr checks <n> --watch --fail-fast` as a background command per PR, and is notified when it ends.
- **On a failure:** if `gh run view <id> --log-failed | tail -80` shows an infra cause (HTTP 429, "Could not transfer
  artifact", runner lost, GitHub 5xx), run `gh run rerun <id> --failed`, at most twice.
- **Otherwise,** a Haiku subagent summarises the failed log in 5 lines, and the lead forwards it to the owning agent
  with SendMessage, or to a fresh agent in the same branch.

**Release 0.15.0.**
- **Cut it this week when** all of these hold, by **Sat 12-12 18:00** (target Fri 12-11):
  - B1, B2, C1, B3b, A5 F3 are merged;
  - A3 `shortestPath()` is merged by **Fri 12-11 12:00**, or deferred to 0.15.1 under §4 AQ4 (then C6 moves F2.1 to
    0.15.1 in the notes, ROADMAP, site and timeline, and the release is titled for what it holds);
  - `main` CI is green: Build & test, Docker e2e and the benchmark gate;
  - the user says "release".
- **Slip if** F3 isn't merged by Sat 18:00: it is the headline once shortestPath() is deferred. Report it and carry
  the release to next week.


**Release steps:**
1. On the user's "release" word: the lead creates `release/0.15.x` from the `origin/main` merge sha and pushes it
   (`git push origin <sha>:refs/heads/release/0.15.x`; it isn't `main`).
2. C6 (Sonnet) works on a branch `release-prep-0.15.0` from `release/0.15.x`:
   - poms `0.15.0-SNAPSHOT` → `0.15.0`; `grep -r 0.15.0-SNAPSHOT --include=pom.xml` must be empty;
   - `docs/releases/v0.15.0.md`, patterned on v0.14.0.md: headline `shortestPath()` (if merged), profiling, the translation numbers (what they claim, §4 AQ2),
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
2. S16 (7.15 + 7.20), then S7 F37.6.
3. S6 F1a (keep the A7 note).
4. S14 Q21, then S12 Q36.
5. S10 F37.5, then S9 F36.4.
6. S5 F35.4, then S4 F35.3.
7. S13 Q18, S15 Q19, S3 Q20.
8. S2 F37.3.
9. S1 F36.3.
10. A6 F35.2.
11. A7 F1 note.
12. B4 F10a.
13. C3 F35.1.
14. C2 F15.
15. `shortestPath()` → 0.15.1 (§4 AQ4).

Never cut: F37.1, F37.2, F36.1, F36.2 (translate-only), F3, the release.

**Stretch, in order of value per dollar** (the freed money went here; items run in the §2 day order):

| # | Item | $ | Why it's worth it |
|---|---|---|---|
| 1 | S1 F36.3 page | 2.5 | publishes the 0.15 translation numbers |
| 2 | S2 F37.3 ratchet | 2.5 | locks coverage gains in |
| 3 | S15 Q19, S13 Q18, S3 Q20 | 4.5 each | wrong or crashing answers become right or explicit errors |
| 4 | S5 F35.4 | 2.5 | completes F35 for the AWS blueprint |
| 5 | S9 F36.4 | 5 | turns the numbers into a backlog |
| 6 | S10 F37.5 style guard | 5 | gate quality, no mass reformat |
| 7 | S7 F37.6 | 5 | gate quality |
| 8 | S16 7.15 ZSTD + 7.20 shards/replicas | 5 | about 30% less disk upstream; a green single-node quickstart |
| 9 | S12 Q36 | 9 | result-shape bugs |
| 10 | S4 F35.3 | 13.5 | core of 0.16 restart safety |
| 11 | S14 Q21 | 13.5 | latency regression since 0.10 |
| 12 | S6 F1a | 24 | the main 0.16 blocker for real deployments |
| 13 | S8 F1b | 16 | after S6 |

Not this week: R10 (§4 AQ4, now "later"), the AWS smoke test (needs the user's domain), F10b (the ingest endpoint),
F2.2 variable-length paths (0.17.0), S11 F37.4 backfill (moved out by AQ5), and the review's 7.17 `_id` bloom filter, 7.10 concurrent search (measure both after 7.16), 7.18 derived source and 7.19 relation sort (they change response bytes or need the 7.9 reindex).


## 7. Risks and the daily report

| Risk | Sign | Response |
|---|---|---|
| F2.1 needs more than the ladder (the driver can't host it) | A1 spike fails; A3 at 1.5× estimate | approach 2 ($24–36) if it fits by Fri 12:00; else 0.15.1 |
| TCK runner can't classify refused vs error reliably | B3a spike under 7/10 scenarios classified | the note narrows the subset; numbers are published with the subset stated |
| The F37.2 gate blocks shortestPath on old untested code | diff coverage < 80% from touched legacy lines | characterization tests (counted in A3); the user may waive once, logged in the PR |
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
