# Working on YANG-DB with Claude

## Before any task: estimate it first

Read [docs/revival/agents/EFFICIENCY.md](docs/revival/agents/EFFICIENCY.md) before starting work. Your first
output on any task is its **estimate card**:
- the task's size in units;
- which model runs each step;
- the expected cost and active hours;
- the cheaper or faster alternatives you see.

If an alternative saves about 25% or more, if independent parts could run in parallel, or if the task is large or new
territory, **ask the user before starting**. At the end, report the actual cost next to the estimate
(`python3 .github/scripts/agent_cost.py --since <start day> --total`).

## Models

- **Opus:** design, debugging, the planner, translators, executors, anything that changes query answers.
- **Sonnet:** spec-driven or pattern work, such as release prep, docs, example pages, e2e cases and tests to a spec.
- **Haiku:** searching, inventories, log and CI watching.
- **Fable:** only after asking the user.

Keep one model per session, and hand other work to subagents.

## Keeping sessions cheap

- One feature per session: start fresh from the handoff files.
- Hand reading-heavy work to subagents.
- Read line ranges, not whole files, and keep tool output short.
- Run builds and CI watches in the background.
- Replies: terse, no recaps, no restating the plan.

## Where things are

- **Plan and status:** [ROADMAP](docs/revival/ROADMAP.md), [KNOWN_ISSUES](docs/revival/KNOWN_ISSUES.md) and
  [STATUS](docs/revival/STATUS.md).
- **Coordinating agents:** [COORDINATOR.md](docs/revival/agents/COORDINATOR.md).
- **Project docs:** [PROJECT.md](PROJECT.md). The root `README.MD` is the owner's GitHub profile: never replace it.

## Rules

- **Pull requests:**
  - Work goes through pull requests only. Never push to `main`, never merge on red or empty checks, never `--admin`.
  - **Merging (owner decision 2026-12-17):** the lead merges small/minor PRs on green CI without asking: docs-only,
    tests-only, CI/script fixes, small bug fixes, roadmap/site/dashboard edits, version constants. Ask the user first
    for large/complex ones: engine/query-answer changes, new features, new dependencies, plan/index/mapping/schema
    changes, AWS blueprint/auth changes, releases/tags.
  - **Docs batching:** feature PRs do not edit `docs/index.html`, `docs/revival/ROADMAP.md` or
    `docs/dashboard/data.json` (same-line edits conflicted after every merge); agent briefs must say so. A separate
    docs PR per batch (branch `docs/batch-*`) updates the ROADMAP, the site's "Where the project is heading" and the
    snapshot (`python3 .github/scripts/dashboard.py --snapshot`; the pre-commit hook does it on `docs/batch*`
    branches or with `DASHBOARD_SNAPSHOT=1`), one short dated line per merged PR. CI cannot regenerate the
    snapshot (it reads local transcripts, and CI must not push to `main`).
  - PRs that touch connection, permissions, indices, auth, mappings, scaling or releases also update
    `docs/deploy/aws.md`.
- **Tests:** every PR adds or updates tests for each use case it touches, including existing code it changes. If
  that code has no coverage, write characterization tests first, then change it. Report the coverage delta.
- **Code style** (measured on the 1,677 Java files, 2026-12-06):
  - Match the nearest neighbouring code in the same module. Java uses 4-space indent (no tabs), braces on the same
    line, LF endings, and almost always a final newline; `.editorconfig` records these.
  - Trailing whitespace is everywhere (1,646 files), so don't strip it from lines you don't change.
  - Don't reformat lines you don't change, so diffs stay reviewable.
  - CI enforces the measured rules on the lines a PR adds or changes only (`.github/scripts/style_guard.py`, step
    "Style guard"): spaces not tabs, LF, no brace alone on its line, final newline. Trailing whitespace, indent width
    and line length are not checked. Run it before pushing: `python3 .github/scripts/style_guard.py --base main`
    (needs `origin/main`). It is not Spotless: Spotless's `ratchetFrom` works per file, so it would fail a PR that
    touches one of the 29 files that still have tab indents, and it is not part of the Maven build.
  - Tests are JUnit 4 and the methods are named `testSomething` (764 methods; none use `should…`): make the name say
    the behaviour checked. Reuse the module's assertion helpers (`QueryDslAssert` in fuse-dv-unipop,
    `JsonTreeAssert` in fuse-model) instead of adding golden JSON strings.
- **Links:** a doc under `docs/` must not link outside `docs/` with a relative path; use a GitHub URL
  (`.github/scripts/doc_links.py`).
- **Breakage:** flag breakage unrelated to your task instead of fixing it.
