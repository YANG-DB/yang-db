# Map your existing indices

You have data in OpenSearch: logs, traces, orders, flights. You want to query it as a graph without copying or
reshaping it. YANG-DB needs two documents for that:
- an **ontology**: the entity and relationship types;
- an **index provider**: where each type lives in your indices.

The **mapping assistant** writes both from your indices, checks them against your data, and registers them. This
guide walks through it, then through five worked cases.

Requires YANG-DB 0.12 or later. The assistant only reads your indices: their mappings, counts and a few
aggregations. It never changes them.

## The four steps

You can do them in three ways:
- the **[Map your indices](https://yang-db.github.io/yang-db/map/index.html)** page, which also shows recorded runs if
  you have no engine at hand;
- the **CLI**, `tools/map_index.py` (Python, standard library only);
- the **API**, `/fuse/mapping/*` ([spec](../spec/mapping/SPEC.md), [OpenAPI](../spec/mapping/openapi.yaml)).

The CLI writes the pair to files you can edit between the steps:

```bash
export YANGDB_URL=http://localhost:8888/fuse

tools/map_index.py suggest 'otel-v1-apm-span-*' 'logs-*' --name Traces   # 1. suggest
#   ... read the evidence; answer the choices, rename what you like:
tools/map_index.py suggest 'otel-v1-apm-span-*' 'logs-*' --name Traces \
    --choose property:Span.kind=entity --rename Span=Operation
tools/map_index.py validate Traces --apply                                  # 2. check, apply the patches it recommends
tools/map_index.py register Traces                                          # 3. register (refused on an error)
tools/map_index.py queries Traces                                           # 4. one query per relationship
```

### 1. Suggest

Name every index that belongs to the graph: names and patterns, any number. Together they make one schema.

The assistant recognises these layouts, mixed freely:

| Your data | Becomes | Example |
|---|---|---|
| One document per event or thing, with a unique keyword field | an `Event` entity keyed by that field | a span by `spanId`, an order by `orderId` |
| A field whose values are another entity's ids, in the same index or another | a `Field` relationship | `parentSpanId` → Span, a log's `spanId` → Span, `customerId` → Customer |
| An array of ids | a `Field` relationship to every value | an order's `productIds` |
| A keyword field with repeating values that names a thing | a `Derived` entity (no documents of its own), with the fields it determines as its properties | `serviceName` → Service, `OriginAirportID` → Airport with its city |
| The same values in several fields or indices | one `Derived` entity for all of them | `OriginAirportID` and `DestAirportID`; `serviceName` in spans, logs and the service map |
| YANG-DB's own layout (`type` fields, `entityA`/`entityB`, time partitions, nested entities) | the index provider that layout needs | Dragons |
| Indices without a mapping (text with `.keyword` sub-fields) | ids and links on the keyword sub-fields; properties typed `text` and matched exactly through `.keyword` | anything indexed through dynamic mapping |

Every element comes with:
- a **confidence** (HIGH, MEDIUM, LOW);
- the **reason**: "`parentSpanId`: 100% of the sampled values are Span ids";
- the **facts** it rests on.

Statistics can't settle everything. Is `Carrier` a thing of its own, or a value of a flight, like the weather? Such
questions come back as **choices**, with the assistant's answer. Give another answer with
`--choose ELEMENT=OPTION` (`choices` in the API), and rename anything with `--rename Old=New` or
`--rename Type.property=new` (`renames`). The fields keep their names; the index provider maps the new names onto
them.

**Notes** list what it saw but did not map: empty indices, nested objects of event indices.

### 2. Check

`validate` runs every check against your data:

| Finds | Severity |
|---|---|
| An id or link field that is missing, or mapped as `text` (term lookups on analysed text miss ids) | ERROR |
| An `idField` that isn't unique (documents with one id become one vertex) | ERROR |
| A type that isn't in the ontology; an index name that matches nothing | ERROR |
| A Derived entity nothing points at | ERROR |
| Dangling links (a log's `spanId` that no span has), with examples | WARNING |
| More than 10,000 values for a Derived entity; a property with several values per entity | WARNING |
| Documents per type, values per Derived entity, link coverage | INFO |

Then the **recommendations**. They never stop a registration:
- **mappings:** use `name.keyword` for a text id (`--apply` patches the index provider), or a keyword template for
  future indices; enable `doc_values` where a Derived entity is aggregated;
- **patterns:** rolling indices listed by name → `logs-*`, so the next ones are read too;
- **start points:** vertices per type. Start queries at the small ones; filter the large ones by their most
  selective properties or a date range;
- **query size:** how many documents a hop back from one Service or Airport reads, on average and at most.

### 3. Register

`register` checks again and refuses a pair with an error (HTTP 409), unless you `--force` it. Otherwise it adds
both documents to the catalog and initialises the ontology. Nothing is created in your indices: `Event`, `Field` and
`Derived` types read them as they are.

Both documents are kept on the engine's own disk, so they survive a restart of the same container (the index provider
since 0.21). A new container or a second engine does not have them: register there too, or
[bake both files into the image](../deploy/aws.md#step-3-build-the-engine-image). Without its index provider, a query
there answers 400 `no index provider is registered for ontology ...` (since 0.21; before, 201 with no rows), unless
indices named after the types exist.

### 4. Query

`queries` runs `MATCH (a:A)-[r:R]->(b:B) RETURN *` for every relationship and `MATCH (n:T) RETURN *` for every type,
and shows how many rows each returns. From then on it is Cypher as usual:

```cypher
MATCH (s:Service {id: 'checkoutservice'})<-[:HasService]-(p:Span)<-[:ParentSpan]-(c:Span)-[:HasService]->(t:Service)
RETURN *
```

## Worked cases

Each one is also a test: `docker/e2e/doc_queries.py` (`mapping_golden_check`) runs the assistant on it and
compares the result with the hand-written mapping.

### Traces: one index, links within it

```bash
python3 examples/otel/load_otel.py
tools/map_index.py suggest otel_spans --name Traces
```

The result matches the hand-written [examples/otel](https://github.com/YANG-DB/yang-db/blob/main/examples/otel/README.md) mapping:
- **Span:** an Event keyed by `spanId`;
- **ParentSpan:** `parentSpanId`, a link to a Span in the same index;
- **Service** and **Trace:** Derived, from `serviceName` and `traceId`, with `traceGroup` as a Trace property.

`kind` (5 values) comes back as a choice. The assistant keeps it a property.

### Traces, logs and the service map: one graph across indices

```bash
python3 examples/mapping/load_samples.py --only traces   # logs and a service map, made from the spans
tools/map_index.py suggest otel_spans otel_logs otel_service_map --name Observability
```

The assistant finds:
- a log's `spanId` → Span;
- one **Service** for `serviceName` in all three indices;
- one **Trace** for spans and logs;
- the service map's `destination.domain` → Service (`DestinationService`).

It does that last one from the values alone: the field's sampled values are Service ids.

A link field shared by several sources is one relationship type: one `HasService` with three pairs (Span, Log and
ServiceMap → Service). Each pair reads its own source's index, so
`MATCH (s:Service {id: 'checkoutservice'})<-[:HasService]-(l:Log)` returns logs only. The 0.12 assistant made one type
per source (`SpanHasService`, `LogHasService`) because the engine followed such a type through its first pair only
([Q25](../revival/KNOWN_ISSUES.md), fixed in 0.13). Trace stays one type per source (`SpanHasTrace`, `LogHasTrace`):
spans carry the trace's `traceGroup` and logs don't, and one type reads the same fields from every source.

### Flights: an event index with derived entities

```bash
python3 examples/flights/load_flights.py --in-place
tools/map_index.py suggest opensearch_dashboards_sample_data_flights --name Flights \
    --choose property:Flight.Carrier=entity
```

- **Flight:** an Event keyed by `FlightNum`.
- **Airport:** one Derived entity for both `OriginAirportID` and `DestAirportID`, with city, country and location,
  each named relative to its key.
- **Carrier:** a choice; with `entity` chosen, the result has the hand-written
  [examples/flights/event](https://github.com/YANG-DB/yang-db/tree/main/examples/flights/event) relationships.

The weather fields are choices too, kept as properties.

### Shop: normalized indices and an array of ids

```bash
python3 examples/mapping/load_samples.py --only shop
tools/map_index.py suggest 'shop_*' --name Shop
```

- **Customer**, **Order**, **Product:** one Event entity per index.
- `customerId` → Customer.
- `productIds` → Product, followed for every value of the array.
- `country` and `category` are choices.

### Indices without a mapping

```bash
python3 examples/mapping/load_samples.py --only dynamic
tools/map_index.py suggest 'dyn_*' --name Activity
```

Dynamic mapping makes every string `text` with a `keyword` sub-field. The assistant:
- keys `User` by `userId.keyword`, preferring the id-like name over another unique field (`name`);
- links events by `userId.keyword`;
- types `name` and `plan` as `text`. `WHERE u.plan = 'pro'` then matches exactly, through `plan.keyword`.

For new indices, the recommendations include a template that maps ids as keyword.

### Dragons: YANG-DB's own layout

```bash
python3 docker/e2e/load_tutorial.py
tools/map_index.py suggest person dragon horse guild kingdom own know memberof originatedin subjectof registeredin \
    'idx_fire_*' 'idx_freeze_*' --name Kingdoms
```

From the indices alone it rebuilds the tutorial's whole graph:
- **Entities:** every entity type, with Profession nested in Person.
- **Relationships:** every relationship type, with the redundant fields on each.
- **Time partitions:** Fire and Freeze, as `idx_fire_500` … `idx_fire_2000`.

`Own` returns the same rows as the tutorial's mapping.

## When the suggestion is wrong

- **Wrong id:** give the right field. Edit `idField` in the index provider, or rename and re-suggest; `validate` says
  whether the field is unique.
- **A thing that should be a value, or a value that should be a thing:** answer its choice. Every key field has one,
  in both directions.
- **A link it missed:** links are found when at least 80% of the sampled values are the other entity's ids
  (`settings.linkCoverage`). Lower it for sparse data, or add the relationship by hand: a `Field` relationship with
  `targetIdField` ([IndexProvider.md](../info/components/IndexProvider.md)).
- **Names:** `--rename`, or edit both files; `validate` catches a type that is in one and not the other.
- **Rules of your own:** rules, namers, checks and recommenders are plugins ([SPEC §5](../spec/mapping/SPEC.md#5-plugins)).

## Limits

- **Nested objects inside event documents** (`nested` type) are noted, not mapped. The engine can't read them as
  entities yet.
- **Relationship types:** the assistant makes one relationship type per source type. Up to 0.12 the engine followed a
  type with several source types from its target end through the first only ([Q25](../revival/KNOWN_ISSUES.md));
  0.13 follows every one.
- **Large data:** numbers come from aggregations over the whole index, and samples of 200 values per field.
  Distinct counts above 40,000 are approximate.
