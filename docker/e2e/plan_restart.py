#!/usr/bin/env python3
"""Q60: a query saved with its plan answers a new cursor after an engine restart with the rows it answered before.

Posts one Cypher query per aggregation the engine runs (each count filter operator, two of them combined, distinct) and
one without, reads all their rows, restarts the engine with --restart-cmd, and requires a new cursor on each saved query
to return the same rows. Needs the tutorial data (load_tutorial.py).

    python3 docker/e2e/plan_restart.py --restart-cmd "docker restart dragons-graph"

Deletes its queries. Python 3 standard library only.
"""
import argparse, json, os, subprocess, sys, time, urllib.error

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from load_tutorial import http  # noqa: E402
from provider_restart import wait_healthy  # noqa: E402

KNOW = "MATCH (a:Person)-[k:Know]->(b:Person) WHERE {} RETURN *"
QUERIES = {
    "no-aggregation": "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *",
    "count-gt": KNOW.format("count(k) > 15"),
    "count-ge": KNOW.format("count(k) >= 15"),
    "count-lt": KNOW.format("count(k) < 5"),
    "count-le": KNOW.format("count(k) <= 5"),
    "count-eq": KNOW.format("count(k) = 16"),
    "count-ne": KNOW.format("count(k) <> 16"),
    "count-and": KNOW.format("count(k) > 15 AND count(k) < 17"),
    "count-or": KNOW.format("count(k) < 5 OR count(k) > 20"),
    "count-and-filter": KNOW.format("count(k) > 10 AND b.gender = 'FEMALE'"),
    "distinct": "MATCH (a:Dragon)-[f:Fire]->(b:Dragon) RETURN a, distinct(f), b",
}


def rows(fuse, query_id):
    """every row of a new cursor on a saved query, in a fixed order; the engine's error when it refuses"""
    try:
        cursor = http("POST", f"{fuse}/query/{query_id}/cursor", {"cursorType": "paths"})["data"]["resourceId"]
        pages = f"{fuse}/query/{query_id}/cursor/{cursor}/page"
        page = http("POST", pages, {"pageSize": 100000})["data"]["resourceId"]
        answer = http("GET", f"{pages}/{page}/data")
    except urllib.error.HTTPError as e:
        return f"HTTP {e.code}: {e.read().decode(errors='replace')[:400]}"
    return sorted(json.dumps(row, sort_keys=True) for row in answer.get("data", answer)["assignments"])


def said(answer):
    return answer if isinstance(answer, str) else f"{len(answer)} rows"


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--restart-cmd", required=True)
    a = p.parse_args(argv)

    ids = {name: f"plan-restart-{name}-{int(time.time())}" for name in QUERIES}
    posted = []
    try:
        for name, query in QUERIES.items():
            http("POST", f"{a.fuse}/query/cypher", {"id": ids[name], "name": name, "type": "cypher", "ontology": "Dragons",
                                                    "ttl": 3600000, "query": query})
            posted.append(ids[name])
        before = {name: rows(a.fuse, i) for name, i in ids.items()}
        subprocess.run(a.restart_cmd, shell=True, check=True)
        wait_healthy(a.fuse)
        after = {name: rows(a.fuse, i) for name, i in ids.items()}
    finally:
        for i in posted:
            http("DELETE", f"{a.fuse}/query/{i}")

    failed = 0
    for name in QUERIES:
        ok = isinstance(before[name], list) and len(before[name]) > 0 and after[name] == before[name]
        failed += not ok
        print(f"{'PASS' if ok else 'FAIL'}  {name}: {said(before[name])} before the restart, {said(after[name])} after")
    print("ALL PASS" if not failed else f"{failed} not passing")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
