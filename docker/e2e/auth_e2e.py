#!/usr/bin/env python3
"""End-to-end check of the engine's API authentication (ROADMAP F1a) against a running stack with auth on.

The CI Docker e2e job runs it after restarting the engine with docker/e2e/auth_on.conf appended to its config and the
admin's password hash in YANGDB_ADMIN_PASSWORD_HASH (the hash comes from the environment, as in production):

    export YANGDB_E2E_ADMIN_PASSWORD=...        # the password whose hash the engine has
    python3 docker/e2e/auth_e2e.py

Checks: health stays open; 401 without or with wrong credentials; 401 on /sys/* and /fuse/metrics without
credentials; an admin creates a read key; the key works (whoami, the Python client's health() and cypher(), documented
queries through YANGDB_AUTH); 403 for the read key on admin routes and on deletes; 409 for another caller's query id; /fuse/internal/config is redacted; a revoked key is refused. Exits non-zero on any failure.
Python 3 standard library only, but for the Python client check (clients/python installed, or httpx and attrs for its
source tree).
"""
import argparse, base64, json, os, sys, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
_plain = urllib.request.build_opener()  # never the YANGDB_AUTH opener: each call says its own credentials
failed = 0


def call(fuse, method, path, auth=None, body=None):
    """(status, parsed JSON or text, headers)"""
    headers = {"Accept": "application/json", "Content-Type": "application/json"}
    if auth:
        headers["Authorization"] = auth
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(fuse + path, data=data, method=method, headers=headers)
    try:
        with _plain.open(req, timeout=120) as r:
            status, raw, hdrs = r.status, r.read(), r.headers
    except urllib.error.HTTPError as e:
        status, raw, hdrs = e.code, e.read(), e.headers
    text = raw.decode("utf-8", "replace")
    try:
        return status, json.loads(text), hdrs
    except ValueError:
        return status, text, hdrs


def check(ok, what, detail=""):
    global failed
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':4} {what}" + (f"  ({detail})" if detail and not ok else ""))


def client_checks(root, key):
    """F12: the same key through the Python client (clients/python): health() and one cypher() with its first page.
    The CI step runs this file with the client installed; elsewhere the client's source tree is used if httpx is."""
    try:
        import yangdb
    except ImportError:
        sys.path.insert(0, os.path.join(HERE, "..", "..", "clients", "python", "src"))
        try:
            import yangdb
        except ImportError as e:
            check(False, "the Python client is importable", e)
            return
    try:
        with yangdb.YangDB(root, api_key=key, timeout=120) as db:
            check(db.health(), "the Python client with the key: health()")
            res = db.cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", ontology="Dragons", page_size=5)
            rows = res.first.rows if res.first else []
            check(len(rows) == 5 and bool(res.query_id), "the Python client with the key: cypher() answers a first page",
                  f"{len(rows)} rows, query {res.query_id!r}")
    except Exception as e:  # noqa: BLE001
        check(False, "the Python client with the key", f"{type(e).__name__}: {str(e)[:300]}")


def main(argv=None):
    p = argparse.ArgumentParser()
    p.add_argument("--fuse", default="http://localhost:8888")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--user", default="admin")
    p.add_argument("--queries", type=int, default=3, help="documented queries to run through a read key")
    a = p.parse_args(argv)
    password = os.environ.get("YANGDB_E2E_ADMIN_PASSWORD")
    if not password:
        sys.exit("set YANGDB_E2E_ADMIN_PASSWORD to the admin's password")
    admin = "Basic " + base64.b64encode(f"{a.user}:{password}".encode()).decode()
    wrong = "Basic " + base64.b64encode(f"{a.user}:not-{password}".encode()).decode()
    f = a.fuse

    print("API authentication (F1a), auth on")
    s, _, _ = call(f, "GET", "/fuse/health")
    check(s == 200, "GET /fuse/health is open", s)
    s, body, h = call(f, "GET", "/fuse/query")
    check(s == 401 and "realm" in (h.get("WWW-Authenticate") or ""), "no credentials: 401 with a Basic challenge", s)
    s, _, _ = call(f, "GET", "/fuse/query", wrong)
    check(s == 401, "a wrong password: 401", s)
    s, _, _ = call(f, "GET", "/fuse/query", "ApiKey ydb_0123456789abcdef_wrongsecret")
    check(s == 401, "a wrong key: 401", s)
    s, _, _ = call(f, "GET", "/sys/thread-dump")
    check(s == 401, "GET /sys/thread-dump without credentials: 401 (a module route)", s)
    s, _, _ = call(f, "GET", "/fuse/metrics")
    check(s == 401, "GET /fuse/metrics without credentials: 401 (protected by default)", s)
    s, _, _ = call(f, "GET", "/fuse/metrics", admin)
    check(s == 200, "GET /fuse/metrics as admin: 200", s)
    s, body, _ = call(f, "GET", "/fuse/auth/whoami", admin)
    check(s == 200 and isinstance(body, dict) and body.get("role") == "admin", "whoami (basic): admin", body)

    s, body, _ = call(f, "POST", "/fuse/auth/keys", admin, {"name": "e2e-reader", "role": "read"})
    key = body.get("key") if isinstance(body, dict) else None
    check(s == 201 and key and key.startswith("ydb_"), "an admin creates a read key", f"{s} {body}")
    if not key:
        print(f"\n{failed} check(s) not passing")
        return 1
    reader = "ApiKey " + key
    s, body, _ = call(f, "GET", "/fuse/auth/whoami", reader)
    check(s == 200 and body.get("name") == "e2e-reader" and body.get("role") == "read", "the key works: whoami", body)
    client_checks(f, key)
    s, _, _ = call(f, "GET", "/fuse/internal/config", reader)
    check(s == 403, "the read key on /fuse/internal/config: 403", s)
    s, _, _ = call(f, "GET", "/fuse/load/ontology/Dragons/indices", reader)
    check(s == 403, "the read key on /fuse/load/*: 403", s)
    s, _, _ = call(f, "POST", "/fuse/auth/keys", reader, {"name": "x", "role": "admin"})
    check(s == 403, "the read key can't make keys: 403", s)
    # F12 P4: deleting a query (cursor, page) needs the admin role; a read key got 202 before 0.18.0
    s, _, _ = call(f, "POST", "/fuse/query/cypher", reader, {"id": "e2e-auth-delete", "name": "e2e-auth-delete",
                                                             "ontology": "Dragons", "query": "MATCH (d:Dragon) RETURN d"})
    check(s == 201, "the read key creates a query", s)
    s, _, _ = call(f, "DELETE", "/fuse/query/e2e-auth-delete", reader)
    check(s == 403, "the read key can't delete a query: 403", s)
    s, _, _ = call(f, "DELETE", "/fuse/query/e2e-auth-delete/cursor/1", reader)
    check(s == 403, "the read key can't delete a cursor: 403", s)
    # Q120: a query id belongs to its creator (before, the new query replaced the other caller's)
    mine = {"id": "e2e-auth-owner", "name": "e2e-auth-owner", "ontology": "Dragons", "query": "MATCH (d:Dragon) RETURN d"}
    s, _, _ = call(f, "POST", "/fuse/query/cypher", admin, mine)
    check(s == 201, "the admin creates a query", s)
    s, body, _ = call(f, "POST", "/fuse/query/cypher", reader, dict(mine, query="MATCH (p:Person) RETURN p"))
    check(s == 409, "the read key can't take the admin's query id: 409", f"{s} {str(body)[:200]}")
    s, _, _ = call(f, "POST", "/fuse/query/cypher", admin, mine)
    check(s == 201, "the admin uses their own id again: 201", s)
    s, _, _ = call(f, "DELETE", "/fuse/query/e2e-auth-owner", admin)
    check(s == 202, "the admin deletes that query: 202", s)
    s, _, _ = call(f, "DELETE", "/fuse/query/e2e-auth-delete", admin)
    check(s == 202, "the admin deletes the query: 202", s)
    s, _, _ = call(f, "DELETE", "/fuse/query/e2e-auth-delete", admin)
    check(s == 404, "the admin deletes it again: 404", s)
    s, body, _ = call(f, "GET", "/fuse/internal/config", admin)
    text = json.dumps(body)
    check(s == 200 and "pbkdf2" not in text and "*****" in text, "/fuse/internal/config as admin: redacted", s)

    # documented queries through the key, with the shared e2e helpers (YANGDB_AUTH installs the header for them)
    os.environ["YANGDB_AUTH"] = reader
    sys.path.insert(0, HERE)
    import doc_queries
    exp = doc_queries.expectations(a.opensearch)
    picked = [q for q in doc_queries.QUERIES if not q[3]][:a.queries]
    for doc, qid, cypher, _ in picked:
        got = doc_queries.run(f + "/fuse", cypher)
        v = doc_queries.verdict(got, exp.get(qid, {}))
        check(v.startswith("PASS"), f"documented query {qid} through the read key: {cypher}", got.get("error") or v)

    s, body, _ = call(f, "GET", "/fuse/auth/keys", admin)
    check(s == 200 and isinstance(body, list) and any(k.get("name") == "e2e-reader" for k in body)
          and "secretHash" not in json.dumps(body), "the key listing shows the key, without hashes", s)
    key_id = key.split("_")[1]
    s, _, _ = call(f, "DELETE", f"/fuse/auth/keys/{key_id}", admin)
    check(s == 200, "the admin revokes the key", s)
    s, _, _ = call(f, "GET", "/fuse/auth/whoami", reader)
    check(s == 401, "a revoked key: 401", s)

    print(f"\n{'ALL PASS' if not failed else f'{failed} check(s) not passing'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
