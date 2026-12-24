# examples

`examples` is a Maven aggregator for the **sample domains**: code that shows how a domain plugs into YANG-DB, kept
out of the engine itself. It is built only with the `examples` or `dragons-assembly` profile, so `mvn install` with
the default `core` profile skips it.

| Module | Role |
|---|---|
| [dragons/ext](dragons/ext) | the Dragons domain's Guice module, playground and one-click tutorial load |
| [dragons/datagen](dragons/datagen) | an offline generator of synthetic Dragons data |

Each domain has an interactive page: [Dragons](https://yang-db.github.io/yang-db/examples/dragons/),
[Flights](https://yang-db.github.io/yang-db/examples/flights/), [IMDb](https://yang-db.github.io/yang-db/examples/imdb/),
[Fraud](https://yang-db.github.io/yang-db/examples/fraud/) and [Offshore Leaks](https://yang-db.github.io/yang-db/examples/icij/) (sources in [docs/examples](../docs/examples)).
[imdb](imdb) is a loader for IMDb's non-commercial files (the repository ships no IMDb data) with a generated stand-in
for tests; it needs no Maven module. The Python samples ([flights](flights), [otel](otel), [openalex](openalex),
[fraud](fraud), [icij](icij)) are loaded by scripts, not built by Maven.

See [dragons](dragons) for the domain as a whole, and
[the architecture tutorial](../docs/tutorial/architecture/modules.md) for how the modules fit together.

```bash
mvn install -P core,examples          # engine + examples
mvn install -P core,dragons-assembly  # engine + examples + the runnable distribution
```
