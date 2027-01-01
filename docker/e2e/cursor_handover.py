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
  in Time as on a scroll, and their Point in Time is deleted once they have read the last row, not before; the graph
  cursor then repeats its graph once and answers a page without rows (Q104);
- so does a graph hierarchy cursor asked for one page size again and again (Q96b), up to a page without rows;
- a cursor without a Point in Time, or whose Point in Time is gone, is refused with 409 and no Retry-After;
- an async projection whose engine is killed halfway is refused by engine 2 while the lease runs, then run again there:
  it ends done with the documents and row numbers of the first run, the rows of its snapshot, none twice or missing, also
  past the ttl of its query; one that reads other rows the second time ends failed; one on a scroll stays refused.

Needs the tutorial data (load_tutorial.py), and waits out the engines' cursor lease (30 s by default) three times.

    python3 docker/e2e/cursor_handover.py --fuse http://localhost:8888/fuse --other http://localhost:8890/fuse \\
        --restart-cmd "docker restart dragons-graph" --kill-cmd "docker kill dragons-graph"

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
KILLED = 20_000  # rows of the projection whose engine is killed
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


def post_query(fuse, name, query, ontology="Dragons", ttl=3600000):
    query_id = f"handover-{name}-{RUN}"
    http("POST", f"{fuse}/query/cypher", {"id": query_id, "name": query_id, "type": "cypher", "ontology": ontology,
                                          "ttl": ttl, "query": query})
    return query_id


def open_cursor(fuse, query_id, cursor_type="paths", consistent=True, **options):
    data = http("POST", f"{fuse}/query/{query_id}/cursor", {"cursorType": cursor_type, "consistent": consistent, **options})["data"]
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


def hierarchy_pages(fuse, opensearch, query_id, cursor, size, most=6):
    """the entity ids in each page, up to the page without rows a client stops at, and the cursor's state after each"""
    pages, states = [], []
    while len(pages) < most and (not pages or pages[-1]):
        rows = [json.loads(row) for row in next_page(fuse, query_id, cursor, size, "nextPageData")]
        pages.append([entity.get("id") or entity.get("eID") for row in rows for entity in row["entities"]])
        states.append(saved_cursor(opensearch, query_id, cursor)["state"])
    return pages, states


def load_many(opensearch, rows=MANY):
    bulk = "".join(f'{{"index":{{"_id":"{i}"}}}}\n{{"probeId":"p{i}","name":"probe {i}"}}\n' for i in range(rows))
    loaded = http("POST", f"{opensearch}/{INDEX}/_bulk?refresh=true", bulk.encode())
    check(f"{rows} rows to read", not loaded["errors"])


def start_projection(fuse, query_id, size, consistent=True):
    cursor = http("POST", f"{fuse}/query/{query_id}/cursor",
                  {"cursorType": "projection", "async": True, "consistent": consistent})["data"]["resourceId"]
    http("POST", f"{fuse}/query/{query_id}/cursor/{cursor}/page", {"pageSize": size})
    return cursor


def progress_of(fuse, query_id, until=lambda progress: False):
    """the projection's progress once it has ended, or ``until`` is true of it"""
    end = time.time() + 400
    while True:
        try:
            progress = http("GET", f"{fuse}/query/{query_id}/projection/progress")["data"]
        except urllib.error.HTTPError as e:
            if e.code != 404:
                raise
            return {"state": "not run on this engine", "rows": 0, "errors": 0}  # it refused the page that starts it
        if progress["state"] != "running" or until(progress) or time.time() > end:
            return progress
        time.sleep(0.5)


def told(progress):
    return f"{progress['state']}, {progress['rows']} rows, {progress.get('error', '')[:200]}"


def reads_to_the_end(fuse, opensearch, query):
    """Q96, Q96b: the page of a graph, graph hierarchy or async projection cursor is shorter than asked, whatever rows are left"""
    load_many(opensearch)
    before = open_points_in_time(opensearch)
    for paging, consistent in (("Point in Time", True), ("scroll", False)):
        query_id = query(f"end-graph-{consistent}", "MATCH (p:Probe) RETURN p", NAME)
        expected = [*range(4000, MANY, 4000), MANY, MANY]
        cursor = open_cursor(fuse, query_id, "graph", consistent)
        sizes, states = graph_sizes(fuse, opensearch, query_id, cursor, 4000)
        check(f"graph on a {paging}: every page answers, done with the last row", sizes == expected
              and states == ["open"] * (len(sizes) - 2) + ["done"] * 2, f"{sizes} {states}")
        after = next_page(fuse, query_id, cursor, 4000, "nextPageData")
        check(f"graph on a {paging}: a page without rows after the one that added nothing", after == [], f"{len(after)} rows")

        query_id = query(f"end-hierarchy-{consistent}", "MATCH (p:Probe) RETURN p", NAME)
        # Q106: maxNodes is above each page and below all the rows
        cursor = open_cursor(fuse, query_id, "graphHierarchy", consistent, countTags=["p"], budget={"maxNodes": 6000})
        pages, states = hierarchy_pages(fuse, opensearch, query_id, cursor, 4000)
        sizes = [len(page) for page in pages]
        check(f"graph hierarchy on a {paging}: one page size reaches the end, every row once", sizes == [4000, 4000, MANY - 8000, 0]
              and len({i for page in pages for i in page}) == MANY and states == ["open"] * 2 + ["done"] * 2, f"{sizes} {states}")

        cursor = open_cursor(fuse, query_id, "graphHierarchy", consistent, countTags=["p"], budget={"maxNodes": 6000})
        e, said = refusal(lambda: next_page(fuse, query_id, cursor, MANY, "nextPageData"))
        check(f"graph hierarchy on a {paging}: a page of more than maxNodes is refused", e is not None and e.status == 422
              and "maxNodes=6000" in said, said)
        http("DELETE", f"{fuse}/query/{query_id}/cursor/{cursor}")  # with its Point in Time: a refused cursor stays open

        query_id = query(f"end-projection-{consistent}", "MATCH (p:Probe) RETURN p", NAME)
        cursor = start_projection(fuse, query_id, 1000, consistent)
        progress = progress_of(fuse, query_id)
        state = saved_cursor(opensearch, query_id, cursor)["state"]
        check(f"async projection on a {paging}: every row is saved", progress["state"] == state == "done"
              and progress["rows"] == MANY, f"cursor {state}, {told(progress)}")
        http("DELETE", f"{fuse}/query/{query_id}/projection")
    end = time.time() + 10
    while open_points_in_time(opensearch) > before and time.time() < end:
        time.sleep(0.5)  # the engine doesn't wait for the deletion
    left = open_points_in_time(opensearch) - before
    check("no Point in Time is left open", left == 0, f"{left} more than before")
    http("DELETE", f"{opensearch}/{INDEX}")


def whole_search_again(opensearch, body, tries=15):
    """The hits of a search of every projection index. The projection indices are made and written while this runs, so a shard can be
    unavailable for a moment; http() refuses such an answer as partial (Q116): wait and ask again, never count it."""
    for attempt in range(tries):
        try:
            return http("POST", f"{opensearch}/projection*/_search", body)["hits"]["hits"]
        except RuntimeError:
            if attempt == tries - 1:
                raise
            time.sleep(2)


def saved_rows(opensearch, query_id):
    """the documents a query's projections saved: id -> (row number, cursor id, the probe in it)"""
    http("POST", f"{opensearch}/projection*/_refresh")
    rows, after = {}, None
    while True:
        body = {"size": 5000, "query": {"term": {"queryId": query_id}}, "sort": [{"rowId": {"order": "asc", "unmapped_type": "long"}}, {"_id": "asc"}]}   # an index without rowId (the shared "projection") would fail its shard (Q116)
        hits = whole_search_again(opensearch, {**body, **({"search_after": after} if after else {})})
        if not hits:
            return rows
        after = hits[-1]["sort"]
        rows.update((hit["_id"], (hit["_source"]["rowId"], hit["_source"]["cursorId"], json.dumps(hit["_source"]["Probe"], sort_keys=True)))
                    for hit in hits)


def projection_takeover(one, two, opensearch, query, kill_cmd):
    """engine 1 is killed while it runs projections; it stays down"""
    load_many(opensearch, KILLED)
    text, ttl = "MATCH (p:Probe) RETURN p", 45000
    moved = query("projection-moved", text, NAME, ttl)
    changed, scroll, graph = (query(f"projection-{name}", text, NAME) for name in ("changed", "scroll", "graph"))
    # pages of one row: slow enough to be killed halfway
    moved_cursor = start_projection(one, moved, 1)
    started = time.time()
    changed_cursor = start_projection(one, changed, 1)
    scroll_cursor, graph_cursor = start_projection(one, scroll, 1000, False), open_cursor(one, graph, "graph")
    # the saved expiry moves after a third of a lease (10 s), and the Point in Time's with it, so once before the engine
    # is gone. Its only search was at the start: 10,000 rows are read ahead
    halfway = [progress_of(one, query_id, lambda p: p["rows"] >= 1000 and time.time() > started + 13) for query_id in (moved, changed)]
    check("both projections are running", all(p["state"] == "running" and 1000 <= p["rows"] < KILLED for p in halfway),
          " | ".join(told(p) for p in halfway))
    refused_for_now("engine 1 runs the projection, engine 2 is asked for a page", lambda: next_page(two, moved, moved_cursor, 2))
    subprocess.run(kill_cmd, shell=True, check=True)
    wait = refused_for_now("the same right after engine 1 was killed", lambda: next_page(two, moved, moved_cursor, 2))
    lease_over = time.time() + wait + 1
    for name, query_id, cursor in (("projection on a scroll", scroll, scroll_cursor), ("graph cursor", graph, graph_cursor)):
        refused_for_good(f"a {name}", lambda: next_page(two, query_id, cursor, 2), "Point in Time")
    first_run = saved_rows(opensearch, moved)
    check("engine 1 saved some of the rows", 1000 <= len(first_run) < KILLED, f"{len(first_run)}")
    for i in range(100):
        http("DELETE", f"{opensearch}/{INDEX}/_doc/{i}")
        http("PUT", f"{opensearch}/{INDEX}/_doc/{KILLED + i}", {"probeId": f"p{KILLED + i}", "name": "added later"})
    http("POST", f"{opensearch}/{INDEX}/_refresh")
    # a Point in Time never changes: give this cursor one of the changed index
    pit = http("POST", f"{opensearch}/{INDEX}/_search/point_in_time?keep_alive=10m")["pit_id"]
    http("POST", f"{opensearch}/fuse_system/_update/{changed}%2F{changed_cursor}", {"doc": {"pointInTime": pit}})
    # past the ttl since that search by more than the sweep of expired Points in Time takes (OS_KEEP_ALIVE_INTERVAL=1s
    # in CI), and short of the ttl since the expiry moved
    time.sleep(max(0, lease_over - time.time(), started + ttl / 1000 + 5 - time.time()))

    e, said = refusal(lambda: next_page(two, moved, moved_cursor, 500))
    check("after the lease, and the ttl of its query, engine 2 runs the projection again", e is None and said == "0 rows", said)
    progress = progress_of(two, moved)
    state = saved_cursor(opensearch, moved, moved_cursor)["state"]
    check("it ends done with every row", progress["state"] == state == "done" and progress["rows"] == KILLED
          and progress["errors"] == 0, f"cursor {state}, {told(progress)}")
    rows = saved_rows(opensearch, moved)
    check("each row once, numbered without gaps, all by one cursor", len(rows) == KILLED
          and sorted(row[0] for row in rows.values()) == list(range(KILLED)) and {row[1] for row in rows.values()} == {moved_cursor},
          f"{len(rows)} documents")
    check("the rows of the first run are the same documents", all(rows.get(i) == row for i, row in first_run.items()), f"{len(first_run)} rows")
    probes = {json.loads(row[2])[0]["name"] for row in rows.values()}
    check("rows written and deleted meanwhile don't show", probes == {f"probe {i}" for i in range(KILLED)}, f"{len(probes)} names")
    e, said = refusal(lambda: next_page(two, moved, moved_cursor, 2))
    check("asked again, it answers an empty page and is not run again", e is None and said == "0 rows"
          and progress_of(two, moved)["rows"] == KILLED, said)

    e, said = refusal(lambda: next_page(two, changed, changed_cursor, 2))
    check("a projection whose rows changed is accepted", e is None, said)
    progress = progress_of(two, changed)
    state = saved_cursor(opensearch, changed, changed_cursor)["state"]
    check("it ends failed, never done", progress["state"] == state == "failed" and "gave other rows" in progress.get("error", ""),
          f"cursor {state}, {told(progress)}")
    refused_for_good("and stays failed", lambda: next_page(two, changed, changed_cursor, 2), "its projection failed")
    for query_id in (moved, changed, scroll):
        http("DELETE", f"{two}/query/{query_id}/projection")
    http("DELETE", f"{opensearch}/{INDEX}")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="engine 1")
    p.add_argument("--other", default="http://localhost:8890/fuse", help="engine 2, on the same OpenSearch")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--restart-cmd", required=True, help="restarts engine 1, or starts it when it was killed")
    p.add_argument("--kill-cmd", required=True, help="kills engine 1 at once")
    a = p.parse_args(argv)
    one, two, posted = a.fuse, a.other, []

    def query(name, text, ontology="Dragons", ttl=3600000):
        posted.append(post_query(one, name, text, ontology, ttl))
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

        http("DELETE", f"{a.opensearch}/{INDEX}")
        try:
            projection_takeover(one, two, a.opensearch, query, a.kill_cmd)
        finally:
            subprocess.run(a.restart_cmd, shell=True, check=True)
            wait_healthy(one)
    except Refused as e:
        check("no other refusal", False, str(e))
    finally:
        for url in [f"{one}/query/{query_id}" for query_id in posted] + [f"{a.opensearch}/{INDEX}"]:
            try:
                http("DELETE", url)
            except urllib.error.HTTPError:
                pass  # the query expired, or the run failed before it made the index

    print("ALL PASS" if not failed else f"{failed} not passing")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
