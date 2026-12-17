"""What the sync and async clients share: request building, response and error mapping, the retry policy, the
version check. Nothing here does I/O, so the two clients cannot drift apart on these."""

from __future__ import annotations

import json
import re
import uuid
import warnings
from dataclasses import dataclass
from typing import Any

import httpx

from ._version import __version__
from .cursors import Cursor, CursorRef
from .errors import (
    NotFound,
    TransportError,
    VersionMismatchError,
    VersionMismatchWarning,
    YangDBError,
    error_from,
    find_error,
)
from .results import Ontology

DEFAULT_TIMEOUT = httpx.Timeout(30.0, connect=5.0)
RETRY_STATUSES = frozenset({502, 503, 504})
BACKOFF_BASE = 0.2  # seconds; attempt n waits BACKOFF_BASE * 2**n


@dataclass
class Req:
    """One HTTP request, before it is sent. Only a GET other than ``nextPageData`` is ``idempotent`` (retried)."""

    method: str
    path: str
    params: dict[str, Any] | None = None
    json: Any = None
    idempotent: bool = False


def get(path: str, params: dict[str, Any] | None = None) -> Req:
    return Req("GET", path, params=params, idempotent=True)


# ---- configuration -------------------------------------------------------------------------------------------

def check_auth(api_key: str | None, auth: tuple[str, str] | None) -> None:
    if api_key is not None and auth is not None:
        raise ValueError("pass api_key or auth, not both")


def client_kwargs(base_url: str, api_key: str | None, auth: tuple[str, str] | None, timeout: Any, verify: Any) -> dict:
    """Keyword arguments for ``httpx.Client`` / ``httpx.AsyncClient``."""
    check_auth(api_key, auth)
    headers = {"Accept": "application/json", "User-Agent": f"yangdb-python/{__version__}"}
    if api_key is not None:
        headers["Authorization"] = f"ApiKey {api_key}"
    return {
        "base_url": base_url.rstrip("/") + "/fuse",
        "headers": headers,
        "auth": httpx.BasicAuth(*auth) if auth is not None else None,
        "timeout": timeout,
        "verify": verify,
    }


def send_kwargs(req: Req, timeout: Any) -> dict[str, Any]:
    """Keyword arguments for ``client.request``; no ``timeout`` means the client's own."""
    kwargs: dict[str, Any] = {"params": req.params, "json": req.json}
    if timeout is not None:
        kwargs["timeout"] = timeout
    return kwargs


# ---- retry policy --------------------------------------------------------------------------------------------

def retry_connect(req: Req, exc: httpx.TransportError, attempt: int, retries: int) -> bool:
    return req.idempotent and isinstance(exc, (httpx.ConnectError, httpx.ConnectTimeout)) and attempt < retries


def retry_status(req: Req, status: int, attempt: int, retries: int) -> bool:
    return req.idempotent and status in RETRY_STATUSES and attempt < retries


def backoff(attempt: int) -> float:
    return BACKOFF_BASE * (2 ** attempt)


def transport_error(exc: httpx.HTTPError, req: Req) -> TransportError:
    return TransportError(f"{req.method} {req.path}: {type(exc).__name__}: {exc}")


# ---- responses -----------------------------------------------------------------------------------------------

def decode(resp: httpx.Response) -> Any:
    """The JSON body, or the text (a plain-text route, or a body that is not JSON)."""
    text = resp.text
    ctype = resp.headers.get("content-type", "")
    if "json" in ctype or text.lstrip()[:1] in ("{", "["):
        try:
            return json.loads(text)
        except ValueError:
            pass
    return text


def handle(resp: httpx.Response) -> Any:
    """The decoded body of a success, or the exception for the failure (status, or an error in a 2xx envelope)."""
    body = decode(resp)
    if resp.status_code >= 400:
        raise error_from(resp.status_code, body, body if isinstance(body, str) else "")
    err = find_error(body, allow_message=False)
    if err is not None:
        e = error_from(resp.status_code, {"error": err})
        e.raw = body
        raise e
    return body


# ---- request builders ----------------------------------------------------------------------------------------

def new_query_id() -> str:
    return "yangdb-" + uuid.uuid4().hex[:12]


def run_body(query: Any, ontology: str | None, cursor: Cursor | None, page_size: int,
             parameters: dict | None = None) -> dict[str, Any]:
    """The body of POST /query (V1) and POST /query/cypher: the query with a ``createCursorRequest`` that asks for
    the first page in the same call. No profile: these routes never send one (recorded: neither
    ``createCursorRequest.profile`` nor ``?profile=true`` adds it), only ``nextPageData?profile=true`` does."""
    cursor_body = (cursor or Cursor.paths()).to_dict()
    cursor_body["createPageRequest"] = {"pageSize": page_size, "fetch": True}
    body: dict[str, Any] = {"id": new_query_id(), "query": query, "createCursorRequest": cursor_body}
    if ontology is not None:
        body["ontology"] = ontology
    if parameters:
        body["parameters"] = parameters
    return body


def cypher_req(query: str, ontology: str, parameters: dict | None, cursor: Cursor | None, page_size: int) -> Req:
    body = run_body(query, ontology, cursor, page_size, parameters)
    body["name"] = body["id"]
    body["type"] = "cypher"
    return Req("POST", "/query/cypher", json=body)


def v1_req(query: Any, cursor: Cursor | None, page_size: int) -> Req:
    q = query.to_dict() if hasattr(query, "to_dict") else dict(query)
    body = run_body(q, q.get("ont"), cursor, page_size)
    body["name"] = q.get("name") or body["id"]
    return Req("POST", "/query", json=body)


def cursor_req(query_id: str, cursor: Cursor) -> Req:
    return Req("POST", f"/query/{query_id}/cursor", json=cursor.to_dict())


def next_page_req(query_id: str, cursor_id: str, page_size: int, delete_page: bool, profile: bool = False) -> Req:
    # never retried: it deletes the previous page by default, so a retry could skip one
    params = {"pageSize": page_size, "deletePage": str(delete_page).lower()}
    if profile:
        params["profile"] = "true"
    return Req("GET", f"/query/{query_id}/cursor/{cursor_id}/nextPageData", params=params)


def projection_req(query_id: str, page_size: int, after: Any) -> Req:
    params: dict[str, Any] = {"pageSize": page_size}
    if after is not None:
        params["after"] = after
    return get(f"/query/{query_id}/projection", params)


def aggregate_req(query_id: str, tag: str, field_name: str, size: int) -> Req:
    return get(f"/query/{query_id}/projection/aggregate", {"tag": tag, "field": field_name, "size": size})


# ---- response readers ----------------------------------------------------------------------------------------

def data_of(body: Any) -> Any:
    return body.get("data") if isinstance(body, dict) else None


def as_cursor_ref(body: Any) -> CursorRef:
    data = data_of(body)
    if not isinstance(data, dict) or data.get("resourceId") is None:
        raise YangDBError("the engine answered no cursor", raw=body)
    return CursorRef(str(data["resourceId"]), data.get("resourceUrl"), data.get("state"), body)


def projection_step(body: Any) -> tuple[list, Any]:
    """The rows of a projection page and its ``next`` marker (None at the end)."""
    data = data_of(body)
    data = data if isinstance(data, dict) else {}
    results = data.get("results") if isinstance(data.get("results"), dict) else {}
    rows = list(results.get("assignments") or [])
    return rows, (data.get("next") if rows else None)


def ontology_names(body: Any) -> list[str]:
    return [o["ont"] for o in (data_of(body) or []) if isinstance(o, dict) and "ont" in o]


def as_ontology(name: str, body: Any) -> Ontology:
    data = data_of(body)
    if not isinstance(data, dict):
        raise NotFound(f"no ontology {name!r}", status=404, raw=body)
    return Ontology(data.get("ont", name), data)


def schema_of(body: Any) -> dict:
    data = data_of(body)
    if isinstance(data, str):
        data = json.loads(data)
    return data if isinstance(data, dict) else {}


# ---- version -------------------------------------------------------------------------------------------------

_MAJOR_MINOR = re.compile(r"(\d+)\.(\d+)")


def major_minor(text: str) -> tuple[str, str] | None:
    m = _MAJOR_MINOR.search(text or "")
    return (m.group(1), m.group(2)) if m else None


class VersionCheck:
    """The first-call version check: warn once on a different major.minor (``strict`` raises) and once when the
    engine has no version route."""

    def __init__(self, enabled: bool, strict: bool) -> None:
        self.pending = enabled or strict
        self.strict = strict

    def missing_route(self) -> None:
        warnings.warn("the engine has no GET /fuse/version route (before 0.18.0): its version is unknown",
                      VersionMismatchWarning, stacklevel=4)

    def evaluate(self, engine_version: str) -> None:
        engine, mine = major_minor(engine_version), major_minor(__version__)
        if engine is None:
            warnings.warn(f"the engine's version {engine_version!r} was not understood", VersionMismatchWarning,
                          stacklevel=4)
        elif engine != mine:
            msg = (f"client {__version__} talks to engine {engine_version}: major.minor differ "
                   f"({'.'.join(mine)} against {'.'.join(engine)})")
            if self.strict:
                raise VersionMismatchError(msg)
            warnings.warn(msg, VersionMismatchWarning, stacklevel=4)
