"""The client against the engine's recorded answers (tests/recorded/data, written by record.py in the CI "Docker e2e"
job): each success path, each error row of design section 4, the end of paging, and the retry policy. Every test runs
the sync and the async client."""

import itertools
import warnings

import httpx
import pytest
from conftest import finish, make, run, run_many
from replay import engine, recording, response

import yangdb
from yangdb import _common as c
from yangdb import errors as e


def client(kind, eng, **kwargs):
    return make(kind, eng, **kwargs)


def query_param(request, name):
    return request.url.params.get(name)


# ---- engine and catalog ----------------------------------------------------------------------------------------

def test_health_and_version(kind):
    eng = engine("health", "version", version=None)
    db = client(kind, eng)
    assert run(db, "health") is True
    assert run(db, "version") == "0.18.0-SNAPSHOT"


def test_version_check_accepts_the_recorded_snapshot_version(kind, monkeypatch):
    # the recording is of an 0.18.0-SNAPSHOT engine: compare it with a client of the same major.minor
    monkeypatch.setattr("yangdb._common.__version__", "0.18.0")
    eng = engine("version", "catalog_ontologies")
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        names = run(client(kind, eng, strict_version=True), "ontologies")
    assert "Dragons" in names


def test_catalog_ontology_and_schema(kind):
    eng = engine("catalog_ontology", "catalog_schema")
    db = client(kind, eng)
    ont = run(db, "ontology", "Dragons")
    assert ont.name == "Dragons" and "Dragon" in ont.entity_types and "Own" in ont.relationship_types
    schema = run(db, "schema", "Dragons")
    assert isinstance(schema, dict) and schema


def test_catalog_lists_only_named_ontologies(kind):
    # recorded: some ontologies of the catalog come without an "ont" name; they are left out
    body = recording("catalog_ontologies")["body"]["data"]
    names = run(client(kind, engine("catalog_ontologies")), "ontologies")
    assert names == [o["ont"] for o in body if "ont" in o] and "Dragons" in names


# ---- runs and pages --------------------------------------------------------------------------------------------

def rows_of_pages(pages):
    return [len(p.rows) for p in pages]


def test_cypher_first_page_then_next_pages_to_the_end(kind):
    eng = engine("cypher_run", "cypher_next_page_1", "cypher_next_page_2")
    db = client(kind, eng)
    res = run(db, "cypher", "MATCH ...", ontology="Dragons", page_size=2)
    assert res.query_id == "rec-pages" and res.cursor_id == "1" and len(res.first.rows) == 2
    pages = finish(res.pages(page_size=2))
    # the recorded end is a page without assignments: not yielded, nothing read after it
    assert rows_of_pages(pages) == [2, 1]
    nexts = eng.calls("GET /fuse/query/rec-pages/cursor/1/nextPageData")
    assert len(nexts) == 2 and query_param(nexts[0], "deletePage") == "true"


def test_cursor_then_pages_of_one_row(kind):
    eng = engine("cursor_create", "exact_page_1", "exact_page_2", "exact_page_3", "exact_page_4")
    db = client(kind, eng)
    ref = run(db, "cursor", "rec-cursor", yangdb.Cursor.paths())
    assert ref.cursor_id == "1"
    pages = run(db, "pages", "rec-exact", "1", page_size=1)
    assert rows_of_pages(pages) == [1, 1, 1]


def test_pages_after_the_end_stay_empty(kind):
    eng = engine("cursor_page_after_end")
    assert run(client(kind, eng), "pages", "rec-cursor", "1") == []


def test_v1_run_first_page(kind):
    eng = engine("v1_run")
    res = run(client(kind, eng), "v1", recording("v1_run")["request"]["body"]["query"])
    assert res.first is not None and len(res.first.rows) == 5 and res.first.profile is None


def test_profile_only_on_next_pages(kind):
    eng = engine("cypher_run_profile", "next_page_profile")
    db = client(kind, eng)

    def take_two(res):
        return list(itertools.islice(res.pages(), 2))

    async def take_two_async(res):
        out = []
        async for page in res.pages():
            out.append(page)
            if len(out) == 2:
                break
        return out

    def go(db):
        return take_two(db.cypher("MATCH ...", ontology="Dragons", profile=True))

    async def ago(db):
        return await take_two_async(await db.cypher("MATCH ...", ontology="Dragons", profile=True))

    first, second = run_many(db, ago if kind == "async" else go)
    # recorded: the POST run answers no profile, nextPageData?profile=true sends it beside data
    assert first.profile is None and second.profile["call"] == "page" and second.rows
    nxt = eng.calls("GET /fuse/query/rec-profile/cursor/1/nextPageData")[0]
    assert query_param(nxt, "profile") == "true"


def test_ranked_subgraph_pages(kind):
    eng = engine("subgraph_ranked_run", "subgraph_next_page_1", "subgraph_next_page_2")
    res = run(client(kind, eng), "cypher", "MATCH ...", ontology="Dragons",
              cursor=yangdb.Cursor.subgraph(rank=yangdb.Rank()), page_size=100)
    pages = finish(res.pages(page_size=100))
    # a subgraph page's rows are its nodes then edges; data["rows"] is the engine's count, not the rows
    assert [p.data["resultType"] for p in pages] == ["subgraph", "subgraph"]
    assert rows_of_pages(pages) == [5, 5] and pages[0].rows[0]["score"] >= pages[0].rows[-1]["score"]


def test_subgraph_cursor_pages(kind):
    eng = engine("cursor_create_subgraph", "subgraph_cursor_page_1", "subgraph_cursor_page_2",
                 "subgraph_cursor_page_3")
    db = client(kind, eng)
    ref = run(db, "cursor", "rec-sub", yangdb.Cursor.subgraph())
    pages = run(db, "pages", "rec-sub", ref.cursor_id, page_size=100)
    assert len(pages) == 2 and all(p.rows for p in pages)


def test_neighbourhood_hits_then_end(kind):
    eng = engine("neighbourhood_run", "neighbourhood_next_page_1")
    res = run(client(kind, eng), "cypher", "MATCH ...", ontology="Dragons",
              cursor=yangdb.Cursor.neighbourhood(tag="d"), page_size=10)
    pages = finish(res.pages())
    assert rows_of_pages(pages) == [3] and pages[0].data["resultType"] == "neighbourhood"
    assert len(eng.calls("GET /fuse/query/rec-hood/cursor/1/nextPageData")) == 1


def test_truncated_first_page_has_no_rows_and_ends_paging(kind):
    eng = engine("budget_truncated_run")
    res = run(client(kind, eng), "v1", {"ont": "Dragons", "name": "owners", "elements": []})
    pages = finish(res.pages())
    assert len(pages) == 1 and pages[0].truncated and pages[0].rows == []
    assert pages[0].data["truncated"] == {"budget": "maxNodes", "limit": 3, "hop": "A"}
    assert not eng.calls("GET /fuse/query/rec-budget-cut/cursor/1/nextPageData")


def test_truncated_next_page_without_rows_is_yielded(kind):
    eng = engine("budget_truncated_next_page")
    pages = run(client(kind, eng), "pages", "rec-budget-cut", "1")
    assert len(pages) == 1 and pages[0].truncated and pages[0].rows == []


def test_projection_follows_next_to_the_end(kind):
    eng = engine("projection_read_1", "projection_read_2", "projection_read_3")
    rows = run(client(kind, eng), "projection", "rec-proj", page_size=6)
    assert len(rows) == 17
    reads = eng.calls("GET /fuse/query/rec-proj/projection")
    assert [query_param(r, "after") for r in reads] == [None, "5", "11"]


def test_aggregate_and_delete_projection(kind):
    eng = engine("aggregate_field", "projection_delete")
    db = client(kind, eng)
    agg = run(db, "aggregate", "rec-proj", tag="p2", field="gender", size=5)
    assert agg["field"] == "gender" and agg["groups"][0]["tag"] == "p2"
    assert run(db, "delete_projection", "rec-proj") is None


def test_unknown_query_projection_and_aggregate_are_not_found(kind):
    # recorded: the engine answers 404 for a query it does not know (the error is under error.error)
    eng = engine("projection_read_unknown_query", "aggregate_unknown_query")
    db = client(kind, eng)
    with pytest.raises(e.NotFound) as info:
        run(db, "projection", "no-such-query")
    assert info.value.status == 404 and "no-such-query not found" in info.value.description
    with pytest.raises(e.NotFound):
        run(db, "aggregate", "no-such-query", tag="t", field="f")


def test_delete_query_known_and_unknown(kind):
    eng = engine("delete_query", "delete_query_unknown")
    db = client(kind, eng)
    assert run(db, "delete_query", "rec-pages") is None
    with pytest.raises(e.NotFound):  # recorded: 404, an empty envelope
        run(db, "delete_query", "no-such-query")


def test_delete_query_with_a_read_key_is_forbidden(kind):
    eng = engine("forbidden_delete_query")
    with pytest.raises(e.Forbidden) as info:
        run(client(kind, eng), "delete_query", "no-such-query")
    assert info.value.status == 403 and "'admin' role" in info.value.description


# ---- errors ----------------------------------------------------------------------------------------------------

ERRORS = [
    # recording, exception, status, text in the description
    ("catalog_ontology_missing", e.NotFound, 404, ""),
    ("neighbourhood_too_large", e.NeighbourhoodTooLarge, 422, "neighbourhood too large"),
    ("neighbourhood_no_tag", e.BadRequest, 400, "tag is required"),
    ("budget_refused_run", e.BudgetExceeded, 422, "traversal budget exceeded"),
    ("budget_refused_next_page", e.BudgetExceeded, 422, "traversal budget exceeded"),
    ("aggregate_bad_tag", e.BadRequest, 400, "No element tagged 'nope'"),
    ("rank_decay_refused", e.BadRequest, 400, "rank.decay"),
    ("next_page_unknown_query", e.NotFound, 404, "not found in store"),
    ("next_page_unknown_cursor", e.NotFound, 404, "Cursor with id[99]"),
    ("cursor_create_unknown_query", e.NotFound, 404, "post the query again"),
    ("page_create_unknown_cursor", e.NotFound, 404, "Cursor with id[99]"),  # Q56: was 500
    ("page_create_unknown_query", e.NotFound, 404, "query[no-such-query]"),
    ("cypher_unknown_type", e.BadRequest, 400, "Wyvern"),
    ("cypher_syntax_error", e.BadRequest, 400, "Invalid input"),
    ("unauthorized", e.Unauthorized, 401, "credentials required"),
    ("unauthorized_version", e.Unauthorized, 401, "credentials required"),
    ("unauthorized_wrong_key", e.Unauthorized, 401, "credentials required"),
    ("forbidden", e.Forbidden, 403, "'admin' role"),
    ("next_page_restored_cursor", e.Conflict, 409, "can't return mor"),
    ("cursor_create_restored_query", e.Conflict, 409, "not available after a restart"),
    ("page_create_restored_cursor", e.Conflict, 409, ""),
    ("forbidden_delete_query", e.Forbidden, 403, "'admin' role"),
    ("delete_query_unknown", e.NotFound, 404, ""),
    ("projection_read_unknown_query", e.NotFound, 404, "no-such-query not found"),
    ("aggregate_unknown_query", e.NotFound, 404, "not found"),
    ("cypher_wrong_content_type", e.UnsupportedMediaType, 415, "Unsupported Media Type"),
]


@pytest.mark.parametrize("name,cls,status,text", ERRORS, ids=[row[0] for row in ERRORS])
def test_recorded_status_maps_to_exception(name, cls, status, text):
    assert recording(name)["status"] == status
    with pytest.raises(cls) as info:
        c.handle(response(name))
    err = info.value
    assert type(err) is cls and err.status == status and text in err.description
    assert err.raw == recording(name)["body"]


def test_budget_refusal_fields_from_the_recorded_body(kind):
    eng = engine("budget_refused_run")
    with pytest.raises(e.BudgetExceeded) as info:
        run(client(kind, eng), "v1", {"ont": "Dragons", "name": "owners", "elements": []})
    assert (info.value.budget, info.value.limit, info.value.hop) == ("maxNodes", 3, "A")
    assert info.value.error_code == "traversal budget"


def test_budget_refusal_on_a_later_page(kind):
    eng = engine("budget_refused_next_page")
    with pytest.raises(e.BudgetExceeded) as info:
        run(client(kind, eng), "pages", "rec-budget-next", "1")
    assert (info.value.budget, info.value.limit, info.value.hop) == ("maxNodes", 3, "A")


def test_neighbourhood_too_large_fields(kind):
    eng = engine("neighbourhood_too_large")
    with pytest.raises(e.NeighbourhoodTooLarge) as info:
        run(client(kind, eng), "cypher", "MATCH ...", ontology="Dragons",
            cursor=yangdb.Cursor.neighbourhood(tag="d", max_ids=1))
    assert (info.value.limit, info.value.hop) == (1, "d")


def test_unknown_query_on_next_page_and_cursor(kind):
    eng = engine("next_page_unknown_query", "cursor_create_unknown_query")
    db = client(kind, eng)
    with pytest.raises(e.NotFound):
        run(db, "pages", "no-such-query", "1")
    with pytest.raises(e.NotFound):
        run(db, "cursor", "no-such-query", yangdb.Cursor.paths())


def test_cursor_on_a_restored_query_is_a_conflict(kind):
    eng = engine("cursor_create_restored_query")
    with pytest.raises(e.Conflict) as info:
        run(client(kind, eng), "cursor", "rec-restore", yangdb.Cursor.paths())
    assert info.value.error_code == "Query"


def test_missing_ontology_is_not_found(kind):
    with pytest.raises(e.NotFound):
        run(client(kind, engine("catalog_ontology_missing")), "ontology", "NoSuchOntology")


def test_unauthorized_run_with_auth_on(kind):
    # the version check meets the same 401 and leaves it to the call
    eng = engine("unauthorized_version", "unauthorized", version=None)
    with pytest.raises(e.Unauthorized):
        run(client(kind, eng), "cypher", "MATCH ...", ontology="Dragons")
    assert len(eng.calls("POST /fuse/query/cypher")) == 1


def test_health_stays_open_with_auth_on(kind):
    assert run(client(kind, engine("health_auth_on")), "health") is True


# ---- retries ---------------------------------------------------------------------------------------------------

def unavailable():
    return httpx.Response(503, json={"errorCode": "Unavailable", "errorDescription": "try again"})


def test_get_is_retried_then_answers_the_recorded_body(kind, sleeps):
    eng = engine("catalog_ontologies")
    key = "GET /fuse/catalog/ontology"
    eng.routes[key] = [unavailable(), unavailable()] + eng.routes[key]
    names = run(client(kind, eng), "ontologies")
    assert "Dragons" in names and len(eng.calls(key)) == 3 and sleeps == [0.2, 0.4]


def test_post_is_not_retried(kind, sleeps):
    eng = engine("cypher_run")
    key = "POST /fuse/query/cypher"
    eng.routes[key] = [unavailable()] + eng.routes[key]
    with pytest.raises(e.ServerError):
        run(client(kind, eng), "cypher", "MATCH ...", ontology="Dragons")
    assert len(eng.calls(key)) == 1 and sleeps == []


def test_next_page_is_not_retried(kind, sleeps):
    eng = engine("cypher_next_page_1")
    key = "GET /fuse/query/rec-pages/cursor/1/nextPageData"
    eng.routes[key] = [unavailable()] + eng.routes[key]
    with pytest.raises(e.ServerError):
        run(client(kind, eng), "pages", "rec-pages", "1")
    assert len(eng.calls(key)) == 1 and sleeps == []
