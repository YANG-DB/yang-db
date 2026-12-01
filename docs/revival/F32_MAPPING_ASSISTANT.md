# F32: Mapping assistant (design note)

Status: **F32.1 done** (2026-11-30): `extensions/mapping`, the suggest API and its plugin interface
([spec](../spec/mapping/SPEC.md), [API](../spec/mapping/openapi.yaml)). F32.0, the spike, recovered the hand-written
mappings of Dragons, flights and OTel from the indices alone. **F32.2 done** too: `POST /fuse/mapping/validate` and
`/register` with seven built-in checks. **F32.3 done**: four built-in recommenders in the validate report (SPEC §7). **F32.4–F32.6 done**: the CLI, the
page, the guide and the e2e golden tests. **F32 is done**; nested objects of event indices are F33, and a
multi-source relationship limit is KNOWN_ISSUES Q25. Roadmap: [ROADMAP.md, F32](ROADMAP.md).
Step IDs are `F32.0`–`F32.6`.

## Goal

Make "query my indices as a graph" a guided job for any data in OpenSearch, instead of hand-written ontology and
index-provider JSON. Point the assistant at the indices that make up the schema (names or patterns, any number). It
recognises how each one is laid out, suggests one ontology and index provider across them, checks them against the
data before anything is registered, and says what to change.

Every mapping so far was written by hand: Dragons, flights and traces each needed several rounds, and a mistake shows
up as an empty result. F32 takes in F20 (inferring a draft ontology) and the "Map your existing indices" guide that
was F21.7.

**Out of scope:** changing the user's indices (the assistant only reads; it may *recommend* mapping changes), and
loading data.

## What it reads

Only what OpenSearch reports, and a few hundred sampled values per field. No documents leave the cluster.

| Evidence | From | Used for |
|---|---|---|
| Field names, types, nested and object structure | `GET <index>/_mapping` | layout detection, which fields can be ids and keys |
| Document count | `_count` | uniqueness |
| Distinct values and coverage per field | `cardinality` and `value_count` aggregations | id fields (unique in every document), key fields (repeating values) |
| A sample of each key field's values | `terms` aggregation | links: does field A hold the ids of entity B? (a `terms` query on B's id field, then a `cardinality`) |
| One value per key value | `terms` on the key with `cardinality` sub-aggregations | the properties a key determines (an airport's city and country) |
| Index groups | index names with a numeric suffix and the same fields | time partitions |

## How it decides

The spike ([f32-spike/suggest.py](f32-spike/suggest.py)) implements these rules:

1. **YANG-DB's own layout.**
   - **Relationship indices:** an index with `entityA.id`, `entityB.id`, `direction` and `type`. Its types are the
     values of `type`, its pairs are the `entityA.type` / `entityB.type` combinations of the `out` documents, and its
     redundant fields are the other `entityA.*` / `entityB.*` fields.
   - **Entity indices:** an index with a keyword `type` and an `id`.
   - **Nested entities:** nested fields with their own `type` and `id`.
   - **Time partitions:** indices that share a name, end in a number and have the same fields (`idx_fire_500` …
     `idx_fire_2000`). They are partitioned by their date field.
2. **Any other index: one entity per document (`Event`).**
   - The id field is a keyword field that every document has, with as many values as documents. Names that end
     in `Id`, `ID`, `Key` or `Num` are preferred, otherwise the document `_id` is used.
   - The entity is named after the index (`otel_spans` → `Span`).
3. **Links.** A key field whose sampled values are another entity's ids becomes a `Field` relationship to that
   entity. This works within an index (`parentSpanId` → `Span`) and across indices (`otel_logs.spanId` → `Span`).
   The rule is that 80% of the sampled values must match; 95% gives high confidence.
4. **Derived entities.** The remaining key fields are the keyword fields with repeating values.
   - **Ranking:** names like references come first (`…Id`, `…Name`), then fields that determine other fields.
   - **Properties:** a key's properties are the fields with one value per key value (98% of sampled keys). They
     are taken away from the other candidates (`OriginCityName` is the airport's, not an entity of its own).
   - **Labels:** fields named like labels (`name`, `title`, `description`, `message`, `body`) stay properties.
5. **One entity for one set of values.** Key fields whose sampled values overlap by half or more are one entity,
   named after the common part of their names. `OriginAirportID` + `DestAirportID` gives `Airport`, with `Origin*`
   / `Dest*` properties paired up; `serviceName` in spans and in logs gives one `Service`.
6. **Confidence.**
   - **High:** named like a reference, or a link with 95% coverage.
   - **Medium:** determines other fields.
   - **Low:** repeating values and nothing else. The draft keeps a low-confidence key as a **property**, and lists
     it as an alternative entity for the user to choose.

## Spike results (2026-11-30)

On the local e2e stack (OpenSearch 3.10.1), compared with the hand-written mappings. Raw output:
[f32-spike/result-*.json](f32-spike/).

| Data | Recovered | Differs |
|---|---|---|
| **Dragons** (13 indices, YANG-DB's layout) | All 6 entities, Profession nested in Person; all 9 relationships with their endpoint types; Fire and Freeze partitioned by `date`; the redundant fields of Own, Fire and Freeze; the symmetric relationships | Nothing structural |
| **Flights** (the sample index as it is) | Flight keyed by `FlightNum`; one Airport from `OriginAirportID` + `DestAirportID`, with name, city and country from the matching side fields | `region` missed (3 of 156 airports have a second, noisy value); location not checked (geo); Carrier only a low-confidence alternative; names (`OriginAirport`, not `DepartsFrom`) |
| **OTel spans** | Span keyed by `spanId`; the span → parent span link (100% of `parentSpanId` values are span ids); Service from `serviceName`; Trace from `traceId`, with `traceGroup` | `kind` offered as a low-confidence alternative (rightly a property); names (`ParentSpan`, not `ChildOf`) |
| **Spans + logs** (two indices; the logs derived from the spans for the spike) | Log keyed by `logId`; the cross-index link Log → Span by `spanId`; one Trace and one Service across both indices | As above |

Each ran in under a second.

**What the spike learned**
- **Statistics can't tell every entity from a value.** `Carrier` (4 values, determines nothing) looks exactly like
  `OriginWeather` (8 values). The design keeps such fields as properties and asks. Options, in order:
  - the UI asks, showing the values;
  - a small dictionary of nouns that are usually entities (carrier, customer, host, user, …);
  - optionally, an LLM given the field names and a few values. Off by default; no data leaves without consent.
- **Real data is noisy, and the checks must say so.** The flight sample gives three airports a second region
  (`SE-BD`). The suggestion should keep `region` as a property and report "determined for 97% of airports". That is
  validation (F32.2) material, not a reason to drop the property.
- **Geo fields need a document sample.** `cardinality` doesn't apply to `geo_point`, so one value per key is checked
  on sampled documents instead.
- **Names are suggestions.** The suggested names are structural (`OriginAirport`, `ParentSpan`); humans write
  `DepartsFrom` and `ChildOf`. Golden tests compare structure: kinds, indices, id and target fields, endpoint types,
  properties. They use a name map for the reference mappings. The UI makes renaming the first, easy edit.
- **Symmetry needs a data check.** "Same type at both ends" was right for Know, Fire and Freeze, but would be wrong
  for a `Manages` between people. F32.1 checks it on the data: does every sampled A → B have a B → A?

## Output

One JSON document, the draft and its evidence. Every element carries `confidence` (high / medium / low) and a
`reason`, plus `alternatives` where the rules are unsure:
- **Ontology:** entity types, relationship types and properties, as in `POST /fuse/catalog/ontology`.
- **Index provider:** as in `POST /fuse/catalog/indexProvider`.
- **Evidence:** per field, the type, the number of distinct values, coverage, link coverage and dependencies.

It is the input to F32.2 (validate) and the model behind the page.

## Steps

- [x] **F32.0 Spike** (2026-11-30): the prototype and the results above.
- [x] **F32.1 Suggest API** (2026-11-30): `POST /fuse/mapping/suggest`, an extension of its own
  (`extensions/mapping`) with a plugin interface: rules by phase, namers, and the check and recommender interfaces
  for F32.2/F32.3 ([spec](../spec/mapping/SPEC.md)). Built-in rules port the spike's. Additions:
  - "nearly determined" properties (the flights `region`);
  - sparse fields judged by their own documents;
  - one-document values don't count as determining;
  - yes/no fields aren't evidence of an entity;
  - multi-fields left out;
  - names with evo-inflector.

  Live on the e2e stack, the suggestion for `otel_spans`, registered unchanged, answers like the hand-written
  mapping. Planned, from the list below: symmetric data check, geo samples, alternatives as options, a name
  dictionary.

  The original plan for F32.1 was: `POST /fuse/catalog/indexProvider/suggest {indices: [...]}` in the
  engine, porting the spike's rules. It uses the engine's OpenSearch client, so the same permissions apply. On top of
  the spike:
  - a data check for symmetric relationships;
  - document samples for geo fields;
  - "nearly determined" properties, with their consistency;
  - the alternatives list;
  - names from a small dictionary.
- [x] **F32.2 Validate API** (2026-11-30): `POST /fuse/mapping/validate`, on a pair or a registered one. `POST
  /fuse/mapping/register` runs it first, refuses (409) on an error unless forced, then registers and initialises.
  The seven built-in checks are plugins (`MappingCheck`, now with a `CheckContext`) and are listed in
  [SPEC.md §6](../spec/mapping/SPEC.md#6-checks-f322):
  - `ontology-match`, `indices`, `fields`, `unique-ids`, `link-coverage`, `derived`, `counts`.

  The counts are taken from the data, not from smoke queries. The checks pass the hand-written mappings and every
  suggestion, and catch the seeded mistakes. Planned as:
  - every field exists and has a searchable type in every index;
  - id fields are unique, and how many documents lack one;
  - link coverage;
  - property consistency;
  - the 10,000-value limit of derived entities;
  - smoke queries, with their counts.
- [x] **F32.3 Recommendations** *(small–medium, done 2026-11-30)*: index mapping changes (keyword ids, `doc_values`), patterns for
  rolling indices, good entities to start a query from, and the size of what a query will read.
- [x] **F32.4 CLI and page** *(medium)*:
  - **CLI:** `tools/map_index.py`, which suggests, writes the draft to edit, validates and registers.
  - **Page:** "Map your index" on the site, built like the example pages. It shows the suggested graph drawn, the
    alternatives as choices, renaming in place, the checks, then the first queries.
- [x] **F32.5 Guide** *(small)*: "Map your existing indices", built around the assistant, with Dragons, flights and
  traces as the worked cases.
- [x] **F32.6 Golden tests** *(small–medium)*: in e2e, suggest + validate on Dragons, flights and OTel (spans + logs
  + service map) matches the reference mappings structurally (names mapped). Seeded mistakes are caught: a
  text-typed id, a non-unique `idField`, a wrong target field, a missing index.

## Open questions

- **Where the rules live.** Recommendation: in the engine (Java, F32.1), so the API, the CLI and the page share one
  implementation that uses the engine's OpenSearch access and its schema classes. The Python spike stays as the
  reference the golden tests started from.
- **Large clusters.** Sampling bounds the cost: about 3 + (key fields × candidate id fields) searches per index,
  each a `size: 0` aggregation. Many key fields across many indices need a budget, with candidate pairs filtered by
  field type and value shape first.
