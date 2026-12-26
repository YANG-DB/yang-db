"""Typed errors of the YANG-DB client (design section 4).

Every non-2xx answer, and a 2xx whose envelope carries an error, raises a subclass of :class:`YangDBError`.
"""

from __future__ import annotations

import re
from typing import Any

# The refusals' text, as BudgetBreach.message() and the neighbourhood cap write it. Only used when an older engine
# (before 0.18.0) does not send the structured `budget`, `limit` and `hop` fields.
_BUDGET_TEXT = re.compile(r"traversal budget exceeded: (\w+)=(-?\d+) at hop '([^']*)'")
_NEIGHBOURHOOD_TEXT = re.compile(r"neighbourhood too large: more than maxIds=(-?\d+)\b.*?under '([^']*)'", re.DOTALL)


class YangDBError(Exception):
    """Base of every error the client raises. Keeps the HTTP status, the engine's error code and text, and the raw body."""

    def __init__(self, description: str, *, status: int | None = None, error_code: str | None = None,
                 raw: Any = None) -> None:
        super().__init__(f"HTTP {status}: {description}" if status is not None else description)
        self.status = status
        self.error_code = error_code
        self.description = description
        self.raw = raw


class BadRequest(YangDBError):
    """400: an invalid query run, a bad page request."""


class Unprocessable(YangDBError):
    """422 that is not a more specific refusal."""


class BudgetExceeded(Unprocessable):
    """422: a traversal budget ran out with ``onBreach: fail``; names the budget, its limit and the hop."""

    def __init__(self, description: str, *, budget: str | None = None, limit: int | None = None,
                 hop: str | None = None, **kwargs: Any) -> None:
        super().__init__(description, **kwargs)
        self.budget = budget
        self.limit = limit
        self.hop = hop


class NeighbourhoodTooLarge(Unprocessable):
    """422: a neighbourhood has more than ``maxIds`` nodes; names the limit and the hop."""

    def __init__(self, description: str, *, limit: int | None = None, hop: str | None = None, **kwargs: Any) -> None:
        super().__init__(description, **kwargs)
        self.limit = limit
        self.hop = hop


class Unauthorized(YangDBError):
    """401."""


class Forbidden(YangDBError):
    """403."""


class NotFound(YangDBError):
    """404: an unknown query, cursor or ontology."""


class Conflict(YangDBError):
    """409: a cursor in a state that refuses the call. ``retry_after``: when another engine task holds the cursor, the
    seconds until asking again may continue it (engine 0.21.0 and later); None when asking again does not help."""

    def __init__(self, description: str, *, retry_after: int | None = None, **kwargs: Any) -> None:
        super().__init__(description, **kwargs)
        self.retry_after = retry_after


class UnsupportedMediaType(YangDBError):
    """415: the engine could not read the request body (recorded: the web server's own ``message``/``status``/``reason``
    body, not the engine's ``errorCode``/``errorDescription``)."""


class ServerError(YangDBError):
    """5xx: the engine failed."""


class TransportError(YangDBError):
    """Connect or read failure, or a timeout, from httpx (kept as ``__cause__``)."""


class VersionMismatchError(YangDBError):
    """With ``strict_version=True``: the engine's major.minor differs from the client's."""


class VersionMismatchWarning(UserWarning):
    """The engine's major.minor differs from the client's, or the engine's version is unknown."""


_BY_STATUS: dict[int, type[YangDBError]] = {
    400: BadRequest, 401: Unauthorized, 403: Forbidden, 404: NotFound, 409: Conflict, 415: UnsupportedMediaType,
    422: Unprocessable,
}


def _as_int(value: Any) -> int | None:
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def _error_dict(obj: Any, allow_message: bool) -> dict | None:
    if isinstance(obj, dict) and (isinstance(obj.get("errorDescription"), str)
                                  or (allow_message and isinstance(obj.get("message"), str))):
        return obj
    return None


def find_error(body: Any, allow_message: bool = True) -> dict | None:
    """The error object of an answer: the first of the places the engine puts it (body, ``error``, ``error.error``,
    ``data``, ``data.error``, then the first cursor or page ``error`` of a query resource), or None. ``allow_message`` accepts
    an exception-style object (``message`` instead of ``errorDescription``); off for a 2xx answer."""
    if not isinstance(body, dict):
        return None
    data = body.get("data")
    candidates = [body, body.get("error"), data]
    err = body.get("error")
    if isinstance(err, dict):
        candidates.append(err.get("error"))  # a serialized exception wrapping the engine's error (projection routes)
    if isinstance(data, dict):
        candidates.append(data.get("error"))
        for cursor in data.get("cursorResourceInfos") or []:
            if isinstance(cursor, dict):
                candidates.append(cursor.get("error"))
                for page in cursor.get("pageResourceInfos") or []:
                    if isinstance(page, dict):
                        candidates.append(page.get("error"))
    for cand in candidates:
        found = _error_dict(cand, allow_message)
        if found is not None:
            return found
    return None


def error_text(err: dict) -> str:
    text = err.get("errorDescription")
    return text if isinstance(text, str) else str(err.get("message"))


def error_from(status: int, body: Any, fallback_text: str = "") -> YangDBError:
    """Map an HTTP status and a decoded body to the exception to raise."""
    err = find_error(body)
    description = error_text(err) if err else (fallback_text or f"HTTP {status}")
    code = err.get("errorCode") if err else None
    kwargs: dict[str, Any] = {"status": status, "error_code": code if isinstance(code, str) else None, "raw": body}
    if status == 422:
        return _unprocessable(description, err or {}, kwargs)
    if status == 409:
        return Conflict(description, retry_after=_as_int((err or {}).get("retryAfterSeconds")), **kwargs)
    if status >= 500:
        return ServerError(description, **kwargs)
    return _BY_STATUS.get(status, YangDBError)(description, **kwargs)


def _unprocessable(description: str, err: dict, kwargs: dict[str, Any]) -> Unprocessable:
    # structured fields first (engine 0.18.0 and later), the text only for an older engine
    budget, limit, hop = err.get("budget"), _as_int(err.get("limit")), err.get("hop")
    if isinstance(budget, str):
        return BudgetExceeded(description, budget=budget, limit=limit, hop=hop if isinstance(hop, str) else None, **kwargs)
    if limit is not None and isinstance(hop, str):
        return NeighbourhoodTooLarge(description, limit=limit, hop=hop, **kwargs)
    m = _BUDGET_TEXT.search(description)
    if m:
        return BudgetExceeded(description, budget=m.group(1), limit=int(m.group(2)), hop=m.group(3), **kwargs)
    m = _NEIGHBOURHOOD_TEXT.search(description)
    if m:
        return NeighbourhoodTooLarge(description, limit=int(m.group(1)), hop=m.group(2), **kwargs)
    return Unprocessable(description, **kwargs)
