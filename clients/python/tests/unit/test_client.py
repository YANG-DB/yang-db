import inspect
import warnings

import httpx
import pytest
from conftest import MM, Engine, body_of, envelope, finish, jresp, make, run, run_many

import yangdb
from yangdb import errors as e

Q = {"ont": "Dragons", "name": "owners", "elements": [{"eNum": 0, "type": "Start", "next": 1},
                                                      {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person"}]}


def run_response(rows, truncated=None, profile_info=None):
    data = {"assignments": rows}
    if truncated:
        data["truncated"] = truncated
    cursor = {"resourceId": "7", "pageResourceInfos": [{"resourceId": "1", "data": data}]}
    if profile_info:
        cursor["profileInfo"] = profile_info
    return jresp(201, envelope({"resourceId": "q1", "cursorResourceInfos": [cursor]}))


def page_response(rows, **data):
    return jresp(200, envelope({"assignments": rows, **data}))


# ---- connect, auth, timeouts ----

def test_api_key_header_and_base_url(kind):
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})
    c = make(kind, eng, api_key="ydb_a_b")
    assert run(c, "health") is True
    req = eng.calls("GET /fuse/health")[0]
    assert req.headers["authorization"] == "ApiKey ydb_a_b"
    assert req.headers["accept"] == "application/json"
    assert req.headers["user-agent"].startswith("yangdb-python/")


def test_basic_auth_header(kind):
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})
    run(make(kind, eng, auth=("bob", "pw")), "health")
    assert eng.calls("GET /fuse/health")[0].headers["authorization"] == "Basic Ym9iOnB3"


def test_api_key_and_basic_are_exclusive(kind):
    with pytest.raises(ValueError, match="not both"):
        make(kind, Engine(), api_key="k", auth=("a", "b"))


def test_no_credentials_no_authorization_header(kind):
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})
    run(make(kind, eng), "health")
    assert "authorization" not in eng.requests[-1].headers


def test_trailing_slash_in_base_url_and_context_manager():
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})
    with yangdb.YangDB("http://engine:8888/", transport=httpx.MockTransport(eng)) as db:
        assert db.health()
    assert eng.requests[-1].url.path == "/fuse/health"


def test_async_context_manager():
    import asyncio
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})

    async def go():
        async with yangdb.AsyncYangDB("http://engine:8888", transport=httpx.MockTransport(eng)) as db:
            return await db.health()
    assert asyncio.run(go()) is True


def test_timeouts_per_client_and_per_call(kind):
    seen = []

    def handler(request):
        seen.append(request.extensions["timeout"])
        return httpx.Response(200, text="ok")
    eng = Engine({"GET /fuse/health": handler})
    c = make(kind, eng, timeout=7.0, check_version=False)
    run(c, "health")
    run(c, "health", timeout=2.5)
    assert seen[0]["read"] == 7.0 and seen[1]["read"] == 2.5
    default = make(kind, eng, check_version=False)
    run(default, "health")
    assert seen[2]["read"] == 30.0 and seen[2]["connect"] == 5.0


# ---- health, version ----

def test_health_false_when_down(kind):
    eng = Engine({"GET /fuse/health": httpx.Response(500, text="down")})
    assert run(make(kind, eng, retries=0), "health") is False

    def boom(request):
        raise httpx.ConnectError("refused")
    assert run(make(kind, Engine({"GET /fuse/health": boom}), retries=0), "health") is False


def test_health_raises_on_auth_failure(kind):
    eng = Engine({"GET /fuse/health": jresp(401, {"errorDescription": "no key"})})
    with pytest.raises(e.Unauthorized):
        run(make(kind, eng), "health")


def test_version_is_plain_text(kind):
    eng = Engine(version="0.18.3\n")
    assert run(make(kind, eng), "version") == "0.18.3"


# ---- cypher / v1 ----

def test_cypher_body_and_first_page(kind):
    eng = Engine({"POST /fuse/query/cypher": run_response([{"n": 1}, {"n": 2}], profile_info=[{"step": 1}])})
    c = make(kind, eng)
    res = run(c, "cypher", "MATCH (p:Person) RETURN p", ontology="Dragons", parameters={"v": [0.1]}, page_size=50,
              profile=True, cursor=yangdb.Cursor.paths(yangdb.Budget(max_nodes=9)))
    body = body_of(eng.calls("POST /fuse/query/cypher")[0])
    assert body["query"] == "MATCH (p:Person) RETURN p" and body["ontology"] == "Dragons" and body["type"] == "cypher"
    assert body["parameters"] == {"v": [0.1]} and body["id"].startswith("yangdb-")
    cr = body["createCursorRequest"]
    # no createCursorRequest.profile: it only turns on the engine's Gremlin profiler, whose output no route sends
    assert cr["cursorType"] == "paths" and cr["budget"]["maxNodes"] == 9 and "profile" not in cr
    assert cr["createPageRequest"] == {"pageSize": 50, "fetch": True}
    assert (res.query_id, res.cursor_id) == ("q1", "7")
    assert res.first.rows == [{"n": 1}, {"n": 2}] and res.first.profile is None
    assert res.raw["data"]["resourceId"] == "q1"


def test_cypher_defaults_to_paths_without_parameters(kind):
    eng = Engine({"POST /fuse/query/cypher": run_response([])})
    run(make(kind, eng), "cypher", "MATCH (n) RETURN n", ontology="O")
    body = body_of(eng.calls("POST /fuse/query/cypher")[0])
    assert body["createCursorRequest"]["cursorType"] == "paths" and "parameters" not in body
    assert "profile" not in body["createCursorRequest"]


def test_v1_accepts_dict_and_model_like(kind):
    eng = Engine({"POST /fuse/query": run_response([{"a": 1}])})
    c = make(kind, eng)
    run(c, "v1", Q, cursor=yangdb.Cursor.subgraph())

    class Model:
        def to_dict(self):
            return dict(Q)
    run(c, "v1", Model())
    first, second = [body_of(r) for r in eng.calls("POST /fuse/query")]
    assert first["query"] == Q and first["ontology"] == "Dragons" and first["name"] == "owners"
    assert first["createCursorRequest"]["cursorType"] == "subgraph"
    assert second["query"] == Q


def test_result_without_cursor_or_page(kind):
    eng = Engine({"POST /fuse/query/cypher": jresp(201, envelope({"resourceId": "q9"}))})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    assert res.first is None and res.cursor_id is None and finish(res.pages()) == [] and finish(res.rows()) == []


def test_delete_query_and_projection(kind):
    eng = Engine({"DELETE /fuse/query/q1": jresp(202, envelope()), "DELETE /fuse/query/q1/projection": jresp(200, envelope({"deleted": 1}))})
    c = make(kind, eng)
    assert run(c, "delete_query", "q1") is None
    assert run(c, "delete_projection", "q1") is None


# ---- cursors and paging ----

def test_cursor_creates_and_returns_ref(kind):
    eng = Engine({"POST /fuse/query/q1/cursor": jresp(201, envelope({"resourceId": "3", "resourceUrl": "u", "state": "s"}))})
    ref = run(make(kind, eng), "cursor", "q1", yangdb.Cursor.subgraph(rank=yangdb.Rank(top_k=2)))
    assert (ref.cursor_id, ref.url, ref.state) == ("3", "u", "s")
    assert body_of(eng.calls("POST /fuse/query/q1/cursor")[0]) == {"cursorType": "subgraph", "rank": {"topK": 2}}


def test_cursor_without_resource_id_raises(kind):
    eng = Engine({"POST /fuse/query/q1/cursor": jresp(201, envelope({}))})
    with pytest.raises(e.YangDBError, match="no cursor"):
        run(make(kind, eng), "cursor", "q1", yangdb.Cursor.paths())


NEXT = "GET /fuse/query/q1/cursor/7/nextPageData"


def test_pages_stop_at_the_empty_page(kind):
    eng = Engine({NEXT: [page_response([1, 2]), page_response([3]), page_response([])]})
    pages = run(make(kind, eng), "pages", "q1", "7", page_size=2, delete_page=False)
    assert [p.rows for p in pages] == [[1, 2], [3]]
    q = eng.calls(NEXT)[0].url.params
    assert q["pageSize"] == "2" and q["deletePage"] == "false"
    assert len(eng.calls(NEXT)) == 3


def test_pages_of_a_graph_cursor_end_and_the_last_is_the_whole_graph(kind):
    """Q103: each page is the graph so far; the engine repeats the whole graph once, then answers no row"""
    one, two = {"entities": [{"id": "1"}]}, {"entities": [{"id": "1"}, {"id": "2"}]}
    eng = Engine({"POST /fuse/query/cypher": run_response([one]),
                  NEXT: [page_response([two]), page_response([two]), page_response([])]})
    res = run(make(kind, eng), "cypher", "x", ontology="O", cursor=yangdb.Cursor({"cursorType": "graph"}))
    assert [p.rows for p in finish(res.pages(page_size=1))] == [[one], [two], [two]]
    assert len(eng.calls(NEXT)) == 3


def test_pages_delete_page_default_and_truncated_end(kind):
    eng = Engine({NEXT: [page_response([1], truncated={"budget": "maxNodes", "limit": 3, "hop": "A"}), page_response([9])]})
    pages = run(make(kind, eng), "pages", "q1", "7")
    assert len(pages) == 1 and pages[0].truncated is True
    assert eng.calls(NEXT)[0].url.params["deletePage"] == "true" and len(eng.calls(NEXT)) == 1


def test_result_pages_and_rows_walk_first_then_next(kind):
    eng = Engine({"POST /fuse/query/cypher": run_response([{"r": 1}]), NEXT: [page_response([{"r": 2}]), page_response([])]})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    assert finish(res.rows()) == [{"r": 1}, {"r": 2}]


def test_result_pages_with_page_size_and_after_empty_first(kind):
    eng = Engine({"POST /fuse/query/cypher": run_response([{"r": 1}]), NEXT: page_response([])})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    assert len(finish(res.pages(page_size=5))) == 1
    assert eng.calls(NEXT)[0].url.params["pageSize"] == "5"
    empty = Engine({"POST /fuse/query/cypher": run_response([])})
    res = run(make(kind, empty), "cypher", "x", ontology="O")
    assert finish(res.pages()) == [res.first] and not empty.calls(NEXT)


def test_result_stops_after_a_truncated_first_page(kind):
    eng = Engine({"POST /fuse/query/cypher": run_response([{"r": 1}], truncated={"budget": "maxNodes"})})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    assert [p.truncated for p in finish(res.pages())] == [True] and not eng.calls(NEXT)


def table(rows, truncated=None):
    data = {"resultType": "table", "columns": ["p.id", "n"], "rows": rows}
    return {**data, "truncated": truncated} if truncated else data


def table_run(data):
    return jresp(201, envelope({"resourceId": "q1", "cursorResourceInfos": [
        {"resourceId": "7", "pageResourceInfos": [{"resourceId": "1", "data": data}]}]}))


def test_the_rows_of_a_cypher_aggregate_are_dicts_by_column(kind):
    eng = Engine({"POST /fuse/query/cypher": table_run(table([["69", 3], [None, 1]])),
                  NEXT: [jresp(200, envelope(table([["7", 1]]))), jresp(200, envelope(table([])))]})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    assert res.first.rows == [{"p.id": "69", "n": 3}, {"p.id": None, "n": 1}]
    assert finish(res.rows()) == [{"p.id": "69", "n": 3}, {"p.id": None, "n": 1}, {"p.id": "7", "n": 1}]


def test_a_truncated_aggregate_is_read_to_its_end(kind):
    flag = {"budget": "maxGroups", "limit": 2, "effect": "e", "alternatives": ["a"]}
    eng = Engine({"POST /fuse/query/cypher": table_run(table([["69", 3]], flag)),
                  NEXT: [jresp(200, envelope(table([["7", 1]], flag))), jresp(200, envelope(table([], flag)))]})
    res = run(make(kind, eng), "cypher", "x", ontology="O")
    pages = finish(res.pages())
    assert [p.rows for p in pages] == [[{"p.id": "69", "n": 3}], [{"p.id": "7", "n": 1}], []]
    assert all(p.truncated for p in pages) and pages[0].data["truncated"]["effect"] == "e"
    assert len(eng.calls(NEXT)) == 2


# ---- projection, aggregate ----

PROJ = "GET /fuse/query/q1/projection"


def proj(rows, nxt):
    return jresp(200, envelope({"results": {"assignments": rows}, "next": nxt, "total": 3}))


def test_projection_follows_after(kind):
    eng = Engine({PROJ: [proj([1, 2], 2), proj([3], 3), proj([], None)]})
    rows = run(make(kind, eng), "projection", "q1", page_size=2)
    assert rows == [1, 2, 3]
    params = [dict(r.url.params) for r in eng.calls(PROJ)]
    assert params == [{"pageSize": "2"}, {"pageSize": "2", "after": "2"}, {"pageSize": "2", "after": "3"}]


def test_projection_ends_without_next(kind):
    eng = Engine({PROJ: proj([1], None)})
    assert run(make(kind, eng), "projection", "q1") == [1] and len(eng.calls(PROJ)) == 1


def test_aggregate(kind):
    eng = Engine({PROJ + "/aggregate": jresp(200, envelope({"tags": {"B": {}}}))})
    out = run(make(kind, eng), "aggregate", "q1", tag="B", field="color", size=5)
    assert out == {"tags": {"B": {}}}
    assert dict(eng.calls(PROJ + "/aggregate")[0].url.params) == {"tag": "B", "field": "color", "size": "5"}
    none = Engine({PROJ + "/aggregate": jresp(200, envelope())})
    assert run(make(kind, none), "aggregate", "q1", tag="B", field="f") == {}


# ---- catalog ----

ONT = {"ont": "K", "entityTypes": [{"eType": "Paper", "properties": ["embedding"]}],
       "properties": [{"pType": "embedding", "type": "knn_vector(4)"}]}


def test_ontologies_ontology_schema(kind):
    eng = Engine({"GET /fuse/catalog/ontology": jresp(200, envelope([ONT, {"ont": "D"}])),
                  "GET /fuse/catalog/ontology/K": jresp(200, envelope(ONT)),
                  "GET /fuse/catalog/schema/K": jresp(200, envelope('{"index": "k"}'))})
    c = make(kind, eng)
    assert run(c, "ontologies") == ["K", "D"]
    o = run(c, "ontology", "K")
    assert o.name == "K" and o.entity_types == ["Paper"] and o.raw == ONT
    assert run(c, "schema", "K") == {"index": "k"}
    assert run(c, "knn_dimension", "K", "Paper", "embedding") == 4


def test_ontology_missing_data_is_not_found(kind):
    eng = Engine({"GET /fuse/catalog/ontology/X": jresp(200, envelope()),
                  "GET /fuse/catalog/schema/X": jresp(200, envelope(["not", "a", "dict"]))})
    with pytest.raises(e.NotFound):
        run(make(kind, eng), "ontology", "X")
    assert run(make(kind, eng), "schema", "X") == {}


# ---- errors through the client ----

@pytest.mark.parametrize("status,cls", [(400, e.BadRequest), (401, e.Unauthorized), (403, e.Forbidden),
                                        (404, e.NotFound), (409, e.Conflict), (500, e.ServerError)])
def test_status_raises_typed_error(kind, status, cls):
    eng = Engine({"POST /fuse/query/cypher": jresp(status, {"errorCode": "E", "errorDescription": "nope"})})
    with pytest.raises(cls) as info:
        run(make(kind, eng), "cypher", "x", ontology="O")
    assert info.value.status == status and info.value.description == "nope"


def test_budget_refusal_on_run_with_structured_fields(kind):
    body = envelope({"errorCode": "BUDGET", "errorDescription": "traversal budget exceeded: maxNodes=3 at hop 'A'.",
                     "budget": "maxNodes", "limit": 3, "hop": "A"})
    eng = Engine({"POST /fuse/query": jresp(422, body)})
    with pytest.raises(e.BudgetExceeded) as info:
        run(make(kind, eng), "v1", Q, cursor=yangdb.Cursor.paths(yangdb.Budget(max_nodes=3)))
    assert (info.value.budget, info.value.limit, info.value.hop) == ("maxNodes", 3, "A")


def test_budget_refusal_next_page_text_only(kind):
    text = "traversal budget exceeded: maxFrontier=2 at hop 'B'. Narrow"
    eng = Engine({NEXT: jresp(422, envelope({"error": {"errorDescription": text}}))})
    with pytest.raises(e.BudgetExceeded) as info:
        run(make(kind, eng), "pages", "q1", "7")
    assert (info.value.budget, info.value.limit, info.value.hop) == ("maxFrontier", 2, "B")


def test_error_in_a_200_envelope_raises(kind):
    eng = Engine({"POST /fuse/query/cypher": jresp(200, envelope({"error": {"errorDescription": "bad plan"}}))})
    with pytest.raises(e.YangDBError, match="bad plan"):
        run(make(kind, eng), "cypher", "x", ontology="O")


def test_connect_and_read_failures_are_transport_errors(kind):
    def refused(request):
        raise httpx.ConnectError("refused")

    def slow(request):
        raise httpx.ReadTimeout("slow")
    with pytest.raises(e.TransportError) as info:
        run(make(kind, Engine({"POST /fuse/query/cypher": refused}), check_version=False), "cypher", "x", ontology="O")
    assert info.value.status is None and isinstance(info.value.__cause__, httpx.ConnectError)
    with pytest.raises(e.TransportError):
        run(make(kind, Engine({"GET /fuse/version": slow}), check_version=False, retries=3), "version")


def test_other_httpx_errors_are_transport_errors(kind):
    def bad(request):
        raise httpx.DecodingError("garbled")
    # an HTTPError that is not a TransportError is wrapped too
    class Odd(httpx.HTTPError):
        pass

    def odd(request):
        raise Odd("odd")
    for h in (bad, odd):
        with pytest.raises(e.TransportError):
            run(make(kind, Engine({"GET /fuse/version": h}), check_version=False), "version")


# ---- retries ----

def test_get_retried_on_connect_error_with_backoff(kind, sleeps):
    calls = []

    def flaky(request):
        calls.append(1)
        if len(calls) < 3:
            raise httpx.ConnectError("refused")
        return jresp(200, envelope([{"ont": "D"}]))
    eng = Engine({"GET /fuse/catalog/ontology": flaky})
    assert run(make(kind, eng, check_version=False), "ontologies") == ["D"]
    assert len(calls) == 3 and sleeps == [0.2, 0.4]


@pytest.mark.parametrize("status", [502, 503, 504])
def test_get_retried_on_gateway_statuses(kind, sleeps, status):
    eng = Engine({"GET /fuse/catalog/ontology": [httpx.Response(status), jresp(200, envelope([]))]})
    assert run(make(kind, eng, check_version=False), "ontologies") == []
    assert len(eng.calls("GET /fuse/catalog/ontology")) == 2 and len(sleeps) == 1


def test_get_gives_up_after_retries(kind, sleeps):
    eng = Engine({"GET /fuse/catalog/ontology": httpx.Response(503, text="busy")})
    with pytest.raises(e.ServerError) as info:
        run(make(kind, eng, retries=2, check_version=False), "ontologies")
    assert len(eng.calls("GET /fuse/catalog/ontology")) == 3 and info.value.description == "busy"


def test_get_not_retried_on_500_or_read_timeout(kind, sleeps):
    eng = Engine({"GET /fuse/catalog/ontology": httpx.Response(500)})
    with pytest.raises(e.ServerError):
        run(make(kind, eng, check_version=False), "ontologies")
    assert len(eng.calls("GET /fuse/catalog/ontology")) == 1 and sleeps == []

    def slow(request):
        raise httpx.ReadTimeout("slow")
    eng = Engine({"GET /fuse/catalog/ontology": slow})
    with pytest.raises(e.TransportError):
        run(make(kind, eng, check_version=False), "ontologies")
    assert sleeps == []


def test_post_is_never_retried(kind, sleeps):
    def refused(request):
        raise httpx.ConnectError("refused")
    for routes in ({"POST /fuse/query/cypher": refused}, {"POST /fuse/query/cypher": httpx.Response(503)}):
        eng = Engine(routes)
        with pytest.raises(e.YangDBError):
            run(make(kind, eng, check_version=False), "cypher", "x", ontology="O")
        assert len(eng.calls("POST /fuse/query/cypher")) == 1
    eng = Engine({"POST /fuse/query": httpx.Response(502), "POST /fuse/query/q1/cursor": httpx.Response(504)})
    with pytest.raises(e.ServerError):
        run(make(kind, eng, check_version=False), "v1", Q)
    with pytest.raises(e.ServerError):
        run(make(kind, eng, check_version=False), "cursor", "q1", yangdb.Cursor.paths())
    assert len(eng.requests) == 2 and sleeps == []


def test_next_page_data_is_never_retried(kind, sleeps):
    for answer in (httpx.Response(503), httpx.Response(502)):
        eng = Engine({NEXT: answer})
        with pytest.raises(e.ServerError):
            run(make(kind, eng, check_version=False), "pages", "q1", "7")
        assert len(eng.calls(NEXT)) == 1

    def refused(request):
        raise httpx.ConnectError("refused")
    eng = Engine({NEXT: refused})
    with pytest.raises(e.TransportError):
        run(make(kind, eng, check_version=False), "pages", "q1", "7")
    assert len(eng.calls(NEXT)) == 1 and sleeps == []


def test_deletes_are_not_retried(kind, sleeps):
    eng = Engine({"DELETE /fuse/query/q1": httpx.Response(503)})
    with pytest.raises(e.ServerError):
        run(make(kind, eng, check_version=False), "delete_query", "q1")
    assert len(eng.calls("DELETE /fuse/query/q1")) == 1


def test_retries_zero_disables(kind, sleeps):
    eng = Engine({"GET /fuse/catalog/ontology": httpx.Response(503)})
    with pytest.raises(e.ServerError):
        run(make(kind, eng, retries=0, check_version=False), "ontologies")
    assert len(eng.requests) == 1


# ---- version check ----

def hit(kind, eng, **kw):
    eng.routes.setdefault("GET /fuse/catalog/ontology", jresp(200, envelope([])))
    return run(make(kind, eng, **kw), "ontologies")


def test_same_major_minor_no_warning_and_checked_once(kind):
    eng = Engine(version=MM + ".9-SNAPSHOT")
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        c = make(kind, eng)
        eng.routes["GET /fuse/catalog/ontology"] = jresp(200, envelope([]))
        run(c, "ontologies")
        run(c, "ontologies")
    assert len(eng.calls("GET /fuse/version")) == 1


def test_different_minor_warns_once(kind):
    eng = Engine(version="0.17.1")
    eng.routes["GET /fuse/catalog/ontology"] = jresp(200, envelope([]))
    c = make(kind, eng)
    with pytest.warns(yangdb.VersionMismatchWarning, match="0.17.1"):
        run(c, "ontologies")
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        run(c, "ontologies")


def test_strict_version_raises(kind):
    eng = Engine(version="1.0.0")
    eng.routes["GET /fuse/catalog/ontology"] = jresp(200, envelope([]))
    with pytest.raises(e.VersionMismatchError):
        run(make(kind, eng, strict_version=True), "ontologies")
    assert not eng.calls("GET /fuse/catalog/ontology")


def test_strict_version_passes_on_match(kind):
    assert hit(kind, Engine(), strict_version=True) == []


def test_check_version_off_never_asks(kind):
    eng = Engine(version="9.9.9")
    assert hit(kind, eng, check_version=False) == []
    assert not eng.calls("GET /fuse/version")


def test_missing_version_route_warns_once(kind):
    eng = Engine({"GET /fuse/version": jresp(404, {"errorDescription": "no"}),
                  "GET /fuse/catalog/ontology": jresp(200, envelope([]))})
    c = make(kind, eng)
    with pytest.warns(yangdb.VersionMismatchWarning, match="unknown"):
        run(c, "ontologies")
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        run(c, "ontologies")
    assert len(eng.calls("GET /fuse/version")) == 1


def test_unreadable_version_warns(kind):
    eng = Engine(version="snapshot")
    with pytest.warns(yangdb.VersionMismatchWarning, match="not understood"):
        hit(kind, eng)


def test_version_route_unauthorized_is_left_to_the_call(kind):
    eng = Engine({"GET /fuse/version": jresp(401, {"errorDescription": "key"}),
                  "GET /fuse/catalog/ontology": jresp(200, envelope([]))})
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        assert run(make(kind, eng), "ontologies") == []


def test_version_check_transport_error_is_raised_and_retried_next_call(kind):
    state = {"up": False}

    def version(request):
        if not state["up"]:
            raise httpx.ConnectError("refused")
        return httpx.Response(200, text=MM + ".0")
    eng = Engine({"GET /fuse/version": version, "GET /fuse/catalog/ontology": jresp(200, envelope([]))})
    c = make(kind, eng, retries=0)
    with pytest.raises(e.TransportError):
        run(c, "ontologies")
    state["up"] = True
    assert run(c, "ontologies") == []
    assert len(eng.calls("GET /fuse/version")) == 2


# ---- sync and async stay in step ----

def public(cls):
    return {n for n, _ in inspect.getmembers(cls, inspect.isfunction) if not n.startswith("_")}


def test_parity_same_public_methods():
    assert public(yangdb.YangDB) == public(yangdb.AsyncYangDB)
    assert public(yangdb.Result) == public(yangdb.AsyncResult)


def test_parity_same_signatures_and_asyncness():
    for name in public(yangdb.YangDB):
        sync, aio = getattr(yangdb.YangDB, name), getattr(yangdb.AsyncYangDB, name)
        assert inspect.signature(sync).parameters.keys() == inspect.signature(aio).parameters.keys(), name
        if name in ("pages", "projection"):
            assert inspect.isgeneratorfunction(sync) and inspect.isasyncgenfunction(aio), name
        elif name == "close":
            assert inspect.iscoroutinefunction(aio)
        else:
            assert inspect.iscoroutinefunction(aio) and not inspect.iscoroutinefunction(sync), name


def test_parity_constructor_arguments():
    a = inspect.signature(yangdb.YangDB.__init__).parameters.keys()
    b = inspect.signature(yangdb.AsyncYangDB.__init__).parameters.keys()
    assert a == b


def test_run_many_helper_covers_both_kinds(kind):
    eng = Engine({"GET /fuse/health": httpx.Response(200, text="ok")})
    c = make(kind, eng)

    def fn(client):
        return client.health()
    assert finish(run_many(c, fn)) is True
