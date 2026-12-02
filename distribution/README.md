# distribution (fuse-domain-dragons-assembly)

`distribution` **packages the runnable YANG-DB server**. It collects the engine's jars, the Dragons sample
configuration and the start scripts into `distrib/dragon`, the folder that the Docker image and the release download
are built from.

Maven artifact: `com.yangdb:fuse-domain-dragons-assembly`, a `pom` module. It is built with the `dragons-assembly`
profile.
Architecture layer: L9, the top layer. It depends on every runtime module, and contains no engine code.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Assembling the server:**
  - It copies every runtime jar into `distrib/dragon/lib`.
  - With `maven-assembly`, using the descriptors in [assembly](assembly), it lays out the configuration, the schema
    files, the static assets and the scripts.
  - It also builds a zip of the same folder.
- **The shipped configuration**
  (`resources/assembly/Dragons/config/application.test.engine3.m1.dfs.dragons.public.conf`, which becomes
  `config/application.conf`). It lists:
  - the Guice modules to load;
  - the class chosen for each engine contract;
  - the OpenSearch connection: `opensearch.hosts`, which is `opensearch`, the Docker service name, and the port.
    Set `opensearch.http.port` to choose the port; without it, the older `opensearch.port` (9300) minus 100 is used;
  - the paging mode (`opensearch.paging.mode`: `scroll` or `pit`).
- **The Dragons schema:** `ontology/Dragons.json` (logical) and `indexProvider/DragonsIndexProvider.conf` (physical),
  plus index templates for the `fuse_system` index and the engine-log indices.
- **Start scripts** (`resources/scripts/standard`): `start-fuse-service.sh` (and `.bat`). The script starts the engine
  on JDK 21 with the `--add-opens` flags it needs.
- **Logging:** `logback.xml`.
- **A packaging test:** `DistributionGraphQLTest` runs GraphQL on exactly the classpath that `lib/` ships, to catch
  jar conflicts that the module tests can't see.

## How it fits the architecture

```
all runtime modules + examples/dragons/ext ──> distribution ──> distrib/dragon ──> docker/Dockerfile (image)
                                                                      └──> release download (.tar.gz)
```

The configuration here decides how the modules are assembled at runtime; see
[Configuration](../docs/tutorial/architecture/modules.md#configuration-how-the-pieces-are-chosen-at-runtime). To
connect the server to another cluster, or to switch on Point in Time paging, edit `config/application.conf` in the
assembled folder.

## Working on it

```bash
mvn install -P core,dragons-assembly -DskipTests      # builds distrib/dragon
distrib/dragon/start-fuse-service.sh                    # JDK 21; set opensearch.hosts in config/application.conf first
cd docker && ./buildDocker.sh Dragons                   # or build the Docker image from it
```

The `visualize` endpoints (an ontology, a query, its ASG or plan, a page of results, as SVG) run Graphviz's `dot`
command. The Docker image has it. To run the distribution without Docker, install Graphviz (`apt-get install graphviz`,
`brew install graphviz`), or those endpoints answer 503 (KNOWN_ISSUES A13). Nothing else needs it.

## See also

- [docker/README.md](../docker/README.md)
- [PROJECT.md](../PROJECT.md)
