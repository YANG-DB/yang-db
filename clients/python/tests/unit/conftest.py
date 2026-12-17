"""Shared helpers: one test body runs against the sync and the async client through httpx.MockTransport."""

from __future__ import annotations

import asyncio
import inspect
import json
from types import SimpleNamespace

import httpx
import pytest

import yangdb
import yangdb.aio
import yangdb.client

URL = "http://engine:8888"
MM = ".".join(yangdb.__version__.split(".")[:2])  # the client's major.minor, which the mock engine reports


def envelope(data=None, **extra):
    body = {"requestId": "r", "elapsed": "00000001", "renderElapsed": "00000000", "totalElapsed": "00000001"}
    if data is not None:
        body["data"] = data
    body.update(extra)
    return body


def jresp(status, body):
    return httpx.Response(status, json=body)


class Engine:
    """A mock engine: records every request, answers by a handler or the routes dict (``"METHOD path"``)."""

    def __init__(self, routes=None, version=MM + ".0"):
        self.requests: list[httpx.Request] = []
        self.routes = routes or {}
        self.version = version

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        key = f"{request.method} {request.url.path}"
        if key == "GET /fuse/version" and "GET /fuse/version" not in self.routes:
            return httpx.Response(200, text=self.version, headers={"content-type": "text/plain"})
        answer = self.routes.get(key)
        if answer is None:
            return jresp(404, {"errorCode": "NotFound", "errorDescription": "no route " + key})
        if isinstance(answer, list):
            return answer.pop(0) if len(answer) > 1 else answer[0]
        return answer(request) if callable(answer) else answer

    def paths(self, method=None):
        return [r.url.path for r in self.requests if method in (None, r.method) and r.url.path != "/fuse/version"]

    def calls(self, key):
        return [r for r in self.requests if f"{r.method} {r.url.path}" == key]


@pytest.fixture(params=["sync", "async"])
def kind(request):
    return request.param


@pytest.fixture
def sleeps(monkeypatch):
    log: list[float] = []

    async def asleep(delay):
        log.append(delay)

    monkeypatch.setattr(yangdb.client, "time", SimpleNamespace(sleep=log.append))
    monkeypatch.setattr(yangdb.aio, "asyncio", SimpleNamespace(sleep=asleep))
    return log


def make(kind, engine, **kwargs):
    cls = yangdb.YangDB if kind == "sync" else yangdb.AsyncYangDB
    return cls(URL, transport=httpx.MockTransport(engine), **kwargs)


def run(client, name, *args, **kwargs):
    """Call a client method and finish it: await a coroutine, collect an async iterator, list a sync iterator."""
    out = getattr(client, name)(*args, **kwargs)
    return finish(out)


def finish(out):
    if inspect.iscoroutine(out):
        return asyncio.run(_close_after(out))
    if inspect.isasyncgen(out):
        async def collect():
            return [x async for x in out]
        return asyncio.run(collect())
    if inspect.isgenerator(out):
        return list(out)
    return out


async def _close_after(coro):
    return await coro


def run_many(client, fn):
    """Run ``fn(client)`` where ``fn`` is async for the async client: used when one test makes several calls."""
    if isinstance(client, yangdb.AsyncYangDB):
        return asyncio.run(fn(client))
    return fn(client)


def body_of(request: httpx.Request):
    return json.loads(request.content) if request.content else None
