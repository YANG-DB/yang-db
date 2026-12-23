# IMDb as a graph (showcase S3)

Who acted with whom. IMDb's [non-commercial datasets](https://developer.imdb.com/non-commercial-datasets/) (about 10
million titles and 15 million people) loaded as a graph, to ask the questions a film fan asks: the degrees of separation
between two actors, who keeps working with whom, who never did, and titles or characters by words.

**The repository ships no IMDb data.** The files are free for personal and non-commercial use and may not be
redistributed (see [IMDb's terms](https://developer.imdb.com/non-commercial-datasets/)). The loader downloads them
itself, only after you pass `--accept-licence`. The tests and the example page use a small **generated stand-in**
with the same files and columns and made-up names (`imdb_fixture.py`); nothing in it comes from IMDb.

```
(Person)-[ActedIn {character, ordering}]->(Title)       title.principals: actor, actress
(Person)-[Directed]->(Title)   (Person)-[Wrote]->(Title)   (Person)-[Produced]->(Title)
(Title)-[HasGenre]->(Genre)                              title.basics
(Title)-[EpisodeOf {season, number}]->(Title)            title.episode: the episode, then its series
(Person)-[CoStar {titles}]->(Person)                     computed: two actors who share a title
(Person)-[WorkedWith {titles}]->(Person)                 computed: a director and an actor who share a title
```

**Try it in the browser:** the [IMDb example page](https://yang-db.github.io/yang-db/examples/imdb/) has the schema, the
indices and the queries below, and runs them on your own engine once connected. It describes the generated data.

| File | What it is |
|---|---|
| `Imdb.json` | the ontology |
| `Imdb-indexProvider.json` | the index layout: one `imdb_<type>` index per type. The `imdb_` prefix keeps `Person` apart from the Dragons tutorial's `person` index in the same engine |
| `load_imdb.py` | downloads the five files (or reads yours, or the stand-in), picks a subset, reshapes it and loads it through the CSV load API |
| `imdb_fixture.py` | generates the stand-in: the five files, deterministic to the byte, with a hub actor, recurring pairs and an island nobody connects to |
| `imdb_expected.py` | the example's queries and their expected answers, computed from the raw files without the loader |
| `make_page_data.py` | writes `docs/examples/imdb/data.js` from the two above (`--check` compares) |
| `test_imdb.py` | unit tests: the generator, the subset rules, the reshaping against the oracle, the loader's API calls against a stand-in engine, the ontology and provider against the loader, the page data |

## Load it

With YANG-DB 0.19 or later and OpenSearch running (for example `docker/docker-compose-os.yml`), from the repository root:

```
python3 examples/imdb/load_imdb.py --fixture --reset                          # the generated stand-in: 441 people, 221 titles
python3 examples/imdb/load_imdb.py --download --accept-licence --reset        # the real files, the default subset
python3 examples/imdb/load_imdb.py --dir ~/imdb-files --min-votes 20000       # files you already have
python3 examples/imdb/load_imdb.py --dir ~/imdb-files --dry-run               # read and count, load nothing
```

**The default subset:** titles with more than `--min-votes` votes (default 5,000), at most `--max-titles` of them
(default 50,000, the most voted first), and the people credited on them as actor, actress, director, writer or producer.
How many titles pass the vote threshold on the current files was not measured here: the cap is what makes the size
dependable. `--episodes` also loads the episodes of the loaded series (their votes are low, so the threshold drops
them otherwise).

**The full set (`--full`)** loads every title and person: an opt-in stress test. It was **not run** for this example,
and its memory use on the loading machine, the load time and the cluster it needs are **not measured**. The loader reads
the files in one pass each but holds the reshaped rows in memory, so it needs far more RAM than the subset. Popular
actors with thousands of credits are what it would test: fan-out of a hop, and the [traversal
budgets](../../docs/tutorial/sample/dragons/traversal-budgets.md).

## Why two relationships are computed

A path through `ActedIn` goes person, title, person, and a variable-length relationship repeats **one type from a type
back to itself**. `shortestPath()` (F2.1) and `[:T*n..m]` (F2.2) both need that, so the loader writes
`CoStar` (one per pair of actors who share a title, counting the titles) and `WorkedWith` (a director and an actor).
They also stand in for aggregates: "pairs that recur" is `w.titles >= 2`. Both are derived from the credits at load time,
as the flights loader derives `Route`; they are not in IMDb's files. Principals list at most about ten people per
title, so the number of pairs per title is bounded.

## What it answers

The Docker e2e suite loads the generated data and runs every query below on each pull request (`imdb_check` in
`docker/e2e/doc_queries.py`). The expected answers come from `imdb_expected.py`; the names are the stand-in's.

| Question | Cypher | Answer in the example data |
|---|---|---|
| A person's filmography | `MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = 'Orson Hale' RETURN *` | 20 relationships |
| Co-stars, through the titles | `MATCH (a:Person)-[:ActedIn]->(t:Title)<-[:ActedIn]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b` | 48 people |
| The same, from `CoStar` | `MATCH (a:Person)-[:CoStar]-(b:Person) WHERE a.name = 'Orson Hale' RETURN b` | the same 48 |
| Degrees of separation | `MATCH p = shortestPath((a:Person)-[:CoStar*..4]-(b:Person)) WHERE a.name = 'Orson Hale' AND b.name = 'Sofia Fairchild' RETURN p` | one path of 4 relationships |
| Co-stars of co-stars | `MATCH (a:Person)-[:CoStar*2]-(b:Person) WHERE a.name = 'Mira Underhill' RETURN b` | 106 rows, one per walk |
| Every walk of 2 to 3 hops between two actors | `MATCH p = (a:Person)-[:CoStar*2..3]-(b:Person) WHERE a.name = 'Mira Underhill' AND b.name = 'Ada Marsh' RETURN p` | 17 rows |
| Actors who worked with a director more than once | `MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE d.name = 'Orson Radcliffe' AND w.titles >= 2 RETURN *` | 6 relationships |
| Every pair that recurs | `... WHERE w.titles >= 2 RETURN *` (no director named) | 62 relationships |
| Everyone who worked with a director | `MATCH (d:Person)-[:Directed]->(t:Title)<-[:ActedIn]-(a:Person) WHERE d.name = 'Orson Radcliffe' RETURN a` | 46 people |
| `NOT`: credits that are not films | `... WHERE p.name = 'Orson Hale' AND NOT t.titleType = 'movie' RETURN t` | 3 titles |
| Text search on a title inside a pattern | `MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(t.title, 'harbor') RETURN *` | 35 relationships |
| A phrase in a title | `MATCH (t:Title) WHERE search.match_phrase(t.title, 'savage harbor') RETURN t` | 1 title |
| Text search on a character (a relationship property) | `... WHERE search.match(a.character, 'captain') RETURN *` | 106 relationships |

The e2e check also runs `shortestPath()` at every length from 1 to 4 and to the island of actors no path reaches
(no row).

**On the real files**, the same queries work with real names, for example `shortestPath` between two actors you pick
(`a.name = '...' AND b.name = '...'`). IMDb names are not unique: use the id (`a.id = 'nm...'`) for an exact person.
These queries were **not run against the real data**, and nothing here states how long they take there.

## Limits

- **"Actors who never worked with a director" is two queries, not one.** The engine has no pattern predicate or
  anti-join yet (`WHERE NOT (a)-[:ActedIn]->(...)`, planned as F42), and `NOT` negates a condition on a property.
  Take everyone who worked with the director (above) and subtract it from the actors; the page says so. The e2e check
  compares the first part with the oracle.
- **Path length.** `shortestPath()` needs both ends named and a bound up to `query.shortestPath.maxHops` (default 4, at
  most 6); `[:T*n..m]` up to `query.variableLength.maxHops` (default 5). With co-star hops, six degrees of separation
  need the maximum raised. Ends with the same name all match: filter on the id when it matters.
- **Walks, not distinct people.** `[:CoStar*2]` returns one row per walk; a person reached by three walks is three rows.
- **No aggregates**, so counts of credits per person come from a `count` cursor or from the derived `titles` property.
- **Principals only.** Directors and writers come from `title.principals` (the billed people of each title), not from
  `title.crew`, so a title's full list of directors may be longer on IMDb.
- **The default subset shows the famous part of IMDb:** people with few well-voted titles are absent, so a path
  that exists on the full set may not exist here.
