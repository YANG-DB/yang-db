#!/usr/bin/env python3
"""Checks the queries of the example pages (docs/examples/<page>/index.html) against a running engine, and records
their results into docs/examples/<page>/recorded.js, which the pages show to visitors who have no engine.

For each page it reads data.js and:
  - runs every query (Cypher, or V1 JSON through POST /query/v1/run) and keeps the first --page-size rows; a query
    that fails or returns nothing fails the script;
  - projects the walkthrough's query (cursorType=projection), then records the aggregate call for every tag, for
    every field of each tag, and the first three pages of saved rows. When the aggregate call fails (another
    ontology's saved results on an engine before 0.13, ROADMAP F22.3), it computes the same numbers from the saved rows, as the page does,
    and marks them as computed;
  - deletes the saved rows it created.
The class hierarchies page (hierarchies, F47) registers its own ontology first (register_animals.py). A query with "twins"
(["Dragon", "Horse"]) is also run for each subtype (":Animal" replaced by ":Dragon", ":Horse"): the class query must return as
many rows as the twins together, with the same number of each type, and the counts are recorded with it. A "refusals" entry
is a query the engine must refuse; its error message is recorded ("cycle": the ontology is first replaced by one with a cycle).
A query with an "unrecorded" reason (data.js) is skipped, not recorded, and the page shows no recording for it.
A page without a projection walkthrough (data.js has no "projection", e.g. the search page) records its queries only.

A page with several layouts (data.js "layouts", e.g. Flights reshaped and in place) is recorded once per layout,
into each layout's own file. The engine needs the page's data loaded: docker/e2e/load_tutorial.py (Dragons), examples/flights/load_flights.py (and --in-place),
examples/otel/load_otel.py, examples/fraud/load_fraud.py, examples/icij/load_icij.py, examples/ldbc/load_ldbc.py (SF0.1, downloaded), and for imdb the generated stand-in data: examples/imdb/load_imdb.py --fixture --reset.

    python3 docker/e2e/record_example_pages.py                              # every page, default URLs
    python3 docker/e2e/record_example_pages.py --pages flights --fuse http://localhost:8889/fuse --opensearch http://localhost:9201

The "map" page (docs/map, the mapping assistant) is recorded differently: for each of MAP_SAMPLES it records the
suggestion, the checks' report, and the first queries after registering the suggestion (as Map<name>). Its samples
need examples/mapping/load_samples.py too.

Python 3 standard library only.
"""
import argparse, collections, datetime, json, os, re, sys, time, urllib.error, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import register_animals  # noqa: E402  (the class hierarchies page's ontology, F47)

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
EXAMPLES = os.path.join(ROOT, "docs", "examples")
NUMERIC = {"int", "long", "float", "double"}
PRIMITIVE = NUMERIC | {"string", "text", "date", "boolean", "geo"}   # fields the aggregate call can group on


def slim(assignments):
    """Rows without the keys the page doesn't read (agg, and label/tag, which repeat eType/eTag), to keep recorded.js small."""
    for a in assignments:
        for e in a.get("entities", []):
            e.pop("label", None); e.pop("tag", None)
            for pr in e.get("properties", []): pr.pop("agg", None)
        for r in a.get("relationships", []):
            r.pop("agg", None)
            for pr in r.get("properties", []): pr.pop("agg", None)
    return assignments


def http(method, url, body=None, timeout=600):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    return json.loads(raw) if raw else None


def page_data(page):
    """window.EXAMPLE from <page>/data.js (a JSON object after the assignment)."""
    text = open(os.path.join(EXAMPLES, page, "data.js")).read()
    start = text.index("window.EXAMPLE = ") + len("window.EXAMPLE = ")
    return json.loads(text[start:text.rindex(";")])


def run(fuse, ontology, cypher, **params):
    q = urllib.parse.urlencode(dict(cypher=cypher, ontology=ontology, **params))
    body = http("GET", f"{fuse}/query/cypher/run?{q}")
    d = body["data"]
    if d.get("errorDescription") or d.get("error"):
        raise RuntimeError(d.get("errorDescription") or d["error"])
    cursor = d["cursorResourceInfos"][0]
    if cursor.get("error"):
        raise RuntimeError(cursor["error"])
    return d["resourceId"], cursor["pageResourceInfos"][0]["data"]


def client_aggregate(rows, props_of, tag=None, field=None, size=10):
    """The aggregate call's answer, computed from saved rows (the same rules as example.js clientAggregate)."""
    groups = collections.OrderedDict()
    for a in rows:
        seen = set()
        items = [((e.get("eTag") or [e.get("tag")])[0], e["eType"], False, e["id"], e.get("properties") or []) for e in a.get("entities", [])]
        items += [(r["rTag"], r["rType"], True, r["rID"], r.get("properties") or []) for r in a.get("relationships", [])]
        for t, typ, rel, i, props in items:
            if tag and t != tag:
                continue
            g = groups.setdefault((t, typ), {"tag": t, "type": typ, "relationship": rel, "rows": 0, "ids": set(), "vals": {}, "nums": []})
            if (t, typ) not in seen:
                g["rows"] += 1; seen.add((t, typ))
            g["ids"].add(i)
            if field:
                p = next((p for p in props if p["pType"] == field), None)
                if p is not None and p.get("value") is not None:
                    v = g["vals"].setdefault(p["value"], {"rows": 0, "ids": set()})
                    v["rows"] += 1; v["ids"].add(i)
                    try: g["nums"].append(float(p["value"]))
                    except ValueError: pass
    out = []
    for (t, typ), g in groups.items():
        o = {"tag": t, "type": typ, "relationship": g["relationship"], "rows": g["rows"], "distinct": len(g["ids"])}
        if field:
            numeric = dict(props_of(typ)).get(field) in NUMERIC
            vals = sorted(g["vals"].items(), key=lambda kv: -kv[1]["rows"])[:size]
            o["values"] = [{"value": float(k) if numeric else k, "rows": v["rows"], "distinct": len(v["ids"])} for k, v in vals]
            if numeric and g["nums"]:
                n = g["nums"]; o["stats"] = {"count": len(n), "min": min(n), "max": max(n), "avg": sum(n) / len(n), "sum": sum(n)}
        out.append(o)
    return {"total": len(rows), "field": field, "computed": True, "groups": out}


def layouts(X):
    """the page's layouts (data.js "layouts": the ontology, the queries it lacks, its recordings file); one by default"""
    return X.get("layouts") or [{"id": None, "ontology": X["ontology"], "recorded": "recorded.js"}]


def run_refused(fuse, ontology, cypher):
    """the error message of a query the engine refuses (HTTP error, or an error in the answer); None when it ran"""
    try:
        run(fuse, ontology, cypher, pageSize=1)
        return None
    except urllib.error.HTTPError as e:
        raw = e.read().decode(errors="replace")
        try:
            raw = json.loads(raw)["data"]["errorDescription"]
        except (ValueError, KeyError, TypeError):
            pass
        return f"HTTP {e.code}: {raw}"
    except RuntimeError as e:
        return str(e)


def subtypes_of(fuse, ont, q, page_size=100000):
    """F47: the rows of a class query by type of the class's node, and of the same query for each of its subtypes ("twins")"""
    tag = re.search(r"\((\w+):Animal\)", q["cypher"]).group(1)
    rows = run(fuse, ont, q["cypher"], pageSize=page_size)[1].get("assignments") or []
    by_type = collections.Counter(e["eType"] for a in rows for e in a.get("entities", []) if (e.get("eTag") or [e.get("tag")])[0] == tag)
    twins = {t: len(run(fuse, ont, q["cypher"].replace(":Animal", f":{t}"), pageSize=page_size)[1].get("assignments") or [])
             for t in q["twins"]}
    return {"tag": tag, "rows": len(rows), "byType": dict(by_type), "twins": twins,
            "same": len(rows) == sum(twins.values()) and dict(by_type) == {t: n for t, n in twins.items() if n}}


def record(page, fuse, os_url, page_size, label, layout=None):
    X = page_data(page)
    layout = layout or layouts(X)[0]
    drop = set(layout.get("drop") or [])
    X["queries"] = [q for q in X["queries"] if q["id"] not in drop]
    X["relations"] = [r for r in X["relations"] if r["type"] not in drop]
    ont = layout.get("ontology") or X["ontology"]
    props = {x["type"]: [p for p in x["props"] if p[1] in PRIMITIVE] for x in X["entities"] + X["relations"]}
    props_of = lambda t: props.get(t, [])
    failed = 0
    print(f"\n{page}{' (' + layout['id'] + ')' if layout.get('id') else ''}: {len(X['queries'])} queries on {fuse} (ontology {ont})")
    runs = {}
    if ont == register_animals.NAME:
        register_animals.register(fuse)
    for q in X["queries"]:
        if q.get("unrecorded"):   # a query the engine cannot answer on this data: left out of the recordings, the page says why
            print(f"  skip  {q['id']:4} not recorded: {q['unrecorded']}")
            continue
        t0 = time.time()
        try:
            _, data = run_v1(fuse, q["v1"], pageSize=page_size) if q.get("v1") else run(fuse, ont, q["cypher"], pageSize=page_size)
            rows = data.get("assignments") or []
            ms = round((time.time() - t0) * 1000)
            ok = bool(rows)
            runs[q["id"]] = {"ms": ms, "assignments": slim(rows)}
            print(f"  {'ok  ' if ok else 'FAIL'}  {q['id']:4} {len(rows):4} rows {ms:5} ms  {q['title']}")
            if ok and q.get("twins"):
                st = runs[q["id"]]["subtypes"] = subtypes_of(fuse, ont, q)
                ok = st["same"]
                print(f"  {'ok  ' if ok else 'FAIL'}  {q['id']:4} {st['rows']} rows = {' + '.join(f'{n} {t}' for t, n in st['twins'].items())}; by type {st['byType']}")
        except Exception as e:  # noqa: BLE001
            ok = False
            print(f"  FAIL  {q['id']:4} {type(e).__name__}: {str(e)[:200]}")
        failed += not ok

    out = {"recordedWith": label, "recordedAt": datetime.date.today().isoformat(), "runs": runs}
    refusals = {}
    for r in X.get("refusals", []):
        try:
            if r.get("cycle"):   # the same ontology with a cycle, put back afterwards
                http("POST", f"{fuse}/catalog/ontology", register_animals.cyclic(register_animals.animal_ontology(
                    http("GET", f"{fuse}/catalog/ontology/Dragons")["data"], ont)))
            error = run_refused(fuse, ont, r["cypher"])
        finally:
            if r.get("cycle"):
                register_animals.register(fuse)
        ok = bool(error) and r["expect"].lower() in error.lower()
        refusals[r["id"]] = {"error": error}
        failed += not ok
        print(f"  {'ok  ' if ok else 'FAIL'}  {r['id']:4} refused: {str(error)[:150]}")
    if refusals:
        out["refusals"] = refusals
    if not X.get("projection"):
        return failed + write_recorded(page, layout, out)
    pq = next(q for q in X["queries"] if q["id"] == X["projection"]["query"])
    print(f"  projection of {pq['id']}: {pq['cypher']}")
    qid, _ = run(fuse, ont, pq["cypher"], cursorType="projection")
    # the rows become searchable as OpenSearch refreshes, a bulk (1,000 rows) at a time: wait until the count has
    # stayed the same for three reads in a row
    total, last, steady = 0, -1, 0
    for _ in range(60):
        total = http("GET", f"{fuse}/query/{qid}/projection?pageSize=1")["data"]["total"]
        steady = steady + 1 if total and total == last else 0
        if steady >= 2:
            break
        last = total
        time.sleep(1)
    pages = [http("GET", f"{fuse}/query/{qid}/projection?pageSize=10&page={n}")["data"] for n in (1, 2, 3)]
    pages = [p for p in pages if p.get("returned")]
    for pg in pages: slim(pg["results"]["assignments"])
    rows, after = [], None
    computed = False
    try:
        summary = http("GET", f"{fuse}/query/{qid}/projection/aggregate")["data"]
    except urllib.error.HTTPError as e:
        if e.code != 500:
            raise
        computed = True
    if computed:
        while True:
            p = http("GET", f"{fuse}/query/{qid}/projection?" + urllib.parse.urlencode({"pageSize": 1000, **({"after": after} if after is not None else {})}))["data"]
            rows += (p.get("results") or {}).get("assignments") or []
            after = p.get("next")
            if after is None:
                break
        summary = client_aggregate(rows, props_of)
    aggregate = {"": summary}
    for g in summary["groups"]:
        for field, _ in props_of(g["type"]):
            key = f"{g['tag']}|{field}"
            if computed:
                aggregate[key] = client_aggregate(rows, props_of, g["tag"], field)
            else:
                try:
                    aggregate[key] = http("GET", f"{fuse}/query/{qid}/projection/aggregate?" + urllib.parse.urlencode({"tag": g["tag"], "field": field, "size": 10}))["data"]
                except urllib.error.HTTPError as e:
                    print(f"        {key}: HTTP {e.code}, not recorded")
    ok = total > 0 and len(pages) > 0
    failed += not ok
    print(f"  {'ok  ' if ok else 'FAIL'}  saved {total} rows; recorded {len(aggregate)} aggregate answers{' (computed from the rows: the aggregate call fails, F22.3)' if computed else ''} and {len(pages)} pages")
    if os_url:   # leave no saved rows behind
        http("POST", f"{os_url}/projection*/_delete_by_query?refresh=true", {"query": {"term": {"queryId": qid}}})

    out["projection"] = {"id": pq["id"], "cypher": pq["cypher"], "queryId": qid, "total": total, "computed": computed,
                         "aggregate": aggregate, "pages": pages}
    return failed + write_recorded(page, layout, out)


def write_recorded(page, layout, out):
    path = os.path.join(EXAMPLES, page, layout.get("recorded") or "recorded.js")
    with open(path, "w") as f:
        f.write("/* Responses recorded from a real engine by docker/e2e/record_example_pages.py, shown by the page when no engine is\n"
                "   connected. Regenerate it after changing the page's queries. */\n")
        f.write("window.RECORDED = " + json.dumps(out, separators=(",", ":"), ensure_ascii=False) + ";\n")
    print(f"  wrote {os.path.relpath(path, ROOT)} ({os.path.getsize(path) // 1024} KB)")
    return 0


# the "Map your indices" page's samples: what a visitor without an engine can try
MAP_SAMPLES = [
    {"id": "otel", "title": "Traces", "ontology": "Traces", "indices": ["otel_spans"],
     "blurb": "OpenTelemetry spans: one document per span, a parent link, services and traces.",
     "load": "python3 examples/otel/load_otel.py"},
    {"id": "otel-logs", "title": "Traces, logs, service map", "ontology": "TracesAndLogs", "indices": ["otel_spans", "otel_logs", "otel_service_map"],
     "blurb": "Spans, logs and the service map: links across three indices, one Service and one Trace for all.",
     "load": "python3 examples/otel/load_otel.py; python3 examples/mapping/load_samples.py --only traces"},
    {"id": "flights", "title": "Flights", "ontology": "Flights", "indices": ["opensearch_dashboards_sample_data_flights"],
     "blurb": "OpenSearch Dashboards' flight sample as it ships: flights, and airports derived from two fields.",
     "load": "python3 examples/flights/load_flights.py --in-place"},
    {"id": "shop", "title": "Shop", "ontology": "Shop", "indices": ["shop_*"],
     "blurb": "Normalized indices pointing at each other by key, with an array of product ids per order.",
     "load": "python3 examples/mapping/load_samples.py --only shop"},
    {"id": "dynamic", "title": "No mapping", "ontology": "Activity", "indices": ["dyn_*"],
     "blurb": "Indices written without a mapping: text fields with keyword sub-fields, as dynamic mapping makes them.",
     "load": "python3 examples/mapping/load_samples.py --only dynamic"},
    {"id": "dragons", "title": "Dragons", "ontology": "Kingdoms",
     "indices": ["person", "dragon", "horse", "guild", "kingdom", "own", "know", "memberof", "originatedin", "subjectof",
                 "registeredin", "idx_fire_*", "idx_freeze_*"],
     "blurb": "Data YANG-DB loaded in its own layout: entity and relationship indices, time partitions.",
     "load": "python3 docker/e2e/load_tutorial.py"},
]


def run_v1(fuse, query, **params):
    body = http("POST", f"{fuse}/query/v1/run?" + urllib.parse.urlencode(params), query)
    d = body["data"]
    if d.get("errorDescription") or d.get("error"):
        raise RuntimeError(d.get("errorDescription") or d["error"])
    cursor = d["cursorResourceInfos"][0]
    if cursor.get("error"):
        raise RuntimeError(cursor["error"])
    return d["resourceId"], cursor["pageResourceInfos"][0]["data"]


def first_queries(ontology):
    """one pattern per relationship pair, then one per entity type (as tools/map_index.py queries)"""
    out = [f"MATCH (a:{p['eTypeA']})-[r:{r['rType']}]->(b:{p['eTypeB']}) RETURN *"
           for r in ontology.get("relationshipTypes", []) for p in r.get("ePairs", [])]
    return out + [f"MATCH (n:{e['eType']}) RETURN *" for e in ontology.get("entityTypes", [])]


def record_map(fuse, label, samples=None):
    print("\nmap: the mapping assistant's page (docs/map)")
    out, failed = {"recordedWith": label, "recordedAt": datetime.date.today().isoformat(), "samples": []}, 0
    for sample in MAP_SAMPLES:
        if samples and sample["id"] not in samples:
            continue
        t0 = time.time()
        try:
            s = http("POST", f"{fuse}/mapping/suggest", {"indices": sample["indices"], "ontology": sample["ontology"]})["data"]
            report = http("POST", f"{fuse}/mapping/validate", {"ontology": s["ontology"], "indexProvider": s["indexProvider"]})["data"]
        except Exception as e:  # noqa: BLE001
            print(f"  FAIL  {sample['id']}: {e}")
            failed += 1
            continue
        # register under another name, so the example pages' own ontologies stay as they are
        name = "Map" + sample["ontology"]
        ont, prov = json.loads(json.dumps(s["ontology"])), json.loads(json.dumps(s["indexProvider"]))
        ont["ont"] = name
        prov["ontology"] = name
        queries = []
        try:
            http("POST", f"{fuse}/mapping/register", {"ontology": ont, "indexProvider": prov})
            for q in first_queries(s["ontology"]):
                try:
                    rows = run(fuse, name, q, pageSize=10)[1].get("assignments", [])
                    queries.append({"cypher": q, "rows": len(rows),
                                    "ids": [" ".join(e["eType"] + ":" + str(e["id"]) for e in a.get("entities", [])) for a in rows[:5]]})
                except Exception as e:  # noqa: BLE001
                    queries.append({"cypher": q, "rows": None, "error": str(e)[:200]})
        except Exception as e:  # noqa: BLE001
            print(f"  FAIL  {sample['id']}: register: {e}")
            failed += 1
        # an empty answer is reported (Dragons' sample has no Profession objects); an error fails
        empty = [q["cypher"] for q in queries if q.get("rows") == 0]
        ok = report["ok"] and queries and not any(q.get("error") for q in queries)
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {sample['id']}: {len(s['indexProvider']['entities'])} entities, "
              f"{len(s['indexProvider']['relations'])} relationships, {report['errors']} errors, {report['warnings']} warnings, "
              f"{len(report.get('recommendations', []))} recommendations, {len(queries) - len(empty)}/{len(queries)} queries return rows "
              f"({time.time() - t0:.1f}s)" + (f"; empty: {empty}" if empty else ""))
        out["samples"].append(dict(sample, suggestion=s, report=report, queries=queries,
                                   recordedWith=out["recordedWith"], recordedAt=out["recordedAt"]))
    path = os.path.join(ROOT, "docs", "map", "recorded.js")
    if samples and os.path.exists(path):
        # some samples only: the others stay as they were recorded, each with its own engine and date
        text = open(path).read()
        before = json.loads(text[text.index("{"):text.rindex("}") + 1])
        fresh = {x["id"]: x for x in out["samples"]}
        old = {x["id"]: dict(x, recordedWith=x.get("recordedWith") or before.get("recordedWith"),
                             recordedAt=x.get("recordedAt") or before.get("recordedAt")) for x in before.get("samples", [])}
        out["samples"] = [fresh.get(m["id"]) or old[m["id"]] for m in MAP_SAMPLES if m["id"] in fresh or m["id"] in old]
    with open(path, "w") as f:
        f.write("/* Answers recorded from a real engine by docker/e2e/record_example_pages.py --pages map, shown by the page when\n"
                "   no engine is connected. */\n")
        f.write("window.MAP_RECORDED = " + json.dumps(out, separators=(",", ":"), ensure_ascii=False) + ";\n")
    print(f"  wrote {os.path.relpath(path, ROOT)} ({os.path.getsize(path) // 1024} KB)")
    return failed


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200", help="to delete the saved rows afterwards; '' to keep them")
    p.add_argument("--pages", nargs="*", default=["dragons", "flights", "otel", "imdb", "ldbc", "fraud", "icij", "search", "search-tutorial", "hierarchies", "map"])
    p.add_argument("--map-samples", nargs="*", help="map page: only these samples (default: all)")
    p.add_argument("--page-size", type=int, default=30, help="rows recorded per query")
    a = p.parse_args(argv)
    version = re.search(r"<version>([^<]+)</version>", open(os.path.join(ROOT, "pom.xml")).read().split("</parent>")[-1]).group(1)
    try:
        osv = http("GET", a.opensearch)["version"]["number"] if a.opensearch else "?"
    except Exception:  # noqa: BLE001
        osv = "?"
    label = f"YANG-DB {version} on OpenSearch {osv}"
    failed = sum(record(page, a.fuse, a.opensearch, a.page_size, label, layout)
                 for page in a.pages if page != "map" for layout in layouts(page_data(page)))
    if "map" in a.pages:
        failed += record_map(a.fuse, label, a.map_samples)
    print(f"\n{'ALL OK' if not failed else f'{failed} FAILED'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
