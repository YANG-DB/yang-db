# The LDBC SNB walkthrough: a social network at small scale

This walkthrough loads the [LDBC Social Network Benchmark](https://ldbcouncil.org/benchmarks/snb/) (SNB) data, a network of
persons, friendships, forums, posts, comments, tags and places, into OpenSearch through YANG-DB, and queries it with Cypher.
It is showcase S4. It is the compact written companion of the [LDBC example page](../../../examples/ldbc/index.html), which
lists the same eleven queries and runs them on your engine. The Dragons tutorial
([README](../dragons/README.md)) covers installing and running the engine; this page does not repeat it.

## What it shows, and what it is not

It shows a well-known graph model, real-shaped data with millions of relationship documents at SF0.1, and eleven queries
**modelled on** LDBC's Interactive short reads (IS) and complex reads (IC): the same traversals, written for what the
engine runs today.

It is **not**:

- the SF100 competitive scale test (that stays a later plan);
- an LDBC benchmark result, and it is not audited. The queries are not LDBC's queries as published: no `ORDER BY`,
  `LIMIT` or aggregation, and the start values are picked from the data instead of LDBC's substitution parameters;
- a comparison with any other system. No timing, throughput or comparison is given here.

Read LDBC's [fair use policies](https://ldbcouncil.org/benchmarks/fair-use-policies) before publishing any number from
this data.

## Where the data comes from

The repository ships **no LDBC data**. It ships a small **generated fixture** with the same file layout (60 persons,
invented names, tags and places; it says nothing about LDBC's data), used by the Docker e2e suite and the offline tests.

For real data, the loader downloads LDBC's pre-generated Interactive v1 archive for the scale factor you ask for, for
example SF0.1 (about 16 MB):

```
https://datasets.ldbcouncil.org/snb-interactive-v1/social_network-sf0.1-CsvCompositeMergeForeign-LongDateFormatter.tar.zst
```

It unpacks it with the `zstd` program into `examples/ldbc/.cache/` (git-ignored). The datagen
([ldbc_snb_datagen_spark](https://github.com/ldbc/ldbc_snb_datagen_spark)) and the reference implementations
([ldbc_snb_interactive_v1_impls](https://github.com/ldbc/ldbc_snb_interactive_v1_impls)) are Apache-2.0. The dataset pages
state no licence for the data files themselves and point to the fair use policies for results: check them yourself before
redistributing the data or publishing results. This is why nothing from the archive is committed. The full source notes
are in the [example's README](https://github.com/YANG-DB/yang-db/blob/main/examples/ldbc/README.md).

## Load it

With YANG-DB 0.19 or later and OpenSearch running (for example `docker/docker-compose-os.yml`), from the repository root:

```
python3 examples/ldbc/load_ldbc.py --reset          # SF0.1 (the default): downloads, then loads; needs the zstd program
python3 examples/ldbc/load_ldbc.py --fixture        # the tiny generated sample, no download
python3 examples/ldbc/load_ldbc.py --data DIR       # an archive you unpacked yourself
python3 examples/ldbc/load_ldbc.py --sf 1           # larger scale factors are opt-in: they need a bigger cluster
```

The loader registers the ontology ([LdbcSnb.json](https://github.com/YANG-DB/yang-db/blob/main/examples/ldbc/LdbcSnb.json)),
creates the indices (`load/ontology/LdbcSnb/init`) and posts each file as CSV in chunks. SF0.1 is about 328,000 entities
and 1.5 million relationships, each stored as two documents. SF1 and larger are supported by the loader but have never
been run in this repository.

## The model

11 entity types and 15 relationship types, described once in
[ldbc_data.py](https://github.com/YANG-DB/yang-db/blob/main/examples/ldbc/ldbc_data.py) (the ontology file is built from it,
and a test checks they agree).

| Entities | |
|---|---|
| People and content | Person, Forum, Post, Comment |
| Classification | Tag, TagClass |
| Places | City, Country, Continent |
| Organisations | Company, University |

| Relationships | Between |
|---|---|
| KNOWS | Person - Person (stored once per friendship; write it undirected) |
| HAS_CREATOR | Post or Comment - Person |
| REPLY_OF | Comment - Post or Comment |
| CONTAINER_OF | Forum - Post |
| HAS_MODERATOR, HAS_MEMBER | Forum - Person |
| LIKES | Person - Post or Comment |
| HAS_TAG | Post, Comment or Forum - Tag |
| HAS_INTEREST | Person - Tag |
| IS_LOCATED_IN | Person, Post, Comment, Company or University - its place |
| STUDY_AT, WORK_AT | Person - University, Company (with `classYear`, `workFrom`) |
| IS_PART_OF | City - Country, Country - Continent |
| HAS_TYPE | Tag - TagClass |
| IS_SUBCLASS_OF | TagClass - TagClass |

Differences from LDBC's schema, all deliberate: LDBC's `Place` is three types and `Organisation` two (split by the file's
`type` column, so a pattern can say `(c:City)`), and `Message` is split into Post and Comment. Dates (`creationDate`,
`birthday`, `joinDate`) stay epoch milliseconds in a `long`, so `WHERE m.creationDate <= 1311164303096` is a number
comparison. Relationship ids name both ends with their types (`Person933_Tag59`), because LDBC reuses id numbers across
types.

## The eleven queries

[ldbc_queries.py](https://github.com/YANG-DB/yang-db/blob/main/examples/ldbc/ldbc_queries.py) builds them for any loaded
data set, picking each start value from the data. The ids below are those of the **generated fixture**; on SF0.1 the
example page shows the ones picked from that data. Run any of them as a Cypher query against the `LdbcSnb` ontology (see
[Query the data](../dragons/query-the-data.md) for the request).

### Short reads

**L1, modelled on IS 1: where does a person live.** A start person and their city.

```
MATCH (n:Person {id: '1210'})-[:IS_LOCATED_IN]->(c:City) RETURN *
```

Fixture answer: 1 person, 1 city.

**L2, IS 2: the posts a person wrote.** Every post of the person with the most posts. LDBC's read orders them by date and
keeps ten; this one does neither.

```
MATCH (n:Person {id: '1343'})<-[:HAS_CREATOR]-(m:Post) RETURN *
```

Fixture answer: 1 person, 9 posts.

**L3, IS 3: friends of a person.** KNOWS is stored once per friendship; the undirected pattern finds each friend whichever
way it was written.

```
MATCH (n:Person {id: '1210'})-[:KNOWS]-(f:Person) RETURN *
```

Fixture answer: 1 person, 9 friends.

**L4, IS 5: who wrote a comment.**

```
MATCH (m:Comment {id: '618476290625'})-[:HAS_CREATOR]->(p:Person) RETURN *
```

Fixture answer: 1 comment, 1 person.

**L5, IS 6: the forum of a post, then its moderator.** Two hops from a post.

```
MATCH (m:Post {id: '618475290624'})<-[:CONTAINER_OF]-(f:Forum)-[:HAS_MODERATOR]->(mod:Person) RETURN *
```

Fixture answer: 1 post, 1 forum, 1 moderator.

**L6, IS 7: replies to a post and who wrote them.** The post with the most direct replies.

```
MATCH (m:Post {id: '618475291059'})<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) RETURN *
```

Fixture answer: 1 post, 4 comments, 4 authors.

### Complex reads

**L7, IC 2: friends' posts up to a date.** A filter on a property of the last node. The cutoff is the median post date
among the friends' posts (LDBC's read orders by date and keeps twenty).

```
MATCH (p:Person {id: '1210'})-[:KNOWS]-(f:Person)<-[:HAS_CREATOR]-(m:Post) WHERE m.creationDate <= 1293667200000 RETURN *
```

Fixture answer: 1 person, 8 friends, 15 posts.

**L9, IC 8: replies to a person's posts and who wrote them.** Four hops, against then with the arrows: the person's posts,
their replies, the repliers. The person is the one whose posts got the most replies.

```
MATCH (p:Person {id: '1182'})<-[:HAS_CREATOR]-(m:Post)<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) RETURN *
```

Fixture answer: 1 person, 3 posts, 7 comments, 7 authors.

### The three variable-length reads

These use `[:T*n..m]` (F2.2, 0.19.0). Such a relationship returns **every path** of n to m relationships that uses no
relationship twice (a node may repeat), one row per path; it does not return the shortest. The upper bound is required
and at most `query.variableLength.maxHops` (default 5), and at least one node must carry a label and a filter. The
relationship follows one type. Details: [Cypher RETURN](../dragons/cypher-return.md#variable-length-paths).

**L8, IC 1: friends within three hops with a first name.** `[:KNOWS*1..3]`, bounds 1 to 3. LDBC's IC 1 keeps each friend
once, at the shortest distance; L8 lists every walk, so a friend reached by several walks gives several rows.

```
MATCH (p:Person {id: '1210'})-[:KNOWS*1..3]-(f:Person {firstName: 'Hana'}) RETURN *
```

Fixture answer: 1 person, 5 distinct friends, 33 rows (one per walk).

**L10, IC 11: friends within two hops who work in a country since before a year.** `[:KNOWS*1..2]`, bounds 1 to 2, then
fixed hops (`WORK_AT`, `IS_LOCATED_IN`), a filter on the relationship's own property `w.workFrom` and one on the country.

```
MATCH (p:Person {id: '1210'})-[:KNOWS*1..2]-(f:Person)-[w:WORK_AT]->(c:Company)-[:IS_LOCATED_IN]->(k:Country {name: 'Brigadoon'}) WHERE w.workFrom < 2006 RETURN *
```

Fixture answer: 1 person, 6 friends, 1 company, 1 country, 13 rows.

**L11, IC 12: the tag classes below a class.** `[:IS_SUBCLASS_OF*1..3]`, bounds 1 to 3, walking up the hierarchy from the
sub-classes to the named class, the shape of IC 12's tag-class chain.

```
MATCH (tc:TagClass {name: 'Thing'})<-[:IS_SUBCLASS_OF*1..3]-(sub:TagClass) RETURN *
```

Fixture answer: 1 class, 6 sub-classes, 6 rows.

**Budgets.** Each variable-length read is one hop that repeats once per level, so the five
[traversal budgets](../dragons/traversal-budgets.md#budgets-on-a-variable-length-query) apply: `maxNodes` and
`maxFrontier` add up over all the levels, and `maxPaths` (default 100,000 partial paths at one level, after paths that
reuse a relationship are dropped) stops a pattern at the level that grows too wide. L8 and L10 are the ones to watch on a
larger scale factor: the walks multiply with a person's friends at each level, which is why the example picks a start with
at most 2,000 walks of 1 to 3 hops. A breach with `onBreach: fail` is refused (HTTP 422) and names the budget and the hop.
The projection, subgraph and neighbourhood cursors are refused with variable-length relationships.

## What is not measured

- No load time, query latency, throughput or comparison at any scale factor. The numbers above are answer sizes on the
  generated fixture, not SF0.1 results.
- Not run in this repository: SF1 and larger, and LDBC's validation results and update streams.
- Not covered: IS 4 (message content), IC 3 to 7, IC 9, IC 10, IC 13, IC 14 and the BI workload. They need ordering,
  aggregation or counting across patterns, or shortest-path weights, which these queries leave out.

## How it is checked

`docker/e2e/ldbc_check.py` (run by `doc_queries.py` in CI) loads the fixture into a real engine, checks the number of
loaded entities of every type, runs the eleven queries and compares each result with the answer computed from the
fixture's files. The offline tests are `python3 -m unittest discover -s examples/ldbc -p 'test_ldbc.py'`.
