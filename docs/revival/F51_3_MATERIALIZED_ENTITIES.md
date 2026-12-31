# F51.3: Materialized entities (design note and first slice)

Status: **first slice built, 2026-12-31; the engine-managed part waits for the owner's decisions** (last section).
Roadmap: [F51.3](ROADMAP.md). Before it: [F51.1 Filter entities](F51_1_FILTER_ENTITIES.md). Related:
[materialized graph views (F38)](MATERIALIZED_GRAPH_VIEWS.md). Nothing here is measured: no storage, build time or latency.

**In short:** an OpenSearch index transform can keep a business entity as an index, and the engine can already query that
index like any other type. No engine code was needed. What is missing is the part where the *engine* creates and runs the
transform, and that needs decisions about the file format, the API and refreshes.

## 1. What a materialized entity is

A business entity that no single document describes, computed from many documents of one index: **one document per
distinct key**, plus numbers computed over the documents that share the key.

| Entity | Key | Computed | In this slice |
|---|---|---|---|
| Service | `serviceName` of the spans | spans, total duration | the same shape as `Carrier` |
| Session | user and a time window | events, last event | the same shape as `Shift` |
| `Carrier` | the flights' carrier | flights, minutes of delay, average price | yes |
| `Shift` | carrier and a 6-hour window | flights, minutes of delay, last flight | yes |
| `Route` | origin and destination | flights, average price | yes |

- **A window is a fixed slice of the clock.** A "session" that ends after 30 idle minutes is something else: a transform
  can't build it.
- **A relationship** comes from the key: a shift's document names its carrier, so `(Shift)-[:ShiftOf]->(Carrier)` is a
  `Field` relationship. A relationship between two other entities is an entity with two of them:
  `(Airport)<-[:RouteFrom]-(Route)-[:RouteTo]->(Airport)`.

## 2. How it is declared today

Three parts, all in [examples/flights/materialized](https://github.com/YANG-DB/yang-db/tree/main/examples/flights/materialized):

1. **OpenSearch** (one file per entity): the transform (`groups` are the key, `aggregations` the numbers), the target
   index with its field types, and an ingest pipeline that writes the id.
2. **The ontology** lists the entity and its properties like any other.
3. **The index provider** maps the target index with the kinds of F21: `Event` for the entity, `Field` for its
   relationships. No new key and no new kind.

**The id.** `Event` needs one field that holds the id (`idField`). With one key, that is the key (`carrier`). With more,
the pipeline joins them: `shift:{carrier}:{start}`. The id depends on the key only, so it survives refreshes and rebuilds.

**Rules for the OpenSearch part.** The example follows all of them:

| Rule | Why |
|---|---|
| Select only documents that have every key field (`exists` in `data_selection_query`) | a transform also makes a group for "no value", which would become an entity with a broken id |
| Remove `_doc_count` in the pipeline | the transform writes it, and OpenSearch's aggregations then count that document as many. Cypher's `count` is right either way; the values a neighbourhood cursor (F29) counts would not be |
| Convert counts and whole sums in the pipeline | the transform writes decimals (`56.0`), and the engine returns what is stored |
| Name one source index, not an alias or a pattern, to keep a first or last date | from the plugin's source (2.19 branch), not tried: it finds date fields by the index's own name, else it writes the date as a decimal |
| Create the target index first, with its field types | dates are written as numbers, and an index made by the transform would guess the types |
| Join string keys with a character none of them contains | `a:b` + `c` and `a` + `b:c` would be the same id |

## 3. How it is built and refreshed

`materialize.py build | refresh | drop` does it with OpenSearch's own API. The engine takes no part.

| Case | What happens |
|---|---|
| New or changed source documents | visible after the next run. Entities are updated in place, under the same id |
| An entity whose documents are all gone | **stays** after a refresh. Only a rebuild (drop, build) removes it |
| A source document whose entity isn't built yet | the document is found, but a hop to the entity returns no row: `(f:Flight)-[:OperatedBy]->(c:Carrier)` leaves the flight out |
| A changed definition | OpenSearch refuses to change a transform's key, numbers, filter or indices: rebuild |

So **mixing raw and materialized types in one query can lose rows** between two runs, and nothing in the answer says so.
A `Derived` entity (F21) has no such gap, but also no computed numbers. During a rebuild the entities are missing.

**Continuous transforms** (OpenSearch re-runs them and recomputes changed groups) are not used in this slice. From the
plugin's source (index-management, 2.19 branch), not tried here: a run looks for *added or changed* documents, so
deletions stay unseen there too, and a date window with a `format` fails.

## 4. What is refused, and what can't be built

- **Refused by the engine already:** an unknown mapping kind, such as `"mapping": "Materialized"`; `query` and `of`
  outside a `Filter` entity; `idTemplate` anywhere (reserved in F51.1 for this).
- **Not by a transform:**
  - An entity from two indices, or from a parent and a child document. `calls` between services needs that join, unless
    each span names both services.
  - A time window over a `date_nanos` field (from the plugin's source): it accepts `date` only. OpenTelemetry's
    `startTime` is `date_nanos`, so a Service can be built from spans as they are, but not a Service per hour.
- **Not by the engine:**
  - A relationship document with two foreign ids, `(Airport)-[:Route]->(Airport)`, without an entity between them.
  - An untyped pattern (`(n)`) when an entity is mapped by an alias or a pattern
    ([Q129](KNOWN_ISSUES.md)). Swapping an alias after a rebuild needs that fixed first.
- **Not checked:** what a transform costs the cluster; transforms on a managed domain with the engine's role.

## 5. Tests

- **Docker e2e** (`materialized_entities_check` in `doc_queries.py`): the three entities from the 200-flight fixture on a
  real OpenSearch, with expected values computed from the fixture. Ids, every computed property, conditions, hops between
  materialized entities and to raw flights, counts, and each row of the table in section 3 except the changed definition.
- **Java:** `FlightSummariesSchemaTest` (the example's mapping), and a test in `VertexLabelResolutionTest` that records Q129.
- The embedded OpenSearch of the Java tests has no transform plugin, so only the Docker suite can run one.

## 6. Decisions for the owner

Nothing below is built. Each has a recommendation.

1. **Who creates and runs the transform?** The operator, as now, or the engine. *Recommended: the engine, on request
   only.* The roadmap says the engine manages it. It needs permission to manage transforms and to write the target
   index, so it should be off by default.
2. **Where is the definition written?** *Recommended: a block on the `Event` entity in the index provider* (source,
   filter, key, numbers), with the filter under F51.1's rules. Queries don't change, and an older engine can still read
   the index. The alternative, a new kind `Materialized`, is refused by older engines. The block's name is open.
3. **The id.** *Recommended: allow the reserved `idTemplate` here* (`shift:{carrier}:{start}`), and refuse a build
   whose string keys contain the separator.
4. **The API.** *Recommended: four admin calls* (build, refresh, status, drop) next to the index provider's routes, and
   nothing at registration: registering a mapping should never start work on the cluster.
5. **Refresh.** *Recommended: on request first; a schedule later.* For deletions: a full rebuild into a new index and an
   alias swap, which needs Q129. Until then, the stale entities of section 3 stay documented.
6. **Does an answer say how old it is?** *Recommended: yes,* the time of the last run in the query's profile first.
7. **Direct relationships** (`(Airport)-[:Route]->(Airport)`) need a new relationship kind. *Recommended: its own item,*
   shared with F38's edge indices.

**Next slice, if 1 to 4 are accepted:** the definition block with its checks, and the four calls. Refresh by swap follows
Q129.
