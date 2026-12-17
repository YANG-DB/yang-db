"""Port of doc_queries.projection_read_check and projection_aggregate_check (projection-and-count.md) to the client:
a projection cursor saves one row per result; ``projection()`` reads every row back once, following ``after``;
``aggregate()`` counts a field's values and statistics; an unknown tag is a 400."""

from __future__ import annotations

import pytest

import yangdb

QUERY = "Match (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) return *"


def p2_ids(rows):
    return {str(e.get("id") or e.get("eID")) for row in rows for e in row.get("entities", [])
            if "p2" in (e.get("eTag") if isinstance(e.get("eTag"), list) else [e.get("eTag")])}


def test_projection_read_and_aggregate_agree_with_doc_queries(db, fuse, doc_queries, opensearch):
    plain = db.cypher(QUERY, ontology="Dragons", page_size=100000).first.rows
    res = db.cypher(QUERY, ontology="Dragons", cursor=yangdb.Cursor.projection())
    qid = res.query_id
    opensearch("POST", "/projection_dragons/_refresh")
    stored = opensearch("POST", "/projection_dragons/_count", {"query": {"term": {"queryId": qid}}})["count"]
    assert stored == len({r["rID"] for row in plain for r in row.get("relationships", [])}) > 0

    # read-back, page by page: every row once
    rows = list(db.projection(qid, page_size=max(1, stored // 3)))
    assert len(rows) == stored
    assert len({r["rID"] for row in rows for r in row.get("relationships", [])}) == stored

    # aggregate: one gender among the saved p2, and the height statistics over every saved row
    gender = db.aggregate(qid, tag="p2", field="gender")["groups"][0]
    assert [(v["value"], v["rows"], v["distinct"]) for v in gender.get("values", [])] == \
        [("FEMALE", stored, len(p2_ids(plain)))]
    height = db.aggregate(qid, tag="p2", field="height")["groups"][0].get("stats") or {}
    assert height.get("count") == stored and height["min"] <= height["avg"] <= height["max"]
    with pytest.raises(yangdb.BadRequest):
        db.aggregate(qid, tag="nope", field="gender")

    # the originals, on the same saved rows
    raw = doc_queries.run(fuse, QUERY)["raw"]
    assert doc_queries.projection_read_check(fuse, qid, stored) == 0
    assert doc_queries.projection_aggregate_check(fuse, qid, stored, raw) == 0
