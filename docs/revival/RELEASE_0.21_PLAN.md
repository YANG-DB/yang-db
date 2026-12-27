# Release 0.21.0 plan: stub (multi-engine)

Status: **stub, 2026-12-25. Planned, not built, not started.** Nothing here is decided beyond the scope below. Cost
figures are **estimates**; where the [0.20.0 plan](RELEASE_0.20_PLAN.md) states none, the text says "re-estimate".

## Theme

**Multi-engine: cursors that survive a change of engine task, and one projection split across engines.** The owner
combined the two items into one dedicated release on 2026-12-25 and moved both out of 0.20.0.

**Decided 2026-12-26 (owner): 0.21.0 is multi-engine only.** Business entities and scale (F48, F49, F51.3, Terraform
part 2, the 1 TB run) and OpenTelemetry step 1 moved to 0.22.0 ([RELEASE_0.22_PLAN](RELEASE_0.22_PLAN.md), stub).

**Already merged on main for 0.21.0 (not part of the multi-engine scope, they ship with it):** Q60 read-back of the
saved plan on a running engine (#575), Q86 (#570), Q87 (#576), Q89 (#572), Q92 (#574), plus Q75, Q84, Q85. Details in
[KNOWN_ISSUES](KNOWN_ISSUES.md).

## Item 1. F35.3b PR B and C: continue a cursor on another task

- **What:** a cursor open on one engine task continues on another task, or after a restart, on the same Point in Time,
  skipping rows already returned; an owner-and-heartbeat lease keeps two tasks from both taking it. Design and what was
  built: [F35_DURABLE_CURSORS](F35_DURABLE_CURSORS.md).
- **PR A** (the saved plan read back) is merged. **PR B** is built: the lease, the replay, and cursor ids that two tasks can't both give
  (the race was reproduced, then fixed). Checked with two engine containers in Docker, not on AWS: the **8-check AWS verification list is
  all "not run"**, so keep sticky sessions on until it is.
- **PR C, open:** the cursors that still answer 409 on another task (graph, count, find paths, neighbourhood, projection, queries with inner queries, plans with a join). Whether any is worth building is not decided.
- **Decided 2026-12-26:** while the first task's lease runs, another task refuses with 409 and a retry hint; it takes over after the
  heartbeat expires.
- **Estimate:** earlier estimate, about 5 units / $50 at the Opus rate (range $37-75, 1.6 hours), the largest single
  risk of the old 0.20.0 plan. Re-estimate before starting.

## Item 2. One projection split into slices across engines (research; moved to 0.22.0 on 2026-12-27)

- **Moved (owner, 2026-12-27):** the AWS run ([SLICING_5M](../benchmarks/SLICING_5M.md)) showed no gain beyond 2 writers into one shared projection index (44,425 rows/s with 1 worker, 42,601 with 8) and a gain with an index per worker (46,557 to 133,626). The split is now a redesign with a projection index per engine, in [0.22.0](RELEASE_0.22_PLAN.md). It is no longer part of 0.21.0.

- **What:** a research item, not a build decision. Can one large projection be cut into disjoint slices, run on several
  engines at once and give the same target index faster, in proportion to the number of engines, until a measured limit?
- **Known:** a cursor lives on the engine that created it, so one projection cannot use a second engine today; many
  unrelated projections at once already spread across engines. The full question list, hypotheses and method are in
  item 11 and the candidates table of the 0.20.0 plan. Whether the engine or OpenSearch limits a projection on the
  3-node domain is not measured.
- **Local prototype: done** (2026-12-25, #568), one OpenSearch node on a laptop, medians of 3:
  [MULTI_ENGINE_DISJOINT](../benchmarks/MULTI_ENGINE_DISJOINT.md). A projection of 600,500 rows took 21.5 s on one
  engine, 12.8 s as 2 slices (1.68x) and 13.5 s as 3 (1.59x; OpenSearch near its CPU limit). An `OR` of 2 branches
  went from 6.6 s to 4.0 s on 2 engines, of 3 branches from 9.8 s to 6.9 s on 3. Every run was row-exact; overlapping
  `OR` branches returned 6,076 rows twice (exact only after the client removes repeats); slices scattered over the index
  gained nothing (0.93x, 0.83x) while slices contiguous in load order gained 1.68x and 1.59x. Garbage collection was
  about a third of the single projection's time, so part of the gain may be the second heap. Recommendation: do not
  build slicing before the N = 1, 2, 3 runs on AWS; a "run N projections at once" helper needs no engine change.
- **Still open:** AWS runs, several nodes or shards, other CPU and heap settings (all not measured). Found on the way:
  KNOWN_ISSUES Q82 (seen again), Q90, and Q88 (a delete that answers 500 once the engine has been up 30 minutes).
- **Needs:** the AWS window (the owner's word and an approval click for each run).
- **Estimate:** the AWS runs and any build: re-estimate.

## Not decided

Nothing open. OpenTelemetry step 1 moved to 0.22.0 (owner, 2026-12-26); the old sequencing constraint with F35.3b
(both touch `fuse-service`) is gone.
