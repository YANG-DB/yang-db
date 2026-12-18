# fuse-test

`fuse-test` is a Maven aggregator with no code of its own. It holds the shared test infrastructure:

| Module | Role |
|---|---|
| [fuse-test-framework](fuse-test-framework) | an embedded OpenSearch node, index and mapping setup, and test-data populators for integration tests |

Engine modules use it in test scope only. Nothing in it ships with the server.

The end-to-end tests of a running server are not here: they are in [docker/e2e](../docker/e2e), and the benchmark is
in [benchmarks/engine](../benchmarks/engine). The full module map is in
[the architecture tutorial](../docs/tutorial/architecture/modules.md).
