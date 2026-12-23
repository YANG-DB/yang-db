# Test configs

Hand-run engine configs, kept next to `fuse-service`. No Java test, Maven plugin or CI step loads them by name
(checked 2026-12-23: a search of the repository for each file name finds only this folder). The automated tests use
`fuse-service/src/test/resources/config/application.conf` instead. Start a server on one of these with
`FuseRunner <path-to-conf>`.

## Why six of them set `opensearch.default_search_size = 5000`

`opensearch.default_search_size` is the scan cap (KNOWN_ISSUES Q69): the most rows a step with no limit of its own
reads. The engine default is 10,000,000 (`fuse-service/src/test/resources/config/application.conf`, the Dragons
distribution config). These six configs set it to 5,000 so that a manual run on a small data set fails fast, and a
query that scans without a limit meets the cap's refusal instead of reading everything:

- `application.engine2.dev.conf`
- `application.engine2.dev.M2.conf`
- `application.engine2.dev.M2.discrete.conf`
- `application.engine2.dev.M2.discrete.count.conf`
- `application.engine3.dev.conf`
- `application.test.engine3.m1.dfs.knowledge.public.conf`

A run on one of them that reads more than 5,000 rows without a limit therefore shows the scan-cap refusal
(`scan limit reached: more than opensearch.default_search_size=5000 rows read`), which is the cap working, not an
engine defect. To reproduce the engine's default behaviour, raise the value or use the shipped
`application.conf`.

No automated test needs the 5,000 value (none loads these files), so the values are left as they were; changing them
would need a manual run on each engine to prove it safe.
