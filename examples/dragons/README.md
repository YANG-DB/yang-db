# examples/dragons

**Dragons** is YANG-DB's sample domain: a small fantasy world of dragons, persons, horses, guilds and kingdoms, with
relationships such as `Fire`, `Freeze`, `Own` and `Know`. The quickstart, the playground, the tutorial, the e2e tests
and the benchmark all use it.

This folder holds the domain's code. It isn't a Maven module itself.

**Interactive page:** [the Dragons example](https://yang-db.github.io/yang-db/examples/dragons/) shows the schema, the
indices behind it and the tutorial's queries, runs them on your engine, and walks through a projection (save a query's
rows, summarise, break down and page through them). Without an engine it shows recorded results. Source:
[docs/examples/dragons](../../docs/examples/dragons/index.html); from a clone, open [tutorial.html](tutorial.html).

| Module | Role |
|---|---|
| [ext](ext) | `DragonsModule`, which binds the Dragons index layout and id generator, and `DragonsExtension`, which adds the playground and the one-click tutorial load |
| [datagen](datagen) | an offline generator of large synthetic Dragons graphs, as CSV |

**Where the rest of the domain lives:**
- **The ontology, index provider and configuration:**
  [distribution/resources/assembly/Dragons](../../distribution/resources/assembly/Dragons).
- **The tutorial and its CSV data:** [docs/tutorial/sample/dragons](../../docs/tutorial/sample/dragons).

To build a new domain, follow the same split:
1. Write the schema files (ontology and index provider).
2. Write a small module that binds them.
3. Optionally, add an extension for domain-specific routes.
