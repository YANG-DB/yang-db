"""Cursor request builders. They write the plain dict the engine reads (the spec's ``CreateCursorRequest`` is a
``oneOf`` the generator cannot use, so the dict is the contract), keeping what the caller set."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from typing import Any


@dataclass(frozen=True)
class Budget:
    """Limits on one cursor's traversal; each lowers the engine's cap, never raises it."""

    max_nodes: int | None = None
    max_frontier: int | None = None
    max_edges_per_node: int | None = None
    max_paths: int | None = None  # partial paths a variable-length relationship holds at one level
    timeout_ms: int | None = None
    on_breach: str = "fail"  # "fail" refuses (422 BudgetExceeded); "truncate" returns what was found

    def to_dict(self) -> dict[str, Any]:
        out: dict[str, Any] = {}
        for key, value in (("maxNodes", self.max_nodes), ("maxFrontier", self.max_frontier),
                           ("maxEdgesPerNode", self.max_edges_per_node), ("maxPaths", self.max_paths),
                           ("timeoutMs", self.timeout_ms)):
            if value is not None:
                out[key] = value
        out["onBreach"] = self.on_breach
        return out


@dataclass(frozen=True)
class Rank:
    """Spreading-activation ranking of a subgraph cursor."""

    decay: float | None = None
    weight_property: str | None = None
    top_k: int | None = None

    def to_dict(self) -> dict[str, Any]:
        out: dict[str, Any] = {}
        for key, value in (("decay", self.decay), ("weightProperty", self.weight_property), ("topK", self.top_k)):
            if value is not None:
                out[key] = value
        return out


@dataclass(frozen=True)
class Knn:
    """The k nearest of a ``knn_vector`` field; the caller brings the vector (the client never embeds)."""

    field: str
    vector: Sequence[float]
    k: int

    def to_dict(self) -> dict[str, Any]:
        return {"field": self.field, "vector": list(self.vector), "k": self.k}


class Cursor:
    """A cursor request. Build one with the class methods; ``to_dict()`` is the request body's fields."""

    def __init__(self, body: dict[str, Any]) -> None:
        if "cursorType" not in body:
            raise ValueError("a cursor request needs a cursorType")
        self.body = dict(body)

    @classmethod
    def _make(cls, cursor_type: str, budget: Budget | None, **fields: Any) -> Cursor:
        body: dict[str, Any] = {"cursorType": cursor_type}
        body.update({k: v for k, v in fields.items() if v is not None})
        if budget is not None:
            body["budget"] = budget.to_dict()
        return cls(body)

    @classmethod
    def paths(cls, budget: Budget | None = None) -> Cursor:
        return cls._make("paths", budget)

    @classmethod
    def subgraph(cls, budget: Budget | None = None, rank: Rank | None = None) -> Cursor:
        return cls._make("subgraph", budget, rank=rank.to_dict() if rank else None)

    @classmethod
    def neighbourhood(cls, knn: Knn | None = None, text: str | dict[str, str] | None = None,
                      max_ids: int | None = None, budget: Budget | None = None, *, tag: str | None = None,
                      aggregate: dict[str, Any] | None = None) -> Cursor:
        """``text`` is a query string (all fields) or a ``{"field": ..., "query": ...}`` dict; ``tag`` is the pattern
        variable whose reached nodes are the neighbourhood."""
        if isinstance(text, str):
            text = {"query": text}
        return cls._make("neighbourhood", budget, tag=tag, knn=knn.to_dict() if knn else None, text=text,
                         aggregate=aggregate, maxIds=max_ids)

    @classmethod
    def projection(cls, async_: bool = False, budget: Budget | None = None) -> Cursor:
        return cls._make("projection", budget, **{"async": True if async_ else None})

    def to_dict(self) -> dict[str, Any]:
        return dict(self.body)

    def __repr__(self) -> str:
        return f"Cursor({self.body!r})"


@dataclass(frozen=True)
class CursorRef:
    """A created cursor: its id, with the engine's answer kept in ``raw``."""

    cursor_id: str
    url: str | None
    state: str | None
    raw: dict[str, Any]
