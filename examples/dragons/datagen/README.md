# examples/dragons/datagen (fuse-domain-dragons-datagen)

`examples/dragons/datagen` is an offline **synthetic data generator** for the Dragons sample domain. It produces
large, realistic-looking graphs as CSV files: dragons, horses, persons, guilds and kingdoms, and the relationships
between them.

Maven artifact: `com.yangdb:fuse-domain-dragons-datagen`. It is built with the `examples` or `dragons-assembly`
profile.
Architecture layer: none at runtime. No other module depends on it, and it isn't part of the server; it uses
`fuse-test-framework` only in its tests.
The full module map is in [the architecture tutorial](../../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **The generator.** `generator/DataGenerator` has its own `main`. It reads a configuration file
  (`test.generator.properties`, `parameters.json`) and generates, in order:
  - the dragons graph, a scale-free graph built with a Barabási–Albert generator;
  - horses;
  - persons, with dragons and horses attached;
  - guilds, with persons attached;
  - kingdoms, with everything attached.

  Each generator writes CSV files that the engine's CSV loader can read.
- **The model** (`generator/model`): entities, relations and enums of the generated domain, with random names and
  dates (`datagen/utilities`, `datagen/dateandtime`).
- **A story-based dataset** (`datagen/storyoficeandfire`): `StoryOfIceAndFire` builds a smaller, scripted dataset in
  which entities act out events over time.

## How it fits the architecture

```
datagen (offline) ──CSV──> POST /fuse/load/... (fuse-dv-core CSV loader) ──> OpenSearch
```

It is a standalone tool. The tutorial data that ships with YANG-DB is a small fixed set; use this generator when you
need more data, or differently shaped data, for experiments. For benchmarks, `benchmarks/engine/scale_data.py` makes N
disjoint copies of the tutorial data instead, so that results can be compared between versions.

## Working on it

```bash
mvn -P core,examples -pl examples/dragons/datagen -am package
```

Run it with `com.yangdb.fuse.generator.DataGenerator <config.properties>`.
