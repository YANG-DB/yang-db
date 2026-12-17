#!/usr/bin/env python3
"""Records the engine's real answers to every route family the Python client calls, for the unit tests to replay.

Run against a live engine with the tutorial data loaded (``docker/e2e/doc_queries.py --load``). The CI "Docker e2e"
job runs it twice and uploads the files as the ``python-client-recordings`` artifact:

    python3 clients/python/tests/recorded/record.py --url http://localhost:8888            # auth off
    YANGDB_E2E_ADMIN_PASSWORD=... python3 clients/python/tests/recorded/record.py --phase auth   # after the restart
                                                                                                 # with auth on

Each call writes ``data/<name>.json``: the request (method, path, query parameters, body, which kind of credentials)
and the answer (status, content type, body). No request header is written, and any API key, secret or password hash
in a body is replaced, so the files can be committed. ``data/manifest.json`` lists every recording with its status.
Python 3 standard library only.
"""
import argparse
import base64
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
KEY_TEXT = re.compile(r"ydb_[A-Za-z0-9]+_[A-Za-z0-9_\-]+")
SECRET_FIELDS = {"secretHash", "password", "passwordHash", "secret"}
OWN_N = "MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name STARTS WITH 'N' RETURN *"
RANKED = "MATCH (p:Person)-[o:Own]->(d:Dragon)-[f:Fire]->(t:Dragon) WHERE p.name STARTS WITH 'N' RETURN *"
KNOW = "Match (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) WHERE p1.name STARTS WITH 'N' return *"
OWNERS_V1 = {"ont": "Dragons", "name": "owners", "elements": [
    {"eNum": 0, "type": "Start", "next": 1},
    {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
    {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
    {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}


def scrub(obj):
    """The body with keys, secrets and password hashes replaced."""
    if isinstance(obj, dict):
        out = {}
        for k, v in obj.items():
            if k in SECRET_FIELDS and isinstance(v, str):
                out[k] = "<redacted>"
            else:
                out[k] = scrub(v)
        return out
    if isinstance(obj, list):
        return [scrub(v) for v in obj]
    if isinstance(obj, str):
        text = KEY_TEXT.sub("ydb_<id>_<secret>", obj)
        return "<redacted>" if "pbkdf2" in text else text
    return obj


def split(method, data, params):
    """(JSON body, query parameters)"""
    if method in ("GET", "DELETE") and params is None:
        return None, data
    return data, params


class Recorder:
    def __init__(self, url, out, auth=None):
        self.fuse = url.rstrip("/") + "/fuse"
        self.out = out
        self.auth = auth  # (kind, header value) sent by default
        self.manifest = []
        os.makedirs(out, exist_ok=True)

    def call(self, method, path, data=None, params=None, auth="default"):
        """(status, decoded body), not written; never raises on an HTTP status. ``data`` is the JSON body of a POST,
        the query parameters of a GET or DELETE."""
        body, params = split(method, data, params)
        status, decoded, _ = self.send(method, path, params, body, auth)
        return status, decoded

    def send(self, method, path, params=None, body=None, auth="default", timeout=300, content_type=None):
        auth = self.auth if auth == "default" else auth
        url = self.fuse + path + ("?" + urllib.parse.urlencode(params) if params else "")
        headers = {"Accept": "application/json"}
        data = None
        if body is not None:
            # a str body is sent as it is, with ``content_type``: to record the answer to a wrong content type
            data = body.encode() if isinstance(body, str) else json.dumps(body).encode()
            headers["Content-Type"] = content_type or "application/json"
        if auth:
            headers["Authorization"] = auth[1]
        req = urllib.request.Request(url, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                status, raw, ctype = r.status, r.read(), r.headers.get("Content-Type", "")
        except urllib.error.HTTPError as e:
            status, raw, ctype = e.code, e.read(), e.headers.get("Content-Type", "")
        text = raw.decode("utf-8", "replace")
        try:
            decoded = json.loads(text) if text.strip() else None
        except ValueError:
            decoded = text
        return status, decoded, ctype

    def rec(self, name, method, path, data=None, params=None, auth="default", note="", content_type=None):
        """call and write data/<name>.json; returns (status, body); ``data`` as in call()"""
        body, params = split(method, data, params)
        sent = self.auth if auth == "default" else auth
        kind = sent[0] if sent else None
        try:
            status, decoded, ctype = self.send(method, path, params, body, auth, content_type=content_type)
        except Exception as e:  # noqa: BLE001 - a dropped connection is recorded, not fatal
            status, decoded, ctype = None, f"{type(e).__name__}: {e}", ""
        doc = {"name": name, "note": note,
               "request": {"method": method, "path": "/fuse" + path, "params": params or {}, "body": scrub(body),
                           "credentials": kind or "none"},
               "status": status, "content_type": ctype.split(";")[0].strip(), "body": scrub(decoded)}
        with open(os.path.join(self.out, name + ".json"), "w") as f:
            json.dump(doc, f, indent=1, sort_keys=False)
            f.write("\n")
        self.manifest.append({"name": name, "method": method, "path": "/fuse" + path, "status": status, "note": note})
        print(f"  {status!s:4} {name:36} {method} {path}")
        return status, decoded

    def write_manifest(self, phase):
        path = os.path.join(self.out, "manifest.json")
        old = []
        if os.path.exists(path):
            with open(path) as f:
                old = [m for m in json.load(f) if m.get("phase") != phase]
        rows = old + [dict(m, phase=phase) for m in self.manifest]
        with open(path, "w") as f:
            json.dump(rows, f, indent=1)
            f.write("\n")


def data(body):
    return body.get("data") if isinstance(body, dict) else None


def first_page(body):
    try:
        return data(body)["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"] or {}
    except (KeyError, IndexError, TypeError):
        return {}


def cursor_id(body):
    try:
        return str(data(body)["cursorResourceInfos"][0]["resourceId"])
    except (KeyError, IndexError, TypeError):
        d = data(body)
        return str(d.get("resourceId")) if isinstance(d, dict) and d.get("resourceId") is not None else "1"


def rows_of(page):
    page = page if isinstance(page, dict) else {}
    return (page.get("assignments") or []) + (page.get("nodes") or []) + (page.get("edges") or [])


def cypher_body(qid, query, cursor=None, page_size=None):
    """what YangDB.cypher() sends"""
    body = {"id": qid, "name": qid, "type": "cypher", "query": query, "ontology": "Dragons"}
    if cursor is not None:
        cursor = dict(cursor)
        if page_size is not None:
            cursor["createPageRequest"] = {"pageSize": page_size, "fetch": True}
        body["createCursorRequest"] = cursor
    return body


def v1_body(qid, cursor=None, page_size=None):
    """what YangDB.v1() sends"""
    body = {"id": qid, "name": "owners", "query": OWNERS_V1, "ontology": "Dragons"}
    if cursor is not None:
        cursor = dict(cursor)
        if page_size is not None:
            cursor["createPageRequest"] = {"pageSize": page_size, "fetch": True}
        body["createCursorRequest"] = cursor
    return body


def page_size_for(n):
    """a page size that makes 2 to 4 pages, the last one short, when n allows it"""
    for p in range(2, max(n, 2) + 1):
        if 2 <= n // p <= 4 and n % p:
            return p
    return 2


def walk_pages(r, prefix, qid, cid, page_size, cap=8, extra=None):
    """nextPageData until a page has no rows (cap pages), then one call more: names prefix_1..; returns pages read"""
    n = 0
    for n in range(1, cap + 1):
        params = {"pageSize": page_size, "deletePage": "true"}
        params.update(extra or {})
        status, body = r.rec(f"{prefix}_{n}", "GET", f"/query/{qid}/cursor/{cid}/nextPageData", params)
        if status != 200 or not rows_of(data(body)):
            break
    r.rec(f"{prefix}_after_end", "GET", f"/query/{qid}/cursor/{cid}/nextPageData",
          {"pageSize": page_size, "deletePage": "true"}, note="one call after the page without rows")
    return n


def refresh(opensearch, index):
    try:
        urllib.request.urlopen(urllib.request.Request(f"{opensearch}/{index}/_refresh", method="POST"), timeout=60)
    except Exception as e:  # noqa: BLE001
        print(f"  refresh {index}: {e}")


def main_phase(r, opensearch, state_path):
    for qid in ("rec-count", "rec-pages", "rec-cursor", "rec-v1", "rec-profile", "rec-profile-param", "rec-ranked",
                "rec-sub", "rec-hood", "rec-hood-big", "rec-hood-notag", "rec-budget-fail", "rec-budget-cut",
                "rec-budget-next", "rec-proj", "rec-decay", "rec-unknown-type", "rec-syntax", "rec-restore",
                "rec-exact", "rec-v1-cursorless", "rec-ctype"):
        r.call("DELETE", f"/query/{qid}")

    # engine and catalog
    r.rec("health", "GET", "/health")
    r.rec("version", "GET", "/version")
    r.rec("catalog_ontologies", "GET", "/catalog/ontology")
    r.rec("catalog_ontology", "GET", "/catalog/ontology/Dragons")
    r.rec("catalog_ontology_missing", "GET", "/catalog/ontology/NoSuchOntology")
    r.rec("catalog_schema", "GET", "/catalog/schema/Dragons")

    # paging: a run with its first page, then nextPageData to the end
    _, everything = r.call("POST", "/query/cypher", cypher_body("rec-count", OWN_N, {"cursorType": "paths"}, 100000))
    n = len(rows_of(first_page(everything)))
    p = page_size_for(n)
    print(f"  {n} rows in all, page size {p}")
    _, body = r.rec("cypher_run", "POST", "/query/cypher", cypher_body("rec-pages", OWN_N, {"cursorType": "paths"}, p),
                    note=f"{n} rows in all, pageSize {p}")
    walk_pages(r, "cypher_next_page", "rec-pages", cursor_id(body), p)
    r.rec("delete_query", "DELETE", "/query/rec-pages")

    # a query, then a cursor on it, then its pages: one page holding every row, then the end
    r.rec("query_create", "POST", "/query/cypher", cypher_body("rec-cursor", OWN_N))
    _, body = r.rec("cursor_create", "POST", "/query/rec-cursor/cursor", {"cursorType": "paths"})
    walk_pages(r, "cursor_page", "rec-cursor", cursor_id(body), 100000, cap=3)
    # the same with a page size that divides the rows exactly: the last full page, then the end
    r.call("POST", "/query/cypher", cypher_body("rec-exact", OWN_N))
    _, body = r.call("POST", "/query/rec-exact/cursor", {"cursorType": "paths"})
    cid = cursor_id(body)
    _, full = r.call("GET", f"/query/rec-exact/cursor/{cid}/nextPageData", {"pageSize": 100000, "deletePage": "false"})
    total = len(rows_of(data(full)))
    r.call("DELETE", "/query/rec-exact")
    r.call("POST", "/query/cypher", cypher_body("rec-exact", OWN_N))
    _, body = r.call("POST", "/query/rec-exact/cursor", {"cursorType": "paths"})
    exact = next((d for d in (5, 4, 3, 2) if total and total % d == 0), 1)
    walk_pages(r, "exact_page", "rec-exact", cursor_id(body), max(1, total // exact), cap=exact + 2)

    # V1 run
    r.rec("v1_run", "POST", "/query", v1_body("rec-v1", {"cursorType": "paths"}, 5))

    # profile: as the client asks (createCursorRequest.profile), as the GET routes ask (?profile=true), on a later page
    cur = {"cursorType": "paths", "profile": True}
    _, body = r.rec("cypher_run_profile", "POST", "/query/cypher", cypher_body("rec-profile", OWN_N, cur, 2),
                    note="createCursorRequest.profile=true, as YangDB.cypher(profile=True) sends")
    r.rec("next_page_profile", "GET", f"/query/rec-profile/cursor/{cursor_id(body)}/nextPageData",
          {"pageSize": 2, "deletePage": "true", "profile": "true"}, note="?profile=true on nextPageData")
    r.rec("cypher_run_profile_param", "POST", "/query/cypher",
          cypher_body("rec-profile-param", OWN_N, {"cursorType": "paths"}, 2), params={"profile": "true"},
          note="?profile=true on POST /query/cypher")

    # subgraph, ranked: the run, then nextPageData; a subgraph cursor created on a stored query
    rank = {"decay": 0.5, "weightProperty": "temperature", "topK": 5}
    _, body = r.rec("subgraph_ranked_run", "POST", "/query/cypher",
                    cypher_body("rec-ranked", RANKED, {"cursorType": "subgraph", "rank": rank}, 100))
    walk_pages(r, "subgraph_next_page", "rec-ranked", cursor_id(body), 100, cap=3)
    r.call("POST", "/query/cypher", cypher_body("rec-sub", RANKED))
    _, body = r.rec("cursor_create_subgraph", "POST", "/query/rec-sub/cursor",
                    {"cursorType": "subgraph", "rank": {"decay": 0.5, "weightProperty": "temperature"}})
    walk_pages(r, "subgraph_cursor_page", "rec-sub", cursor_id(body), 100, cap=3)

    # neighbourhood: the hits, too large (422), no tag (400)
    _, body = r.rec("neighbourhood_run", "POST", "/query/cypher",
                    cypher_body("rec-hood", OWN_N, {"cursorType": "neighbourhood", "tag": "d"}, 10))
    walk_pages(r, "neighbourhood_next_page", "rec-hood", cursor_id(body), 10, cap=2)
    r.rec("neighbourhood_too_large", "POST", "/query/cypher",
          cypher_body("rec-hood-big", "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *",
                      {"cursorType": "neighbourhood", "tag": "d", "maxIds": 1}, 10))
    r.rec("neighbourhood_no_tag", "POST", "/query/cypher",
          cypher_body("rec-hood-notag", OWN_N, {"cursorType": "neighbourhood"}, 10))

    # budgets: refused on the run (422), truncated, refused on nextPageData (422)
    r.rec("budget_refused_run", "POST", "/query",
          v1_body("rec-budget-fail", {"cursorType": "paths", "budget": {"maxNodes": 3, "onBreach": "fail"}}, 100000))
    _, body = r.rec("budget_truncated_run", "POST", "/query",
                    v1_body("rec-budget-cut", {"cursorType": "paths",
                                               "budget": {"maxNodes": 3, "onBreach": "truncate"}}, 100000))
    r.rec("budget_truncated_next_page", "GET", f"/query/rec-budget-cut/cursor/{cursor_id(body)}/nextPageData",
          {"pageSize": 100000, "deletePage": "true"}, note="after a truncated first page")
    r.call("POST", "/query", v1_body("rec-budget-next"))
    _, body = r.call("POST", "/query/rec-budget-next/cursor", {"cursorType": "paths", "budget": {"maxNodes": 3}})
    r.rec("budget_refused_next_page", "GET", f"/query/rec-budget-next/cursor/{cursor_id(body)}/nextPageData",
          {"pageSize": 100000, "deletePage": "true"})

    # projection: the run, the read-back page by page with `after`, the aggregates, an unknown tag (400), delete
    r.rec("projection_run", "POST", "/query/cypher",
          cypher_body("rec-proj", KNOW, {"cursorType": "projection"}, 1000))
    refresh(opensearch, "projection_dragons")
    _, everything = r.call("GET", "/query/rec-proj/projection", {"pageSize": 1})
    stored = (data(everything) or {}).get("total") or 0
    size = max(1, -(-stored // 3))
    after, n = None, 0
    while n < 8:
        n += 1
        params = {"pageSize": size}
        if after is not None:
            params["after"] = after
        status, body = r.rec(f"projection_read_{n}", "GET", "/query/rec-proj/projection", params,
                             note=f"{stored} rows stored, pageSize {size}")
        after = (data(body) or {}).get("next") if status == 200 else None
        if after is None:
            break
    r.rec("aggregate_all", "GET", "/query/rec-proj/projection/aggregate")
    r.rec("aggregate_field", "GET", "/query/rec-proj/projection/aggregate", {"tag": "p2", "field": "gender", "size": 5})
    r.rec("aggregate_bad_tag", "GET", "/query/rec-proj/projection/aggregate", {"tag": "nope"})
    r.rec("projection_delete", "DELETE", "/query/rec-proj/projection")

    # errors
    r.rec("rank_decay_refused", "POST", "/query/cypher",
          cypher_body("rec-decay", RANKED, {"cursorType": "subgraph", "rank": {"decay": 2}}, 10))
    r.rec("next_page_unknown_query", "GET", "/query/no-such-query/cursor/1/nextPageData", {"pageSize": 10})
    r.call("POST", "/query", v1_body("rec-v1-cursorless"))
    r.rec("next_page_unknown_cursor", "GET", "/query/rec-v1-cursorless/cursor/99/nextPageData", {"pageSize": 10})
    r.rec("cursor_create_unknown_query", "POST", "/query/no-such-query/cursor", {"cursorType": "paths"})
    # Q56: a new page of an unknown query or cursor is 404, as its nextPageData
    r.rec("page_create_unknown_cursor", "POST", "/query/rec-v1-cursorless/cursor/99/page", {"pageSize": 10})
    r.rec("page_create_unknown_query", "POST", "/query/no-such-query/cursor/1/page", {"pageSize": 10})
    r.rec("delete_query_unknown", "DELETE", "/query/no-such-query")
    r.rec("cypher_unknown_type", "POST", "/query/cypher",
          cypher_body("rec-unknown-type", "MATCH (x:Wyvern) RETURN x", {"cursorType": "paths"}, 10))
    r.rec("cypher_syntax_error", "POST", "/query/cypher",
          cypher_body("rec-syntax", "MATCH (p:Person RETURN p", {"cursorType": "paths"}, 10))
    r.rec("projection_read_unknown_query", "GET", "/query/no-such-query/projection", {"pageSize": 10})
    r.rec("aggregate_unknown_query", "GET", "/query/no-such-query/projection/aggregate")
    r.rec("cypher_wrong_content_type", "POST", "/query/cypher",
          json.dumps(cypher_body("rec-ctype", OWN_N, {"cursorType": "paths"}, 2)), content_type="text/plain",
          note="the JSON body sent as text/plain")

    # a cursor with pages left, read again after the restart in the auth phase
    _, body = r.call("POST", "/query/cypher", cypher_body("rec-restore", OWN_N, {"cursorType": "paths"}, 1))
    with open(state_path, "w") as f:
        json.dump({"restore": {"query": "rec-restore", "cursor": cursor_id(body)}}, f)


def auth_phase(r, user, password, state_path):
    admin = ("basic", "Basic " + base64.b64encode(f"{user}:{password}".encode()).decode())
    r.rec("unauthorized", "POST", "/query/cypher",
          cypher_body("rec-auth", OWN_N, {"cursorType": "paths"}, 2), auth=None, note="auth on, no credentials")
    r.rec("unauthorized_version", "GET", "/version", auth=None, note="auth on, no credentials")
    r.rec("unauthorized_wrong_key", "GET", "/catalog/ontology", auth=("apikey", "ApiKey ydb_0123456789abcdef_wrong"),
          note="auth on, a key the engine does not know")
    r.rec("health_auth_on", "GET", "/health", auth=None, note="auth on, no credentials: health stays open")
    status, body = r.call("POST", "/auth/keys", {"name": "recorder", "role": "read"}, auth=admin)
    key = body.get("key") if isinstance(body, dict) else None
    if not key:
        print(f"  no read key ({status}): 403 not recorded")
    else:
        reader = ("apikey", "ApiKey " + key)
        r.rec("forbidden", "GET", "/internal/config", auth=reader, note="auth on, a read key on an admin route")
        r.rec("forbidden_delete_query", "DELETE", "/query/no-such-query", auth=reader, note="auth on, a read key")
        r.rec("version_read_key", "GET", "/version", auth=reader, note="auth on, a read key")
        r.call("DELETE", f"/auth/keys/{key.split('_')[1]}", auth=admin)
    try:
        with open(state_path) as f:
            restore = json.load(f)["restore"]
        r.rec("next_page_restored_cursor", "GET",
              f"/query/{restore['query']}/cursor/{restore['cursor']}/nextPageData", {"pageSize": 1}, auth=admin,
              note="a cursor created before the engine restarted (its query is kept, the cursor is not)")
    except (OSError, ValueError, KeyError) as e:
        print(f"  no cursor from the main phase ({e}): 409 not recorded")
        return
    # Q46 and F35.3a: a cursor on a restored query, and a page of a restored cursor, are refused with 409
    r.rec("cursor_create_restored_query", "POST", f"/query/{restore['query']}/cursor", {"cursorType": "paths"},
          auth=admin, note="a query read back after the restart (its plan is not)")
    r.rec("page_create_restored_cursor", "POST", f"/query/{restore['query']}/cursor/{restore['cursor']}/page",
          {"pageSize": 1}, auth=admin, note="a cursor read back after the restart (its iterator is not)")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--url", default="http://localhost:8888", help="the engine root (the client's base_url)")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--phase", choices=["main", "auth"], default="main")
    p.add_argument("--user", default="admin")
    p.add_argument("--out", default=os.path.join(HERE, "data"))
    p.add_argument("--state", default=os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "yangdb-record-state.json"))
    a = p.parse_args(argv)
    r = Recorder(a.url, a.out)
    print(f"Recording the engine's answers ({a.phase}) into {a.out}")
    if a.phase == "main":
        main_phase(r, a.opensearch, a.state)
    else:
        password = os.environ.get("YANGDB_E2E_ADMIN_PASSWORD")
        if not password:
            sys.exit("set YANGDB_E2E_ADMIN_PASSWORD to the admin's password")
        auth_phase(r, a.user, password, a.state)
    r.write_manifest(a.phase)
    print(f"{len(r.manifest)} recordings")
    return 0


if __name__ == "__main__":
    sys.exit(main())
