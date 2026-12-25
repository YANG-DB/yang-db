# LDBC Social Network Benchmark as a graph (showcase S4)

[LDBC SNB](https://ldbcouncil.org/benchmarks/snb/) models a social network: persons and their friendships, forums, posts
and comments, tags and places. This example loads LDBC's own data at a **small scale factor (SF0.1 by default)** into
OpenSearch and queries it with Cypher through YANG-DB. The queries are **modelled on** LDBC's Interactive short and complex
reads.

**What this is not.** It is not the SF100 competitive scale test ([S4_LDBC_SCALE_TEST.md](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/S4_LDBC_SCALE_TEST.md)),
which stays a later plan. It is not an LDBC benchmark result and not audited. No timing, throughput or comparison is
claimed anywhere here: load times and query latencies at SF0.1 are **not measured**. Read LDBC's
[fair use policies](https://ldbcouncil.org/benchmarks/fair-use-policies) before publishing any number from this data.

## Where the data comes from

The repository ships **no LDBC data**. It ships a small generated fixture with the same file layout, for the e2e suite and
the offline tests (`fixture/`, made by `gen_fixture.py`: invented names, tags and places, 60 persons; it says nothing about
LDBC's data).

`load_ldbc.py` downloads LDBC's pre-generated Interactive v1 archive for the scale factor you ask for:

```
https://datasets.ldbcouncil.org/snb-interactive-v1/social_network-sf0.1-CsvCompositeMergeForeign-LongDateFormatter.tar.zst
```

(about 16 MB for SF0.1; SF1 is 211 MB, SF3 669 MB and SF10 2.3 GB, as the server reported). The archive is unpacked with the
`zstd` program into `examples/ldbc/.cache/` (git-ignored). Sources checked on 2026-12-22:

- the dataset list, with the archive names for each serializer: <https://ldbcouncil.org/benchmarks/snb/datasets/> and the
  CWI/SURF mirror page <https://ldbcouncil.org/data-sets-surf-repository/surf/snb-interactive-v1-datagen-v100.html>;
- the generator, [ldbc_snb_datagen_spark](https://github.com/ldbc/ldbc_snb_datagen_spark), and the reference
  implementations, [ldbc_snb_interactive_v1_impls](https://github.com/ldbc/ldbc_snb_interactive_v1_impls) (the Cypher
  reads this example is modelled on are in its `cypher/queries`). Both are Apache-2.0.

**Terms.** The datagen and the reference implementations are Apache-2.0. The dataset pages state no licence for the data
files themselves, and point to LDBC's fair use policies for benchmark results: check them yourself before redistributing
the data or publishing results. This is why nothing from the archive is committed.

**Format.** The `CsvCompositeMergeForeign` layout with `LongDateFormatter`, as the files were read on SF0.1: `static/` and
`dynamic/` folders, one `|`-separated file with a header row per entity or relationship kind (`person_0_0.csv`,
`person_knows_person_0_0.csv`, `place_0_0.csv`, ...). Single foreign keys are columns of the entity file (a post's
`creator`, `Forum.id` and `place`; a comment's `replyOfPost` / `replyOfComment`); a person's `language` and `email` are one
`;`-joined cell; dates are epoch milliseconds. `ldbc_data.py` holds the one description of this mapping.

## Load it

With YANG-DB 0.19 or later and OpenSearch running (for example `docker/docker-compose-os.yml`), from the repository root:

```
python3 examples/ldbc/load_ldbc.py --reset          # SF0.1: downloads, then loads (needs the zstd program)
python3 examples/ldbc/load_ldbc.py --fixture        # the tiny generated sample, no download
python3 examples/ldbc/load_ldbc.py --data DIR       # an archive you unpacked yourself
python3 examples/ldbc/load_ldbc.py --sf 1           # larger scale factors are opt-in: they need a bigger cluster
```

It registers the ontology (`LdbcSnb.json`), creates the indices (`load/ontology/LdbcSnb/init`) and posts each file as CSV
in chunks. SF0.1 is about 328,000 entities and 1.5 million relationships (each stored as two documents). The SF0.1 row
counts below are counted from the files:

| Entity | Rows | Relationship | Rows |
|---|---:|---|---:|
| Person | 1,528 | KNOWS | 14,073 |
| Forum | 13,750 | HAS_CREATOR | 286,744 |
| Post | 135,701 | HAS_TAG | 290,118 |
| Comment | 151,043 | IS_LOCATED_IN | 296,227 |
| Tag | 16,080 | LIKES | 109,440 |
| TagClass | 71 | REPLY_OF | 151,043 |
| City / Country / Continent | 1,343 / 111 / 6 | HAS_MEMBER | 123,268 |
| Company / University | 1,575 / 6,380 | the other 8 kinds | under 150,000 each |

## The model

`LdbcSnb.json` is built from the mapping in `ldbc_data.py` (a test checks they agree). Differences from LDBC's schema, all
deliberate:

- LDBC's `Place` is three types (City, Country, Continent) and `Organisation` two (Company, University), split by the
  file's `type` column, so a pattern can say `(c:City)` as LDBC's Cypher does. `Message` is split into Post and Comment.
- `creationDate`, `birthday` and `joinDate` stay epoch milliseconds in a `long`, so `WHERE m.creationDate <= 1311164303096`
  is a number comparison; a person's `speaks` and `emails` are one `;`-joined string.
- Relationship ids name both ends with their types (`Person933_Tag59`), because LDBC reuses id numbers across types.
- KNOWS is stored once per friendship (as in the data); write it undirected, `-[:KNOWS]-`.

## The queries

`ldbc_queries.py` builds them (and the expected answer of each, from the loaded rows) for any data set: the fixture in the
e2e suite, SF0.1 on the [example page](https://yang-db.github.io/yang-db/examples/ldbc/). Each is **modelled on** an LDBC
Interactive read: the same traversal, written for what the engine runs today, with no `ORDER BY`, `LIMIT` or aggregation,
and with start values picked from the data instead of LDBC's substitution parameters.

| Id | Modelled on | What it does |
|---|---|---|
| L1 | IS 1 | a person and the city they live in |
| L2 | IS 2 | the posts a person wrote (LDBC orders by date and keeps ten) |
| L3 | IS 3 | friends of a person, `-[:KNOWS]-` |
| L4 | IS 5 | who wrote a comment |
| L5 | IS 6 | a post's forum, then the forum's moderator |
| L6 | IS 7 | replies to a post and their authors |
| L7 | IC 2 | friends' posts up to a date (a filter on the last node's `long` property) |
| L8 | IC 1 | friends within three hops with a first name: `[:KNOWS*1..3]`, one row per walk |
| L9 | IC 8 | replies to a person's posts and who wrote them (four hops, alternating direction) |
| L10 | IC 11 | friends within two hops who work in a country since before a year: `[:KNOWS*1..2]`, then fixed hops and a filter on `WORK_AT.workFrom` |
| L11 | IC 12 | the tag classes up to three levels below a class: `[:IS_SUBCLASS_OF*1..3]` |

Variable-length reads (F2.2, 0.19.0) return every path of the given length that uses no relationship twice, not the
shortest, so L8 differs from IC1, which keeps each friend once at the shortest distance. Not covered: IS4 (message content),
IC3, IC4, IC5, IC6, IC7, IC9, IC10, IC13, IC14 and the whole BI workload: they need ordering, aggregation or counting across
patterns, or shortest-path weights, which these queries leave out.

## Checking it

- `python3 -m unittest discover -s examples/ldbc -p 'test_ldbc.py'` runs offline: the ontology agrees with the mapping, the
  fixture is reproducible, the loader's calls and CSV bodies, and the expected answers (walks checked by hand on a triangle).
- `docker/e2e/ldbc_check.py` (also run by `doc_queries.py` in CI) loads the fixture into a real engine, checks the number of
  loaded entities of every type, then runs the eleven queries and compares each result with the answer computed from the
  fixture's files.
- The example page `docs/examples/ldbc/` is written by `gen_page_data.py` from an unpacked SF0.1 archive. Its answers are
  recorded (`recorded.js`, by `docker/e2e/record_example_pages.py --pages ldbc` on an engine with SF0.1 loaded) for ten of the
  eleven queries; L10 is not recorded, because the engine stops it on its default traversal budget on SF0.1.

## Not done

- Nothing was measured: no load time, query latency or comparison at any scale factor.
- SF1 and larger are supported by the loader but never run in this repository.
- LDBC's validation results and update streams are not used.
