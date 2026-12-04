# Open questions: decisions still to make

Questions that came up while building and that the owner has not decided yet. Each says what we know, the options,
and what would settle it. When one is decided, move it to the note or roadmap item that carries it out and delete it
here. Bugs stay in [KNOWN_ISSUES.md](KNOWN_ISSUES.md); this file is for choices.

## OQ1. Should every cursor drop duplicate matches the same way?

Raised 2026-12-04, while checking 7.11b ([Q15 design note](Q15_RETURN_PROJECTION.md)).

**Decided 2026-12-04: option B.** Every cursor drops repeats of the same match, by the ids of the matched path's
elements. Carried out as roadmap item 7.13 (below); once that lands, delete this entry. The "leaning" section is kept
only as the reasoning.

### What happens today

The cursors disagree about repeated matches:

| Cursor | Repeated rows |
|---|---|
| default (`paths` when no `cursorType` is given: `ForwardOnlyPathsTraversalCursor`) | **dropped**: its results end in `AssignmentsQueryResult.distinct(...)`, which removes rows with the same printed content |
| `paths`, `csv`, `count`, and the other cursors built on `PathsTraversalCursor` | **kept**: one row per raw match |

The same query therefore gives different row counts depending on the cursor. Measured on the Dragons data (the CI
run of 7.11b, query "QG": three comma-separated patterns with undirected edges, `WHERE fire.temperature > 600`):

| Cursor | Result for QG |
|---|---|
| default | 412 rows |
| csv | 618 rows |
| count | 1,236 `Person`s (412 rows would give 824) |

Two things are not confirmed yet: that `RETURN *` on csv also gives 618 (the check that would show it was added to
PR #285 and had not run when this was written), and **why** a raw match repeats. A guess is that an undirected edge or
several comma-separated patterns reach the same match by more than one route. If so, the repeat is wasted work in the
traversal, not only an output question.

With a selective `RETURN` (7.11b), the default cursor drops repeats by the ids of **every element of the matched
path**, not by what is printed, so `RETURN t` over 1,892 matches gives 1,892 rows rather than the 44 distinct traces.

### Why it matters

- Counts disagree between cursors, so a client that switches from the default cursor to `count` or `csv` sees
  different numbers for one query.
- Cypher returns one row per match. A user who writes `RETURN d.color` expects a row per dragon.
- Any change to `RETURN *` output on a cursor is a change of the API.

### Options

| | What changes | Cost |
|---|---|---|
| A. Leave as it is, document it | nothing; the table above goes on the Cypher reference page | none; the surprise stays |
| B. Every cursor drops repeats of the same match (by the ids of the matched path's elements) | `csv` and `count` output on queries with repeated matches (QG: 618 becomes 412); the default cursor is unchanged for `RETURN *` | small; a release note |
| C. No cursor drops repeats (one row per raw match) | the default cursor's `RETURN *` rows (QG: 412 becomes 618) | small; the larger API change, and every result gets bigger |
| D. A request option (`distinct=true/false`), per cursor default as today | nothing unless asked | small; two behaviours to test and explain |

### What would settle it

1. Run `RETURN *` for QG on the default, `paths`, `csv` and `count` cursors and compare (PR #285's check prints all
   three row counts).
2. Find out why raw matches repeat. If the traversal produces the same match twice, fixing that is better than
   hiding it, and may make B and C the same thing.
3. Ask whether any client relies on the repeats (the playground and example pages use the default cursor).

### Reasoning (the leaning, now the decision)

B, after step 2: one row per distinct match on every cursor, announced in a release note. It keeps `RETURN *` on the
default cursor as it is and makes the counts agree.

**Condition on the decision:** step 2 (why a raw match repeats) is part of 7.13. If the traversal itself produces the
same match twice, fix that at the source and keep the output step as a safeguard.

Related: [Q36 in KNOWN_ISSUES](KNOWN_ISSUES.md), PR #285 (7.11b).

## OQ2. Should CI survive Maven Central refusing the runner?

Raised 2026-12-03. Not decided.

Three runs failed their build while downloading a Maven plugin from Maven Central: two on #278 ("Too Many Requests
(429)", then "Network is unreachable") and one on #286 (the plugin could not be resolved, after a 9-minute attempt).
Re-running fixed the first; each failure cost a CI cycle. The workflow
([ci.yml](https://github.com/YANG-DB/yang-db/blob/main/.github/workflows/ci.yml)) could retry downloads
(`-Dmaven.wagon.http.retryHandler.count=3`), or keep the Maven cache after a failed run so the next run needs fewer
downloads. Either is a small change to the workflow, in its own PR.

Three in one day is more than a one-off; leaning towards doing it.
