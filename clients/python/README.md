# yangdb (Python client for YANG-DB)

Work in progress: the client is hand-written (`yangdb.YangDB`, `yangdb.AsyncYangDB`) over generated code under `src/yangdb/_generated/`; the
guide is still to come. It is **not on PyPI yet**; install from the repository:

```
pip install "git+https://github.com/YANG-DB/yang-db#subdirectory=clients/python"
```

Requires Python 3.11 or newer. The design is in
[docs/revival/PYTHON_CLIENT_DESIGN.md](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/PYTHON_CLIENT_DESIGN.md).

## Contributors

`src/yangdb/_generated/` is generated from the engine's OpenAPI spec and is never edited by hand. After the spec
changes, regenerate it with one command and commit the result (CI fails when it is stale):

```
pip install "openapi-python-client==0.30.0"
clients/python/scripts/generate.sh
```

Tests: `pip install -e "clients/python[dev]"` then `pytest clients/python`.
