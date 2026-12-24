#!/usr/bin/env python3
"""What the `maxPaths` budget costs: variable-length queries on the Dragons tutorial data, timed with the budget off, at
its default and at a large value. Method and results: docs/benchmarks/MAXPATHS_COST.md.

A request can lower the engine's cap but not raise it, so run this against an engine started with
`fuse.traversal.budget.maxPaths = 0` (off). There a request without a budget runs with maxPaths off, and a request that
asks for 100,000 runs with exactly the budget the shipped configuration gives. All settings then share one engine, and the
runs alternate, so a warmer JVM or a busy machine does not favour one of them.

    python3 docker/e2e/load_tutorial.py                          # once
    python3 docker/e2e/max_paths_cost.py --runs 9 --out cost.json

Each answer is checked: its rows are counted against every walk listed from the stored relationships (doc_queries._paths),
and a refusal must be a 422 that names maxPaths. Exits non-zero when an answer is wrong. Python 3 standard library only.
"""
import argparse, json, statistics, sys, time, urllib.error, urllib.request

import doc_queries
from load_tutorial import http

DEFAULT = 100_000
# setting -> the maxPaths the request asks for (None: no budget in the request)
SETTINGS = {"off": None, "default": DEFAULT, "large": 1_000_000_000}
# (dragon id, name, most hops, cursor, settings)
CASES = [
    ("2", "Duane Ghiscar", 2, "paths", tuple(SETTINGS)),
    ("2", "Duane Ghiscar", 2, "count", tuple(SETTINGS)),
    ("0", "Ronaldo Valryon", 3, "paths", tuple(SETTINGS)),
    ("0", "Ronaldo Valryon", 3, "count", tuple(SETTINGS)),
    ("3", "Bud Syrax", 3, "paths", tuple(SETTINGS)),
    ("3", "Bud Syrax", 3, "count", tuple(SETTINGS)),
    ("2", "Duane Ghiscar", 3, "paths", ("default",)),  # without the default the image's 1 GB engine runs out of heap and exits
    ("2", "Duane Ghiscar", 3, "count", tuple(SETTINGS)),
]


def cypher(name, hops):
    return f"MATCH (a:Dragon)-[:Fire*1..{hops}]->(b:Dragon) WHERE a.name = '{name}' RETURN *"


def level_sizes(paths, hops):
    """walks per level, what maxPaths counts"""
    sizes = [0] * hops
    for _, used in paths:
        sizes[len(used) - 1] += 1
    return sizes


def request_body(query, cursor, max_paths, on_breach="fail"):
    cursor_request = {"cursorType": cursor, "createPageRequest": {"pageSize": 1_000_000}}
    if max_paths is not None:
        cursor_request["budget"] = {"maxPaths": max_paths, "onBreach": on_breach}
    name = f"maxpaths-{time.time_ns()}"
    return {"id": name, "name": name, "type": "cypher", "ontology": "Dragons", "query": query,
            "createCursorRequest": cursor_request}


def timed_post(fuse, body, timeout):
    """(status, answer bytes, seconds) from sending the request to the last byte of the answer; parsing is not timed"""
    req = urllib.request.Request(f"{fuse}/query/cypher", data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    start = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            status, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read()
    return status, raw, time.perf_counter() - start


def rows_in(page, cursor):
    """paths in a page: its rows, or for the count cursor the end nodes counted (two per path here: a and b)"""
    rows = page.get("assignments") or []
    if cursor != "count":
        return len(rows)
    return sum(v for row in rows for k, v in row.items() if k == "Dragon") // 2


def problem(status, answer, cursor, levels, max_paths, on_breach="fail"):
    """what is wrong with an answer, given the walks per level, or None"""
    total = sum(levels)
    breaches = max_paths is not None and max(levels) > max_paths
    if breaches and on_breach == "fail":
        named = f"maxPaths={max_paths}" in json.dumps(answer)
        return None if status == 422 and named else f"expected a 422 naming maxPaths={max_paths}, got HTTP {status}"
    if status not in (200, 201):
        return doc_queries.error_of(status, answer)
    page = doc_queries.page_of(answer)
    rows, flag = rows_in(page, cursor), (page.get("truncated") or {}).get("budget")
    if breaches:
        return None if flag == "maxPaths" and 0 < rows < total else f"expected part of {total} rows, flagged: {rows}, {flag}"
    return None if rows == total and flag is None else f"expected {total} rows, got {rows}, truncated: {flag}"


def summary(seconds):
    ms = [s * 1000 for s in seconds]
    return {"median_ms": round(statistics.median(ms), 1), "min_ms": round(min(ms), 1), "max_ms": round(max(ms), 1)}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--fuse", default="http://localhost:8888/fuse")
    ap.add_argument("--opensearch", default="http://localhost:9200")
    ap.add_argument("--runs", type=int, default=9, help="measured runs of each setting (default 9)")
    ap.add_argument("--warmup", type=int, default=3, help="runs of each setting before them, not reported (default 3)")
    ap.add_argument("--timeout", type=int, default=600, help="seconds to wait for one answer")
    ap.add_argument("--on-breach", choices=("fail", "truncate"), default="fail")
    ap.add_argument("--out", help="write every run to this JSON file")
    a = ap.parse_args()

    adjacency = doc_queries._adjacency(doc_queries._relationships(a.opensearch, "idx_fire_*"))
    results, wrong = [], 0
    print("| Query | Cursor | Paths per level | Setting | HTTP | Rows | Median ms | Min to max ms |\n|---|---|---|---|---|---|---|---|")
    for dragon, name, hops, cursor, settings in CASES:
        levels = level_sizes(doc_queries._paths(adjacency, dragon, 1, hops), hops)
        seen = {s: {"seconds": [], "status": None, "rows": None, "bytes": None} for s in settings}
        for i in range(-a.warmup, a.runs):
            first = i % len(settings)  # each setting goes first in turn
            for setting in settings[first:] + settings[:first]:
                body = request_body(cypher(name, hops), cursor, SETTINGS[setting], a.on_breach)
                status, raw, seconds = timed_post(a.fuse, body, a.timeout)
                answer = json.loads(raw)
                bad = problem(status, answer, cursor, levels, SETTINGS[setting], a.on_breach)
                if bad:
                    wrong += 1
                    print(f"WRONG {name} *1..{hops} {cursor} {setting}: {bad}", file=sys.stderr)
                http("DELETE", f"{a.fuse}/query/{body['id']}")  # not timed; the engine keeps a query until its TTL
                if i >= 0:
                    run = seen[setting]
                    run["seconds"].append(seconds)
                    run.update(status=status, bytes=len(raw),
                               rows=rows_in(doc_queries.page_of(answer), cursor) if status < 300 else None)
        for setting, run in seen.items():
            run.update(summary(run["seconds"]))
            print(f"| {name} *1..{hops} | {cursor} | {levels} | {setting} | {run['status']} | {run['rows']} | "
                  f"{run['median_ms']} | {run['min_ms']} to {run['max_ms']} |", flush=True)
        results.append({"dragon": name, "hops": hops, "cursor": cursor, "levels": levels, "settings": seen})
    if a.out:
        with open(a.out, "w") as f:
            json.dump({"runs": a.runs, "warmup": a.warmup, "on_breach": a.on_breach, "cases": results}, f, indent=1)
    print("ALL ANSWERS RIGHT" if not wrong else f"{wrong} wrong answers")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
