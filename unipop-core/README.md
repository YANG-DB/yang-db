# unipop-core

`unipop-core` is a vendored fork of the [Unipop](https://github.com/unipop-graph/unipop) library. It implements
Apache TinkerPop's `Graph` API on top of pluggable **controllers**, instead of an in-memory store. YANG-DB runs its
Gremlin traversals on this graph, and `fuse-dv-unipop` supplies the controllers that send each step to OpenSearch.

Maven artifact: `com.yangdb:unipop-core`, on TinkerPop 3.2.5.
Architecture layer: L0, the bottom layer; it depends on no other module in this repository.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **`UniGraph`:** a TinkerPop `Graph` with no storage of its own. Each read or write becomes a query to the
  controllers it was given.
- **Batched steps:** `UniGraphStartStep`, `UniGraphVertexStep` and the other steps collect many traversers and serve
  them with one controller call. For YANG-DB that means one OpenSearch search per batch, not per vertex.
- **Query and predicate model:** search, vertex, aggregation and mutation queries, and the predicates and property
  schemas that controllers translate into their backend's queries.

## How it fits the architecture

```
fuse-dv-gta   builds a Gremlin traversal from the plan
      |
unipop-core  runs it: steps -> controller queries
      |
fuse-dv-unipop  controllers: queries -> OpenSearch searches
```

## Inside

| Package (`org.unipop`) | Contents |
|---|---|
| `structure` | `UniGraph`, `UniVertex`, `UniEdge`, `UniElement` |
| `process`, `process.start`, `process.vertex`, `process.predicate` | the replacement steps and strategies, and predicates |
| `query`, `query.controller`, `query.search`, `query.aggregation`, `query.mutation` | the queries passed to controllers, and the controller interfaces |
| `schema.element`, `schema.property`, `schema.property.type` | element and property schemas: how fields map to graph properties |
| `common.valueSuppliers` | value suppliers, such as the growing bulk sizes (`unipop.bulk.*`) |
| `virtual` | virtual (computed) vertices |

## Working on it

```bash
mvn -pl unipop-core test
```

The library upstream is unmaintained, and this fork carries YANG-DB's changes. The engine depends on TinkerPop 3.2.5
through this module, so moving to a newer TinkerPop starts here. Whether that is worth doing, and the dependency
cleanup that is worth doing now, are in [TINKERPOP_UPGRADE.md](TINKERPOP_UPGRADE.md).
