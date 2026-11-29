# fuse-dv

`fuse-dv` is a Maven aggregator with no code of its own. It groups the six modules that turn an ASG into results
from OpenSearch: planning, translation, execution and the OpenSearch backend. Together they implement the contracts
that [fuse-core](../fuse-core) defines.

The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## The modules

| Module | Role | In the query pipeline |
|---|---|---|
| [fuse-dv-asg](fuse-dv-asg) | ASG rewrites that need the physical schema; `M2AsgModule`, the shipped ASG pipeline | after parsing, before planning |
| [fuse-dv-epb](fuse-dv-epb) | the cost-based planner (EPB, Execution Plan Builder): ASG → cheapest plan | planning |
| [fuse-dv-gta](fuse-dv-gta) | plan → TinkerPop Gremlin traversal | when a cursor is created |
| [fuse-dv-core](fuse-dv-core) | drivers, cursors, physical schema, index creation and data loading, resource stores | the whole lifecycle; runs the traversal for each page |
| [fuse-dv-unipop](fuse-dv-unipop) | the OpenSearch backend for unipop: Gremlin steps → OpenSearch searches → vertices and edges | running the traversal |
| [fuse-dv-stat](fuse-dv-stat) | offline field statistics (histograms) for statistics-based cost estimation | offline; optional |

## How they fit together

```
          ASG (from fuse-asg)
              |
   fuse-dv-asg   schema-aware rewrites
              |
   fuse-dv-epb   cheapest plan  <── costs: count queries, or fuse-dv-stat histograms
              |
   fuse-dv-gta   Gremlin traversal
              |
   fuse-dv-core  cursor runs the traversal for each page
              |
   fuse-dv-unipop + unipop-core   steps -> OpenSearch searches (through fuse-opensearch-client)
```

The modules depend on each other in this order:
1. `fuse-dv-unipop`
2. `fuse-dv-core`
3. `fuse-dv-asg` and `fuse-dv-gta`
4. `fuse-dv-epb`

`fuse-dv-stat` is independent of the others. The configuration (`application.conf`) chooses which implementation of
each contract the server uses; see
[Configuration](../docs/tutorial/architecture/modules.md#configuration-how-the-pieces-are-chosen-at-runtime).

## Building

```bash
mvn -pl fuse-dv -amd test        # every fuse-dv module, plus the modules they depend on
```

The integration tests start an embedded OpenSearch node on port 9200. Stop any local OpenSearch on that port first,
or pass `-Dfuse.test.http.port=... -Dfuse.test.transport.port=...`.
