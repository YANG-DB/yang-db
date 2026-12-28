"""The asynchronous client: :mod:`yangdb.client` method for method, with ``async def`` and ``async for``; request building, error mapping, the
retry policy and the version check live in :mod:`yangdb._common`."""

from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator
from typing import Any, Self

import httpx

from . import _common as c
from .cursors import Cursor, CursorRef
from .errors import NotFound, ServerError, TransportError, YangDBError
from .results import AsyncResult, Ontology, Page


class AsyncYangDB:
    """Client for one engine. ``base_url`` is the engine root (``http://localhost:8888``); ``/fuse`` is added.

    ``api_key`` sends ``Authorization: ApiKey <key>``; ``auth=(user, password)`` is HTTP basic; not both. ``timeout``
    is per client and every network method takes ``timeout=`` for one call. ``retries`` applies to idempotent reads
    only (GET, not ``nextPageData``) on connect errors and 502/503/504, with exponential backoff.
    ``check_version`` reads ``GET /fuse/version`` on the first call and warns (``VersionMismatchWarning``) on a
    different major.minor; ``strict_version=True`` raises ``VersionMismatchError`` instead. ``transport`` is for tests.
    """

    def __init__(self, base_url: str, *, api_key: str | None = None, auth: tuple[str, str] | None = None,
                 timeout: float | httpx.Timeout = c.DEFAULT_TIMEOUT, retries: int = 2, verify: bool | str = True,
                 check_version: bool = True, strict_version: bool = False,
                 transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._http = httpx.AsyncClient(transport=transport, **c.client_kwargs(base_url, api_key, auth, timeout, verify))
        self._retries = retries
        self._version = c.VersionCheck(check_version, strict_version)

    async def __aenter__(self) -> Self:
        return self

    async def __aexit__(self, *exc: object) -> None:
        await self.close()

    async def close(self) -> None:
        await self._http.aclose()

    # ---- plumbing ----

    async def _send(self, req: c.Req, timeout: Any = None) -> Any:
        attempt = 0
        while True:
            try:
                resp = await self._http.request(req.method, req.path, **c.send_kwargs(req, timeout))
            except httpx.TransportError as exc:
                if c.retry_connect(req, exc, attempt, self._retries):
                    await asyncio.sleep(c.backoff(attempt))
                    attempt += 1
                    continue
                raise c.transport_error(exc, req) from exc
            except httpx.HTTPError as exc:  # e.g. an invalid URL
                raise c.transport_error(exc, req) from exc
            if c.retry_status(req, resp.status_code, attempt, self._retries):
                await asyncio.sleep(c.backoff(attempt))
                attempt += 1
                continue
            return c.handle(resp)

    async def _call(self, req: c.Req, timeout: Any = None) -> Any:
        await self._check_version()
        return await self._send(req, timeout)

    async def _check_version(self) -> None:
        check = self._version
        if not check.pending:
            return
        check.pending = False
        try:
            text = await self._send(c.get("/version"))
        except NotFound:
            check.missing_route()
            return
        except TransportError:
            check.pending = True
            raise
        except YangDBError:
            return  # e.g. 401 without a key: the call itself reports it
        check.evaluate(text if isinstance(text, str) else "")

    # ---- engine ----

    async def health(self, *, timeout: float | httpx.Timeout | None = None) -> bool:
        """True when ``GET /fuse/health`` answers 200; False when the engine or the network is down."""
        try:
            await self._send(c.get("/health"), timeout)
        except (ServerError, TransportError):
            return False
        return True

    async def version(self, *, timeout: float | httpx.Timeout | None = None) -> str:
        """The engine's version (``GET /fuse/version``; the engine sends it as a JSON string, e.g. ``"0.18.0"``)."""
        return str(await self._send(c.get("/version"), timeout)).strip()

    # ---- queries ----

    async def cypher(self, query: str, *, ontology: str, parameters: dict | None = None, cursor: Cursor | None = None,
               page_size: int = 1000, profile: bool = False, timeout: float | httpx.Timeout | None = None) -> AsyncResult:
        """Runs a Cypher query and answers its first page (``Result.first``). ``profile=True`` profiles the later
        pages ``Result.pages()`` reads (``Page.profile``); the first page has none: the engine's POST run routes do
        not profile."""
        body = await self._call(c.cypher_req(query, ontology, parameters, cursor, page_size), timeout)
        return AsyncResult(self, body, profile=profile)

    async def v1(self, query: Any, *, cursor: Cursor | None = None, page_size: int = 1000, profile: bool = False,
           timeout: float | httpx.Timeout | None = None) -> AsyncResult:
        body = await self._call(c.v1_req(query, cursor, page_size), timeout)
        return AsyncResult(self, body, profile=profile)

    async def delete_query(self, query_id: str, *, timeout: float | httpx.Timeout | None = None) -> None:
        await self._call(c.Req("DELETE", f"/query/{query_id}"), timeout)

    # ---- cursors and pages ----

    async def cursor(self, query_id: str, cursor: Cursor, *, timeout: float | httpx.Timeout | None = None) -> CursorRef:
        return c.as_cursor_ref(await self._call(c.cursor_req(query_id, cursor), timeout))

    async def pages(self, query_id: str, cursor_id: str, *, page_size: int = 1000, delete_page: bool = True,
              profile: bool = False, timeout: float | httpx.Timeout | None = None) -> AsyncIterator[Page]:
        """``nextPageData`` until the cursor runs dry. The end signal (recorded) is a page without rows: no
        ``assignments`` for a paths cursor, empty ``nodes``/``edges``/``hits`` for subgraph and neighbourhood; it is
        not yielded. A truncated page is the last and is yielded even without rows (recorded: the page after a
        truncated one says ``truncated`` again and has none), so the cut is never lost; a table (a Cypher
        aggregate) goes on until a page without rows (``Page.ends_paging``). ``profile=True`` asks each page for its
        profile (``Page.profile``). Never retried (``delete_page`` deletes the previous page)."""
        while True:
            body = await self._call(c.next_page_req(query_id, cursor_id, page_size, delete_page, profile), timeout)
            page = Page.from_envelope(body)
            if not page.rows and not page.truncated:
                return
            yield page
            if page.ends_paging:
                return

    async def projection(self, query_id: str, *, page_size: int = 1000,
                   timeout: float | httpx.Timeout | None = None) -> AsyncIterator[dict]:
        """The saved rows of a projection cursor, following the ``next`` marker (sent back as ``after``)."""
        after = None
        while True:
            rows, after = c.projection_step(await self._call(c.projection_req(query_id, page_size, after), timeout))
            for row in rows:
                yield row
            if after is None:
                return

    async def aggregate(self, query_id: str, *, tag: str, field: str, size: int = 10,
                  timeout: float | httpx.Timeout | None = None) -> dict:
        data = c.data_of(await self._call(c.aggregate_req(query_id, tag, field, size), timeout))
        return data if isinstance(data, dict) else {}

    async def delete_projection(self, query_id: str, *, timeout: float | httpx.Timeout | None = None) -> None:
        await self._call(c.Req("DELETE", f"/query/{query_id}/projection"), timeout)

    # ---- catalog ----

    async def ontologies(self, *, timeout: float | httpx.Timeout | None = None) -> list[str]:
        return c.ontology_names(await self._call(c.get("/catalog/ontology"), timeout))

    async def ontology(self, name: str, *, timeout: float | httpx.Timeout | None = None) -> Ontology:
        return c.as_ontology(name, await self._call(c.get(f"/catalog/ontology/{name}"), timeout))

    async def schema(self, name: str, *, timeout: float | httpx.Timeout | None = None) -> dict:
        return c.schema_of(await self._call(c.get(f"/catalog/schema/{name}"), timeout))

    async def knn_dimension(self, ontology: str, entity: str, field: str, *,
                      timeout: float | httpx.Timeout | None = None) -> int:
        """The dimension of a ``knn_vector(dim, ...)`` field, read from the ontology."""
        return (await self.ontology(ontology, timeout=timeout)).knn_dimension(entity, field)
