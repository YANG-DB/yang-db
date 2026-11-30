# extensions

`extensions` is a Maven aggregator for the **extensions that ship with YANG-DB**. Each extension is a plugin that
implements the [extension API](../fuse-extension-api) and is found at start-up through `ServiceLoader`. An extension
adds query languages, Guice modules and REST routes without changing the core.

| Module | Adds |
|---|---|
| [graphql](graphql) | the GraphQL query language, ontology ↔ GraphQL SDL, and GraphQL routes |
| [mapping](mapping) | the mapping assistant: suggests an ontology and index provider for existing indices (`/fuse/mapping`), with a plugin interface of its own (ROADMAP F32) |

They are built with the default `core` profile and packaged into the distribution.

An extension that lives outside this repository works the same way: depend on `fuse-extension-api`, implement
`YangDbExtension`, list the class in `META-INF/services`, and put the jar on the server's classpath. See
[Plugins](../docs/info/components/plugins.md) and
[the architecture tutorial](../docs/tutorial/architecture/modules.md).
