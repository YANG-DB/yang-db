# ICIJ Offshore Leaks (showcase S6)

An investigation graph in the shape of the [ICIJ Offshore Leaks Database](https://offshoreleaks.icij.org/pages/database):
companies, the officers and intermediaries behind them, the addresses they are registered at, and links between records
judged to be the same. The queries show shared addresses and agents, a fuzzy name as the start of a search, and
variable-length paths (`[:SameCompanyAs*1..3]`, new in 0.19.0) through chains of same-company links, with the traversal
budgets on a company that has many of them.

```
(Officer|Intermediary)-[OfficerOf {link, status, startDate, endDate, sourceId}]->(Entity|Other)
(Intermediary)-[IntermediaryOf]->(Entity)
(Entity|Officer|Intermediary|Other)-[RegisteredAddress]->(Address)
(Other|Officer|Intermediary)-[ConnectedTo]->(Entity)
(Officer)-[SameNameAs]->(Officer)        (Entity)-[SameCompanyAs]->(Entity)
```

Entity types: `Officer`, `Entity` (an offshore company), `Intermediary`, `Address`, `Other`. The relationship names are
those of the `rel_type` column of ICIJ's `relationships.csv` (`officer_of` is `OfficerOf`, and so on). Link kinds the
ontology has no type for (`similar`, `underlying`, `same_as`, `same_id_as`, `probably_same_officer_as`, ...) are not loaded.

## The data is generated; the real database is not in this repository

**The data the page, the tests and the Docker e2e use is a generated stand-in: fictional names, companies and
addresses, in the shape of the ICIJ files. It is not ICIJ data**, and nothing computed from it says anything about a
real person or company.

Why: the database names real people and companies, and its licence asks for attribution and share-alike. The
repository carries a generator (`icij_data.py`, seed `20261223`) and a loader for the real files instead:

| File | What it is |
|---|---|
| `icij_data.py` | the generator: 539 companies, 348 officers, 25 intermediaries, 111 addresses, 12 other records and 1,966 links, with planted structures (`PLANTED`) |
| `icij_queries.py` | the 12 queries and their oracle: run it to print each query with its answer on the generated data |
| `ontology/Offshore.json` | the ontology; the engine generates the index layout from it (one index per type) |
| `load_icij.py` | loads the stand-in, or a slice of the real files (below), through the documented API |
| `page_data.py` | writes the example page's `docs/examples/icij/data.js` from the generator and the oracle |
| `test_icij.py` | offline tests: the generator, the oracle, the reader of ICIJ's CSV layout (on a fixture, no ICIJ data), the loader's requests, the page |

**Try it in the browser:** the [Offshore Leaks example page](https://yang-db.github.io/yang-db/examples/icij/) shows the
schema, the indices and the queries. Its results were recorded from a real engine on the generated data (the page says
so); connect your own engine to run and edit them.

### Licence and attribution

- The Offshore Leaks Database is published by the **International Consortium of Investigative Journalists (ICIJ)**. ICIJ
  licenses the database under the **Open Database Licence (ODbL)** and its contents under **Creative Commons
  Attribution-ShareAlike (CC BY-SA)**; see ICIJ's [terms of use](https://offshoreleaks.icij.org/terms-of-use). It
  contains real names; ICIJ's terms and the licences apply to anything you derive from it.
- This repository **does not contain the database or any extract of it**. `load_icij.py --download DIR` fetches ICIJ's
  bulk CSV file from ICIJ's own server into a folder you name, and prints the attribution line. Using it means
  accepting ICIJ's terms.
- If you publish a result, a page or a dataset made from the real data, credit ICIJ and the Offshore Leaks Database and
  keep the same licences (ODbL for a derived database, CC BY-SA for the content). The example page and this README carry
  that credit because they describe the data's shape; none of their numbers are from it.
- The stand-in's source column says `Generated A` and `Generated B`, never a real leak's name.

## Load it

With YANG-DB 0.19 or later and OpenSearch running (for example `docker/docker-compose-os.yml`), from the repository root:

```
python3 examples/icij/load_icij.py --reset
```

`--csv-dir out` also writes the CSV files; `--no-load` only generates. `--seed` gives other background data, for which
the answers below no longer hold (the planted structures stay, the background around them changes).

**A slice of the real database** (about 73 MB to download, about 2 million nodes and 3.3 million links in all, so
load a slice):

```
python3 examples/icij/load_icij.py --download /tmp/icij --jurisdiction SAM --limit 300 --reset
python3 examples/icij/load_icij.py --from-icij /tmp/icij --jurisdiction SAM --limit 300 --reset   # files already there
```

A slice is the first `--limit` companies of one jurisdiction code (the `jurisdiction` column of `nodes-entities.csv`),
the records linked to them, and the links among those. Dates are written `23-MAR-2006` in ICIJ's files and loaded as
`2006-03-23`; blank ones stay blank. The queries' ids (`O-ALDER` and so on) exist only in the stand-in, so on a slice
use the queries' shapes with ids from your data. **The reader and loader were run once on the real files (a slice of 300
Samoa companies: 300 companies, 524 officers, 99 intermediaries, 6 addresses, 727 `OfficerOf`, 300 `IntermediaryOf` and
10 `RegisteredAddress` links), and the engine accepted it.** The queries' results on a slice were not recorded or
checked against an oracle, and the engine was not measured on the full database.

## The planted structures

| Structure | Where | What a query should find |
|---|---|---|
| a person behind companies in three jurisdictions | `O-ALDER` (Alder Voss): `E-ORION` (BVI), `E-NIMBUS` (Panama), `E-TERN` (Samoa) | three companies |
| an agent serving several of them | `I-HARBOUR` serves `E-ORION`, `E-NIMBUS` and 22 other companies | eight clients in Panama; the agent behind two of her companies |
| copies of one company | `E-ORION` to `E-ORION-2` to `E-ORION-3` to `E-ORION-4`, a branch `E-ORION-3B`, a triangle with `E-ORION-2B` | ten paths within three links |
| one leak's links | the `E-ORION-3` to `E-ORION-4` link has source `Generated B`, the others `Generated A` | seven paths from `Generated A` links only, in one direction |
| names spelled alike | `Alder Voss`, `Alda Vos`, `Mira Vosse`, `Karl Boss` (within one edit of `voss`); `Anna Fosse`, `Jan Vossen` (two) | four officers for the fuzzy start |
| officer records that may be one person | `O-ALDER` to `O-ALDER-2` to `O-ALDER-3` to `O-ALDER-4`, a branch `O-ALDER-2B` | four paths within three links |
| a registered-agent address | `AD-MASS`, shared by thirty companies including `E-ORION` | thirty companies |
| officers across jurisdictions | `O-CROSS-1` to `O-CROSS-6`, each behind a BVI and a Panama company (the background adds more) | the officers of S6 |
| a nominee company | `E-HUB` with 150 same-company links, and three more links on each neighbour | the high-degree start for the budgets |

## What it answers

The Docker e2e suite (`icij_check` in `docker/e2e/doc_queries.py`) runs these on every pull request and compares each
with the oracle: fixed patterns as distinct ids per type and distinct relationships, variable-length ones row for row
(each path's links in walk order). The answers are those of the generated data (`python3 icij_queries.py`).

| | Question | Cypher | Answer |
|---|---|---|---|
| S1 | The companies one person stands behind | `MATCH (o:Officer {id: 'O-ALDER'})-[r:OfficerOf]->(e:Entity) RETURN *` | 1 officer, 3 companies |
| S2 | An agent's clients in one jurisdiction | `MATCH (i:Intermediary {id: 'I-HARBOUR'})-[r:IntermediaryOf]->(e:Entity {jurisdiction: 'PAN'}) RETURN *` | 8 companies |
| S3 | Companies at the same address | `MATCH (e:Entity {id: 'E-ORION'})-[a:RegisteredAddress]->(ad:Address)<-[b:RegisteredAddress]-(o:Entity) RETURN *` | 1 address, 30 companies |
| S4 | Other officers of her companies | `MATCH (o:Officer {id: 'O-ALDER'})-[a:OfficerOf]->(e:Entity)<-[b:OfficerOf]-(p:Officer) RETURN *` | 3 officers, 3 companies |
| S5 | The agent behind her companies | `MATCH (o:Officer {id: 'O-ALDER'})-[a:OfficerOf]->(e:Entity)<-[b:IntermediaryOf]-(i:Intermediary) RETURN *` | 1 agent, 2 companies |
| S6 | Behind a BVI and a Panama company | `MATCH (e1:Entity {jurisdiction: 'BVI'})<-[a:OfficerOf]-(o:Officer)-[b:OfficerOf]->(e2:Entity {jurisdiction: 'PAN'}) RETURN *` | 42 officers, 76 companies |
| S7 | A fuzzy name as the start | `MATCH (o:Officer)-[r:OfficerOf]->(e:Entity) WHERE search.fuzzy(o.name, 'voss') RETURN *` | 4 officers, 9 companies |
| S8 | Related companies within 3 links | `MATCH (e:Entity {id: 'E-ORION'})-[:SameCompanyAs*1..3]-(f:Entity) RETURN *` | 10 paths |
| S9 | A directed chain from one leak | `MATCH (e:Entity {id: 'E-ORION'})-[:SameCompanyAs*1..4 {sourceId: 'Generated A'}]->(f:Entity) RETURN *` | 7 paths |
| S10 | Officer records that may be one person | `MATCH (o:Officer {id: 'O-ALDER'})-[:SameNameAs*1..3]-(p:Officer) RETURN *` | 4 paths |
| S11 | Her companies, then their copies | `MATCH (o:Officer {id: 'O-ALDER'})-[r:OfficerOf]->(e:Entity)-[:SameCompanyAs*1..2]-(f:Entity) RETURN *` | 5 paths |
| S12 | Two links from the nominee company | `MATCH (h:Entity {id: 'E-HUB'})-[:SameCompanyAs*1..2]-(x:Entity) RETURN *` | 1,050 paths (150 + 900) |

The fuzzy answer is computed without OpenSearch: `icij_queries.py` applies OpenSearch's fuzzy rule (Fuzziness AUTO: for a
four-letter term one edit, where an edit is an insert, delete, change or swap of neighbours) to every word of each name.

## Traversal budgets on the nominee company

| Request | Answer |
|---|---|
| S12 with `"budget": {"maxPaths": 400}` | HTTP 422 naming `maxPaths=400`: the second level holds 900 paths |
| S12 with `{"maxPaths": 400, "onBreach": "truncate"}` | HTTP 201, part of the paths (none twice, all real), `truncated.budget = "maxPaths"` |
| `MATCH (h:Entity {id: 'E-HUB'})-[:SameCompanyAs*1..4]-(x:Entity) RETURN *` | HTTP 422 naming `maxPaths=100000`, the engine's default: the fourth level holds 164,824 paths (150, 900 and 5,832 before it) |
| `[:SameCompanyAs*1..6]` | HTTP 400: `is over the engine maximum 5 (query.variableLength.maxHops)` |

The path counts are computed from the generated data. The engine's time and memory on these queries are not measured.

## Limits

- **One variable-length relationship type per `MATCH`.** "Everyone within three steps of this officer through shared
  companies" alternates `OfficerOf` in both directions and cannot be one `*1..3`; S4 and S11 ask the fixed-depth and the
  same-type forms.
- **Anchored starts.** A path needs a node with a label and a filter (an id, a property, or one start of a fixed hop).
  A fuzzy start of a variable-length path itself is not checked here (S7 uses the fuzzy start on a fixed hop).
- **A window on every hop is an equality.** `{sourceId: '…'}` holds on every link of the path (S9).
- **No `length(p)` or `RETURN r` for the variable-length relationship**; the `projection`, `subgraph` and `neighbourhood`
  cursors refuse a variable-length query (HTTP 400).
- **The full database.** Time and memory on its 2 million nodes were not measured; load a slice.
