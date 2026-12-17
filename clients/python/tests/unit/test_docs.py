"""The ```python blocks of the client's documentation run against the client, so the docs cannot drift from it.

Each block is preceded by a comment that names what it runs against: ``<!-- docs-test: cypher_run cursor_create -->``
lists the recorded engine answers (tests/recorded/data, see replay.py) the block's calls get, in order, per route (the
last answer repeats); ``version=0.17.1`` makes the mock engine report that version; ``skip`` leaves a block out (none do
today). A python block with no such comment fails the test. The blocks of one file share a namespace, in order, like the
cells of a notebook; ``db`` (a client) and ``embed`` (a stand-in for the reader's embedding function) are given.
"""

from __future__ import annotations

import re
import warnings
from pathlib import Path

import httpx
import pytest
from conftest import URL, Engine, envelope, jresp
from replay import key as recorded_key
from replay import response as recorded_response

import yangdb
import yangdb.aio
import yangdb.client

ROOT = Path(__file__).resolve().parents[4]
DOC_FILES = [
    "clients/python/README.md",
    "docs/info/python-client.md",
    "docs/info/query-vectors.md",
    "docs/tutorial/sample/dragons/traversal-budgets.md",
]

PAPERS = {"ont": "Papers", "entityTypes": [{"eType": "Paper", "properties": ["id", "embedding", "title"]},
                                           {"eType": "Author", "properties": ["name"]}],
          "relationshipTypes": [{"rType": "authored"}],
          "properties": [{"pType": "embedding", "type": "knn_vector(384, cosinesimil, lucene)"},
                         {"pType": "title", "type": "string"}, {"pType": "name", "type": "string"}]}
# answers the docs need that no recording has (the recordings are of the Dragons data)
SYNTHETIC = {"papers_ontology": ("GET /fuse/catalog/ontology/Papers", lambda: jresp(200, envelope(PAPERS)))}

BLOCK = re.compile(r"```python\n(.*?)```", re.DOTALL)
MARKER = re.compile(r"<!--\s*docs-test:((?:(?!-->).)*)-->\s*$", re.DOTALL)


def blocks(path: Path):
    """(line, marker words or None, code) of every python block of a file."""
    text = path.read_text()
    out = []
    for m in BLOCK.finditer(text):
        marker = MARKER.search(text[:m.start()])
        out.append((text.count("\n", 0, m.start()) + 1, marker.group(1).split() if marker else None, m.group(1)))
    return out


def norm(method: str, path: str) -> str:
    """The route with the ids of a query and a cursor blanked, so a doc may use any id."""
    parts = path.split("/")
    if parts[1:3] == ["fuse", "query"] and len(parts) > 3 and parts[3] not in ("", "cypher", "v1"):
        parts[3] = "*"
        if len(parts) > 5 and parts[4] == "cursor":
            parts[5] = "*"
    return f"{method} {'/'.join(parts)}"


class DocEngine(Engine):
    """The mock engine of conftest, matching routes without the query and cursor ids."""

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        key = norm(request.method, request.url.path)
        if key == "GET /fuse/version" and key not in self.routes:
            return httpx.Response(200, text=self.version, headers={"content-type": "text/plain"})
        answer = self.routes.get(key)
        if answer is None:
            return jresp(404, {"errorCode": "NotFound", "errorDescription": "no recorded answer for " + key})
        return answer.pop(0) if len(answer) > 1 else answer[0]


def engine_for(words: list[str]) -> DocEngine:
    routes: dict[str, list[httpx.Response]] = {}
    version = None
    for word in words:
        if word.startswith("version="):
            version = word.split("=", 1)[1]
        elif word in SYNTHETIC:
            route, make = SYNTHETIC[word]
            routes.setdefault(route, []).append(make())
        else:
            method, path = recorded_key(word).split(" ", 1)
            routes.setdefault(norm(method, path), []).append(recorded_response(word))
    return DocEngine(routes) if version is None else DocEngine(routes, version=version)


@pytest.fixture
def mocked(monkeypatch):
    """Every client the docs build talks to ``state['engine']``; the clients are kept in ``state['clients']``."""
    state: dict = {"engine": DocEngine({}), "clients": []}

    def handler(request):
        return state["engine"](request)

    class SyncClient(httpx.Client):
        def __init__(self, **kwargs):
            kwargs.pop("verify", None)  # a docs path to a CA bundle does not exist here
            kwargs.pop("transport", None)
            super().__init__(transport=httpx.MockTransport(handler), trust_env=False, **kwargs)
            state["clients"].append(self)

    class AsyncClient(httpx.AsyncClient):
        def __init__(self, **kwargs):
            kwargs.pop("verify", None)
            kwargs.pop("transport", None)
            super().__init__(transport=httpx.MockTransport(handler), trust_env=False, **kwargs)
            state["clients"].append(self)

    monkeypatch.setattr(yangdb.client.httpx, "Client", SyncClient)  # the httpx module is shared; undone after the test
    monkeypatch.setattr(yangdb.aio.httpx, "AsyncClient", AsyncClient)
    return state


def run_file(rel: str, state: dict) -> int:
    ns: dict = {"__name__": "docs", "embed": lambda text: [0.0] * 384, "db": yangdb.YangDB(URL)}
    ran = 0
    for line, marker, code in blocks(ROOT / rel):
        assert marker is not None, f"{rel}:{line}: a python block needs a <!-- docs-test: ... --> comment before it"
        if "skip" in marker:
            continue
        state["engine"] = engine_for(marker)
        with warnings.catch_warnings():
            warnings.simplefilter("error", yangdb.VersionMismatchWarning)
            try:
                exec(compile(code, f"{rel}:{line}", "exec"), ns)  # noqa: S102
            except Exception as exc:  # name the block, not just the line inside it
                raise AssertionError(f"{rel}: the python block at line {line} failed: {exc!r}") from exc
        ran += 1
    return ran


@pytest.mark.parametrize("rel", DOC_FILES)
def test_every_python_block_of_the_docs_runs(rel, mocked, capsys):
    assert run_file(rel, mocked) >= 1


def test_the_guide_has_blocks_for_the_whole_client(mocked):
    # the guide must show the main entry points, so a method added without docs is noticed in review
    text = (ROOT / "docs/info/python-client.md").read_text()
    for name in ("YangDB", "AsyncYangDB", "cypher(", "v1(", "cursor(", "pages(", "projection(", "aggregate(",
                 "ontologies(", "knn_dimension(", "Budget(", "Rank(", "Knn(", "BudgetExceeded", "VersionMismatchError"):
        assert name in text, name
    # every exception the client exports is in the errors table
    for exc in ("BadRequest", "Unauthorized", "Forbidden", "NotFound", "Conflict", "UnsupportedMediaType",
                "BudgetExceeded", "NeighbourhoodTooLarge", "Unprocessable", "ServerError", "TransportError",
                "VersionMismatchError", "VersionMismatchWarning"):
        assert f"`{exc}`" in text, exc
        assert hasattr(yangdb, exc)


def test_the_connect_block_sends_the_key_and_the_basic_login(mocked):
    code = blocks(ROOT / "docs/info/python-client.md")[0][2]
    exec(compile(code, "connect", "exec"), {})  # noqa: S102
    plain, keyed, basic = mocked["clients"][-3:]
    assert "authorization" not in plain.headers and str(plain.base_url) == "http://localhost:8888/fuse/"
    assert keyed.headers["authorization"] == "ApiKey ydb_..."
    assert isinstance(basic.auth, httpx.BasicAuth)


def test_the_docs_budget_block_raises_with_the_budget_fields(mocked):
    # the doc prints exc.budget, exc.limit and exc.hop: they must be there on the recorded refusal
    mocked["engine"] = engine_for(["budget_refused_run"])
    db = yangdb.YangDB(URL)
    owners = {"ont": "Dragons", "name": "owners", "elements": []}
    with pytest.raises(yangdb.BudgetExceeded) as refused:
        db.v1(owners, cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3)), page_size=100)
    assert (refused.value.budget, refused.value.limit) == ("maxNodes", 3) and refused.value.hop
