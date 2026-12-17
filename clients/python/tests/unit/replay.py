"""Replays the engine's recorded answers (tests/recorded/data, written by tests/recorded/record.py in CI) through the
mock engine of conftest: each recording answers its own method and path."""

from __future__ import annotations

import json
import os

import httpx
from conftest import Engine

DATA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "recorded", "data")


def recording(name: str) -> dict:
    with open(os.path.join(DATA, name + ".json")) as f:
        return json.load(f)


def response(name: str) -> httpx.Response:
    """the recorded answer, status, content type and body as the engine sent them"""
    rec = recording(name)
    body = rec["body"]
    ctype = rec.get("content_type") or "application/json"
    if isinstance(body, str) and "json" not in ctype:
        content = body.encode()
    else:
        content = json.dumps(body).encode() if body is not None else b""
    return httpx.Response(rec["status"], content=content, headers={"content-type": ctype})


def key(name: str) -> str:
    req = recording(name)["request"]
    return f"{req['method']} {req['path']}"


def engine(*names: str, version: str | None = None) -> Engine:
    """a mock engine answering each recording's route with it, in the order given when a route repeats"""
    routes: dict[str, list[httpx.Response]] = {}
    for name in names:
        routes.setdefault(key(name), []).append(response(name))
    eng = Engine(routes) if version is None else Engine(routes, version=version)
    return eng
