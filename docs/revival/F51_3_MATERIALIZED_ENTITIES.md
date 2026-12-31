# F51.3: Materialized entities (design note and first slice)

Status: **the engine builds, refreshes and drops them on request, 2026-12-31** (decisions 1 to 6 below; a schedule and
direct relationships are not built). How to use it: [IndexProvider.md](../info/components/IndexProvider.md#materialized-entities).
Roadmap: [F51.3](ROADMAP.md). Before it: [F51.1 Filter entities](F51_1_FILTER_ENTITIES.md). Related:
[materialized graph views (F38)](MATERIALIZED_GRAPH_VIEWS.md). Nothing here is measured: no storage, build time or latency.

**In short:** an OpenSearch index transform keeps a business entity as an index, and the engine queries that index like any
other type. The first slice showed this with a script and no engine code; in the second the engine creates and runs the
transform itself, from a block in the index provider.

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

## 2. How it is declared

As an `Event` entity with a `materialized` block (source, filter, key, id, numbers), described in IndexProvider.md. From it the
engine makes three things, and nothing else holds state:

- the index, with explicit field types. Its mapping's `_meta.yangdb` has the ontology, the entity and the definition it was built
  from, so a drop or refresh recognizes an index that isn't its own, or a changed definition;
- the ingest pipeline `yangdb-<index>` (the index's default), one script that applies the rules of the table below;
- the transform `yangdb-<index>`, which runs once per call.

### If you run the transform yourself

[examples/flights/materialized](https://github.com/YANG-DB/yang-db/tree/main/examples/flights/materialized) has both ways: the
index provider's blocks, and for each entity a file with the transform, index and pipeline that `materialize.py` creates.

**The id.** `Event` needs one field that holds the id (`idField`). With one key, that is the key (`carrier`). With more,
the pipeline joins them: `shift:{carrier}:{start}`. The id depends on the key only, so it survives refreshes and rebuilds.

**Rules for the OpenSearch part.** The engine follows all of them, the example all but the last:

| Rule | Why |
|---|---|
| Select only documents that have every key field (`exists` in `data_selection_query`) | a transform also makes a group for "no value", which would become an entity with a broken id |
| Remove `_doc_count` in the pipeline | the transform writes it, and OpenSearch's aggregations then count that document as many. Cypher's `count` is right either way; the values a neighbourhood cursor (F29) counts would not be |
| Convert counts and whole sums in the pipeline | the transform writes decimals (`56.0`), and the engine returns what is stored |
| Name one source index, not an alias or a pattern, to keep a first or last date | from the plugin's source (2.19 branch), not tried: it finds date fields by the index's own name, else it writes the date as a decimal |
| Create the target index first, with its field types | dates are written as numbers, and an index made by the transform would guess the types |
| Join string keys with a character none of them contains | `a:b` + `c` and `a` + `b:c` would be the same id |
| With two or more text keys, set the document's `_id` in the pipeline too (the engine does; the example's keys have no `:`) | the transform's own `_id` is a hash of the keys joined by `:`, so those two would overwrite each other |

## 3. How it is built and refreshed

By the four calls of IndexProvider.md, or by `materialize.py build | refresh | drop` with OpenSearch's own API.

**A refresh deletes the transform and creates it again**, under the same name, instead of OpenSearch's `_start`. From the plugin's
source (2.19 branch): a run that failed half-way records the last key it read, and `_start` goes on from there, so the
entities before it would keep their old values under a "finished". The documents' ids depend on the key only, so they are still updated in place. The price is one small leftover record per run in OpenSearch's own
`.opendistro-ism-config` index: the plugin doesn't delete a transform's run record with it.

| Case | What happens |
|---|---|
| New or changed source documents | visible after the next run. Entities are updated in place, under the same id |
| An entity whose documents are all gone | **stays** after a refresh. Only a rebuild (drop, build) removes it |
| A source document whose entity isn't built yet | the document is found, but a hop to the entity returns no row: `(f:Flight)-[:OperatedBy]->(c:Carrier)` leaves the flight out |
| A changed definition | OpenSearch refuses to change a transform's key, numbers, filter or indices: rebuild |

So **mixing raw and materialized types in one query can lose rows** between two runs, and nothing in the answer says so.
A `Derived` entity (F21) has no such gap, but also no computed numbers. During a rebuild the entities are missing.

**A run can't be broken off.** `_stop` doesn't end the run under way (2.19 source), and deleting the transform or the index
then would leave a lock (30 minutes by default) and a bare index created by the run (2.19 source). So a drop is refused until the end. Don't
`_stop` the engine's transforms by hand: the status is then `stopped`, and a drop can't know that a run is still under way.

**Continuous transforms** (OpenSearch re-runs them and recomputes changed groups) are not used in this slice. From the
plugin's source (index-management, 2.19 branch), not tried here: a run looks for *added or changed* documents, so
deletions stay unseen there too, and a date window with a `format` fails.

## 4. What is refused, and what can't be built

- **Refused by the engine:** an unknown mapping kind, such as `"mapping": "Materialized"`; `idTemplate` outside the block;
  what IndexProvider.md lists. As a key: a decimal, a boolean, `text`, an `ip` and anything inside `nested` documents.
- **Not by a transform:**
  - An entity from two indices, or from a parent and a child document. `calls` between services needs that join, unless
    each span names both services.
  - A time window over a `date_nanos` field (from the plugin's source): it accepts `date` only. OpenTelemetry's
    `startTime` is `date_nanos`, so a Service can be built from spans as they are, but not a Service per hour.
- **Not by the engine:**
  - A relationship document with two foreign ids, `(Airport)-[:Route]->(Airport)`, without an entity between them.
- **Not checked:** what a transform costs the cluster; transforms on a managed domain with the engine's role.

## 5. Tests

- **Docker e2e:** `materialized_entities_check` in `doc_queries.py` checks the three entities from the 200-flight fixture on a
  real OpenSearch, with expected values computed from the fixture: ids, every computed property, conditions, hops between
  materialized entities and to raw flights, counts, and each row of the table in section 3 except the changed definition. It runs twice,
  once with `materialize.py` and once with the engine as the builder. `docker/e2e/materialized_entities.py` adds the
  refusals, values that are missing, a changed definition, and the rebuild behind an alias.
- **Java:** `MaterializedDefinitionTest` (the block's rules), `MaterializedEntitiesTest` (what the engine asks of OpenSearch, against
  a stub), `MaterializedRoutesTest`, `RestCallActionTest`, and `FlightSummariesSchemaTest` (the example's mapping).
- The embedded OpenSearch of the Java tests has no transform plugin, so only the Docker suite can run one.

## 6. Decisions

Items 1 to 6 were approved by the owner on 2026-12-31 and are built as written here.

1. **Who creates and runs the transform?** The engine, on request only, and off by default (`fuse.materialized.enabled`): it
   needs permission to manage transforms and to write the target index.
2. **Where is the definition written?** In a block on the `Event` entity, named `materialized`, with the filter under F51.1's
   rules. Queries don't change, and an older engine can still read the index.
3. **The id.** The reserved `idTemplate` is allowed inside the block, and a build whose text keys contain the separator is refused.
4. **The API.** Four admin calls (build, refresh, status, drop) next to the index provider's routes. Registering starts nothing.
5. **Refresh.** On request; a schedule may come later. For deletions: a rebuild into a new index and an alias swap, done by the
   operator, for which [Q129](KNOWN_ISSUES.md) was fixed.
6. **Does an answer say how old it is?** The query's profile has the time of the last run.
7. **Direct relationships** (`(Airport)-[:Route]->(Airport)`) need a new relationship kind: open, *recommended as its own item,*
   shared with F38's edge indices.
