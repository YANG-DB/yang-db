"""Port of doc_queries.budget_check (traversal-budgets.md) to the client: over budget with ``onBreach: fail`` the run,
and a later page, raise ``BudgetExceeded`` naming the budget and the hop; with ``truncate`` the first page holds what
was found and says ``truncated``."""

from __future__ import annotations

import pytest

import yangdb

OWNERS = {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}


def relationships(page):
    return sum(len(row.get("relationships") or []) for row in page.rows)


def test_budget_refusal_and_truncate_agree_with_doc_queries(db, fuse, doc_queries):
    full = db.v1(OWNERS, cursor=yangdb.Cursor.paths(), page_size=100000).first
    rels = relationships(full)
    assert rels > 3 and not full.truncated

    # refused on the run: 422 BudgetExceeded with the structured fields
    with pytest.raises(yangdb.BudgetExceeded) as refused:
        db.v1(OWNERS, cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3)), page_size=100000)
    assert refused.value.status == 422
    assert (refused.value.budget, refused.value.limit) == ("maxNodes", 3)
    assert refused.value.hop and "maxNodes=3 at hop" in refused.value.description

    # refused on a later page: a cursor with the budget on a stored query, read with nextPageData
    res = db.v1(OWNERS, cursor=yangdb.Cursor.paths(), page_size=1)
    ref = db.cursor(res.query_id, yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3)))
    with pytest.raises(yangdb.BudgetExceeded) as later:
        list(db.pages(res.query_id, ref.cursor_id, page_size=100000))
    assert later.value.status == 422 and later.value.budget == "maxNodes" and later.value.limit == 3

    # truncated: fewer relationships, flagged with the budget that cut it
    cut = db.v1(OWNERS, cursor=yangdb.Cursor.paths(budget=yangdb.Budget(max_nodes=3, on_breach="truncate")),
                page_size=100000).first
    assert cut.truncated and cut.data["truncated"].get("budget") == "maxNodes"
    assert relationships(cut) < rels

    assert doc_queries.budget_check(fuse) == 0
