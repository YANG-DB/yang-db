"""Q103: ``pages()`` of a ``graph`` cursor ends, and its last page is the whole graph."""

from __future__ import annotations

import itertools

import yangdb

QUERY = "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *"
MOST = 50


def elements(page):
    (graph,) = page.rows
    return ({(e["eType"], e["id"]) for e in graph["entities"]},
            {(r["rType"], r["rID"]) for r in graph["relationships"]})


def test_pages_of_a_graph_cursor_end_with_the_whole_graph(db):
    graph = yangdb.Cursor({"cursorType": "graph"})
    paths = len(db.cypher(QUERY, ontology="Dragons", cursor=yangdb.Cursor.paths(), page_size=100000).first.rows)
    whole = elements(db.cypher(QUERY, ontology="Dragons", cursor=graph, page_size=100000).first)
    assert whole[1]

    size = paths // 4 + 1
    res = db.cypher(QUERY, ontology="Dragons", cursor=graph, page_size=size)
    pages = list(itertools.islice(res.pages(page_size=size), MOST))
    assert len(pages) == -(-paths // size) + 1  # the pages with rows, then the graph once more
    assert elements(pages[0]) != whole and elements(pages[-2]) == elements(pages[-1]) == whole
