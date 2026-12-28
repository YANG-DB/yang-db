"""Wrapper types for what the engine answers. Each keeps the raw dict next to the fields it reads."""

from __future__ import annotations

import re
from collections.abc import AsyncIterator, Iterator
from dataclasses import dataclass, field
from typing import Any


def _rows_of(data: Any) -> list:
    if not isinstance(data, dict):
        return []
    if data.get("resultType") == "table":  # a Cypher aggregate: arrays in column order
        return [dict(zip(data.get("columns") or [], row)) for row in data.get("rows") or []]
    if isinstance(data.get("results"), dict):  # the projection read-back
        data = data["results"]
    if data.get("assignments"):
        return list(data["assignments"])
    if data.get("nodes") or data.get("edges"):  # subgraph cursor
        return list(data.get("nodes") or []) + list(data.get("edges") or [])
    if data.get("hits"):  # neighbourhood cursor
        return list(data["hits"])
    return []


@dataclass
class Page:
    """One page: ``rows`` (assignments; nodes then edges; neighbourhood hits; or, for a Cypher aggregate, a dict
    per group by column name), ``truncated`` (a budget cut it short, with
    ``onBreach: truncate``; the engine sends ``data["truncated"]`` as an object naming the ``budget``, ``limit`` and
    ``hop``, and a truncated page can have no rows), the profile when asked for (``nextPageData?profile=true`` sends
    it beside ``data``), ``data`` (the page's data as sent; a subgraph page's ``data["rows"]`` is a count, not the
    rows) and ``raw`` (the whole envelope)."""

    rows: list
    truncated: bool
    profile: Any
    data: dict = field(default_factory=dict)
    raw: dict = field(default_factory=dict)

    @classmethod
    def from_data(cls, data: Any, raw: dict, profile: Any = None) -> Page:
        data = data if isinstance(data, dict) else {}
        return cls(rows=_rows_of(data), truncated=bool(data.get("truncated")), profile=profile, data=data, raw=raw)

    @classmethod
    def from_envelope(cls, body: dict) -> Page:
        """A page from the answer of ``nextPageData``."""
        return cls.from_data(body.get("data"), body, body.get("profile"))

    @property
    def ends_paging(self) -> bool:
        """A truncated page is the last one, except a table's: an aggregate cut short says so on every page, and its
        groups go on until a page without rows."""
        return self.truncated and not (self.data.get("resultType") == "table" and self.rows)


def first_cursor(body: dict) -> dict:
    data = body.get("data") if isinstance(body, dict) else None
    cursors = (data or {}).get("cursorResourceInfos") if isinstance(data, dict) else None
    return cursors[0] if cursors and isinstance(cursors[0], dict) else {}


def first_page_of(body: dict) -> Page | None:
    """The first page a run answered (``cursorResourceInfos[0].pageResourceInfos[0].data``), or None. Its profile is
    the envelope's ``profile`` if any: the POST run routes send none (recorded)."""
    cursor = first_cursor(body)
    pages = cursor.get("pageResourceInfos") or []
    if not pages or not isinstance(pages[0], dict) or pages[0].get("data") is None:
        return None
    return Page.from_data(pages[0]["data"], body, body.get("profile"))


class _ResultBase:
    """One run: the query, its cursor and the first page."""

    def __init__(self, client: Any, raw: dict, profile: bool = False) -> None:
        self._client = client
        self._profile = profile
        self.raw = raw
        data = raw.get("data") if isinstance(raw, dict) else None
        data = data if isinstance(data, dict) else {}
        self.query_id: str = data.get("resourceId") or ""
        cursor_id = first_cursor(raw).get("resourceId")
        self.cursor_id: str | None = str(cursor_id) if cursor_id is not None else None
        self.first: Page | None = first_page_of(raw)

    def _more(self) -> bool:
        return self.cursor_id is not None and not (self.first is not None and self.first.ends_paging)


class Result(_ResultBase):
    def pages(self, page_size: int | None = None) -> Iterator[Page]:
        """The first page, then ``nextPageData`` until the cursor runs dry (a page without rows) or was truncated;
        profiled when the run asked for ``profile``."""
        if self.first is not None:
            yield self.first
            if not self.first.rows:
                return
        if self._more():
            kwargs: dict[str, Any] = {"page_size": page_size} if page_size else {}
            if self._profile:
                kwargs["profile"] = True
            yield from self._client.pages(self.query_id, self.cursor_id, **kwargs)

    def rows(self) -> Iterator[dict]:
        for page in self.pages():
            yield from page.rows


class AsyncResult(_ResultBase):
    async def pages(self, page_size: int | None = None) -> AsyncIterator[Page]:
        if self.first is not None:
            yield self.first
            if not self.first.rows:
                return
        if self._more():
            kwargs: dict[str, Any] = {"page_size": page_size} if page_size else {}
            if self._profile:
                kwargs["profile"] = True
            async for page in self._client.pages(self.query_id, self.cursor_id, **kwargs):
                yield page

    async def rows(self) -> AsyncIterator[dict]:
        async for page in self.pages():
            for row in page.rows:
                yield row


@dataclass
class Ontology:
    """An ontology of the catalog; ``raw`` keeps the dict."""

    name: str
    raw: dict

    @property
    def entity_types(self) -> list[str]:
        return [e.get("eType") or e.get("name") for e in self.raw.get("entityTypes") or []]

    @property
    def relationship_types(self) -> list[str]:
        return [r.get("rType") or r.get("name") for r in self.raw.get("relationshipTypes") or []]

    def property_type(self, name: str) -> str | None:
        for prop in self.raw.get("properties") or []:
            if prop.get("pType") == name or prop.get("name") == name:
                return prop.get("type")
        return None

    def entity_has_property(self, entity: str, name: str) -> bool:
        for e in self.raw.get("entityTypes") or []:
            if entity in (e.get("eType"), e.get("name")):
                return name in (e.get("properties") or [])
        return False

    def knn_dimension(self, entity: str, field_name: str) -> int:
        """The dimension of a ``knn_vector(dim, ...)`` field of an entity type."""
        if entity not in self.entity_types:
            raise ValueError(f"ontology {self.name!r} has no entity type {entity!r}")
        if not self.entity_has_property(entity, field_name):
            raise ValueError(f"entity type {entity!r} has no property {field_name!r}")
        ptype = self.property_type(field_name) or ""
        m = re.match(r"\s*knn_vector\s*\(\s*(\d+)", ptype)
        if not m:
            raise ValueError(f"property {field_name!r} is {ptype!r}, not a knn_vector")
        return int(m.group(1))
