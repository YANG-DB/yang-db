"""Python client for the YANG-DB graph query engine.

Sync :class:`YangDB` and async :class:`AsyncYangDB` over one engine; see docs/revival/PYTHON_CLIENT_DESIGN.md.
"""

from ._version import __version__
from .aio import AsyncYangDB
from .client import YangDB
from .cursors import Budget, Cursor, CursorRef, Knn, Rank
from .errors import (
    BadRequest,
    BudgetExceeded,
    Conflict,
    Forbidden,
    NeighbourhoodTooLarge,
    NotFound,
    ServerError,
    TransportError,
    Unauthorized,
    Unprocessable,
    UnsupportedMediaType,
    VersionMismatchError,
    VersionMismatchWarning,
    YangDBError,
)
from .results import AsyncResult, Ontology, Page, Result

__all__ = [
    "AsyncResult",
    "AsyncYangDB",
    "BadRequest",
    "Budget",
    "BudgetExceeded",
    "Conflict",
    "Cursor",
    "CursorRef",
    "Forbidden",
    "Knn",
    "NeighbourhoodTooLarge",
    "NotFound",
    "Ontology",
    "Page",
    "Rank",
    "Result",
    "ServerError",
    "TransportError",
    "Unauthorized",
    "Unprocessable",
    "UnsupportedMediaType",
    "VersionMismatchError",
    "VersionMismatchWarning",
    "YangDB",
    "YangDBError",
    "__version__",
]
