## Plugins

YANG-DB plugins are found with Java's `ServiceLoader`, through the [`fuse-extension-api`](https://github.com/YANG-DB/yang-db/blob/main/fuse-extension-api/README.md) module. A plugin can add Guice
modules, REST routes and new query languages without changing core configuration.

- How to write one: [CONTRIBUTING.md, *Writing an extension*](https://github.com/YANG-DB/yang-db/blob/main/CONTRIBUTING.md#writing-an-extension)
- Where plugins fit in the engine: [the modules](../../tutorial/architecture/modules.md#fuse-extension-api-the-plugin-contract)
  and [where a new language joins the query pipeline](../../tutorial/architecture/query-lifecycle.md#other-languages)
- Working examples: `extensions/graphql` (the GraphQL language) and `extensions/mapping` (the mapping assistant,
  which has a plugin interface of its own for rules, namers, checks and recommenders:
  [its spec](../../spec/mapping/SPEC.md#5-plugins))
