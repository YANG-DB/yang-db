# The IMDb showcase: who acted with whom

This walkthrough loads IMDb's non-commercial datasets (or a generated stand-in) into YANG-DB and asks the questions a
film fan asks: the degrees of separation between two actors, who keeps working with whom, and titles or characters
by words. It is compact; for the setup of the engine itself (Docker, ports, the first load) follow the
[Dragons tutorial](../dragons/README.md), then come back.

Prefer to click? The [IMDb example page](../../../examples/imdb/index.html) has the schema, the indices and the
queries below, and runs them on your engine once connected. It describes the generated data.

**Every number on this page is for the generated stand-in** (made-up names, nothing from IMDb), the data the Docker e2e
suite checks on every pull request. **Nothing here is measured on real IMDb data**: no row counts, no timings.

## What the example shows

- **Paths between people**: `shortestPath()` (F2.1) and variable-length relationships `[:T*n..m]` (F2.2).
- **Derived relationships** that make those paths possible, and stand in for aggregates.
- **`NOT` on a property** and **text search** on a title and on a relationship property (the character).
- **Where the engine stops**: bounds on path length, budgets, and a question that needs two queries (no anti-join).

## The model

| Piece | Details |
|---|---|
| Entities | `Person` (name, birthYear, deathYear), `Title` (title, titleType, year, runtime, rating, votes), `Genre` (name) |
| From IMDb's files | `ActedIn {character, ordering}`, `Directed`, `Wrote`, `Produced` (Person to Title), `HasGenre` (Title to Genre), `EpisodeOf {season, number}` (an episode to its series) |
| Computed by the loader | `CoStar {titles}` (Person to Person) and `WorkedWith {titles}` (a director to an actor) |
| Indices | one per type, `imdb_<type>`: `imdb_person`, `imdb_title`, `imdb_genre`, `imdb_actedin`, `imdb_directed`, `imdb_wrote`, `imdb_produced`, `imdb_hasgenre`, `imdb_episodeof`, `imdb_costar`, `imdb_workedwith` |

The `imdb_` prefix keeps `Person` apart from the Dragons tutorial's `person` index when both live in the same engine.
The ontology is [Imdb.json](https://github.com/YANG-DB/yang-db/blob/main/examples/imdb/Imdb.json) and the index layout
[Imdb-indexProvider.json](https://github.com/YANG-DB/yang-db/blob/main/examples/imdb/Imdb-indexProvider.json).

### Why `CoStar` and `WorkedWith` are computed

A path through `ActedIn` goes person, title, person. A variable-length relationship repeats **one type from a type back
to itself**, so neither `shortestPath()` nor `[:T*n..m]` can walk "person, title, person" over and over. The loader
therefore writes `CoStar`, one relationship per pair of actors who share a title (its `titles` property counts the
shared titles), and `WorkedWith`, a director and an actor who share a title. Both are derived at load time from the
credits, as the flights loader derives `Route`; they are not in IMDb's files. `titles` also stands in for an aggregate:
"pairs that recur" is `w.titles >= 2`. IMDb lists about ten billed people per title, so the pairs per title are bounded.

## Licence

IMDb's [non-commercial datasets](https://developer.imdb.com/non-commercial-datasets/) are free for personal and
non-commercial use and may not be redistributed. So:

- **The repository ships no IMDb data.**
- The loader downloads the files itself, and only when you pass `--accept-licence`.
- The tests, the e2e check and the example page use a **generated stand-in** with the same five files and columns
  (`imdb_fixture.py`). It is deterministic, has a hub actor, recurring pairs and an island nobody connects to, and
  nothing in it comes from IMDb.

## Load it

With YANG-DB 0.19 or later and OpenSearch running, from the repository root (the loader is
[load_imdb.py](https://github.com/YANG-DB/yang-db/blob/main/examples/imdb/load_imdb.py), Python 3 standard library only):

```
python3 examples/imdb/load_imdb.py --fixture --reset                          # the generated stand-in: 441 people, 221 titles
python3 examples/imdb/load_imdb.py --download --accept-licence --reset        # the real files, the default subset
python3 examples/imdb/load_imdb.py --dir ~/imdb-files --min-votes 20000       # files you already have
python3 examples/imdb/load_imdb.py --dir ~/imdb-files --dry-run               # read and count, load nothing
```

| Option | Effect |
|---|---|
| `--fixture` | load the generated stand-in instead of IMDb data |
| default subset | titles with more than `--min-votes` votes (default 5,000), at most `--max-titles` of them (default 50,000, the most voted first), and the people credited on them as actor, actress, director, writer or producer |
| `--episodes` | also load the episodes of the loaded series (their votes are low, so the threshold drops them otherwise) |
| `--full` | every title and person: an opt-in stress test |
| `--reset` | drop the `imdb_*` indices first (a load rejects existing ids) |

How many titles pass the vote threshold on the current files was **not measured**: the cap is what makes the size
dependable. `--full` was **not run** for this example; its memory use, load time and the cluster it needs are **not
measured**. The loader holds the reshaped rows in memory, so expect far more RAM than the subset. Popular actors with
thousands of credits are what it would test: the fan-out of a hop and the
[traversal budgets](../dragons/traversal-budgets.md).

## The queries

The e2e check loads the stand-in and runs each query below (`imdb_check` in
[docker/e2e/doc_queries.py](https://github.com/YANG-DB/yang-db/blob/main/docker/e2e/doc_queries.py)). The expected
answers are computed from the raw files by
[imdb_expected.py](https://github.com/YANG-DB/yang-db/blob/main/examples/imdb/imdb_expected.py), without the loader. The
names and counts below are the **stand-in's**.

### A person's filmography and co-stars

```cypher
MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = 'Orson Hale' RETURN *
```
Every credit of one actor, with the `ActedIn` properties. Stand-in answer: 20 relationships.

```cypher
MATCH (a:Person)-[:ActedIn]->(t:Title)<-[:ActedIn]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b
```
Co-stars through the titles: person, title, person. Stand-in answer: 48 people.

```cypher
MATCH (a:Person)-[:CoStar]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b
```
The same question over the derived relationship: one hop instead of two, and undirected because a pair has one
relationship. Stand-in answer: the same 48 people.

### Degrees of separation

```cypher
MATCH p = shortestPath((a:Person)-[:CoStar*..4]-(b:Person))
WHERE a.name = 'Orson Hale' AND b.name = 'Sofia Fairchild' RETURN p
```
The engine searches level by level from the first named end for the shortest chain of `CoStar` relationships, up to
the bound. Stand-in answer: one path of 4 relationships. The e2e check also runs it at every length from 1 to 4, and to
the island of actors that no path reaches (no row).

Limits: both ends must be named, and the bound may not exceed `query.shortestPath.maxHops` (default 4, at most 6).
With co-star hops, six degrees of separation need that maximum raised. Names are not unique on IMDb: filter on the id
(`a.id = 'nm...'`) when it matters.

### Co-stars of co-stars, and walks

```cypher
MATCH (a:Person)-[:CoStar*2]-(b:Person) WHERE a.name = 'Mira Underhill' RETURN b
```
Exactly two hops. Stand-in answer: 106 rows, one per **walk**: a person reached by three walks is three rows.

```cypher
MATCH p = (a:Person)-[:CoStar*2..3]-(b:Person)
WHERE a.name = 'Mira Underhill' AND b.name = 'Ada Marsh' RETURN p
```
Every walk of two to three hops between two actors, none using a relationship twice. Stand-in answer: 17 rows.

Limits: a variable-length relationship is bounded by `query.variableLength.maxHops` (default 5). The partial paths it
holds at one level are capped by the `maxPaths` budget (F2.2; default 100,000, counted per hop and level), and the
other [traversal budgets](../dragons/traversal-budgets.md) apply. A hub actor with many co-stars is where a wide
level, and so a budget, is most likely to show up on real data; this was not measured.

### Directors and the actors they keep using

```cypher
MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE d.name = 'Orson Radcliffe' AND w.titles >= 2 RETURN *
```
Actors who worked with one director on at least two titles: a filter on the computed `titles` property, in place of a
`count`. Stand-in answer: 6 relationships. Without naming a director, `... WHERE w.titles >= 2 RETURN *` returns every
pair that recurs: 62 relationships.

```cypher
MATCH (d:Person)-[:Directed]->(t:Title)<-[:ActedIn]-(a:Person) WHERE d.name = 'Orson Radcliffe' RETURN a
```
Everyone who worked with the director, through the titles. Stand-in answer: 46 people.

### `NOT` and text search

```cypher
MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = 'Orson Hale' AND NOT t.titleType = 'movie' RETURN t
```
`NOT` negates a condition on a property: the credits that are not films. Stand-in answer: 3 titles.

```cypher
MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(t.title, 'harbor') RETURN *
MATCH (t:Title) WHERE search.match_phrase(t.title, 'savage harbor') RETURN t
MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(a.character, 'captain') RETURN *
```
Full-text search inside a pattern: on a title's words, on a phrase, and on a **relationship** property (the
character). Stand-in answers: 35 relationships, 1 title, 106 relationships.

## What the engine does not do here

- **"Actors who never worked with a director" is two queries, not one.** The engine has no pattern predicate or
  anti-join yet (`WHERE NOT (a)-[:ActedIn]->(...)`, planned as F42), and `NOT` negates a condition on a property.
  Run "everyone who worked with the director" (above), then subtract it from the actors on your side. The example page
  shows both steps; the e2e check compares the first with the oracle.
- **No aggregates**: counts of credits per person come from a `count` cursor or from the derived `titles` property.
- **Walks, not distinct people** for `[:CoStar*n]`, as above.
- **Principals only**: directors and writers come from `title.principals` (the billed people), not `title.crew`, so a
  title's full list of directors may be longer on IMDb.
- **The default subset is the famous part of IMDb**: people with few well-voted titles are absent, so a path that
  exists on the full set may not exist in the subset.

## What is not measured

- Any query on real IMDb data: its answers, row counts and timings. The same queries work there with real names, but
  none was run.
- The size of the default subset, and the full set's load time, memory and cluster size.
- How the `maxPaths` and other budgets behave on a hub actor of the real files.

The Docker e2e check proves the queries and the loader on the generated stand-in only.
