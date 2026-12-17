"""Port of doc_queries.ranked_subgraph_check (ranked-neighbourhoods.md) to the client: a subgraph cursor with
``rank`` scores each node by spreading activation, computed here from the paths cursor's rows of the same query; a
ranked cursor created on the stored query and walked with ``pages()`` keeps the ``topK`` best; a bad decay is a 400."""

from __future__ import annotations

import math

import pytest

import yangdb

QUERY = "MATCH (p:Person)-[o:Own]->(d:Dragon)-[f:Fire]->(t:Dragon) WHERE p.name STARTS WITH 'N' RETURN *"
HOP_OF_TAG, DECAY, WEIGHT = {"p": 0, "d": 1, "t": 2}, 0.5, "temperature"


def weight(value):
    try:
        w = float(value)
    except (TypeError, ValueError):
        return 1.0
    return max(0.0, w) if math.isfinite(w) else 1.0


def expected_scores(rows, pmap):
    """the same computation as doc_queries.ranked_subgraph_check"""
    hop, edges = {}, {}
    for a in rows:
        by_tag = {}
        for e in a.get("entities", []):
            key = (e["eType"], str(e.get("id") or e.get("eID")))
            for tag in e.get("eTag") or [e.get("tag")]:
                by_tag[tag] = key
                if tag in HOP_OF_TAG:
                    hop[key] = min(hop.get(key, 99), HOP_OF_TAG[tag])
        for r in a.get("relationships", []):
            rid = (r["rType"], str(r.get("rID") or r.get("id")))
            ends = [by_tag.get(r[f"eTag{i}"]) for i in (1, 2)]
            ends = [k if k and k[1] == str(r[f"eID{i}"]) else None for i, k in zip((1, 2), ends)]
            edges.setdefault(rid, (ends[0], ends[1], weight(pmap(r).get(WEIGHT))))
    score = {k: (1.0 if h == 0 else 0.0) for k, h in hop.items()}
    for k in sorted(hop, key=hop.get):
        for a, b, w in edges.values():
            if None in (a, b) or w <= 0 or hop[a] == hop[b]:
                continue
            src, dst = (a, b) if hop[a] < hop[b] else (b, a)
            if src == k:
                score[dst] += score[k] * DECAY * w
    return score


def test_ranked_subgraph_and_pages_agree_with_doc_queries(db, fuse, doc_queries):
    rows = db.cypher(QUERY, ontology="Dragons", cursor=yangdb.Cursor({"cursorType": "forwardPaths"}),
                     page_size=100000).first.rows
    assert rows
    want = expected_scores(rows, doc_queries._pmap)

    rank = yangdb.Rank(decay=DECAY, weight_property=WEIGHT)
    res = db.cypher(QUERY, ontology="Dragons", cursor=yangdb.Cursor.subgraph(rank=rank), page_size=100000)
    nodes = res.first.data.get("nodes") or []
    got = {(n["type"], n["id"]): n.get("score") for n in nodes}
    wrong = [k for k, v in want.items() if got.get(k) is None or abs(got[k] - v) > 1e-6 * max(1.0, abs(v))]
    assert len(got) == len(want) and not wrong
    assert 2 in {n.get("hop") for n in nodes}
    assert all(nodes[i]["score"] >= nodes[i + 1]["score"] for i in range(len(nodes) - 1))

    # topK=5 on a cursor created on the stored query, read with pages(): the five best, edges only between them
    ref = db.cursor(res.query_id, yangdb.Cursor.subgraph(rank=yangdb.Rank(decay=DECAY, weight_property=WEIGHT, top_k=5)))
    pages = list(db.pages(res.query_id, ref.cursor_id, page_size=100000))
    assert len(pages) == 1
    top = pages[0].data
    top_ids = [(n["type"], n["id"]) for n in top.get("nodes") or []]
    assert top_ids == [(n["type"], n["id"]) for n in nodes[:5]]
    kept = set(top_ids)
    assert all((e["source"].get("type"), e["source"]["id"]) in kept and (e["target"].get("type"), e["target"]["id"])
               in kept for e in top.get("edges") or [])

    with pytest.raises(yangdb.BadRequest) as bad:
        db.cypher(QUERY, ontology="Dragons", cursor=yangdb.Cursor.subgraph(rank=yangdb.Rank(decay=2)), page_size=10)
    assert bad.value.status == 400 and "rank.decay" in bad.value.description

    assert doc_queries.ranked_subgraph_check(fuse) == 0
