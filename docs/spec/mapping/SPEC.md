# Mapping assistant: specification

Version **1** (the `specVersion` of a suggestion). Module: [`extensions/mapping`](https://github.com/YANG-DB/yang-db/tree/main/extensions/mapping).
REST API: [openapi.yaml](openapi.yaml). Design and spike results: [F32_MAPPING_ASSISTANT.md](../../revival/F32_MAPPING_ASSISTANT.md).

The mapping assistant suggests an ontology and an index provider for indices that already exist in OpenSearch,
so that they can be queried as a graph. It reads the indices and changes nothing. It is a YANG-DB extension
(`fuse-extension-api`), and has a plugin interface of its own, so that other jars can add rules, namers, checks and
recommenders without changing it.

## 1. Concepts

| Term | Meaning |
|---|---|
| **Evidence** | What the rules may know about the data: mappings, document counts, and aggregations (distinct values, coverage, the most frequent values, which fields a field determines). Documents are never read; the most a rule sees is a sample of a field's values. |
| **Draft** | The suggestion while rules build it: entities, relationships, key candidates. |
| **Rule** | A step that reads evidence and changes the draft. Every rule runs in one phase. |
| **Namer** | Gives names to what the rules find. |
| **Suggestion** | The result: an ontology, an index provider, the evidence for each element, the alternatives and notes. |
| **Alternative** | A decision the data can't settle, left to the user, with the draft's current choice. |
| **Check** | Judges an ontology and index provider against the data (§6): findings of severity `ERROR` (registering would give a broken graph), `WARNING` (it works, with a cost), `INFO` (what it will hold). |
| **Recommender** | Advises beyond whether the mapping is right (§7): index mapping changes, patterns for rolling indices, where to start queries, what a hop reads. Never stops a registration. |

### Kinds of elements

The suggestion uses the mapping kinds the engine reads ([IndexProvider.md](../../info/components/IndexProvider.md)):

| Draft kind | Index provider | Found by |
|---|---|---|
| Entity, YANG-DB's layout | `mapping: Index`, `partition: static` or `time` | `native-layout` |
| Nested entity | `partition: nested`, in its parent's `nested` | `native-layout` |
| Relationship, YANG-DB's layout | `partition: static` or `time`, `redundant` with `side` | `native-layout` |
| Entity, one per document | `mapping: Event`, `idField`, `fields` (renames) | `event-index` |
| Entity with no documents | `mapping: Derived` | `merge` |
| Relationship stored as a field | `mapping: Field`, `targetIdField`, `redundant` on `entityB` | `link`, `merge` |

## 2. The pipeline

A suggestion goes through six phases, in order. Within a phase, rules run by their `order`, then by name.

| Phase | Built-in rules (order) | What happens |
|---|---|---|
| `DETECT` | `native-layout` (100), `event-index` (900) | Indices are claimed by layout. A rule leaves alone the indices an earlier rule claimed. |
| `LINK` | `link` (100) | Fields that hold another entity's ids become `Field` relationships. |
| `DERIVE` | `derived-entity` (100) | Key fields that are entities of their own, and the fields each determines. |
| `MERGE` | `merge` (100) | One `Derived` entity per set of key fields with the same values; a relationship from each. |
| `NAME` | `names` (100), `renames` (900) | One relationship type per name and source type, no relationship named like an entity; then the request's renames. |
| `FINISH` | — | For plugins: last adjustments before the draft is written. |

### Built-in rules

1. **`native-layout`.**
   - **Relationship index:** an index with `entityA.id`, `entityB.id`, `direction` and `type`. Its relationship
     types are the values of `type`, and its pairs are the `entityA.type` / `entityB.type` combinations of the
     `out` documents. Its redundant fields are the other `entityA.*` / `entityB.*` fields, with the sides that
     carry them.
   - **Entity index:** an index with a keyword `type` and an `id`.
   - **Nested entity:** a nested object with its own `type` and `id`. It is linked to its parent by `Has<Type>`
     (a guessed name, medium confidence).
   - **Time partitions:** indices whose names differ only by a number at the end and that have the same fields
     form one time-partitioned type. They are partitioned by the first date field. Empty members are kept as
     partitions; a group with no documents at all is reported in `notes`.
   - **Symmetric:** a relationship whose pairs all have one type at both ends. This is not checked against the
     data (§8).
2. **`event-index`.**
   - **Grouping:** every unclaimed, non-empty index becomes an `Event` entity. Indices that name the same entity and
     have the same fields are one entity (rolling indices).
   - **Id field:** the keyword field that every document has and that has at least `uniqueShare` × documents
     distinct values. Names like an id are preferred; without one, the document `_id` is used.
   - **Key candidates:** keyword fields with at most `keyShare` × (documents that have the field) distinct
     values, or named like an id. The other keyword fields are sampled too and *set aside*: `link` and `merge` may
     still find them holding another entity's ids.
   - **Multi-fields:** a field is judged by its logical name, without a `.keyword` / `.raw` / `.exact` suffix
     (`userId.keyword` is id-like). Ids and links use the keyword sub-field; properties are named after the text
     field and typed `text`, which the engine matches exactly through `.keyword`. The engine reads a sub-field's
     value from its parent in `_source`.
   - **Not yet mapped:** nested objects are reported in `notes`.
3. **`link`.** For a key candidate, it samples `sampleValues` distinct values and counts how many are ids of each
   `Event` entity. The best target with a share of at least `linkCoverage` makes a `Field` relationship; with
   `strongLinkCoverage` or more, its confidence is high.
4. **`derived-entity`.** For each remaining key, it asks which fields it determines: the share of its
   `dependencyBuckets` most frequent values held by two or more documents with one value of the field.
   - **Taking keys:** named like an id first, then named like a name, then those that determine more. A key's
     dependents (share ≥ `nearDependencyShare`) are taken with it and stop being candidates.
   - **Not entities:** fields named like a label (`name`, `title`, `description`, `message`, `body`, …), and keys
     unique where present that no link claimed.
   - **Confidence:**
     - high: named like an id or a name;
     - medium: determines at least one field with share ≥ `dependencyShare`;
     - low: otherwise.
5. **`merge`.**
   - **Grouping:** key fields whose samples share at least `valueOverlap` of the smaller sample are one `Derived`
     entity, named from the common end of their names.
   - **Properties:** the keys' dependents, named relative to the key (`OriginCityName` for `OriginAirportID`:
     `cityName`). They are removed from the document entity's properties.
   - **Relationships:** each key gives a `Field` relationship, with the dependents as `entityB` redundant fields.
   - **Choices:** every key becomes an alternative, in both directions: a low-confidence key stays a property (the
     user may make it an entity), a key made an entity may be kept a property. The request's `choices` override.
   - **Set-aside fields:** a key field set aside by `event-index` (its values hardly repeat, as in a small index)
     whose sampled values are at least `linkCoverage` a Derived entity's ids becomes a relationship to it (a service
     map's `destination.domain` to Service). Fields constant in an index are no dependents.
6. **`names`.**
   - `Field` relationships with one name, link field and target type are one type, with a pair per source type
     (`HasService`: Span, Log and ServiceMap → Service), over the sources' indices; each pair reads its own source's
     (KNOWN_ISSUES Q25, fixed in 0.13.0). They stay apart when their partitioning differs or they don't carry the
     same redundant fields: spans carry a trace's `traceGroup` and logs don't, so `SpanHasTrace` and `LogHasTrace`. A name still shared after that (another link field, another target) becomes one type
     per source, prefixed with the source (`ServiceMapHasService`); a type with several sources keeps the plain name.
   - A relationship named like an entity gets `Has`.
   - Other clashes get a number.
7. **`renames`.** The request's `renames`: `Type` (entity or relationship) and `Type.property` (Event and Derived
   entities). Fields keep their names: `fields` and redundant fields map the new names onto them. A missing or taken
   name is a note.

### Settings

Every request may override these (`settings` in the request):

| Setting | Default | Used by |
|---|---|---|
| `sampleValues` | 200 | key samples for `link` and `merge` |
| `dependencyBuckets` | 100 | `derived-entity` |
| `linkCoverage` / `strongLinkCoverage` | 0.8 / 0.95 | `link` |
| `dependencyShare` / `nearDependencyShare` | 0.98 / 0.9 | `derived-entity`, `merge` (a property between the two is reported "nearly determined") |
| `uniqueShare` | 0.98 | `event-index` (id fields) |
| `keyShare` | 0.5 | `event-index`, `derived-entity` |
| `valueOverlap` | 0.5 | `merge` |
| `largeType` | 10000 | `start-points`, `query-size`: more vertices than this is not a place to start unfiltered |

## 3. Confidence and evidence

Every entity, relationship and derived property in the suggestion has an `evidence` record:
- **`element`:** `entity:<Type>`, `relation:<Type>` or `property:<Type>.<property>`.
- **`confidence`:** `HIGH`, `MEDIUM` or `LOW`.
- **`reason`:** one sentence.
- **`rule`:** the rule that decided.
- **`facts`:** the numbers behind the decision (distinct values, coverage, consistency, sources).

| Confidence | Meaning | In the draft |
|---|---|---|
| `HIGH` | The data and the names agree. | Yes |
| `MEDIUM` | The data says so, or the name is a guess. | Yes; worth a look |
| `LOW` | Nothing marks it. | No: offered as an alternative |

## 4. Names

The namer with the highest `priority` names everything; for any element it answers `null` to, the built-in
`inflector` namer answers.

| What | Built-in rule | Examples |
|---|---|---|
| Entity of an index | Drop rolling suffixes and source prefixes, then make the last word singular (evo-inflector confirms the singular: its plural must give the word back) | `otel_spans` → `Span`, `companies` → `Company`, `logs-2026.11.30` → `Log` |
| Entity of key fields | The common end of their words, without id words (`Id`, `Key`, `Name`, `Num`, `Code`, …) | `OriginAirportID` + `DestAirportID` → `Airport`, `serviceName` → `Service` |
| Relationship | The field's role before the target's name, then the target | `OriginAirportID` → `OriginAirport`, `parentSpanId` → `ParentSpan` |
| Property of a derived entity | The field without the key's role | `OriginCityName` → `cityName`, `Origin` → `name` |

Names are suggestions. People write `DepartsFrom` and `ChildOf`; the assistant writes `OriginAirport` and
`ParentSpan`.

## 5. Plugins

A plugin is a jar on the engine's class path. It lists its classes in `META-INF/services`, under the interface's
name:

| Interface (`com.yangdb.fuse.mapping.spi`) | Contract |
|---|---|
| `SuggestionRule` | `name()` (stable, unique), `phase()`, `order()`, `description()`, `apply(SuggestionContext)`. A rule with the name of a built-in rule replaces it. |
| `Namer` | `name()`, `priority()` (built-in: 0), and the four naming methods. `null` defers to the built-in. |
| `MappingCheck` | `name()` (stable, unique), `description()`, `check(CheckContext)` → findings (`ERROR`, `WARNING`, `INFO`). All checks run, in name order; a plugin check with the name of a built-in replaces it. `CheckContext` gives the pair, the evidence (cached), the settings, and helpers that read the index provider the way the engine does: a type's index names (time partitions expanded), `idField`, `targetIdField`, renamed fields, the Field relationships into an entity. |
| `Recommender` | `name()` (stable, unique), `description()`, `recommend(CheckContext)` → recommendations (§7). All run after the checks, in name order; a plugin recommender with the name of a built-in replaces it. |
| `EvidenceSource` | Not loaded as a plugin; the engine supplies the OpenSearch one. `InMemoryEvidenceSource` is for tests and offline runs. |

A rule works through `SuggestionContext`:
- **Inputs:** `settings()`, `evidence()` (the data), `fields(index)`, `count(index)` and `stats(index)` (cached),
  `draft()` and `namer()`.
- **Records:** `evidence(element, confidence, reason, facts)`, `alternative(...)` and `note(...)`.

An index argument may name several indices joined by commas: an entity spread over rolling indices.

The built-in rules and namer are found the same way, from this module's `META-INF/services`.
`GET /fuse/mapping/plugins` lists what is installed, in the order it runs.

**Example: a rule that adds a dictionary of entity nouns.** It runs in `DERIVE` after `derived-entity`, and raises
`Carrier` from low to medium confidence:

```java
public class EntityNouns implements SuggestionRule {
    private static final Set<String> NOUNS = Set.of("carrier", "customer", "host", "user", "product");
    public String name() { return "entity-nouns"; }
    public Phase phase() { return Phase.DERIVE; }
    public int order() { return 150; }
    public void apply(SuggestionContext ctx) {
        for (KeyCandidate k : ctx.draft().candidates)
            if (!k.consumed && k.confidence == Confidence.LOW && NOUNS.contains(k.field.toLowerCase())) {
                k.confidence = Confidence.MEDIUM;
                k.reason = k.field + " is a noun that usually names a thing";
            }
    }
}
```

## 6. Checks (F32.2)

`POST /fuse/mapping/validate` runs every installed check on a pair and returns a report: `ok` (no error), the counts
by severity, the checks that ran, and the findings. Each finding has `check`, `severity`, `element`, `message` and
`facts`. Checks read the indices; they change nothing.

| Check | Finds | Severity |
|---|---|---|
| `ontology-match` | A provider type missing from the ontology; a relationship end that isn't an entity type; the two documents named for different ontologies | ERROR |
| | An ontology type with no place in the provider (the engine would generate an index for it) | WARNING |
| `indices` | An Event entity or Field relationship whose index names match no index | ERROR |
| | Indices of YANG-DB's layout that don't exist yet, or that hold no documents | WARNING |
| `fields` | A missing `idField` or `targetIdField`, or one mapped as `text` (term searches on analysed text miss ids) | ERROR |
| | An id field of another non-keyword type; a field with different types in the indices of one type; a property or redundant field that is missing | WARNING |
| `unique-ids` | An `idField` with fewer distinct values than `uniqueShare` × documents (documents with one id are one vertex) | ERROR |
| | A few duplicate ids; documents without an id (unreachable) | WARNING |
| `link-coverage` | A Field relationship to an Event entity where fewer than `linkCoverage` of the sampled values are target ids, with examples of dangling values | WARNING |
| | The coverage | INFO |
| `derived` | A Derived entity that no Field relationship points at | ERROR |
| | A source field with more than 10,000 distinct values (what a query starting at the entity reads); a property with more than one value per entity for over 2% of entities | WARNING |
| `counts` | Documents per entity and index, distinct values per Derived entity, documents with a value per Field relationship | INFO; WARNING when 0 |

`POST /fuse/mapping/register` runs the checks first. With an error it registers nothing and answers 409 with the
report, unless the request has `force: true`. Without errors it does three things:
- adds the ontology (`POST /fuse/catalog/ontology`);
- adds the index provider (`POST /fuse/catalog/indexProvider`); since 0.21 it is also
  [kept on the engine's disk](../../info/components/IndexProvider.md#where-a-provider-is-kept);
- initialises the ontology (`GET /fuse/load/ontology/{id}/init`), unless `init: false`.

It answers 201 with the report.

**Interface change in F32.2.** `MappingCheck.check` takes a `CheckContext`, not `(ontology, indexProvider,
evidence)`. No release had the old form, so the extension API's version is unchanged.

## 7. Recommendations (F32.3)

After the checks, `validate` (and `register`) runs every installed recommender. Their advice is in the report's
`recommendations`; it never stops a registration. Each recommendation has:
- `recommender`, and `kind`: `mapping`, `pattern`, `start`, `size`, or a plugin's own;
- `element` (as in findings), `advice` (a sentence with the numbers), and `facts`;
- `change`, when the advice is a change: a patch to the index provider element (`{"idField": "spanId.keyword"}`,
  `{"props": {"values": ["logs-*"]}}`), or index template `mappings` for future indices. Null otherwise.

| Recommender | Kind | Advises |
|---|---|---|
| `index-mappings` | mapping | An `idField` or `targetIdField` mapped as text: use its keyword sub-field (a patch), or map it as keyword in the index template (a template). A keyword field a Derived entity is aggregated from, with `doc_values` disabled: enable them. |
| `index-patterns` | pattern | Indices listed by name that end in a date or a counter (`logs-2026.11.30`, `…-000001`): read them as a pattern, so the next ones are included; says what else the pattern matches today. Types partitioned by time are left alone. |
| `start-points` | start | Vertices per type, smallest first, and the small types to start queries at. For a type over `largeType`: its most selective properties (distinct values, documents per value), its date properties for ranges, or a smaller type to start at instead. |
| `query-size` | size | Per Field relationship: the documents a hop back from one target reads, on average and at most (with the busiest value); a warning when one target leads to more than `largeType`. |

## 8. REST API

Defined in [openapi.yaml](openapi.yaml):

| Route | Does |
|---|---|
| `POST /fuse/mapping/suggest` | Body `{indices, ontology?, settings?, choices?, renames?}`. Returns a suggestion. HTTP 400 when no index matches. `choices` answers alternatives (`{"property:Flight.Carrier": "entity"}`); `renames` renames types and properties (`{"Span": "Operation", "Span.durationInNanos": "duration"}`). |
| `POST /fuse/mapping/r2rml` | Body `{ontology, mapping, indices?}`. Imports an R2RML or RML mapping (Turtle) as a suggestion, or refuses it with a 400 that names every unsupported construct ([the supported subset](../../revival/F48_R2RML_SUBSET.md)). Not part of the pipeline of §2. |
| `GET /fuse/mapping/plugins` | The installed plugins. |
| `POST /fuse/mapping/validate` | Body `{ontology, indexProvider, settings?}` or `{registered: "<ontology>"}`. Returns the checks' report (§6) with the recommendations (§7). |
| `POST /fuse/mapping/register` | Body `{ontology, indexProvider, force?, init?, settings?}`. Validates, then registers and initialises. 409 with the report on an error, unless forced. |

The suggestion's `ontology` and `indexProvider` are the documents `POST /fuse/catalog/ontology` and
`POST /fuse/catalog/indexProvider` take, unchanged.

## 9. Versioning

`specVersion` changes when a field of the suggestion changes meaning or goes away. New fields, rules, settings and
evidence facts don't change it. The SPI interfaces change only with the extension API's version.

## 10. Known limits (version 1)

| Limit | Plan |
|---|---|
| Statistics can't tell an entity like Carrier from a value like the weather. | Alternatives today; a noun dictionary or an optional model-based namer as plugins |
| Geo fields can't be checked as dependents (`cardinality` doesn't apply). | Document samples, F32.1 follow-up |
| Symmetric relationships are guessed from their types. | A data check |
| Nested objects of event indices are noted, not mapped (arrays of ids are mapped). | F33: the engine reads them first |
| Approximate counts above 40,000 distinct values (`precision_threshold`). | Exact counts are not needed for the decisions |
