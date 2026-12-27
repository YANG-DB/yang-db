#!/usr/bin/env python3
"""F35.3b: a cursor opened on one engine continues on another, or after a restart, with no row twice and none missing.

Two engines on one OpenSearch, without a load balancer: the script says which engine it asks. It requires that

- two engines that make cursors on one saved query at the same time never give the same cursor id;
- a cursor on a Point in Time ("consistent": true) that engine 1 just served is refused by engine 2 with 409 and a
  Retry-After, on both next-page routes;
- after that time engine 2 goes on with it, and all its rows are the rows one engine returns alone (paths, forwardPaths,
  csv and subgraph cursors, one hop, two hops, a count filter, variable length);
- engine 1, which still has its iterator, is then refused; at the end it answers the empty page a client stops at;
- of two engines asked at once for a cursor nobody holds, one answers;
- rows written or deleted after the cursor was opened don't show on the other engine;
- a cursor continues after engine 1 restarted, on both engines; a page asked for with a different size works;
- on one engine (Q96), a graph cursor and an async projection read more rows than one search returns, as many on a Point
  in Time as on a scroll, and their Point in Time is deleted once they have read the last row, not before;
- a cursor without a Point in Time, or whose Point in Time is gone, is refused with 409 and no Retry-After.

Needs the tutorial data (load_tutorial.py), and waits out the engines' cursor lease (30 s by default) twice.

    python3 docker/e2e/cursor_handover.py --fuse http://localhost:8888/fuse --other http://localhost:8890/fuse \\
        --restart-cmd "docker restart dragons-graph"

Deletes its queries and its index; leaves the ontology CursorHandover registered. Python 3 standard library only.
"""
import argparse, json, os, subprocess, sys, time, urllib.error
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from load_tutorial import http  # noqa: E402
from provider_restart import wait_healthy  # noqa: E402

RUN = int(time.time())
TWO_HOPS = "MATCH (p:Person)-[o:Own]->(d:Dragon)-[f:Fire]->(e:Dragon) RETURN *"
#        name            query                                                                 cursor type     page size
CASES = [("one-hop", "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *", "paths", 37),
         ("two-hops", TWO_HOPS, "paths", 501),
         ("forward", TWO_HOPS, "forwardPaths", 503),
         ("csv", "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN p.firstName, d.name", "csv", 41),
         ("subgraph", TWO_HOPS, "subgraph", 499),
         ("count-filter", "MATCH (a:Person)-[k:Know]->(b:Person) WHERE count(k) > 15 RETURN *", "paths", 53),
         ("levels", "MATCH (a:Person)-[k:Know*1..2]->(b:Person) WHERE a.gender = 'FEMALE' RETURN *", "paths", 211)]
NAME, INDEX, DOCS = "CursorHandover", "cursor-handover-docs", 25
MANY = 10_500  # more than opensearch.scroll_size (10,000): a scan needs a second search
ONTOLOGY = {"ont": NAME, "relationshipTypes": [], "enumeratedTypes": [], "compositeTypes": [],
            "entityTypes": [{"eType": "Probe", "name": "Probe", "metadata": ["id", "type"], "properties": ["name"]}],
            "properties": [{"pType": "id", "name": "id", "type": "string"}, {"pType": "type", "name": "type", "type": "string"},
                           {"pType": "name", "name": "name", "type": "string"}]}
PROVIDER = {"ontology": NAME, "relations": [], "entities": [
    {"type": "Probe", "partition": "static", "mapping": "Event", "idField": "probeId", "props": {"values": [INDEX]}}]}

failed = 0


def check(name, ok, said=""):
    global failed
    failed += not ok
    print(f"{'PASS' if ok else 'FAIL'}  {name}{f': {said}' if said else ''}", flush=True)


class Refused(Exception):
    """an answer that is not 2xx: its status, Retry-After (seconds, or None) and error text"""

    def __init__(self, e):
        text = e.read().decode(errors="replace")
        self.status, self.retry_after = e.code, e.headers.get("Retry-After")
        try:
            body = json.loads(text)
            error = body.get("error") or body["data"]["error"]
            text, self.field = error.get("message") or error.get("errorDescription"), error.get("retryAfterSeconds")
        except (ValueError, KeyError, TypeError, AttributeError):
            self.field = None
        super().__init__(f"HTTP {e.code}, Retry-After {self.retry_after}: {text[:300]}")


def post_query(fuse, name, query, ontology="Dragons"):
    query_id = f"handover-{name}-{RUN}"
    http("POST", f"{fuse}/query/cypher", {"id": query_id, "name": query_id, "type": "cypher", "ontology": ontology,
                                          "ttl": 3600000, "query": query})
    return query_id


def open_cursor(fuse, query_id, cursor_type="paths", consistent=True):
    data = http("POST", f"{fuse}/query/{query_id}/cursor", {"cursorType": cursor_type, "consistent": consistent})["data"]
    return data["resourceId"]


def rows_of(data):
    """a page's rows as text; a subgraph page's rows are the nodes and edges it adds"""
    found = data.get("assignments") or data.get("csvLines") or data.get("nodes", []) + data.get("edges", [])
    return [json.dumps(row, sort_keys=True) for row in found]


def next_page(fuse, query_id, cursor, size, route="page"):
    """the next page's rows; ``route``: the page route, or nextPageData"""
    pages = f"{fuse}/query/{query_id}/cursor/{cursor}"
    try:
        if route == "nextPageData":
            return rows_of(http("GET", f"{pages}/nextPageData?pageSize={size}&deletePage=false")["data"])
        page = http("POST", f"{pages}/page", {"pageSize": size})["data"]["resourceId"]
        answer = http("GET", f"{pages}/page/{page}/data")
        return rows_of(answer.get("data", answer))
    except urllib.error.HTTPError as e:
        raise Refused(e) from None


def rest(fuse, query_id, cursor, size):
    """every row left, up to the empty page a client stops at"""
    rows = []
    while True:
        page = next_page(fuse, query_id, cursor, size)
        if not page:
            return rows
        rows += page


def refusal(ask):
    try:
        return None, f"{len(ask())} rows"
    except Refused as e:
        return e, str(e)


def refused_for_now(name, ask):
    """409 with the same hint, 1 to 30 s, as header and field"""
    e, said = refusal(ask)
    check(name, e is not None and e.status == 409 and e.retry_after is not None and 1 <= int(e.retry_after) <= 30
          and e.field == int(e.retry_after), said)
    return int(e.retry_after) if e and e.retry_after else 30


def refused_for_good(name, ask, why):
    e, said = refusal(ask)
    check(name, e is not None and e.status == 409 and e.retry_after is None and why in said, said)


def same_rows(name, got, alone):
    extra, missing = Counter(got) - Counter(alone), Counter(alone) - Counter(got)
    check(name, len(alone) > 0 and not extra and not missing, f"{len(got)} rows, {len(alone)} from one engine alone, "
          f"{sum(extra.values())} too many, {sum(missing.values())} missing")


def cursor_ids(one, two, query_id):
    """cursors made on both engines at once on one saved query: every id is another one, and every cursor is saved"""
    with ThreadPoolExecutor(8) as pool:
        ids = list(pool.map(lambda i: open_cursor((one, two)[i % 2], query_id, consistent=i % 4 < 2), range(16)))
    check("two engines never give the same cursor id", len(set(ids)) == len(ids), f"{len(set(ids))} ids for {len(ids)} cursors")


def open_points_in_time(opensearch):
    nodes = http("GET", f"{opensearch}/_nodes/stats/indices/search")["nodes"].values()
    return sum(node["indices"]["search"]["point_in_time_current"] for node in nodes)


def saved_cursor(opensearch, query_id, cursor):
    return http("GET", f"{opensearch}/fuse_system/_doc/{query_id}%2F{cursor}")["_source"]


def graph_sizes(fuse, opensearch, query_id, cursor, size):
    """the entities in each page, up to one that adds none, and the cursor's state after each"""
    sizes, states = [], []
    while len(sizes) < 2 or sizes[-1] != sizes[-2]:
        try:
            page = http("GET", f"{fuse}/query/{query_id}/cursor/{cursor}/nextPageData?pageSize={size}&deletePage=false")["data"]
        except urllib.error.HTTPError as e:
            sizes.append(f"HTTP {e.code}")
            break
        sizes.append(len(page["assignments"][0]["entities"]))
        states.append(saved_cursor(opensearch, query_id, cursor)["state"])
    return sizes, states


def reads_to_the_end(fuse, opensearch, query):
    """Q96: the page of a graph cursor or an async projection is shorter than asked, whatever rows are left"""
    bulk = "".join(f'{{"index":{{"_id":"{i}"}}}}\n{{"probeId":"p{i}","name":"probe {i}"}}\n' for i in range(MANY))
    loaded = http("POST", f"{opensearch}/{INDEX}/_bulk?refresh=true", bulk.encode())
    check(f"{MANY} rows to read", not loaded["errors"])
    before = open_points_in_time(opensearch)
    for paging, consistent in (("Point in Time", True), ("scroll", False)):
        query_id = query(f"end-graph-{consistent}", "MATCH (p:Probe) RETURN p", NAME)
        expected = [*range(4000, MANY, 4000), MANY, MANY]
        sizes, states = graph_sizes(fuse, opensearch, query_id, open_cursor(fuse, query_id, "graph", consistent), 4000)
        check(f"graph on a {paging}: every page answers, done with the last row", sizes == expected
              and states == ["open"] * (len(sizes) - 2) + ["done"] * 2, f"{sizes} {states}")

        query_id = query(f"end-projection-{consistent}", "MATCH (p:Probe) RETURN p", NAME)
        cursor = http("POST", f"{fuse}/query/{query_id}/cursor",
                      {"cursorType": "projection", "async": True, "consistent": consistent})["data"]["resourceId"]
        http("POST", f"{fuse}/query/{query_id}/cursor/{cursor}/page", {"pageSize": 1000})
        progress, end = {"state": "running"}, time.time() + 120
        while progress["state"] == "running" and time.time() < end:
            time.sleep(0.5)
            progress = http("GET", f"{fuse}/query/{query_id}/projection/progress")["data"]
        state = saved_cursor(opensearch, query_id, cursor)["state"]
        check(f"async projection on a {paging}: every row is saved", progress["state"] == state == "done"
              and progress["rows"] == MANY, f"{progress['state']}, {progress['rows']} rows, cursor {state} {progress.get('error', '')[:200]}")
        http("DELETE", f"{fuse}/query/{query_id}/projection")
    end = time.time() + 10
    while open_points_in_time(opensearch) > before and time.time() < end:
        time.sleep(0.5)  # the engine doesn't wait for the deletion
    left = open_points_in_time(opensearch) - before
    check("no Point in Time is left open", left == 0, f"{left} more than before")
    http("DELETE", f"{opensearch}/{INDEX}")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="engine 1")
    p.add_argument("--other", default="http://localhost:8890/fuse", help="engine 2, on the same OpenSearch")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--restart-cmd", required=True, help="restarts engine 1")
    a = p.parse_args(argv)
    one, two, posted = a.fuse, a.other, []

    def query(name, text, ontology="Dragons"):
        posted.append(post_query(one, name, text, ontology))
        return posted[-1]

    try:
        cursor_ids(one, two, query("ids", CASES[0][1]))

        for fuse in (one, two):
            http("POST", f"{fuse}/catalog/ontology", ONTOLOGY)
            http("POST", f"{fuse}/catalog/indexProvider", PROVIDER)
        reads_to_the_end(one, a.opensearch, query)
        for i in range(DOCS):
            http("PUT", f"{a.opensearch}/{INDEX}/_doc/{i}?refresh=true", {"probeId": f"p{i}", "name": f"probe {i}"})

        # what one engine returns alone, then two pages of another cursor on it
        cases = []
        for name, text, cursor_type, size in CASES:
            query_id = query(name, text)
            alone = rest(one, query_id, open_cursor(one, query_id, cursor_type), size)
            cursor = open_cursor(one, query_id, cursor_type)
            read = next_page(one, query_id, cursor, size) + next_page(one, query_id, cursor, size)
            check(f"{name}: rows are left after two pages", len(alone) > len(read), f"{len(read)} of {len(alone)} read")
            cases.append((name, query_id, cursor, size, read, alone))
        probe = query("snapshot", "MATCH (p:Probe) RETURN p", NAME)
        probe_alone = rest(one, probe, open_cursor(one, probe), 5)
        probe_cursor = open_cursor(one, probe)
        probe_read = next_page(one, probe, probe_cursor, 5)
        for i in range(DOCS, DOCS + 10):
            http("PUT", f"{a.opensearch}/{INDEX}/_doc/{i}?refresh=true", {"probeId": f"p{i}", "name": f"probe {i}"})
        for i in range(DOCS):
            http("DELETE", f"{a.opensearch}/{INDEX}/_doc/{i}?refresh=true")
        unread = open_cursor(one, cases[0][1])
        raced = open_cursor(one, cases[0][1])
        raced_read = next_page(one, cases[0][1], raced, 37)
        scroll = open_cursor(one, cases[0][1], consistent=False)
        next_page(one, cases[0][1], scroll, 37)
        expired = open_cursor(one, cases[0][1])
        next_page(one, cases[0][1], expired, 37)

        _, query_id, cursor, size, _, _ = cases[-1]
        refused_for_now("engine 1 holds the cursor, engine 2 is asked for a page", lambda: next_page(two, query_id, cursor, size))
        refused_for_now("the same on nextPageData", lambda: next_page(two, query_id, cursor, size, "nextPageData"))
        wait = refused_for_now("a cursor engine 1 made and never read", lambda: next_page(two, cases[0][1], unread, size))
        refused_for_good("a cursor without a Point in Time", lambda: next_page(two, cases[0][1], scroll, 37), "Point in Time")
        time.sleep(wait + 1)

        for name, query_id, cursor, size, read, alone in cases:
            taken = next_page(two, query_id, cursor, size, "nextPageData")
            refused_for_now(f"{name}: engine 2 took the cursor, engine 1 still has its iterator",
                            lambda: next_page(one, query_id, cursor, size))
            same_rows(f"{name}: two pages from engine 1, the rest from engine 2", read + taken + rest(two, query_id, cursor, size), alone)
            e, said = refusal(lambda: next_page(one, query_id, cursor, size))
            check(f"{name}: past its end, engine 1 answers an empty page", e is None and said == "0 rows", said)
        same_rows("a snapshot: rows written and deleted meanwhile don't show",
                  probe_read + rest(two, probe, probe_cursor, 7), probe_alone)
        same_rows("a cursor engine 1 made and never read", rest(two, cases[0][1], unread, 100), cases[0][5])

        with ThreadPoolExecutor(2) as pool:
            race = list(pool.map(lambda fuse: refusal(lambda: raced_read.extend(next_page(fuse, cases[0][1], raced, 37))
                                                      or [fuse]), (one, two)))
        # engine 1 never lost this one: it may answer first, and is refused only if engine 2 was faster
        check("two engines are asked at once: one answers", sorted(e is None for e, _ in race) == [False, True],
              " | ".join(said for _, said in race))
        winner = (one, two)[race[1][0] is None]
        same_rows("the cursor two engines were asked for", raced_read + rest(winner, cases[0][1], raced, 37), cases[0][5])

        doc = saved_cursor(a.opensearch, cases[0][1], expired)
        http("DELETE", f"{a.opensearch}/_search/point_in_time", {"pit_id": [doc["pointInTime"]]})
        refused_for_good("its Point in Time is gone", lambda: next_page(two, cases[0][1], expired, 37), "expired")

        # engine 1 restarts: a cursor each for engine 1 and engine 2 to go on with
        restarted = []
        for fuse in (one, two):
            for name, query_id, _, size, _, alone in cases:
                cursor = open_cursor(one, query_id, dict((c[0], c[2]) for c in CASES)[name])
                restarted.append((name, fuse, query_id, cursor, size, next_page(one, query_id, cursor, size), alone))
        subprocess.run(a.restart_cmd, shell=True, check=True)
        wait_healthy(one)
        time.sleep(31)
        for name, fuse, query_id, cursor, size, read, alone in restarted:
            same_rows(f"{name}: a page before the restart, the rest from engine {1 if fuse == one else 2}",
                      read + rest(fuse, query_id, cursor, size + 10), alone)
        cursor_ids(one, two, cases[0][1])
    except Refused as e:
        check("no other refusal", False, str(e))
    finally:
        for query_id in posted:
            http("DELETE", f"{one}/query/{query_id}")
        try:
            http("DELETE", f"{a.opensearch}/{INDEX}")
        except urllib.error.HTTPError:
            pass  # the run failed before it made the index

    print("ALL PASS" if not failed else f"{failed} not passing")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
