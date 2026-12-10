#!/usr/bin/env python3
"""The engine calls of the AWS smoke test: against the running engine (sigv4 to the domain) and, as the engine role,
against the domain itself.

    python3 smoke_checks.py --endpoint <domain endpoint> --summary "$GITHUB_STEP_SUMMARY"

Environment: AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY / AWS_SESSION_TOKEN of the ENGINE role (used for the domain's
own `_count` calls; the engine container has its own copy) and AWS_REGION. Needs botocore (sigv4_call.py).

What it does: loads the Dragons tutorial data through the engine, then compares what the engine answers (a count per
type, one hop per relationship) with `_count` on the domain; creates a query, a cursor and a page (fuse_system),
fetches a cursor page, saves a projection and runs `DELETE /fuse/projection?olderThan=`. Every row of the result
table is a measured value; a 403 from the domain or from an engine call is listed with the call that caused it.
Exits 1 if any check fails.
"""
import argparse, csv, io, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.normpath(os.path.join(HERE, "..", "..", "..", "..", "docker", "e2e")))

import load_tutorial  # noqa: E402  (docker/e2e)

PATTERNS = ["dragon", "person", "horse", "kingdom", "guild", "idx_fire_*", "idx_freeze_*", "know", "memberof",
            "originatedin", "own", "registeredin", "subjectof"]
TYPES = ["Dragon", "Person", "Horse", "Kingdom", "Guild"]
# (label, cypher, relationship type, index holding the stored edges, entityB.type filter or None,
#  edge CSV, CSV of the A vertices, CSV of the B vertices)
HOPS = [("MemberOf, Person to Guild", "MATCH (a:Person)-[m:MemberOf]->(g:Guild) RETURN *", "MemberOf", "memberof", "Guild",
         "MembersOfGuilds.csv", "Person.csv", "Guilds.csv"),
        ("Own, Person to Dragon", "MATCH (a:Person)-[o:Own]->(d:Dragon) RETURN *", "Own", "own", "Dragon",
         "OwnsDragon.csv", "Person.csv", "Dragons.csv")]

rows = []        # (check, from the domain, from the engine, verdict)
forbidden = []   # (call, detail): every 403 seen
engine_http = load_tutorial.http


class Domain:
    """Signed calls to the domain as the engine role; every 403 is recorded with the call that caused it."""
    def __init__(self, endpoint, region, local_url=None):
        # local_url: a plain OpenSearch (the CI Docker one) for the rehearsal: no signing, no role, no botocore
        self.local = bool(local_url)
        self.base, self.region = (local_url.rstrip("/") if local_url else f"https://{endpoint}"), region

    def call(self, method, path, body=None):
        if self.local:
            return self._plain(method, path, body)
        import sigv4_call  # needs botocore, which the rehearsal does not
        status, text = sigv4_call.call(method, self.base + path, body, self.region)
        if status == 403:
            forbidden.append((f"{method} {path}", text[:300]))
        return status, text

    def _plain(self, method, path, body):
        data = None if body is None else (body if isinstance(body, (bytes, str)) else json.dumps(body))
        req = urllib.request.Request(self.base + path, method=method, headers={"Content-Type": "application/json"},
                                     data=data.encode() if isinstance(data, str) else data)
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return r.status, r.read().decode()
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode()

    def count(self, index, query=None):
        status, text = self.call("POST", f"/{index}/_count", query or {"query": {"match_all": {}}})
        return json.loads(text)["count"] if status == 200 else f"HTTP {status}"


def add(check, domain, engine, ok):
    verdict = "info" if ok is None else "pass" if ok else "FAIL"
    rows.append((check, domain, engine, verdict))
    print(f"  {verdict.upper():4} {check}: domain={domain} engine={engine}")


def engine_run(fuse, cypher, cursor=None, page_size=100000):
    """Distinct entity ids per type and distinct relationship ids of one run, like docker/e2e/doc_queries.run."""
    params = {"cypher": cypher, "ontology": "Dragons", "pageSize": str(page_size)}
    if cursor:
        params["cursorType"] = cursor
    d = engine_http("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(params))
    ents, rels = {}, set()

    def walk(o):
        if isinstance(o, dict):
            if "eType" in o:
                ents.setdefault(o["eType"], set()).add(o.get("id") or o.get("eID"))
            if "rType" in o:
                rels.add(o.get("rID") or o.get("id"))
            for v in o.values():
                walk(v)
        elif isinstance(o, list):
            for x in o:
                walk(x)
    walk(d)
    return {k: len(v) for k, v in ents.items()}, len(rels), d


def protect(domain_http):
    """load_tutorial calls the domain through its http(); route those calls through the signing client."""
    def http(method, url, body=None, timeout=600):
        if not url.startswith(domain_http.base):
            return engine_http(method, url, body, timeout)
        path = url[len(domain_http.base):]
        if path == "/_refresh":   # refresh only the tutorial's indices, the engine role has no rights on the others
            path = "/" + ",".join(PATTERNS) + "/_refresh"
        status, text = domain_http.call(method, path, body)
        if status >= 400:
            raise urllib.error.HTTPError(url, status, text[:300], {}, io.BytesIO(text.encode()))
        return json.loads(text) if text else None
    return http


def check_load(fuse, domain):
    t = time.time()
    problems = load_tutorial.load(fuse, domain.base, reset=getattr(check_load, "reset", False))
    add(f"load the tutorial data through the engine ({round(time.time() - t)} s)", "-", f"{problems} problem(s)", problems == 0)


def check_counts(fuse, domain):
    for t in TYPES:
        ents, _, _ = engine_run(fuse, f"MATCH (a:{t}) RETURN *")
        want = domain.count(t.lower())
        add(f"count of {t}", want, ents.get(t), want == ents.get(t))


def csv_ids(name):
    with open(os.path.join(load_tutorial.CSV_DIR, name), newline="") as f:
        return {r["id"] for r in csv.DictReader(f)}


def edges_with_both_ends(edge_csv, a_csv, b_csv):
    """The edges of a CSV whose two vertices exist. The tutorial data holds edges to vertices that are not in it (most of
    the Own rows name a Person that does not exist, for instance), the engine answers only complete relationships, and
    the stored-document count of the domain includes the dangling ones (found by the 2026-12-10 run)."""
    a, b = csv_ids(a_csv), csv_ids(b_csv)
    with open(os.path.join(load_tutorial.CSV_DIR, edge_csv), newline="") as f:
        return sum(1 for r in csv.DictReader(f) if r["entityA.id"] in a and r["entityB.id"] in b)


def check_hops(fuse, domain):
    for label, cypher, rel, index, b_type, edge_csv, a_csv, b_csv in HOPS:
        _, rels, _ = engine_run(fuse, cypher)
        q = {"query": {"bool": {"filter": [{"match": {"direction": "out"}}, {"match": {"entityB.type": b_type}}]}}}
        stored = domain.count(index, q)
        add(f"stored {rel} edges in the domain (some point at a vertex that is not in the data)", stored, "-", None)
        want = edges_with_both_ends(edge_csv, a_csv, b_csv)
        add(f"one hop {label} (the CSV edges whose two vertices exist)", f"CSV {want}", rels, want == rels)


def check_fuse_system(fuse, domain):
    body = {"id": "smoke-persons", "name": "smoke persons", "ontology": "Dragons",
            "query": {"ont": "Dragons", "name": "all persons", "elements": [
                {"type": "Start", "eNum": 0, "next": 1},
                {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Person"}]},
            "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}}
    created = engine_http("POST", f"{fuse}/query", body)
    data = created.get("data") or {}
    qid = data.get("resourceId") or "smoke-persons"
    cursors = data.get("cursorResourceInfos") or []
    cid = cursors[0].get("resourceId") if cursors else None
    add("create a query, a cursor and a page (fuse_system)", "-", f"query {qid}, cursor {cid}", bool(cid))
    if cid:
        page = engine_http("GET", f"{fuse}/query/{qid}/cursor/{cid}/nextPageData?pageSize=5")
        add("fetch the next page of the cursor", "-", "answered" if page and not page.get("error") else page, bool(page) and not page.get("error"))
    domain.call("POST", "/fuse_system/_refresh")
    for kind in ["query", "cursor", "page"]:
        n = domain.count("fuse_system", {"query": {"match": {"kind": kind}}})
        add(f"fuse_system documents of kind {kind}", n, "-", isinstance(n, int) and n > 0)


def check_projection_and_delete(fuse, domain, wait_seconds):
    _, _, run = engine_run(fuse, "MATCH (a:Person) RETURN *", cursor="projection", page_size=100)
    domain.call("POST", "/projection_dragons/_refresh")
    n = domain.count("projection_dragons")
    add("save a projection (projection_dragons)", n, "-", isinstance(n, int) and n > 0)
    time.sleep(wait_seconds)   # the clean-up deletes what is older than olderThan
    try:
        res = engine_http("DELETE", f"{fuse}/projection?olderThan=1m")
        deleted = (res.get("data") or {}).get("deleted") if isinstance(res, dict) else res
        add("DELETE /fuse/projection?olderThan=1m", "-", f"deleted {deleted}", not (isinstance(res, dict) and res.get("error")))
    except urllib.error.HTTPError as e:
        add("DELETE /fuse/projection?olderThan=1m", "-", f"HTTP {e.code}", False)
    domain.call("POST", "/projection_dragons/_refresh")
    add("saved rows left after the delete", domain.count("projection_dragons"), "-", None)


def write_summary(path, version, endpoint_note, title="AWS smoke test"):
    lines = [f"### {title}, OpenSearch {version}", "", endpoint_note, "",
             "| Check | From the domain (`_count`) | From the engine | Result |", "|---|---|---|---|"]
    lines += [f"| {c} | {d} | {e} | {v} |" for c, d, e, v in rows]
    lines += ["", f"403 responses seen by this script: {len(forbidden)}"]
    for call, detail in forbidden:
        lines.append(f"- `{call}`: {detail}")
    text = "\n".join(lines) + "\n"
    print("\n" + text)
    if path:
        with open(path, "a") as f:
            f.write(text)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--endpoint", help="the domain's endpoint host name (not with --local-opensearch)")
    p.add_argument("--local-opensearch", metavar="URL",
                   help="rehearsal: run the same checks against a plain OpenSearch, e.g. http://localhost:9200 (no signing)")
    p.add_argument("--reset", action="store_true", help="drop the Dragons indices before the load (a rehearsal on loaded data)")
    p.add_argument("--region", default=os.environ.get("AWS_REGION"))
    p.add_argument("--version", default=os.environ.get("OPENSEARCH_VERSION", "2.19"))
    p.add_argument("--summary", help="file to append the result table to ($GITHUB_STEP_SUMMARY)")
    p.add_argument("--delete-wait", type=int, default=70, help="seconds to wait before the olderThan=1m delete")
    a = p.parse_args(argv)
    if bool(a.endpoint) == bool(a.local_opensearch):
        p.error("give exactly one of --endpoint and --local-opensearch")
    if not a.local_opensearch and not a.region:
        p.error("--region or AWS_REGION is needed with --endpoint")
    domain = Domain(a.endpoint, a.region, a.local_opensearch)
    check_load.reset = a.reset
    load_tutorial.http = protect(domain)
    for step in (check_load, check_counts, check_hops, check_fuse_system):
        try:
            step(a.fuse, domain)
        except Exception as e:  # noqa: BLE001 - record and go on, one failed check must not hide the others
            add(step.__name__, "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    try:
        check_projection_and_delete(a.fuse, domain, a.delete_wait)
    except Exception as e:  # noqa: BLE001
        add("check_projection_and_delete", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    if a.local_opensearch:
        write_summary(a.summary, a.version, "Rehearsal against the CI Docker OpenSearch: no signing, no role, no AWS. It checks the checks "
                      "(counts, hops, fuse_system, projection delete), not SigV4 or the role. Every value was measured in this run.",
                      title="Smoke checks, rehearsal")
    else:
        write_summary(a.summary, a.version, f"Engine role, `opensearch.auth.type = sigv4`, region {a.region}. Every value was measured in this run.")
    failed = [r for r in rows if r[3] == "FAIL"]
    print("SMOKE PASS" if not failed and not forbidden else f"SMOKE FAIL: {len(failed)} check(s), {len(forbidden)} 403(s)")
    return 1 if failed or forbidden else 0


if __name__ == "__main__":
    sys.exit(main())
