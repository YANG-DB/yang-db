# fuse-extension-mapping: the mapping assistant

Point it at indices that already exist in OpenSearch. It suggests an ontology and an index provider for them, so
they can be queried as a graph, with the evidence for every element (ROADMAP F32). It reads the indices and changes
nothing.

```
POST /fuse/mapping/suggest    {"indices": ["otel_spans"], "ontology": "Traces", "choices": {...}, "renames": {...}}
POST /fuse/mapping/r2rml      {"ontology": "Hr", "mapping": "<R2RML or RML, Turtle>", "indices": {"EMP": "hr-emp"}}
POST /fuse/mapping/validate   {"ontology": {...}, "indexProvider": {...}}   or   {"registered": "Traces"}   (checks + recommendations)
POST /fuse/mapping/register   {"ontology": {...}, "indexProvider": {...}}   (validates first; 409 on an error unless "force": true)
GET  /fuse/mapping/plugins
```

The suggestion's `ontology` and `indexProvider` register as they are, through `register` or through the catalog
(`POST /fuse/catalog/ontology`, then `POST /fuse/catalog/indexProvider`).

The same flow as a CLI, [`tools/map_index.py`](../../tools/map_index.py), and a page,
[Map your indices](https://yang-db.github.io/yang-db/map/index.html). Guide:
[Map your existing indices](../../docs/tutorial/map-your-indices.md).

**Spec:** [docs/spec/mapping/SPEC.md](../../docs/spec/mapping/SPEC.md). **API:** [openapi.yaml](../../docs/spec/mapping/openapi.yaml).
**Design and spike:** [F32_MAPPING_ASSISTANT.md](../../docs/revival/F32_MAPPING_ASSISTANT.md).

## What it recognises

| Layout | Example | Becomes |
|---|---|---|
| YANG-DB's own: entity and relationship indices, time partitions, nested entities | Dragons (`person`, `own`, `idx_fire_*`) | `Index` entities, relationships with their pairs, redundant fields and partitions |
| One document per event | the flights sample, OTel spans, logs | an `Event` entity keyed by its unique field |
| Fields holding another entity's ids | `parentSpanId`, a log's `spanId`, an order's `customerId` | `Field` relationships, within an index or across indices |
| Arrays of ids | an order's `productIds` | a `Field` relationship to every value |
| Indices without a mapping | text fields with `.keyword` sub-fields | ids and links on the sub-fields, `text` properties |
| Repeating key fields | `OriginAirportID` + `DestAirportID`, `serviceName` | one `Derived` entity per set of fields with the same values, with the fields it determines |

## Packages

| Package | What |
|---|---|
| `api` | `MappingAssistant`, the request, the suggestion and its evidence, alternatives, plugin listing |
| `spi` | The plugin contract: `SuggestionRule` (by `Phase`), `Namer`, `MappingCheck` (F32.2), `Recommender` (F32.3), `EvidenceSource`, `SuggestionContext` |
| `draft` | What rules build: entities, relationships, key candidates |
| `rules` | The built-in rules: `native-layout`, `event-index`, `link`, `derived-entity`, `merge`, `names`, `renames` |
| `checks` | The built-in checks: `ontology-match`, `indices`, `fields`, `unique-ids`, `link-coverage`, `derived`, `counts` |
| `recommend` | The built-in recommenders: `index-mappings`, `index-patterns`, `start-points`, `query-size` |
| `r2rml` | The import of R2RML and RML mappings (F48): the [supported subset](../../docs/revival/F48_R2RML_SUBSET.md), the rest refused |
| `naming` | The built-in namer, `inflector` (English, with [evo-inflector](https://github.com/atteo/evo-inflector)) |
| `evidence` | `OpenSearchEvidenceSource` (the engine's client) and `InMemoryEvidenceSource` (tests, offline) |
| `core` | Plugin loading, the pipeline, the writer |
| `service` | The extension and its routes |

## Adding to it

Write a class implementing `SuggestionRule`, `Namer`, `MappingCheck` or `Recommender`. List it in
`META-INF/services/com.yangdb.fuse.mapping.spi.<Interface>` of your jar, and put the jar on the engine's class path.
A rule named like a built-in rule replaces it. The built-in plugins are registered the same way, in this module's
`META-INF/services`. See [SPEC.md §5](../../docs/spec/mapping/SPEC.md#5-plugins), with an example.

## Tests

`R2rmlImporterTest` imports published W3C and RML test cases and a mapping of the flights sample equal to the hand-written one, and refuses each unsupported construct. `ChoicesTest` asks again with answers to the alternatives and with renames. `RecommendTest` checks each recommender's advice on the OTel data and on data set up to need it (a text id, no
`doc_values`, rolling indices, a large type). `ValidateTest` runs the checks on the hand-written mappings and every suggestion (no errors), and on seeded mistakes
(each caught). `MappingAssistantTest` checks the suggestion for each reference dataset against the structure of its hand-written
mapping: the OTel spans, the flights sample, a dataset in YANG-DB's layout, spans with logs, normalized indices with
an array of ids, and indices with dynamic mappings. It runs on
`InMemoryEvidenceSource`, with the field types the real indices have. Every suggested provider is loaded through the
engine's own schema factory. The Docker e2e suite asks the engine for the OTel mapping, validates the
hand-written one, sees a broken pair refused, registers the suggestion through the assistant and queries it
(`mapping_check`); `mapping_golden_check` does the same for every reference example and seeded mistake (F32.6).
