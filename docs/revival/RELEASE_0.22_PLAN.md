# Release 0.22.0 plan: stub (business entities and scale)

Status: **stub, 2026-12-26 (the projection split added 2026-12-27). Planned, not built, not started.** Nothing here is decided beyond the scope below. No cost
figures yet: re-estimate from the [0.20.0 plan](RELEASE_0.20_PLAN.md) before starting.

## Theme

**Business entities and scale.** On 2026-12-26 the owner made [0.21.0](RELEASE_0.21_PLAN.md) multi-engine only and moved
these items here; they had been proposed for "0.21.0" by the 0.20.0 plan.

## Scope (from the owner's decision)

- **F48:** R2RML and RML mappings imported; the mapped graph exported as N-Triples or Turtle.
- **F49:** constraints (unique keys, foreign keys, cardinality) declared on mappings, used by the planner.
- **F51.3:** business entities aggregated from events and materialized with an OpenSearch transform (Filter entities,
  F51.1, are already released).
- **Terraform part 2** and **the 1 TB multi-node, multi-engine run on EC2**: sizing plan in
  [SIZING_1TB](../benchmarks/SIZING_1TB.md); Terraform part 1 is merged. Needs the AWS window (the owner's word and an
  approval click for each run).
- **OpenTelemetry step 1:** traces for a query and the same metrics as OTLP. Today the engine emits only
  Prometheus-format metrics.
- **F18:** aggregations in graph queries, moved here by the owner on 2026-12-26 (not in 0.21.0). Cypher `count` / `sum` /
  `avg` with grouping, pushed down as OpenSearch aggregations. Today `RETURN` refuses every alias and expression.
  Estimate (not measured): about 5 units, about $50 (range $35-80), Opus, a design note first; a count-only first slice
  is about $25-35. Cursors and projections would refuse aggregate rows in the first version. F51.3's transforms do not
  depend on it; the telemetry rollup idea does (reading rollup rows needs it to add them up).
- **Projection split across engines, as a redesign (owner, 2026-12-27; moved from 0.21.0):** one projection saved by several
  engines, each into its own projection index. The AWS slicing run ([SLICING_5M](../benchmarks/SLICING_5M.md), 5,000,000 rows,
  3 data nodes, one round, no engine overhead) saved 44,425 rows/s with 1 worker into one shared index and 42,601 with 8; with an
  index per worker and load-order ranges 46,557 and 133,626. The reading (not proof): writers beyond 2 gain nothing while the
  projection is one index, so the split needs an index per engine, which changes how projections are stored and read back.
  Needs a design note first: the slice field, how to cut (load-order ranges, not the PIT slice, which made reads dearer), the shared
  snapshot, row numbering and read-back across indices, takeover per slice ([F35_PR_C_DESIGN](F35_PR_C_DESIGN.md) lists what PR C
  already keeps for it). Estimate: not measured. Not measured either: real engines, domain CPU, other sizes and settings.
  Design note (proposal, nothing built): [F35_PROJECTION_SPLIT_DESIGN](F35_PROJECTION_SPLIT_DESIGN.md).
- **Join-transfer follow-ups** from [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md) (candidates, each needs a design
  note and the owner's approval): measurement plan, far-side filter, sorted chunk ids, routing, bitmap for integer ids.

## Not decided

Order of the items, estimates, and whether F45 (SPARQL for standard tools) and S7 with vectors join: open.
