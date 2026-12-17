# yangdb (Python client for YANG-DB)

The client is hand-written (`yangdb.YangDB`, `yangdb.AsyncYangDB`; the generated code under `src/yangdb/_generated/` is
not used by it). It is **not on PyPI yet**; install from the repository:

```
pip install "git+https://github.com/YANG-DB/yang-db#subdirectory=clients/python"
```

Requires Python 3.11 or newer.

## Quick start

<!-- docs-test: cypher_run cypher_next_page_1 cypher_next_page_2 -->
```python
from yangdb import YangDB

db = YangDB("http://localhost:8888", api_key=None)       # api_key="ydb_..." when authentication is on
res = db.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons")
for row in res.rows():                                   # every page
    print(row)
```

`AsyncYangDB` has the same methods with `await` and `async for`. The full guide (connect, cursors and pages, budgets,
saved results, errors, versions) is
[docs/info/python-client.md](https://github.com/YANG-DB/yang-db/blob/main/docs/info/python-client.md).

The design is in
[docs/revival/PYTHON_CLIENT_DESIGN.md](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/PYTHON_CLIENT_DESIGN.md).

## Contributors

`src/yangdb/_generated/` is generated from the engine's OpenAPI spec and is never edited by hand. After the spec
changes, regenerate it with one command and commit the result (CI fails when it is stale):

```
pip install "openapi-python-client==0.30.0"
clients/python/scripts/generate.sh
```

Tests: `pip install -e "clients/python[dev]"` then `pytest clients/python`.
