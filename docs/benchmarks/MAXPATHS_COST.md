# What the `maxPaths` budget costs

A variable-length relationship such as `[:Fire*1..3]` can match far more paths than there are relationships. The
[`maxPaths` budget](../tutorial/sample/dragons/traversal-budgets.md) stops one that grows too wide. It is on by default, at
100,000 paths per level, a value that was chosen without measuring. This page measures what it costs to have it on.

**Short answer: leave it on, at 100,000.** Its cost is too small to see in a query's time: about 10 ns per path, so
about 1 ms for 100,000 paths. Without it, a three-hop query from one well-connected dragon ran the image's 1 GB engine out
of memory and stopped it, 3 times out of 3. With it, the same query is refused in about a third of a second.

**It is not enough on its own.** Two queries at once, each under the budget, also stopped a 1 GB engine, 3 times out of 3.

Measured 2026-12-24 on one laptop. "Not measured" means just that.

## What is counted, and where

- **The default** is 100,000: `TraversalBudgetSettings.DEFAULT_MAX_PATHS`, and the same value in the image's
  `application.conf`. `fuse.traversal.budget.maxPaths = 0` turns it off. A request can lower the cap but not raise it.
- **What counts:** each partial path a level keeps, after paths that use a relationship twice are dropped. Each level of each
  variable-length relationship has its own count. The counts add up over all the pages of a cursor. The levels are
  not added together, so a `*1..3` query can return more than 100,000 rows without passing the budget.
- **Where:** a filter at the end of each hop of the repeat (`RelationRangeOpTranslationStrategy.WithinPathBudget`) calls
  `BudgetScope.path` once per path. It runs in the engine and sends nothing to OpenSearch.
- **"Off" is not free:** the filter still runs and still checks the time limit. Only the count is skipped, so the
  comparison below is of the count alone.
- **Past the budget:** `onBreach: fail` (the default) answers 422 and names the budget; `truncate` answers the paths found
  so far, flagged `truncated`.

## Method

- **Machine:** Apple M3 laptop with 16 GB; a Linux VM with 4 vCPUs and 6 GB, Docker 29.5.2. Other containers and programs
  were running, so times are noisy.
- **OpenSearch:** 2.19.7, one node, 1 GB heap, security off.
- **Engine:** `main` at `b73c7afe7` (0.20.0-SNAPSHOT), Java 21.0.13, the image's default 1 GB heap.
- **Data:** the Dragons tutorial: 1,000 dragons and 11,503 `Fire` relationships. A few dragons have most of them (one has
  262 outgoing), so three hops are enough to pass the budget.
- **Query:** `MATCH (a:Dragon)-[:Fire*1..n]->(b:Dragon) WHERE a.name = '...' RETURN *`, everything in one page.
- **Settings:** one engine started with `maxPaths = 0`. A request with no budget runs with it **off**; a request that asks for
  100,000 is the **default**; one that asks for 1,000,000,000 is **large**. The three take turns on the same engine.
- **Timing:** the client's wall time from sending the request to the last byte. Medians of 9 runs after 3 warm-up runs of each.
- **Checks:** every row count was compared with a count of the walks in the stored data. All were right.

## Under the budget: no visible cost

| Query | Cursor | Paths per level | Rows | Off | Default | Large |
|---|---|---|---|---|---|---|
| Duane Ghiscar `*1..2` | `paths` | 262, 8,973 | 9,235 | 279 ms (245 to 474) | 289 ms (261 to 311) | 285 ms (271 to 292) |
| Duane Ghiscar `*1..2` | `count` | 262, 8,973 | 9,235 | 141 ms (109 to 239) | 125 ms (113 to 214) | 129 ms (111 to 176) |
| Ronaldo Valryon `*1..3` | `paths` | 118, 4,294, 83,532 | 87,944 | 2,447 ms (2,241 to 3,438) | 2,448 ms (2,211 to 4,126) | 2,345 ms (2,255 to 4,203) |
| Ronaldo Valryon `*1..3` | `count` | 118, 4,294, 83,532 | 87,944 | 757 ms (697 to 1,825) | 788 ms (718 to 2,648) | 831 ms (660 to 1,898) |

Brackets hold the fastest and slowest run. The medians differ by less than the runs of any one setting do, in both
directions, so these runs do not show a cost. They could not show one of a few percent.

**The count by itself**, timed in a loop of 250,000 calls to `BudgetScope.path` on one thread in the engine's container,
spread over three levels so that none passes 100,000 (medians of 21 loops, the whole measurement done twice):

| Setting | Per path |
|---|---|
| Off | 29 and 33 ns |
| Default | 40 and 42 ns |
| Large | 41 and 40 ns |

The difference is about 10 ns per path. For the 87,944 paths above that is about 1 ms of a 2.4 s query (computed, not timed
in the query).

## Over the budget: what it saves

| Query | Cursor | Paths per level | Off | Default (`fail`) | Large |
|---|---|---|---|---|---|
| Bud Syrax `*1..3` | `paths` | 181, 5,249, 102,997 | 108,427 rows, 4,404 ms, 186 MB | 422 in 357 ms | 108,427 rows, 3,696 ms |
| Bud Syrax `*1..3` | `count` | 181, 5,249, 102,997 | 787 ms | 422 in 283 ms | 761 ms |
| Duane Ghiscar `*1..3` | `paths` | 262, 8,973, 173,909 | **the engine stops** | 422 in 350 ms | **the engine stops** |
| Duane Ghiscar `*1..3` | `count` | 262, 8,973, 173,909 | 183,144 paths, 1,235 ms | 422 in 352 ms | 1,236 ms |

- **"The engine stops":** `java.lang.OutOfMemoryError: Java heap space`, and the process exits, as the start script tells it
  to. The client's connection drops, and so does every other request on that engine. It happened in 3 of 3 runs with the
  budget off and 3 of 3 with the large value, each on a freshly started engine.
- **One hop deeper**, Duane Ghiscar `*1..4` with the `count` cursor on a freshly started engine: off, 2,137,431 paths in 15.5 to
  16.9 s (3 runs); default, 422 in 1.1 to 1.2 s (3 runs). The `paths` cursor was not tried.
- **With `truncate`** at 100,000 (medians of 5 runs): Duane Ghiscar `*1..3` answers 109,235 rows flagged `maxPaths`, in 2,988 ms
  (`paths`) or 708 ms (`count`), and the engine keeps running.
- **The unchanged image** behaves as the default column: 422 for Duane Ghiscar `*1..3` in 313 ms (median of 3), also when the
  request asks for 1,000,000,000.

## What the budget does not protect

The budget is per cursor. Two Ronaldo Valryon `*1..3` queries with the `paths` cursor, sent together to the unchanged image, are
each under it (83,532 paths on the widest level). Together they stopped the engine in 3 of 3 runs. Four together stopped it in 2 of
3; in the third, three of the four failed early with a 500 (see the last section) and the fourth was answered.

## Verdict (a recommendation; nothing is changed)

- **Keep `maxPaths` on by default.** Turning it off makes no query measurably faster, and lets one query stop the engine.
- **Keep 100,000 for the 1 GB image.** One `paths` query of 108,427 rows fitted in the heap and one of 183,144 did not, so
  there is little room to raise it.
- **It can still let too much through.** The cap is per level, so a `*1..3` query may hold up to 300,000 paths without passing
  it, more than the 183,144 that stopped the engine. A query that wide on several levels was not run.
- **Do not read it as a memory limit.** An engine that serves several wide queries at once needs a lower cap, a larger heap,
  or both. Which values are safe is not measured.
- **The price** is that a cheap `count` over more than 100,000 paths is refused too. Someone who needs that count must raise
  the engine's cap, which raises it for the `paths` cursor as well.

Code changes worth considering, not made here:

- a cap on the paths, or bytes, held by all running cursors together, since the failure is about the whole heap;
- a separate, higher cap for the `count` cursor, which returns no rows.

## Not measured

- An AWS domain, several nodes, or a network between the engine and OpenSearch.
- Any heap other than 1 GB, and the heap used per path.
- Many clients at once, beyond the two and four queries above.
- Other data, several variable-length relationships in one pattern, undirected ones, small pages, and the `graph`, `csv` and
  `forwardPaths` cursors.

## Run it again

Build the image as the [Docker guide](https://github.com/YANG-DB/yang-db/blob/main/docker/README.md) describes, set
`fuse.traversal.budget.maxPaths = 0` in the engine's `config/application.conf`, and restart the engine. Use a throwaway stack. Then:

```bash
python3 docker/e2e/load_tutorial.py --reset
python3 docker/e2e/max_paths_cost.py --runs 9 --out cost.json
python3 docker/e2e/max_paths_cost.py --runs 5 --on-breach truncate
```

[`max_paths_cost.py`](https://github.com/YANG-DB/yang-db/blob/main/docker/e2e/max_paths_cost.py) prints the tables' numbers
and fails if an answer is wrong. It does not send the query that stops the engine. The runs on fresh engines, the simultaneous
queries, the unchanged image and the 10 ns loop were done with one-off scripts that are not in the repository.

## Found on the way (not fixed)

In one run of four simultaneous queries on a freshly started engine, three answered 500: a `NullPointerException` in
`CypherUtils.applyStrategies`, where the list of Cypher condition strategies held a null. Four further restarts with four small
simultaneous queries did not show it again. The first requests racing to fill that list would explain it, but the
cause is not confirmed.
