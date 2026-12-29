#!/usr/bin/env python3
"""F18 aggregation benchmark: how fast, and how right, are the Cypher aggregate functions (count now; sum, avg, min, max later) at scale?

    python3 agg_bench.py --endpoint <domain endpoint> --rows 1000000 --results-json results.json --summary summary.md     (ec2.sh, after the normal run)
    python3 agg_bench.py --local-opensearch http://localhost:9200 --fuse http://localhost:8888/fuse --rows 100000

The plan, the scales and the reading of the numbers: docs/benchmarks/AGG_BENCHMARK_PLAN.md. THE CASES ARE A TABLE (CASES below): a case the engine
refuses (the syntax is not built in this version) is recorded as `skipped: not supported by this engine version` with the engine's own message, never as a
failure, so building slice 2 or 3 needs no change here.

Data: this script adds its own rows. It registers the ontology DragonsAggBench (Dragons, with the Horse type given the properties k10, k1k, k10k, k1m,
kskew and v) over the same indices, and loads --rows generated Horse rows through the engine's CSV route (ids from 1,000,000,000, or above the preceding load's ids with --load-rows), plus, up to
HOP_MAX_ROWS rows, one Own edge (a Person owns it) and one OriginatedIn edge (to a Kingdom) per row for the hop cases. The tutorial's Horse has only
name, weight, maxSpeed and distance, none with 10,000 or 1,000,000 values and none skewed, so the keys are generated:
  k10 k1k k10k k1m   uniform: (row * 1000003) mod K for K = 10, 1000, 10000, 1000000; every value occurs once rows >= K, and at 1,000,000 rows k1m is one group a row
  kskew              skewed, 1000 values: floor(1000 * u^3), u a hash of the row number in [0, 1), so value 0 holds about 10% of the rows
  v                  a whole number, (row * 7919) mod 10007, the value summed, averaged, minimised and maximised
The Horse index exists before this script runs, with the tutorial's fields only, and the engine's CSV load writes every value as a JSON string: without a
mapping OpenSearch would make the keys `text`, which it refuses to aggregate (HTTP 400). So the keys are mapped as integers before the first row is sent.
Before any case runs, the loaded rows and the distinct values of each key are read back from OpenSearch (the calibration): a key whose distinct count is not
within 5% of K (or of the rows, if fewer), or a row count that is not --rows, ends the run with exit 1. The same reads are tried once before the load, so a call
OpenSearch refuses ends the run before the load's time is spent. A refused call is reported with its HTTP status and answer.

Each case runs 1 cold and 3 warm times. Every run is checked: the engine's table must equal an aggregation this script computes itself from OpenSearch over the
same data (a composite aggregation, paged; the key sources, the filter and the measures of the case). A mismatch is a failed case and exits 1. The
engine's answer is read page by page, so paging is part of the time. Not measured, always: engine heap peak and GC (the script does not read them),
bytes OpenSearch read, and OpenSearch's own took time for the engine's search (what is kept is the took time of this script's reference aggregation).

results.json, key agg_bench: {rows, index_rows, scope, max_groups, cold_runs, warm_runs, dataset {keys [{field, distinct_expected, distinct_read, shape,
largest_group_share}], load_seconds (rows and edges together), load_rows_per_second (the Horse rows alone), load_parts [{label, rows, documents, seconds}] (an edge
row is stored as two documents), edges_loaded}, cases [{id, title, slice, status ok|skipped|failed, message, cypher, wall_ms
{cold, warm [..], p50, p95}, reference_took_ms, rows_matched, groups_returned, correct, partial_flag, comparator_rows, os_bytes_read, engine_heap_peak,
engine_gc}], not_measured [..]}. null is "not measured". The key is rewritten after the load and after every case, with "partial": true until the last one.
"""
import argparse, copy, json, math, os, re, sys, time, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import smoke_checks as sc  # noqa: E402
import register_animals  # noqa: E402  (docker/e2e: a variant ontology over the Dragons indices)

ONTOLOGY = "DragonsAggBench"
FIRST_ID = 1_000_000_000
LOAD_FIRST_ID = 10_000_000   # the first id of the normal load's generated Horse rows (smoke_checks.LOAD_FIRST_ID): its ids run LOAD_FIRST_ID .. LOAD_FIRST_ID + rows - 1
PRIME = 1_000_003
KEYS = {"k10": (10, "uniform"), "k1k": (1000, "uniform"), "k10k": (10000, "uniform"), "k1m": (1000000, "uniform"), "kskew": (1000, "skewed")}
INDEX = "horse"
PROJECTION_INDEX = "projection_" + ONTOLOGY.lower()   # where the engine saves a projection of this ontology (smoke_checks.OWNED_EXACT: the cleanup deletes it)
MAX_GROUPS = 10000          # the engine's maxGroups default (docs/revival/F18_AGGREGATIONS_DESIGN.md 4.5)
COLD_RUNS, WARM_RUNS = 1, 3
HOP_MAX_ROWS = 10_000_000   # the edges of the hop cases are loaded up to this many rows
LOAD_ROWS_PER_REQUEST = 250_000
COMPOSITE_PAGE = 10000
CALIBRATION_TOLERANCE = 0.05
PERSONS, KINGDOMS = 100, 8  # the tutorial's Person.csv and Kingdoms.csv (ids 0 to 99, 0 to 7)
NOT_SUPPORTED = "not supported by this engine version"
REFUSAL_WORDS = re.compile(r"not supported|unsupported|not implemented|unknown function|no viable|mismatched|extraneous|syntax|parse|cannot parse|aggregat|not allowed|refus", re.I)
NOT_MEASURED = ["engine heap peak", "engine GC", "bytes OpenSearch read", "OpenSearch took time of the engine's own searches"]
SCOPE_FIELD = "k10"   # the scope filter `k10 >= 0` keeps the rows of this script (the smoke's own Horse rows have no k10)

# One case: id, title, slice (the slice of the F18 design that builds its syntax), kind, cypher with {where} for the WHERE clause (and {m} the scope),
# keys (OpenSearch fields grouped by, in the order of the RETURN), measures ("count", "sum:v", "avg:v", "min:v", "max:v", "distinct:<field>"), where (list of
# OpenSearch filters equal to the case's own filter), plus per kind: limit, page_size, hops (edges needed), compare (the case this one is compared with).
# kinds: total, grouped, topn (ORDER BY n DESC LIMIT), paged (table read in pages), maxgroups (must hit the limit and be flagged), paths, projection.


def grouped(key, fn="count", slice_=1, **over):
    """A case: the rows grouped by `key`, one measure. fn is count, sum:v, avg:v, min:v, max:v or distinct:<field>."""
    name, _, field = fn.partition(":")
    expr = {"count": "count(*)", "distinct": f"count(DISTINCT h.{field})"}.get(name) or f"{name}(h.{field})"
    case = {"id": f"{name}/{key}", "title": f"{name} grouped by {key} ({KEYS[key][0]} {KEYS[key][1]} groups)", "slice": slice_, "kind": "grouped",
            "cypher": "MATCH (h:Horse){where} RETURN h." + key + " AS k, " + expr + " AS n", "keys": [key], "measures": [fn], "where": []}
    case.update(over)
    return case


CASES = [
    {"id": "count/all", "title": "count(*) of the rows, one node", "slice": 1, "kind": "total", "cypher": "MATCH (h:Horse){where} RETURN count(*) AS n",
     "keys": [], "measures": ["count"], "where": []},
    *[grouped(k) for k in ("k10", "k1k", "k10k", "kskew")],
    grouped("k1m", id="count/k1m-limit", title="count grouped by k1m (1,000,000 groups): hits maxGroups, a flagged partial result", kind="maxgroups"),
    {"id": "count/filter", "title": "count(*) with a selective filter (k1k < 10, 1% of the rows)", "slice": 1, "kind": "total",
     "cypher": "MATCH (h:Horse){where} RETURN count(*) AS n", "keys": [], "measures": ["count"], "where": [("h.k1k < 10", {"range": {"k1k": {"lt": 10}}})]},
    grouped("k10", id="count/filter-k10", title="count grouped by k10 with the same filter", where=[("h.k1k < 10", {"range": {"k1k": {"lt": 10}}})]),
    grouped("k10", id="count/hop1", title="fold over 1 hop (Person-Own->Horse), grouped by k10", hops=1,
            cypher="MATCH (p:Person)-[o:Own]->(h:Horse){where} RETURN h.k10 AS k, count(*) AS n"),
    grouped("k10", id="count/hop2", title="fold over 2 hops (Person-Own->Horse-OriginatedIn->Kingdom), grouped by k10", hops=2,
            cypher="MATCH (p:Person)-[o:Own]->(h:Horse)-[r:OriginatedIn]->(g:Kingdom){where} RETURN h.k10 AS k, count(*) AS n"),
    {"id": "compare/hop1-paths", "title": "reading the rows of the 1-hop query with the paths cursor", "slice": 1, "kind": "paths", "hops": 1, "compare": "count/hop1",
     "cypher": "MATCH (p:Person)-[o:Own]->(h:Horse){where} RETURN *", "keys": [], "measures": [], "where": []},
    {"id": "compare/hop1-projection", "title": "saving the rows of the 1-hop query as a projection, then aggregating them", "slice": 1, "kind": "projection", "hops": 1,
     "compare": "count/hop1", "cypher": "MATCH (p:Person)-[o:Own]->(h:Horse){where} RETURN *", "keys": [], "measures": [], "where": [], "aggregate_field": "k10"},
    {"id": "compare/hop2-projection", "title": "saving the rows of the 2-hop query as a projection, then aggregating them", "slice": 1, "kind": "projection", "hops": 2,
     "compare": "count/hop2", "cypher": "MATCH (p:Person)-[o:Own]->(h:Horse)-[r:OriginatedIn]->(g:Kingdom){where} RETURN *", "keys": [], "measures": [], "where": [],
     "aggregate_field": "k10"},
    {"id": "compare/hop2-paths", "title": "reading the rows of the 2-hop query with the paths cursor", "slice": 1, "kind": "paths", "hops": 2, "compare": "count/hop2",
     "cypher": "MATCH (p:Person)-[o:Own]->(h:Horse)-[r:OriginatedIn]->(g:Kingdom){where} RETURN *", "keys": [], "measures": [], "where": []},
    {"id": "count/topn-kskew", "title": "count grouped by kskew, ORDER BY n DESC LIMIT 10", "slice": 1, "kind": "topn", "limit": 10, "keys": ["kskew"], "measures": ["count"],
     "cypher": "MATCH (h:Horse){where} RETURN h.kskew AS k, count(*) AS n ORDER BY n DESC LIMIT 10", "where": []},
    {"id": "count/topn-k1k", "title": "count grouped by k1k, ORDER BY n DESC LIMIT 10 (all groups tie)", "slice": 1, "kind": "topn", "limit": 10, "keys": ["k1k"],
     "measures": ["count"], "cypher": "MATCH (h:Horse){where} RETURN h.k1k AS k, count(*) AS n ORDER BY n DESC LIMIT 10", "where": []},
    grouped("k10k", id="count/paged-k10k", title="count grouped by k10k, the table read in pages of 1,000", kind="paged", page_size=1000),
    # slice 2: the same queries, answered by the pushdown when it is built; count(DISTINCT h.id) is never pushed down (design 4.3), so it is the fold, with the same answer
    *[grouped(k, slice_=2, id=f"pushdown/{k}", title=f"pushdown: count grouped by {k} ({KEYS[k][0]} groups)") for k in ("k10", "k1k", "k10k")],
    *[grouped(k, slice_=2, id=f"fold/{k}", title=f"fold: count(DISTINCT h.id) grouped by {k} ({KEYS[k][0]} groups)",
              cypher="MATCH (h:Horse){where} RETURN h." + k + " AS k, count(DISTINCT h.id) AS n") for k in ("k10", "k1k", "k10k")],
    # slice 3
    *[grouped(k, fn, slice_=3) for fn in ("sum:v", "avg:v", "min:v", "max:v") for k in ("k10", "k1k", "k10k")],
    {"id": "sum/all", "title": "sum(h.v), avg, min and max of all rows, no key", "slice": 3, "kind": "total", "keys": [], "measures": ["sum:v", "avg:v", "min:v", "max:v"],
     "cypher": "MATCH (h:Horse){where} RETURN sum(h.v) AS s, avg(h.v) AS a, min(h.v) AS lo, max(h.v) AS hi", "where": []},
    grouped("k10", "distinct:k1k", slice_=3, id="distinct/k1k-by-k10", title="count(DISTINCT h.k1k) grouped by k10"),
]
for _c in CASES:
    _c.setdefault("slice", 1)


# ---------------------------------------------------------------------------------------------------------- the generated rows

def key_values(i):
    """The key values of row i (see the module text)."""
    u = ((i * 2654435761) & 0xFFFFFFFF) / 4294967296
    out = {k: (i * PRIME) % d for k, (d, shape) in KEYS.items() if shape == "uniform"}
    out["kskew"] = int(1000 * u ** 3)
    out["v"] = (i * 7919) % 10007
    return out


def first_id_above(load_rows):
    """The first id of this benchmark's rows when the normal load before it stored load_rows rows: the next multiple of 1,000,000,000 above the
    load's last id (at least FIRST_ID, so a load of up to 990,000,000 rows changes nothing). The load of 1.4 billion rows ends at 1,409,999,999,
    so the benchmark starts at 2,000,000,000 and its inserts never meet an id that is already stored."""
    if load_rows < 0:
        raise ValueError("load_rows must be 0 or more")
    step = 1_000_000_000
    return max(FIRST_ID, -(-(LOAD_FIRST_ID + load_rows) // step) * step)


def rows_csv(first, n, base=None):
    """Rows first .. first+n-1 in the layout of the CSV load: id, name and the key properties; ids base + row (base: FIRST_ID)."""
    base = FIRST_ID if base is None else base
    cols = [*KEYS, "v"]
    lines = ['"id","name",' + ",".join(f'"{c}"' for c in cols)]
    for i in range(first, first + n):
        kv = key_values(i)
        lines.append(f'"{base + i}","Agg Horse {i}",' + ",".join(f'"{kv[c]}"' for c in cols))
    return ("\n".join(lines) + "\n").encode()


def own_csv(first, n, base=None):
    base = FIRST_ID if base is None else base
    lines = ['"id","entityB.id","entityB.type","entityA.id","entityA.type","startDate","endDate"']
    lines += [f'"agg_own_{i}","{base + i}","Horse","{i % PERSONS}","Person","0","1"' for i in range(first, first + n)]
    return ("\n".join(lines) + "\n").encode()


def origin_csv(first, n, base=None):
    base = FIRST_ID if base is None else base
    lines = ['"id","entityA.id","entityA.type","entityB.id","entityB.type","startDate"']
    lines += [f'"agg_origin_{i}","{base + i}","Horse","{i % KINGDOMS}","Kingdom","0"' for i in range(first, first + n)]
    return ("\n".join(lines) + "\n").encode()


def ends_csv(first, n):
    """Persons or Kingdoms first .. first+n-1 (both have a name), for the edges to end at."""
    return ("\n".join(['"id","name"', *(f'"{i}","Agg end {i}"' for i in range(first, first + n))]) + "\n").encode()


def bench_ontology(dragons):
    """Dragons' ontology (a dict) under the benchmark's name, Horse with the key properties. A copy; the input is kept."""
    o = copy.deepcopy(dragons)
    o["ont"] = ONTOLOGY
    horse = next(e for e in o["entityTypes"] if e["eType"] == "Horse")
    horse["properties"] = list(horse["properties"]) + [*KEYS, "v"]
    o["properties"] = list(o["properties"]) + [{"pType": p, "name": p, "type": "int"} for p in [*KEYS, "v"]]
    return o


# ---------------------------------------------------------------------------------------------------------- the engine

class Engine:
    """Calls the engine; an HTTP error status is an answer (status, text), never an exception. Transport errors raise."""
    def __init__(self, fuse):
        self.fuse = fuse.rstrip("/")

    def call(self, method, path, body=None, timeout=3600):
        data = body if isinstance(body, bytes) or body is None else json.dumps(body).encode()
        req = urllib.request.Request(self.fuse + path, data=data, method=method, headers={"Content-Type": "application/json", "Accept": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                raw, status = r.read(), r.status
        except urllib.error.HTTPError as e:
            raw, status = e.read(), e.code
        text = raw.decode("utf-8", "replace")
        try:
            return status, (json.loads(text) if text.strip() else None)
        except ValueError:
            return status, text


def find(o, key):
    """The first value stored under `key` anywhere inside o (dicts and lists), or None."""
    if isinstance(o, dict):
        if key in o:
            return o[key]
        for v in o.values():
            r = find(v, key)
            if r is not None:
                return r
    elif isinstance(o, list):
        for v in o:
            r = find(v, key)
            if r is not None:
                return r
    return None


def flag_of(o):
    """The text of a truncation or partial flag anywhere in an answer (a key with `trunc` or `partial` in its name and a truthy value), or None."""
    if isinstance(o, dict):
        for k, v in o.items():
            if re.search(r"trunc|partial", k, re.I) and v not in (None, False, "", [], {}):
                return f"{k}: {json.dumps(v)[:300]}"
        for v in o.values():
            r = flag_of(v)
            if r:
                return r
    elif isinstance(o, list):
        for v in o:
            r = flag_of(v)
            if r:
                return r
    return None


def error_of(status, data):
    """(status, message) when the answer is an error, else None. Some errors come with a 2xx status (KNOWN_ISSUES Q48)."""
    if status >= 400:
        return status, sc.masked(data if isinstance(data, str) else json.dumps(data))[:300]
    err = sc.answer_error(data)
    return (status, sc.masked(json.dumps(err))[:300]) if err else None


def refused(err):
    """Is the error the engine saying it does not take this syntax (yet)? HTTP 400 and 501 always, a 2xx error by its words. Anything else is a failure."""
    status, message = err
    return status in (400, 501) or (status < 300 and bool(REFUSAL_WORDS.search(message)))


def run_pages(engine, cypher, page_size, cursor="paths"):
    """POST the query, then nextPageData until a page without rows. {rows, columns, assignments, pages, flag, error}: error is (status, message) or None;
    a table answers rows (and columns), any other answer assignments."""
    out = {"rows": [], "columns": None, "assignments": 0, "pages": 0, "flag": None, "error": None}
    body = {"id": f"aggbench-{time.time_ns()}", "name": "aggregation benchmark", "type": "cypher", "query": cypher, "ontology": ONTOLOGY,
            "createCursorRequest": {"cursorType": cursor, "createPageRequest": {"pageSize": page_size, "fetch": True}}}
    status, created = engine.call("POST", "/query/cypher", body)
    err = error_of(status, created)
    if err:
        out["error"] = err
        return out
    data = (created or {}).get("data") or {}
    qid, cursors = data.get("resourceId"), data.get("cursorResourceInfos") or []
    cid = cursors[0].get("resourceId") if cursors else None
    page = ((cursors[0].get("pageResourceInfos") or [{}])[0].get("data") if cursors else None) or {}
    while True:
        err = error_of(200, {"data": page})
        if err:
            out["error"] = err
            return out
        out["flag"] = out["flag"] or flag_of(page)
        out["pages"] += 1
        rows = find(page, "rows")
        rows = rows if isinstance(rows, list) else []
        assignments = find(page, "assignments")
        assignments = assignments if isinstance(assignments, list) else []
        out["columns"] = out["columns"] or find(page, "columns")
        out["rows"] += rows
        out["assignments"] += len(assignments)
        if not (rows or assignments) or not cid or out["pages"] >= 100000:
            return out
        status, nxt = engine.call("GET", f"/query/{qid}/cursor/{cid}/nextPageData?pageSize={page_size}")
        err = error_of(status, nxt)
        if err:
            out["error"] = err
            return out
        page = (nxt or {}).get("data")
        if not isinstance(page, dict):
            out["error"] = (status, "a page without data")
            return out


# ---------------------------------------------------------------------------------------------------------- the reference, from OpenSearch

def norm(v):
    """A value as compared: a whole float is an int."""
    return int(v) if isinstance(v, float) and v.is_integer() else v


def where_parts(case, scope):
    """[(cypher text, OpenSearch filter)] of a case: its own filter, then the scope's."""
    parts = list(case.get("where") or [])
    if scope == "bench":
        parts.append((f"h.{SCOPE_FIELD} >= 0", {"range": {SCOPE_FIELD: {"gte": 0}}}))
    return parts


def os_json(domain, path, body=None, method="POST"):
    """The JSON answer of a call. Any status but 200 raises with the status and OpenSearch's answer: a refused read is never "no value"."""
    status, text = domain.call(method, path, body)
    if status != 200:
        raise RuntimeError(f"{method} {path}: HTTP {status}: {sc.masked(text, sc.mask_extra)[:300]}")
    return json.loads(text)


def cypher_of(case, scope):
    parts = [t for t, _ in where_parts(case, scope)]
    return case["cypher"].replace("{where}", (" WHERE " + " AND ".join(parts)) if parts else "")


def reference(domain, case, scope, index=INDEX):
    """(groups, took_ms, matched) of the case from OpenSearch. groups: {key tuple: [measure values]}; matched: rows the filter selects. The keys come
    from a composite aggregation (missing values as one null group), paged."""
    query = {"bool": {"filter": [f for _, f in where_parts(case, scope)]}} if where_parts(case, scope) else {"match_all": {}}
    matched = os_json(domain, f"/{index}/_count", {"query": query})["count"]
    measures = case["measures"]
    distinct = [m.split(":")[1] for m in measures if m.startswith("distinct:")]
    sources = [{f"s{i}": {"terms": {"field": f, "missing_bucket": True}}} for i, f in enumerate(case["keys"] + distinct)]
    subs = {f"m{i}": {m.split(":")[0]: {"field": m.split(":")[1]}} for i, m in enumerate(measures) if ":" in m and not m.startswith("distinct:")}
    groups, took, after = {}, 0, None
    if not sources:
        answer = os_json(domain, f"/{index}/_search", {"size": 0, "query": query, "aggs": subs})
        aggs = answer.get("aggregations", {})
        return {(): [matched if m == "count" else norm(aggs[f"m{i}"]["value"]) for i, m in enumerate(measures)]}, answer.get("took", 0), matched
    while True:
        comp = {"sources": sources, "size": COMPOSITE_PAGE}
        if after:
            comp["after"] = after
        answer = os_json(domain, f"/{index}/_search", {"size": 0, "query": query, "aggs": {"g": {"composite": comp, "aggs": subs}}})
        took += answer.get("took", 0)
        agg = answer["aggregations"]["g"]
        for b in agg["buckets"]:
            key = tuple(norm(b["key"][f"s{i}"]) for i in range(len(case["keys"])))
            if distinct:
                groups.setdefault(key, [0])[0] += 1
                continue
            groups[key] = [b["doc_count"] if m == "count" else norm(b[f"m{i}"]["value"]) for i, m in enumerate(measures)]
        after = agg.get("after_key")
        if not agg["buckets"] or not after:
            return groups, took, matched


def same_number(a, b):
    if a is None or b is None:
        return a is None and b is None
    return math.isclose(a, b, rel_tol=1e-9, abs_tol=1e-9)


def compare(truth, rows, key_count, limit=5):
    """Differences between the reference groups and the engine's rows ([key..., measure...]); [] when equal."""
    got, diffs = {}, []
    for r in rows:
        key = tuple(norm(x) for x in r[:key_count])
        if key in got:
            diffs.append(f"group {key} twice")
        got[key] = [norm(x) for x in r[key_count:]]
    for key in sorted(set(truth) | set(got), key=repr):
        if key not in got:
            diffs.append(f"group {key} missing from the engine's answer")
        elif key not in truth:
            diffs.append(f"group {key} only in the engine's answer")
        elif len(got[key]) != len(truth[key]) or not all(same_number(a, b) for a, b in zip(got[key], truth[key])):
            diffs.append(f"group {key}: engine {got[key]}, OpenSearch {truth[key]}")
    return [f"{len(diffs)} differences: " + "; ".join(diffs[:limit])] if diffs else []


def compare_topn(truth, rows, key_count, limit):
    """The top `limit` groups by the first measure, descending: ties may pick other groups, so the counts must equal the best counts and each row its group's count."""
    want = sorted((v[0] for v in truth.values()), reverse=True)[:limit]
    counts = [norm(r[key_count]) for r in rows]
    diffs = []
    if counts != want:
        diffs.append(f"counts {counts[:limit]}, OpenSearch's best {want}")
    for r in rows:
        key = tuple(norm(x) for x in r[:key_count])
        if key not in truth or not same_number(truth[key][0], norm(r[key_count])):
            diffs.append(f"group {key}: engine {r[key_count]}, OpenSearch {truth.get(key)}")
    return diffs[:5]


def compare_partial(truth, rows, key_count, max_groups):
    """A flagged partial result: at most max_groups groups, each one a real group of OpenSearch with a count not above its true count.
    Returns (differences, whether every returned count was exact)."""
    diffs, exact = [], True
    if len(rows) > max_groups:
        diffs.append(f"{len(rows)} groups returned, more than maxGroups {max_groups}")
    for r in rows:
        key = tuple(norm(x) for x in r[:key_count])
        if key not in truth:
            diffs.append(f"group {key} does not exist in OpenSearch")
        elif norm(r[key_count]) > truth[key][0]:
            diffs.append(f"group {key}: engine {r[key_count]} is above OpenSearch's {truth[key][0]}")
        elif norm(r[key_count]) != truth[key][0]:
            exact = False
    return diffs[:5], exact


# ---------------------------------------------------------------------------------------------------------- running a case

def summarize(ms):
    """p50 and p95 (nearest rank) of the warm runs, in ms."""
    return {"p50": round(sc.percentile(ms, 50)), "p95": round(sc.percentile(ms, 95))}


def check_run(case, result, truth, ctx):
    """(problems, groups returned, partial flag, whether the returned counts were all exact) of one run's answer."""
    kind, kc = case["kind"], len(case["keys"])
    rows = result["rows"]
    if kind in ("paths", "projection"):
        want = ctx["reference"][case["compare"]]["matched"]
        got = result["assignments"]
        return ([] if got == want else [f"rows {'saved' if kind == 'projection' else 'read'} {got}, OpenSearch's rows of the query {want}"]), got, None, None
    if kind == "maxgroups":
        if result["flag"] is None:
            if len(truth) > ctx["max_groups"]:
                return [f"{len(truth)} groups exist, maxGroups is {ctx['max_groups']}, and the answer is not flagged as partial (it has {len(rows)} groups)"], len(rows), None, None
            return compare(truth, rows, kc), len(rows), None, None
        diffs, exact = compare_partial(truth, rows, kc, ctx["max_groups"])
        return diffs, len(rows), result["flag"], exact
    if kind == "topn":
        return compare_topn(truth, rows, kc, case["limit"]), len(rows), None, None
    if result["flag"]:
        return [f"the answer is flagged partial ({result['flag'][:120]}) but the case's groups fit the limit"], len(rows), result["flag"], None
    return compare(truth, rows, kc), len(rows), None, None


def projection_run(engine, domain, cypher, field):
    """The save and aggregate comparator: the rows saved as a projection (async), then aggregated by `field`. (ms of write, ms of aggregate, rows saved, error)."""
    body = {"id": f"aggbench-{time.time_ns()}", "name": "aggregation benchmark projection", "type": "cypher", "query": cypher, "ontology": ONTOLOGY,
            "createCursorRequest": {"cursorType": "projection", "async": True, "createPageRequest": {"pageSize": sc.RUN_PAGE_SIZE}}}
    t = time.perf_counter()
    status, created = engine.call("POST", "/query/cypher", body)
    err = error_of(status, created)
    if err:
        return None, None, None, err
    qid = ((created or {}).get("data") or {}).get("resourceId")
    deadline = time.time() + sc.PROJECTION_MAX_WAIT_SECONDS
    while True:
        status, p = engine.call("GET", f"/query/{qid}/projection/progress")
        p = (p or {}).get("data") or {} if isinstance(p, dict) else {}
        if p.get("state") == "done" and not p.get("errors"):
            break
        if p.get("state") != "running" or time.time() > deadline:
            return None, None, None, (status, sc.masked(f"the projection ended in state {p.get('state')}: {json.dumps(p)[:200]}"))
        time.sleep(sc.PROJECTION_POLL_SECONDS)
    write_ms = (time.perf_counter() - t) * 1000
    os_json(domain, f"/{PROJECTION_INDEX}/_refresh")
    saved = os_json(domain, f"/{PROJECTION_INDEX}/_count", {"query": {"term": {"queryId": qid}}})["count"]
    t = time.perf_counter()
    status, agg = engine.call("GET", f"/query/{qid}/projection/aggregate?" + urllib.parse.urlencode({"tag": "h", "field": field}))
    agg_ms = (time.perf_counter() - t) * 1000
    err = error_of(status, agg)
    return write_ms, agg_ms, saved, err


def run_case(case, ctx):
    """One case as an entry of agg_bench.cases. Never raises for a refused syntax or a wrong answer: those are the entry's status."""
    engine, domain, scope = ctx["engine"], ctx["domain"], ctx["scope"]
    cypher = cypher_of(case, scope)
    entry = {"id": case["id"], "title": case["title"], "slice": case["slice"], "status": None, "message": None, "cypher": cypher, "wall_ms": None,
             "reference_took_ms": None, "rows_matched": None, "groups_returned": None, "correct": None, "partial_flag": None, "comparator_rows": None,
             "os_bytes_read": None, "engine_heap_peak": None, "engine_gc": None}
    if case.get("hops") and not ctx["edges"]:
        entry.update(status="skipped", message=f"not measured: the hop cases need edges, which are loaded only up to {HOP_MAX_ROWS} rows")
        return entry
    try:
        key = case.get("compare") or case["id"]
        if key not in ctx["reference"]:
            ref_case = next(c for c in CASES if c["id"] == key)
            groups, took, matched = reference(domain, ref_case, scope)
            ctx["reference"][key] = {"groups": groups, "took": took, "matched": matched}
        ref = ctx["reference"][key]
        entry.update(reference_took_ms=ref["took"], rows_matched=ref["matched"])
        times, runs = [], COLD_RUNS + WARM_RUNS
        for run in range(runs):
            t = time.perf_counter()
            if case["kind"] == "projection":
                write_ms, agg_ms, saved, err = projection_run(engine, domain, cypher, case["aggregate_field"])
                result = {"rows": [], "assignments": saved, "flag": None, "error": err}
                ms = None if write_ms is None else write_ms + (agg_ms or 0)
                entry["comparator_rows"] = saved
            else:
                result = run_pages(engine, cypher, case.get("page_size") or (sc.RUN_PAGE_SIZE if case["kind"] in ("paths",) else 65535), "paths")
                ms = (time.perf_counter() - t) * 1000
            if result["error"]:
                if refused(result["error"]) and run == 0:
                    entry.update(status="skipped", message=f"{NOT_SUPPORTED}: {result['error'][1]}")
                else:
                    entry.update(status="failed", message=f"run {run + 1}: HTTP {result['error'][0]}: {result['error'][1]}", correct=False)
                return entry
            problems, groups, flag, exact = check_run(case, result, ref["groups"], ctx)
            if problems:
                entry.update(status="failed", correct=False, message="the engine's answer differs from OpenSearch: " + " | ".join(problems))
                return entry
            times.append(ms)
            entry.update(groups_returned=groups, correct=True, partial_flag=flag)
            if flag is not None and exact is not None:
                entry["partial_counts_exact"] = exact
        entry.update(status="ok", wall_ms={"cold": round(times[0]), "warm": [round(x) for x in times[COLD_RUNS:]], **summarize(times[COLD_RUNS:])})
        if case["kind"] == "projection":
            entry["message"] = "time = the write plus one aggregate over the saved rows; the aggregate's groups are not compared, the rows saved are"
    except Exception as e:  # noqa: BLE001 - a case that cannot be run is a failed case; the others go on
        entry.update(status="failed", message=sc.masked(f"{type(e).__name__}: {e}", sc.mask_extra)[:300], correct=False)
    return entry


# ---------------------------------------------------------------------------------------------------------- the data

def register(engine):
    """Registers the benchmark ontology and its index provider (Dragons' indices). An 'already exists' answer is fine."""
    status, dragons = engine.call("GET", "/catalog/ontology/Dragons")
    if status != 200:
        raise RuntimeError(f"the Dragons ontology is not registered (HTTP {status}): run the smoke's load first")
    provider = json.load(open(register_animals.PROVIDER))
    for path, body in (("/catalog/ontology", bench_ontology(dragons["data"])), ("/catalog/indexProvider", register_animals.animal_provider(provider, ONTOLOGY))):
        status, answer = engine.call("POST", path, body)
        if status >= 400 and "exist" not in json.dumps(answer):
            raise RuntimeError(f"POST {path}: HTTP {status}: {sc.masked(json.dumps(answer))[:200]}")


def map_keys(domain):
    """Maps the key properties as integers in the Horse index (see the module text). Refused when they are already there as another type."""
    os_json(domain, f"/{INDEX}/_mapping", {"properties": {p: {"type": "integer"} for p in [*KEYS, "v"]}}, method="PUT")


def load_chunks(engine, label, kind, make, n):
    """Loads n generated rows (make(first, count) gives a CSV) in requests of LOAD_ROWS_PER_REQUEST, one at a time (parallel requests with dates,
    as the edges have, fail in the engine: KNOWN_ISSUES Q107); raises when a row failed."""
    for first, count in sc.bulk_requests(n, LOAD_ROWS_PER_REQUEST):
        status, resp = engine.call("POST", f"/load/ontology/{ONTOLOGY}/csv/load?" + urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label}), make(first, count))
        ok, bad, first_bad = sc.load_tutorial.count_outcomes(resp) if isinstance(resp, dict) else (0, count, resp)
        if status >= 400 or bad or (isinstance(resp, dict) and resp.get("error")):
            raise RuntimeError(f"load of {label}: HTTP {status}, {bad} rows failed: {sc.masked(str(first_bad or resp))[:200]}")


def rows_with_keys(domain):
    return os_json(domain, f"/{INDEX}/_count", {"query": {"exists": {"field": SCOPE_FIELD}}})["count"]


def calibrate(domain, n):
    """Reads the loaded rows back from OpenSearch: [{field, distinct_expected, distinct_read, shape, largest_group_share}] and the problems (strings).
    A read OpenSearch refused is a problem with its HTTP status; its values stay null."""
    problems, keys = [], []
    got = rows_with_keys(domain)
    if got != n:
        problems.append(f"the index holds {got} rows with {SCOPE_FIELD}, --rows is {n}")
    for field, (distinct, shape) in KEYS.items():
        want = min(distinct, n)
        entry = {"field": field, "distinct_expected": want, "distinct_read": None, "shape": shape, "largest_group_share": None}
        keys.append(entry)
        try:
            aggs = os_json(domain, f"/{INDEX}/_search", {"size": 0, "aggs": {
                "d": {"cardinality": {"field": field, "precision_threshold": 40000}}, "t": {"terms": {"field": field, "size": 1}}}})["aggregations"]
        except RuntimeError as e:
            problems.append(f"{field}: {e}")
            continue
        read, top = aggs["d"]["value"], aggs["t"]["buckets"]
        entry.update(distinct_read=read, largest_group_share=round(top[0]["doc_count"] / n, 4) if top else None)
        if abs(read - want) > CALIBRATION_TOLERANCE * want:
            problems.append(f"{field}: {read} distinct values read, {want} expected (the field is not indexed with the values the load sent?)")
    return keys, problems


def ensure_dataset(engine, domain, n, edges, base=None):
    """Registers, loads what is missing, calibrates. Returns the dataset entry and the problems. The ids start at base (default FIRST_ID)."""
    base = FIRST_ID if base is None else base
    register(engine)
    map_keys(domain)
    have = rows_with_keys(domain)
    out = {"load_seconds": None, "load_rows_per_second": None, "load_parts": [], "edges_loaded": False}
    if have not in (0, n):
        return out, [f"the index already holds {have} rows with {SCOPE_FIELD} and --rows is {n}: delete them or use the same --rows"]
    if have == 0:
        out["keys"], problems = calibrate(domain, 0)
        if problems:
            return out, ["before the load: " + p for p in problems]
        if edges:   # the projection smoke loads no tutorial rows: without a Person and a Kingdom no hop has an answer
            for label, index, count in (("Person", "person", PERSONS), ("Kingdom", "kingdom", KINGDOMS)):
                if os_json(domain, f"/{index}/_count", {"query": {"match_all": {}}})["count"] == 0:
                    load_chunks(engine, label, "vertex", ends_csv, count)
        parts = [("Horse", "vertex", rows_csv, 1)] + ([("Own", "edge", own_csv, 2), ("OriginatedIn", "edge", origin_csv, 2)] if edges else [])
        for label, kind, make, copies in parts:
            t = time.time()
            try:
                load_chunks(engine, label, kind, lambda first, count, make=make: make(first, count, base), n)
            except Exception as e:  # noqa: BLE001 - the parts loaded before it keep their seconds
                return out, [sc.masked(f"{type(e).__name__}: {e}", sc.mask_extra)[:400]]
            out["load_parts"].append({"label": label, "rows": n, "documents": n * copies, "seconds": round(time.time() - t, 1)})
            print(json.dumps(out["load_parts"][-1]), flush=True)
        seconds = [p["seconds"] for p in out["load_parts"]]
        out.update(load_seconds=round(sum(seconds), 1), load_rows_per_second=round(n / max(seconds[0], 0.1)), edges_loaded=edges)
        os_json(domain, "/horse,person,kingdom,own,originatedin/_refresh")
    else:
        for index in ("own", "originatedin") if edges else ():   # an earlier run may have loaded the rows alone, or stopped in its edges
            stored = os_json(domain, f"/{index}/_count", {"query": {"match_all": {}}})["count"]
            if stored < 2 * n:
                return out, [f"the rows are loaded but {index} holds {stored} documents, the edges of {n} rows are {2 * n}: delete the benchmark's rows and edges and load again"]
        out["edges_loaded"] = edges
    out["keys"], problems = calibrate(domain, n)
    return out, problems


# ---------------------------------------------------------------------------------------------------------- the output

def table(result):
    head = ("id", "slice", "status", "cold ms", "p50 ms", "p95 ms", "groups", "correct", "message")
    lines = ["", "### Cypher aggregation benchmark", "", f"{result['rows']} generated Horse rows (index: {result['index_rows']}), scope {result['scope']}, maxGroups {result['max_groups']}; "
             f"{COLD_RUNS} cold and {WARM_RUNS} warm runs; not measured: {', '.join(result['not_measured'])}.", "", "| " + " | ".join(head) + " |", "|" + "---|" * len(head)]
    for c in result["cases"]:
        w = c.get("wall_ms") or {}
        cells = [c["id"], c["slice"], c["status"], w.get("cold"), w.get("p50"), w.get("p95"), c.get("groups_returned"), c.get("correct"), c.get("message")]
        lines.append("| " + " | ".join("-" if x is None else str(x).replace("|", "/")[:160] for x in cells) + " |")
    return "\n".join(lines) + "\n"


def write_results(path, result, partial=False):
    """Puts result under the key agg_bench of the file; the other keys stay. partial: a run still going, marked "partial": true."""
    if not path:
        return
    out = {}
    if os.path.exists(path):
        with open(path) as f:
            out = json.load(f)
    out["agg_bench"] = sc.scrubbed({**result, "partial": True} if partial else result)
    with open(path + ".part", "w") as f:
        json.dump(out, f, indent=2, sort_keys=True)
        f.write("\n")
    os.replace(path + ".part", path)


def select(cases, slices, ids=None):
    return [c for c in cases if c["slice"] in slices and (not ids or c["id"] in ids)]


def main(argv=None, engine=None, domain=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--endpoint", help="the domain's endpoint host name (signed calls)")
    p.add_argument("--local-opensearch", metavar="URL", help="a plain OpenSearch instead (no signing)")
    p.add_argument("--region", default=os.environ.get("AWS_REGION"))
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--rows", type=int, help="generated Horse rows to load (the scale: 1000000, 10000000, 100000000)")
    p.add_argument("--load-rows", type=int, default=0, help="rows the normal load before this run stored (ids from %d): this script's ids start above them, at the next multiple of 1,000,000,000 (never below %d). Default 0: %d" % (LOAD_FIRST_ID, FIRST_ID, FIRST_ID))
    p.add_argument("--first-id", type=int, help="the first id of this script's rows, instead of the one --load-rows gives; it must be above the load's last id")
    p.add_argument("--slices", default="1,2,3", help="comma-separated slices of the F18 design whose cases run; a case the engine refuses is skipped, not failed")
    p.add_argument("--cases", default="", help="comma-separated case ids (default: all of the slices)")
    p.add_argument("--scope", choices=("bench", "all"), default="bench", help="bench: every query keeps this script's rows (k10 >= 0); all: the whole Horse index")
    p.add_argument("--max-groups", type=int, default=MAX_GROUPS, help="the engine's maxGroups, for the limit case")
    p.add_argument("--list", action="store_true", help="print the case table and stop")
    p.add_argument("--results-json", metavar="PATH", help="adds the key agg_bench to this file")
    p.add_argument("--summary", help="file to append the table to")
    a = p.parse_args(argv)
    if a.list:
        for c in CASES:
            print(f"{c['id']:28} slice {c['slice']}  {c['kind']:10} {c['title']}")
        return 0
    if engine is None and bool(a.endpoint) == bool(a.local_opensearch):
        p.error("give exactly one of --endpoint and --local-opensearch")
    if a.rows is None or a.rows < 1:
        p.error("--rows is required, at least 1")
    if a.load_rows < 0:
        p.error("--load-rows is 0 or more")
    base = a.first_id if a.first_id is not None else first_id_above(a.load_rows)
    if base < LOAD_FIRST_ID + a.load_rows:
        p.error(f"--first-id {base} is not above the load's ids (up to {LOAD_FIRST_ID + a.load_rows - 1}): its inserts would meet stored ids")
    try:
        slices = {int(s) for s in a.slices.split(",")}
    except ValueError:
        p.error("--slices is comma-separated whole numbers")
    ids = [i for i in a.cases.split(",") if i]
    unknown = set(ids) - {c["id"] for c in CASES}
    if unknown:
        p.error(f"unknown case ids: {', '.join(sorted(unknown))}")
    if domain is None:
        domain = sc.Domain(a.endpoint, a.region, a.local_opensearch)
        sc.mask_extra[:] = [a.endpoint] if a.endpoint else []
    engine = engine or Engine(a.fuse)
    chosen = select(CASES, slices, ids)
    edges = a.rows <= HOP_MAX_ROWS and any(c.get("hops") for c in chosen)
    result = {"rows": a.rows, "first_id": base, "index_rows": None, "scope": a.scope, "max_groups": a.max_groups, "cold_runs": COLD_RUNS, "warm_runs": WARM_RUNS, "dataset": None,
              "cases": [], "not_measured": NOT_MEASURED}
    try:
        os_json(domain, f"/{INDEX}/_refresh")
        result["dataset"], problems = ensure_dataset(engine, domain, a.rows, edges, base)
        result["index_rows"] = os_json(domain, f"/{INDEX}/_count", {"query": {"match_all": {}}})["count"]
    except Exception as e:  # noqa: BLE001 - a run that cannot load its data has no cases
        problems = [sc.masked(f"{type(e).__name__}: {e}", sc.mask_extra)[:400]]
    if problems:
        result["cases"] = [{"id": "dataset", "title": "the benchmark's rows", "slice": 0, "status": "failed", "message": "; ".join(problems), "correct": False}]
    else:
        write_results(a.results_json, result, partial=True)
        ctx = {"engine": engine, "domain": domain, "scope": a.scope, "edges": bool((result["dataset"] or {}).get("edges_loaded")),
               "max_groups": a.max_groups, "reference": {}}
        for case in chosen:
            entry = run_case(case, ctx)
            result["cases"].append(entry)
            write_results(a.results_json, result, partial=True)
            print(json.dumps(entry), flush=True)
    text = table(result)
    print(text)
    if a.summary:
        with open(a.summary, "a") as f:
            f.write(text)
    write_results(a.results_json, result)
    return 1 if any(c["status"] == "failed" for c in result["cases"]) else 0


if __name__ == "__main__":
    sys.exit(main())
