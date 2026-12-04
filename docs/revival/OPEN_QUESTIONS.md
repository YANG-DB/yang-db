# Open questions: decisions still to make

Questions that came up while building and that the owner has not decided yet. Each says what we know, the options,
and what would settle it. When one is decided, move it to the note or roadmap item that carries it out and delete it
here. Bugs stay in [KNOWN_ISSUES.md](KNOWN_ISSUES.md); this file is for choices.

## OQ2. Should CI survive Maven Central refusing the runner?

Raised 2026-12-03. Not decided.

Three runs failed their build while downloading a Maven plugin from Maven Central: two on #278 ("Too Many Requests
(429)", then "Network is unreachable") and one on #286 (the plugin could not be resolved, after a 9-minute attempt).
Re-running fixed the first; each failure cost a CI cycle. The workflow
([ci.yml](https://github.com/YANG-DB/yang-db/blob/main/.github/workflows/ci.yml)) could retry downloads
(`-Dmaven.wagon.http.retryHandler.count=3`), or keep the Maven cache after a failed run so the next run needs fewer
downloads. Either is a small change to the workflow, in its own PR.

Three in one day is more than a one-off; leaning towards doing it.
