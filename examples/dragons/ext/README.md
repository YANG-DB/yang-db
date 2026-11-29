# examples/dragons/ext (fuse-domain-dragons-ext)

`examples/dragons/ext` holds the code of the **Dragons sample domain**: the Guice bindings that the Dragons ontology
and index layout need, and an extension that adds the playground and the one-click tutorial data load.

Maven artifact: `com.yangdb:fuse-domain-dragons-ext`. It is built with the `examples` or `dragons-assembly` profile.
Architecture layer: L8. It depends on the whole engine: `fuse-service` and everything below it.
The full module map is in [the architecture tutorial](../../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **`DragonsModule`**, a Guice module listed in the shipped `application.conf`. It binds:
  - the index-provider factory (the physical layout of the Dragons indices);
  - the id generator (`BasicIdGenerator`, backed by an index);
  - the entity transformer that the CSV loader uses;
  - an extra cursor, `LogicalGraphHierarchyTraversalCursor`.
- **`DragonsExtension`**, found through `ServiceLoader`. It adds `DragonsPlaygroundRegistrar`, which serves:
  - `GET /dragons/swagger`: a Swagger UI page with every tutorial query, ready to run;
  - `POST /fuse/dragons/tutorial/load`: the whole tutorial setup in one call (id generator, ontology, indices and every
    CSV file).
- **Graph layout:** `DragonsOntologyGraphLayoutProviderFactory`.

The ontology, index provider and configuration files themselves are packaged by the distribution, from
`distribution/resources/assembly/Dragons`.

## How it fits the architecture

```
distribution (config: modules list + Dragons files)
      │
fuse-service ── loads DragonsModule (config) and DragonsExtension (ServiceLoader)
      │
Dragons queries run through the standard engine: /fuse/query/cypher/run, V1, GraphQL
```

This module shows how a **domain** plugs into YANG-DB: bind the domain's schema providers and id generator in a
module, and add domain routes with an extension. The engine itself has no Dragons-specific code.

## Working on it

```bash
mvn -P core,examples -pl examples/dragons/ext -am install
```

The playground's queries are in `src/main/resources/dragons/playground/openapi.json`. When you add or change one,
also check it with `docker/e2e/doc_queries.py`.

## See also

- [The Dragons tutorial](../../../docs/tutorial/sample/dragons/README.md)
- [The Docker quickstart](../../../docker/README.md)
