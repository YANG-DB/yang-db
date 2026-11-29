# extensions/graphql (fuse-extension-graphql)

`extensions/graphql` adds **GraphQL** to YANG-DB as an extension. It provides GraphQL as a query language, generates
a GraphQL schema from an ontology, and imports a GraphQL SDL schema as an ontology. It is the reference example of a
plugin built only on the [extension API](../../fuse-extension-api).

Maven artifact: `com.yangdb:fuse-extension-graphql`, on graphql-java 24.
Architecture layer: L8. It depends on `fuse-model`, `fuse-core`, `fuse-extension-api`, `fuse-dv-core` and
`fuse-service`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Registering itself.** `GraphQLExtension` is listed in
  `META-INF/services/com.yangdb.fuse.extension.YangDbExtension`, so the server finds it at start-up with no
  configuration change. It contributes:
  - `GraphQLModule`, which registers the language `graphQL` → `AsgGraphQLTransformer`;
  - a GraphQL cursor (`GraphQLTraversalCursor`), which shapes results the way the GraphQL query asked for;
  - routes (`GraphQLControllerRegistrar`):
    - `POST /fuse/query/graphQL` and `GET|POST /fuse/query/graphQL/run` run a query;
    - `POST /fuse/graphql/ontology/:id` imports an SDL schema as an ontology.
- **GraphQL → ASG** (`translator`, `asg`):
  1. `OntologyToGraphQLSdl` builds an executable GraphQL schema from the ontology.
  2. `GraphQL2QueryTransformer` runs the query against that schema, using the wiring in `translator/wiring`, to build
     a V1 query.
  3. That query then joins the normal pipeline: rewrite, validate, plan, run.
- **SDL → ontology:** `GraphQLToOntologyTransformer`.

## How it fits the architecture

```
fuse-service ──ServiceLoader──> GraphQLExtension ──> QueryLanguages ("graphQL")
                                                  └─> routes, GraphQL cursor
GraphQL text ──> V1 / ASG ──> the same pipeline as Cypher and V1 (fuse-asg, fuse-dv-*)
```

## Inside

| Package (`com.yangdb.fuse.graphql`) | Contents |
|---|---|
| (root) | `GraphQLExtension`, `GraphQLModule` |
| `translator`, `translator.wiring` | ontology ↔ SDL, GraphQL → query, the data-fetcher wiring for where-clauses and constraints |
| `asg` | `AsgGraphQLTransformer`, the `QueryTransformer` the language registry uses |
| `cursor` | the GraphQL cursor and its request type |
| `services`, `services.controllers` | the route registrar and controllers |

## Working on it

```bash
mvn -pl extensions/graphql -am test
```

To write a new query-language extension, copy this module's shape: an implementation of `YangDbExtension`, a Guice
module that calls `QueryLanguages.register(...)`, and a `META-INF/services` entry.
