"""Live checks of the client against a running engine with the tutorial data loaded (docker/e2e/doc_queries.py
--load). Skipped unless YANGDB_URL is the engine root, e.g. ``YANGDB_URL=http://localhost:8888``; YANGDB_OPENSEARCH is
OpenSearch (default http://localhost:9200). Each test also runs the doc_queries.py check it ports, so both agree on the
same engine."""

from __future__ import annotations

import json
import os
import sys
import urllib.request

import pytest

import yangdb

URL = os.environ.get("YANGDB_URL")
OPENSEARCH = os.environ.get("YANGDB_OPENSEARCH", "http://localhost:9200")
E2E_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", "..", "docker", "e2e"))

HERE = os.path.dirname(os.path.abspath(__file__))


def pytest_collection_modifyitems(config, items):
    if URL:
        return
    skip = pytest.mark.skip(reason="set YANGDB_URL to run the live e2e")
    for item in items:
        if str(item.path).startswith(HERE + os.sep):
            item.add_marker(skip)


@pytest.fixture(scope="session")
def db():
    with yangdb.YangDB(URL, timeout=600) as client:
        yield client


@pytest.fixture(scope="session")
def fuse():
    return URL.rstrip("/") + "/fuse"


@pytest.fixture(scope="session")
def doc_queries():
    """docker/e2e/doc_queries.py, whose checks the tests port"""
    if E2E_DIR not in sys.path:
        sys.path.insert(0, E2E_DIR)
    import doc_queries as module
    return module


@pytest.fixture(scope="session")
def opensearch():
    """``opensearch(method, path, body=None)``: a JSON call to OpenSearch"""
    return _opensearch


def _opensearch(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(OPENSEARCH + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read() or b"null")
