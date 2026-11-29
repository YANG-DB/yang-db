# fuse-dv-gta

`fuse-dv-gta` is the **plan → traversal translator** (GTA). It turns the planner's plan into an Apache TinkerPop
`GraphTraversal` (Gremlin), which the unipop layer then runs against OpenSearch.

Maven artifact: `com.yangdb:fuse-dv-gta`.
Architecture layer: L5. It depends on `fuse-model`, `fuse-core`, `fuse-asg`, `fuse-dv-core` and `fuse-dv-unipop`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Folding a plan into a traversal.** `M1PlanTraversalTranslator`, the configured translator, is a
  `ChainedPlanOpTraversalTranslator`: it walks the plan's operations in order and lets a translation strategy add
  Gremlin steps for each one. `M1PlanOpTranslationStrategy` sets the order of those strategies.
- **One strategy per plan operation** (`gta/strategy/discrete`):
  - entity, entity filter, relation and relation filter;
  - selection, which chooses the properties to return;
  - count, optional, where-by and aggregation filter;
  - `common/GoToEntityOpTranslationStrategy`, which jumps back to an earlier element.
- **Constraints.** A plan's filters become unipop predicates on the steps. `fuse-dv-unipop` later turns those
  predicates into OpenSearch queries.

## How it fits the architecture

```
fuse-dv-epb ── Plan ──> fuse-dv-gta ── GraphTraversal ──> unipop-core / fuse-dv-unipop ──> OpenSearch
```

`StandardCursorDriver` (in `fuse-dv-core`) calls the translator when a cursor is created. Each page then runs the
same traversal, or the next part of it.

## Inside

| Package (`com.yangdb.fuse.gta`) | Contents |
|---|---|
| `translation`, `translation.discrete` | `ChainedPlanOpTraversalTranslator`, `M1PlanTraversalTranslator` |
| `strategy.discrete` | the per-operation strategies the shipped configuration uses |
| `strategy.common`, `strategy.utils` | shared strategies, such as go-to-entity, and helpers |
| `strategy.promise`, `translation.promise` | the older "promise" family, kept as an alternative |
| `module` | `GtaModule`, `GtaFilterModule` |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-gta -am test
```

A new kind of plan operation needs three things: the `PlanOp` in `fuse-model`, an extender in `fuse-dv-epb` that
produces it, and a translation strategy here.
