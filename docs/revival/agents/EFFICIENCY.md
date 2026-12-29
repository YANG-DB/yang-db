# Agent efficiency playbook: read this before any task

Every agent and every new task on YANG-DB starts here: the coordinator, stream agents, subagents and one-off
sessions. It says what work costs on this project, which model does which kind of work, how to keep a session
cheap, and the **estimate step that comes before any work**.

The numbers come from the project's own Claude Code transcripts, measured with
[`agent_cost.py`](https://github.com/YANG-DB/yang-db/blob/main/.github/scripts/agent_cost.py). They are
API-equivalent list prices: on a subscription the bill differs, so read them as relative effort. Recalibrate after
each release (see the last section).

## 1. First step of every task: the estimate card

Before reading code or writing anything, post a short estimate card to the user (or, for a subagent, to the
coordinator):

```
Task:         <one line>
Size:         <S | S–M | M | M–L | L>  = <units>   (scale in section 2)
Plan:         <steps, and which model runs each one (section 3)>
Complexity:   <methods to touch above cyclomatic 15, from `python3 .github/scripts/complexity.py touched <files> --xml <coverage.xml>`;
               each raises the units and moves the task to Opus; the xml is the `coverage` artifact of the latest CI run on main>
Tests:        <use cases touched (incl. existing code changed) and the tests covering them; counted in the size>
Estimate:     ~$<cost>, ~<active hours>; range <low>–<high>
Cheaper/faster: <the alternatives you see, with their saving, or "none">
Questions:    <only those whose answer changes the plan>
```

**Ask before starting** (one question round, options with your recommendation first) when any of these holds:
- a cheaper model, a smaller scope, or reusing existing code would save about **25% or more**;
- two or more independent parts could run in parallel and finish sooner;
- the task is **L** or new territory for the codebase (it will cost like the first revival week: section 2);
- the request is ambiguous enough that a wrong guess means redoing work.

Otherwise state the estimate and start. Don't ask about things the code, the roadmap or a sensible default answers.

At the end, report the actual cost next to the estimate (in the PR description and your handoff file):
`python3 .github/scripts/agent_cost.py --since <start day> --total`.

## 2. What work costs here (calibration, 2026-12-02)

Work is measured in **units**, from the roadmap's size tags: small = 1, small–medium = 2, medium = 3,
medium–large = 5, large = 8, and **+2 for each release** (prep branch, notes, site, post-release PR).

| Window | Delivered | Cost | Active hours | Units | $ / unit | Hours / unit |
|---|---|---|---|---|---|---|
| Nov 18–22 → 0.8.0 | unbuildable code made green, phases 0–4, e2e suite | $331 | 11.8 | 33 | **$10.0** | 0.36 |
| Nov 23–25 → 0.9.x | OpenSearch 2.19 over REST, bug round 2 | $134 | 6.7 | 18 | $7.4 | 0.37 |
| Nov 26–28 → 0.10 / 0.11 | speed work, V1 spec, OpenSearch 3.x, site | $137 | 10.5 | 25 | $5.5 | 0.42 |
| Nov 29–Dec 1 → 0.10.1 / 0.12 / 0.13 | F21, F32, F22, F34.1/.2, Q25, Q33, example pages | $275 | 12.9 | 55 | **$5.0** | 0.23 |
| Dec 4–8 → 0.14.0 close-out and 0.15.0 | F2.1, F3, F35.1, F10a, F15, F36, F37, Q18, Q19 and the 0.15.0 release | $119.03 (Opus $68.34, Sonnet $50.57, Haiku $0.12; subagents $90.58) | not measured | not counted | not computed | not measured |
| **All** (15 days, 118 PRs) | | **$913** | **45** | 131 | **$6.7** | 0.32 |

- **Use $5–6 per unit** for work on code the project already knows, and **$10 per unit** for new subsystems
  (a new planner feature, a protocol gateway, a write path, a Dashboards plugin).
- **Per unit, on average:** about 19M cache-read tokens, 0.32M cache-write tokens and 50k output tokens.
- **Where the money goes:** cache reads 55%, cache writes 31%, output 14%. Long sessions re-reading their own
  history are the largest cost: section 4 is mostly about that.

### The planned releases, priced

| Release | Items | Units | Cost: base (range) | Active hours |
|---|---|---|---|---|
| 0.14 Search everywhere | F34.3, F34.4 + F17, 7.11/Q15, F22.3 progress | 14 | $94 ($70–140) | ~4.5 |
| 0.15 Paths | F2 (new territory), F3 | 12 | $80 ($60–120) | ~4 |
| 0.16 Production readiness | F1, AWS smoke test, F15, F10, R10, F35.1–.4 | 21 | $141 ($105–210) | ~7 |
| 0.17 GraphRAG (reordered 2026-12-10) | F16, F26, F27, F28, F46, S7 (+ F25, F29 if they fit: 21 units, ~$131) | 15 | $96 ($75–140) | ~5 |
| 0.18 Showcase datasets | F2.2 (new territory), S3, S4, S5, S6, F35.3b/.4b | 30 | $210 ($160–300) | ~9.5 |
| 0.19 Business entities and semantic layer | F51.1, F51.3 (new territory), F49 (new territory), F45, F47, F48 | 23 | $180 ($135–270) | ~7.5 |
| Later | F4 (F4.1–.9), F22.4, F13, F12, F6–F9 | 60 | $402 ($300–600) | ~19 |
| **All planned** | | **175** | **≈ $1,203 ($905–1,780)** | **≈ 56** |

Not in these numbers: the user's review time, a real AWS domain for the 0.16 smoke test, cluster time to load LDBC
at scale (S4), and CI minutes (free for this public repository).

## 3. Which model for which work

Prices in USD per million tokens (input / output / cache read). The Agent tool takes `model: opus | sonnet | haiku | fable`.

| Model | Price | Use it for | Examples here |
|---|---|---|---|
| **Opus 5.6** (default; 5.5 is priced the same) | $4 / $20 / $0.20 | Design, root-cause debugging, the planner, translators, executors, anything that changes query answers; reviewing such changes | F2 paths, Q33 `NOT`, F21 mappings, F35 restartable cursors |
| **Sonnet 5.6** (5.5 is priced the same) | $2 / $10 / $0.10 | Work with a clear spec or an existing pattern to follow | release prep (poms, notes, site, timeline), docs and tutorials, example pages, e2e cases from a list, tests to a spec, dependency bumps |
| **Haiku 5.5** | $0.10 / $0.50 / $0.01 | Reading and watching, no judgement | file and symbol searches, inventories, log scraping, CI and link checks, summarising long output |
| **Fable 5.2** | $8 / $40 / $0.20 | Only when Opus has failed at a hard design problem, and only after asking the user | a planner design that Opus got wrong twice |

- **Source (2026-12-29):** the prices and specs are from Anthropic's published pricing and models pages. Opus 5.6 and
  Sonnet 5.6: 1M-token context at standard price (no long-context surcharge), 128K max output, adaptive thinking only,
  knowledge cutoff Oct 2026; cache reads are 0.05x the input price, 5-minute writes 1.25x, 1-hour writes 2x. Opus 5.6 is
  for long-running agentic coding and knowledge work; Sonnet 5.6 for the best mix of speed and intelligence. Haiku 5.5 is
  $0.10 / $0.50 up to 100k prompt tokens and $0.50 / $2.50 above that, so a long watch costs more than the table says.
  Batch is half price; Opus fast mode is $8 / $40. Check the pages before relying on these.
- **Effort:** `low` or `medium` for mechanical and reading work; `high` for design and debugging. Raise it only when
  the result shows it's needed.
- **One model per session.** A cache belongs to one model: switching models mid-session re-pays for the whole
  context. Change models by handing work to a subagent.

## 4. Working habits that save tokens

**Keep sessions short.** Cache reads are 55% of the cost because every call re-reads the whole session.
- **One feature per session.** Start fresh from `lead.md` / your handoff file and the ROADMAP instead of carrying a
  long session into the next feature. Write the handoff file first, so nothing is lost.
- **Hand reading-heavy work to a subagent** (Explore, or a `haiku` / `sonnet` agent): it reads many files, and only
  its conclusion enters your context.
- **Read what you need:** search first, then read a line range; don't re-read a file you just edited.
- **Keep tool output small:** `mvn -q`, `| tail`, `grep -c`, `--json ... -q`. Dumping a full build log costs tokens on
  every later call.

**Don't wait expensively.**
- Run long builds, CI watches and Docker e2e **in the background** and get notified. Don't poll with sleeps.
- Build offline and narrowly: `mvn -o -q -pl <module> -am install -DskipTests`, then
  `-Dtest=<Class>`. Let CI run the full build.

**Don't redo work.**
- Check the roadmap, KNOWN_ISSUES and design notes before designing. Most items have a note or a spike already.
- Reuse e2e helpers, fixtures and the release checklist instead of writing new ones.
- Batch the documentation updates every PR needs (ROADMAP, the site's "Where the project is heading", the AWS guide)
  into the same commit as the change.

**Parallelise only independent work.** Several agents at once finish sooner but cost more in total (each re-reads
the context). Use them when the parts really are independent and time matters.

## 5. Keeping this current

After each release, the coordinator:
1. Runs `python3 .github/scripts/agent_cost.py --since <previous release day> --until <release day> --total`.
2. Adds a row to the calibration table in section 2, with the units delivered.
3. Moves the released row out of the "planned" table and re-prices the rest if the $/unit has moved.
4. Republishes the shareable copy of this page.
