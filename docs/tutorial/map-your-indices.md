# Map your existing indices

You have data in OpenSearch: logs, traces, orders, flights. You want to query it as a graph without copying or
reshaping it. YANG-DB needs two documents for that:
- an **ontology**: the entity and relationship types;
- an **index provider**: where each type lives in your indices.

The **mapping assistant** writes both from your indices, checks them against your data, and registers them. This
guide walks through it, then through five worked cases.

If you will group, count or sum fields, read [Map for aggregation](#map-for-aggregation) before you register.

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

## Map for aggregation

Will anyone group, count, sum or average a field? You know that, and the engine can't: it sees the mapping, not the questions.
Decide it while you map, because a mapping change later needs the old documents indexed again.

**Status.** `count` with grouping is on `main` but not in a release yet ([counting in Cypher](sample/dragons/cypher-count.md)).
OpenSearch counting it for one node (the pushdown) is in PR #622, not released. `sum`, `avg`, `min` and `max` arrive with F18 slice 3,
not in a release yet; what is said about them below is the
[design](../revival/F18_AGGREGATIONS_DESIGN.md), not behaviour you can run. Nothing here is a speed measurement: none was taken.

**Two ways, one answer.** A count over one node is sent to OpenSearch as one `composite` aggregation, only when the engine can prove the
answer is the one it would get by reading the matches (the *fold*). If it can't, the fold counts: same table, slower, and the
engine's log says why. So a mapping that goes against the rules below doesn't give a wrong answer; it gives a slow one, or, for
documents the index can't show, a different one (marked below). The profile shows which way ran: with
[`profile=true`](../info/profile.md) the node's step has one `count` request and no `search` when OpenSearch counted.

### Best way to map it

| Field kind | Map it as | What goes wrong otherwise | How to check |
|---|---|---|---|
| A label to group by (color, country, status, code) | `keyword` (ontology `string`), or `text` with a `.keyword` sub-field | Plain `text` can't be a group key. Dynamic mapping gives `text` + `.keyword`: the engine groups on the sub-field | `GET <index>/_mapping`: the field or its `fields.keyword` is `keyword` |
| A long label | `keyword` with `ignore_above` above the longest value, or none | A value longer than `ignore_above` is not indexed in the keyword field: OpenSearch finds no value, so the document drops out of grouping (and out of a `WHERE` on it). Dynamic mapping sets 256 on the `.keyword` sub-field (OpenSearch documentation) | `exists` on the text field `must_not exists` on its `.keyword`: the documents left out |
| A sub-field added later | Add it in the template before the first document | Documents indexed before have no value in it until you reindex. OpenSearch and a `WHERE` see them as having none; the pushdown sends the count to the fold when it finds such a document | the same `exists` / `must_not exists` count |
| A whole number (count, quantity, level) | `integer`, or `long` past 2^31; ontology `int` or `long` | In a whole-number field `1.9` is stored as `1` (the index keeps the truncated value, the document keeps `1.9`), and the key is `1`, as in a `WHERE`. | `_mapping` type; `GET <index>/_search?size=1` against `_source` |
| A decimal (price, weight) | `double`; `scaled_float` only if you know the scale | The engine groups a `double` property from a `double` field. `scaled_float` and `half_float` are read as `double` and `float` by the assistant, but a count on them is made by the fold. A `float` key is always folded: the stored 32-bit value is not the JSON text | `_mapping` |
| A number that is an id or code (zip, SKU) | `keyword`, ontology `string` | Mapped as a number, `007` is `7`. Mapped as `keyword`, no arithmetic: that is the point | the id keeps its leading zeros in a result |
| A number stored as a string | Map the number type and let OpenSearch coerce (`coerce` is on by default): `"12"` is indexed as `12` | A `keyword` field behind an ontology `int` is counted by the fold. A text key that looks like a decimal number (`1.10`, `1e5`) goes to the fold too: the engine reads the document's value as the number `1.1`, the index holds the text | `_mapping` type matches the ontology `type` |
| A date (created, seen, born) | `date`, with the format your documents use | Group keys come back as ISO 8601 in UTC, such as `1968-12-22T02:11:40.000Z`, however the document stores it. A text date field (`keyword`) groups as text. A format that reads decimals, such as `yyyy.MM`, can't be turned into the key the same way, so the count goes to the fold. `date_nanos` is folded too | `_mapping` `format`; run one group-by and read the keys |
| A date without a zone | Store it with an offset, or know that it is UTC | OpenSearch reads a date text without an offset as UTC (documentation), and the key is always UTC: a local time written without its offset lands on the wrong instant, and nothing says so | compare one key with its document |
| A field you may sort or aggregate on | keep `doc_values` on (the default for `keyword`, numbers, dates) | `"doc_values": false` can't be aggregated or sorted on. The assistant warns for an id or Derived field it finds so. A count over such a field is folded | `_mapping`: no `"doc_values": false` |
| A field you will only filter on | `"index": false` is allowed if it will never be searched by | `"index": false` keeps doc_values, so aggregation still works (it does not block it), but the field is not searchable through the index: a `WHERE` on it errors or runs slowly, by type and OpenSearch version. Use it only for a field nobody filters on | `_mapping` |
| A list of values (tags) | One value per document for a key; an array only if the list is the data | In the fold an array of several values is **one key**; OpenSearch would count the document in every value's bucket, so the pushdown checks that every group adds up to the hit total and folds when not | count with and without a key: `RETURN count(*)` against the sum of the groups |
| Objects inside objects | Flat fields (`address.city` as its own field), or `nested` only when you must match the fields of one list item together | A `nested` field is aggregated per nested document, not per node: the count goes to the fold, and the assistant notes nested objects but doesn't map them | `_mapping` has no `"type": "nested"` on a grouped field |
| A field that is often missing | Nothing; but know it | A missing value is one group with key `null`; `count(x.p)` counts only the matches that have a value | `RETURN count(*), count(d.p)` |

**Whole nodes can't be keys.** `RETURN p, count(*)` is refused in v1; group by `p.id` and the properties you need. `p.id` and `p.type` as
keys are counted by the fold in slice 2.

### What changes the way, not the answer

These send a count to the fold. It is correct, and as slow as reading the matches:

- a property that is **renamed** (the ontology name differs from the field), or a type with its **own `idField`** (except in the hop below), subtypes or several indices;
- a mapping that changes `_source`, `_routing` or `_field_names`, uses `copy_to`, or sets a field option the engine doesn't know to be harmless
  (`normalizer` and `null_value` change the indexed value, so they are not on the list);
- a document with its own routing value, or a malformed value kept by `ignore_malformed` (`_ignored`);
- `count(DISTINCT ...)`: exact in YANG-DB, never pushed down, so it reads every match. OpenSearch's own `cardinality` aggregation is
  approximate, and YANG-DB doesn't use it for Cypher;
- any pattern with a relationship, except one hop to an entity derived from a field, counted in all or by the derived entity's `id` (after 0.22.2). Map that field as a
  plain `keyword` with one value per document
  ([the rules](sample/dragons/cypher-count.md#who-counts-opensearch-or-the-engine)).

**Shards and replicas** don't change a result: `composite` pages through every group, unlike `terms`, which can be approximate over
several shards (OpenSearch documentation). They change speed, which is not measured here. A shard that fails or a search that times out is
an error, not a short count. A **default search pipeline** that changes which hits a search returns changes the counts, and the engine
can't see it.

### How many groups

A group key with many values makes a big table. The engine returns at most `fuse.aggregate.maxGroups` groups (default 10,000, at most 65,535).
Past it the answer is **partial and flagged** (`truncated`, `budget: maxGroups`), never silent. OpenSearch's own cluster limit is
`search.max_buckets`; a cluster set below `maxGroups` + 1 sends the count to the fold. So a key of 1,000,000 distinct values (an id, an
email) is a lookup, not a grouping. Map it, but don't group by it. Check `cardinality` of the field on a sample first: the assistant's
"values per Derived entity" figure and its 10,000-value warning are the same count.

### Worked example: the Horse in the aggregation benchmark

The benchmark's ontology `DragonsAggBench` gives Horse six `int` properties, made for grouping and measuring:
[AGG_BENCHMARK_PLAN](../benchmarks/AGG_BENCHMARK_PLAN.md) says `k10`, `k1k`, `k10k`, `k1m` have 10, 1,000, 10,000 and 1,000,000 values,
`kskew` has 1,000 with value 0 on about 10% of the rows, and `v` has 10,007 values and is the measure.

| Property | Role | Map it as | Why |
|---|---|---|---|
| `k10`, `k1k`, `k10k` | group keys | `integer` | whole-number key, from OpenSearch in one search; 10, 1,000 and 10,000 groups fit under `maxGroups` |
| `kskew` | group key, skewed | `integer` | one group holds about a tenth of the rows: the counts are right; the groups are uneven, so `ORDER BY n DESC LIMIT k` is the useful read |
| `k1m` | group key, 1,000,000 values | `integer`, **don't group by it** | at 1,000,000 rows it is one group per row; the answer is the flagged partial (`maxGroups`), which is the benchmark's check, not a result to use |
| `v` | measure | `integer` | slice 3: `sum` of an `integer` stays whole, `avg` is a decimal; the sum is exact up to 2^53 in OpenSearch, and the fold refuses past the 64-bit range (design) |
| `name` | label to show, not group by | `text` with `.keyword` | `.keyword` makes it exact for `WHERE h.name = '...'` and for a key |

```json
{"properties": {
  "name": {"type": "text", "fields": {"keyword": {"type": "keyword", "ignore_above": 256}}},
  "k10": {"type": "integer"}, "k1k": {"type": "integer"}, "k10k": {"type": "integer"},
  "k1m": {"type": "integer"}, "kskew": {"type": "integer"}, "v": {"type": "integer"}}}
```

```cypher
MATCH (h:Horse) WHERE h.k1k < 10 RETURN h.k10 AS k, count(*) AS n ORDER BY k
```

That query has one node, a whole-number key and no hop, so OpenSearch counts it. Run it with `profile=true` to see. I did not run the
benchmark's mapping against an engine: whether its CSV load indexes the six properties as `integer` is the benchmark's own open point
(its calibration step reads the distinct counts back). Read your own `_mapping`.

### Pre-flight checklist

Before you register, for every property someone will group, count or sum:

1. Name the question: group by it, count it, sum or average it, or only show it?
2. Group key: `keyword` (or a `text` with a `.keyword`), a whole number, a `double`, or a `date`, with `doc_values` on.
3. Longest value against `ignore_above`; the count of documents that have the text but not the `.keyword` (zero is right).
4. Measure: a number type, not a string; whole numbers in `integer` or `long`, and the largest sum under 2^53.
5. Date: the `format` your documents use, a zone or UTC, no `yyyy.MM`-style decimal format on a field you group by.
6. Distinct values of every key: under 10,000, or accept the flagged partial answer.
7. Ids: use `p.id` as the key, never the node.
8. Names: leave the ontology name equal to the field name on fields you group by, or accept the fold.
9. After any mapping change: reindex the old documents. OpenSearch doesn't find a value stored before its field was mapped, or while
   `ignore_above` was lower; they count as having no value.

### What the assistant checks, and what it doesn't

`suggest` types each property from its field (`integer`, `short` and `byte` become `int`; `long`; `double` and `scaled_float` `double`;
`float` and `half_float` `float`; `date` and `date_nanos` `date`; `text`; anything else `string`) and recognises a field it can aggregate (a
keyword, number, date, boolean or `ip` field with `doc_values`, outside a nested object). `validate` recommends `doc_values` on a field a Derived
entity is read from, a `.keyword` for a text id, and warns past 10,000 values of a Derived entity. It does **not** yet look at
`ignore_above`, the documents a late sub-field leaves out, date formats, or which properties you will aggregate. The pre-flight
checklist is therefore yours to answer; the assistant's evidence (the mapping, the counts, the sampled values) is where to read each answer.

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
