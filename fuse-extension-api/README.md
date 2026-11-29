# fuse-extension-api

`fuse-extension-api` is the small, stable contract that a YANG-DB extension compiles against. An extension can add
query languages, Guice modules and REST routes without depending on the server's internals.

Maven artifact: `com.yangdb:fuse-extension-api`.
Architecture layer: L1; it depends only on `fuse-model`.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Defining the extension SPI.** An extension implements `YangDbExtension` and names its class in
  `META-INF/services/com.yangdb.fuse.extension.YangDbExtension`. The server finds it with `ServiceLoader`. The
  extension provides:
  - `modules()`: Guice modules;
  - `joobyModules()`: modules for the Jooby web framework;
  - `registrars()`: REST routes, as `AppRegistrar`s.
- **Registering query languages.** `QueryLanguages.register(binder, "mylang").to(MyTransformer.class)` adds a
  `QueryTransformer` that turns the language's text into an ASG. The server then serves
  `/fuse/query/mylang[/run]` with no other change.
- **Keeping the contract small.** The module has five types. Anything beyond them is server internals and can change
  between releases.

## How it fits the architecture

```
fuse-model <-- fuse-extension-api <-- fuse-core          (binds the language map)
                                  <-- fuse-service       (discovers extensions, mounts their routes)
                                  <-- extensions/graphql, examples/dragons/ext  (implement it)
```

Extensions are discovered at start-up, alongside the Guice modules listed in `application.conf`. GraphQL and the
Dragons playground both arrive this way, and neither appears in the configuration's module list.

## Inside

| Type | Role |
|---|---|
| `extension/YangDbExtension` | the `ServiceLoader` interface |
| `extension/QueryLanguages` | the Guice `MapBinder` from a language name to its transformer |
| `dispatcher/query/QueryTransformer` | the transformer interface (text → ASG) |
| `services/appRegistrars/AppRegistrar` | adds routes to the Jooby app |
| `dispatcher/urlSupplier/AppUrlSupplier` | builds resource URLs, for use in routes |

## Working on it

```bash
mvn -pl fuse-extension-api install
```

Changing these types breaks every extension, inside this repository and outside it, so extend them rather than
change them. A working example to copy: [extensions/graphql](../extensions/graphql).

## See also

- [Plugins](../docs/info/components/plugins.md)
- [Query languages](../docs/info/components/query_language.md)
