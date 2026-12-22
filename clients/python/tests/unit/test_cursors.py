import pytest

from yangdb import Budget, Cursor, Knn, Rank
from yangdb.results import Ontology, Page


def test_paths_and_budget():
    assert Cursor.paths().to_dict() == {"cursorType": "paths"}
    b = Budget(max_nodes=3, max_frontier=4, max_edges_per_node=5, max_paths=7, timeout_ms=6, on_breach="truncate")
    assert Cursor.paths(b).to_dict()["budget"] == {
        "maxNodes": 3, "maxFrontier": 4, "maxEdgesPerNode": 5, "maxPaths": 7, "timeoutMs": 6, "onBreach": "truncate"}
    assert Budget().to_dict() == {"onBreach": "fail"}


def test_subgraph_rank():
    c = Cursor.subgraph(rank=Rank(decay=0.5, weight_property="w", top_k=5)).to_dict()
    assert c == {"cursorType": "subgraph", "rank": {"decay": 0.5, "weightProperty": "w", "topK": 5}}
    assert Cursor.subgraph().to_dict() == {"cursorType": "subgraph"}


def test_neighbourhood_knn_text_and_max_ids():
    c = Cursor.neighbourhood(knn=Knn("embedding", (1, 2), 3), max_ids=10, tag="P",
                             budget=Budget(max_nodes=9)).to_dict()
    assert c["knn"] == {"field": "embedding", "vector": [1, 2], "k": 3}
    assert (c["cursorType"], c["maxIds"], c["tag"], c["budget"]["maxNodes"]) == ("neighbourhood", 10, "P", 9)
    assert Cursor.neighbourhood(text="dragon").to_dict()["text"] == {"query": "dragon"}
    assert Cursor.neighbourhood(text={"field": "n", "query": "q"}, aggregate={"field": "f"}).to_dict()["aggregate"] == {
        "field": "f"}


def test_projection_async_flag():
    assert Cursor.projection().to_dict() == {"cursorType": "projection"}
    assert Cursor.projection(async_=True).to_dict() == {"cursorType": "projection", "async": True}


def test_cursor_needs_a_type_and_copies():
    with pytest.raises(ValueError):
        Cursor({})
    c = Cursor.paths()
    c.to_dict()["x"] = 1
    assert "x" not in c.to_dict()
    assert "paths" in repr(c)


ONT = {"ont": "K", "entityTypes": [{"eType": "Paper", "properties": ["id", "embedding", "title"]},
                                   {"eType": "Author", "properties": ["name"]}],
       "relationshipTypes": [{"rType": "authored"}],
       "properties": [{"pType": "embedding", "type": "knn_vector(384, cosinesimil, lucene)"},
                      {"pType": "title", "type": "string"}, {"pType": "name", "type": "string"}]}


def test_ontology_views_and_knn_dimension():
    o = Ontology("K", ONT)
    assert o.entity_types == ["Paper", "Author"] and o.relationship_types == ["authored"]
    assert o.knn_dimension("Paper", "embedding") == 384
    with pytest.raises(ValueError, match="no entity type"):
        o.knn_dimension("Nope", "embedding")
    with pytest.raises(ValueError, match="no property"):
        o.knn_dimension("Author", "embedding")
    with pytest.raises(ValueError, match="not a knn_vector"):
        o.knn_dimension("Paper", "title")


def test_page_rows_shapes():
    assert Page.from_data({"assignments": [{"a": 1}]}, {}).rows == [{"a": 1}]
    assert Page.from_data({"nodes": [1], "edges": [2], "truncated": {"budget": "maxNodes"}}, {}).truncated is True
    assert Page.from_data({"results": {"assignments": [5]}}, {}).rows == [5]
    assert Page.from_data("junk", {}).rows == [] and Page.from_data({"count": 3}, {}).rows == []
