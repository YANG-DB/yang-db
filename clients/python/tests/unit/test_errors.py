import httpx
import pytest

from yangdb import errors as e
from yangdb._common import handle


def err(status, body, text=""):
    return e.error_from(status, body, text)


@pytest.mark.parametrize("status,cls", [
    (400, e.BadRequest), (401, e.Unauthorized), (403, e.Forbidden), (404, e.NotFound), (409, e.Conflict),
    (422, e.Unprocessable), (500, e.ServerError), (503, e.ServerError), (418, e.YangDBError),
])
def test_status_maps_to_exception(status, cls):
    x = err(status, {"errorCode": "C1", "errorDescription": "boom"})
    assert type(x) is cls
    assert (x.status, x.error_code, x.description) == (status, "C1", "boom")
    assert x.raw == {"errorCode": "C1", "errorDescription": "boom"}
    assert str(x) == f"HTTP {status}: boom"


def test_all_errors_are_yangdb_errors():
    for cls in (e.BadRequest, e.BudgetExceeded, e.NeighbourhoodTooLarge, e.Unprocessable, e.Unauthorized, e.Forbidden,
                e.NotFound, e.Conflict, e.UnsupportedMediaType, e.ServerError, e.TransportError,
                e.VersionMismatchError):
        assert issubclass(cls, e.YangDBError)
    assert issubclass(e.BudgetExceeded, e.Unprocessable) and issubclass(e.NeighbourhoodTooLarge, e.Unprocessable)
    assert str(e.YangDBError("no status")) == "no status"


def test_budget_from_structured_fields_wins_over_text():
    body = {"data": {"error": {"errorCode": "BUDGET", "errorDescription":
                               "traversal budget exceeded: maxFrontier=9 at hop 'Z'", "budget": "maxNodes",
                               "limit": 3, "hop": "A"}}}
    x = err(422, body)
    assert isinstance(x, e.BudgetExceeded)
    assert (x.budget, x.limit, x.hop) == ("maxNodes", 3, "A")


def test_budget_text_fallback_for_an_older_engine():
    text = "traversal budget exceeded: maxNodes=3 at hop 'A'. Narrow the pattern, raise the budget"
    x = err(422, {"data": {"error": {"errorDescription": text}}})
    assert isinstance(x, e.BudgetExceeded)
    assert (x.budget, x.limit, x.hop) == ("maxNodes", 3, "A")


def test_neighbourhood_too_large_structured_and_text():
    x = err(422, {"data": {"errorDescription": "x", "limit": 50, "hop": "B"}})
    assert isinstance(x, e.NeighbourhoodTooLarge) and (x.limit, x.hop) == (50, "B")
    text = "neighbourhood too large: more than maxIds=50 nodes reached under 'B'"
    x = err(422, {"data": {"errorDescription": text}})
    assert isinstance(x, e.NeighbourhoodTooLarge) and (x.limit, x.hop) == (50, "B")


def test_other_422_is_plain_unprocessable():
    x = err(422, {"errorDescription": "something else"})
    assert type(x) is e.Unprocessable


def test_page_create_error_uses_message_with_structured_fields():
    x = err(422, {"error": {"message": "budget gone", "budget": "maxEdgesPerNode", "limit": "7", "hop": "R"}})
    assert isinstance(x, e.BudgetExceeded)
    assert (x.description, x.budget, x.limit, x.hop) == ("budget gone", "maxEdgesPerNode", 7, "R")


def test_non_numeric_limit_is_none():
    x = err(422, {"errorDescription": "t", "budget": "maxNodes", "limit": "many"})
    assert isinstance(x, e.BudgetExceeded) and x.limit is None and x.hop is None


@pytest.mark.parametrize("body", [
    {"errorDescription": "T"},                                          # the body itself
    {"error": {"errorDescription": "T"}},                               # envelope error
    {"data": {"errorDescription": "T"}},                                # /run routes
    {"data": {"error": {"errorDescription": "T"}}},                     # create, nextPageData
    {"data": {"cursorResourceInfos": [{"error": {"errorDescription": "T"}}]}},          # cursor error
    {"data": {"cursorResourceInfos": [{"pageResourceInfos": [{"error": {"errorDescription": "T"}}]}]}},
])
def test_error_text_places(body):
    assert err(400, body).description == "T"


def test_first_place_wins():
    body = {"error": {"errorDescription": "first"}, "data": {"errorDescription": "second"}}
    assert err(400, body).description == "first"


def test_no_error_object_uses_plain_text_then_status():
    assert err(502, "Bad gateway text", "Bad gateway text").description == "Bad gateway text"
    assert err(500, None).description == "HTTP 500"


def test_envelope_error_in_a_2xx_raises():
    resp = httpx.Response(200, json={"data": {"error": {"errorCode": "X", "errorDescription": "failed"}}})
    with pytest.raises(e.YangDBError) as info:
        handle(resp)
    assert info.value.status == 200 and info.value.description == "failed" and info.value.error_code == "X"
    assert info.value.raw["data"]["error"]["errorCode"] == "X"


def test_message_alone_in_a_2xx_is_not_an_error():
    assert handle(httpx.Response(200, json={"data": {"message": "hello"}})) == {"data": {"message": "hello"}}


def test_handle_decodes_text_and_bad_json():
    assert handle(httpx.Response(200, text="0.18.0", headers={"content-type": "text/plain"})) == "0.18.0"
    assert handle(httpx.Response(200, text="{not json", headers={"content-type": "application/json"})) == "{not json"


def test_conflict_says_when_to_ask_again_only_when_that_helps():
    held = {"errorDescription": "cursor q/1 can't return more pages here (running_elsewhere)", "retryAfterSeconds": 12}
    for body in ({"data": {"error": held}}, {"error": {"message": held["errorDescription"], "retryAfterSeconds": 12}}):
        x = err(409, body)
        assert type(x) is e.Conflict and x.retry_after == 12
    assert err(409, {"error": {"message": "interrupted"}}).retry_after is None
    assert err(409, None, "conflict").retry_after is None
