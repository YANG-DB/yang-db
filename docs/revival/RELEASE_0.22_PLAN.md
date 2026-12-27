# Release 0.22.0 plan: stub (business entities and scale)

Status: **stub, 2026-12-26. Planned, not built, not started.** Nothing here is decided beyond the scope below. No cost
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
- **Join-transfer follow-ups** from [JOIN_TRANSFER_RESEARCH](JOIN_TRANSFER_RESEARCH.md) (candidates, each needs a design
  note and the owner's approval): measurement plan, far-side filter, sorted chunk ids, routing, bitmap for integer ids.

## Not decided

Order of the items, estimates, and whether F45 (SPARQL for standard tools) and S7 with vectors join: open.
