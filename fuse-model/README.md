# fuse-model

`fuse-model` defines the data types that every other YANG-DB module passes around: ontologies, queries, plans and
results. It holds data classes only, with no service logic and no OpenSearch code.

Maven artifact: `com.yangdb:fuse-model`.
Architecture layer: L0, the bottom layer; it depends on no other module in this repository.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **The logical schema (ontology):** entity types, relationship types, properties and enums. The rest of the engine
  reads it through `Ontology.Accessor`.
- **The physical schema (`IndexProvider`):** which index or partition stores each type, and the redundant fields that
  are copied onto edges.
- **V1, the native JSON query language:** a flat list of numbered elements, such as start, typed and untyped
  entities, relations, quantifiers and property constraints. Its specification is in [docs/spec/v1](../docs/spec/v1).
- **The ASG (`AsgQuery`):** the query as a tree. Every stage after parsing (rewrite, validation, planning and
  translation) works on this tree.
- **Execution plans:** `Plan`, its `PlanOp`s and `PlanWithCost`. The planner produces them and the traversal
  translator consumes them.
- **The REST contract:** query and cursor requests, resource-info responses, and result types such as
  `AssignmentsQueryResult`, `Entity`, `Relationship` and `Property`.

## How it fits the architecture

```
fuse-model  <-- fuse-extension-api, fuse-core, fuse-asg, fuse-dv-*, fuse-service, extensions, examples
```

Every module speaks in these types. Because the module depends on nothing else here, an outside client or plugin can
use the query and result classes without pulling in the server.

## Inside

Packages are under `com.yangdb.fuse.model`:

| Package | Contents |
|---|---|
| `ontology` | `Ontology`, `EntityType`, `RelationshipType`, `Property`, `EnumeratedType`, and the `Ontology.Accessor` read API |
| `schema` | `IndexProvider`, `Entity`, `Relation`, `Props`, `Redundant`: the physical layout of each type |
| `query`, `query.entity`, `query.properties`, `query.quant`, `query.aggregation` | V1: `Query`, `Start`, `ETyped`, `EUntyped`, `EConcrete`, `Rel`, `Quant1`, `EProp`, `RelProp`, constraints |
| `asgQuery` | `AsgQuery`, `AsgEBase`: the query tree and its node wrapper |
| `execution.plan` | `Plan`, `PlanOp` and its subclasses (`EntityOp`, `RelationOp`, `GoToEntityOp`, …), `PlanWithCost` |
| `transport`, `transport.cursor` | REST requests: `CreateQueryRequest`, `CreateJsonQueryRequest`, one request class per cursor type |
| `resourceInfo` | the responses that describe stored queries, cursors and pages |
| `results` | `AssignmentsQueryResult`, `Assignment`, and the entities, relationships and properties they hold |
| `logical` | the logical graph model, used by graph-shaped results and the graph loader |

The module also publishes a **test-jar** of shared test ontologies and helpers, which many modules use in their
tests.

## Working on it

```bash
mvn -pl fuse-model test
```

These types travel over REST as JSON, so a renamed or removed field is a wire-format change.
- **V1 changes:** also update the JSON Schema in [docs/spec/v1](../docs/spec/v1). CI checks every example in it
  against the engine.
- **Model changes:** rebuild the modules that depend on this one, with `mvn install -pl fuse-model -am` and then the
  dependents, or run the whole build.

## See also

- [Ontology](../docs/info/components/ontology.md)
- [IndexProvider](../docs/info/components/IndexProvider.md)
- [The life of a query](../docs/tutorial/architecture/query-lifecycle.md)
