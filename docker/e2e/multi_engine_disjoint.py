#!/usr/bin/env python3
"""One query's work cut into disjoint queries that run at once on several engines, timed and checked row for row.
Method and results: docs/benchmarks/MULTI_ENGINE_DISJOINT.md.

- project: one projection of every Horse, against N slices of it (a range of a number field each), one slice per engine.
- or:      one OR query read page by page, against one query per branch, one branch per engine.
- exact:   other shapes (traversals, a type union, overlapping branches), for their rows and counts only.

Use a throwaway stack: `load` drops the Dragons data, and `project` deletes projection_dragons before every run.

    python3 docker/e2e/multi_engine_disjoint.py load --rows 600000
    python3 docker/e2e/multi_engine_disjoint.py project --engines http://localhost:8881/fuse,http://localhost:8882/fuse
    python3 docker/e2e/multi_engine_disjoint.py or --engines ... --containers engine1,engine2,opensearch --out or.json

Restart the engines before each command: once an engine is up for 30 minutes, deleting a query answers 500.
--containers adds each container's CPU time, read from its cgroup with `docker exec`. Exits non-zero when a row is
missing, repeated or unexpected. Python 3 standard library only.
"""
import argparse, collections, csv, io, json, statistics, subprocess, sys, threading, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor

import load_tutorial
from doc_queries import page_of, scan
from load_tutorial import http

FIRST_ID = 10_000_000  # the generated rows' ids, far from the tutorial's
FIRST_WEIGHT = 1_000   # the tutorial's horses weigh less
PAGE = 5_000
INDEX = "projection_dragons"
FIELDS = ("name", "weight", "maxSpeed", "distance")


# --- pure logic, tested by test_multi_engine_disjoint.py -------------------------------------------------------------

def split_range(low, high, parts):
    """the parts - 1 inner bounds that cut [low, high) into near-equal ranges"""
    if parts < 1 or high - low < parts:
        raise ValueError(f"cannot cut [{low}, {high}) into {parts} ranges")
    return [low + (high - low) * i // parts for i in range(1, parts)]


def slice_conditions(field, bounds):
    """One condition per slice. Neighbours share a bound (`<` and `>=`) and the outer slices are open, so each value is in
    exactly one slice. A row without the field is in none: only the check against the stored rows finds that."""
    if not bounds:
        return []
    edges = [None, *bounds, None]
    return [" AND ".join(([f"{field} >= {low}"] if low is not None else []) + ([f"{field} < {high}"] if high is not None else []))
            for low, high in zip(edges, edges[1:])]


def compare(expected, parts):
    """Rows missing from the parts, unexpected in them, repeated inside one part, and shared by several parts."""
    if not expected:
        raise ValueError("no rows to compare with: is the data loaded?")
    counts = [collections.Counter(p) for p in parts]
    expected, found = set(expected), set().union(*counts)
    return {"missing": len(expected - found), "unexpected": len(found - expected),
            "repeated": sum(sum(c.values()) - len(c) for c in counts),
            "shared": sum(len(c) for c in counts) - len(found)}


def is_exact(difference):
    """nothing differs; an answer with no rows at all proves nothing, so compare() refuses an empty expectation"""
    return not any(difference.values())


def merge(parts):
    """the parts' rows, each once, in the order first seen: what a client does when branches may overlap"""
    return list(dict.fromkeys(row for part in parts for row in part))


def horse_key(source):
    """a Horse's id and fields as text, the same from its own index and from a saved row"""
    return (str(source["id"]), *(str(source.get(f)) for f in FIELDS))


def answer_key(row):
    """a row of a paths answer: its elements by tag, type and id, with the values of its entities"""
    entities = [("e", e.get("tag") or e["eTag"][0], e["eType"], str(e["id"]),
                 tuple(sorted((p["pType"], str(p["value"])) for p in e.get("properties") or []))) for e in row.get("entities") or []]
    relations = [("r", r.get("tag") or r.get("rTag"), str(r.get("id") or r.get("rID"))) for r in row.get("relationships") or []]
    return tuple(sorted(entities, key=str) + sorted(relations, key=str))


def identity(row):
    """an answer_key without the entities' values: the matched elements alone"""
    return tuple(element[:4] for element in row)


def summary(runs):
    """medians of the runs' numbers, and the fastest and slowest wall time"""
    walls = [r["seconds"] for r in runs]
    cpu = {c: round(statistics.median(r["cpu"][c] for r in runs), 2) for c in runs[0]["cpu"]}
    return {"seconds": round(statistics.median(walls), 2), "min": round(min(walls), 2), "max": round(max(walls), 2),
            "rows": runs[0]["rows"], "rows_per_second": round(runs[0]["rows"] / statistics.median(walls)), "cpu": cpu,
            "queue": max(r["queue"] for r in runs), "rejected": sum(r["rejected"] for r in runs)}


# --- measuring -------------------------------------------------------------------------------------------------------

class Meter:
    """CPU seconds of each container, and OpenSearch's search and write queues, while the block runs"""

    def __init__(self, opensearch, containers):
        self.opensearch, self.containers = opensearch, containers

    def _cpu(self):
        used = {}
        for c in self.containers:
            stat = subprocess.run(["docker", "exec", c, "cat", "/sys/fs/cgroup/cpu.stat"], capture_output=True, text=True, check=True)
            used[c] = int(dict(line.split() for line in stat.stdout.splitlines())["usage_usec"]) / 1e6
        return used

    def _pools(self):
        node = next(iter(http("GET", f"{self.opensearch}/_nodes/stats/thread_pool")["nodes"].values()))
        pools = [node["thread_pool"][p] for p in ("search", "write")]
        return max(p["queue"] for p in pools), sum(p["rejected"] for p in pools)

    def _sample(self):
        while not self.stop.wait(0.5):
            self.queue = max(self.queue, self._pools()[0])

    def __enter__(self):
        self.queue, self.stop, self.started = 0, threading.Event(), time.time()  # the start, to match the engines' logs
        self.rejected_before, self.cpu_before = self._pools()[1], self._cpu()
        self.sampler = threading.Thread(target=self._sample)
        self.sampler.start()
        return self

    def __exit__(self, *_):
        self.stop.set()  # first: when a container has died, the next line raises, and the sampler would run on
        cpu = self._cpu()
        self.sampler.join()
        self.cpu = {c: cpu[c] - self.cpu_before[c] for c in cpu}
        self.rejected = self._pools()[1] - self.rejected_before


def body_of(query, cursor, **options):
    name = f"disjoint-{time.time_ns()}-{threading.get_ident()}"
    return {"id": name, "name": name, "type": "cypher", "ontology": "Dragons", "query": query,
            "createCursorRequest": {"cursorType": cursor, "createPageRequest": {"pageSize": PAGE}, **options}}


def project(fuse, query):
    """saves the query's rows in the background and waits for the end; returns its progress record"""
    body = body_of(query, "projection", **{"async": True})
    http("POST", f"{fuse}/query/cypher", body)
    while True:
        progress = http("GET", f"{fuse}/query/{body['id']}/projection/progress")["data"]
        if progress["state"] != "running":
            break
        time.sleep(0.2)
    http("DELETE", f"{fuse}/query/{body['id']}")  # else its memory of the rows seen stays in the heap until the query expires
    if progress["state"] != "done" or progress["errors"] or progress.get("truncated"):
        raise RuntimeError(f"the projection did not end cleanly: {json.dumps(progress)[:500]}")
    return progress


def raw(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body else None, method=method,
                                     headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=600) as r:
        return r.read()


def read_pages(fuse, query):
    """every page of a paths cursor as it came: parsing is left out, since one Python client would parse branch after branch"""
    body = body_of(query, "paths")
    pages = [raw("POST", f"{fuse}/query/cypher", body)]
    while b'"assignments":[{' in pages[-1]:
        pages.append(raw("GET", f"{fuse}/query/{body['id']}/cursor/1/nextPageData?pageSize={PAGE}&deletePage=true"))
    http("DELETE", f"{fuse}/query/{body['id']}")
    return pages


def rows_of(pages):
    rows = []
    for page in pages:
        answer = json.loads(page)
        data = page_of(answer) or answer["data"]  # the first page comes inside the created query
        rows += [answer_key(r) for r in data.get("assignments") or []]
    return rows


def counted(fuse, query):
    """the count cursor's answer, {type: elements}"""
    body = body_of(query, "count")
    answer = http("POST", f"{fuse}/query/cypher", body)
    http("DELETE", f"{fuse}/query/{body['id']}")
    total = collections.Counter()
    for row in page_of(answer).get("assignments") or []:
        total.update({k: v for k, v in row.items() if k != "id"})
    return dict(total)


def at_once(work, engines, queries):
    """Runs the queries at the same time, each on its engine; returns the seconds until the last ends, and the results.
    A second query to one engine starts 0.1 s later: two translated at the same moment could answer 500 up to 0.22.1 (KNOWN_ISSUES Q82)."""
    def start_one(i):
        time.sleep(0.1 * engines[:i].count(engines[i]))
        return work(engines[i], queries[i])

    with ThreadPoolExecutor(len(queries)) as pool:
        start = time.perf_counter()
        results = list(pool.map(start_one, range(len(queries))))
        return time.perf_counter() - start, results


# --- the experiments -------------------------------------------------------------------------------------------------

def load(a):
    problems = load_tutorial.load(a.engines[0], a.opensearch, reset=True)
    url = f"{a.engines[0]}/load/ontology/Dragons/csv/load?" + urllib.parse.urlencode(
        {"directive": "INSERT", "type": "vertex", "label": "Horse"})
    for start in range(0, a.rows, 40_000):
        out = io.StringIO()
        writer = csv.writer(out, lineterminator="\n")
        writer.writerow(("id",) + FIELDS)
        for i in range(start, min(start + 40_000, a.rows)):
            writer.writerow((FIRST_ID + i, f"Bulk Horse {i}", FIRST_WEIGHT + i, 10 + i % 30, i % 1000))
        problems += load_tutorial.count_outcomes(http("POST", url, out.getvalue().encode()))[1]
    http("POST", f"{a.opensearch}/horse/_refresh")
    stored, expected = load_tutorial.doc_count(a.opensearch, "horse"), a.rows + load_tutorial.rows(f"{load_tutorial.CSV_DIR}/horses.csv")
    problems += stored != expected
    print(f"{stored} horses of {expected}, {problems} problems")
    return problems


def project_cases(engines, rows):
    """{name: (engine of each query, queries)}: weight grows with the load order, distance repeats every 1,000 rows"""
    every = "MATCH (h:Horse) RETURN *"
    cases = {"1 projection": (engines[:1], [every])}
    for field, name, low, high in (("weight", "in load order", FIRST_WEIGHT, FIRST_WEIGHT + rows), ("distance", "interleaved", 0, 1000)):
        for n in range(2, len(engines) + 1):
            queries = [f"MATCH (h:Horse) WHERE {c} RETURN *" for c in slice_conditions(f"h.{field}", split_range(low, high, n))]
            cases[f"{n} slices {name}, {n} engines"] = (engines[:n], queries)
            if n == 2:  # an engine runs two background projections at a time (fuse.projection.async.threads)
                cases[f"2 slices {name}, 1 engine"] = (engines[:1] * 2, queries)
    return cases


def or_cases(engines):
    """10% of the generated rows per branch"""
    branches = ["h.distance < 100", "(h.distance >= 400 AND h.distance < 500)", "h.distance >= 900"]
    cases = {}
    for n in range(2, len(branches) + 1):
        single = " OR ".join(branches[:n])
        queries = [f"MATCH (h:Horse) WHERE {b.strip('()')} RETURN *" for b in branches[:n]]
        cases[f"{n} branches, one OR query"] = (engines[:1], [f"MATCH (h:Horse) WHERE {single} RETURN *"])
        cases[f"{n} branches, {n} queries, 1 engine"] = (engines[:1] * n, queries)
        if len(engines) >= n:
            cases[f"{n} branches, {n} queries, {n} engines"] = (engines[:n], queries)
    return cases


def measure(a, cases, work, prepare, rows_by_query):
    """every case once per round, starting with a different one each round; the first rounds warm up and are not kept"""
    runs, wrong, names = {name: [] for name in cases}, 0, list(cases)
    for i in range(-a.warmup, a.runs):
        first = i % len(names)
        for name in names[first:] + names[:first]:
            engines, queries = cases[name]
            prepare()
            with Meter(a.opensearch, a.containers) as meter:
                seconds, results = at_once(work, engines, queries)
            expected, parts = rows_by_query(name, results)
            difference = compare(expected, parts)
            wrong += not is_exact(difference)
            if i >= 0:
                runs[name].append({"seconds": seconds, "rows": sum(map(len, parts)), "cpu": meter.cpu, "queue": meter.queue,
                                   "rejected": meter.rejected, "started": meter.started, "difference": difference,
                                   "progress": results if isinstance(results[0], dict) else None})
            print(f"round {i} {name}: {seconds:.2f} s, {sum(map(len, parts))} rows, "
                  f"{'exact' if is_exact(difference) else difference}", file=sys.stderr, flush=True)
    report = {name: summary(r) for name, r in runs.items()}
    print("| Case | Median s | Min to max | Rows/s | CPU s | Longest queue | Refused |\n|---|---|---|---|---|---|---|")
    for name, s in report.items():
        print(f"| {name} | {s['seconds']} | {s['min']} to {s['max']} | {s['rows_per_second']} | {s['cpu']} | {s['queue']} | {s['rejected']} |")
    if a.out:
        with open(a.out, "w") as f:
            json.dump({"label": a.label, "summary": report, "runs": runs}, f, indent=1)
    print("EVERY RUN EXACT" if not wrong else f"{wrong} runs with wrong rows")
    return wrong


def run_project(a):
    stored = [horse_key(h) for h in scan(a.opensearch, "horse")]

    def prepare():
        http("DELETE", f"{a.opensearch}/{INDEX}?ignore_unavailable=true")

    def saved(_, progress):
        http("POST", f"{a.opensearch}/{INDEX}/_refresh")
        parts = {p["queryId"]: [] for p in progress}
        for doc in scan(a.opensearch, INDEX):
            parts[doc["queryId"]].append(horse_key(doc["Horse"][0]))
        return stored, list(parts.values())

    return measure(a, project_cases(a.engines, a.rows), project, prepare, saved)


def run_or(a):
    cases = or_cases(a.engines)
    single = {n: rows_of(read_pages(*[x[0] for x in cases[f"{n} branches, one OR query"]])) for n in (2, 3)}
    return measure(a, cases, read_pages, lambda: None, lambda name, pages: (single[int(name[0])], [rows_of(p) for p in pages]))


FIRE = "MATCH (a:Dragon)-[f:Fire]->(b:Dragon)"
TWO_HOPS = FIRE + "-[g:Fire]->(c:Dragon)"
VARIABLE = "MATCH (a:Dragon)-[f:Fire*1..2]->(b:Dragon)"
BY_POWER = slice_conditions("a.power", split_range(10, 96, 3))
# name -> (the single query, its parts)
EXACT_CASES = {
    "one hop, sliced by its start": (FIRE + " RETURN *", [f"{FIRE} WHERE {c} RETURN *" for c in BY_POWER]),
    "the same, the single query with a filter that keeps every start": (
        FIRE + " WHERE a.power >= 0 RETURN *", [f"{FIRE} WHERE {c} RETURN *" for c in BY_POWER]),
    "two hops that may return to a dragon, sliced by their start": (
        TWO_HOPS + " WHERE a.power < 14 RETURN *", [f"{TWO_HOPS} WHERE {c} RETURN *" for c in ("a.power < 12", "a.power >= 12 AND a.power < 14")]),
    "one to two hops, sliced by their start": (
        VARIABLE + " WHERE a.power < 14 RETURN *", [f"{VARIABLE} WHERE {c} RETURN *" for c in ("a.power < 12", "a.power >= 12 AND a.power < 14")]),
    "a union of three types": ("MATCH (n) WHERE n:Dragon OR n:Person OR n:Guild RETURN *",
                               [f"MATCH (n:{t}) RETURN *" for t in ("Dragon", "Person", "Guild")]),
    "two ranges that overlap": ("MATCH (h:Horse) WHERE h.distance < 20 OR (h.distance >= 10 AND h.distance < 30) RETURN *",
                                ["MATCH (h:Horse) WHERE h.distance < 20 RETURN *", "MATCH (h:Horse) WHERE h.distance >= 10 AND h.distance < 30 RETURN *"]),
}


def run_exact(a):
    out = {}
    for name, (query, queries) in EXACT_CASES.items():
        engines = [a.engines[i % len(a.engines)] for i in range(len(queries))]
        single, parts = rows_of(read_pages(a.engines[0], query)), [rows_of(p) for p in at_once(read_pages, engines, queries)[1]]
        out[name] = {"rows": len(single), "parts": [len(p) for p in parts], **compare(single, parts),
                     "elements": compare([identity(r) for r in single], [[identity(r) for r in p] for p in parts]),
                     "merged_equal": sorted(merge(parts), key=str) == sorted(single, key=str),
                     "same_order": merge(parts) == single,
                     "count": counted(a.engines[0], query), "part_counts": [counted(e, q) for e, q in zip(engines, queries)]}
        print(name, json.dumps(out[name]), flush=True)
    if a.out:
        with open(a.out, "w") as f:
            json.dump(out, f, indent=1)
    return sum(r["elements"][k] for r in out.values() for k in ("missing", "unexpected", "repeated"))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("command", choices=("load", "project", "or", "exact"))
    ap.add_argument("--engines", default="http://localhost:8888/fuse", help="the engines' URLs, comma separated")
    ap.add_argument("--opensearch", default="http://localhost:9200")
    ap.add_argument("--containers", default="", help="containers whose CPU time to record, comma separated")
    ap.add_argument("--rows", type=int, default=600_000, help="generated Horse rows (default 600000)")
    ap.add_argument("--runs", type=int, default=3, help="measured runs of each case (default 3)")
    ap.add_argument("--warmup", type=int, default=1, help="runs of each case before them, not reported (default 1)")
    ap.add_argument("--label", default="", help="a note kept in the --out file, such as the CPU limits")
    ap.add_argument("--out", help="write every run to this JSON file")
    a = ap.parse_args()
    a.engines, a.containers = a.engines.split(","), [c for c in a.containers.split(",") if c]
    return 1 if {"load": load, "project": run_project, "or": run_or, "exact": run_exact}[a.command](a) else 0


if __name__ == "__main__":
    sys.exit(main())
