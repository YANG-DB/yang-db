> **Start here:** the [architecture tutorial](../../../docs/tutorial/architecture/README.md) explains every module and follows one query through all its translations, using the current code. This page is older background material.

## Index Provider Explained
Index Provider purpose is to define a low level schematic structure for the underlying physical store

The store will implement the index provider instructions according to its store architecture and capabilities

## OpenSearch Store
The default index store we provide with YangDB is the OpenSearch database (2.19; earlier versions used Elasticsearch). OpenSearch is a Index store with the capability
to elastic expand its cluster according to dynamic needs. 

### Indexing Policy
OpenSearch offers the index data structure as its main indexing facility that represents a document class (in general
this is a virtual concept which has diverse meaning over the years; OpenSearch 2.x has no mapping types, so each index holds one kind of document - see the (Elasticsearch-era) documentation
 - https://www.elastic.co/blog/index-vs-type
 - https://www.elastic.co/guide/en/elasticsearch/reference/6.0/removal-of-types.html 
 - https://medium.com/@mena.meseha/understand-the-parent-child-relationship-in-elasticsearch-3c9a5a57f202)
 
 
We can clearly define the notion of entity that is coupled with the notion of an index, this notion can be expanded using
the different tools available on YangDb such as: 
 - Inheritance - Type that inherits fields from a parent Type
 - Redundancy  - Type that contains redundant fields from other index (mostly a relation index)
 - Embedding   - Type that holds an embedded type (single instance) that appear as a property field inside the entity
 - Nested      - Type that holds a nested type (possible for list of nexted elements) that appear as a property field/s inside the entity
 - Unified     - Type that is only used as a logical reference but all its storage is done inside a single unified index
 - Partition   - Type that is partitioned according to some field (mostly time based) and is storde acros multiple partitions indices
 
 These Abilities allow the diversity and ability to reflect different capabilities and logical complexities inside the relativly simple
 schematic structure of OpenSearch so that all the functional and non-functional requeirments will be fulfilled. 
 
 -------------

 ### Entities & Relations
 YangDB logical ontology allows the definition of three different categories:
  - entities
  - relationships
  - enumerations
  
  #### Entities  
  Entities are a logical structure that represents an entity with its attributes. An entity may hold primitive data types such as
  integer fields, date fields, text fields and so...
  
  
  Entity also may contain enumerated dictionary or even a subtype entity which is embedded inside the entity structure.
  
  Example entity:
    
      Person: {
             id:  string
             name: string
             age:  int
             birth: date
             location: geo
             status: bool
             gender: gender_enum
             profession: Profession
           }
     
     Profession: {
            name: string
            description: text
            since: date 
        }
        
We can observe that Person has both simple primitive fields such as string, date, int but also complex fields such as the 
gender enumeration, the propession type fields and the geo location struct.

An Entity can also inherit from a parent entity and will contain the parent attributes in addition to its own attributes

Attributes with the same name will be overidden by the lower hirarchy.
   
   Example Student entity with additional fields:
     
     Student:: Person {
        university: string
        academicFields: string
        started:  date
        avg: float
     }             

-------------

### Schema Store
The OpenSearch index provider offers the next possibilities to store Person / Student entities : 
  
#### Entities  
##### Static  
  Direct mapping of the entity type to a single index     
   
   
       {
           "type": "Person",
           "partition": "static",  => shcematic mapping type
           "mapping": "Index",      
           "props": {
             "values": ["person"]  => this is the name of the physical OpenSearch index
           },
           "nested": [
             {
               "type": "Profession",  => this is the inner type belonging to the person entity
               "mapping": "child",    => inner type store as an embedded entity (other option in nested) 
               "partition": "nested",
               "props": {
                 "values": ["profession"]   => this is the name of the physical OpenSearch index
               }
             }
           ]
         }             
  
  ##### Partitioned 
  Mapping of the entity type to a multiple indices where each index is called after some partitioned based field
  
         {
           "type": "Person",    => this is the logical entity type
           "partition": "time", => this is the partitioning type of the index
           "mapping":"Index",
           "props": {
             "partition.field": "birth", => the partitioned field
             "prefix": "idx_person",     => the inedx common name
             "index.format": "idx_person_%s", => the incremental index naming pattern
             "date.format": "yyyy",           => the date format for the naming pattern (yyyy = calendar year; YYYY is week-year)
             "values": ["1900", "1950", "2000","2050"] => the indices incremental time buckets
           }
         }

  ###### Time buckets
  Each entry in `values` names one index (`index.format` applied to the value) and is the **inclusive upper bound**
  of its bucket; the first bucket is open below. A document's partition field is formatted with `date.format` (in UTC)
  and compared to the values **numerically** (digit group by digit group, so `500` < `1000`). With the example above:

  | partition field (year) | index            |
  |------------------------|------------------|
  | up to 1900             | `idx_person_1900` |
  | 1901 – 1950            | `idx_person_1950` |
  | 1951 – 2000            | `idx_person_2000` |
  | 2001 – 2050            | `idx_person_2050` |
  | after 2050             | load failure      |

  - Loading: a document whose partition field is after the last value, or missing, is reported as a failed item of the
    load response - it is never written to a fallback index. Add a larger value to cover later dates.
  - Querying: a filter on the partition field searches only the buckets that can hold matches -
    `=` the covering bucket, `>`/`>=` the covering bucket and all later ones, `<`/`<=` the covering bucket and all
    earlier ones; `!=` and filters without the partition field search all buckets.

  ##### Unified 
  Mapping the entity type to a universal single index containing all the schematic structure
  
    {
      "type": "Person",
      "partition": "unified", => shcematic mapping type
      "mapping": "Index",
      "props": {
        "values": ["ontology"] => the unified index name
      },
      "nested": [
        {
          "type": "Profession",
          "mapping": "child",
          "partition": "nested",
          "props": {
            "values": ["ontology"]
          }
        }
      ]
    }

  ##### Nested 
  Mapping the entity (sub)type to an index containing as an embedded/nested document 
  
  In our example the Profession is the nested entity here ...
  
    {
      "type": "Person",
      "partition": "unified", => shcematic mapping type
      "mapping": "Index",
      "props": {
        "values": ["ontology"] => the unified index name
      },
      "nested": [
        {
          "type": "Profession",
          "mapping": "child", => "child" represents nested and "embedded" represents embedding the document insde the index
          "partition": "nested",
          "props": {
            "values": ["ontology"]
          }
        }
      ]
    }

-------------

  #### Relationships  
  Entities are a logical structure that represents a relationship between two entity with its attributes. A relationship may hold primitive data types such as
  integer fields, date fields, text fields and so...
  
  ##### Redundancy
  Redundancy is the ability to store redundant data on the relationship element that represents the information residing on the side(s) of the relation.
  
  Example:
  Call relationship type (between the person entity) 
     SideA - is the left Side of the relationship - a Person in our case
     SideB - is the right Side of the relationship - a Person in our case
  
      {
        "type": "Call",
        "partition": "time", 
        "mapping":"Index",
        "symmetric":true,
        "redundant": [  => this section states which fields of the related entities are stored on the relation itself
          {
            "side":["entityA","entityB"], => indicate the side that the fields are taken from
            "redundant_name": "name",     => the field redundant name - in the relation index 
            "name": "name",               => the field original name - in the entity index
            "type": "string"              => the field type
          },
          {
            "side":["entityA","entityB"],
            "redundant_name": "color",
            "name": "color",
            "type": "string"
          }
        ],
        "props": {
          "partition.field": "date",
          "prefix": "idx_call",
          "index.format": "idx_call_%s",
          "date.format": "yyyy",
          "values": ["2001", "2002", "2003","2004"]
        }
      },

  **How the fields get filled** (since 0.13.0, KNOWN_ISSUES Q32): when the CSV loader writes a relationship, a
  redundant field comes from the row's `entityA.<redundant_name>` / `entityB.<redundant_name>` column if the CSV has
  one, and otherwise from the side entity's stored document (field `name`). So **load the entities before their
  relationships**: a relationship whose entity isn't stored yet (or doesn't exist) gets its id and type only. If the
  entity can't be read (a shard is down, for example), the row fails and the load's answer lists it (since 0.23.0,
  KNOWN_ISSUES Q112). Up to 0.12.0 the fields were filled from CSV columns only, so relationships loaded from id-only CSVs (the Dragons tutorial
  data) had none, and a filter the planner moved onto them matched nothing.

  **Map a redundant field the same way as its original. This is your responsibility as the mapping's author.** When
  a query filters the target of a hop (`MATCH (p:Person)-[:Own]->(d:Dragon) WHERE d.name …`), the planner may
  answer that filter from the relationship's copy (`entityB.name` in the `own` index) instead of reading the `dragon`
  index. It assumes the copy is searchable in the same way as the original, and it doesn't check:
  - **String operators and equality** (`=`, `IN`, `CONTAINS`, `STARTS WITH`, `ENDS WITH`, `=~`) run on the
    keyword sub-field (`entityB.name.keyword`) when the original has one. Give the copy a keyword sub-field too.
  - **Full-text filters** (V1 `match`, `match_phrase`, `query_string`, `fuzzy`; Cypher `search.*` from F34.2) run on
    the analysed field. Give the copy the same field type and analyzer as the original. If the original is `text`
    with the `english` analyzer and the copy is a plain `keyword`, `match 'dragons'` finds the dragon in its own
    index but not through the copy.
  - **The same values:** the copy holds what the entity held when the relationship was written. If entities change
    later, rewrite their relationships, or don't declare the field as redundant.

  A copy that is mapped differently doesn't cause an error. It gives different answers depending on which end the
  planner starts from. The Dragons mapping (`text` with a `keyword` sub-field, on both the entity and the copy) is
  the layout to follow. The e2e suite checks it (`text_filter_check`, `redundant_fields_check`).

-------------
 
 ### API
 The index provider json structure is usaged to create a coresponding schema structure (template)
 
 The index provider is read at startup from the configured directory (`fuse.index_provider_dir`, e.g.
 `distribution/resources/assembly/Dragons/indexProvider/DragonsIndexProvider.conf`); the loaded schema can be viewed with
 `[GET] http://localhost:8888/fuse/catalog/schema/:id`.
 
 On YangDb we will call the next API that will generate the coresponding Index templates
  
  Call the next API: 
  
    Create the schematic mapping (index templates) for the schema: 
    
      [GET] http://localhost:8888/fuse/load/ontology/:id/mapping
            id => ontology Name
             

    Create the schematic indices for the schema: 

      [GET] http://localhost:8888/fuse/load/ontology/:id/indices
            id => ontology Name

    Or both at once (templates and indices; this is the usual first step):

      [GET] http://localhost:8888/fuse/load/ontology/:id/init
            id => ontology Name
             
 **For additional API - see swagger reference**

## Where a provider is kept

At startup the engine reads every `*.conf` file of its `indexProvider` directory (`fuse.index_provider_dir`), except
hidden ones. The `"ontology"` inside a file says which ontology it is for, not the file name; when two files name the
same ontology, the last by file name wins.

A provider sent to the API (`POST /fuse/catalog/indexProvider` or `POST /fuse/mapping/register`) takes effect at once and,
since 0.21, is also written to that directory. It replaces the file its ontology was read from, or creates
`<ontology>IndexProvider.conf`. So a restart of the same container has it again (before 0.21 the ontology came back
without its provider, and queries found no rows). An ontology without its provider is searched in one index per type,
named after the type in lower case; since 0.21 a query answers 400 and says so when that index does not exist.

- **The directory is on the engine's own disk.** A new container, a replaced ECS task or a second engine does not have
  the posted provider. New or multiple tasks still need baked files or a later shared store: see
  [Build the engine image](../../deploy/aws.md#step-3-build-the-engine-image).
- **The ontology's name must work as a file name** when it needs a new file: one with `/` or `\`, one that starts with
  `.` and an empty one are refused with 400.
- **A provider that can't be written** (a read-only or full disk, or a `.conf` file that is itself a mount: mount the
  directory instead) is not registered, and the request fails with 500.
- **A file the engine can't read stops startup**, with the file or the rule in the log: broken JSON, an unknown
  `mapping`, or a `minEngineVersion` above the engine's. Before starting an older engine on the same directory, remove
  the providers it is too old for.

## Existing indices: Event, Derived and Field (since 0.12.0)

Everything above describes indices written by YANG-DB's own loaders, which carry a `type` field and duplicate each
relationship as `entityA` / `entityB` / `direction` documents. Most indices people already have look different. A
log, trace or flight index holds one document per event, with the things the event connects stored inline. Three
mapping kinds let YANG-DB query such an index **as it is**, with no reindexing:

| `mapping` | On | Meaning |
|---|---|---|
| `Event` | entity | One vertex per document of an existing index (`props.values`). The documents need no `type` field. `idField` names the field that holds the vertex id; every document must have it. `fields` maps ontology property names to differently named document fields. |
| `Derived` | entity | No documents of its own. It exists as the target of `Field` relationships: its id is read from their `targetIdField`, and its properties from their `entityB` redundant fields. |
| `Field` | relation | Stored once, in the document of the pair's source entity (`eTypeA`), with the target's id in `targetIdField`. It can be followed from either end. |

None of them writes templates or creates indices. `GET /fuse/load/ontology/{id}/init` leaves the index alone.

Example: the OpenSearch Dashboards flight sample (one document per flight, airports inline), read in the index
"Add sample data" creates. The ontology uses the same names as the reshaped [Flights](https://github.com/YANG-DB/yang-db/blob/main/examples/flights/ontology/Flights.json)
ontology, so the same Cypher runs on both layouts and returns the same rows; `fields` maps those names onto the
sample's. Abridged from [examples/flights/event](https://github.com/YANG-DB/yang-db/tree/main/examples/flights/event):

```json
{
  "ontology": "FlightEvents",
  "entities": [
    {"type": "Flight", "partition": "static", "mapping": "Event", "idField": "FlightNum",
     "props": {"values": ["opensearch_dashboards_sample_data_flights"]},
     "fields": {"flightNum": "FlightNum", "price": "AvgTicketPrice", "delayMin": "FlightDelayMin",
                "delayType": "FlightDelayType", "cancelled": "Cancelled", "originWeather": "OriginWeather"}},
    {"type": "Airport", "partition": "static", "mapping": "Derived", "props": {"values": []}},
    {"type": "Carrier", "partition": "static", "mapping": "Derived", "props": {"values": []}}
  ],
  "relations": [
    {"type": "DepartsFrom", "partition": "static", "mapping": "Field", "targetIdField": "OriginAirportID",
     "props": {"values": ["opensearch_dashboards_sample_data_flights"]},
     "redundant": [{"side": ["entityB"], "name": "name", "redundant_name": "Origin", "type": "string"},
                   {"side": ["entityB"], "name": "city", "redundant_name": "OriginCityName", "type": "string"},
                   {"side": ["entityB"], "name": "country", "redundant_name": "OriginCountry", "type": "string"}]},
    {"type": "OperatedBy", "partition": "static", "mapping": "Field", "targetIdField": "Carrier",
     "props": {"values": ["opensearch_dashboards_sample_data_flights"]},
     "redundant": [{"side": ["entityB"], "name": "name", "redundant_name": "Carrier", "type": "string"}]}
  ]
}
```

Register it next to its ontology, then initialise and query:

```
POST /fuse/catalog/ontology        FlightEvents.json
POST /fuse/catalog/indexProvider   FlightEvents-indexProvider.json
GET  /fuse/load/ontology/FlightEvents/init
GET  /fuse/query/cypher/run?ontology=FlightEvents&cypher=MATCH (f:Flight)-[:DepartsFrom]->(a:Airport {id:'AICM'}) RETURN *
```

`python3 examples/flights/load_flights.py --in-place` runs these steps, and first creates the sample index the way
Dashboards does when it is missing.

`GET /fuse/catalog/indexProvider/{ontology}` shows the registered provider. Register it before the ontology is first
initialised, loaded or queried.

Current limits (ROADMAP F21):
- **Starting at a `Derived` entity.** `MATCH (a:Airport {city: 'Sydney'})` works. Its vertices are the distinct
  values of the `Field` relationships' target field, found with a `terms` aggregation: one search per relationship,
  narrowed by the id and simple `eq` / `in` property conditions, with every condition then checked in memory. At most
  10,000 distinct values are read per relationship. The planner may start a pattern there when that's cheapest,
  e.g. one airport by id, then its flights.
- **Ids and field names.** An `Event` vertex's id is its `idField` value (`{id: '9HY9SWR'}` finds the flight with that
  `FlightNum`, whatever the document `_id`). A property listed in `fields` is searched in its field and returned under
  its property name (`WHERE f.price > 570` searches `AvgTicketPrice`). Other properties are named like their fields.
- **Read only.** The loaders don't write to these mappings.

## Filter entities (since 0.19.0)

A `Filter` entity is a named subset of another entity's documents: `CancelledFlight` is the flights whose
`Cancelled` field is `true`, `BlackDragon` the dragons whose `color` is `BLACK`. It has no index of its own. Every
search that reads it reads its base's indices and ANDs its query, so `MATCH (f:CancelledFlight)` returns the same
rows as `MATCH (f:Flight {cancelled: 'true'})`, labelled `CancelledFlight`. Design and risks:
[F51_1_FILTER_ENTITIES.md](../../revival/F51_1_FILTER_ENTITIES.md).

```json
{"type": "CancelledFlight", "mapping": "Filter", "of": "Flight", "query": {"term": {"Cancelled": true}}}
```

| Key | Meaning |
|---|---|
| `mapping` | `Filter` |
| `of` | the base entity. It must have documents: an `Event` entity or a loader-layout entity (`static`, `time`, `unified`), not `Derived`, `nested` or another `Filter` |
| `query` | an OpenSearch query in **document field names** (`Cancelled`, not the ontology's `cancelled`), as written for the base's indices. For the reshaped `Flights` layout the same filter is `{"term": {"cancelled": "true"}}` |

Rules, checked when the provider is registered (`POST /fuse/catalog/indexProvider`, `POST /fuse/mapping/register`) or
read at startup; a provider that breaks one is refused with HTTP 400 and the reason, and the registered one stays:
- **Allowed clauses:** `term`, `terms`, `range`, `exists`, `match`, `match_phrase` and `bool` (`filter`, `must`,
  `must_not`, `should`, `minimum_should_match`) around them. Anything else is refused, including `script`,
  `regexp`, `wildcard`, `prefix`, `fuzzy` and `terms` lookups. `match` and `match_phrase` depend on the field's
  analyzer.
- **No other keys:** a `Filter` entity has no `props`, `partition`, `idField`, `fields` or `nested`: its base's apply.
  `of` and `query` are refused on any other kind. An unknown `mapping` kind is refused rather than ignored.
  `idTemplate` is refused outside a [`materialized` block](#materialized-entities).
- **Ontology:** the ontology lists the `Filter` entity as an entity type. Its properties must be a subset of the
  base's, and each relationship pair it is in needs the same pair with the base (`(Person)-[Own]->(BlackDragon)`
  needs `(Person)-[Own]->(Dragon)`). This is checked when the schema is built, on the first query.
- **Engine version:** a provider with a `Filter` entity carries `"minEngineVersion": "0.19.0"` (added when missing).
  An older engine refuses it as an unknown mapping kind; a newer one refuses a provider whose `minEngineVersion` is
  above its own. **Upgrade every engine node before registering one.**

`POST /fuse/mapping/validate` (the `filters` check) also reports a query field that no index of the base has (an
error: the entity would be empty) or that some of them lack (a warning).

Behaviour:
- **Starting at it**, `MATCH (f:CancelledFlight)` searches the base's indices with the query.
- **Hops out of it** read the relationship documents of its base: they store the base's type
  (`entityA.type: Dragon`), and a loader never writes a `Filter` entity's type. Loading documents under a `Filter`
  entity's type is refused: load them as the base.
- **Hops into it**, `(p:Person)-[:Own]->(d:BlackDragon)`, read the base's pair and check each reached vertex against
  the query, so the answer is the twin's, `(d:Dragon {color: 'BLACK'})`.
- **Untyped ends** (`(p:Person)-[:Own]->(n)`) are the base: each dragon comes back once, as a `Dragon`.
- **Re-registering** the provider with a changed query takes effect on the next query of the node it was registered
  on. Registration is per node: register on every node (see [Where a provider is kept](#where-a-provider-is-kept)).

Limits: `Filter` relationships (a relationship type defined by a query) are not supported yet. When a `Filter`
entity is the target (`eTypeB`) of a `Field` relationship, hops into it work (base pair, then the check), but a hop
out of it back over that relationship is not supported and returns nothing.

## Materialized entities

A business entity that no single document describes, such as a carrier with its number of flights, or a session, can be
kept as an index of its own: one document per distinct key, with numbers computed over the documents that share it. An
[OpenSearch index transform](https://docs.opensearch.org/latest/im-plugin/index-transforms/index/) builds it, and it is
mapped like any other existing index: `Event` for the entity, `Field` for its relationships. Queries are the same whoever
runs the transform: the engine (below), or you
([what to watch for](../../revival/F51_3_MATERIALIZED_ENTITIES.md#if-you-run-the-transform-yourself)).

### Built by the engine: the `materialized` block

The block goes on the `Event` entity whose index the engine should build (ROADMAP F51.3):

```json
{
  "type": "Shift", "partition": "static", "mapping": "Event", "idField": "shiftId",
  "props": { "values": ["flight_shifts"] },
  "materialized": {
    "source": "opensearch_dashboards_sample_data_flights",
    "query": { "term": { "Cancelled": false } },
    "key": [ { "field": "Carrier", "name": "carrier" },
             { "field": "timestamp", "name": "start", "interval": "6h" } ],
    "idTemplate": "shift:{carrier}:{start}",
    "values": [ { "name": "flights", "function": "count" },
                { "name": "delayMin", "function": "sum", "field": "FlightDelayMin" } ]
  }
}
```

| Key | Meaning |
|---|---|
| `source` | the one index to read: its own name, not an alias or a pattern |
| `index` | optional: the index to build, when it is not the name in `props` ([a rebuild without a gap](#a-rebuild-without-a-gap)) |
| `query` | optional: which documents take part, with the clauses a [`Filter` entity](#filter-entities-since-0190) may use |
| `key` | the fields that make one entity, and the property each becomes: a `keyword`, a whole number, or a `date` with an `interval` (`ms`, `s`, `m`, `h`, `d`; fixed windows in UTC). Documents without one of them are left out |
| `idTemplate` | the id, written to `idField`. It names every key once, with the same single character between any two. Not needed for one `keyword` key named as the `idField`. Also the document's `_id`, so keep it under 512 bytes |
| `values` | the numbers: `count` (no `field`), `sum`, `avg`, `min`, `max`. `min` and `max` also take a `date`. A property is absent where no document has a value (a `sum` is then 0). A whole number above 2^53 is rounded: transforms compute in decimals |

The entity has no `fields`: the names in the block are the property names. A provider that breaks these rules is refused when
it is registered (400). **Registering one starts nothing.** An older engine ignores the block and can still read the index.

Four calls do the work. They need the `admin` role when authentication is on, and `fuse.materialized.enabled = true` in the
engine's configuration (off by default: 403). The engine's role needs [more permissions](../../deploy/aws.md#materialized-entities).

| Call, under `/fuse/catalog/indexProvider/{ontology}/materialized/{entity}` | What it does |
|---|---|
| `POST` | builds: creates the index, an ingest pipeline and a transform, and starts one run (202). Refused when the index exists (409) |
| `POST .../refresh` | runs it again (202). Refused before a build, during a run, and when the block, or the type of a source field, has changed since the build (409) |
| `GET` | the status: `none`, `running`, `finished` with `lastRun`, `failed` with `failure`, `stopped` or `unknown` |
| `DELETE` | drops the transform, the index and the pipeline. Refused during a run (409): OpenSearch can't break one off safely. Don't send it while a build or refresh call is still being answered: the run could then make an index the engine doesn't recognize, to be deleted in OpenSearch. A run cut short by a lost node can stay `running` for 30 minutes or more; if it never ends, delete the transform `yangdb-<index>` in OpenSearch with `?force=true` |

```bash
curl -X POST http://localhost:8888/fuse/catalog/indexProvider/FlightSummaries/materialized/Shift
curl -H 'Accept: application/json' http://localhost:8888/fuse/catalog/indexProvider/FlightSummaries/materialized/Shift
```

A build is also refused (400) when the source lacks a field or its type doesn't fit, when the ontology gives the entity a
property the block doesn't compute, and when a text key contains the separator of the `idTemplate`: `a:b` + `c` and `a` +
`b:c` would be one id. If such a document arrives during a run, the run fails. The status then says only that documents could not be indexed; a new
`refresh` names the document. The engine writes and
deletes only an index it built for that entity. After `finished`, new rows are visible at the index's next refresh (OpenSearch's
default is 1 second).

### How old the answers are

- **Answers are as old as the last run,** and what was written to the source while it ran may be missing: `lastRun` is its end.
  There is no schedule yet: call `refresh`. With `profile=true` a query's
  [profile](../profile.md) has the last run of each of the ontology's materialized entities.
- **A refresh adds and updates entities, and never deletes one.** An entity whose documents are gone stays until a rebuild.
- **A document whose entity isn't built yet** has no relationship to it, so a pattern over that relationship leaves it out.
- **During a run** a query can see some entities updated and others not. The status and the profile have no
  `lastRun` then, nor after a failed run: some entities may be newer than others.
- **An index another program built**, such as the example's `materialize.py`, has the status `none` in the profile.

### A rebuild without a gap

For deletions, or a changed block:

1. Put an alias in `props`, and the real index in `index`: `"props": {"values": ["flight_shifts"]}` and
   `"index": "flight_shifts_1"`. The first build creates the alias when nothing has that name.
2. Change `index` to `flight_shifts_2`, register the provider again, and build. Queries still read the first one.
3. When the status is `finished`, move the alias:
   ```
   POST _aliases
   { "actions": [ { "remove": { "index": "flight_shifts_1", "alias": "flight_shifts" } },
                  { "add": { "index": "flight_shifts_2", "alias": "flight_shifts" } } ] }
   ```
   If the first build had no `index`, `flight_shifts` is the index itself and not an alias. Then replace the `remove` action
   with `{ "remove_index": { "index": "flight_shifts" } }`, which deletes that index in the same step.
4. Delete what the first build left, in OpenSearch (without an `index`, the names end in `flight_shifts`, and the index is
   gone already): `DELETE _plugins/_transform/yangdb-flight_shifts_1`,
   `DELETE flight_shifts_1` and `DELETE _ingest/pipeline/yangdb-flight_shifts_1`. The engine's calls now mean the second.

An alias or a pattern can also name any other `Event` entity's index. Two entities should not cover the same index:
an untyped `(n)` can't tell their documents apart. It fails, or, when one of them has the index's own name, takes them all for that one.
