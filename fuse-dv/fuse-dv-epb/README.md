# fuse-dv-epb

`fuse-dv-epb` is the **cost-based query planner** (EPB, Execution Plan Builder). It turns a validated ASG into the
cheapest **plan**: an ordered list of operations that says which entity to start from, which way to walk each
relationship, and where to apply each filter.

Maven artifact: `com.yangdb:fuse-dv-epb`.
Architecture layer: L6. It depends on `fuse-model`, `fuse-core`, `fuse-asg`, `fuse-dv-core`, `fuse-dv-asg`,
`fuse-dv-unipop` and `fuse-dv-stat`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Searching for plans.** `BottomUpPlanSearcher` grows partial plans one step at a time. On each step it extends
  them, validates them, costs them, prunes them and selects among them.
- **OR queries.** `UnionPlanSearcher` splits a query with OR (a `some` quantifier) into branches, plans each branch,
  and joins the plans with a `UnionOp`.
- **Extending a plan** (`plan/extenders`): how a partial plan can grow. The shipped configuration uses
  `M1DfsRedundantPlanExtensionStrategy`, a chain of smaller extenders:
  - the initial one-entity plans;
  - one adjacent step;
  - `OPTIONAL` branches;
  - filters on redundant fields, which are copies of vertex properties stored on edges.
- **Costing** (`plan/estimation`): the shipped Dragons configuration (`EpbDfsCountBasedRedundantModule`) uses
  `CountCostEstimator`.
  - A plan's start entity and its filter are costed by **running a count query against OpenSearch**. The counts are
    cached.
  - A longer plan takes the cost of its prefix.
  - The pattern- and statistics-based estimators (`estimation/pattern`, `plan/statistics`) are the alternatives. They
    read histograms that [fuse-dv-stat](../fuse-dv-stat) computes.
- **Plan validation, pruning and selection:** `M1PlanValidator`, and the `pruners` and `selectors` packages.

## How it fits the architecture

```
fuse-asg / fuse-dv-asg ── ASG ──> fuse-dv-epb ── Plan (with cost) ──> fuse-dv-gta (traversal)
                                       │
                                       └── count queries / statistics (OpenSearch)
```

`StandardQueryDriver` (in `fuse-dv-core`) calls the planner when a query resource is created, so a query with no
valid plan fails at creation. To see the chosen plan, call `GET /fuse/query/:id/plan/print`, or `explain`.

## Inside

| Package (`com.yangdb.fuse.epb.plan`) | Contents |
|---|---|
| (root) | `BottomUpPlanSearcher`, `UnionPlanSearcher` and the other searchers |
| `extenders` | plan extension strategies (M1 DFS, redundant, optional, …) |
| `estimation`, `estimation.count`, `estimation.pattern`, `estimation.cache` | cost estimators and their cache |
| `statistics` | statistics providers: count-based, rule-based, histogram-based, or `NoStatsProvider` |
| `validation`, `pruners`, `selectors` | plan validity rules, pruning and selection |
| `modules` | the Guice modules that pick a combination, such as `EpbDfsCountBasedRedundantModule` and `EpbModuleM2` |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-epb -am test
```

A different planner is a different module listed in `application.conf`, together with the
`plan_extension_strategy_class` and `stats_provider_class` keys. To measure a planner change, use
[benchmarks/engine](../../benchmarks/engine), which records the OpenSearch operations and latency of every query.

## See also

- [Execution planner](../../docs/info/components/execution_planner.md)
- [Cost estimator](../../docs/info/components/cost_estimator.md)
