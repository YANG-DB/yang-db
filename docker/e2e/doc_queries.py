#!/usr/bin/env python3
"""End-to-end check of every example query in the Dragons docs against a running quickstart stack.

Expected results are computed from the documents actually stored in OpenSearch (not from the CSVs), then compared
with what the engine returns: entity ids per type and distinct relationship ids. Each query lists the open issues
(docs/revival/KNOWN_ISSUES.md) it currently depends on, so a failure prints e.g. `FAIL (known: Q1)`.

    python3 docker/e2e/doc_queries.py                  # data already loaded
    python3 docker/e2e/doc_queries.py --load --reset   # (re)load the tutorial data first, then run

Exits non-zero if any query or cursor check does not pass (known or not); the text-filter cases marked with an
open issue are the exception (XFAIL), see text_filter_check. Python 3 standard library only.
"""
import argparse, json, os, re, sys, time, urllib.error, urllib.parse, urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta

import load_tutorial
from load_tutorial import http
from os_scroll import scroll_hits
from ldbc_check import ldbc_check

# The queries come from the Dragons playground spec (served at /dragons/swagger), so every example offered there is
# verified here. Each example carries its doc page (x-doc) and the issues it once depended on (x-known).
SPEC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "dragons", "ext", "src", "main",
                    "resources", "dragons", "playground", "openapi.json")


def spec_queries(spec_path=SPEC, path="/query/cypher/run", param="cypher"):
    """[(doc, id, query, known issues)] from a run operation's query parameter examples, in spec order."""
    spec = json.load(open(spec_path))
    params = spec["paths"][path]["get"]["parameters"]
    examples = next(p for p in params if p["name"] == param)["examples"]
    return [(e["x-doc"], qid, e["value"], e.get("x-known", [])) for qid, e in examples.items()]


QUERIES = spec_queries()
# GraphQL (the GraphQL extension): GET /query/graphQL/run?graphQL=...
GRAPHQL_QUERIES = spec_queries(path="/query/graphQL/run", param="graphQL")


def scan(os_url, index):
    """All _source docs of an index (pattern) via scroll; the scroll is cleared (Q54)."""
    return [h["_source"] for h in scroll_hits(http, os_url, index)]


def expectations(os_url):
    """Expected result per query id, from stored data: {"ents": {type: count}, "rels": count}."""
    ent = {t: {d["id"]: d for d in scan(os_url, t.lower())} for t in ["Dragon", "Person", "Horse", "Kingdom", "Guild"]}

    def edges(index):  # one tuple per logical edge (its "out" document): (typeA, idA, typeB, idB, temperature)
        return [(d["entityA"]["type"], d["entityA"]["id"], d["entityB"]["type"], d["entityB"]["id"], d.get("temperature"))
                for d in scan(os_url, index) if d.get("direction") == "out"]

    def exists(t, i): return i in ent[t]
    def prop(t, i, p): return ent[t].get(i, {}).get(p)
    def funds(k):
        try: return float(prop("Kingdom", k, "funds") or 0)
        except ValueError: return 0

    E = {"Own": edges("own"), "Know": edges("know"), "MemberOf": edges("memberof"), "Fire": edges("idx_fire_*"),
         "RegisteredIn": edges("registeredin"), "OriginatedIn": edges("originatedin")}
    know = [e for e in E["Know"] if exists("Person", e[1]) and exists("Person", e[3])]
    fire = [e for e in E["Fire"] if exists("Dragon", e[1]) and exists("Dragon", e[3])]
    own_pd, own_ph = defaultdict(set), defaultdict(set)
    for a_t, a, b_t, b, _ in E["Own"]:
        if a_t == "Person" and exists("Person", a):
            if b_t == "Dragon" and exists("Dragon", b): own_pd[a].add(b)
            if b_t == "Horse" and exists("Horse", b): own_ph[a].add(b)
    fire_nb = defaultdict(set)
    for _, a, _, b, _ in fire: fire_nb[a].add(b); fire_nb[b].add(a)
    know_nb = defaultdict(set)
    for _, a, _, b, _ in know: know_nb[a].add(b); know_nb[b].add(a)

    exp = {"Q1": {"ents": {"Dragon": len(ent["Dragon"])}, "rels": 0},
           "Q2a": {"rels": len(know)},
           "Q2": {"rels": sum(1 for e in know if "FEMALE" in (prop("Person", e[1], "gender"), prop("Person", e[3], "gender")))}}
    exp["Q3"] = {"rels": sum(1 for e in E["RegisteredIn"] if e[0] == "Guild" and exists("Guild", e[1])
                             and e[2] == "Kingdom" and funds(e[3]) > 0)}
    exp["Q4"] = exp["Q3"]  # RegisteredIn is stored Guild -> Kingdom, so the directed form returns the same relationships
    exp["Q5"] = {"rels": sum(1 for e in fire if "BLACK" in (prop("Dragon", e[1], "color"), prop("Dragon", e[3], "color")))}
    # Q6: female p -Own- black dragon d that fired on/was fired by a male dragon; p -Own- horse from a kingdom with funds > 0
    orig_ok = {e[1] for e in E["OriginatedIn"] if e[0] == "Horse" and e[2] == "Kingdom" and funds(e[3]) > 0}
    q6 = {p for p in own_pd if prop("Person", p, "gender") == "FEMALE"
          and any(prop("Dragon", d, "color") == "BLACK" and any(prop("Dragon", o, "gender") == "MALE" for o in fire_nb[d])
                  for d in own_pd[p])
          and any(h in orig_ok for h in own_ph[p])}
    exp["Q6"] = {"ents": {"Person": len(q6)}}
    # count(k) > n keeps the p1 persons with more than n (filtered) outgoing Know edges; return * also yields their p2s
    def count_filter(n, p2_ok):
        out = defaultdict(set)
        for _, a, _, b, _ in know:
            if p2_ok(b): out[a].add(b)
        p1 = {a for a, bs in out.items() if len(bs) > n}
        return {"ents": {"Person": len(p1 | set().union(*[out[a] for a in p1]))},
                "note": f"({len(p1)} matching p1 persons)"}
    exp["Q7"] = count_filter(15, lambda b: True)
    # regressions: count-filter operators (C1), more than 10 matching groups (C2), relationship property map (Q10)
    def count_cmp(ok):
        p1 = {a for a, bs in know_out_all.items() if ok(len(bs))}
        return {"ents": {"Person": len(p1 | set().union(*[know_out_all[a] for a in p1]))}, "note": f"({len(p1)} matching p1 persons)"}
    know_out_all = defaultdict(set)
    for _, a, _, b, _ in know: know_out_all[a].add(b)
    exp["R1"] = count_cmp(lambda n: n == 16)
    exp["R2"] = count_cmp(lambda n: n >= 15)
    exp["R3"] = count_cmp(lambda n: n > 3)
    exp["R4"] = {"rels": sum(1 for e in fire if e[4] is not None and float(e[4]) == 373)}
    exp["R5"] = exp["R4"]
    exp["R6"] = {"rels": 0}
    braden = {i for i, d in ent["Person"].items() if d.get("name") == "Braden Heaney"}
    exp["R7"] = {"ents": {"Person": sum(1 for i in braden if ent["Person"][i].get("gender") == "FEMALE")}}
    exp["R8"] = {"rels": sum(1 for _, a, _, b, _ in know if a in braden)}  # no fire has date == 1 ms; before the fix the second property was ignored (32)
    exp["R9"] = count_cmp(lambda n: 15 < n < 17)  # before the C3 fix only the second condition applied (99 persons)
    exp["R10"] = count_cmp(lambda n: n < 5 or n > 20)
    # Q23: id filters on both ends. Planned from the far end, the first node's filter used to land on the entity the hop
    # came from (R11: 0 rows, R12: 0 rows)
    mids = {b for b in know_out_all.get("0", set()) if "9" in know_out_all.get(b, set()) and b not in ("0", "9")}
    exp["R11"] = {"ents": {"Person": len(mids | {"0", "9"}) if mids else 0}, "rels": 2 * len(mids)}
    owns = "1" in own_pd.get("69", set())
    exp["R12"] = {"ents": {"Person": int(owns), "Dragon": int(owns)}, "rels": int(owns)}
    # the count is taken over all Know edges (they don't store p2's gender); the row filter then restricts the p2s
    know_out = defaultdict(set)
    for _, a, _, b, _ in know: know_out[a].add(b)
    q8_p1 = {a for a, bs in know_out.items() if len(bs) > 10}
    q8_p2 = {b for a in q8_p1 for b in know_out[a] if prop("Person", b, "gender") == "FEMALE"}
    q8_p1 = {a for a in q8_p1 if any(prop("Person", b, "gender") == "FEMALE" for b in know_out[a])}
    exp["Q8"] = {"ents": {"Person": len(q8_p1 | q8_p2)}, "note": f"({len(q8_p1)} matching p1 persons)"}
    exp["Q9"] = {"rels": len({(e[1], e[3]) for e in fire})}
    exp["QA"] = {"ents": {t: len(v) for t, v in ent.items()}}
    exp["QB"] = {"ents": {"Person": len(ent["Person"]), "Dragon": len(ent["Dragon"])}}
    exp["QC"] = {"ents": {"Person": len(ent["Person"])}}
    exp["QD"] = {"ents": {"Person": sum(1 for p in ent["Person"].values() if p.get("name") == "Braden Heaney")}}
    exp["QE"] = {"rels": sum(len(ds) for ds in own_pd.values())}
    bolling = {g for g, d in ent["Guild"].items() if d.get("name") == "Bolling"}
    members = {e[1] for e in E["MemberOf"] if e[3] in bolling and exists("Person", e[1])}
    qf = {p for p in members if own_pd[p]}
    exp["QF"] = {"ents": {"Person": len(qf), "Guild": len(bolling) if qf else 0,
                          "Dragon": len(set().union(*[own_pd[p] for p in qf]))}}
    hot_nb = defaultdict(set)
    for _, a, _, b, t in fire:
        if t is not None and float(t) > 600: hot_nb[a].add(b); hot_nb[b].add(a)
    owner_of = defaultdict(set)
    for p, ds in own_pd.items():
        for d in ds: owner_of[d].add(p)
    qg_p, qg_d = set(), set()
    for p1, ds in own_pd.items():
        for d1 in ds:
            for d2 in hot_nb[d1]:
                for p2 in owner_of[d2]:
                    qg_p |= {p1, p2}; qg_d |= {d1, d2}
    # rows (Q37): one per hot Fire relationship, each way round (d1, d2), times an owner of each end
    qg_rows = sum(len(owner_of[x]) * len(owner_of[y]) for _, a, _, b, t in fire
                  if t is not None and float(t) > 600 for x, y in ((a, b), (b, a)))
    exp["QG"] = {"ents": {"Person": len(qg_p), "Dragon": len(qg_d)}, "rows": qg_rows}
    # full-text search and NOT in Cypher (F34.2, Q31, Q33): the expected ids come from OpenSearch's own queries
    def os_ids(index, query):
        r = http("POST", f"{os_url}/{index}/_search?size=10000&_source=false", {"query": query})
        return {h["_id"] for h in r["hits"]["hits"]}
    tenetur = os_ids("guild", {"match": {"description": "tenetur"}})
    t_members = {e[1] for e in E["MemberOf"] if e[3] in tenetur and exists("Person", e[1])}
    t_owners = {p for p in t_members if own_pd[p]}
    exp["T1"] = {"ents": {"Guild": len(tenetur)}}
    exp["T2"] = {"ents": {"Guild": len({e[3] for e in E["MemberOf"] if e[3] in tenetur and e[1] in t_owners}),
                          "Person": len(t_owners), "Dragon": len(set().union(*[own_pd[p] for p in t_owners]))}}
    fuzzy = {p for p in os_ids("person", {"fuzzy": {"name": "showalter"}}) if own_pd[p]}
    exp["T3"] = {"ents": {"Person": len(fuzzy), "Dragon": len(set().union(*[own_pd[p] for p in fuzzy]))}}
    exp["T4"] = {"ents": {"Dragon": len(os_ids("dragon", {"bool": {"must_not": {"wildcard": {"name.keyword": {"value": "*rax*"}}}}}))}}
    # GraphQL examples
    exp["GQ1"] = {"ents": {"Dragon": len(ent["Dragon"])}, "rels": 0}
    exp["GQ2"] = {"ents": {"Dragon": sum(1 for d in ent["Dragon"].values() if d.get("color") == "BLACK")}, "rels": 0}
    owners = {p for p, ds in own_pd.items() if ds}
    exp["GQ3"] = {"ents": {"Person": len(owners), "Dragon": len(set().union(*own_pd.values()))},
                  "rels": sum(len(ds) for ds in own_pd.values())}
    # Own leads to dragons and horses: without a fragment, both
    owners_any = owners | {p for p, hs in own_ph.items() if hs}
    exp["GQ4"] = {"ents": {"Person": len(owners_any), "Dragon": len(set().union(*own_pd.values())),
                           "Horse": len(set().union(*own_ph.values()))},
                  "rels": sum(len(ds) for ds in own_pd.values()) + sum(len(hs) for hs in own_ph.values())}
    return exp


def projection_check(fuse, os_url):
    """The projection cursor (projection-and-count.md) writes one document per result row into the ontology's
    saved-results index (`projection_dragons`, F22.3), tagged with the query id, with the row's entities nested by type and each relationship nested under its
    source entity. Checks the count and the shape against the same query run normally. Returns 0 or 1."""
    q = "Match (p1:Person)-[k:Know]->(p2:Person {gender: 'FEMALE'}) return *"
    rows = run(fuse, q)
    proj = run(fuse, q, "projection")
    if rows.get("error") or proj.get("error"):
        print(f"  FAIL  projection    {rows.get('error') or proj.get('error')}")
        return 1
    qid = (proj["raw"].get("data") or {}).get("resourceId")
    term = {"query": {"term": {"queryId": qid}}}
    http("POST", f"{os_url}/projection_dragons/_refresh")
    stored = http("POST", f"{os_url}/projection_dragons/_count", term)["count"]
    hit = http("POST", f"{os_url}/projection_dragons/_search?size=1", term)["hits"]["hits"]
    doc = hit[0]["_source"] if hit else {}
    tags = sorted(p.get("tag") for p in doc.get("Person", []))
    knows = [k for p in doc.get("Person", []) for k in p.get("Know", [])]
    shape = tags == ["p1", "p2"] and len(knows) == 1 and knows[0].get("entityB.type") == "Person"
    ok = stored == rows["rels"] and shape
    print(f"  {'PASS' if ok else 'FAIL':5} projection    {q}\n        stored={stored} rows={rows['rels']} "
          f"shape={'ok' if shape else json.dumps(doc)[:300]}")
    return ((0 if ok else 1) + projection_read_check(fuse, qid, stored) + projection_aggregate_check(fuse, qid, stored, rows["raw"])
            + projection_progress_check(fuse, qid, stored) + projection_async_check(fuse, os_url)
            + projection_async_budget_check(fuse) + projection_unknown_query_check(fuse))


def projection_unknown_query_check(fuse, qid="e2e-no-such-query"):
    """The projection read and aggregate of a query id the engine doesn't know answer 404 with the error (they
    answered 200 with nothing, found by the Python client's recordings). Returns 0 or 1."""
    got = {}
    for route in ("projection?pageSize=10", "projection/aggregate"):
        try:
            http("GET", f"{fuse}/query/{qid}/{route}")
            got[route] = "200"
        except urllib.error.HTTPError as e:
            body = json.loads(e.read() or b"{}")
            text = ((body.get("error") or {}).get("error") or {}).get("errorDescription") or ""
            got[route] = f"{e.code} {text[:60]}" if e.code != 404 or not text.startswith(f"query {qid} not found") else "404"
    ok = all(v == "404" for v in got.values())
    print(f"  {'PASS' if ok else 'FAIL':5} projection of an unknown query: 404  {got}")
    return 0 if ok else 1


def projection_progress_check(fuse, qid, stored):
    """F22.3: GET /query/{id}/projection/progress says `done` after a blocking projection, with the rows saved equal to
    what is stored; an unknown query is a 404. Returns 0 or 1."""
    try:
        p = http("GET", f"{fuse}/query/{qid}/projection/progress")["data"]
        ok = p.get("state") == "done" and p.get("rows") == stored and p.get("errors") == 0 \
            and p.get("pages", 0) >= 1 and isinstance(p.get("finishedAt"), int) \
            and all(p.get(k, 0) > 0 for k in ("readNanos", "engineNanos", "writeNanos"))
        try:
            http("GET", f"{fuse}/query/no-such-query/projection/progress")
            missing = False
        except urllib.error.HTTPError as e:
            missing = e.code == 404
        print(f"  {'PASS' if ok and missing else 'FAIL':5} projection progress  {p} (unknown query 404: {missing})")
        return 0 if ok and missing else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  projection progress  {type(e).__name__}: {str(e)[:300]}")
        return 1


def projection_async_budget_check(fuse, timeout=120):
    """Q72: a background projection follows its cursor's budget. `maxNodes` counts over a query with a relationship, so with
    onBreach truncate it ends `done`, flagged, and with fail it ends `failed` naming the budget. Returns 0 or 1."""
    try:
        got = {}
        for on_breach in ("truncate", "fail"):
            qid = f"async-projection-{on_breach}"
            http("POST", f"{fuse}/query", {"id": qid, "name": qid, "ontology": "Dragons",
                 "query": {"ont": "Dragons", "name": qid, "elements": [
                     {"type": "Start", "eNum": 0, "next": 1},
                     {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Person", "next": 2},
                     {"type": "Rel", "eNum": 2, "rType": "Own", "dir": "R", "next": 3},
                     {"type": "ETyped", "eNum": 3, "eTag": "B", "eType": "Dragon"}]},
                 "createCursorRequest": {"cursorType": "projection", "async": True,
                                         "budget": {"maxNodes": 3, "onBreach": on_breach},
                                         "createPageRequest": {"pageSize": 10}}})
            deadline = time.time() + timeout
            while time.time() < deadline:
                got[on_breach] = http("GET", f"{fuse}/query/{qid}/projection/progress")["data"]
                if got[on_breach].get("state") != "running":
                    break
                time.sleep(0.5)
        cut, failed = got["truncate"], got["fail"]
        ok = cut.get("state") == "done" and (cut.get("truncated") or {}).get("budget") == "maxNodes" \
            and failed.get("state") == "failed" and "maxNodes=3 at hop" in failed.get("error", "") and "truncated" not in failed
        print(f"  {'PASS' if ok else 'FAIL':5} projection async budget  truncate={cut} fail={failed}")
        return 0 if ok else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  projection async budget  {type(e).__name__}: {str(e)[:300]}")
        return 1


def projection_async_check(fuse, os_url, timeout=120):
    """F22.3: a projection cursor created with async=true answers at once; its progress is polled until `done`, and the
    rows saved equal the Person count of the same query run normally. Pages of 10 rows, so several bulk writes are in
    flight at once: every row must be stored, once, whatever order they finish in. Returns 0 or 1."""
    try:
        expected = run(fuse, "Match (p:Person) return p")["ents"]["Person"]
        body = {"id": "async-projection-check", "name": "async projection", "ontology": "Dragons",
                "query": {"ont": "Dragons", "name": "all persons", "elements": [
                    {"type": "Start", "eNum": 0, "next": 1},
                    {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Person"}]},
                "createCursorRequest": {"cursorType": "projection", "async": True, "createPageRequest": {"pageSize": 10}}}
        qid = (http("POST", f"{fuse}/query", body)["data"] or {}).get("resourceId") or "async-projection-check"
        deadline = time.time() + timeout
        p = {}
        while time.time() < deadline:
            p = http("GET", f"{fuse}/query/{qid}/projection/progress")["data"]
            if p.get("state") != "running":
                break
            time.sleep(0.5)
        http("POST", f"{os_url}/projection_dragons/_refresh")
        saved = http("POST", f"{os_url}/projection_dragons/_search", {"size": 0, "query": {"term": {"queryId": qid}},
                     "track_total_hits": True, "aggs": {"rowIds": {"cardinality": {"field": "rowId"}}}})
        stored, row_ids = saved["hits"]["total"]["value"], saved["aggregations"]["rowIds"]["value"]
        ok = p.get("state") == "done" and p.get("rows") == expected == stored == row_ids and p.get("errors") == 0 \
            and p.get("pages", 0) >= expected / 10 and "error" not in p
        print(f"  {'PASS' if ok else 'FAIL':5} projection async  expected={expected} stored={stored} rowIds={row_ids} progress={p}")
        return 0 if ok else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  projection async  {type(e).__name__}: {str(e)[:300]}")
        return 1


def subgraph_check(fuse):
    """F27 (subgraph-cursor.md): the subgraph cursor returns the distinct nodes and edges the paths cursor's rows hold,
    each edge with typed ends and a hop (Person 0, Own and Dragon 1). Returns the number of failing checks."""
    q = "Match (p:Person)-[o:Own]->(d:Dragon) return *"
    try:
        rows = run(fuse, q, "forwardPaths")
        sub = run(fuse, q, "subgraph")
        if rows.get("error") or sub.get("error"):
            print(f"  FAIL  subgraph  {rows.get('error') or sub.get('error')}")
            return 1
        page = sub["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
        nodes, edges = page.get("nodes") or [], page.get("edges") or []
        types = Counter(n["type"] for n in nodes)
        checks = [
            ("resultType subgraph, rows read", page.get("resultType") == "subgraph" and page.get("rows", 0) > 0,
             f"{page.get('resultType')} rows={page.get('rows')}"),
            ("distinct nodes = the rows' distinct entities", types.get("Person") == rows["ents"].get("Person")
             and types.get("Dragon") == rows["ents"].get("Dragon"), f"{dict(types)} vs {rows['ents']}"),
            ("distinct edges = the rows' distinct relationships", len(edges) == rows["rels"] > 0,
             f"{len(edges)} vs {rows['rels']}"),
            ("no node or edge twice", len({(n['type'], n['id']) for n in nodes}) == len(nodes)
             and len({e['id'] for e in edges}) == len(edges), f"{len(nodes)} nodes, {len(edges)} edges"),
            ("hops: Person 0, Dragon 1, Own 1", all(n["hop"] == (0 if n["type"] == "Person" else 1) for n in nodes)
             and all(e["hop"] == 1 for e in edges), "ok"),
            ("each edge Own between a Person and a Dragon, ends typed", all(e["type"] == "Own" and
             {e["source"].get("type"), e["target"].get("type")} == {"Person", "Dragon"} for e in edges), edges[:1]),
        ]
    except Exception as e:  # noqa: BLE001
        checks = [("subgraph", False, f"{type(e).__name__}: {str(e)[:300]}")]
    for name, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} subgraph  {name}  ({str(got)[:160]})")
    return sum(not ok for _, ok, _ in checks)


def ranked_subgraph_check(fuse):
    """F25 (ranked-neighbourhoods.md): a subgraph cursor with `rank` scores each node by spreading activation from the
    start nodes (hop 0 scores 1; each edge outward multiplies by the decay and its weight; paths add up). The expected
    scores are computed here from the paths cursor's rows of the same query. Returns the number of failing checks."""
    q = "MATCH (p:Person)-[o:Own]->(d:Dragon)-[f:Fire]->(t:Dragon) WHERE p.name STARTS WITH 'N' RETURN *"
    hop_of_tag, decay, weight_property = {"p": 0, "d": 1, "t": 2}, 0.5, "temperature"

    def post(cursor):
        body = {"id": "ranked-check", "name": "ranked", "query": q, "ontology": "Dragons", "createCursorRequest": cursor}
        try:
            d = http("POST", f"{fuse}/query/cypher", body)
            return d["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
        except urllib.error.HTTPError as e:
            return {"http": e.code, "body": e.read().decode(errors="replace")[:2000]}

    def weight(value):
        try:
            w = float(value)
        except (TypeError, ValueError):
            return 1.0
        return 1.0 if w != w or w in (float("inf"), float("-inf")) else max(0.0, w)

    def expected(rows):
        hop, edges = {}, {}
        for a in rows:
            by_tag = {}
            for e in a.get("entities", []):
                key = (e["eType"], str(e.get("id") or e.get("eID")))
                for tag in e.get("eTag") or [e.get("tag")]:
                    by_tag[tag] = key
                    if tag in hop_of_tag:
                        hop[key] = min(hop.get(key, 99), hop_of_tag[tag])
            for r in a.get("relationships", []):
                rid = (r["rType"], str(r.get("rID") or r.get("id")))
                ends = [by_tag.get(r[f"eTag{i}"]) for i in (1, 2)]
                ends = [k if k and k[1] == str(r[f"eID{i}"]) else None for i, k in zip((1, 2), ends)]
                edges.setdefault(rid, (ends[0], ends[1], weight(_pmap(r).get(weight_property))))
        score = {k: (1.0 if h == 0 else 0.0) for k, h in hop.items()}
        for k in sorted(hop, key=hop.get):
            for a, b, w in edges.values():
                if None in (a, b) or w <= 0 or hop[a] == hop[b]:
                    continue
                src, dst = (a, b) if hop[a] < hop[b] else (b, a)
                if src == k:
                    score[dst] += score[k] * decay * w
        return score, edges

    checks = []
    try:
        rows_page = post({"cursorType": "forwardPaths", "createPageRequest": {"pageSize": 100000}})
        rows = rows_page.get("assignments") or []
        want, edges = expected(rows)
        rank = {"decay": decay, "weightProperty": weight_property}
        page = post({"cursorType": "subgraph", "createPageRequest": {"pageSize": 100000}, "rank": rank})
        nodes = page.get("nodes") or []
        got = {(n["type"], n["id"]): n.get("score") for n in nodes}
        wrong = [k for k, v in want.items() if got.get(k) is None or abs(got[k] - v) > 1e-6 * max(1.0, abs(v))]
        weighted = sum(1 for e in (page.get("edges") or []) if e["type"] == "Fire" and weight_property in (e.get("properties") or {}))
        checks += [
            ("rows read, some reach hop 2", len(rows) > 0 and 2 in {n.get("hop") for n in nodes}, f"{len(rows)} rows"),
            ("Fire edges carry the weight property", weighted > 0, f"{weighted} weighted Fire edges"),
            ("every node scored as computed here from the rows", len(got) == len(want) and not wrong,
             f"{len(got)} vs {len(want)} nodes, wrong: {wrong[:3]}"),
            ("best first", all(nodes[i]["score"] >= nodes[i + 1]["score"] for i in range(len(nodes) - 1)),
             [n.get("score") for n in nodes[:5]]),
        ]
        top = post({"cursorType": "subgraph", "createPageRequest": {"pageSize": 100000}, "rank": dict(rank, topK=5)})
        top_ids = [(n["type"], n["id"]) for n in top.get("nodes") or []]
        kept = set(top_ids)
        ends_ok = all((e["source"].get("type"), e["source"]["id"]) in kept and (e["target"].get("type"), e["target"]["id"]) in kept
                      for e in top.get("edges") or [])
        checks.append(("topK=5: the five best, edges only between them",
                       top_ids == [(n["type"], n["id"]) for n in nodes[:5]] and ends_ok, top_ids))
        plain = post({"cursorType": "subgraph", "createPageRequest": {"pageSize": 100000}})
        checks.append(("without rank: no score, nearest first",
                       not any("score" in n for n in plain.get("nodes") or [])
                       and [n["hop"] for n in plain.get("nodes") or []] == sorted(n["hop"] for n in plain.get("nodes") or []),
                       f"{len(plain.get('nodes') or [])} nodes"))
        bad = post({"cursorType": "subgraph", "createPageRequest": {"pageSize": 10}, "rank": {"decay": 2}})
        checks.append(("decay 2 refused: 400 naming rank.decay", bad.get("http") == 400 and "rank.decay" in bad.get("body", ""),
                       str(bad)[:160]))
    except Exception as e:  # noqa: BLE001
        checks.append(("ranked subgraph", False, f"{type(e).__name__}: {str(e)[:300]}"))
    for name, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} rank  {name}  ({str(got)[:160]})")
    return sum(not ok for _, ok, _ in checks)


def budget_check(fuse):
    """F26 traversal budgets (traversal-budgets.md): a cursor request's `budget` lowers the engine's caps. Over budget
    with `onBreach: fail` the call is refused naming the budget and the hop; with `truncate` the page holds what was
    found and says `truncated`. Returns the number of failing checks."""
    own = {"ont": "Dragons", "name": "owners", "elements": [
        {"eNum": 0, "type": "Start", "next": 1},
        {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
        {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
        {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}

    def post(name, budget):
        cursor = {"cursorType": "paths", "createPageRequest": {"pageSize": 100000}}
        if budget:
            cursor["budget"] = budget
        body = {"id": f"budget-{name}", "name": name, "ontology": "Dragons", "query": own, "createCursorRequest": cursor}
        return send(f"{fuse}/query", body)[1]

    def send(url, body):
        """(status, text) whatever the status: a refusal is an answer to read"""
        try:
            return 200, json.dumps(http("POST", url, body))
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode(errors="replace")

    def found(text, key):
        hits = []
        def walk(o):
            if isinstance(o, dict):
                if key in o: hits.append(o[key])
                for v in o.values(): walk(v)
            elif isinstance(o, list):
                for v in o: walk(v)
        try:
            walk(json.loads(text))
        except ValueError:
            pass
        return hits

    checks = []
    try:
        full = post("full", None)
        rows = len(found(full, "rType"))
        checks.append(("no budget: every row, not truncated", rows > 3 and not found(full, "truncated"), f"{rows} rels"))
        # Q53: the refusal is HTTP 422 on POST /query and on the cursor page route
        cursor = {"cursorType": "paths", "budget": {"maxNodes": 3}, "createPageRequest": {"pageSize": 100000}}
        status, failed = send(f"{fuse}/query", {"id": "budget-fail", "name": "fail", "ontology": "Dragons", "query": own,
                                                "createCursorRequest": cursor})
        checks.append(("maxNodes=3, onBreach fail: 422 on POST /query naming budget and hop",
                       status == 422 and "maxNodes=3 at hop" in failed, f"HTTP {status}: {failed[:200]}"))
        send(f"{fuse}/query", {"id": "budget-page", "name": "page", "ontology": "Dragons", "query": own})
        _, created = send(f"{fuse}/query/budget-page/cursor", {"cursorType": "paths", "budget": {"maxNodes": 3}})
        cid = ((json.loads(created) if created.startswith("{") else {}).get("data") or {}).get("resourceId") or "1"
        status, page = send(f"{fuse}/query/budget-page/cursor/{cid}/page", {"pageSize": 100000})
        checks.append(("maxNodes=3, onBreach fail: 422 on the cursor page route naming budget and hop",
                       status == 422 and "maxNodes=3 at hop" in page, f"HTTP {status}: {page[:200]}"))
        # Q55: also on a later page, GET .../nextPageData (it answered 200 with the error in its body)
        send(f"{fuse}/query", {"id": "budget-next", "name": "next", "ontology": "Dragons", "query": own})
        _, created = send(f"{fuse}/query/budget-next/cursor", {"cursorType": "paths", "budget": {"maxNodes": 3}})
        cid = ((json.loads(created) if created.startswith("{") else {}).get("data") or {}).get("resourceId") or "1"
        try:
            status, page = 200, json.dumps(http("GET", f"{fuse}/query/budget-next/cursor/{cid}/nextPageData?pageSize=100000"))
        except urllib.error.HTTPError as e:
            status, page = e.code, e.read().decode(errors="replace")
        checks.append(("maxNodes=3, onBreach fail: 422 on nextPageData naming budget and hop",
                       status == 422 and "maxNodes=3 at hop" in page, f"HTTP {status}: {page[:200]}"))
        cut = post("truncate", {"maxNodes": 3, "onBreach": "truncate"})
        flag = found(cut, "truncated")
        checks.append(("maxNodes=3, onBreach truncate: fewer rows, flagged truncated",
                       bool(flag) and flag[0].get("budget") == "maxNodes" and len(found(cut, "rType")) < rows,
                       f"{flag[:1]} {len(found(cut, 'rType'))} rels"))
    except Exception as e:  # noqa: BLE001
        checks.append(("budget", False, f"{type(e).__name__}: {str(e)[:300]}"))
    for name, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} budget  {name}  ({got})")
    return sum(not ok for _, ok, _ in checks)


def error_status_check(fuse):
    """F12 P4: the caller's mistakes are 4xx, not 500 or 202: a cursor id the query doesn't have is 404 on nextPageData,
    and on a new page (Q56, an unknown query too), an entity type the ontology doesn't have and a Cypher syntax error
    are 400, deleting an unknown query is 404 (it answered 202 with false). Returns the number of failing checks."""
    def send(method, url, body=None):
        """(status, text) whatever the status, the 2xx ones told apart"""
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(url, data=data, method=method,
                                     headers={"Content-Type": "application/json", "Accept": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return r.status, r.read().decode(errors="replace")
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode(errors="replace")

    def cypher(name, query):
        return send("POST", f"{fuse}/query/cypher", {"id": f"status-{name}", "name": name, "type": "cypher",
                                                     "ontology": "Dragons", "query": query})

    checks = []
    try:
        status, text = cypher("bare", "MATCH (d:Dragon) RETURN d")
        checks.append(("a query without a cursor is created: 201", status == 201, f"HTTP {status}: {text[:150]}"))
        status, text = send("GET", f"{fuse}/query/status-bare/cursor/99/nextPageData?pageSize=10")
        checks.append(("an unknown cursor on nextPageData: 404 naming the cursor", status == 404 and "99" in text,
                       f"HTTP {status}: {text[:200]}"))
        # Q56: a new page of an unknown cursor or query is 404 too (it answered 500)
        status, text = send("POST", f"{fuse}/query/status-bare/cursor/99/page", {"pageSize": 10})
        checks.append(("an unknown cursor on POST .../page: 404 naming the cursor", status == 404 and "99" in text,
                       f"HTTP {status}: {text[:200]}"))
        status, text = send("POST", f"{fuse}/query/no-such-query/cursor/1/page", {"pageSize": 10})
        checks.append(("an unknown query on POST .../page: 404", status == 404, f"HTTP {status}: {text[:200]}"))
        status, text = cypher("wyvern", "MATCH (x:Wyvern) RETURN x")
        checks.append(("an unknown entity type in Cypher: 400 naming it", status == 400 and "Wyvern" in text,
                       f"HTTP {status}: {text[:200]}"))
        status, text = cypher("syntax", "MATCH (p:Person RETURN p")
        checks.append(("a Cypher syntax error: 400 with the parser's message", status == 400 and "Invalid input" in text,
                       f"HTTP {status}: {text[:200]}"))
        status, text = send("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(
            {"cypher": "MATCH (x:Wyvern) RETURN x", "ontology": "Dragons"}))
        checks.append(("an unknown entity type on /query/cypher/run: 400", status == 400, f"HTTP {status}: {text[:200]}"))
        status, text = send("DELETE", f"{fuse}/query/no-such-query")
        checks.append(("deleting an unknown query: 404, not 202", status == 404, f"HTTP {status}: {text[:150]}"))
        status, text = send("DELETE", f"{fuse}/query/status-bare")
        checks.append(("deleting a query: 202", status == 202, f"HTTP {status}: {text[:150]}"))
    except Exception as e:  # noqa: BLE001
        checks.append(("error statuses", False, f"{type(e).__name__}: {str(e)[:300]}"))
    for name, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} status  {name}  ({got})")
    return sum(not ok for _, ok, _ in checks)


def neighbourhood_check(fuse, os_url):
    """F29 (neighbourhood-search.md): the neighbourhood cursor runs a pattern, keeps the distinct ids under one tag and
    searches that type's index with them as a filter. On the Dragons data: the dragons owned by the people one person
    knows. Every expected answer is computed here from the stored documents (and, for text and knn, OpenSearch's own
    search over the same ids). Run after knn_check, whose KnnPapers index the knn case reuses. Returns the number of
    failing checks."""
    print("\nSearch and aggregate inside a neighbourhood (F29)")

    def by_id(index):  # {_id: _source} of every document; the scroll is cleared (Q54)
        return {h["_id"]: h["_source"] for h in scroll_hits(http, os_url, index)}

    calls = [0]

    def post(query, cursor, ontology="Dragons", parameters=None):
        cursor = dict(cursor, cursorType="neighbourhood")
        cursor.setdefault("createPageRequest", {"pageSize": 1000})
        calls[0] += 1
        body = {"id": f"neighbourhood-{calls[0]}", "name": "neighbourhood", "query": query, "ontology": ontology,
                "createCursorRequest": cursor}
        if parameters: body["parameters"] = parameters
        try:
            d = http("POST", f"{fuse}/query/cypher", body)
        except urllib.error.HTTPError as e:
            return {"status": e.code, "text": e.read().decode(errors="replace")}
        try:
            info = d.get("data", d) if isinstance(d, dict) else {}
            page = info["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
        except (KeyError, IndexError, TypeError):
            page = None
        return {"status": 200, "page": page, "text": json.dumps(d)}

    def hit_ids(r):
        return sorted(h["id"] for h in ((r.get("page") or {}).get("hits") or []))

    checks = []
    try:
        persons, dragons = by_id("person"), by_id("dragon")
        know = defaultdict(set)
        for d in scan(os_url, "know"):
            if d.get("direction") == "out":
                know[d["entityA"]["id"]].add(d["entityB"]["id"])
        owns = defaultdict(set)
        for d in scan(os_url, "own"):
            if d.get("direction") == "out" and d["entityB"].get("type") == "Dragon":
                owns[d["entityA"]["id"]].add(d["entityB"]["id"])
        names = Counter(p.get("name") for p in persons.values())

        def around(pid):  # the dragons owned by the people pid knows
            return {x for b in know.get(pid, ()) for x in owns.get(b, ()) if x in dragons}
        # the person with a uniquely-named, quote-free name and the most such dragons
        pid = max((p for p in persons if names[persons[p].get("name")] == 1 and "'" not in (persons[p].get("name") or "")),
                  key=lambda p: (len(around(p)), p))
        hood, name = around(pid), persons[pid]["name"]
        q = f"MATCH (a:Person)-[k:Know]->(b:Person)-[o:Own]->(d:Dragon) WHERE a.name = '{name}' RETURN *"
        print(f"  neighbourhood: the {len(hood)} dragons owned by the people {name} knows")

        r = post(q, {"tag": "d"})
        page = r.get("page") or {}
        checks.append(("no search: the hits are the neighbourhood, each once",
                       page.get("resultType") == "neighbourhood" and page.get("reached") == len(hood) > 1
                       and hit_ids(r) == sorted(hood), f"reached={page.get('reached')} hits={len(hit_ids(r))} "
                       f"expected={len(hood)} {r['text'][:120] if r['status'] != 200 else ''}"))

        # text: a word of one neighbourhood dragon's name; expected = OpenSearch's match over the same ids
        word = dragons[sorted(hood)[0]]["name"].split()[-1]
        want = sorted(h["_id"] for h in http("POST", f"{os_url}/dragon/_search", {"size": 1000, "query": {"bool": {
            "filter": [{"ids": {"values": sorted(hood)}}], "must": [{"match": {"name": word}}]}}})["hits"]["hits"])
        r = post(q, {"tag": "d", "text": {"field": "name", "query": word}})
        checks.append((f"text '{word}': the neighbourhood's matches only", hit_ids(r) == want and set(hit_ids(r)) <= hood
                       and (r.get("page") or {}).get("total") == len(want), f"{hit_ids(r)} vs {want}"))

        # aggregation: colour counts and power stats over the neighbourhood, from the stored documents
        colours = Counter(dragons[x].get("color") for x in hood if dragons[x].get("color") is not None)
        powers = [float(dragons[x]["power"]) for x in hood if dragons[x].get("power") not in (None, "")]
        r = post(q, {"tag": "d", "aggregate": {"field": "color", "size": 50}})
        agg = (r.get("page") or {}).get("aggregation") or {}
        got = {v["value"]: v["count"] for v in agg.get("values") or []}
        checks.append(("aggregate color: counts over the neighbourhood", got == dict(colours), f"{got} vs {dict(colours)}"))
        r = post(q, {"tag": "d", "aggregate": {"field": "power", "size": 1}})
        stats = ((r.get("page") or {}).get("aggregation") or {}).get("stats") or {}
        checks.append(("aggregate power: stats over the neighbourhood", stats.get("count") == len(powers)
                       and abs(stats.get("sum", -1) - sum(powers)) < 1e-6, f"{stats} vs count={len(powers)} sum={sum(powers)}"))

        # the cap on the filter, both ways, and a traversal budget that still fires
        cap = len(hood) - 1
        r = post(q, {"tag": "d", "maxIds": cap})
        checks.append((f"maxIds={cap}, onBreach fail: refused naming maxIds", f"maxIds={cap}" in r["text"], r["text"][:160]))
        r = post(q, {"tag": "d", "maxIds": cap, "budget": {"onBreach": "truncate"}})
        page = r.get("page") or {}
        checks.append((f"maxIds={cap}, onBreach truncate: {cap} ids, flagged",
                       page.get("reached") == cap and (page.get("truncated") or {}).get("budget") == "maxIds"
                       and set(hit_ids(r)) <= hood, f"reached={page.get('reached')} truncated={page.get('truncated')}"))
        r = post(q, {"tag": "d", "budget": {"maxNodes": 1}})
        checks.append(("budget maxNodes=1: the traversal budget still refuses", "maxNodes=1" in r["text"], r["text"][:160]))

        # bad input: a clear 400
        r = post(q, {})
        checks.append(("no tag: HTTP 400 naming tag", r["status"] == 400 and "tag is required" in r["text"], r["text"][:160]))
        r = post(q, {"tag": "d", "aggregate": {"field": "wingspan"}})
        checks.append(("unknown property: HTTP 400", r["status"] == 400 and "no property 'wingspan'" in r["text"], r["text"][:160]))

        # knn among a neighbourhood, on knn_check's KnnPapers: the 'graphs' papers, the 3 nearest of them
        v = [1.0, 0.1, 0.3, 1.0]
        graphs = sorted(h["_id"] for h in http("POST", f"{os_url}/knn_papers/_search", {"size": 1000, "query": {
            "term": {"topic": "graphs"}}})["hits"]["hits"])
        want = [h["_id"] for h in http("POST", f"{os_url}/knn_papers/_search", {"size": 3, "query": {"knn": {"embedding": {
            "vector": v, "k": 3, "filter": {"ids": {"values": graphs}}}}}})["hits"]["hits"]]
        r = post("MATCH (p:Paper) WHERE p.topic = 'graphs' RETURN p",
                 {"tag": "p", "knn": {"field": "embedding", "vector": v, "k": 3}}, ontology="KnnPapers")
        got = [h["id"] for h in ((r.get("page") or {}).get("hits") or [])]
        checks.append(("knn: the 3 nearest among the 'graphs' papers, nearest first", got == want and set(got) <= set(graphs),
                       f"{got} vs {want} {r['text'][:120] if r['status'] != 200 else ''}"))
    except Exception as e:  # noqa: BLE001
        checks.append(("neighbourhood", False, f"{type(e).__name__}: {str(e)[:300]}"))
    for title, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} neighbourhood  {title}  ({str(got)[:200]})")
    return sum(not ok for _, ok, _ in checks)


def projection_other_ontology_check(fuse, os_url):
    """F22.3: saved results of an ontology other than Dragons go to its own index, mapped from it, so the aggregate
    call works for them: FlightEvents (event index, derived Airport and Carrier). Expected numbers come from the same
    query run normally. Returns 0 or 1."""
    print("\nSaved results of another ontology: FlightEvents (F22.3)")
    q = "Match (f:Flight)-[d:DepartsFrom]->(a:Airport) return *"
    rows = run(fuse, q, ontology="FlightEvents")
    proj = run(fuse, q, "projection", ontology="FlightEvents")
    if rows.get("error") or proj.get("error"):
        print(f"  FAIL  projection    {rows.get('error') or proj.get('error')}")
        return 1
    qid = (proj["raw"].get("data") or {}).get("resourceId")
    term = {"query": {"term": {"queryId": qid}}}
    try:
        http("POST", f"{os_url}/projection_flightevents/_refresh")
        stored = http("POST", f"{os_url}/projection_flightevents/_count", term)["count"]
        nested = http("GET", f"{os_url}/projection_flightevents/_mapping")["projection_flightevents"]["mappings"]["properties"]
        in_shared = http("POST", f"{os_url}/projection*/_count?ignore_unavailable=true", {"query": {"bool": {
            "filter": [{"term": {"queryId": qid}}], "must_not": [{"term": {"_index": "projection_flightevents"}}]}}})["count"]
        ids = defaultdict(set)
        def walk(o):
            if isinstance(o, dict):
                tags = o.get("eTag") or []
                for t in (tags if isinstance(tags, list) else [tags]):
                    if "eType" in o: ids[t].add(o.get("id") or o.get("eID"))
                for v in o.values(): walk(v)
            elif isinstance(o, list):
                for v in o: walk(v)
        walk(rows["raw"])
        stored_ok = stored == rows["rows"] and stored > 0 and in_shared == 0 \
            and all(nested.get(t, {}).get("type") == "nested" for t in ("Flight", "Airport", "Carrier"))
        print(f"  {'PASS' if stored_ok else 'FAIL':5} {q}: saved in projection_flightevents, every type nested\n"
              f"        stored={stored} rows={rows['rows']} elsewhere={in_shared}")
        agg = lambda **params: http("GET", f"{fuse}/query/{qid}/projection/aggregate?" + urllib.parse.urlencode(params))["data"]
        every = {(g["tag"], g["type"]): g for g in agg()["groups"]}
        f, a = every.get(("f", "Flight"), {}), every.get(("a", "Airport"), {})
        counts_ok = f.get("rows") == stored and f.get("distinct") == len(ids["f"]) and a.get("rows") == stored \
            and a.get("distinct") == len(ids["a"])
        country = agg(tag="a", field="country", size=1000)["groups"][0].get("values", [])
        country_ok = sum(v["rows"] for v in country) == stored and len(country) > 1
        ok = counts_ok and country_ok
        print(f"  {'PASS' if ok else 'FAIL':5} aggregate over the saved FlightEvents rows: f={f.get('rows')}/{f.get('distinct')} "
              f"a={a.get('rows')}/{a.get('distinct')} (expected {stored}/{len(ids['f'])}, {stored}/{len(ids['a'])}); "
              f"by country {len(country)} values over {sum(v['rows'] for v in country)} rows")
        page = http("GET", f"{fuse}/query/{qid}/projection?pageSize=1000")["data"]
        read_ok = page.get("total") == stored
        print(f"  {'PASS' if read_ok else 'FAIL':5} read back: {page.get('total')} rows")
        return (0 if stored_ok and ok and read_ok else 1) + saved_results_api_check(fuse, qid, stored)
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  saved FlightEvents results  {type(e).__name__}: {str(e)[:300]}")
        return 1


def saved_results_api_check(fuse, qid, stored):
    """F22.3: GET /fuse/projection lists the queries with saved results (rows, ontology, index); DELETE
    /fuse/query/{id}/projection deletes one query's rows; DELETE /fuse/projection?olderThan= deletes old ones and
    refuses a missing or malformed duration. Returns 0 or 1."""
    try:
        listed = http("GET", f"{fuse}/projection?ontology=FlightEvents")["data"]
        mine = next((q for q in listed["results"] if q["queryId"] == qid), {})
        list_ok = mine.get("rows") == stored and mine.get("ontology") == "FlightEvents" \
            and mine.get("index") == "projection_flightevents" and isinstance(mine.get("created"), int)
        every = http("GET", f"{fuse}/projection")["data"]
        list_ok = list_ok and every["queries"] >= 2 and any(q.get("ontology") == "Dragons" for q in every["results"])
        print(f"  {'PASS' if list_ok else 'FAIL':5} GET /fuse/projection: {mine or 'query not listed'}; "
              f"{every['queries']} queries, {every['rows']} rows in all")
        none = http("DELETE", f"{fuse}/projection?olderThan=3650d")["data"]
        refused = []
        for bad in ("", "?olderThan=all"):
            try:
                http("DELETE", f"{fuse}/projection{bad}")
                refused.append(False)
            except urllib.error.HTTPError as e:
                refused.append(e.code == 400)
        expire_ok = none.get("deleted") == 0 and all(refused)
        print(f"  {'PASS' if expire_ok else 'FAIL':5} DELETE /fuse/projection?olderThan=3650d deleted {none.get('deleted')}; "
              f"no or a bad duration refused: {refused}")
        gone = http("DELETE", f"{fuse}/query/{qid}/projection")["data"]
        after = http("GET", f"{fuse}/query/{qid}/projection")["data"]
        relisted = http("GET", f"{fuse}/projection?ontology=FlightEvents")["data"]
        delete_ok = gone.get("deleted") == stored and after.get("total") == 0 \
            and all(q["queryId"] != qid for q in relisted["results"])
        print(f"  {'PASS' if delete_ok else 'FAIL':5} DELETE /fuse/query/{{id}}/projection deleted {gone.get('deleted')} "
              f"of {stored}; read back after: {after.get('total')}")
        return 0 if list_ok and expire_ok and delete_ok else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  saved results API  {type(e).__name__}: {str(e)[:300]}")
        return 1


def projection_aggregate_check(fuse, qid, stored, raw):
    """F22.2: GET /query/{id}/projection/aggregate counts, per tag, the saved rows it appears in and the distinct
    elements it matched, and a field's values and statistics. Expected numbers come from the same query run normally
    (raw). Returns 0 or 1."""
    p2 = set()
    def walk(o):
        if isinstance(o, dict):
            tags = o.get("eTag") or []
            if "eType" in o and "p2" in (tags if isinstance(tags, list) else [tags]): p2.add(o.get("id") or o.get("eID"))
            for v in o.values(): walk(v)
        elif isinstance(o, list):
            for v in o: walk(v)
    walk(raw)
    def get(**params):
        return http("GET", f"{fuse}/query/{qid}/projection/aggregate?" + urllib.parse.urlencode(params))["data"]
    try:
        every = {(g["tag"], g["type"]): g for g in get()["groups"]}
        k, p2g = every.get(("k", "Know"), {}), every.get(("p2", "Person"), {})
        counts_ok = (k.get("rows") == stored and k.get("distinct") == stored and k.get("relationship") is True
                     and p2g.get("rows") == stored and p2g.get("distinct") == len(p2))
        gender = get(tag="p2", field="gender")["groups"][0]
        gender_ok = [(v["value"], v["rows"], v["distinct"]) for v in gender.get("values", [])] == [("FEMALE", stored, len(p2))]
        height = get(tag="p2", field="height")["groups"][0].get("stats") or {}
        stats_ok = height.get("count") == stored and height.get("min", 1) <= height.get("avg", 0) <= height.get("max", -1)
        try:
            http("GET", f"{fuse}/query/{qid}/projection/aggregate?tag=nope")
            bad_tag_ok = False
        except urllib.error.HTTPError as e:
            bad_tag_ok = e.code == 400
        ok = counts_ok and gender_ok and stats_ok and bad_tag_ok
        print(f"  {'PASS' if ok else 'FAIL':5} projection aggregate  tags={sorted(t for t, _ in every)} "
              f"k={k.get('rows')}/{k.get('distinct')} p2={p2g.get('rows')}/{p2g.get('distinct')} (expected {stored}/{len(p2)}) "
              f"gender={'ok' if gender_ok else gender.get('values')} height={'ok' if stats_ok else height} "
              f"unknown tag={'400' if bad_tag_ok else 'NOT 400'}")
        return 0 if ok else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  projection aggregate  {type(e).__name__}: {str(e)[:300]}")
        return 1


def projection_read_check(fuse, qid, stored, page_size=100):
    """F22.1: GET /query/{id}/projection reads the saved rows back in pages (search_after on rowId). Paging with
    `after` must return every row once, in order; `page=n` must return the same rows as the n-th page. Returns 0
    or 1."""
    def get(**params):
        params.setdefault("pageSize", page_size)
        return http("GET", f"{fuse}/query/{qid}/projection?" + urllib.parse.urlencode(params))["data"]
    try:
        pages, after, rows, rels = [], None, 0, set()
        while True:
            p = get(**({"after": after} if after is not None else {}))
            pages.append(p)
            for a in p["results"]["assignments"]:
                rows += 1
                rels.update(r["rID"] for r in a.get("relationships", []))
            after = p.get("next")
            if after is None or len(pages) > 1000:
                break
        third = get(page=3) if len(pages) >= 3 else None
        same_third = third is None or json.dumps(third["results"]["assignments"]) == json.dumps(pages[2]["results"]["assignments"])
        ok = rows == stored and len(rels) == stored and pages[0]["total"] == stored and same_third
        print(f"  {'PASS' if ok else 'FAIL':5} projection read-back  pages={len(pages)} rows={rows} distinct Know={len(rels)} "
              f"total={pages[0]['total']} expected={stored} page=3 {'matches' if same_third else 'DIFFERS'}")
        return 0 if ok else 1
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  projection read-back  {type(e).__name__}: {str(e)[:300]}")
        return 1


FLIGHTS_FIXTURE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "fuse-dv", "fuse-dv-unipop", "src",
                               "test", "resources", "flights", "flights-sample-200.ndjson")


def flights_check(fuse, os_url):
    """KNOWN_ISSUES L6 / ROADMAP F21.1: a second ontology next to the engine's assembly ontology (Dragons). Registers
    the Flights ontology, initialises its indices and loads 200 flights through the CSV loader (examples/flights),
    then queries it with Cypher. Before F21.1, init failed and every load answered "no requests added". Expected
    numbers come from the fixture. Returns the number of failed checks."""
    import collections
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "flights"))
    import load_flights
    print("\nSecond ontology: Flights next to Dragons (F21.1)")
    docs = load_flights.read_sample_ndjson(FLIGHTS_FIXTURE)
    data = load_flights.reshape(docs)
    problems = load_flights.load(fuse, os_url, data, reset=True, chunk_rows=5000)
    print(f"  {'PASS' if not problems else 'FAIL':5} register, init and load Flights ({problems} problem(s))")
    failed = int(problems > 0)

    by_origin = collections.Counter(d["OriginAirportID"] for d in docs)
    hub, hub_flights = by_origin.most_common(1)[0]
    checks = [
        (f"Match (f:Flight)-[d:DepartsFrom]->(a:Airport {{id: '{hub}'}}) return *", "rels", hub_flights),
        ("Match (f:Flight)-[o:OperatedBy]->(c:Carrier) return *", "rels", len(docs)),
    ]
    # Q23: one-stop connections, filters on both ends of a same-type chain. Expected: the airports b with a route a -> b
    # and a route b -> c (b differs from both ends: the engine doesn't bind two pattern nodes to the same airport)
    routes = {(d["OriginAirportID"], d["DestAirportID"]) for d in docs if d["OriginAirportID"] != d["DestAirportID"]}
    via = collections.defaultdict(set)
    for a, b in routes:
        for b2, c in routes:
            if b2 == b and c not in (a, b):
                via[(a, c)].add(b)
    (a, c), stops = max(via.items(), key=lambda kv: (len(kv[1]), kv[0]))
    checks.append((f"Match (a:Airport {{id: '{a}'}})-[r1:Route]->(b:Airport)-[r2:Route]->(c:Airport {{id: '{c}'}}) return *",
                   "rels", 2 * len(stops)))
    for query, what, want in checks:
        r = run(fuse, query, ontology="Flights")
        got = r.get("error") or r[what]
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {query}\n        got: {got}  expected: {want}")
    # Dragons still answers after the second ontology was initialised and loaded
    r = run(fuse, "Match (d:Dragon) return *")
    ok = not r.get("error") and r["ents"].get("Dragon", 0) > 0
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} Dragons still answers: {r.get('error') or r['ents']}")
    return failed


EVENT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "flights", "event")


def event_index_check(fuse, os_url):
    """ROADMAP F21.2-F21.5: query an existing event index as a graph, unchanged. The 200 fixture flights are indexed as
    they ship, under the sample's own index name and field types (one document per flight, airports inline, no
    type / entityA / entityB / direction; examples/flights/load_flights.py --in-place), then the FlightEvents
    ontology and its index provider (examples/flights/event: Event, Derived and Field mappings) are registered and
    queried with Cypher. Expected numbers come from the fixture. Returns the number of failed checks."""
    import collections
    import struct
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "flights"))
    import load_flights
    index = load_flights.SAMPLE_INDEX
    print(f"\nExisting event index as a graph: FlightEvents over {index} (F21.2-F21.5)")
    docs = [json.loads(line) for line in open(FLIGHTS_FIXTURE) if line.strip()]
    failed = 0
    try:
        # no _id: OpenSearch generates them, so every id below comes from the mapping's idField (FlightNum)
        problems = load_flights.load_in_place(fuse, os_url, docs, reset=True)
        count = http("GET", f"{os_url}/{index}/_count")["count"]
        ok = not problems and count == len(docs)
        print(f"  {'ok  ' if ok else 'FAIL'}  registered FlightEvents and its index provider, init left the index alone ({count} docs)")
        failed += not ok
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  setup: {type(e).__name__}: {str(e)[:300]}")
        return failed + 1

    carriers = collections.Counter(d["Carrier"] for d in docs)
    carrier, carrier_flights = carriers.most_common(1)[0]
    origins = collections.Counter(d["OriginAirportID"] for d in docs)
    hub, hub_flights = origins.most_common(1)[0]
    checks = [
        ("Match (f:Flight)-[o:OperatedBy]->(c:Carrier) return *", len(docs)),
        (f"Match (f:Flight)-[o:OperatedBy]->(c:Carrier {{id: '{carrier}'}}) return *", carrier_flights),
        (f"Match (f:Flight)-[d:DepartsFrom]->(a:Airport {{id: '{hub}'}}) return *", hub_flights),
    ]
    def diagnose(r):
        """the plan the engine chose and the start of the raw answer, for a query that returned the wrong rows"""
        data = (r.get("raw") or {}).get("data") or {}
        qid = data.get("resourceId")
        if qid:
            for what in ("plan/print", "v1"):
                try:
                    req = urllib.request.Request(f"{fuse}/query/{qid}/{what}", headers={"Accept": "application/json"})
                    with urllib.request.urlopen(req, timeout=60) as resp:
                        print(f"        {what}: {resp.read().decode(errors='replace')[:1500]}")
                except Exception as e:  # noqa: BLE001
                    print(f"        {what}: {type(e).__name__}: {e}")
        raw = json.dumps(r.get("raw"))
        at = raw.find('"pageResourceInfos"')
        print(f"        page: {raw[at:at + 1500] if at >= 0 else raw[:800]}")

    vertices = run(fuse, "Match (f:Flight) return *", ontology="FlightEvents")
    ok = not vertices.get("error") and vertices["ents"].get("Flight") == len(docs)
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} Match (f:Flight) return *\n        got: {vertices.get('error') or vertices['ents']}  expected: Flight={len(docs)}")
    if not ok:
        diagnose(vertices)
    # F21.4: patterns that start at a derived entity (no documents of its own)
    airports = collections.defaultdict(set)
    for d in docs:
        airports[d["OriginCityName"]].add(d["OriginAirportID"])
        airports[d["DestCityName"]].add(d["DestAirportID"])
    city = sorted(airports, key=lambda c: (-len(airports[c]), c))[0]
    for query, label, want in [
        ("Match (c:Carrier) return *", "Carrier", len(carriers)),
        (f"Match (a:Airport {{city: '{city}'}}) return *", "Airport", len(airports[city])),
    ]:
        r = run(fuse, query, ontology="FlightEvents")
        got = r.get("error") or r["ents"].get(label, 0)
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {query}\n        got: {got}  expected: {label}={want}")
        if not ok:
            diagnose(r)
    # ids from idField and renamed properties ("fields": price -> AvgTicketPrice, as in the reshaped Flights)
    one = docs[0]
    r = run(fuse, f"Match (f:Flight {{id: '{one['FlightNum']}'}})-[d:DepartsFrom]->(a:Airport) return *", ontology="FlightEvents")
    ids = {}
    def walk(o):
        if isinstance(o, dict):
            if "eType" in o: ids.setdefault(o["eType"], set()).add(o.get("id") or o.get("eID"))
            [walk(v) for v in o.values()]
        elif isinstance(o, list):
            [walk(v) for v in o]
    walk(r.get("raw"))
    ok = not r.get("error") and r["rels"] == 1 and ids.get("Flight") == {one["FlightNum"]} and ids.get("Airport") == {one["OriginAirportID"]}
    failed += not ok
    if not ok:
        diagnose(r)
    print(f"  {'PASS' if ok else 'FAIL':5} flight by id from idField ({one['FlightNum']}), random _id\n        got: {r.get('error') or ids}  expected: Flight={one['FlightNum']} Airport={one['OriginAirportID']}")
    median = sorted(d["AvgTicketPrice"] for d in docs)[len(docs) // 2]
    threshold = round(median)
    expensive = sum(1 for d in docs if d["AvgTicketPrice"] > threshold)
    r = run(fuse, f"Match (f:Flight) where f.price > {threshold} return *", ontology="FlightEvents")
    has_price = '"pType": "price"' in json.dumps(r.get("raw"))
    ok = not r.get("error") and r["ents"].get("Flight") == expensive and has_price
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} Match (f:Flight) where f.price > {threshold} return *  (price is AvgTicketPrice)\n        got: {r.get('error') or r['ents']} price property: {has_price}  expected: Flight={expensive}")
    if not ok:
        diagnose(r)
    for query, want in checks:
        r = run(fuse, query, ontology="FlightEvents")
        got = r.get("error") or r["rels"]
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {query}\n        got: {got}  expected: {want}")
        if not ok or "{id:" in query.replace(" ", ""):
            diagnose(r) if not ok else _print_plan(fuse, r)
    # F18: an aggregate over a hop to a derived entity is counted by OpenSearch from the flights' own field; what isn't
    # certain there is read from the matches
    by_airport, by_country, dearest = collections.Counter(), collections.Counter(), collections.defaultdict(float)
    for d in docs:
        by_airport[(d["OriginAirportID"], d["Origin"])] += 1
        by_country[d["OriginCountry"]] += 1
        dearest[d["OriginAirportID"]] = max(dearest[d["OriginAirportID"]], d["AvgTicketPrice"])
    def single(rows):
        """decimals as the 32 bits the ontology's float has: the engine rounds a price to them, the fixture doesn't"""
        return [[struct.unpack("f", struct.pack("f", v))[0] if isinstance(v, float) else v for v in row] for row in rows or []]
    departs = "MATCH (f:Flight)-[d:DepartsFrom]->(a:Airport) RETURN "
    for query, want, sent in [
        (departs + "count(*) AS n", [[len(docs)]], "count"),
        (departs + "a.id, count(*) AS n ORDER BY n DESC, a.id",
         sorted(([i, n] for i, n in origins.items()), key=lambda row: (-row[1], row[0])), "count"),
        (departs + "a.id, a.name, count(*) AS n", sorted([i, name, n] for (i, name), n in by_airport.items()), "search"),
        ("MATCH (c:Carrier)<-[o:OperatedBy]-(f:Flight) RETURN c.id, count(f) AS n", sorted([c, n] for c, n in carriers.items()), "count"),
        ("MATCH (f:Flight)-[o:OperatedBy]->(c:Carrier) RETURN c.id, c.name, count(*) AS n", sorted([c, c, n] for c, n in carriers.items()), "count"),
        (departs + "a.country, count(*) AS n", sorted([c, n] for c, n in by_country.items()), "search"),
        (departs + "a.id, max(f.price) AS dearest", sorted([i, p] for i, p in dearest.items()), "search"),
    ]:
        r = run(fuse, query, ontology="FlightEvents")
        rows = (_page_data(r) or {}).get("rows")
        requests = {} if r.get("error") else collections.Counter(kind for step in http("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(
            {"cypher": query, "ontology": "FlightEvents", "pageSize": "100000", "profile": "true"}))["profile"]["steps"] for kind in step["requests"])
        # the engine's own way may start with the airports, the values of a field: that search returns no documents either
        ok = single(rows) == single(want) and bool(requests) and ("search" in requests) == (sent == "search")
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {query}\n        computed by {'OpenSearch' if sent == 'count' else 'the engine'}, {len(want)} groups"
              + ("" if ok else f"; requests {dict(requests)}, got {r.get('error') or str(rows)[:300]}, expected {str(want)[:300]}"))
    return failed


def _rows(r):
    """the rows of a query as comparable values: each row is its entities (tag, type, id) and its relationships
    (tag, type, ends); relationship ids differ between layouts (a document of its own, or the flight's document)"""
    try:
        assignments = r["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"].get("assignments") or []
    except (KeyError, IndexError, TypeError):
        return None
    rows = Counter()
    for a in assignments:
        ents = sorted((",".join(sorted(e.get("eTag") or [])), e["eType"], str(e.get("id") or e.get("eID"))) for e in a.get("entities", []))
        rels = sorted((r_["rTag"], r_["rType"], str(r_["eID1"]), str(r_["eID2"])) for r_ in a.get("relationships", []))
        rows[(tuple(ents), tuple(rels))] += 1
    return rows


# --- RETURN projection (ROADMAP 7.11b) ------------------------------------------------------------------------------

def _pmap(el):
    """{property: value} of a result entity or relationship (its properties are a list of {pType, value})"""
    props = el.get("properties") or []
    if isinstance(props, dict):
        return {k: (v.get("value") if isinstance(v, dict) else v) for k, v in props.items()}
    return {x["pType"]: x.get("value") for x in props if isinstance(x, dict) and "pType" in x}


def _page_data(r):
    try:
        return r["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
    except (KeyError, IndexError, TypeError):
        return None


def _elements(a):
    """one assignment as {tag: (kind, id, type, props, ends)}; an entity bound to two variables (p1 and p2 the same
    person) is in the assignment once, with both tags: it is an element of each"""
    out = {}
    for e in a.get("entities", []):
        for tag in e.get("eTag") or [e.get("tag")]:
            out[tag] = ("e", str(e.get("id") or e.get("eID")), e["eType"], _pmap(e), None)
    for r in a.get("relationships", []):
        out[r["rTag"]] = ("r", str(r.get("rID") or r.get("id")), r["rType"], _pmap(r), (str(r["eID1"]), str(r["eID2"])))
    return out


def _freeze(rows):
    return Counter(json.dumps(sorted(row.items()), sort_keys=True, default=str) for row in rows)


def _same_cell(a, b):
    if str(a) == str(b): return True
    try:
        return float(a) == float(b)
    except (TypeError, ValueError):
        return False


def return_projection_check(fuse, sample=8, queries=None, ontology="Dragons"):
    """ROADMAP 7.11b: a selective RETURN gives exactly what it lists. For a sample of the playground's single-MATCH
    `return *` queries (every k-th, at most `sample`, plus one with a relationship variable), runs three rewrites of
    the RETURN - one variable; one property of every variable; a mix (the first variable whole, a property of the
    rest) - and checks, against the rows of the `return *` run on the same stored data:
      paths  same number of rows; each row has only the listed variables, ids equal, only the listed properties
      graph  the same elements merged by id; an unreturned end of a returned relationship is an id-only stub
      csv    same number of rows; the property rewrite has one column per listed property, cells equal
      count  counts only the returned elements
    `queries` [(id, cypher)] replaces the sampled playground queries (used with another `ontology`, see otel_check).
    Returns the number of failed checks."""
    import csv as csv_module
    print(f"\nRETURN projection (7.11b): variants of {'the playground' if queries is None else ontology} queries vs their `return *` rows")
    star = re.compile(r"(?i)\breturn\s+\*\s*$")
    has_rel = lambda q: re.search(r"\[\s*[A-Za-z_]\w*\s*[:\]{*]", q)
    cands = [(qid, q.strip()) for _, qid, q, _ in QUERIES
             if star.search(q.strip()) and len(re.findall(r"(?i)\bmatch\b", q)) == 1 and "distinct(" not in q]
    picked = cands[::max(1, len(cands) // sample)][:sample] if queries is None else list(queries)
    extra = next((c for c in cands if has_rel(c[1])), None)
    if extra and not any(has_rel(c[1]) for c in picked): picked.append(extra)
    failed = checked = 0

    def check(label, ok, detail=""):
        nonlocal failed, checked
        checked += 1
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}" + ("" if ok else f"\n        {detail}"))

    for qid, q in picked:
        base = run(fuse, q, ontology=ontology)
        data = _page_data(base)
        if base.get("error") or base["errors"] or data is None:
            check(f"{qid} return * runs", False, base.get("error") or base["errors"][:1])
            continue
        base_rows = [_elements(a) for a in data.get("assignments") or []]
        if not base_rows:
            print(f"  skip  {qid} (no rows to compare)")
            continue
        # every cursor gives one row per distinct match (7.13): the default cursor's `return *` rows are the baseline
        raw = run(fuse, q, "paths", ontology=ontology)
        raw_rows = [_elements(a) for a in ((_page_data(raw) or {}).get("assignments") or [])]
        star_csv = run(fuse, q, "csv", ontology=ontology)
        star_lines = next((v for k, v in (_page_data(star_csv) or {}).items() if isinstance(v, list) and "header" not in k.lower()), None)
        check(f"{qid} return * rows: csv {None if star_lines is None else len(star_lines)}, paths cursor {len(raw_rows)}, "
              f"default cursor {len(base_rows)}", star_lines is not None and len(star_lines) == len(raw_rows) == len(base_rows)
              and _freeze(raw_rows) == _freeze(base_rows), "csv, the paths cursor and the default cursor should give the "
              "same rows: one per distinct match")
        var_kind, var_props = {}, defaultdict(Counter)
        for row in base_rows:
            for tag, (kind, _i, _t, props, _e) in row.items():
                var_kind[tag] = kind
                var_props[tag].update(props.keys())
        order = [t for t in dict.fromkeys(re.findall(r"[(\[]\s*([A-Za-z_]\w*)\s*[:)\]{*]", q)) if t in var_kind]
        # the property to ask for: the one most rows have
        prop_of = {t: sorted(var_props[t].items(), key=lambda kv: (-kv[1], kv[0]))[0][0] for t in order if var_props[t]}
        propful = [t for t in order if t in prop_of]
        variants = []  # (name, spec): spec maps a variable to None (whole) or to one property, in RETURN order
        if order: variants.append(("one variable", {order[-1]: None}))
        if propful: variants.append(("a property of each variable", {t: prop_of[t] for t in propful}))
        if len(order) > 1 and propful[:1] == order[:1]:
            # the first variable only, a property of it: the others are matched and filtered, nothing of theirs is
            # fetched (a filter on a derived entity's property runs in memory, see otel_check)
            variants.append(("a property of the first variable only", {order[0]: prop_of[order[0]]}))
        if len(propful) > 1: variants.append(("a mix", {propful[0]: None, **{t: prop_of[t] for t in propful[1:]}}))
        for name, spec in variants:
            items = ", ".join(t if prop is None else f"{t}.{prop}" for t, prop in spec.items())
            vq = star.sub("RETURN " + items, q)
            tag = f"{qid} {name}: {vq}"

            def restrict(row):  # the base row cut down to what the spec returns: {var: [id, type, props]}
                out = {}
                for t, prop in spec.items():
                    if t in row:
                        _k, i, typ, props, _e = row[t]
                        out[t] = [i, typ, props if prop is None else {k: v for k, v in props.items() if k == prop}]
                return out

            want = _freeze([restrict(r) for r in base_rows])
            got = run(fuse, vq, ontology=ontology)
            gd = _page_data(got)
            if got.get("error") or got["errors"] or gd is None:
                check(f"paths  {tag}", False, got.get("error") or got["errors"][:1])
                continue
            have = _freeze([{t: [v[1], v[2], v[3]] for t, v in _elements(a).items()} for a in gd.get("assignments") or []])
            check(f"paths  {tag}", have == want, f"rows got {sum(have.values())} expected {sum(want.values())}; "
                  f"e.g. got {next(iter(have), None)} expected {next(iter(want), None)}")

            # graph: elements merged by id; an unreturned end of a returned relationship is an id-only stub
            exp_e, exp_r = defaultdict(dict), {}
            # the graph cursor merges by id whatever the type, so an id used by two types (a Person 5 and a Dragon 5) is
            # a merged element there: not compared
            id_types = defaultdict(set)
            for r in base_rows:
                for v in r.values(): id_types[v[1]].add(v[2])
            clash = {i for i, ts in id_types.items() if len(ts) > 1}
            for r in base_rows:
                for t, (i, _typ, props) in restrict(r).items():
                    if var_kind[t] == "e": exp_e[i].update(props)
                    else:
                        exp_r[i] = props
                        for end in r[t][4]: exp_e[end].update({})
            g = run(fuse, vq, "graph", ontology=ontology)
            ga = ((_page_data(g) or {}).get("assignments") or [{}])[0]
            got_e = {str(e.get("id") or e.get("eID")): _pmap(e) for e in ga.get("entities", [])}
            got_r = {str(x.get("rID") or x.get("id")): _pmap(x) for x in ga.get("relationships", [])}
            exp_e = {i: p_ for i, p_ in exp_e.items() if i not in clash}
            exp_r = {i: p_ for i, p_ in exp_r.items() if i not in clash}
            got_e = {i: p_ for i, p_ in got_e.items() if i not in clash}
            got_r = {i: p_ for i, p_ in got_r.items() if i not in clash}
            ok = not g.get("error") and not g["errors"] and got_e == exp_e and got_r == exp_r
            detail = g.get("error") or f"entities got {len(got_e)} expected {len(exp_e)}, " \
                f"relationships got {len(got_r)} expected {len(exp_r)} ({len(clash)} ids shared by two types, not compared)"
            for kind, got_x, exp_x in (("entity", got_e, exp_e), ("relationship", got_r, exp_r)):
                bad = next((i for i in sorted(set(got_x) | set(exp_x)) if got_x.get(i) != exp_x.get(i)), None)
                if bad is not None:
                    detail += f"\n        first differing {kind} {bad}: got {got_x.get(bad)} expected {exp_x.get(bad)}"
                    break
            check(f"graph  {tag}", ok, detail)

            # csv: one line per row; for properties one cell per listed property
            c = run(fuse, vq, "csv", ontology=ontology)
            cdata = _page_data(c) or {}
            lines = next((v for k, v in cdata.items() if isinstance(v, list) and "header" not in k.lower()), None)
            if c.get("error") or c["errors"] or lines is None:
                check(f"csv    {tag}", False, c.get("error") or c["errors"][:1] or f"no lines in {str(cdata)[:200]}")
            else:
                cells = [next(csv_module.reader([ln]), []) for ln in lines]
                ok, detail = len(cells) == len(base_rows), f"rows got {len(cells)} expected {len(base_rows)}"
                if ok and all(prop is not None for prop in spec.values()):
                    pool = [[str(restrict(r)[t][2].get(prop, "")) if t in r else "" for t, prop in spec.items()] for r in base_rows]
                    for cell in cells:
                        match = next((e for e in pool if len(e) == len(cell) and all(_same_cell(x, y) for x, y in zip(cell, e))), None)
                        if match is None:
                            ok, detail = False, f"unexpected row {cell}; columns should be {[f'{t}.{p}' for t, p in spec.items()]}"
                            break
                        pool.remove(match)
                check(f"csv    {tag}", ok, detail)

            # count: one per returned variable of every row, by element type (p1 and p2 the same person count twice)
            labels = Counter(v[1] for r in base_rows for v in restrict(r).values())
            cnt = run(fuse, vq, "count", ontology=ontology)
            ca = ((_page_data(cnt) or {}).get("assignments") or [{}])[0]
            got_c = {k: v for k, v in ca.items() if isinstance(v, int) and k != "id"}  # the result carries a random id
            ok = not cnt.get("error") and got_c == dict(labels)
            check(f"count  {tag}", ok, cnt.get("error") or f"got {got_c} expected {dict(labels)}")
    if not checked:
        check("at least one query was compared", False, "no sampled query returned rows")
    return failed


# --- pattern consistency (KNOWN_ISSUES Q37) -------------------------------------------------------------------------

_NODE = r"\(\s*(?P<nv>[A-Za-z_]\w*)?\s*(?::\s*(?P<nl>\w+))?[^)]*\)"
_REL = r"(?P<lt><)?-\[\s*(?P<rv>[A-Za-z_]\w*)?\s*(?::\s*(?P<rl>\w+))?[^\]]*\]-(?P<gt>>)?"


def pattern_of(q):
    """the MATCH patterns of a Cypher query: ({node var: label}, [(rel var, type, a, b, directed)]) where a directed
    relationship goes from a to b; comma-separated parts and several MATCH clauses share node variables"""
    labels, rels = {}, []
    for clause in re.findall(r"(?is)\bmatch\b(.*?)(?=\bwhere\b|\breturn\b|\bmatch\b|$)", q):
        prev = pending = None
        for m in re.finditer(f"{_NODE}|{_REL}|(?P<comma>,)", clause):
            if m.group("comma"):
                prev = pending = None
            elif m.group(0).startswith("("):
                v = m.group("nv") or f"_anon{m.start()}"
                if m.group("nl"): labels.setdefault(v, m.group("nl"))
                if pending and prev:
                    rv, rt, lt, gt = pending
                    a, b = (v, prev) if lt else (prev, v)
                    rels.append((rv, rt, a, b, bool(lt) != bool(gt)))
                prev, pending = v, None
            else:
                pending = (m.group("rv"), m.group("rl"), m.group("lt"), m.group("gt"))
    return labels, rels


def row_violations(row, labels, rels):
    """the ways one returned row (an assignment) breaks its pattern: a relationship whose ends are not the elements
    bound to its two variables (in the pattern's direction when it is directed), or an element of another type"""
    ents = {}
    for e in row.get("entities", []):
        for tag in e.get("eTag") or []:
            ents[tag] = (str(e.get("id") or e.get("eID")), e.get("eType"))
    bad = [f"{v} is a {ents[v][1]}, not a {t}" for v, t in labels.items() if v in ents and ents[v][1] != t]
    by_tag = {r_.get("rTag"): r_ for r_ in row.get("relationships", [])}
    for rv, rt, a, b, directed in rels:
        r_ = by_tag.get(rv)
        if not rv or r_ is None or a not in ents or b not in ents: continue
        ends, want = (str(r_["eID1"]), str(r_["eID2"])), (ents[a][0], ents[b][0])
        if rt and r_.get("rType") != rt: bad.append(f"{rv} is a {r_.get('rType')}, not a {rt}")
        if ends != want and (directed or ends != want[::-1]):
            bad.append(f"{rv} {r_.get('rID') or r_.get('id')} joins {ends[0]}-{ends[1]} but {a}={want[0]}, {b}={want[1]}")
    return bad


def pattern_consistency_check(fuse, strict=True):
    """KNOWN_ISSUES Q37: every row of every documented Cypher query matches its own pattern - each relationship
    variable's relationship joins the elements bound to its two ends (in the pattern's direction when directed), and
    each element has its variable's type. The RETURN variants of return_projection_check are cut from these same
    rows. Report-only unless `strict`; returns the number of failed checks."""
    print(f"\nPattern consistency (Q37): every row's relationships join the elements bound to their ends"
          f"{'' if strict else ' (report-only)'}")
    failed = 0
    for _doc, qid, q, _known in QUERIES:
        labels, rels = pattern_of(q)
        r = run(fuse, q)
        data = _page_data(r)
        if r.get("error") or r["errors"] or data is None:
            print(f"  skip  {qid} (does not run: {r.get('error') or r['errors'][:1]})")
            continue
        rows = data.get("assignments") or []
        broken = [(row, v) for row in rows for v in [row_violations(row, labels, rels)] if v]
        ok = not broken
        failed += strict and not ok
        print(f"  {'PASS' if ok else ('FAIL' if strict else 'WARN'):5} {qid}: {len(broken)} of {len(rows)} rows break the pattern"
              + ("" if ok else f"\n        {q}\n        e.g. {'; '.join(broken[0][1])}"))
    return failed


def cypher_return_page_check(fuse):
    """ROADMAP 7.11d: every ```cypher block of docs/tutorial/sample/dragons/cypher-return.md runs and gives what the page
    says: the rows of an accepted query hold exactly the listed variables with the listed properties (None: every
    property); a refused query fails with the named error. The page and this table must list the same queries.
    Returns the number of failed checks."""
    page = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "tutorial", "sample", "dragons",
                        "cypher-return.md")
    print("\nCypher RETURN page (7.11d): every query of cypher-return.md")
    on_page = [" ".join(b.split()) for b in re.findall(r"```cypher\n(.*?)\n```", open(page).read(), re.S)]
    pat = "MATCH (p:Person {id: '69'})-[o:Own]->(d:Dragon {id: '1'}) "
    guild = "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') "
    rows = {  # query -> {variable: [property] or None}
        pat + "RETURN *": {"p": None, "o": None, "d": None},
        pat + "RETURN p, d": {"p": None, "d": None},
        pat + "RETURN o": {"o": None},
        pat + "RETURN d.name": {"d": ["name"]},
        pat + "RETURN p, d.name": {"p": None, "d": ["name"]},
    }
    refused = {  # query -> text the error holds
        "MATCH (d:Dragon) RETURN d.name AS dragon": "without an aggregate",
        "MATCH (d:Dragon) RETURN DISTINCT d": "DISTINCT",
        "MATCH (d:Dragon) RETURN toUpper(d.name)": "toUpper(d.name)",
        "MATCH (d:Dragon) RETURN d.nonsense": "has no property 'nonsense'",
        "MATCH (d:Dragon) RETURN zzz": "Variable `zzz` not defined",
        "MATCH (d:Dragon) RETURN d LIMIT 1": "LIMIT",
        "MATCH (d:Dragon) RETURN d ORDER BY d.name": "ORDER BY",
        "MATCH (d:Dragon) RETURN d SKIP 1": "SKIP",
        "MATCH (d:Dragon) MATCH (p:Person) RETURN d": "MATCH clause",
        "MATCH (d:Dragon) WITH d RETURN d": "WITH clause",
        guild + "RETURN g ORDER BY search.score(g) ASC LIMIT 3": "DESC",
        guild + "RETURN g.name, search.score(g)": "search.score",
        "MATCH allShortestPaths((a:Person)-[:Know*..3]-(b:Person)) WHERE a.name = 'Braden Heaney' AND b.name = "
        "'Evert Weber' RETURN *": "allShortestPaths",
    }
    top = guild + "RETURN g ORDER BY search.score(g) DESC LIMIT 5"
    shortest = ("MATCH p = shortestPath((a:Person)-[:Know*..4]-(b:Person)) WHERE a.name = 'Braden Heaney' AND "
                "b.name = 'Evert Weber' RETURN p")  # F2.1: one row (its length is checked in shortest_path_check)
    failed = 0

    def report(ok, q, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {q}" + ("" if ok else f"\n        {detail}"))

    known = set(rows) | set(refused) | {top, shortest}
    report(set(on_page) == known, "the page's queries are the check's queries",
           f"only on the page: {sorted(set(on_page) - known)}; only in the check: {sorted(known - set(on_page))}")
    for q, want in rows.items():
        got = run(fuse, q)
        data = _page_data(got)
        if got.get("error") or got["errors"] or data is None:
            report(False, q, got.get("error") or got["errors"][:1])
            continue
        rs = [_elements(a) for a in data.get("assignments") or []]
        ok = bool(rs) and all(set(r) == set(want) for r in rs) and all(
            (props is None and all(r[t][3] for r in rs)) or (props is not None and all(set(r[t][3]) == set(props) for r in rs))
            for t, props in want.items())
        report(ok, q, f"{len(rs)} rows, e.g. {rs[:1]}")
    for q, mention in refused.items():
        got = run(fuse, q)
        err = str(got.get("error") or got["errors"] or got["ents"])
        # Q44: an undefined variable is refused with "Variable `x` not defined" (no "is not supported"). Q39: a refusal
        # reaches /run as HTTP 400 (a client error), never 500, with the same message
        report(err.startswith("HTTP 4") and mention in err
               and ("is not supported" in err or "has no property" in mention or "not defined" in mention), q, err[:200])
    got = run(fuse, top)
    ids = [e.get("eID") or e.get("id") for a in (_page_data(got) or {}).get("assignments") or [] for e in a.get("entities", [])]
    all_g = run(fuse, guild + "RETURN g")["ents"].get("Guild", 0)   # this data has only a few guilds that mention the word
    report(not got.get("error") and 1 <= len(ids) == min(5, all_g), top,
           f"{len(ids)} rows, expected min(5, {all_g} matching guilds); the order is checked against OpenSearch in the F34.4 cases")
    got = run(fuse, shortest)
    report(not got.get("error") and not got["errors"] and got["rows"] == 1, shortest,
           got.get("error") or got["errors"][:1] or f"rows={got['rows']}, expected 1")
    return failed


def cypher_count_page_check(fuse):
    """F18: every ```cypher block of docs/tutorial/sample/dragons/cypher-count.md. The groups and counts are computed here
    from the tutorial's CSV files, so nothing is compared with the engine's own answer; a refused query names the reason.
    Also: which way ran, from the profile; a partial count is flagged with its effect and alternatives, refused with onBreach fail, and paged.
    Returns the number of failed checks."""
    import csv
    dragons_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "tutorial", "sample", "dragons")
    print("\nCypher count page (F18): every query of cypher-count.md")
    with open(os.path.join(dragons_dir, "cypher-count.md")) as f:
        on_page = [" ".join(b.split()) for b in re.findall(r"```cypher\n(.*?)\n```", f.read(), re.S)]

    def rows_of(name):
        with open(os.path.join(dragons_dir, "csv", name + ".csv"), newline="") as f:
            return list(csv.DictReader(f))

    dragons, guilds = ({r["id"]: r for r in rows_of(name)} for name in ("Dragons", "Guilds"))
    people = {r["id"] for r in rows_of("Person")}
    colors = Counter(d["color"] for d in dragons.values())
    powers = defaultdict(list)
    for d in dragons.values():
        powers[d["color"]].append(int(d["power"]))
    heights, births = ([int(r[name]) for r in rows_of("Person")] for name in ("height", "birthDate"))

    def iso(millis):
        return (datetime(1970, 1, 1) + timedelta(milliseconds=millis)).isoformat(timespec="milliseconds") + "Z"

    fires, targets, heat = Counter(), defaultdict(set), defaultdict(list)
    for r in rows_of("Fire"):
        if r["entityA.id"] in dragons and r["entityB.id"] in dragons:
            fires[r["entityA.id"]] += 1
            targets[r["entityA.id"]].add(r["entityB.id"])
            heat[r["entityA.id"]].append(int(r["temperature"]))
    owned, guild_dragons = defaultdict(set), defaultdict(set)
    for r in rows_of("OwnsDragon"):
        if r["entityA.id"] in people and r["entityB.id"] in dragons:
            owned[r["entityA.id"]].add(r["entityB.id"])
    for r in rows_of("MembersOfGuilds"):
        if r["entityB.id"] in guilds and owned[r["entityA.id"]]:
            guild_dragons[r["entityB.id"]] |= owned[r["entityA.id"]]

    by_color = "MATCH (d:Dragon) RETURN d.color, count(*) AS dragons ORDER BY dragons DESC, d.color"
    by_average = ("MATCH (d:Dragon) RETURN d.color, avg(d.power) AS average, min(d.power) AS weakest, max(d.power) AS strongest "
                  "ORDER BY average DESC LIMIT 3")
    fire = "MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a.id, "
    tables = {  # query -> (columns, rows in order)
        "MATCH (d:Dragon) RETURN count(*) AS dragons": (["dragons"], [[len(dragons)]]),
        by_color: (["d.color", "dragons"], [[c, n] for c, n in sorted(colors.items(), key=lambda kv: (-kv[1], kv[0]))]),
        fire + "a.name, count(*) AS fires, count(DISTINCT b) AS targets ORDER BY fires DESC LIMIT 3": (
            ["a.id", "a.name", "fires", "targets"], [[i, dragons[i]["name"], n, len(targets[i])] for i, n in fires.most_common(3)]),
        "MATCH (g:Guild)<-[m:MemberOf]-(p:Person)-[o:Own]->(d:Dragon) RETURN g.id, g.name, count(DISTINCT d) AS dragons "
        "ORDER BY dragons DESC, g.id LIMIT 3": (["g.id", "g.name", "dragons"], [
            [i, guilds[i]["name"], len(ds)] for i, ds in sorted(guild_dragons.items(), key=lambda kv: (-len(kv[1]), kv[0]))[:3]]),
        "MATCH (d:Dragon) RETURN d.color AS color, count(d.name) AS named ORDER BY color SKIP 2 LIMIT 3": (
            ["color", "named"], [[c, colors[c]] for c in sorted(colors)[2:5]]),
        by_average: (["d.color", "average", "weakest", "strongest"], sorted(
            ([c, sum(v) / len(v), min(v), max(v)] for c, v in powers.items()), key=lambda r: -r[1])[:3]),
        "MATCH (p:Person) RETURN sum(p.height) AS height, min(p.birthDate) AS first, max(p.birthDate) AS last": (
            ["height", "first", "last"], [[sum(heights), iso(min(births)), iso(max(births))]]),
        fire + "a.name, count(*) AS fires, avg(f.temperature) AS average, max(f.temperature) AS hottest ORDER BY fires DESC LIMIT 3": (
            ["a.id", "a.name", "fires", "average", "hottest"],
            [[i, dragons[i]["name"], n, sum(heat[i]) / n, max(heat[i])] for i, n in fires.most_common(3)]),
    }
    refused = {  # query -> text the error holds
        "MATCH (d:Dragon) RETURN collect(d.name)": "only count, sum, avg, min and max are",
        "MATCH (d:Dragon) RETURN sum(d.name)": "sum needs a number",
        "MATCH (d:Dragon) RETURN sum(DISTINCT d.power)": "only count takes DISTINCT",
        "MATCH (d:Dragon) RETURN d, count(*)": "grouping by the whole element 'd'",
        "MATCH (d:Dragon) RETURN count(*) + 1": "an expression on an aggregate",
        "MATCH (d:Dragon) RETURN d.color, count(*) ORDER BY d.power": "is not a returned column",
        "MATCH (d:Dragon) RETURN DISTINCT d.color, count(*)": "RETURN DISTINCT can't be combined",
    }
    failed = 0

    def report(ok, name, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {name}" + ("" if ok else f"\n        {str(detail)[:400]}"))

    known = set(tables) | set(refused)
    report(set(on_page) == known, "the page's queries are the check's queries", sorted(set(on_page) ^ known))
    for q, (columns, rows) in tables.items():
        got = run(fuse, q)
        data = _page_data(got) or {}
        report(data.get("resultType") == "table" and data.get("columns") == columns and data.get("rows") == rows
               and not data.get("truncated"), q, f"{got.get('error') or data}, expected {rows[:3]}")
    for q, mention in refused.items():
        err = str(run(fuse, q).get("error"))
        report(err.startswith("HTTP 400") and mention in err, q, err)
    for q, sent in ((by_color, "count"), (by_average, "count"), ("MATCH (d:Dragon) RETURN d.color, count(DISTINCT d.name) AS names", "search")):
        profile = http("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(
            {"cypher": q, "ontology": "Dragons", "pageSize": "1000", "profile": "true"}))["profile"]
        requests = profile["steps"][0]["requests"]
        report(set(requests) == {sent}, f"computed by {'OpenSearch' if sent == 'count' else 'the engine'}: {q}", requests)
    err = str(run(fuse, by_color, "csv").get("error"))
    report(err.startswith("HTTP 400") and "the csv cursor is not supported" in err, "refused: the csv cursor", err)

    def post(name, page_size, budget):
        body = {"id": f"count-{name}", "name": name, "ontology": "Dragons", "query": fire + "count(*) AS n",
                "createCursorRequest": {"cursorType": "paths", "budget": budget, "createPageRequest": {"pageSize": page_size}}}
        try:
            return 200, http("POST", f"{fuse}/query/cypher", body)
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode(errors="replace")

    status, cut = post("partial", 100000, {"maxNodes": 50})
    data = (_page_data({"raw": cut}) or {}) if status == 200 else {}
    flag = data.get("truncated") or {}
    report(flag.get("budget") == "maxNodes" and "too low" in flag.get("effect", "")
           and any("fuse.traversal.budget.maxNodes" in a for a in flag.get("alternatives") or [])
           and sum(r[1] for r in data.get("rows") or []) < sum(fires.values()),
           "maxNodes=50: a partial count, flagged with its effect and alternatives", f"HTTP {status}: {cut}")
    status, text = post("strict", 100000, {"maxNodes": 50, "onBreach": "fail"})
    report(status == 422 and "maxNodes" in str(text), "maxNodes=50, onBreach fail: 422", f"HTTP {status}: {text}")
    status, first = post("paged", 40, {"onBreach": "fail"})
    pages = [(_page_data({"raw": first}) or {}).get("rows") or []] if status == 200 else []
    while pages and pages[-1] and len(pages) < 100:
        cursor = first["data"]["cursorResourceInfos"][0]["resourceId"]
        pages.append(http("GET", f"{fuse}/query/count-paged/cursor/{cursor}/nextPageData?pageSize=40")["data"]["rows"])
    got = [r for p in pages for r in p]
    report(len(got) == len(fires) and dict(map(tuple, got)) == dict(fires), "every group once across the pages of 40",
           f"HTTP {status}: {len(got)} groups in {len(pages)} pages, expected {len(fires)}")
    return failed


def flights_compare_check(fuse, in_place_ontology="FlightEvents"):
    """ROADMAP F21.5: the same queries on the flights reshaped into YANG-DB's layout (Flights, flights_check) and on
    the sample index as it is (FlightEvents, event_index_check), loaded from the same 200 flights, return the same
    rows. The two ontologies share their names; only Route (computed by the reshaping loader) is missing in place.
    Returns the number of failed checks."""
    print(f"\nIn place against reshaped: the same Cypher on {in_place_ontology} and on Flights (F21.5)")
    docs = [json.loads(line) for line in open(FLIGHTS_FIXTURE) if line.strip()]
    carrier = sorted({d["Carrier"] for d in docs})[0]
    hub = sorted({d["OriginAirportID"] for d in docs}, key=lambda a: (-sum(d["OriginAirportID"] == a for d in docs), a))[0]
    country = Counter(d["OriginCountry"] for d in docs).most_common(1)[0][0]
    delayed_country = Counter(d["OriginCountry"] for d in docs if d["FlightDelayMin"] > 60).most_common(1)[0][0]
    queries = [   # the Flights page's queries (data.js), except the Route one, and patterns that start elsewhere
        "Match (c:Carrier) return *",
        f"Match (a:Airport {{country: '{country}'}}) return *",
        f"Match (f:Flight)-[d:DepartsFrom]->(a:Airport {{id: '{hub}'}}) return *",
        "Match (f:Flight {cancelled: 'true'})-[o:OperatedBy]->(c:Carrier) return *",
        "Match (f:Flight {delayType: 'Weather Delay'})-[d:DepartsFrom]->(a:Airport) return *",
        f"Match (o:Airport {{id: '{hub}'}})<-[d:DepartsFrom]-(f:Flight)-[x:ArrivesAt]->(t:Airport) return *",
        f"Match (f:Flight)-[o:OperatedBy]->(c:Carrier), (f:Flight)-[d:DepartsFrom]->(a:Airport {{country: '{delayed_country}'}}) where f.delayMin > 60 return *",
        "Match (f:Flight)-[o:OperatedBy]->(c:Carrier) where f.delayMin > 120 return *",
        f"Match (f:Flight)-[o:OperatedBy]->(c:Carrier {{id: '{carrier}'}}) return *",
        "Match (f:Flight {originWeather: 'Rain'})-[x:ArrivesAt]->(a:Airport) where f.price > 600 return *",
        f"Match (a:Airport {{id: '{hub}'}})<-[x:ArrivesAt]-(f:Flight)-[o:OperatedBy]->(c:Carrier) return *",
    ]
    failed = 0
    for query in queries:
        reshaped, in_place = run(fuse, query, ontology="Flights"), run(fuse, query, ontology=in_place_ontology)
        a, b = _rows(reshaped), _rows(in_place)
        ok = not reshaped.get("error") and not in_place.get("error") and a is not None and a == b and sum(a.values()) > 0
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {query}\n        rows: reshaped {reshaped.get('error') or sum((a or {}).values())}, "
              f"in place {in_place.get('error') or sum((b or {}).values())}{'' if ok else ', different rows'}")
        if not ok and a is not None and b is not None:
            print(f"        only reshaped: {list((a - b).items())[:2]}\n        only in place: {list((b - a).items())[:2]}")
    return failed


R2RML_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "extensions", "mapping", "src", "test",
                         "resources", "r2rml")


def r2rml_check(fuse):
    """ROADMAP F48: the flight sample described by an RML mapping is imported and registered, and answers like the
    hand-written mapping of the same index (flights_compare_check). A mapping outside the supported subset is refused.
    Runs after event_index_check, which creates the sample index. Returns the number of failed checks."""
    print("\nR2RML / RML import: the flight sample from a standard mapping (F48)")

    def check(title, ok, detail=""):
        print(f"  {'PASS' if ok else 'FAIL':5} {title}{'' if ok else ': ' + detail}")
        return not ok

    failed = 0
    try:
        with open(os.path.join(R2RML_DIR, "w3c-D014d.ttl"), encoding="utf-8") as f:
            refused = {"ontology": "Refused", "mapping": f.read()}
        try:
            http("POST", f"{fuse}/mapping/r2rml", refused)
            failed += check("a mapping with rr:sqlQuery is refused", False, "imported")
        except urllib.error.HTTPError as e:
            body = e.read().decode(errors="replace")
            failed += check("a mapping with rr:sqlQuery is refused (400, named)", e.code == 400 and "rr:sqlQuery" in body,
                            f"HTTP {e.code}: {body[:300]}")
        with open(os.path.join(R2RML_DIR, "flights.ttl"), encoding="utf-8") as f:
            s = http("POST", f"{fuse}/mapping/r2rml", {"ontology": "RmlFlights", "mapping": f.read()})["data"]
        kinds = {e["type"]: e["mapping"] for e in s["indexProvider"]["entities"]}
        failed += check("POST /fuse/mapping/r2rml: Flight is Event, Airport and Carrier are Derived",
                        kinds == {"Flight": "Event", "Airport": "Derived", "Carrier": "Derived"}, str(kinds))
        types = {p["pType"]: p["type"] for p in s["ontology"]["properties"]}
        failed += check("types without rr:datatype are the index's", (types.get("price"), types.get("timestamp")) == ("float", "date"),
                        str(types))
        reg = http("POST", f"{fuse}/mapping/register", {"ontology": s["ontology"], "indexProvider": s["indexProvider"]})["data"]
        failed += check("the import registers", reg["registered"] and reg["initialized"], str(reg)[:300])
    except urllib.error.HTTPError as e:
        return failed + check("import and register", False, f"HTTP {e.code}: {e.read().decode(errors='replace')[:300]}")
    except Exception as e:  # noqa: BLE001
        return failed + check("import and register", False, f"{type(e).__name__}: {str(e)[:300]}")
    return failed + flights_compare_check(fuse, "RmlFlights")


def rdf_export_check(fuse):
    """ROADMAP F48: a page of a graph as N-Triples has one rdf:type per entity and one triple per relationship of the
    JSON page. Returns the number of failed checks."""
    print("\nRDF export: a page of a graph as N-Triples (F48)")
    query = "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *"
    r = run(fuse, query, cursor="graph")
    try:
        cursor = r["raw"]["data"]["cursorResourceInfos"][0]
        page = cursor["pageResourceInfos"][0]
        url = (f"{fuse}/query/{r['raw']['data']['resourceId']}/cursor/{cursor['resourceId']}/page/{page['resourceId']}"
               "/format/NTRIPLES/data")
        with urllib.request.urlopen(url, timeout=120) as resp:
            media, lines = resp.headers.get_content_type(), resp.read().decode("ascii").splitlines()
        triples = [re.match(r"^(<[^>]*>) (<[^>]*>) (.*) \.$", line) for line in lines]
        typed = {m.group(1) for m in triples if m and m.group(2) == "<http://www.w3.org/1999/02/22-rdf-syntax-ns#type>"
                 and m.group(3).startswith("<http://yangdb.org/")}
        own = [m for m in triples if m and m.group(2) == "<http://yangdb.org/Own>"]
        graph = page["data"]["assignments"][0]
        ents, rels = len({(e["eType"], e["id"]) for e in graph["entities"]}), len(graph["relationships"])
        ok = media == "application/n-triples" and all(triples) and len(typed) == ents > 0 and len(own) == rels > 0 \
            and all(m.group(1) in typed and m.group(3) in typed for m in own)
        got = f"{media}, {len(typed)} entities, {len(own)} Own triples, {sum(not m for m in triples)} unreadable lines; expected {ents} and {rels}"
    except Exception as e:  # noqa: BLE001
        ok, got = False, f"{type(e).__name__}: {str(e)[:300]}; {r.get('error')}"
    print(f"  {'PASS' if ok else 'FAIL':5} {query}: {got}")
    return int(not ok)


def _ids_of(r, etype):
    """the ids of the entities of one type in a query's answer"""
    ids = set()
    def walk(o):
        if isinstance(o, dict):
            if o.get("eType") == etype: ids.add(o.get("id") or o.get("eID"))
            [walk(v) for v in o.values()]
        elif isinstance(o, list):
            [walk(v) for v in o]
    walk(r.get("raw"))
    return ids


def _with_filter(ontology, provider, name, base, query, pairs):
    """copies of an ontology and its index provider with a Filter entity (F51.1): the base's properties, the base's
    pairs with the base replaced"""
    ontology, provider = json.loads(json.dumps(ontology)), json.loads(json.dumps(provider))
    base_type = next(e for e in ontology["entityTypes"] if e["eType"] == base)
    ontology["entityTypes"].append({"eType": name, "name": name, "metadata": ["id", "type"],
                                    "properties": list(base_type.get("properties", []))})
    for r in ontology["relationshipTypes"]:
        r["ePairs"] += [{"eTypeA": name if p["eTypeA"] == base else p["eTypeA"],
                         "eTypeB": name if p["eTypeB"] == base else p["eTypeB"]}
                        for p in r["ePairs"] if (r["rType"], p["eTypeA"], p["eTypeB"]) in pairs]
    provider["entities"].append({"type": name, "mapping": "Filter", "of": base, "query": query})
    return ontology, provider


def _register(fuse, ontology, provider):
    http("POST", f"{fuse}/catalog/indexProvider", provider)
    http("POST", f"{fuse}/catalog/ontology", ontology)


def filter_entity_check(fuse, os_url):
    """ROADMAP F51.1: Filter entities, a named subset of an entity's documents ({"mapping": "Filter", "of": base,
    "query": ...}). Each one is compared with its property-filter twin and with the expected rows from the stored data:
    CancelledFlight on the event index (FlightEvents) and in the loader layout (Flights), BlackDragon on Dragons.
    Adding a Filter entity leaves the base's answers alone, and a bad Filter entity is refused (HTTP 400).
    Returns the number of failed checks."""
    print("\nFilter entities: CancelledFlight and BlackDragon against their twins (F51.1)")
    failed = 0

    def check(title, ok, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}" + (f"\n        {detail}" if detail else ""))

    docs = [json.loads(line) for line in open(FLIGHTS_FIXTURE) if line.strip()]
    cancelled = {d["FlightNum"] for d in docs if d["Cancelled"]}
    hub = Counter(d["OriginAirportID"] for d in docs if d["Cancelled"]).most_common(1)[0][0]
    from_hub = {d["FlightNum"] for d in docs if d["Cancelled"] and d["OriginAirportID"] == hub}
    flight_pairs = {("DepartsFrom", "Flight", "Airport"), ("ArrivesAt", "Flight", "Airport"), ("OperatedBy", "Flight", "Carrier")}

    # the event index: FlightEvents with CancelledFlight
    ontology = json.load(open(os.path.join(EVENT_DIR, "FlightEvents.json")))
    provider = json.load(open(os.path.join(EVENT_DIR, "FlightEvents-indexProvider.json")))
    before = run(fuse, "Match (f:Flight)-[o:OperatedBy]->(c:Carrier) return *", ontology="FlightEvents")
    try:
        _register(fuse, *_with_filter(ontology, provider, "CancelledFlight", "Flight", {"term": {"Cancelled": True}}, flight_pairs))
        check("register FlightEvents with CancelledFlight", True)
    except Exception as e:  # noqa: BLE001
        check("register FlightEvents with CancelledFlight", False, f"{type(e).__name__}: {str(e)[:300]}")
        return failed
    for layout, ont in [("event index", "FlightEvents")]:
        r = run(fuse, "Match (f:CancelledFlight) return *", ontology=ont)
        twin = run(fuse, "Match (f:Flight {cancelled: 'true'}) return *", ontology=ont)
        got, want = _ids_of(r, "CancelledFlight"), _ids_of(twin, "Flight")
        check(f"{layout}: Match (f:CancelledFlight) return *", not r.get("error") and got == want == cancelled,
              f"got {r.get('error') or len(got)}, twin {twin.get('error') or len(want)}, expected {len(cancelled)}")
        r = run(fuse, "Match (f:CancelledFlight)-[o:OperatedBy]->(c:Carrier) return *", ontology=ont)
        twin = run(fuse, "Match (f:Flight {cancelled: 'true'})-[o:OperatedBy]->(c:Carrier) return *", ontology=ont)
        check(f"{layout}: (f:CancelledFlight)-[:OperatedBy]->(c:Carrier) is its twin",
              not r.get("error") and r["rels"] == twin["rels"] == len(cancelled) and _ids_of(r, "CancelledFlight") == cancelled,
              f"got {r.get('error') or r['rels']}, twin {twin.get('error') or twin['rels']}, expected {len(cancelled)}")
        q = f"Match (a:Airport {{id: '{hub}'}})<-[d:DepartsFrom]-(f:CancelledFlight) return *"
        r = run(fuse, q, ontology=ont)
        check(f"{layout}: {q}", not r.get("error") and _ids_of(r, "CancelledFlight") == from_hub,
              f"got {r.get('error') or sorted(_ids_of(r, 'CancelledFlight'))}, expected {sorted(from_hub)}")
    after = run(fuse, "Match (f:Flight)-[o:OperatedBy]->(c:Carrier) return *", ontology="FlightEvents")
    check("the base Flight answers as before", not after.get("error") and after["rels"] == before["rels"] == len(docs),
          f"before {before.get('error') or before['rels']}, after {after.get('error') or after['rels']}")
    _register(fuse, ontology, provider)

    # the loader layout: Flights (registered by flights_check with a generated provider) with CancelledFlight
    flights = http("GET", f"{fuse}/catalog/ontology/Flights")["data"]
    generated = {"ontology": "Flights",
                 "entities": [{"type": e["name"], "partition": "STATIC", "mapping": "INDEX", "props": {"values": [e["name"].lower()]}}
                              for e in flights["entityTypes"]],
                 "relations": [{"type": r["name"], "partition": "STATIC", "mapping": "INDEX", "symmetric": False,
                                "props": {"values": [r["name"].lower()]}} for r in flights["relationshipTypes"]]}
    try:
        _register(fuse, *_with_filter(flights, generated, "CancelledFlight", "Flight", {"term": {"cancelled": "true"}}, flight_pairs))
        r = run(fuse, "Match (f:CancelledFlight)-[o:OperatedBy]->(c:Carrier) return *", ontology="Flights")
        twin = run(fuse, "Match (f:Flight {cancelled: 'true'})-[o:OperatedBy]->(c:Carrier) return *", ontology="Flights")
        check("loader layout: (f:CancelledFlight)-[:OperatedBy]->(c:Carrier) is its twin",
              not r.get("error") and r["rels"] == twin["rels"] == len(cancelled) and _ids_of(r, "CancelledFlight") == _ids_of(twin, "Flight"),
              f"got {r.get('error') or r['rels']}, twin {twin.get('error') or twin['rels']}, expected {len(cancelled)}")
        q = f"Match (a:Airport {{id: '{hub}'}})<-[d:DepartsFrom]-(f:CancelledFlight) return *"
        r = run(fuse, q, ontology="Flights")
        twin = run(fuse, q.replace("(f:CancelledFlight)", "(f:Flight {cancelled: 'true'})"), ontology="Flights")
        check(f"loader layout: {q}", not r.get("error") and len(_ids_of(r, "CancelledFlight")) == len(_ids_of(twin, "Flight")) == len(from_hub),
              f"got {r.get('error') or len(_ids_of(r, 'CancelledFlight'))}, twin {twin.get('error') or len(_ids_of(twin, 'Flight'))}, expected {len(from_hub)}")
    except Exception as e:  # noqa: BLE001
        check("loader layout: CancelledFlight on Flights", False, f"{type(e).__name__}: {str(e)[:300]}")
    finally:
        _register(fuse, flights, generated)

    # Dragons: BlackDragon of Dragon in the loader layout, both directions of Own
    dragons = scan(os_url, "dragon")
    color = "BLACK" if any(d.get("color") == "BLACK" for d in dragons) else Counter(d.get("color") for d in dragons).most_common(1)[0][0]
    black = {d["id"] for d in dragons if d.get("color") == color}
    ontology = http("GET", f"{fuse}/catalog/ontology/Dragons")["data"]
    provider = http("GET", f"{fuse}/catalog/indexProvider/Dragons")["data"]
    count_q = "Match (d:Dragon) return *"
    before = run(fuse, count_q)
    try:
        _register(fuse, *_with_filter(ontology, provider, "BlackDragon", "Dragon", {"term": {"color": color}},
                                      {("Own", "Person", "Dragon")}))
        r = run(fuse, "Match (d:BlackDragon) return *")
        check(f"Match (d:BlackDragon) return *  (color {color})", not r.get("error") and _ids_of(r, "BlackDragon") == black,
              f"got {r.get('error') or len(_ids_of(r, 'BlackDragon'))}, expected {len(black)}")
        for q, twin_q in [
            ("Match (p:Person)-[o:Own]->(d:BlackDragon) return *", f"Match (p:Person)-[o:Own]->(d:Dragon {{color: '{color}'}}) return *"),
            ("Match (d:BlackDragon)<-[o:Own]-(p:Person) return *", f"Match (d:Dragon {{color: '{color}'}})<-[o:Own]-(p:Person) return *"),
        ]:
            r, twin = run(fuse, q), run(fuse, twin_q)
            ok = not r.get("error") and not twin.get("error") and r["rels"] == twin["rels"] > 0 \
                and _ids_of(r, "BlackDragon") == _ids_of(twin, "Dragon") and _ids_of(r, "Person") == _ids_of(twin, "Person")
            check(f"{q} is its twin", ok, f"got {r.get('error') or r['rels']}, twin {twin.get('error') or twin['rels']}")
        after = run(fuse, count_q)
        check("the base Dragon answers as before", not after.get("error") and after["ents"] == before["ents"],
              f"before {before.get('error') or before['ents']}, after {after.get('error') or after['ents']}")
    except Exception as e:  # noqa: BLE001
        check("BlackDragon on Dragons", False, f"{type(e).__name__}: {str(e)[:300]}")
    finally:
        _register(fuse, ontology, provider)

    # refused at registration, with the reason
    flights_provider = json.load(open(os.path.join(EVENT_DIR, "FlightEvents-indexProvider.json")))
    for title, entity in [
        ("a Filter of a Derived entity", {"type": "BusyAirport", "mapping": "Filter", "of": "Airport", "query": {"term": {"Origin": "x"}}}),
        ("a script clause", {"type": "OddFlight", "mapping": "Filter", "of": "Flight", "query": {"script": {"script": "true"}}}),
        ("props on a Filter entity", {"type": "OddFlight", "mapping": "Filter", "of": "Flight", "query": {"term": {"Cancelled": True}},
                                      "props": {"values": ["x"]}}),
        ("an unknown mapping kind", {"type": "OddFlight", "mapping": "Bogus", "props": {"values": ["x"]}}),
        ("an idTemplate (reserved)", {"type": "OddFlight", "mapping": "Filter", "of": "Flight", "query": {"term": {"Cancelled": True}},
                                      "idTemplate": "x-{FlightNum}"}),
    ]:
        bad = json.loads(json.dumps(flights_provider))
        bad["entities"].append(entity)
        try:
            http("POST", f"{fuse}/catalog/indexProvider", bad)
            check(f"refused: {title}", False, "accepted")
        except urllib.error.HTTPError as e:
            check(f"refused: {title}", e.code == 400, f"HTTP {e.code}: {e.read().decode(errors='replace')[:200]}")
    r = run(fuse, "Match (f:Flight)-[o:OperatedBy]->(c:Carrier) return *", ontology="FlightEvents")
    check("a refused provider leaves the registered one", not r.get("error") and r["rels"] == len(docs),
          f"got {r.get('error') or r['rels']}")
    return failed


def materialized_entities_check(fuse, os_url, builder=None):
    """ROADMAP F51.3: business entities kept as indices by OpenSearch transforms and queried like any other type
    (examples/flights/materialized): Carrier (one key), Shift (a carrier's 6-hour window) and Route (an origin and a
    destination), next to the flights they are made from. Expected values are computed from the fixture. Then what a
    refresh does: new and changed entities appear only after it, and an entity whose flights are gone stays until a rebuild.
    The flights are a copy of the fixture in an index of its own. builder makes and refreshes the entities: materialize.py
    itself, or the engine (materialized_entities.py). All indices and transforms are deleted at the end; the
    ontology stays registered. Returns the number of failed checks."""
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "flights", "materialized"))
    import materialize
    from load_flights import SAMPLE_MAPPING
    builder = builder or materialize
    source, ont = "f51_3_flights", "FlightSummaries"
    print(f"\nMaterialized entities: FlightSummaries, built by {getattr(builder, '__name__', 'the engine')} (F51.3)")
    failed = 0

    def check(title, ok, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}" + ("" if ok else f"\n        {str(detail)[:600]}"))

    def ids(query, etype):
        r = run(fuse, query, ontology=ont)
        return r.get("error") or _ids_of(r, etype)

    def props(query, etype):
        """{id: {property: value}} of the entities of one type"""
        r = run(fuse, query, ontology=ont)
        return r.get("error") or {str(e.get("id") or e.get("eID")): _pmap(e)
                                  for a in (_page_data(r) or {}).get("assignments") or [] for e in a["entities"] if e["eType"] == etype}

    def index(docs):
        bulk = "".join(json.dumps({"index": {"_index": source}}) + "\n" + json.dumps(d) + "\n" for d in docs)
        if http("POST", f"{os_url}/_bulk?refresh=true", bulk.encode()).get("errors"):
            raise RuntimeError("the flights were not indexed")

    def millis(d): return int(datetime.fromisoformat(d["timestamp"] + "+00:00").timestamp() * 1000)
    def window(d): return millis(d) - millis(d) % (6 * 3600 * 1000)  # the start of a flight's 6-hour window, UTC

    def shift(d): return f"shift:{d['Carrier']}:{window(d)}"
    def route(d): return f"route:{d['OriginAirportID']}:{d['DestAirportID']}"

    def drop():
        builder.drop(os_url)
        try:
            http("DELETE", f"{os_url}/{source}")
        except urllib.error.HTTPError as e:
            if e.code != 404:
                raise

    docs = [json.loads(line) for line in open(FLIGHTS_FIXTURE) if line.strip()]
    try:
        drop()
        http("PUT", f"{os_url}/{source}", {"mappings": SAMPLE_MAPPING})
        # a flight without a carrier belongs to no Carrier and no Shift, but it has a Route
        flown = docs + [{k: v for k, v in dict(docs[0], FlightNum="NOCARRIER").items() if k != "Carrier"}]
        index(flown)
        materialize.register(fuse, source)
        builder.build(os_url, source)

        flights = Counter(d["Carrier"] for d in docs)
        delay, late_by, last = Counter(), Counter(), {}
        for d in docs:
            delay[d["Carrier"]] += d["FlightDelayMin"]
            late_by[shift(d)] += d["FlightDelayMin"]
            last[shift(d)] = max(millis(d), last.get(shift(d), 0))

        def average(key, value, of=docs):
            prices = [d["AvgTicketPrice"] for d in of if key(d) == value]
            return sum(prices) / len(prices)

        def near(a, b): return a is not None and abs(a - b) < 0.01  # the index keeps prices as floats
        got = props("MATCH (c:Carrier) RETURN *", "Carrier")
        check("MATCH (c:Carrier) RETURN *: a carrier each, with its flights and minutes of delay",
              not isinstance(got, str) and {i: (p.get("flights"), p.get("delayMin")) for i, p in got.items()}
              == {c: (n, delay[c]) for c, n in flights.items()}
              and all(near(p.get("avgPrice"), average(lambda d: d["Carrier"], i)) for i, p in got.items()), f"got {got}, expected {flights}, {delay}")
        check("a number of flights is a whole number, as the ontology says", not isinstance(got, str)
              and all(isinstance(p.get(name), int) for p in got.values() for name in ("flights", "delayMin")), got)
        busy = sorted(flights.values())[1]
        many = {c for c, n in flights.items() if n > busy}
        got = ids(f"MATCH (c:Carrier) WHERE c.flights > {busy} RETURN *", "Carrier")
        check(f"a condition on a computed property: c.flights > {busy}", got == many, f"got {got}, expected {many}")

        shifts = {shift(d) for d in docs}
        got = props("MATCH (s:Shift) RETURN *", "Shift")
        first = min(shifts)
        size = Counter(shift(d) for d in docs)
        check(f"MATCH (s:Shift) RETURN *: {len(shifts)} shifts, ids from their carrier and window", not isinstance(got, str)
              and {i: (p.get("flights"), p.get("delayMin"), p.get("start"), p.get("lastFlight")) for i, p in got.items()}
              == {i: (n, late_by[i], int(i.split(":")[-1]), last[i]) for i, n in size.items()}, f"got {got}, expected {size}, {last}")
        got = ids(f"MATCH (s:Shift {{id: '{first}'}}) RETURN *", "Shift")
        check(f"a shift by id: {first}", got == {first}, got)
        noon = sorted({window(d) for d in docs})[2]
        late = {shift(d) for d in docs if window(d) >= noon}
        got = ids(f"MATCH (s:Shift) WHERE s.start >= {noon} RETURN *", "Shift")
        check(f"a condition on the window: s.start >= {noon}", got == late, f"got {got}, expected {late}")
        carrier = flights.most_common(1)[0][0]
        of = {shift(d) for d in docs if d["Carrier"] == carrier}
        got = ids(f"MATCH (c:Carrier {{id: '{carrier}'}})<-[o:ShiftOf]-(s:Shift) RETURN *", "Shift")
        check(f"between two materialized entities: the shifts of {carrier}", got == of, f"got {got}, expected {of}")
        table = _page_data(run(fuse, "MATCH (s:Shift) RETURN s.carrier AS carrier, count(*) AS shifts", ontology=ont)) or {}
        want = Counter(c for c, _ in {(d["Carrier"], window(d)) for d in docs})
        check("count(*) counts shifts, not their flights", dict(map(tuple, table.get("rows") or [])) == dict(want), f"got {table}, expected {want}")

        # a transform writes _doc_count, with which OpenSearch counts a shift as all its flights: the pipeline removes it
        terms = http("POST", f"{os_url}/flight_shifts/_search", {"size": 0, "aggs": {"c": {"terms": {"field": "carrier"}}}})
        counted = {b["key"]: b["doc_count"] for b in terms["aggregations"]["c"]["buckets"]}
        check("OpenSearch's own aggregations count shifts too", counted == dict(want), f"got {counted}, expected {want}")

        raw = {d["FlightNum"] for d in docs if d["Carrier"] in many}
        got = ids(f"MATCH (f:Flight)-[o:OperatedBy]->(c:Carrier) WHERE c.flights > {busy} RETURN *", "Flight")
        check("from the flights to a condition on their materialized carrier", got == raw,
              got if isinstance(got, str) else f"got {len(got)}, expected {len(raw)}")

        hub = Counter(d["OriginAirportID"] for d in docs).most_common(1)[0][0]
        want = {route(d) for d in docs if d["OriginAirportID"] == hub}
        r = run(fuse, f"MATCH (a:Airport {{id: '{hub}'}})<-[x:RouteFrom]-(r:Route)-[y:RouteTo]->(b:Airport) RETURN *", ontology=ont)
        reached = {hub} | {d["DestAirportID"] for d in docs if d["OriginAirportID"] == hub}
        routes = Counter(route(d) for d in flown)
        got = props("MATCH (r:Route) RETURN *", "Route")
        check(f"MATCH (r:Route) RETURN *: {len(routes)} routes with their flights and average price", not isinstance(got, str)
              and {i: p.get("flights") for i, p in got.items()} == dict(routes)
              and all(near(p.get("avgPrice"), average(route, i, flown)) for i, p in got.items()), got if isinstance(got, str)
              else {i: p for i, p in got.items() if p.get("flights") != routes[i] or not near(p.get("avgPrice"), average(route, i, flown))})
        check(f"airport to airport over Route: from {hub}", not r.get("error") and _ids_of(r, "Route") == want
              and _ids_of(r, "Airport") == reached, r.get("error") or f"got {_ids_of(r, 'Route')}, expected {want}")

        # freshness: a new carrier and one more flight of a known one
        more = [dict(docs[0], FlightNum="F513A", Carrier="New Air"), dict(docs[0], FlightNum="F513B", Carrier=carrier)]
        index(more)
        got = props("MATCH (c:Carrier) RETURN *", "Carrier")
        check("before a refresh the carriers are those of the last run", not isinstance(got, str)
              and {i: p.get("flights") for i, p in got.items()} == dict(flights), got)
        got = (ids("MATCH (f:Flight {id: 'F513A'}) RETURN *", "Flight"),
               ids("MATCH (f:Flight {id: 'F513A'})-[o:OperatedBy]->(c:Carrier) RETURN *", "Flight"))
        check("... and a flight whose carrier isn't built yet has no OperatedBy", got == ({"F513A"}, set()), got)
        builder.refresh(os_url)
        after = Counter(d["Carrier"] for d in docs + more)
        got = props("MATCH (c:Carrier) RETURN *", "Carrier")
        stored = http("GET", f"{os_url}/flight_carriers/_count")["count"]
        check("a refresh adds the new carrier and updates the others in place", not isinstance(got, str)
              and {i: p.get("flights") for i, p in got.items()} == dict(after) and stored == len(after), f"{stored} documents, {got}")

        # a refresh never deletes
        http("POST", f"{os_url}/{source}/_delete_by_query?refresh=true", {"query": {"term": {"Carrier": "New Air"}}})
        builder.refresh(os_url)
        got = ids("MATCH (c:Carrier) RETURN *", "Carrier")
        check("a carrier whose flights are gone stays after a refresh", got == set(after), got)
        builder.drop(os_url)
        builder.build(os_url, source)
        got = ids("MATCH (c:Carrier) RETURN *", "Carrier")
        check("... and is gone after a rebuild", got == set(flights), got)
    except Exception as e:  # noqa: BLE001
        body = e.read().decode(errors="replace")[:400] if isinstance(e, urllib.error.HTTPError) else ""
        check("materialized entities", False, f"{type(e).__name__}: {e} {body}")
    finally:
        try:
            drop()
        except Exception as e:  # noqa: BLE001  a failed cleanup must not stop the checks after this one
            check("cleanup", False, f"{type(e).__name__}: {e}")
    return failed


def subtypes_check(fuse, os_url):
    """ROADMAP F47: a type in a pattern matches its subtypes (entityTypes[].parentType). Dragons with a class Animal
    above Dragon and Horse, which has no index and no relationships of its own: each query for Animal must return the
    rows, properties included, of the same query for Dragon plus the one for Horse. A cyclic hierarchy is refused
    (HTTP 400). The registered Dragons ontology is put back. Returns the number of failed checks."""
    print("\nSubtypes: Animal is Dragon and Horse (F47)")
    failed = 0

    def check(title, ok, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}" + (f"\n        {detail}" if detail else ""))

    def rows(query):
        r = run(fuse, query)
        data = _page_data(r) or {}
        return r.get("error"), _freeze(_elements(a) for a in data.get("assignments") or [])

    ontology = http("GET", f"{fuse}/catalog/ontology/Dragons")["data"]
    dragons = [d for d in scan(os_url, "dragon") if d.get("name") and "'" not in d["name"]]
    dragon = dragons[0]["name"]
    people = {p["id"] for p in scan(os_url, "person")}  # most owners in the sample aren't stored
    ids = {d["entityB"]["id"] for d in scan(os_url, "own")
           if d.get("direction") == "out" and d["entityB"].get("type") == "Dragon" and d["entityA"]["id"] in people}
    owned = next(d["name"] for d in dragons if d["id"] in ids)
    with_animal = json.loads(json.dumps(ontology))
    for e in with_animal["entityTypes"]:
        if e["eType"] in ("Dragon", "Horse"):
            e["parentType"] = ["Animal"]
    with_animal["entityTypes"].append({"eType": "Animal", "name": "Animal", "metadata": ["id", "type"], "properties": ["name"]})
    try:
        http("POST", f"{fuse}/catalog/ontology", with_animal)
        for query, types in [
            ("MATCH (a:Animal) RETURN *", ("Dragon", "Horse")),
            ("MATCH (a:Animal) WHERE a.name STARTS WITH 'A' RETURN *", ("Dragon", "Horse")),
            ("MATCH (a) WHERE a:Animal RETURN *", ("Dragon", "Horse")),
            ("MATCH (p:Person)-[o:Own]->(a:Animal) RETURN *", ("Dragon", "Horse")),
            ("MATCH (a:Animal)<-[o:Own]-(p:Person) RETURN *", ("Dragon", "Horse")),
            (f"MATCH (p:Person)-[o:Own]->(a:Animal) WHERE a.name = '{owned}' RETURN *", ("Dragon", "Horse")),
            ("MATCH (a:Animal)-[o:OriginatedIn]->(k:Kingdom) RETURN *", ("Dragon", "Horse")),
            ("MATCH (k:Kingdom)<-[o:OriginatedIn]-(a:Animal) RETURN *", ("Dragon", "Horse")),
            ("MATCH (p:Person)-[o:Own]->(a:Animal)-[i:OriginatedIn]->(k:Kingdom) RETURN *", ("Dragon", "Horse")),
            (f"MATCH (a:Animal)-[f:Fire]->(b:Animal) WHERE a.name = '{dragon}' RETURN *", ("Dragon",)),
            (f"MATCH (a:Animal)-[:Fire*1..2]->(b:Animal) WHERE a.name = '{dragon}' RETURN *", ("Dragon",)),
        ]:
            error, got = rows(query)
            want = Counter()
            for t in types:
                twin_error, twin = rows(query.replace(":Animal", f":{t}"))
                error = error or twin_error
                want += twin
            check(f"{query} is {' + '.join(types)}", not error and got == want and sum(want.values()) > 0,
                  error or f"got {sum(got.values())} rows, expected {sum(want.values())}"
                  + (f"; only got {list((got - want).items())[:1]}; missing {list((want - got).items())[:1]}" if got != want else ""))
        failed += return_projection_check(fuse, queries=[
            ("F47", "MATCH (p:Person)-[o:Own]->(a:Animal) WHERE a.name STARTS WITH 'A' RETURN *")])
        cyclic = json.loads(json.dumps(with_animal))
        next(e for e in cyclic["entityTypes"] if e["eType"] == "Animal")["parentType"] = ["Dragon"]
        http("POST", f"{fuse}/catalog/ontology", cyclic)
        r = run(fuse, "MATCH (d:Dragon) RETURN *")
        check("a cyclic hierarchy is refused", "HTTP 400" in str(r.get("error")) and "cycle" in str(r.get("error")), str(r.get("error")))
    except Exception as e:  # noqa: BLE001
        check("Animal on Dragons", False, f"{type(e).__name__}: {str(e)[:300]}")
    finally:
        http("POST", f"{fuse}/catalog/ontology", ontology)
    return failed


def mapping_check(fuse, os_url):
    """ROADMAP F32.1-F32.2: the mapping assistant (extensions/mapping) suggests a mapping for the OTel span index from
    the index alone; its checks pass the hand-written pair and refuse a broken one; the suggestion is registered through
    the assistant, and the graph it describes answers like the hand-written one (examples/otel). Runs after
    otel_check, which loads otel_spans. Returns the number of failed checks."""
    print("\nMapping assistant: suggest a mapping for otel_spans, check it, register it, query it (F32.1-F32.3)")
    failed = 0
    try:
        plugins = http("GET", f"{fuse}/mapping/plugins")["data"]
        rules = [p["name"] for p in plugins if p["kind"] == "rule"]
        ok = rules[:3] == ["native-layout", "event-index", "link"]
        print(f"  {'PASS' if ok else 'FAIL':5} GET /fuse/mapping/plugins: rules {rules}")
        failed += not ok
        s = http("POST", f"{fuse}/mapping/suggest", {"indices": ["otel_spans"], "ontology": "SuggestedTraces"})["data"]
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  POST /fuse/mapping/suggest: {type(e).__name__}: {str(e)[:300]}")
        return failed + 1
    ents = {e["type"]: e for e in s["indexProvider"]["entities"]}
    rels = {r.get("targetIdField"): r for r in s["indexProvider"]["relations"]}
    span = ents.get("Span", {})
    checks = [
        ("Span: one entity per document, keyed by spanId", span.get("mapping") == "Event" and span.get("idField") == "spanId"),
        ("the parent link: parentSpanId -> Span", "parentSpanId" in rels and rels["parentSpanId"].get("mapping") == "Field"),
        ("Service and Trace: derived", ents.get("Service", {}).get("mapping") == "Derived" and ents.get("Trace", {}).get("mapping") == "Derived"),
        ("kind: offered as an alternative, kept a property", any(a["element"] == "property:Span.kind" for a in s["alternatives"])),
    ]
    for title, ok in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} {title}")
        failed += not ok
    # F32.2: the checks pass the hand-written pair, refuse a broken one, and register the suggestion
    try:
        v = http("POST", f"{fuse}/mapping/validate", {"registered": "OtelTraces"})["data"]
        ok = v["ok"] and v["errors"] == 0
        print(f"  {'PASS' if ok else 'FAIL':5} POST /fuse/mapping/validate the registered OtelTraces: ok={v['ok']} "
              f"errors={v['errors']} warnings={v['warnings']} checks={v['checks']}")
        if not ok:
            print(f"        {[f for f in v['findings'] if f['severity'] == 'ERROR'][:3]}")
        failed += not ok
        # F32.3: the report advises where to start (Span is the largest type) and what a hop back over Of reads
        recs = v.get("recommendations", [])
        start = next((r for r in recs if r["recommender"] == "start-points" and r["element"] == "ontology"), None)
        size = next((r for r in recs if r["recommender"] == "query-size" and r["element"] == "relation:Of"), None)
        sizes = (start or {}).get("facts", {}).get("sizes", {})
        ok = bool(start) and bool(size) and list(sizes)[-1:] == ["Span"] and sizes.get("Span") == 2035 \
            and size["facts"]["withValue"] == 2035
        print(f"  {'PASS' if ok else 'FAIL':5} recommendations: {v.get('recommenders')}; sizes {sizes}")
        for r in recs[:4]:
            print(f"        {r['kind']:6} {r['element']}: {r['advice'][:150]}")
        failed += not ok
        broken =json.loads(json.dumps(s["indexProvider"]))
        next(e for e in broken["entities"] if e["type"] == "Span")["idField"] = "traceId"   # not unique
        try:
            http("POST", f"{fuse}/mapping/register", {"ontology": s["ontology"], "indexProvider": broken})
            refused, why = False, "registered"
        except urllib.error.HTTPError as e:
            body = json.loads(e.read() or b"{}")
            refused = e.code == 409
            why = [f["message"] for f in body.get("data", {}).get("report", {}).get("findings", []) if f["severity"] == "ERROR"][:1]
        print(f"  {'PASS' if refused else 'FAIL':5} POST /fuse/mapping/register refuses a non-unique idField (409): {why}")
        failed += not refused
        reg = http("POST", f"{fuse}/mapping/register", {"ontology": s["ontology"], "indexProvider": s["indexProvider"]})["data"]
        ok = reg["registered"] and reg["initialized"]
        print(f"  {'PASS' if ok else 'FAIL':5} POST /fuse/mapping/register the suggestion: {reg['message']}")
        failed += not ok
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  validate / register: {type(e).__name__}: {str(e)[:300]}")
        failed += 1
    try:
        parent = rels["parentSpanId"]["type"]
        r = run(fuse, f"Match (c:Span)-[p:{parent}]->(s:Span) return *", ontology="SuggestedTraces")
        want = run(fuse, "Match (c:Span)-[p:ChildOf]->(s:Span) return *", ontology="OtelTraces")
        ok = not r.get("error") and r["rels"] == want["rels"] and r["rels"] > 0
        print(f"  {'PASS' if ok else 'FAIL':5} registered as suggested; (c:Span)-[{parent}]->(s:Span) returns what ChildOf does\n"
              f"        got: {r.get('error') or r['rels']}  expected: {want.get('error') or want['rels']}")
        failed += not ok
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  register and query the suggestion: {type(e).__name__}: {str(e)[:300]}")
        failed += 1
    return failed


def _print_plan(fuse, r):
    """the plan the engine chose, e.g. to show that a pattern starts at a derived entity"""
    qid = ((r.get("raw") or {}).get("data") or {}).get("resourceId")
    if qid:
        try:
            req = urllib.request.Request(f"{fuse}/query/{qid}/plan/print", headers={"Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=60) as resp:
                print(f"        plan: {json.loads(resp.read())['data'].splitlines()[-1][:300]}")
        except Exception as e:  # noqa: BLE001
            print(f"        plan: {type(e).__name__}: {e}")


MAPPING_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "mapping")


def mapping_golden_check(fuse, os_url):
    """F32.6: the assistant, given only the indices, reproduces the hand-written mappings of Dragons, flights and
    OTel; finds the links across spans, logs and the service map; maps normalized indices with an array of ids and
    indices with dynamic mappings; every suggestion registers and answers; the checks catch seeded mistakes."""
    print("\nMapping assistant golden tests: the reference examples from their indices alone (F32.6)")
    sys.path.insert(0, MAPPING_DIR)
    import load_samples   # noqa: E402
    failed = 0
    try:
        load_samples.load(os_url, dict(load_samples.shop(), **load_samples.dynamic(), **load_samples.traces(os_url)))
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  loading the samples: {e}")
        return 1

    def suggest(indices, name, **extra):
        return http("POST", f"{fuse}/mapping/suggest", dict({"indices": indices, "ontology": name}, **extra))["data"]

    def shape(s):
        """entity -> mapping/id, and relationship -> (pairs, field), for comparing structure"""
        p = s["indexProvider"]
        ents = {e["type"]: (e.get("mapping") or e.get("partition"), e.get("idField")) for e in p["entities"]}
        pairs = {r["rType"]: sorted(f"{x['eTypeA']}->{x['eTypeB']}" for x in r["ePairs"]) for r in s["ontology"]["relationshipTypes"]}
        rels = {r["type"]: (pairs.get(r["type"]), r.get("targetIdField")) for r in p["relations"]}
        return ents, rels

    def register_and_count(s, name, cypher):
        o, p = json.loads(json.dumps(s["ontology"])), json.loads(json.dumps(s["indexProvider"]))
        o["ont"] = p["ontology"] = name
        http("POST", f"{fuse}/mapping/register", {"ontology": o, "indexProvider": p})
        r = run(fuse, cypher, ontology=name)
        return r.get("error") or r["rows"]

    def check(title, ok, detail=""):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}" + (f"\n        {detail}" if detail and not ok else ""))

    try:
        # OTel: Span by spanId, the parent link, Service and Trace derived (examples/otel)
        hand = json.load(open(os.path.join(OTEL_DIR, "OtelTraces-indexProvider.json")))
        ents, rels = shape(suggest(["otel_spans"], "GoldenOtel"))
        want_fields = sorted(r["targetIdField"] for r in hand["relations"])
        check("OTel: the hand-written entities and link fields", ents.get("Span") == ("Event", "spanId")
              and {e for e, (m, _) in ents.items() if m == "Derived"} == {"Service", "Trace"}
              and sorted(f for _, f in rels.values()) == want_fields, f"{ents} {rels}")

        # flights: Flight by FlightNum, Airport from both airport fields; Carrier once chosen (examples/flights/event)
        hand = json.load(open(os.path.join(EVENT_DIR, "FlightEvents-indexProvider.json")))
        s = suggest(["opensearch_dashboards_sample_data_flights"], "GoldenFlights", choices={"property:Flight.Carrier": "entity"})
        ents, rels = shape(s)
        check("flights: Flight, Airport from both sides, Carrier when chosen; the hand-written link fields",
              ents.get("Flight") == ("Event", "FlightNum") and {"Airport", "Carrier"} <= {e for e, (m, _) in ents.items() if m == "Derived"}
              and sorted(f for _, f in rels.values()) == sorted(r["targetIdField"] for r in hand["relations"]), f"{ents} {rels}")
        rows = register_and_count(s, "GoldenFlights", "MATCH (f:Flight)-[r:OriginAirport]->(a:Airport) WHERE a.id = 'SYD' RETURN *")
        check("flights: registered as suggested, flights from SYD answer", isinstance(rows, int) and rows > 0, rows)

        # Dragons: YANG-DB's own layout, from the loaded indices (the tutorial's Dragons ontology)
        dragons = http("GET", f"{fuse}/catalog/ontology/Dragons")["data"]
        s = suggest(["person", "dragon", "horse", "guild", "kingdom", "own", "know", "memberof", "originatedin", "subjectof",
                     "registeredin", "idx_fire_*", "idx_freeze_*"], "GoldenDragons")
        ents, rels = shape(s)
        check("Dragons: every entity and relationship type of the Dragons ontology, Fire and Freeze by time",
              set(ents) == {e["eType"] for e in dragons["entityTypes"]} and set(rels) == {r["rType"] for r in dragons["relationshipTypes"]}
              and next(r for r in s["indexProvider"]["relations"] if r["type"] == "Fire")["partition"] == "time",
              f"{sorted(ents)} {sorted(rels)}")
        want = run(fuse, "Match (p:Person)-[o:Own]->(d:Dragon) return *")["rows"]
        got = register_and_count(s, "GoldenDragons", "Match (p:Person)-[o:Own]->(d:Dragon) return *")
        check("Dragons: registered as suggested, Own returns what the tutorial's mapping does", got == want, f"{got} vs {want}")

        # several indices: spans, logs and the service map
        s = suggest(["otel_spans", "otel_logs", "otel_service_map"], "GoldenTraces")
        ents, rels = shape(s)
        by_field = defaultdict(set)
        for name, (pairs, field) in rels.items():
            by_field[field].update(pairs or [])
        check("spans + logs + service map: a log's span, its trace and service; the map's destination service",
              {"Log->Span"} <= by_field["spanId"] and {"Log->Trace", "Span->Trace"} <= by_field["traceId"]
              and {"Log->Service", "Span->Service", "ServiceMap->Service"} <= by_field["serviceName"]
              and by_field["destination.domain"] == {"ServiceMap->Service"}, dict(by_field))
        # Q25: one relationship type for every source of a link field, each pair over its own index
        rel = {r["type"]: r for r in s["indexProvider"]["relations"]}
        pairs = {r["rType"]: sorted(x["eTypeA"] for x in r["ePairs"]) for r in s["ontology"]["relationshipTypes"]}
        # spans carry the trace's traceGroup and logs don't, so Trace stays one type per source
        check("spans + logs + service map: one HasService for every source; SpanHasTrace and LogHasTrace",
              pairs.get("HasService") == ["Log", "ServiceMap", "Span"] and pairs.get("SpanHasTrace") == ["Span"]
              and pairs.get("LogHasTrace") == ["Log"]
              and rel["HasService"]["targetIdField"] == "serviceName", {k: v for k, v in pairs.items() if "Has" in k})
        rows = register_and_count(s, "GoldenTraces", "MATCH (a:Span)-[r:SpanHasTrace]->(b:Trace) RETURN *")
        check("spans + logs + service map: Span -> Trace answers for every span", rows == 2035, rows)
        for source, index in (("Span", "otel_spans"), ("Log", "otel_logs"), ("ServiceMap", "otel_service_map")):
            want = http("POST", f"{os_url}/{index}/_count", {"query": {"exists": {"field": "serviceName"}}})["count"]
            got = run(fuse, f"MATCH (a:{source})-[r:HasService]->(b:Service) RETURN *", ontology="GoldenTraces")
            got = got.get("error") or got["rows"]
            check(f"Q25: {source} -> Service over the one HasService: every {index} document with a service ({want})",
                  got == want and want > 0, f"{got} vs {want}")
        want = http("POST", f"{os_url}/otel_logs/_count", {"query": {"term": {"serviceName": "checkoutservice"}}})["count"]
        got = run(fuse, "MATCH (s:Service {id: 'checkoutservice'})<-[r:HasService]-(l:Log) RETURN *", ontology="GoldenTraces")
        got = got.get("error") or got["rows"]
        check(f"Q25: from one service back to its logs only ({want})", got == want and want > 0, f"{got} vs {want}")

        # normalized indices, an array of ids
        s = suggest(["shop_*"], "GoldenShop")
        ents, rels = shape(s)
        check("shop: one entity per index, a key field and an array of ids as relationships",
              ents.get("Order") == ("Event", "orderId") and (["Order->Customer"], "customerId") in rels.values()
              and (["Order->Product"], "productIds") in rels.values(), f"{ents} {rels}")
        want = http("POST", f"{os_url}/shop_orders/_search", {"size": 0, "aggs": {"n": {"value_count": {"field": "productIds"}}}})
        rows = register_and_count(s, "GoldenShop", "MATCH (o:Order)-[r:HasProduct]->(p:Product) RETURN *")
        check("shop: every value of the array is followed", rows == want["aggregations"]["n"]["value"], f"{rows} vs {want['aggregations']['n']['value']}")

        # dynamic mappings: text with keyword sub-fields
        s = suggest(["dyn_*"], "GoldenDynamic")
        ents, rels = shape(s)
        check("no mapping: ids and the link on the keyword sub-fields, the id-like field chosen",
              ents.get("User") == ("Event", "userId.keyword") and (["Event->User"], "userId.keyword") in rels.values(), f"{ents} {rels}")
        rows = register_and_count(s, "GoldenDynamic", "MATCH (e:Event)-[r:HasUser]->(u:User) WHERE u.plan = 'pro' RETURN *")
        want = http("POST", f"{os_url}/dyn_events/_count", {"query": {"terms": {"userId.keyword": [f"u{i}" for i in range(50) if i % 3 == 1]}}})["count"]
        check("no mapping: a hop and an exact filter on a text property", rows == want, f"{rows} vs {want}")

        # seeded mistakes, each caught by validate
        good = suggest(["dyn_*"], "GoldenSeeded")
        def errors(mutate):
            o, p = json.loads(json.dumps(good["ontology"])), json.loads(json.dumps(good["indexProvider"]))
            mutate(o, p)
            v = http("POST", f"{fuse}/mapping/validate", {"ontology": o, "indexProvider": p})["data"]
            return {f["check"] for f in v["findings"] if f["severity"] == "ERROR"}
        ent = lambda p, t: next(e for e in p["entities"] if e["type"] == t)
        rel = lambda p, t: next(r for r in p["relations"] if r["type"] == t)
        seeded = {
            "a text-typed id (userId, not userId.keyword)": (lambda o, p: ent(p, "User").update(idField="userId"), "fields"),
            "a non-unique idField": (lambda o, p: ent(p, "User").update(idField="plan.keyword"), "unique-ids"),
            "a wrong target field": (lambda o, p: rel(p, "HasUser").update(targetIdField="user.keyword"), "fields"),
            "a missing index": (lambda o, p: ent(p, "User")["props"].update(values=["dyn_nobody"]), "indices"),
        }
        for title, (mutate, want_check) in seeded.items():
            got = errors(mutate)
            check(f"seeded mistake caught: {title} ({want_check})", want_check in got, got)
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  golden tests: {type(e).__name__}: {str(e)[:300]}")
        failed += 1
    return failed


OTEL_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "otel")


def otel_check(fuse, os_url):
    """ROADMAP S2: OpenTelemetry spans, as Data Prepper writes them (OpenSearch Dashboards' trace sample, unchanged),
    queried as a graph: (Span)-[ChildOf]->(Span) from parentSpanId, Service and Trace derived from serviceName and
    traceId (examples/otel). Structural questions the service map and the trace view can't ask. Expected numbers come
    from the fixture. Returns the number of failed checks."""
    import collections, gzip
    print("\nOpenTelemetry traces as a graph: OtelTraces over otel_spans (S2)")
    docs = [json.loads(line) for line in gzip.open(os.path.join(OTEL_DIR, "otel-spans-sample.ndjson.gz"), "rt") if line.strip()]
    keyword = ["spanId", "traceId", "parentSpanId", "serviceName", "name", "kind", "traceGroup"]
    mapping = {"dynamic": False, "properties": dict({f: {"type": "keyword"} for f in keyword},
                                                     durationInNanos={"type": "long"}, startTime={"type": "date_nanos"})}
    failed = 0
    try:
        try:
            http("DELETE", f"{os_url}/otel_spans")
        except urllib.error.HTTPError:
            pass
        http("PUT", f"{os_url}/otel_spans", {"mappings": mapping})
        bulk = "".join(json.dumps({"index": {"_index": "otel_spans"}}) + "\n" + json.dumps(d) + "\n" for d in docs)
        r = http("POST", f"{os_url}/_bulk?refresh=true", bulk.encode())
        ok = not r.get("errors")
        print(f"  {'ok  ' if ok else 'FAIL'}  indexed {len(docs)} spans of {len({d['traceId'] for d in docs})} traces, unchanged")
        failed += not ok
        http("POST", f"{fuse}/catalog/ontology", json.load(open(os.path.join(OTEL_DIR, "OtelTraces.json"))))
        http("POST", f"{fuse}/catalog/indexProvider", json.load(open(os.path.join(OTEL_DIR, "OtelTraces-indexProvider.json"))))
        http("GET", f"{fuse}/load/ontology/OtelTraces/init")
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  setup: {type(e).__name__}: {str(e)[:300]}")
        return failed + 1

    span = {d["spanId"]: d for d in docs}
    parent = lambda d: span.get(d.get("parentSpanId"))
    def svc(d, name):
        return d is not None and d["serviceName"] == name
    fraud_calls = [d for d in docs if svc(d, "frauddetectionservice") and svc(parent(d), "checkoutservice")]
    slow = sorted(d["durationInNanos"] for d in fraud_calls)[len(fraud_calls) // 2]
    slow_calls = [d for d in fraud_calls if d["durationInNanos"] > slow]
    two_hop = [(parent(d), d) for d in docs if svc(d, "paymentservice") and parent(d) and svc(parent(parent(d)), "checkoutservice")]
    trace = collections.Counter(d["traceId"] for d in docs if svc(d, "checkoutservice")).most_common(1)[0][0]
    trace_spans = [d for d in docs if d["traceId"] == trace]
    called = {d["serviceName"] for d in docs if svc(parent(d), "checkoutservice")} | {"checkoutservice"}
    calls = [d for d in docs if svc(parent(d), "checkoutservice")]   # one row per call; checkout calls itself too
    in_trace = [d for d in trace_spans if parent(d) is not None and parent(d)["traceId"] == trace]

    checks = [
        ("checkout spans that called fraud detection",
         "Match (c:Span {serviceName: 'checkoutservice'})<-[r:ChildOf]-(f:Span {serviceName: 'frauddetectionservice'}) return *",
         lambda r: r["rels"], len(fraud_calls)),
        (f"... where the fraud call took over {slow} ns",
         f"Match (c:Span {{serviceName: 'checkoutservice'}})<-[r:ChildOf]-(f:Span {{serviceName: 'frauddetectionservice'}}) where f.durationInNanos > {slow} return *",
         lambda r: r["rels"], len(slow_calls)),
        ("two hops: checkout -> any span -> payment",
         "Match (a:Span {serviceName: 'checkoutservice'})<-[r1:ChildOf]-(b:Span)<-[r2:ChildOf]-(c:Span {serviceName: 'paymentservice'}) return *",
         lambda r: r["rels"], len({b["spanId"] for b, _ in two_hop} | {c["spanId"] for _, c in two_hop})),
        ("every span of one trace, starting at the trace",
         f"Match (t:Trace {{id: '{trace}'}})<-[i:In]-(s:Span) return *",
         lambda r: r["ents"].get("Span", 0), len(trace_spans)),
        ("payment spans -> their service",
         "Match (x:Span {serviceName: 'paymentservice'})-[o:Of]->(t:Service) return *",
         lambda r: r["rels"], sum(1 for d in docs if svc(d, "paymentservice"))),
        ("checkout service -> its spans -> their child spans",
         "Match (s:Service {id: 'checkoutservice'})<-[o1:Of]-(p:Span)<-[c:ChildOf]-(x:Span) return *",
         lambda r: r["ents"].get("Span", 0),
         len({d["spanId"] for d in docs if svc(parent(d), "checkoutservice")} | {d["spanId"] for d in docs if svc(d, "checkoutservice") and any(c.get("parentSpanId") == d["spanId"] for c in docs)})),
        ("the services checkout calls, service to service: services, rows (Q24: a row back to checkout is kept)",
         "Match (s:Service {id: 'checkoutservice'})<-[o1:Of]-(p:Span)<-[c:ChildOf]-(x:Span)-[o2:Of]->(t:Service) return *",
         lambda r: (r["ents"].get("Service", 0), r["rows"]), (len(called), len(calls))),
        ("... the first page of 50 rows is full (Q24: it was empty)",
         "Match (s:Service {id: 'checkoutservice'})<-[o1:Of]-(p:Span)<-[c:ChildOf]-(x:Span)-[o2:Of]->(t:Service) return *",
         lambda r: r["rows"], 50, 50),
        ("a trace, its spans, their children, and back to the trace: rows",
         f"Match (s:Trace {{id: '{trace}'}})<-[i1:In]-(p:Span)<-[c:ChildOf]-(x:Span)-[i2:In]->(t:Trace) return *",
         lambda r: r["rows"], len(in_trace)),
        # F34.3: search on span names (a keyword field: search.match is a whole-value term query), expected counts
        # from the fixture, and from OpenSearch itself for the fuzzy form
        ("search.match on a keyword span name: the whole value",
         "MATCH (s:Span) WHERE search.match(s.name, 'HTTP POST') RETURN s",
         lambda r: r["ents"].get("Span", 0), sum(1 for d in docs if d["name"] == "HTTP POST")),
        ("STARTS WITH on a span name",
         "MATCH (s:Span) WHERE s.name STARTS WITH 'oteldemo.CartService' RETURN s",
         lambda r: r["ents"].get("Span", 0), sum(1 for d in docs if d["name"].startswith("oteldemo.CartService"))),
        ("search.fuzzy on a span name (OpenSearch's own answer)",
         "MATCH (s:Span) WHERE search.fuzzy(s.name, 'HGTE') RETURN s",
         lambda r: r["ents"].get("Span", 0),
         http("POST", f"{os_url}/otel_spans/_count", {"query": {"fuzzy": {"name": "HGTE"}}})["count"]),
        ("NOT search.match on a span name",
         "MATCH (s:Span) WHERE NOT search.match(s.name, 'HTTP POST') RETURN s",
         lambda r: r["ents"].get("Span", 0), sum(1 for d in docs if d["name"] != "HTTP POST")),
        ("CONTAINS on the far end of a hop: checkout's calls to GetQuote spans",
         "MATCH (c:Span {serviceName: 'checkoutservice'})<-[r:ChildOf]-(x:Span) WHERE x.name CONTAINS 'GetQuote' RETURN *",
         lambda r: r["rels"], sum(1 for d in docs if svc(parent(d), "checkoutservice") and "GetQuote" in d["name"])),
    ]
    # the Traces page's search queries are the ones checked above
    t = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "otel", "data.js")).read()
    page_q = {q["id"]: q["cypher"] for q in json.loads(t[t.index("window.EXAMPLE = ") + 17:t.rindex(";")])["queries"]}
    checked = {c[1] for c in checks}
    for qid in ("O7", "O8", "O9", "O10", "O11"):
        ok = page_q.get(qid) in checked
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} Traces page {qid} is checked above")
    for title, query, measure, want, *size in checks:
        r = run(fuse, query, ontology="OtelTraces", **({"page_size": size[0]} if size else {}))
        got = r.get("error") or measure(r)
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}\n        {query}\n        got: {got}  expected: {want}")
        if not ok:
            _print_plan(fuse, r)
    # 7.11b + F21: a filter on a derived entity's property (Trace.traceGroup, evaluated in memory) with a RETURN that
    # does not list it: the filter must still run although the property is no longer fetched
    groups = collections.Counter(d["traceGroup"] for d in docs if d.get("traceGroup"))
    if groups:
        group = groups.most_common(1)[0][0].replace("'", "\\'")
        failed += return_projection_check(fuse, ontology="OtelTraces", queries=[
            ("derived", f"Match (s:Span)-[i:In]->(t:Trace) where t.traceGroup = '{group}' return *"),
            ("derived-id", "Match (s:Span)-[o:Of]->(v:Service {id: 'checkoutservice'}) return *")])

    return failed


IMDB_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "imdb")


def imdb_check(fuse, os_url):
    """ROADMAP S3: IMDb as a graph (examples/imdb). A generated stand-in with the shape of IMDb's non-commercial files
    (imdb_fixture.py: made-up names, nothing from IMDb) is read by the real loader (read_subset, reshape, load) and queried:
    co-stars through titles and through the computed CoStar relationship, shortestPath() and [:CoStar*n..m] between
    actors, recurring director and actor pairs, NOT, and search.* on titles and on a relationship's character.
    The queries and their expected answers are examples/imdb/imdb_expected.py's, computed from the raw files with no use of the
    loader, and are the ones the example page shows (docs/examples/imdb/data.js). Returns the number of failed checks."""
    import tempfile
    sys.path.insert(0, IMDB_DIR)
    import imdb_expected, load_imdb, imdb_fixture
    print("\nIMDb as a graph: Imdb over generated stand-in data (S3)")
    directory = imdb_fixture.write(tempfile.mkdtemp(prefix="imdb-e2e-"))
    data = load_imdb.reshape(load_imdb.read_subset(directory, min_votes=0, max_titles=0, episodes=True))
    problems = load_imdb.load(fuse, os_url, data, reset=True)
    print(f"  {'PASS' if not problems else 'FAIL':5} register, init and load Imdb ({problems} problem(s))")
    failed = int(problems > 0)
    g = imdb_expected.Graph(directory)

    def relationships_of(r):
        """the relationship count of the first row (a path)"""
        try:
            row = r["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]["assignments"][0]
        except (KeyError, IndexError, TypeError):
            return None
        return len(row.get("relationships") or [])

    def measure(r, check):
        kind = check[0]
        if kind == "ids":
            return _ids_of(r, check[1])
        if kind == "rels":
            return r["rels"]
        if kind == "rows":
            return r["rows"]
        return (r["rows"], relationships_of(r))      # a path: one row, n relationships; none: no row

    def want_of(check):
        return (1, check[1]) if check[0] == "path" and check[1] is not None else (0, None) if check[0] == "path" else check[-1]

    queries = []
    for c in imdb_expected.cases(g):
        queries.append((f"{c['id']} {c['title']}", c["cypher"], c["check"]))
    hub, by_hops, unreachable = imdb_expected.path_targets(g)
    for hops, target in sorted(by_hops.items()):
        queries.append((f"shortestPath: {hops} hop(s) between {g.name[hub]} and {g.name[target]}",
                        f"MATCH p = shortestPath((a:Person)-[:CoStar*..{imdb_expected.HOP_LIMIT}]-(b:Person)) "
                        f"WHERE a.name = '{imdb_expected.q(g.name[hub])}' AND b.name = '{imdb_expected.q(g.name[target])}' RETURN p", ("path", hops)))
    queries.append((f"shortestPath: no path from {g.name[hub]} to {g.name[unreachable]} (the island)",
                    f"MATCH p = shortestPath((a:Person)-[:CoStar*..{imdb_expected.HOP_LIMIT}]-(b:Person)) "
                    f"WHERE a.name = '{imdb_expected.q(g.name[hub])}' AND b.name = '{imdb_expected.q(g.name[unreachable])}' RETURN p", ("path", None)))
    for title, query, check in queries:
        r = run(fuse, query, ontology="Imdb")
        if r.get("error"):
            got = r["error"]
        else:
            got = measure(r, check)
        want = want_of(check)
        ok = got == want
        failed += not ok
        shown = lambda v: f"{len(v)} ids" if isinstance(v, set) else v
        print(f"  {'PASS' if ok else 'FAIL':5} {title}\n        {query}\n        got: {shown(got)}  expected: {shown(want)}")
        if not ok:
            if isinstance(got, set) and isinstance(want, set):
                print(f"        missing: {sorted(want - got)[:5]}  extra: {sorted(got - want)[:5]}")
            _print_plan(fuse, r)

    # the page shows exactly these queries
    t = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "imdb", "data.js")).read()
    page = json.loads(t[t.index("window.EXAMPLE = ") + 17:t.rindex(";")])
    checked = {c[1] for c in queries}
    for q in page["queries"]:
        ok = q["cypher"] in checked
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} IMDb page {q['id']} is checked above")

    # the page's sample documents are what is stored (every field the page shows, as OpenSearch holds it)
    def same(a, b):
        try:
            return float(a) == float(b)
        except (TypeError, ValueError):
            return a == b
    for kind, items in (("e", page["entities"]), ("r", page["relations"])):
        for x in items:
            doc_id = x["sample"]["id"] + (".out" if kind == "r" else "")
            try:
                stored = http("GET", f"{os_url}/{x['index'][0]}/_doc/{urllib.parse.quote(doc_id)}")["_source"]
            except urllib.error.HTTPError as e:
                stored = {"error": f"HTTP {e.code}"}
            missing = {k: v for k, v in x["sample"].items()
                       if not (same(stored.get(k), v) if not isinstance(v, dict) else
                               all(same((stored.get(k) or {}).get(kk), vv) for kk, vv in v.items()))}
            ok = not missing
            failed += not ok
            print(f"  {'PASS' if ok else 'FAIL':5} page sample {x['type']} {doc_id} is the stored document" + ("" if ok else f"\n        differs: {missing} stored: {str(stored)[:200]}"))
    return failed


def redundant_fields_check(os_url):
    """The loader writes the fields the index provider declares redundant on a relationship (KNOWN_ISSUES Q32): every
    `own` document whose dragon exists carries the dragon's name, and whose person exists the person's name."""
    print("\nRedundant relationship fields (Q32)")
    def scan_all(index, query):
        return http("POST", f"{os_url}/{index}/_search?size=10000", {"query": query})["hits"]["hits"]
    dragons = {h["_id"]: h["_source"].get("name") for h in scan_all("dragon", {"match_all": {}})}
    persons = {h["_id"]: h["_source"].get("name") for h in scan_all("person", {"match_all": {}})}
    docs = [h["_source"] for h in scan_all("own", {"term": {"direction": "out"}})]
    want = got = 0
    for d in docs:
        for side in ("entityA", "entityB"):
            e = d[side]
            names = dragons if e["type"] == "Dragon" else persons if e["type"] == "Person" else None
            if names is not None and e["id"] in names:
                want += 1
                got += e.get("name") == names[e["id"]]
    ok = want > 0 and got == want
    print(f"  {'PASS' if ok else 'FAIL':5} own: {got} of {want} existing ends carry their entity's name")
    return not ok


def hop_properties_check(fuse, os_url):
    """KNOWN_ISSUES Q99: the properties a query returns of both nodes of a hop are those of the node's own document, whichever
    way the hop is written and whichever node is found first, also for properties the relationship holds a copy of."""
    print("\nProperties of both nodes of a hop (Q99)")
    stored = {}
    for entity in ("dragon", "person"):
        hits = http("POST", f"{os_url}/{entity}/_search?size=10000", {"query": {"match_all": {}}})["hits"]["hits"]
        stored[entity.capitalize()] = {h["_id"]: h["_source"] for h in hits}
    failed = 0
    for x, rel, y, px, py in (("Dragon", "Fire", "Dragon", ("name", "color", "power"), ("name", "color", "gender")),
                              ("Person", "Own", "Dragon", ("firstName", "lastName"), ("name", "color")),
                              ("Dragon", "Own", "Person", ("name", "color"), ("firstName", "lastName"))):
        # an undirected hop too, and each end found first
        for hop in ((f"<-[r:{rel}]-",) if y == "Person" else (f"-[r:{rel}]->", f"-[r:{rel}]-")):
            node = "10" if rel == "Fire" else "1"  # one with such relationships, both ways
            for wx, wy in (("", ""), (f" {{id: '{node}'}}", ""), ("", f" {{id: '{node}'}}")):
                q = f"MATCH (x:{x}{wx}){hop}(y:{y}{wy}) RETURN " + ", ".join([f"x.{p}" for p in px] + [f"y.{p}" for p in py])
                status, body = post_cypher(fuse, q, page_size=50)
                nodes, wrong = 0, []
                if status == 201:
                    page = body["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
                    for e in (e for row in page.get("assignments") or [] for e in row["entities"]):
                        doc = stored[e["eType"]].get(e["id"])
                        if doc is None:
                            continue  # a relationship to a node the sample data does not have
                        nodes += 1
                        want = {p: str(doc[p]) for p in (px if e["eTag"] == ["x"] else py) if doc.get(p) is not None}
                        got = {p["pType"]: str(p.get("value")) for p in e.get("properties") or []}
                        if got != want:
                            wrong.append(f"{e['eTag'][0]} {e['id']}: {got}, stored {want}")
                ok = status == 201 and not wrong and nodes > 0
                failed += not ok
                print(f"  {'PASS' if ok else 'FAIL':5} {q}: {nodes} nodes" + ("" if ok else f", status {status}, {wrong[:1]}"))
    return failed


def id_filter_check(fuse, os_url):
    """KNOWN_ISSUES Q90: every filter form on id finds the elements whose stored id matches, compared as text."""
    print("\nFilters on id (Q90)")
    def scan(index, query):
        return http("POST", f"{os_url}/{index}/_search?size=10000", {"query": query})["hits"]["hits"]
    horses = {h["_id"] for h in scan("horse", {"match_all": {}})}
    # some of the sample's relationships name a person or a dragon it does not have
    people, dragons = ({h["_id"] for h in scan(index, {"match_all": {}})} for index in ("person", "dragon"))
    ends = [(h["_source"]["entityA"]["id"], h["_source"]["entityB"]["id"]) for h in scan("own", {"bool": {"filter": [
        {"term": {"direction": "out"}}, {"term": {"entityA.type": "Person"}}, {"term": {"entityB.type": "Dragon"}}]}})]
    owned = {d for p, d in ends if p in people and d in dragons}
    forms = (("{} = '12'", lambda i: i == "12"), ("{} <> '12'", lambda i: i != "12"),
             ("{} IN ['12', '30']", lambda i: i in ("12", "30")), ("NOT {} IN ['12', '30']", lambda i: i not in ("12", "30")),
             ("{} < '2'", lambda i: i < "2"), ("{} <= '2'", lambda i: i <= "2"),
             ("{} > '40'", lambda i: i > "40"), ("{} >= '40'", lambda i: i >= "40"),
             ("{0} >= '12' AND {0} < '30'", lambda i: "12" <= i < "30"),
             ("{0} < '12' OR {0} = '30'", lambda i: i < "12" or i == "30"),
             ("{} STARTS WITH '1'", lambda i: i.startswith("1")), ("NOT {} STARTS WITH '1'", lambda i: not i.startswith("1")),
             ("{} ENDS WITH '2'", lambda i: i.endswith("2")), ("{} CONTAINS '2'", lambda i: "2" in i))
    failed = 0
    def check(q, tag, want):
        nonlocal failed
        status, body = post_cypher(fuse, q, page_size=10000)
        got = None
        if status == 201:
            page = body["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
            got = {str(e["id"]) for row in page.get("assignments") or [] for e in row["entities"] if e["eTag"] == [tag]}
        ok = got == want and len(want) > 0
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {q}: {len(want)} ids" + ("" if ok else f", got {got and len(got)}, status {status}"))
    for where, test in forms:
        check(f"MATCH (h:Horse) WHERE {where.format('h.id')} RETURN h", "h", {i for i in horses if test(i)})
    for where, test in forms[4:]:
        check(f"MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE {where.format('d.id')} RETURN *", "d", {d for d in owned if test(d)})
    # a relationship's stored id field and document id differ, so the engine refuses the filter instead of guessing
    q = "MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE o.id STARTS WITH 'dragon' RETURN *"
    status, body = post_cypher(fuse, q)
    ok = status == 400 and "Unsupported filter on id" in json.dumps(body)
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} {q}: refused" + ("" if ok else f", status {status}, {str(body)[:200]}"))
    return failed


def text_filter_check(fuse, os_url):
    """Text filters (string operators, full-text operators) alone and combined with hops, through Cypher and V1.

    The expected entity ids come from OpenSearch itself: the whole-value operators (CONTAINS, STARTS WITH, ENDS WITH,
    =~, V1 contains/starts with/like) are checked against the property's `keyword` sub-field, case-sensitive as
    openCypher defines them; the full-text operators (match, match_phrase, query_string, fuzzy) against the analysed
    field. A case marked with open issues is expected to fail: it prints XFAIL and doesn't count. When it passes, it
    prints XPASS and counts as a failure, so the fix also removes the marker and closes the issue."""
    print("\nText filters (expected = computed by OpenSearch; XFAIL = an open issue, see KNOWN_ISSUES)")

    def ids(index, query):
        r = http("POST", f"{os_url}/{index}/_search?size=10000&_source=false", {"query": query})
        return {h["_id"] for h in r["hits"]["hits"]}

    def hop(index, ids_a, a_type, b_type, a="entityA", b="entityB"):
        """{(a id, b id)} of the logical edges (their "out" documents) from an `a_type` in ids_a to a `b_type`"""
        if not ids_a:
            return set()
        r = http("POST", f"{os_url}/{index}/_search?size=10000", {"query": {"bool": {"filter": [
            {"terms": {f"{a}.id": sorted(ids_a)}}, {"term": {f"{a}.type": a_type}}, {"term": {f"{b}.type": b_type}},
            {"term": {"direction": "out"}}]}}})
        return {(h["_source"][a]["id"], h["_source"][b]["id"]) for h in r["hits"]["hits"]}

    def wc(field, pattern): return {"wildcard": {field: {"value": pattern}}}
    def nope(q): return {"bool": {"must_not": q}}

    def answer(raw):
        """{type: {ids}} from the rows of a run response (not from the query the response echoes)"""
        out = defaultdict(set)
        try:
            rows = raw["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"].get("assignments") or []
        except (KeyError, IndexError, TypeError):
            rows = []
        for a in rows:
            for e in a.get("entities", []):
                out[e["eType"]].add(e.get("eID") or e.get("id"))
        return out

    def error_of(raw):
        if not isinstance(raw, dict):
            return None
        d = raw.get("data") or {}
        return d.get("errorDescription") or (d.get("cursorResourceInfos") or [{}])[0].get("error")

    def cypher(q):
        r = run(fuse, q)
        return {"error": r["error"]} if "error" in r else {"error": error_of(r["raw"]), "ents": answer(r["raw"])}

    def v1(etype, prop, op, expr):
        q = {"ont": "Dragons", "name": f"text {op}", "elements": [
            {"type": "Start", "eNum": 0, "next": 1},
            {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": etype, "next": 2},
            {"type": "EProp", "eNum": 2, "pType": prop, "con": {"type": "Constraint", "op": op, "expr": expr}}]}
        try:
            raw = http("POST", f"{fuse}/query/v1/run?pageSize=100000", q)
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}"}
        return {"error": error_of(raw), "ents": answer(raw)}

    # truth
    rax = ids("dragon", wc("name.keyword", "*rax*"))
    ted = ids("dragon", {"prefix": {"name.keyword": "Ted"}})
    thrax = ids("dragon", wc("name.keyword", "*thrax"))
    two_words = ids("dragon", {"regexp": {"name.keyword": ".*d Ve.*"}})
    vermi = ids("dragon", wc("name.keyword", "*Vermi*"))
    tenetur_kw = ids("guild", wc("description.keyword", "*tenetur*"))
    n_persons = ids("person", {"prefix": {"name.keyword": "N"}})
    n_own = hop("own", n_persons, "Person", "Dragon")
    n_dragons = {d for _, d in n_own}
    members = hop("memberof", tenetur_kw, "Guild", "Person", a="entityB", b="entityA")      # (guild, person)
    owned = hop("own", {p for _, p in members}, "Person", "Dragon")
    owners = {p for p, _ in owned}
    far = {"Guild": {g for g, p in members if p in owners}, "Person": owners, "Dragon": {d for _, d in owned}}

    def text(field, q): return ids(field.split(".")[0], q)
    all_own = hop("own", ids("person", {"match_all": {}}), "Person", "Dragon")
    raxes = ids("dragon", wc("name.keyword", "*raxes"))
    owned_name = http("GET", f"{os_url}/dragon/_doc/{sorted(d for _, d in all_own)[0]}")["_source"]["name"]
    owned_named = ids("dragon", {"term": {"name.keyword": owned_name}}) & {d for _, d in all_own}
    cases = [
        # (label, run, expected {type: ids}, open issues)
        ("Cypher CONTAINS", lambda: cypher("MATCH (d:Dragon) WHERE d.name CONTAINS 'rax' RETURN d"), {"Dragon": rax}, []),
        ("Cypher CONTAINS, upper-case letters", lambda: cypher("MATCH (d:Dragon) WHERE d.name CONTAINS 'Vermi' RETURN d"),
         {"Dragon": vermi}, []),
        ("Cypher CONTAINS on a sentence field", lambda: cypher("MATCH (g:Guild) WHERE g.description CONTAINS 'tenetur' RETURN g"),
         {"Guild": tenetur_kw}, []),
        ("Cypher STARTS WITH", lambda: cypher("MATCH (d:Dragon) WHERE d.name STARTS WITH 'Ted' RETURN d"), {"Dragon": ted}, []),
        ("Cypher ENDS WITH", lambda: cypher("MATCH (d:Dragon) WHERE d.name ENDS WITH 'thrax' RETURN d"), {"Dragon": thrax}, []),
        ("Cypher =~", lambda: cypher("MATCH (d:Dragon) WHERE d.name =~ 'Ted.*' RETURN d"), {"Dragon": ted}, []),
        ("Cypher =~ across two words", lambda: cypher("MATCH (d:Dragon) WHERE d.name =~ '.*d Ve.*' RETURN d"),
         {"Dragon": two_words}, []),
        ("Cypher =~ is case-sensitive", lambda: cypher("MATCH (d:Dragon) WHERE d.name =~ '.*Vermi.*' RETURN d"),
         {"Dragon": vermi}, []),
        ("STARTS WITH on the start of a hop",
         lambda: cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name STARTS WITH 'N' RETURN *"),
         {"Person": {p for p, _ in n_own}, "Dragon": n_dragons}, []),
        ("text filters on both ends of a hop",
         lambda: cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE p.name STARTS WITH 'N' AND d.name CONTAINS 'rax' RETURN *"),
         {"Person": {p for p, d in n_own if d in rax}, "Dragon": n_dragons & rax}, []),
        ("CONTAINS on the far end of two hops",
         lambda: cypher("MATCH (d:Dragon)<-[o:Own]-(p:Person)-[m:MemberOf]->(g:Guild) WHERE g.description CONTAINS 'tenetur' RETURN *"),
         far, []),
        ("CONTAINS on the target of a hop",
         lambda: cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE d.name CONTAINS 'rax' RETURN *"),
         {"Person": {p for p, d in all_own if d in rax}, "Dragon": {d for _, d in all_own if d in rax}}, []),
        ("ENDS WITH on the target of a hop",
         lambda: cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE d.name ENDS WITH 'raxes' RETURN *"),
         {"Person": {p for p, d in all_own if d in raxes}, "Dragon": {d for _, d in all_own if d in raxes}}, []),
        ("equality on the target of a hop",
         lambda: cypher(f"MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE d.name = '{owned_name}' RETURN *"),
         {"Person": {p for p, d in all_own if d in owned_named}, "Dragon": owned_named}, []),
        ("V1 match", lambda: v1("Guild", "description", "match", "tenetur"),
         {"Guild": text("guild", {"match": {"description": "tenetur"}})}, []),
        ("V1 match, two words (either)", lambda: v1("Guild", "description", "match", "tenetur modi"),
         {"Guild": text("guild", {"match": {"description": "tenetur modi"}})}, []),
        ("V1 match_phrase", lambda: v1("Guild", "description", "match_phrase", "tenetur velit"),
         {"Guild": text("guild", {"match_phrase": {"description": "tenetur velit"}})}, []),
        ("V1 query_string", lambda: v1("Guild", "description", "query_string", "tenetur AND NOT modi"),
         {"Guild": text("guild", {"query_string": {"query": "tenetur AND NOT modi", "default_field": "description"}})}, []),
        ("V1 not match", lambda: v1("Guild", "description", "not match", "tenetur"),
         {"Guild": text("guild", nope({"match": {"description": "tenetur"}}))}, []),
        ("V1 fuzzy eq", lambda: v1("Guild", "description", "fuzzy eq", "teneter"),
         {"Guild": text("guild", {"fuzzy": {"description": "teneter"}})}, []),
        ("V1 like", lambda: v1("Dragon", "name", "like", "*rax*"), {"Dragon": rax}, []),
        ("V1 contains", lambda: v1("Dragon", "name", "contains", "rax"), {"Dragon": rax}, []),
        ("V1 not contains", lambda: v1("Dragon", "name", "not contains", "rax"),
         {"Dragon": ids("dragon", nope(wc("name.keyword", "*rax*")))}, []),
        ("V1 starts with", lambda: v1("Dragon", "name", "starts with", "Ted"), {"Dragon": ted}, []),
        ("V1 not starts with", lambda: v1("Dragon", "name", "not starts with", "Ted"),
         {"Dragon": ids("dragon", nope({"prefix": {"name.keyword": "Ted"}}))}, []),
        # Q33: Cypher dropped every NOT and returned the rows it should have excluded
        ("Cypher NOT CONTAINS", lambda: cypher("MATCH (d:Dragon) WHERE NOT d.name CONTAINS 'rax' RETURN d"),
         {"Dragon": ids("dragon", nope(wc("name.keyword", "*rax*")))}, []),
        ("Cypher NOT STARTS WITH", lambda: cypher("MATCH (d:Dragon) WHERE NOT d.name STARTS WITH 'Ted' RETURN d"),
         {"Dragon": ids("dragon", nope({"prefix": {"name.keyword": "Ted"}}))}, []),
        ("Cypher NOT ENDS WITH", lambda: cypher("MATCH (d:Dragon) WHERE NOT d.name ENDS WITH 'thrax' RETURN d"),
         {"Dragon": ids("dragon", nope(wc("name.keyword", "*thrax")))}, []),
        ("Cypher NOT =", lambda: cypher(f"MATCH (d:Dragon) WHERE NOT d.name = '{owned_name}' RETURN d"),
         {"Dragon": ids("dragon", nope({"term": {"name.keyword": owned_name}}))}, []),
        ("Cypher NOT >", lambda: cypher("MATCH (p:Person) WHERE NOT p.height > 180 RETURN p"),
         {"Person": ids("person", {"range": {"height": {"lte": 180}}})}, []),
        ("Cypher NOT (a OR b)", lambda: cypher("MATCH (d:Dragon) WHERE NOT (d.name CONTAINS 'rax' OR d.name STARTS WITH 'Ted') RETURN d"),
         {"Dragon": ids("dragon", nope(wc("name.keyword", "*rax*"))) - ted}, []),
        ("Cypher NOT on the target of a hop",
         lambda: cypher("MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE NOT d.name CONTAINS 'rax' RETURN *"),
         {"Person": {p for p, d in all_own if d not in rax}, "Dragon": {d for _, d in all_own if d not in rax}}, []),
    ]
    # the search page's use cases (docs/examples/search/data.js), each against its own OpenSearch answer
    def v1_query(q):
        try:
            raw = http("POST", f"{fuse}/query/v1/run?pageSize=100000", q)
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}"}
        return {"error": error_of(raw), "ents": answer(raw)}

    def members_owners(guilds):
        """guild -> members -> dragons they own: {type: ids} of the full two-hop pattern"""
        m = hop("memberof", guilds, "Guild", "Person", a="entityB", b="entityA")
        o = hop("own", {p for _, p in m}, "Person", "Dragon")
        owners_ = {p for p, _ in o}
        return {"Guild": {g for g, p in m if p in owners_}, "Person": owners_, "Dragon": {d for _, d in o}}

    # F34.2: the full-text predicates in Cypher, each against the same OpenSearch query as its V1 operator
    def match(field, q): return {"match": {field: q}}
    def phrase(field, q): return {"match_phrase": {field: q}}
    def qs(field, q): return {"query_string": {"query": q, "default_field": field}}
    tenetur = text("guild", match("description", "tenetur"))
    owned_word = owned_name.split()[0]
    word_dragons = text("dragon", match("name", owned_word)) & {d for _, d in all_own}

    def guild_members(guilds):
        m = hop("memberof", guilds, "Guild", "Person", a="entityB", b="entityA")
        return {"Guild": {g for g, _ in m}, "Person": {p for _, p in m}}
    cases += [
        ("Cypher search.match", lambda: cypher("MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g"),
         {"Guild": tenetur}, []),
        ("Cypher search.match, two words (either)",
         lambda: cypher("MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') RETURN g"),
         {"Guild": text("guild", match("description", "tenetur modi"))}, []),
        ("Cypher search.match_phrase",
         lambda: cypher("MATCH (g:Guild) WHERE search.match_phrase(g.description, 'tenetur velit') RETURN g"),
         {"Guild": text("guild", phrase("description", "tenetur velit"))}, []),
        ("Cypher search.query_string",
         lambda: cypher("MATCH (g:Guild) WHERE search.query_string(g.description, 'tenetur AND NOT modi') RETURN g"),
         {"Guild": text("guild", qs("description", "tenetur AND NOT modi"))}, []),
        ("Cypher search.fuzzy", lambda: cypher("MATCH (g:Guild) WHERE search.fuzzy(g.description, 'teneter') RETURN g"),
         {"Guild": text("guild", {"fuzzy": {"description": "teneter"}})}, []),
        ("Cypher NOT search.match",
         lambda: cypher("MATCH (g:Guild) WHERE NOT search.match(g.description, 'tenetur') RETURN g"),
         {"Guild": text("guild", nope(match("description", "tenetur")))}, []),
        ("Cypher NOT search.match_phrase",
         lambda: cypher("MATCH (g:Guild) WHERE NOT search.match_phrase(g.description, 'tenetur velit') RETURN g"),
         {"Guild": text("guild", nope(phrase("description", "tenetur velit")))}, []),
        ("Cypher NOT search.query_string",
         lambda: cypher("MATCH (g:Guild) WHERE NOT search.query_string(g.description, 'tenetur OR modi') RETURN g"),
         {"Guild": text("guild", nope(qs("description", "tenetur OR modi")))}, []),
        ("Cypher search.match OR search.match_phrase",
         lambda: cypher("MATCH (g:Guild) WHERE search.match(g.description, 'modi') OR search.match_phrase(g.description, 'tenetur velit') RETURN g"),
         {"Guild": text("guild", match("description", "modi")) | text("guild", phrase("description", "tenetur velit"))}, []),
        ("Cypher search.match on the start of a hop",
         lambda: cypher("MATCH (g:Guild)<-[m:MemberOf]-(p:Person) WHERE search.match(g.description, 'tenetur') RETURN *"),
         guild_members(tenetur), []),
        ("Cypher search.match on the target of a hop",
         lambda: cypher(f"MATCH (p:Person)-[o:Own]->(d:Dragon) WHERE search.match(d.name, '{owned_word}') RETURN *"),
         {"Person": {p for p, d in all_own if d in word_dragons}, "Dragon": word_dragons}, []),
        ("Cypher search.match on the far end of two hops",
         lambda: cypher("MATCH (d:Dragon)<-[o:Own]-(p:Person)-[m:MemberOf]->(g:Guild) WHERE search.match(g.description, 'tenetur') RETURN *"),
         members_owners(tenetur), []),
    ]
    g_match = text("guild", {"match": {"description": "tenetur"}})
    g_members = hop("memberof", g_match, "Guild", "Person", a="entityB", b="entityA")
    showalter = text("person", {"fuzzy": {"name": "showalter"}})
    showalter_own = hop("own", showalter, "Person", "Dragon")
    page_truth = {
        "S1": {"Guild": g_match},
        "S2": {"Guild": text("guild", {"match": {"description": "tenetur modi"}})},
        "S3": {"Guild": text("guild", {"match_phrase": {"description": "tenetur velit"}})},
        "S4": {"Guild": text("guild", {"query_string": {"query": "tenetur AND NOT modi", "default_field": "description"}})},
        "S5": {"Person": showalter},
        "S6": {"Guild": text("guild", nope({"match": {"description": "tenetur"}}))},
        "S7": {"Dragon": rax}, "S8": {"Dragon": ted}, "S9": {"Dragon": thrax}, "S10": {"Dragon": two_words},
        "S11": {"Guild": {g for g, _ in g_members}, "Person": {p for _, p in g_members}},
        "S12": members_owners(g_match),
        "S13": members_owners(text("guild", {"match_phrase": {"description": "tenetur velit"}})),
        "S14": {"Person": {p for p, _ in showalter_own}, "Dragon": {d for _, d in showalter_own}},
        "S15": {"Person": {p for p, d in all_own if d in rax}, "Dragon": {d for _, d in all_own if d in rax}},
        "S16": {"Person": {p for p, d in n_own if d in rax}, "Dragon": n_dragons & rax},
        "S17": far,
        # the search tutorial's search + ordinary filter cases (docs/examples/search-tutorial)
        "N1": {"Guild": text("guild", {"bool": {"filter": [match("description", "tenetur"), {"prefix": {"name.keyword": "B"}}]}})},
        "N2": {"Guild": {g for g, p in g_members if p in n_persons}, "Person": {p for _, p in g_members if p in n_persons}},
        # F34.4: the tutorial's top three matches, OpenSearch's own top three (same sort as the engine's: score, then index and id)
        "R1": {"Guild": {h["_id"] for h in http("POST", f"{os_url}/guild/_search?size=3", {
            "query": {"match": {"description": "tenetur modi"}}, "_source": False,
            "sort": [{"_score": "desc"}, {"_index": "asc"}, {"_id": "asc"}]})["hits"]["hits"]}},
    }
    page = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "search", "data.js")
    text_ = open(page).read()
    page_cases = json.loads(text_[text_.index("window.EXAMPLE = ") + len("window.EXAMPLE = "):text_.rindex(";")])["queries"]
    for q in page_cases:
        if q["id"] not in page_truth:
            cases.append((f"search page {q['id']}: no expected answer in doc_queries.py", lambda: {"error": "add it to page_truth"}, {}, []))
            continue
        call = (lambda v=q["v1"]: v1_query(v)) if q.get("v1") else (lambda c=q["cypher"]: cypher(c))
        cases.append((f"search page {q['id']}: {q['title']}", call, page_truth[q["id"]], []))
        if q.get("later"):   # the same case in Cypher (search.* from 0.13), shown on the page next to the V1 form
            cases.append((f"search page {q['id']} in Cypher", lambda c=q["later"]: cypher(c), page_truth[q["id"]], []))

    # other pages that show search cases (the search tutorial; the Dragons page's Search group): each query names its
    # expected answer ("case"), and when that is one of the search page's cases it must be the same query text
    def page_queries(page):
        t = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", page, "data.js")).read()
        return json.loads(t[t.index("window.EXAMPLE = ") + len("window.EXAMPLE = "):t.rindex(";")])["queries"]
    page_cypher = {q["id"]: q.get("cypher") for q in page_cases}
    for page in ("search-tutorial", "dragons"):
        for q in page_queries(page):
            case = q.get("case")
            if page == "dragons" and not case:
                continue
            if case not in page_truth or (case in page_cypher and page_cypher[case] != q["cypher"]):
                cases.append((f"{page} page {q['id']}: no matching expected answer ({case})", lambda: {"error": "fix its case"}, {}, []))
                continue
            cases.append((f"{page} page {q['id']}: {q['title']}", lambda c=q["cypher"]: cypher(c), page_truth[case], []))
    # the tutorial's code blocks show the queries of its data.js as written
    import html as htmllib
    tutorial_html = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "search-tutorial", "index.html")).read()
    for q in page_queries("search-tutorial"):
        shown = re.search(r'<pre class="code nowrap" data-case="%s">(.*?)</pre>' % q["id"], tutorial_html, re.S)
        ok = bool(shown) and htmllib.unescape(shown.group(1)) == q["cypher"]
        cases.append((f"search tutorial {q['id']}: its code block is the query", lambda ok=ok: {"ents": {}} if ok else {"error": "code block differs from data.js"}, {}, []))

    failed = 0
    # Q33: a condition the translator can't express fails the query, instead of being dropped
    for q in ("MATCH (d:Dragon) WHERE NOT d.name =~ 'Ted.*' RETURN d",
              "MATCH (d:Dragon) WHERE text.match(d.name, 'rax') RETURN d",
              "MATCH (d:Dragon) WHERE NOT d:Dragon RETURN d",
              "MATCH (d:Dragon) WHERE search.matches(d.name, 'rax') RETURN d",
              "MATCH (d:Dragon) WHERE search.fuzzy(d.name, 'rax', {fuzziness: 1}) RETURN d",
              # Q119: a value that isn't a literal used to be compared as text
              "MATCH (d:Dragon) WHERE d.name <> $x RETURN d",
              "MATCH (d:Dragon) WHERE NOT d.name IN $names RETURN d",
              "MATCH (d:Dragon {name: toUpper('a')}) RETURN d",
              "MATCH (p:Person)-[r:own]->(d:Dragon) WHERE r.startDate = $x RETURN d",
              "MATCH (p:Person $x) RETURN p",
              "MATCH (d:Dragon) WHERE d.name =~ '[A-T].*' RETURN d"):
        got = cypher(q)
        ok = "is not supported" in str(got.get("error"))
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} refused: {q}\n        got: {str(got.get('error') or got.get('ents'))[:200]}")
    # Q34 / Q35 / 7.11a: RETURN items and clauses the translator can't run fail the query, instead of being ignored
    for q, mention in (("MATCH (d:Dragon) RETURN d LIMIT 1", "LIMIT"),
                       ("MATCH (d:Dragon) RETURN d ORDER BY d.name", "ORDER BY"),
                       ("MATCH (d:Dragon) MATCH (p:Person) RETURN d", "MATCH"),
                       ("MATCH (d:Dragon) WITH d RETURN d", "WITH"),
                       ("MATCH (d:Dragon) RETURN d.name AS dragon", "alias")):
        got = cypher(q)
        ok = "is not supported" in str(got.get("error")) and mention in str(got.get("error"))
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} refused: {q}\n        got: {str(got.get('error') or got.get('ents'))[:200]}")
    # F34.4: the top matches by relevance, in order: the engine's ids must be OpenSearch's own top-k of the same query
    # (equal scores: the same set within each group of equal scores)
    def ordered_ids(raw):
        try:
            rows = raw["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"].get("assignments") or []
        except (KeyError, IndexError, TypeError):
            return None
        return [e.get("eID") or e.get("id") for a in rows for e in a.get("entities", [])]

    def top_matches_ok(cypher_text, index, os_query, k):
        r = run(fuse, cypher_text)
        got = ordered_ids(r["raw"]) if "raw" in r else None
        if got is None:
            return False, f"error: {str(r.get('error') or error_of(r.get('raw')))[-160:]}"
        full = http("POST", f"{os_url}/{index}/_search?size=10000", {
            "query": os_query, "_source": False, "track_scores": True,
            "sort": [{"_score": "desc"}, {"_index": "asc"}, {"_id": "asc"}]})["hits"]["hits"]
        want = full[:k] if k else full
        if len(got) != len(want):
            return False, f"{len(got)} rows, OpenSearch's top {len(want)}"
        pos = 0
        while pos < len(want):
            score = want[pos]["_score"]
            group = [h["_id"] for h in want if h["_score"] == score]
            span = len(group)
            every = {h["_id"] for h in full if h["_score"] == score}   # a tie cut by the limit: any of its members
            chunk = got[pos:pos + span]
            if not (set(chunk) == set(group) or (pos + span >= len(want) and set(chunk) <= every)):
                return False, f"rows {pos}..{pos + span - 1} (score {score}): {chunk} vs {group}"
            pos += span
        return True, f"{len(got)} rows in OpenSearch's order, scores {want[0]['_score']:.3f}..{want[-1]['_score']:.3f}" if want else "0 rows"

    def mt(field, q): return {"match": {field: q}}
    for label, text_, index, osq, k in (
            ("Guild search.match, top 5", "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC LIMIT 5",
             "guild", mt("description", "tenetur"), 5),
            ("Guild search.match two words, top 10", "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') RETURN g ORDER BY search.score(g) DESC LIMIT 10",
             "guild", mt("description", "tenetur modi"), 10),
            ("Guild search.match_phrase, top 3", "MATCH (g:Guild) WHERE search.match_phrase(g.description, 'tenetur velit') RETURN g ORDER BY search.score(g) DESC LIMIT 3",
             "guild", {"match_phrase": {"description": "tenetur velit"}}, 3),
            ("Person search.fuzzy, top 5", "MATCH (p:Person) WHERE search.fuzzy(p.name, 'showalter') RETURN p ORDER BY search.score(p) DESC LIMIT 5",
             "person", {"fuzzy": {"name": "showalter"}}, 5),
            ("Guild search.match and a filter, top 5", "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') AND g.name STARTS WITH 'B' RETURN g ORDER BY search.score(g) DESC LIMIT 5",
             "guild", {"bool": {"must": [mt("description", "tenetur modi")], "filter": [{"prefix": {"name.keyword": "B"}}]}}, 5),
            ("Guild search.match, no LIMIT: every match, best first", "MATCH (g:Guild) WHERE search.match(g.description, 'tenetur modi') RETURN g ORDER BY search.score(g) DESC",
             "guild", mt("description", "tenetur modi"), 0)):
        ok, shown = top_matches_ok(text_, index, osq, k)
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} top matches: {label}\n        {shown}")
    # the neighbours of that form are refused
    for q, mention in (("MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) ASC LIMIT 3", "DESC"),
                       ("MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC SKIP 1", "SKIP"),
                       ("MATCH (g:Guild) WHERE g.name STARTS WITH 'B' RETURN g ORDER BY search.score(g) DESC", "search predicate"),
                       ("MATCH (g:Guild) WHERE search.match(g.description, 'tenetur') RETURN g.name, search.score(g) ORDER BY search.score(g) DESC", "RETURN search.score"),
                       ("MATCH (g:Guild)<-[:MemberOf]-(p:Person) WHERE search.match(g.description, 'tenetur') RETURN g ORDER BY search.score(g) DESC LIMIT 3", "single node")):
        got = cypher(q)
        ok = "is not supported" in str(got.get("error")) or mention in str(got.get("error"))
        ok = ok and mention in str(got.get("error"))
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} refused: {q}\n        got: {str(got.get('error') or got.get('ents'))[:200]}")
    for label, call, want, open_issues in cases:
        got = call()
        if got.get("error"):
            ok, shown = False, f"error: {str(got['error'])[-160:]}"
        else:
            ok = all(got["ents"].get(t, set()) == v for t, v in want.items())
            shown = ", ".join(f"{t}={len(got['ents'].get(t, set()))}" for t in want)
        expected = ", ".join(f"{t}={len(v)}" for t, v in want.items())
        if open_issues:
            verdict_ = f"XPASS (fixed? close {', '.join(open_issues)} and drop the marker)" if ok else f"XFAIL ({', '.join(open_issues)})"
            failed += ok
        else:
            verdict_ = "PASS" if ok else "FAIL"
            failed += not ok
        print(f"  {verdict_:5} {label}\n        got: {shown}  expected: {expected}")
    return failed


def knn_check(fuse, os_url):
    """ROADMAP F16: knn(p.embedding, v, k) in a Cypher pattern finds the starting nodes by OpenSearch k-NN and expands
    from them. A small index of papers (2 shards, so 'k per shard' would show) with 4-dimension vectors; every expected
    answer is OpenSearch's own knn search (size k). Returns the number of failed checks."""
    import math
    print("\nVector similarity in patterns: knn (F16)")
    index, dim = "knn_papers", 4
    topics = ["graphs", "vectors", "search"]
    docs = [{"paperId": f"p{i}", "title": f"paper {i}", "topic": topics[i % 3],
             "embedding": [round(math.cos(i), 4), round(math.sin(i), 4), round((i % 4) / 4, 4), 1.0]} for i in range(24)]
    v = [1.0, 0.1, 0.3, 1.0]
    ontology = {"ont": "KnnPapers",
                "entityTypes": [{"eType": "Paper", "name": "Paper", "metadata": ["id", "type"],
                                 "properties": ["paperId", "title", "topic", "embedding"]},
                                {"eType": "Topic", "name": "Topic", "metadata": ["id", "type"], "properties": []}],
                "relationshipTypes": [{"rType": "About", "name": "About", "directional": True,
                                       "ePairs": [{"eTypeA": "Paper", "eTypeB": "Topic"}],
                                       "metadata": ["id", "type"], "properties": []}],
                "properties": [{"pType": n, "name": n, "type": t} for n, t in
                               [("paperId", "string"), ("title", "string"), ("topic", "string"),
                                ("embedding", f"knn_vector({dim})"), ("id", "string"), ("type", "string")]]}
    provider = {"ontology": "KnnPapers",
                "entities": [{"type": "Paper", "partition": "static", "mapping": "Event", "idField": "paperId",
                              "props": {"values": [index]}},
                             {"type": "Topic", "partition": "static", "mapping": "Derived", "props": {"values": []}}],
                "relations": [{"type": "About", "partition": "static", "mapping": "Field", "targetIdField": "topic",
                               "props": {"values": [index]}}]}
    failed = 0
    try:
        try:
            http("DELETE", f"{os_url}/{index}")
        except urllib.error.HTTPError:
            pass
        http("PUT", f"{os_url}/{index}", {
            "settings": {"index.knn": True, "number_of_shards": 2, "number_of_replicas": 0},
            "mappings": {"dynamic": False, "properties": {
                "paperId": {"type": "keyword"}, "title": {"type": "keyword"}, "topic": {"type": "keyword"},
                "embedding": {"type": "knn_vector", "dimension": dim,
                              "method": {"name": "hnsw", "space_type": "cosinesimil", "engine": "lucene"}}}}})
        bulk = "".join(json.dumps({"index": {"_index": index, "_id": d["paperId"]}}) + "\n" + json.dumps(d) + "\n" for d in docs)
        r = http("POST", f"{os_url}/_bulk?refresh=true", bulk.encode())
        failed += bool(r.get("errors"))
        http("POST", f"{fuse}/catalog/ontology", ontology)
        http("POST", f"{fuse}/catalog/indexProvider", provider)
        http("GET", f"{fuse}/load/ontology/KnnPapers/init")
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  setup: {type(e).__name__}: {str(e)[:300]}")
        return failed + 1

    def nearest(k, flt=None):
        knn = {"vector": v, "k": k}
        if flt: knn["filter"] = flt
        hits = http("POST", f"{os_url}/{index}/_search", {"size": k, "query": {"knn": {"embedding": knn}}})["hits"]["hits"]
        return [h["_source"]["paperId"] for h in hits]

    def paper_ids(r):
        out = []
        def walk(o):
            if isinstance(o, dict):
                if o.get("eType") == "Paper":
                    out.append(o.get("eID") or o.get("id"))
                for x in o.values(): walk(x)
            elif isinstance(o, list):
                for x in o: walk(x)
        walk(r.get("raw"))
        return out

    def post(query, parameters):
        body = {"id": "knn-check", "name": "knn", "query": query, "ontology": "KnnPapers", "parameters": parameters,
                "createCursorRequest": {"cursorType": "forwardPaths", "createPageRequest": {"pageSize": 1000}}}
        try:
            d = http("POST", f"{fuse}/query/cypher", body)
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}: {e.read().decode(errors='replace')[:300]}"}
        return {"raw": d}

    top3, top2 = nearest(3), nearest(2)
    graphs3 = nearest(3, {"term": {"topic": "graphs"}})
    vl = "[" + ", ".join(str(x) for x in v) + "]"
    topics_of = lambda ids: sorted({docs[int(i[1:])]["topic"] for i in ids})
    checks = [
        ("the 3 nearest papers (a list literal)",
         lambda: run(fuse, f"MATCH (p:Paper) WHERE knn(p.embedding, {vl}, 3) RETURN p", ontology="KnnPapers"),
         lambda r: sorted(set(paper_ids(r))), sorted(top3)),
        ("the 3 nearest, then their topics (expansion)",
         lambda: run(fuse, f"MATCH (p:Paper)-[a:About]->(t:Topic) WHERE knn(p.embedding, {vl}, 3) RETURN *", ontology="KnnPapers"),
         lambda r: (sorted(set(paper_ids(r))), r["ents"].get("Topic", 0)), (sorted(top3), len(topics_of(top3)))),
        ("the same with $v sent as a parameter (POST /query/cypher)",
         lambda: post("MATCH (p:Paper)-[a:About]->(t:Topic) WHERE knn(p.embedding, $v, 3) RETURN *", {"v": v}),
         lambda r: sorted(set(paper_ids(r))), sorted(top3)),
        ("the 3 nearest among the 'graphs' papers (knn's filter)",
         lambda: run(fuse, f"MATCH (p:Paper) WHERE knn(p.embedding, {vl}, 3) AND p.topic = 'graphs' RETURN p", ontology="KnnPapers"),
         lambda r: sorted(set(paper_ids(r))), sorted(graphs3)),
        ("ORDER BY search.score(p) DESC LIMIT 2: the 2 nearest, nearest first",
         lambda: run(fuse, f"MATCH (p:Paper) WHERE knn(p.embedding, {vl}, 3) RETURN p ORDER BY search.score(p) DESC LIMIT 2", ontology="KnnPapers"),
         lambda r: list(dict.fromkeys(paper_ids(r))), top2),
        ("NOT knn is refused",
         lambda: run(fuse, f"MATCH (p:Paper) WHERE NOT knn(p.embedding, {vl}, 3) RETURN p", ontology="KnnPapers"),
         lambda r: "HTTP 400" in (r.get("error") or ""), True),
    ]
    for title, query, measure, want in checks:
        r = query()
        got = measure(r) if ("error" not in r or want is True) else r["error"]
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}\n        got: {got}  expected: {want}")
    return failed


def openalex_check(fuse, os_url):
    """ROADMAP S7: the OpenAlex GraphRAG sample (examples/openalex: 200 papers, 384-dim embeddings) is loaded through the
    documented loader, then knn starts a pattern and the pattern expands one and two hops. Expected answers: the papers
    are OpenSearch's own knn search (size k); the authors and institutions come from the sample's CSV files. Returns the
    number of failed checks."""
    print("\nOpenAlex papers for GraphRAG: knn, then authors and institutions (S7)")
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "openalex"))
    import load_openalex
    sample = os.path.join(os.path.dirname(load_openalex.__file__), "sample")
    failed = load_openalex.load(fuse, os_url, sample, reset=True)
    if failed:
        print(f"  FAIL  the loader reported {failed} problem(s)")
        return failed
    k = 5
    top = http("POST", f"{os_url}/paper/_search", {"size": 1, "sort": [{"citedByCount": "desc"}], "_source": ["embedding"]})
    v = top["hits"]["hits"][0]["_source"]["embedding"]
    hits = http("POST", f"{os_url}/paper/_search", {"size": k, "_source": ["id"], "query": {"knn": {"embedding": {"vector": v, "k": k}}}})
    papers = sorted(h["_source"]["id"] for h in hits["hits"]["hits"])
    rows = lambda label: load_openalex.read_csv(os.path.join(sample, label + ".csv.gz"))[1]
    authors = sorted({r[1] for r in rows("authored") if r[3] in papers})
    institutions = sorted({r[3] for r in rows("affiliated_with") if r[1] in authors})

    def ids(r, etype):
        found = set()
        def walk(o):
            if isinstance(o, dict):
                if o.get("eType") == etype:
                    found.add(o.get("id") or o.get("eID"))
                for x in o.values(): walk(x)
            elif isinstance(o, list):
                for x in o: walk(x)
        walk(r.get("raw"))
        return sorted(found)

    def post(query):  # the vector goes in `parameters`: it is too long for the GET url
        body = {"id": "openalex-check", "name": "openalex", "query": query, "ontology": "OpenAlex", "parameters": {"v": v},
                "createCursorRequest": {"cursorType": "forwardPaths", "createPageRequest": {"pageSize": 1000}}}
        try:
            return {"raw": http("POST", f"{fuse}/query/cypher", body)}
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}: {e.read().decode(errors='replace')[:300]}"}

    where = f"WHERE knn(p.embedding, $v, {k}) RETURN *"
    year = http("POST", f"{os_url}/paper/_search", {"size": 1, "sort": [{"citedByCount": "desc"}], "_source": ["year"]})["hits"]["hits"][0]["_source"]["year"]
    in_year = http("POST", f"{os_url}/paper/_search", {"size": k, "_source": ["id"], "query": {"knn": {"embedding": {
        "vector": v, "k": k, "filter": {"term": {"year": year}}}}}})
    papers_in_year = sorted(h["_source"]["id"] for h in in_year["hits"]["hits"])
    # KNOWN_ISSUES Q52: a text condition AND-ed with knn is part of knn's filter (the k nearest among the matches),
    # not applied to the k nearest afterwards; the expected answer is OpenSearch's knn search with the match as filter
    word = "segmentation"
    matching = http("POST", f"{os_url}/paper/_search", {"size": k, "_source": ["id"], "query": {"knn": {"embedding": {
        "vector": v, "k": k, "filter": {"match": {"abstract": word}}}}}})
    papers_matching = sorted(h["_source"]["id"] for h in matching["hits"]["hits"])
    authored_papers = {r[3] for r in rows("authored")}
    checks = [
        (f"the {k} papers nearest the most cited paper (the same as OpenSearch's knn search)",
         f"MATCH (p:Paper) {where}", lambda r: ids(r, "Paper"), papers),
        (f"the {k} nearest among the papers of {year} (a non-text condition is folded into knn's filter)",
         f"MATCH (p:Paper) WHERE knn(p.embedding, $v, {k}) AND p.year = {year} RETURN *", lambda r: ids(r, "Paper"), papers_in_year),
        (f"the {k} nearest among the papers whose abstract matches '{word}' (a text condition is folded into knn's filter, Q52)",
         f"MATCH (p:Paper) WHERE knn(p.embedding, $v, {k}) AND search.match(p.abstract, '{word}') RETURN *",
         lambda r: ids(r, "Paper"), papers_matching),
        ("the same through a hop: the papers reached from their authors are the same (Q52)",
         f"MATCH (a:Author)-[:authored]->(p:Paper) WHERE knn(p.embedding, $v, {k}) AND search.match(p.abstract, '{word}') RETURN *",
         lambda r: ids(r, "Paper"), sorted(p for p in papers_matching if p in authored_papers)),
        ("their authors (one hop, from the authored CSV)",
         f"MATCH (a:Author)-[:authored]->(p:Paper) {where}", lambda r: ids(r, "Author"), authors),
        ("their authors' institutions (two hops, from the affiliated_with CSV)",
         f"MATCH (i:Institution)<-[:affiliated_with]-(a:Author)-[:authored]->(p:Paper) {where}",
         lambda r: ids(r, "Institution"), institutions),
    ]
    for title, query, measure, want in checks:
        r = post(query)
        got = measure(r) if "error" not in r else r["error"]
        ok = got == want
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {title}\n        got: {len(got) if isinstance(got, list) else got} ids  expected: {len(want)} ids")
        if not ok and isinstance(got, list):
            print(f"        missing: {sorted(set(want) - set(got))[:5]}  extra: {sorted(set(got) - set(want))[:5]}")
    return failed


def openalex_subgraph_check(fuse, os_url):
    """F27 + F26 on the OpenAlex sample: the two-hop knn question as a subgraph equals OpenSearch's knn(k=5) plus the
    CSV edges; a small budget (F26) is refused with an error that names it, or truncates and says so. Returns the number
    of failed checks. Run after openalex_check, which loads the sample."""
    import csv, gzip
    from collections import Counter
    sample = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "openalex", "sample")
    q = ("MATCH (i:Institution)<-[:affiliated_with]-(a:Author)-[:authored]->(p:Paper) "
         "WHERE knn(p.embedding, $v, 5) RETURN *")

    def post(budget=None, page=100000):
        cur = {"cursorType": "subgraph", "createPageRequest": {"pageSize": page}}
        if budget: cur["budget"] = budget
        body = {"id": "oa-subgraph", "name": "oa", "query": q, "ontology": "OpenAlex", "parameters": {"v": v},
                "createCursorRequest": cur}
        try:
            return {"raw": http("POST", f"{fuse}/query/cypher", body)}
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}: {e.read().decode(errors='replace')[:1500]}"}

    def csv_rows(name):
        with gzip.open(os.path.join(sample, name + ".csv.gz"), "rt") as f:
            return list(csv.DictReader(f))

    checks = []
    try:
        top = http("POST", f"{os_url}/paper/_search", {"size": 1, "sort": [{"citedByCount": "desc"}],
                                                       "_source": ["embedding", "citedByCount"]})["hits"]["hits"][0]
        v = top["_source"]["embedding"]
        hits = http("POST", f"{os_url}/paper/_search", {"size": 5, "_source": ["id"],
                    "query": {"knn": {"embedding": {"vector": v, "k": 5}}}})["hits"]["hits"]
        papers = {h["_source"]["id"] for h in hits}
        authored = {(r["entityA.id"], r["entityB.id"]) for r in csv_rows("authored") if r["entityB.id"] in papers}
        authors = {a for a, _ in authored}
        affil = {(r["entityA.id"], r["entityB.id"]) for r in csv_rows("affiliated_with") if r["entityA.id"] in authors}
        insts = {i for _, i in affil}
        # the pattern needs an author with an institution: drop authors without one
        with_inst = {a for a, _ in affil}
        authored = {(a, p) for a, p in authored if a in with_inst}
        exp_nodes = {("Paper", p) for _, p in authored} | {("Author", a) for a, _ in authored} | {("Institution", i) for _, i in affil}
        exp_edges = {("authored", a, p) for a, p in authored} | {("affiliated_with", a, i) for a, i in affil}

        r = post()
        if r.get("error"):
            checks.append(("subgraph request", False, r["error"]))
        else:
            page = r["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
            nodes, edges = page.get("nodes") or [], page.get("edges") or []
            got_nodes = {(n["type"], n["id"]) for n in nodes}
            got_edges = {(e["type"], e["source"]["id"], e["target"]["id"]) for e in edges}
            checks += [
                ("resultType subgraph", page.get("resultType") == "subgraph", f"{page.get('resultType')} rows={page.get('rows')}"),
                ("papers = OpenSearch knn k=5", {i for t, i in got_nodes if t == "Paper"} == papers, f"{len([1 for t, _ in got_nodes if t == 'Paper'])} vs {len(papers)}"),
                ("nodes equal expected by type and id", got_nodes == exp_nodes,
                 f"{dict(Counter(t for t, _ in got_nodes))} vs {dict(Counter(t for t, _ in exp_nodes))}; missing={sorted(exp_nodes - got_nodes)[:3]} extra={sorted(got_nodes - exp_nodes)[:3]}"),
                ("edges equal expected (type, start, end)", got_edges == exp_edges,
                 f"{len(got_edges)} vs {len(exp_edges)}; missing={sorted(exp_edges - got_edges)[:3]} extra={sorted(got_edges - exp_edges)[:3]}"),
                ("no node or edge twice", len(got_nodes) == len(nodes) and len(got_edges) == len(edges), f"{len(nodes)} nodes {len(edges)} edges"),
            ]
        f = post({"maxNodes": 10, "onBreach": "fail"})
        checks.append(("maxNodes=10 fail: refused naming budget", "maxNodes=10" in json.dumps(f), str(f)[:200]))
        t = post({"maxNodes": 10, "onBreach": "truncate"})
        flag = []
        def walk(o):
            if isinstance(o, dict):
                if "truncated" in o: flag.append(o["truncated"])
                for x in o.values(): walk(x)
            elif isinstance(o, list):
                for x in o: walk(x)
        walk(t.get("raw"))
        checks.append(("maxNodes=10 truncate: flagged truncated", bool(flag) and bool(flag[0]), f"{flag[:1]} {t.get('error', '')[:100]}"))
    except Exception as e:  # noqa: BLE001
        checks.append(("openalex subgraph", False, f"{type(e).__name__}: {str(e)[:300]}"))
    for name, ok, got in checks:
        print(f"  {'PASS' if ok else 'FAIL':5} subgraph: {name}\n        {str(got)[:300]}")
    return sum(not ok for _, ok, _ in checks)


def run(fuse, query, cursor=None, language="cypher", page_size=100000, ontology="Dragons"):
    """runs a query through GET /query/<language>/run (the query is the <language> parameter); the response holds
    the first page, page_size rows (default: everything)"""
    params = {language: query, "ontology": ontology, "pageSize": str(page_size)}
    if cursor: params["cursorType"] = cursor
    try:
        d = http("GET", f"{fuse}/query/{language}/run?" + urllib.parse.urlencode(params))
    except urllib.error.HTTPError as e:
        body = e.read().decode(errors="replace")
        try:
            body = json.loads(body)["data"]["errorDescription"]
        except (ValueError, KeyError, TypeError):
            pass
        return {"error": f"HTTP {e.code}: {str(body)[:300]}"}
    except Exception as e:  # noqa: BLE001
        return {"error": f"{type(e).__name__}: {e}"}
    ents, rels, errs = defaultdict(set), set(), []
    def walk(o):
        if isinstance(o, dict):
            if "eType" in o: ents[o["eType"]].add(o.get("id") or o.get("eID"))
            if "rType" in o: rels.add(o.get("rID") or o.get("id"))
            for k, v in o.items():
                if k in ("error", "errorDescription") and v: errs.append(str(v)[:200])
                walk(v)
        elif isinstance(o, list):
            for x in o: walk(x)
    walk(d)
    try:
        rows = len(d["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"].get("assignments") or [])
    except (KeyError, IndexError, TypeError):
        rows = None
    return {"ents": {k: len(v) for k, v in ents.items()}, "rels": len(rels), "rows": rows, "errors": errs, "raw": d}


def parallel_queries_check(fuse, threads=8, repeats=3):
    """Q82: requests in parallel get the rows they get alone. An error is not the only sign: a condition could be lost"""
    def answer(query):
        r = run(fuse, query)
        return r.get("error") or r["errors"] or _rows(r)
    queries = [cypher for _, _, cypher, _ in QUERIES]
    alone = [answer(q) for q in queries]
    jobs = list(range(len(queries))) * repeats
    with ThreadPoolExecutor(threads) as pool:
        together = list(pool.map(lambda i: answer(queries[i]), jobs))
    wrong = [(queries[i], got) for i, got in zip(jobs, together) if got is None or got != alone[i]]
    print(f"\nQueries in parallel\n  {'FAIL' if wrong else 'PASS':5} {len(jobs)} requests of {len(queries)} queries in {threads} threads: "
          f"{len(wrong)} with another answer than alone (Q82)")
    for query, got in wrong[:3]:
        print(f"        {query}\n        got: {str(got)[:300]}")
    return bool(wrong)


# --- F2.1 shortestPath() (docs/revival/F2_PATHS.md section 8; lane A's cases) ---------------------------------------

def _bfs(adj, source, limit=6):
    """{node: hops} for every node within limit hops of source"""
    dist, frontier = {source: 0}, [source]
    for hops in range(1, limit + 1):
        nxt = []
        for n in frontier:
            for m in adj.get(n, ()):
                if m not in dist:
                    dist[m] = hops
                    nxt.append(m)
        frontier = nxt
    return dist


def _relationships(os_url, index):
    """(id, from, to) of every relationship stored in an index (pattern), read from its "out" document (one per
    relationship); the id is the engine's relationship id without its type prefix"""
    return [(d["id"], d["entityA"]["id"], d["entityB"]["id"]) for d in scan(os_url, index) if d.get("direction") == "out"]


def _adjacency(rels, undirected=False):
    """{node: [(relationship id, far end)]} for _paths; undirected: each relationship both ways"""
    adj = defaultdict(list)
    for r, a, b in rels:
        adj[a].append((r, b))
        if undirected and a != b:  # a self-loop is one way to walk, not two
            adj[b].append((r, a))
    return adj


def _paths(adj, source, n, m):
    """F2.2's oracle: every walk from source of n..m relationships that uses no relationship twice (Cypher's
    relationship uniqueness: nodes may repeat), as (nodes, relationship ids), both in walk order"""
    found, stack = [], [((source,), ())]
    while stack:
        nodes, used = stack.pop()
        if n <= len(used):
            found.append((nodes, used))
        if len(used) < m:
            stack.extend((nodes + (to,), used + (r,)) for r, to in adj.get(nodes[-1], ()) if r not in used)
    return found


def shortest_path_check(fuse, os_url):
    """shortestPath() against two oracles: a BFS over the stored Know edges, and the engine's own fixed-length chains
    (rung k of (a)-[:Know]-(:Person)-...-(b) returns a row at the BFS length and none below it). The answer is exactly
    one row whose relationship count is that length; no path within n gives 0 rows. Every other * form is refused."""
    print("\nshortestPath() (F2.1; oracle: BFS on stored Know edges + the engine's fixed-length chains)")
    failed = 0
    persons = {d["id"]: d for d in scan(os_url, "person")}
    names = Counter(d.get("name") for d in persons.values())
    unique = {i for i, d in persons.items() if d.get("name") and names[d["name"]] == 1 and "'" not in d["name"]}
    und, out = defaultdict(set), defaultdict(set)
    for _, a, b in _relationships(os_url, "know"):
        if a in persons and b in persons:
            und[a].add(b); und[b].add(a); out[a].add(b)

    def name(i): return persons[i]["name"]
    def where(a, b): return f" WHERE a.name = '{name(a)}' AND b.name = '{name(b)}' "

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    def chain(k, arrow):
        return "MATCH (a:Person)" + "".join(f"{arrow}(:Person)" for _ in range(k - 1)) + f"{arrow}(b:Person)"

    def case(label, a, b, length, n=4, arrow="-[:Know]-", sp_arrow="-[:Know*..{n}]-"):
        """length: the BFS length (None: none within n)"""
        q = f"MATCH p = shortestPath((a:Person){sp_arrow.format(n=n)}(b:Person))" + where(a, b) + "RETURN p"
        r = run(fuse, q)
        rels = None
        if not r.get("error") and not r["errors"] and r["rows"]:
            rels = len(r["raw"]["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]["assignments"][0]
                       .get("relationships", []))
        want_rows = 0 if length is None else 1
        ok = not r.get("error") and not r["errors"] and r["rows"] == want_rows and (length is None or rels == length)
        got = r.get("error") or r["errors"][:1] or f"rows={r['rows']} relationships={rels}"
        check(f"{label}: {name(a)} .. {name(b)}, expected length {length}", ok, f"{q}\n        got: {got}")
        # the engine-side oracle: the fixed chain of k hops has rows only at k = length
        for k in range(1, min(length if length is not None else n, n) + 1):
            c = run(fuse, chain(k, arrow) + where(a, b) + "RETURN *", page_size=1)
            has = bool(c.get("rows"))
            ok = not c.get("error") and not c["errors"] and has == (k == length)
            check(f"  fixed chain k={k} {'has' if k == length else 'has no'} row", ok,
                  c.get("error") or (c["errors"][:1] if c["errors"] else f"rows={c['rows']}"))

    source = next((i for i in sorted(unique, key=lambda x: int(x) if str(x).isdigit() else 0) if und.get(i)), None)
    if source is None:
        print("  FAIL  no Person with Know edges and a unique name")
        return 1
    dist = _bfs(und, source)
    by_len = {}
    for t, h in sorted(dist.items(), key=lambda x: str(x[0])):
        if t in unique and t != source: by_len.setdefault(h, t)
    for length in (1, 2, 3):
        if length in by_len:
            case(f"undirected length {length}", source, by_len[length], length)
    far = max(by_len) if by_len else None
    if far and far >= 2:
        case(f"no path within n={far - 1}", source, by_len[far], None, n=far - 1)
    ddist = _bfs(out, source)
    target = next((t for t, h in sorted(ddist.items(), key=lambda x: -x[1]) if t in unique and 1 <= h <= 4), None)
    if target is not None:
        case("directed ->", source, target, ddist[target], arrow="-[:Know]->", sp_arrow="-[:Know*..{n}]->")

    a, b = source, by_len.get(1, source)
    for label, q, want in [
        ("allShortestPaths", "MATCH allShortestPaths((a:Person)-[:Know*..3]-(b:Person))" + where(a, b) + "RETURN *",
         "allShortestPaths() is not supported"),
        ("unbounded", "MATCH shortestPath((a:Person)-[:Know*]-(b:Person))" + where(a, b) + "RETURN *",
         "shortestPath() needs [:T*..n]"),
        ("over the maximum", "MATCH shortestPath((a:Person)-[:Know*..9]-(b:Person))" + where(a, b) + "RETURN *",
         "is over the engine maximum"),
        ("endpoint rule", f"MATCH shortestPath((a:Person)-[:Know*..3]-(b:Person)) WHERE a.name = '{name(a)}' RETURN *",
         "needs a label and a filter on both ends"),
        ("length(p)", "MATCH p = shortestPath((a:Person)-[:Know*..3]-(b:Person))" + where(a, b) + "RETURN length(p)",
         "is not supported with shortestPath()")]:
        r = run(fuse, q)
        msg = r.get("error") or " ".join(r.get("errors") or [])
        # Q39: a refusal is HTTP 400, not 500
        check(f"refused: {label}", want in msg and msg.startswith("HTTP 4"), f"{q}\n        got: {msg[:200] or 'no error'}")
    # the count cursor would count every path of the shortest length; the error says so and what to use instead
    q = "MATCH p = shortestPath((a:Person)-[:Know*..3]-(b:Person))" + where(a, b) + "RETURN p"
    r = run(fuse, q, "count")
    msg = r.get("error") or " ".join(r.get("errors") or [])
    check("refused: count cursor", msg.startswith("HTTP 4") and "every path of the shortest length" in msg and "paths or csv" in msg,
          f"{q} (cursorType=count)\n        got: {msg[:300] or 'no error'}")
    return failed


# --- F2.2 variable-length relationships [:T*n..m] (docs/revival/F2_2_IMPLEMENTATION_PLAN.md, PR 6) ----------------

def post_cypher(fuse, q, cursor="paths", budget=None, page_size=100000, ontology="Dragons"):
    """(status, body) of POST /query/cypher with a cursor and an optional traversal budget; the body is JSON when it
    parses"""
    req = {"cursorType": cursor, "createPageRequest": {"pageSize": page_size}}
    if budget:
        req["budget"] = budget
    body = {"id": f"varlength-{time.time_ns()}", "name": "varlength", "type": "cypher", "ontology": ontology,
            "query": q, "createCursorRequest": req}
    try:
        return 201, http("POST", f"{fuse}/query/cypher", body)
    except urllib.error.HTTPError as e:
        text = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(text)
        except ValueError:
            return e.code, text
    except Exception as e:  # noqa: BLE001 - a dropped connection fails this case, not the whole run
        return 0, f"{type(e).__name__}: {e}"


def page_of(d):
    """the first page's data of a created query (post_cypher), or {}"""
    try:
        return d["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
    except (KeyError, IndexError, TypeError):
        return {}


def error_of(status, d):
    text = d if isinstance(d, str) else json.dumps(d)
    return f"HTTP {status}: " + text[max(text.find("errorDescription"), 0):][:200]


def _walk(row, start, end):
    """a variable-length row's walk, (nodes, relationship ids) in level order, from the entity tagged start to the one
    tagged end: the levels are the relationships tagged <relTag>_r<i>, the nodes between them <relTag>_n<i>"""
    ents, levels = {}, {}
    for e in row.get("entities") or []:
        for t in e.get("eTag") or [e.get("tag")]:
            ents[t] = e.get("id")
    for r in row.get("relationships") or []:
        level = re.search(r"_r(\d+)$", r.get("rTag") or "")
        if level:
            levels[int(level.group(1))] = (r["rTag"][:level.start()], r["rID"].split(":", 1)[-1])
    k = len(levels)
    if not k or sorted(levels) != list(range(1, k + 1)):
        return None
    tag = levels[1][0]
    nodes = (ents.get(start),) + tuple(ents.get(f"{tag}_n{i}") for i in range(1, k)) + (ents.get(end),)
    return nodes, tuple(levels[i][1] for i in range(1, k + 1))


def variable_length_check(fuse, os_url):
    """Variable-length relationships against an oracle: every walk of n..m relationships over the stored edges that
    uses no relationship twice (_paths). Each case compares the engine's rows with the oracle's paths one for one (a
    row's walk: its nodes and relationships in level order), on the paths, forwardPaths, count, graph and csv cursors,
    across pages, and under each traversal budget with onBreach fail and truncate. The forms and cursors the engine does
    not run are refused (400) by their rule."""
    print("\nVariable-length relationships (F2.2; oracle: the edge-unique walks over the stored edges)")
    failed = 0
    persons = {d["id"]: d for d in scan(os_url, "person")}
    names = Counter(d.get("name") for d in persons.values())
    unique = sorted((i for i, d in persons.items() if d.get("name") and names[d["name"]] == 1 and "'" not in d["name"]),
                    key=lambda x: int(x) if str(x).isdigit() else 0)
    dragons = {d["id"] for d in scan(os_url, "dragon")}
    # relationships whose two ends are stored, as the engine can only answer those
    know = [r for r in _relationships(os_url, "know") if r[1] in persons and r[2] in persons]
    und, out = _adjacency(know, undirected=True), _adjacency(know)
    fire = _adjacency(r for r in _relationships(os_url, "idx_fire_*") if r[1] in dragons and r[2] in dragons)
    owns = defaultdict(list)  # a person's dragons: (Own relationship id, dragon id)
    for r, a, d in _relationships(os_url, "own"):
        if r.startswith("dragon_") and a in persons and d in dragons:  # the own index holds horses too (same ids)
            owns[a].append((r, d))

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    def post(q, cursor="paths", budget=None, page_size=100000):
        return post_cypher(fuse, q, cursor, budget, page_size)

    def cursor_of(d):
        """(query id, cursor id) of a created query, or (None, None)"""
        try:
            return d["data"]["resourceId"], d["data"]["cursorResourceInfos"][0]["resourceId"]
        except (KeyError, IndexError, TypeError):
            return None, None

    def next_page(qid, cid, page_size):
        try:
            return 200, http("GET", f"{fuse}/query/{qid}/cursor/{cid}/nextPageData?pageSize={page_size}")
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode(errors="replace")
        except Exception as e:  # noqa: BLE001
            return 0, f"{type(e).__name__}: {e}"

    def walks(rows, start="a", end="b"):
        return Counter(_walk(row, start, end) for row in rows)

    def compare(want, got):
        """'' when the multisets agree, else what differs (a few of each); an empty oracle proves nothing"""
        if not want:
            return "the oracle has no walk for this case: pick another source"
        if want == got:
            return ""
        missing, extra = list((want - got).elements())[:2], list((got - want).elements())[:2]
        return f"expected {sum(want.values())} got {sum(got.values())}; missing {missing} extra {extra}"

    # the first person with a unique name and a directed walk of two Know relationships, so every form has rows
    source = next((i for i in unique if _paths(out, i, 2, 2)), None)
    if source is None:
        print("  FAIL  no Person with a unique name has a directed walk of two Know relationships")
        return 1
    name = persons[source]["name"]
    where = f" WHERE a.name = '{name}' "

    # rows: each form against the oracle, one row per walk
    deep = f"MATCH (a:Person)-[:Know*1..3]-(b:Person){where}RETURN *"
    deep_paths = Counter(_paths(und, source, 1, 3))
    forms = [
        ("undirected *1..3", deep, deep_paths),
        ("directed *1..2", f"MATCH (a:Person)-[:Know*1..2]->(b:Person){where}RETURN *", Counter(_paths(out, source, 1, 2))),
        ("whole path, RETURN p", f"MATCH p = (a:Person)-[:Know*..2]->(b:Person){where}RETURN p",
         Counter(_paths(out, source, 1, 2)))]
    for label, q, want in forms:
        for cursor in ("paths", "forwardPaths"):
            status, d = post(q, cursor)
            got = walks(page_of(d).get("assignments") or []) if status == 201 else None
            diff = error_of(status, d) if got is None else compare(want, got)
            check(f"variable length {label}, {cursor} cursor: {sum(want.values())} rows, one per walk", not diff,
                  f"{q}\n        {diff or 'rows equal the oracle'}")
    # fixed length, only b returned: one row per walk, holding b alone
    q = f"MATCH (a:Person)-[:Know*2]->(b:Person){where}RETURN b"
    want = Counter(nodes[-1] for nodes, _ in _paths(out, source, 2, 2))
    status, d = post(q)
    rows = page_of(d).get("assignments") or []
    got = Counter(e["id"] for row in rows for e in row.get("entities") or [])
    only_b = all([t for e in row.get("entities") or [] for t in e.get("eTag") or []] == ["b"]
                  and not row.get("relationships") for row in rows)
    diff = error_of(status, d) if status != 201 else compare(want, got) or ("" if only_b else "a row holds more than b")
    check(f"variable length fixed *2, RETURN b: {sum(want.values())} rows of b", not diff, f"{q}\n        {diff or 'rows equal the oracle'}")

    # in the middle of a chain, two types: (a)-[:Own]->(d:Dragon)-[:Fire*1..2]->(e:Dragon)
    def chain_walks(pid):
        return Counter((pid, r, w) for r, d in owns.get(pid, ()) for w in _paths(fire, d, 1, 2))
    sizes = [(sum(chain_walks(p).values()), p) for p in unique if owns.get(p)]
    owner = max(((n, p) for n, p in sizes if 0 < n <= 1000), default=(0, None))[1]
    chain_q = (f"MATCH (a:Person)-[:Own]->(d:Dragon)-[:Fire*1..2]->(e:Dragon) WHERE a.name = '{persons[owner]['name']}' "
               "RETURN *") if owner else None
    chain_want = chain_walks(owner) if owner else Counter()

    def chain_rows(rows):
        def own(row):
            return next((r["rID"].split(":", 1)[-1] for r in row.get("relationships") or []
                         if not re.search(r"_r\d+$", r.get("rTag") or "")), None)
        def a_id(row):
            return next((e["id"] for e in row.get("entities") or [] if "a" in (e.get("eTag") or [])), None)
        return Counter((a_id(row), own(row), _walk(row, "d", "e")) for row in rows)

    if owner is None:
        check("variable length mid-chain", False, "no Person with a unique name owns a dragon with 1..1000 Fire walks")
    else:
        for cursor in ("paths", "forwardPaths"):
            status, d = post(chain_q, cursor)
            diff = error_of(status, d) if status != 201 else compare(chain_want, chain_rows(page_of(d).get("assignments") or []))
            check(f"variable length mid-chain Own -> Fire*1..2, {cursor} cursor: {sum(chain_want.values())} rows",
                  not diff, f"{chain_q}\n        {diff or 'rows equal the oracle'}")

    # the other cursors: count = number of walks (each pattern variable once per walk), graph = the walks' elements,
    # csv = one line per walk
    def elements(want, rels_of, nodes_of):
        nodes = {(t, n) for w in want for t, n in nodes_of(w)}
        return nodes, {r for w in want for r in rels_of(w)}

    cursor_cases = [("undirected *1..3", deep, deep_paths, {"Know": 1, "Person": 2},
                     lambda w: w[1], lambda w: [("Person", n) for n in w[0]])]
    if owner:
        cursor_cases.append(("mid-chain", chain_q, chain_want, {"Own": 1, "Fire": 1, "Person": 1, "Dragon": 2},
                             lambda w: (w[1],) + w[2][1], lambda w: [("Person", w[0])] + [("Dragon", n) for n in w[2][0]]))
    for label, q, want, per_walk, rels_of, nodes_of in cursor_cases:
        total = sum(want.values())
        status, d = post(q, "count")
        counts = {k: v for row in page_of(d).get("assignments") or [] for k, v in row.items() if k != "id"}
        expected = {k: n * total for k, n in per_walk.items()}
        check(f"variable length {label}, count cursor: {expected}", status == 201 and counts == expected,
              f"{q}\n        got: {counts if status == 201 else error_of(status, d)}")
        status, d = post(q, "graph")
        graph = (page_of(d).get("assignments") or [{}])[0] if status == 201 else {}
        got_nodes = {(e["eType"], e["id"]) for e in graph.get("entities") or []}
        got_rels = {r["rID"].split(":", 1)[-1] for r in graph.get("relationships") or []}
        want_nodes, want_rels = elements(want, rels_of, nodes_of)
        ok = status == 201 and got_nodes == want_nodes and got_rels == want_rels
        check(f"variable length {label}, graph cursor: the walks' {len(want_nodes)} nodes and {len(want_rels)} relationships",
              ok, f"{q}\n        got: " + (f"{len(got_nodes)} nodes, {len(got_rels)} relationships" if status == 201 else error_of(status, d)))
        status, d = post(q, "csv")
        lines = page_of(d).get("csvLines") if status == 201 else None
        check(f"variable length {label}, csv cursor: {total} lines", lines is not None and len(lines) == total,
              f"{q}\n        got: {len(lines) if lines is not None else error_of(status, d)}")

    # paging: one cursor read in pages of 100. The paths, forwardPaths and csv pages hold every walk once; the count
    # cursor counts every walk on its first page; the graph cursor answers the graph so far, which grows to the walks'
    # elements. Under maxPaths the count adds up over the pages: truncate gives the walks one page gives, each page
    # flagged; fail is refused on the first page (the first page reads a whole level)
    def pages(cursor, budget=None, most=40):
        """(status, [page data]) of one cursor read in pages of 100 until a page is empty, an error, or `most` pages"""
        status, d = post(deep, cursor, budget, page_size=100)
        if status != 201:
            return status, [d]
        got, (qid, cid) = [page_of(d)], cursor_of(d)
        while qid and len(got) < most and (got[-1].get("assignments") or got[-1].get("csvLines")):
            status, page = next_page(qid, cid, 100)
            if status != 200:
                return status, got + [page]
            got.append(page.get("data") or {})
            if cursor == "graph" and graph_size(got[-1]) == graph_size(got[-2]):
                break  # each graph page is the graph so far: it stopped growing
        return 201, got

    def graph_size(page):
        return len((page.get("assignments") or [{}])[0].get("relationships") or [])

    def lines(got):
        return sum(len(p.get("csvLines") or []) for p in got)

    total, (want_nodes, want_rels) = sum(deep_paths.values()), elements(deep_paths, cursor_cases[0][4], cursor_cases[0][5])
    capped = {"maxPaths": 300, "onBreach": "truncate"}
    _, one = post(deep, budget=capped)
    one = walks(page_of(one).get("assignments") or [])
    for cursor in ("paths", "forwardPaths", "csv", "count", "graph"):
        status, got = pages(cursor)
        if status != 201:
            ok, shown = False, error_of(status, got[-1])
        elif cursor in ("paths", "forwardPaths"):
            diff = compare(deep_paths, walks([r for p in got for r in p.get("assignments") or []]))
            ok, shown = not diff and len(got) > 2, diff or f"{len(got)} pages, rows equal the oracle"
        elif cursor == "csv":
            ok, shown = lines(got) == total and len(got) > 2, f"{len(got)} pages, {lines(got)} lines"
        elif cursor == "count":
            counts = [(p.get("assignments") or [{}])[0].get("Know") for p in got[:2]]
            ok, shown = counts == [total, None], f"Know on the first two pages: {counts}"
        else:
            sizes = [graph_size(p) for p in got]
            last = (got[-1].get("assignments") or [{}])[0]
            ok = (sizes == sorted(sizes) and sizes[0] < len(want_rels)
                  and {(e["eType"], e["id"]) for e in last.get("entities") or []} == want_nodes
                  and {r["rID"].split(":", 1)[-1] for r in last.get("relationships") or []} == want_rels)
            shown = f"relationships per page {sizes[:3]}..{sizes[-1:]}, the walks have {len(want_rels)}"
        check(f"variable length paging, {cursor} cursor, pages of 100", ok, shown)
        if cursor in ("paths", "forwardPaths", "csv"):
            status, got = pages(cursor, capped)
            flags = [(p.get("truncated") or {}).get("budget") for p in got]
            if cursor == "csv":
                n, part = lines(got), True
            else:
                paged = walks([r for p in got for r in p.get("assignments") or []])
                n, part = sum(paged.values()), not (paged - deep_paths)  # real walks, none twice
            # the walks kept depend on the search order, so they are compared with the oracle, not with another call
            check(f"variable length paging, {cursor} cursor, maxPaths=300 truncate: part of the walks, each page flagged",
                  status == 201 and part and 0 < n < total and set(flags) == {"maxPaths"},
                  f"{len(got)} pages, {n} walks (one page: {sum(one.values())}), flags {sorted(set(map(str, flags)))}")
        status, got = pages(cursor, {"maxPaths": 300})
        check(f"variable length paging, {cursor} cursor, maxPaths=300 fail: 422 on the first page",
              status == 422 and len(got) == 1 and "maxPaths=300" in json.dumps(got[-1]), error_of(status, got[-1]) if status != 201 else "HTTP 201")

    # budgets on the deep query: fail refuses (422) naming the budget and the hop, truncate answers part of the
    # walks and says which budget ran out; the same on every cursor that runs. 50 is below each count the deep query
    # reaches (nodes read, the hop's frontier over its levels, the walks of its widest level)
    for budget in ("maxNodes", "maxFrontier", "maxPaths"):
        for cursor in ("paths", "forwardPaths", "graph", "count", "csv"):
            status, d = post(deep, cursor, {budget: 50})
            text = d if isinstance(d, str) else json.dumps(d)
            check(f"variable length {budget}=50, onBreach fail, {cursor} cursor: 422 naming the budget and the hop",
                  status == 422 and f"{budget}=50 at hop 'a<-->b'" in text, error_of(status, d) if status != 201 else "HTTP 201")
            status, d = post(deep, cursor, {budget: 50, "onBreach": "truncate"})
            pg = page_of(d)
            flag = pg.get("truncated")
            rows = pg.get("assignments") or []
            if cursor in ("paths", "forwardPaths"):
                got = walks(rows)
                part = not (got - deep_paths) and 0 < sum(got.values()) < sum(deep_paths.values())
            elif cursor == "count":
                n = (rows[0] if rows else {}).get("Know", 0)
                part = 0 < n < sum(deep_paths.values())
            elif cursor == "graph":
                got_rels = {r["rID"].split(":", 1)[-1] for r in (rows[0] if rows else {}).get("relationships") or []}
                part = got_rels and got_rels < {r for w in deep_paths for r in w[1]}
            else:
                part = 0 < len(pg.get("csvLines") or []) < sum(deep_paths.values())
            check(f"variable length {budget}=50, onBreach truncate, {cursor} cursor: part of the walks, flagged",
                  status == 201 and (flag or {}).get("budget") == budget and bool(part),
                  f"HTTP {status} truncated={flag}" if status == 201 else error_of(status, d))
    # refused: the forms the engine does not run, and the cursors not built on the paths cursor
    b = next((n for _, n in out.get(source, ())), source)
    both = where + f"AND b.name = '{persons.get(b, {}).get('name', '')}' "
    for label, q, cursor, want in [
        ("* with no upper bound", "MATCH (a:Person)-[:Know*]-(b:Person)" + both + "RETURN *", None,
         "Variable-length relationships need an upper bound"),
        ("* over its maximum", "MATCH (a:Person)-[:Know*1..9]-(b:Person)" + both + "RETURN *", None,
         "is over the engine maximum 5 (query.variableLength.maxHops)"),
        ("* of length 0", "MATCH (a:Person)-[:Know*0..2]-(b:Person)" + both + "RETURN *", None, "Zero-length relationships"),
        ("* untyped", "MATCH (a:Person)-[*1..2]-(b:Person)" + both + "RETURN *", None, "need exactly one relationship type"),
        ("* unanchored", "MATCH (a:Person)-[:Know*1..2]-(b:Person) RETURN *", None,
         "need a label and a filter on at least one node")] + [
        (f"{c} cursor", deep, c, f"the {c} cursor is not supported with variable-length relationships")
            for c in ("projection", "subgraph", "neighbourhood")]:
        r = run(fuse, q, cursor)
        msg = r.get("error") or " ".join(r.get("errors") or [])
        check(f"variable length refused: {label}", want in msg and msg.startswith("HTTP 400"),
              f"{q}{f' (cursorType={cursor})' if cursor else ''}\n        got: {msg[:200] or 'no error'}")
    return failed


# --- S5 fraud: transfers with planted fraud (examples/fraud) -----------------------------------------------------

FRAUD_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "fraud")


def fraud_check(fuse, os_url):
    """ROADMAP S5: synthetic transfers with planted fraud (examples/fraud), the first heavy user of variable-length
    paths. Generates the data (fixed seed), loads it as the Fraud ontology, and runs every query of the fraud page
    (fraud_queries.QUERIES) against its oracle, computed from the same generated rows: fixed patterns as distinct ids
    per type and distinct relationships, variable-length ones row for row (each path's transfers in walk order). Then
    the traversal budgets on the payment hub: a request's maxPaths refuses (422) or truncates (flagged), the engine's
    default maxPaths refuses a walk in either direction that passes it, and a length over query.variableLength.maxHops
    is refused (400). Returns the number of failed checks."""
    sys.path.insert(0, FRAUD_DIR)
    import fraud_data, fraud_queries as fq, load_fraud
    print("\nFraud: transfers with planted rings, chains, mules and a hub (S5; oracle: the generated rows)")
    failed = 0

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    data = fraud_data.generate()
    g = fq.Graph(data)
    try:
        problems = load_fraud.load(fuse, os_url, data, reset=True)
    except Exception as e:  # noqa: BLE001
        problems = f"{type(e).__name__}: {str(e)[:300]}"
    check("load the generated data (Fraud ontology, CSV loader)", not problems, f"problems: {problems}")
    if problems:
        return failed

    t = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "fraud", "data.js")).read()
    page = [(q["id"], q["cypher"]) for q in json.loads(t[t.index("window.EXAMPLE = ") + 17:t.rindex(";")])["queries"]]
    check("the fraud page's queries are the ones checked here", page == [(q[0], q[3]) for q in fq.QUERIES],
          f"page: {[qid for qid, _ in page]}")

    def rows_of(q, budget=None, cursor="paths"):
        status, d = post_cypher(fuse, q, cursor, budget, ontology="Fraud")
        return status, d, page_of(d) if status == 201 else {}

    def walks(rows, qid):
        got = Counter()
        for row in rows:
            *fixed, walk = fq.walk_of_row(row)
            got[tuple(fixed) + (g.canonical(walk, *fq.WALK_ENDS[qid]),)] += 1
        return got

    def diff(want, got):
        if want == got:
            return ""
        return (f"expected {sum(want.values())} got {sum(got.values())}; missing {list((want - got).elements())[:2]} "
                f"extra {list((got - want).elements())[:2]}")

    answers = fq.expected(g)
    for qid, _, title, cypher, kind, _ in fq.QUERIES:
        want = answers[qid]
        if kind == "distinct":
            r = run(fuse, cypher, ontology="Fraud")
            got = r.get("error") or {"ents": r["ents"], "rels": r["rels"]}
            check(f"{qid} {title}: {fq.shown(want)}", got == want, f"{cypher}\n        got: {got}")
        else:
            status, d, pg = rows_of(cypher)
            shown = error_of(status, d) if status != 201 else diff(want, walks(pg.get("assignments") or [], qid))
            check(f"{qid} {title}: {fq.shown(want)}, one row per path", status == 201 and not shown,
                  f"{cypher}\n        {shown or 'rows equal the oracle'}")

    # budgets on the hub. F11's walks per level: the request's maxPaths is over the first level and under the second
    hub_q = next(q[3] for q in fq.QUERIES if q[0] == "F11")
    hub_walks, levels = answers["F11"], g.level_sizes(fraud_data.PLANTED["hub"], 2)
    total = sum(hub_walks.values())
    status, d, pg = rows_of(hub_q, cursor="count")
    counts = {k: v for row in pg.get("assignments") or [] for k, v in row.items() if k != "id"}
    check(f"F11 count cursor: every path counted, {{'Transfer': {total}, 'Account': {2 * total}}}",
          counts == {"Transfer": total, "Account": 2 * total}, counts if status == 201 else error_of(status, d))
    low = fq.LOW_PATHS
    check(f"the hub's walks per level {levels} put maxPaths={low} between the first and the second",
          levels[0] <= low < levels[1], levels)
    status, d, _ = rows_of(hub_q, {"maxPaths": low})
    check(f"F11 with maxPaths={low}, onBreach fail: 422 naming the budget",
          status == 422 and f"maxPaths={low}" in json.dumps(d), error_of(status, d) if status != 201 else "HTTP 201")
    status, d, pg = rows_of(hub_q, {"maxPaths": low, "onBreach": "truncate"})
    part = walks(pg.get("assignments") or [], "F11")
    flag = (pg.get("truncated") or {}).get("budget")
    check(f"F11 with maxPaths={low}, onBreach truncate: part of the paths, flagged maxPaths",
          status == 201 and flag == "maxPaths" and 0 < sum(part.values()) < total and not (part - hub_walks),
          f"HTTP {status}, truncated={flag}, {sum(part.values())} of {total} paths" if status == 201 else error_of(status, d))
    deep = fq.undirected_level_sizes(g, fraud_data.PLANTED["hub"], 3)
    status, d, _ = rows_of(fq.HUB_DEEP)
    check(f"either direction, 1..3 transfers from the hub (walks per level {deep}): the engine's default "
          f"maxPaths={fq.MAX_PATHS} refuses it, 422",
          deep[-1] > fq.MAX_PATHS and status == 422 and f"maxPaths={fq.MAX_PATHS}" in json.dumps(d),
          f"{fq.HUB_DEEP}\n        " + (error_of(status, d) if status != 201 else "HTTP 201"))
    r = run(fuse, fq.TOO_DEEP, ontology="Fraud")
    msg = r.get("error") or " ".join(r.get("errors") or [])
    check(f"a length over the engine maximum {fq.MAX_HOPS}: 400", msg.startswith("HTTP 400")
          and f"is over the engine maximum {fq.MAX_HOPS} (query.variableLength.maxHops)" in msg,
          f"{fq.TOO_DEEP}\n        got: {msg[:200] or 'no error'}")
    return failed


# --- S6 ICIJ Offshore Leaks: a generated stand-in (examples/icij) ---------------------------------------------------

ICIJ_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "icij")


def icij_check(fuse, os_url):
    """ROADMAP S6: the Offshore Leaks showcase on a generated stand-in (examples/icij; the real ICIJ data is not in the
    repository). Generates the data (fixed seed), loads it as the Offshore ontology, and runs every query of the page
    (icij_queries.QUERIES) against its oracle, computed from the same generated rows: fixed patterns and the fuzzy start
    as distinct ids per type and distinct relationships, variable-length ones row for row (each path's links in walk
    order). Then the traversal budgets on the nominee company: a request's maxPaths refuses (422) or truncates
    (flagged), the engine's default maxPaths refuses a walk that passes it, and a length over
    query.variableLength.maxHops is refused (400). Returns the number of failed checks."""
    sys.path.insert(0, ICIJ_DIR)
    import icij_data, icij_queries as iq, load_icij
    print("\nOffshore Leaks: a generated stand-in with planted structures (S6; oracle: the generated rows)")
    failed = 0

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    data = icij_data.generate()
    g = iq.Graph(data)
    try:
        problems = load_icij.load(fuse, os_url, data, reset=True)
    except Exception as e:  # noqa: BLE001
        problems = f"{type(e).__name__}: {str(e)[:300]}"
    check("load the generated data (Offshore ontology, CSV loader)", not problems, f"problems: {problems}")
    if problems:
        return failed

    t = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "examples", "icij", "data.js")).read()
    page = [(q["id"], q["cypher"]) for q in json.loads(t[t.index("window.EXAMPLE = ") + 17:t.rindex(";")])["queries"]]
    check("the Offshore Leaks page's queries are the ones checked here", page == [(q[0], q[3]) for q in iq.QUERIES],
          f"page: {[qid for qid, _ in page]}")

    def rows_of(q, budget=None, cursor="paths"):
        status, d = post_cypher(fuse, q, cursor, budget, ontology="Offshore")
        return status, d, page_of(d) if status == 201 else {}

    def walks(rows):
        got = Counter()
        for row in rows:
            *fixed, walk = iq.walk_of_row(row)
            got[tuple(fixed) + (walk,)] += 1
        return got

    def diff(want, got):
        if want == got:
            return ""
        return (f"expected {sum(want.values())} got {sum(got.values())}; missing {list((want - got).elements())[:2]} "
                f"extra {list((got - want).elements())[:2]}")

    answers = iq.expected(g)
    for qid, _, title, cypher, kind, _ in iq.QUERIES:
        want = answers[qid]
        if kind == "distinct":
            r = run(fuse, cypher, ontology="Offshore")
            got = r.get("error") or {"ents": r["ents"], "rels": r["rels"]}
            check(f"{qid} {title}: {iq.shown(want)}", got == want, f"{cypher}\n        got: {got}")
        else:
            status, d, pg = rows_of(cypher)
            shown = error_of(status, d) if status != 201 else diff(want, walks(pg.get("assignments") or []))
            check(f"{qid} {title}: {iq.shown(want)}, one row per path", status == 201 and not shown,
                  f"{cypher}\n        {shown or 'rows equal the oracle'}")

    # budgets on the nominee company. S12's walks per level: the request's maxPaths is over the first level and under the second
    hub_q = next(q[3] for q in iq.QUERIES if q[0] == "S12")
    hub_walks, levels = answers["S12"], g.level_sizes(icij_data.PLANTED["hub"], "SameCompanyAs", 2)
    total = sum(hub_walks.values())
    status, d, pg = rows_of(hub_q, cursor="count")
    counts = {k: v for row in pg.get("assignments") or [] for k, v in row.items() if k != "id"}
    check(f"S12 count cursor: every path counted, {{'SameCompanyAs': {total}, 'Entity': {2 * total}}}",
          counts == {"SameCompanyAs": total, "Entity": 2 * total}, counts if status == 201 else error_of(status, d))
    low = iq.LOW_PATHS
    check(f"the hub's walks per level {levels} put maxPaths={low} between the first and the second",
          levels[0] <= low < levels[1], levels)
    status, d, _ = rows_of(hub_q, {"maxPaths": low})
    check(f"S12 with maxPaths={low}, onBreach fail: 422 naming the budget",
          status == 422 and f"maxPaths={low}" in json.dumps(d), error_of(status, d) if status != 201 else "HTTP 201")
    status, d, pg = rows_of(hub_q, {"maxPaths": low, "onBreach": "truncate"})
    part = walks(pg.get("assignments") or [])
    flag = (pg.get("truncated") or {}).get("budget")
    check(f"S12 with maxPaths={low}, onBreach truncate: part of the paths, flagged maxPaths",
          status == 201 and flag == "maxPaths" and 0 < sum(part.values()) < total and not (part - hub_walks),
          f"HTTP {status}, truncated={flag}, {sum(part.values())} of {total} paths" if status == 201 else error_of(status, d))
    deep = g.level_sizes(icij_data.PLANTED["hub"], "SameCompanyAs", iq.HUB_DEEP_HOPS)
    status, d, _ = rows_of(iq.HUB_DEEP)
    check(f"1..{iq.HUB_DEEP_HOPS} links either way from the hub (walks per level {deep}): the engine's default "
          f"maxPaths={iq.MAX_PATHS} refuses it, 422",
          deep[-1] > iq.MAX_PATHS and status == 422 and f"maxPaths={iq.MAX_PATHS}" in json.dumps(d),
          f"{iq.HUB_DEEP}\n        " + (error_of(status, d) if status != 201 else "HTTP 201"))
    r = run(fuse, iq.TOO_DEEP, ontology="Offshore")
    msg = r.get("error") or " ".join(r.get("errors") or [])
    check(f"a length over the engine maximum {iq.MAX_HOPS}: 400", msg.startswith("HTTP 400")
          and f"is over the engine maximum {iq.MAX_HOPS} (query.variableLength.maxHops)" in msg,
          f"{iq.TOO_DEEP}\n        got: {msg[:200] or 'no error'}")
    return failed


# --- F3 ?profile=true (docs/revival/F3_PROFILE.md; lane A's check) --------------------------------------------------

def profile_check(fuse, os_url):
    """?profile=true: the rows equal those without it, the profile has the shape of docs/spec/profile.schema.json,
    totals = steps + planner + unattributed, and the shard-level search ops OpenSearch counted (/_stats) are at least
    the search and count requests the profile says it sent. Also on nextPageData."""
    print("\nQuery profile (F3: ?profile=true)")
    failed = 0
    kinds = {"search", "scroll", "clearScroll", "msearch", "count", "pit"}
    step_fields = ["step", "asg", "planOp", "requests", "hits", "totalHits", "ms", "opensearchMs", "estimate", "actual", "ratio"]

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    def shape(pr, call):
        """the schema's rules, by hand (the suite is standard library only); [] when it conforms"""
        bad = [k for k in ("version", "call", "queryId", "executeMs", "steps", "unattributed", "totals") if k not in pr]
        bad += [] if pr.get("version") == 1 and pr.get("call") == call else ["version/call"]
        parts = [pr.get("unattributed", {})] + ([pr["planner"]] if "planner" in pr else [])
        for st in pr.get("steps", []):
            bad += [f"step.{k}" for k in step_fields if k not in st]
            parts.append(st)
        bad += [f"kind {k}" for part in parts for k in part.get("requests", {}) if k not in kinds]
        bad += [k for k in ("translateMs", "rewriteMs", "planMs", "planner") if (k in pr) != (call == "run")]
        return bad

    def sums(pr):
        """totals against steps + planner + unattributed: (requests, hits, opensearchMs) both ways"""
        parts = pr["steps"] + [pr["unattributed"]] + ([pr["planner"]] if "planner" in pr else [])
        got = (sum(sum(p["requests"].values()) for p in parts), sum(st["hits"] for st in pr["steps"]),
               sum(st["opensearchMs"] for st in pr["steps"]))
        t = pr["totals"]
        return got, (t["requests"], t["hits"], t["opensearchMs"])

    def search_ops():
        return http("GET", f"{os_url}/_stats/search")["_all"]["total"]["search"]["query_total"]

    def get(path):
        try:
            return http("GET", f"{fuse}{path}")
        except urllib.error.HTTPError as e:
            return {"error": f"HTTP {e.code}"}

    for q in ["MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", "Match (d:Dragon) return *",
              "MATCH (p:Person)-[k:Know]->(f:Person) WHERE p.name = 'Ned' RETURN *"]:
        params = {"cypher": q, "ontology": "Dragons", "pageSize": "100000"}
        plain = get("/query/cypher/run?" + urllib.parse.urlencode(params))
        before = search_ops()
        prof = get("/query/cypher/run?" + urllib.parse.urlencode({**params, "profile": "true"}))
        ops = search_ops() - before
        pr = prof.get("profile")
        if not pr:
            check(q, False, f"no profile: {str(prof)[:200]}")
            continue
        same = _rows({"raw": plain}) == _rows({"raw": prof}) and _rows({"raw": prof}) is not None
        got, want = sums(pr)
        sent = sum(p["requests"].get(k, 0) for p in pr["steps"] + [pr["unattributed"], pr.get("planner", {"requests": {}})]
                   for k in ("search", "count", "msearch"))
        check(q, same and not shape(pr, "run") and got == want and ops >= sent,
              f"rows same={same} schema={shape(pr, 'run') or 'ok'} sums={got} totals={want} "
              f"shard ops={ops} >= search requests={sent}; steps="
              + ", ".join(f"{st['asg'].get('tag')}:{sum(st['requests'].values())}req/{st['actual']}" for st in pr["steps"])
              + f" unattributed={pr['unattributed']['requests']}")

    # nextPageData profiles only its own page
    first = get("/query/cypher/run?" + urllib.parse.urlencode(
        {"cypher": "Match (d:Dragon) return *", "ontology": "Dragons", "pageSize": "1"}))
    try:
        qid = first["data"]["resourceId"]
        cid = first["data"]["cursorResourceInfos"][0]["resourceId"]
    except (KeyError, IndexError, TypeError):
        check("nextPageData?profile=true", False, f"no cursor: {str(first)[:200]}")
        return failed
    page = get(f"/query/{qid}/cursor/{cid}/nextPageData?pageSize=1&profile=true")
    pr = page.get("profile") or {}
    got, want = sums(pr) if pr else (None, None)
    check("nextPageData?profile=true", bool(pr) and not shape(pr, "page") and got == want and pr.get("queryId") == qid,
          f"schema={shape(pr, 'page') if pr else 'missing'} sums={got} totals={want}")
    bad = get(f"/query/cypher/run?cypher=x&ontology=Dragons&profile=yes")
    check("profile=yes is refused", bad.get("error") == "HTTP 400", str(bad)[:120])
    return failed


def verdict(got, exp):
    if "error" in got or got["errors"]: return "ERROR"
    ok = all(got["ents"].get(t, 0) == n for t, n in exp.get("ents", {}).items())
    if "rels" in exp: ok &= got["rels"] == exp["rels"]
    if "rows" in exp: ok &= got["rows"] == exp["rows"]
    if ok and not any(exp.get("ents", {}).values()) and not exp.get("rels"):
        return "PASS (vacuous: expected nothing)"  # passes, but proves little - check the data
    return "PASS" if ok else "FAIL"


def playground(fuse, os_url, one_click):
    """The /dragons/swagger page and spec respond; with one_click, POST /dragons/tutorial/load reloads exactly the
    tutorial data (it resets the indices, so it runs after the query checks)."""
    print("\nDragons playground")
    failed = 0
    base = fuse.rsplit("/fuse", 1)[0]
    for path in ["/dragons/swagger", "/dragons/swagger/openapi.json", "/dragons/swagger/ui/swagger-ui-bundle.js"]:
        try:
            code = urllib.request.urlopen(base + path, timeout=60).status
        except urllib.error.HTTPError as e:
            code = e.code
        except Exception as e:  # noqa: BLE001
            code = type(e).__name__
        failed += code != 200
        print(f"  {'ok' if code == 200 else 'FAIL':5} GET {path}  ({code})")
    if not one_click:
        return failed
    try:
        r = http("POST", f"{fuse}/dragons/tutorial/load?reset=true")
        ok = bool(r.get("ok"))
    except Exception as e:  # noqa: BLE001
        r, ok = {"error": str(e)[:300]}, False
    http("POST", f"{os_url}/_refresh")
    want = {}
    for name, kind, _, index in load_tutorial.FILES:
        want[index] = want.get(index, 0) + load_tutorial.rows(os.path.join(load_tutorial.CSV_DIR, name)) * (2 if kind == "edge" else 1)
    wrong = {i: (load_tutorial.doc_count(os_url, i), n) for i, n in want.items() if load_tutorial.doc_count(os_url, i) != n}
    good = ok and not wrong
    failed += not good
    print(f"  {'PASS' if good else 'FAIL':5} POST /fuse/dragons/tutorial/load  "
          + ("stored counts match the tutorial CSVs" if good else f"ok={ok} wrong={wrong} {str(r.get('error', ''))[:200]}"))
    return failed


def api_reference(fuse):
    """The API reference (/swagger, Swagger UI 5 over the OpenAPI 3.1 file) and the V1 spec routes respond:
    GET /fuse/query/v1/schema serves the repo's schema, POST /fuse/query/v1/print prints a query; and the ontology's
    visualize endpoint draws an SVG."""
    print("\nAPI reference and V1 spec")
    base = fuse.rsplit("/fuse", 1)[0]

    def get(url, data=None):
        req = urllib.request.Request(url, data=data, method="POST" if data else "GET",
                                     headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.status, r.headers.get("Content-Type", ""), r.read().decode("utf-8")
        except urllib.error.HTTPError as e:
            return e.code, "", ""
        except Exception as e:  # noqa: BLE001
            return type(e).__name__, "", ""

    schema_file = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "docs", "spec", "v1", "query.schema.json")
    query = {"ont": "Dragons", "elements": [
        {"eNum": 0, "type": "Start", "next": 1},
        {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
        {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3},
        {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}
    checks = []
    code, _, body = get(base + "/swagger")
    checks.append(("GET /swagger", code == 200 and "/public/assets/swagger/openapi.json" in body, code))
    code, _, _ = get(base + "/swagger/ui/swagger-ui-bundle.js")
    checks.append(("GET /swagger/ui/swagger-ui-bundle.js", code == 200, code))
    code, _, body = get(base + "/public/assets/swagger/openapi.json")
    checks.append(("GET /public/assets/swagger/openapi.json (OpenAPI 3.1)",
                   code == 200 and json.loads(body or "{}").get("openapi") == "3.1.0", code))
    code, ctype, body = get(fuse + "/query/v1/schema")
    same = code == 200 and json.loads(body) == json.load(open(schema_file))
    checks.append(("GET /fuse/query/v1/schema = docs/spec/v1/query.schema.json",
                   same and ctype.startswith("application/schema+json"), f"{code} {ctype}"))
    code, _, body = get(fuse + "/query/v1/print", json.dumps(query).encode())
    checks.append(("POST /fuse/query/v1/print", code == 200 and body == "start (A:Person) -[:Own]-> (B:Dragon)",
                   f"{code} {body[:80]!r}"))
    # the SVG of the visualize endpoints, twice: Graphviz's dot is in the image (KNOWN_ISSUES A13)
    for n in (1, 2):
        code, ctype, body = get(fuse + "/catalog/ontology/Dragons/visualize")
        checks.append((f"GET /fuse/catalog/ontology/Dragons/visualize (call {n}: an SVG)",
                       code == 200 and "<svg" in body and ctype.startswith("image/svg"), f"{code} {ctype} {len(body)} chars"))
    for name, ok, got in checks:
        print(f"  {'ok' if ok else 'FAIL':5} {name}  ({got})")
    return sum(not ok for _, ok, _ in checks)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--load", action="store_true", help="load the tutorial data first (load_tutorial.py)")
    p.add_argument("--reset", action="store_true", help="with --load: drop the Dragons indices before loading")
    p.add_argument("--only", nargs="*", help="run only these query ids")
    a = p.parse_args(argv)

    failed = 0
    if a.load:
        failed += load_tutorial.load(a.fuse, a.opensearch, reset=a.reset) > 0
        print()

    exp = expectations(a.opensearch)
    print("Doc queries (expected = computed from stored data)")
    for doc, qid, cypher, known in QUERIES:
        if a.only and qid not in a.only: continue
        got, e = run(a.fuse, cypher), exp.get(qid, {})
        v = verdict(got, e)
        failed += not v.startswith("PASS")
        label = v if v.startswith("PASS") or not known else f"{v} (known: {', '.join(known)})"
        shown = got.get("error") or f"ents={got['ents']} rels={got['rels']} rows={got['rows']}" + (f" errors={got['errors'][:1]}" if got["errors"] else "")
        want = ", ".join(f"{k}={x}" for k, x in e.items() if k != "note")
        print(f"  {qid:4} {label} - {doc}\n       {cypher}\n       got:      {shown}\n       expected: {want} {e.get('note', '')}")

    print("\nGraphQL queries (the GraphQL extension; expected = computed from stored data)")
    for doc, qid, query, known in GRAPHQL_QUERIES:
        if a.only and qid not in a.only: continue
        got, e = run(a.fuse, query, language="graphQL"), exp.get(qid, {})
        v = verdict(got, e)
        failed += not v.startswith("PASS")
        label = v if v.startswith("PASS") or not known else f"{v} (known: {', '.join(known)})"
        shown = got.get("error") or f"ents={got['ents']} rels={got['rels']}" + (f" errors={got['errors'][:1]}" if got["errors"] else "")
        want = ", ".join(f"{k}={x}" for k, x in e.items() if k != "note")
        print(f"  {qid:4} {label} - {doc}\n       {query}\n       got:      {shown}\n       expected: {want}")

    # Cursor types used in projection-and-count.md / api.md
    print("\nCursor types")
    count_q = "Match (p1:Person)-[k:Know]->(p2:Person) return *"
    c = run(a.fuse, count_q, "count")
    want_know = exp["Q2a"]["rels"]
    counts = {}
    def find_counts(o):
        if isinstance(o, dict):
            if "Know" in o and isinstance(o["Know"], int): counts.update(o)
            for x in o.values(): find_counts(x)
        elif isinstance(o, list):
            for x in o: find_counts(x)
    find_counts(c.get("raw"))
    ok = counts.get("Know") == want_know and counts.get("Person") == 2 * want_know
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} count cursor  {count_q}\n        got: {c.get('error') or counts}  expected: Know={want_know}, Person={2 * want_know}")
    for ct in ["graph", "csv", "forwardPaths", "projection", "subgraph"]:
        r = run(a.fuse, "Match (d:Dragon) return *", ct)
        bad = "error" in r or r["errors"]
        failed += bool(bad)
        print(f"  {'ERROR' if bad else 'ok':5} cursorType={ct:12} {r.get('error') or (r['errors'][:1] if r['errors'] else 'responds')}")
    failed += parallel_queries_check(a.fuse)
    failed += projection_check(a.fuse, a.opensearch)
    failed += subgraph_check(a.fuse)
    failed += budget_check(a.fuse)
    failed += error_status_check(a.fuse)
    failed += ranked_subgraph_check(a.fuse)
    failed += flights_check(a.fuse, a.opensearch)
    failed += event_index_check(a.fuse, a.opensearch)
    failed += flights_compare_check(a.fuse)
    failed += r2rml_check(a.fuse)
    failed += rdf_export_check(a.fuse)
    failed += filter_entity_check(a.fuse, a.opensearch)
    failed += materialized_entities_check(a.fuse, a.opensearch)
    failed += subtypes_check(a.fuse, a.opensearch)
    failed += projection_other_ontology_check(a.fuse, a.opensearch)
    failed += otel_check(a.fuse, a.opensearch)
    failed += imdb_check(a.fuse, a.opensearch)
    failed += knn_check(a.fuse, a.opensearch)
    failed += neighbourhood_check(a.fuse, a.opensearch)
    failed += openalex_check(a.fuse, a.opensearch)
    failed += openalex_subgraph_check(a.fuse, a.opensearch)
    failed += mapping_check(a.fuse, a.opensearch)
    failed += mapping_golden_check(a.fuse, a.opensearch)
    failed += redundant_fields_check(a.opensearch)
    failed += hop_properties_check(a.fuse, a.opensearch)
    failed += id_filter_check(a.fuse, a.opensearch)
    failed += text_filter_check(a.fuse, a.opensearch)
    failed += return_projection_check(a.fuse)
    failed += cypher_return_page_check(a.fuse)
    failed += cypher_count_page_check(a.fuse)
    failed += pattern_consistency_check(a.fuse, strict=True)
    failed += shortest_path_check(a.fuse, a.opensearch)
    failed += variable_length_check(a.fuse, a.opensearch)
    failed += ldbc_check(a.fuse, a.opensearch)
    failed += fraud_check(a.fuse, a.opensearch)
    failed += icij_check(a.fuse, a.opensearch)
    failed += profile_check(a.fuse, a.opensearch)

    failed += api_reference(a.fuse)
    failed += playground(a.fuse, a.opensearch, one_click=a.load)

    print(f"\n{'ALL PASS' if not failed else f'{failed} check(s) not passing'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
