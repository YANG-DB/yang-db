#!/usr/bin/env python3
"""The engine calls of the AWS smoke test: against the running engine (sigv4 to the domain) and, as the engine role,
against the domain itself.

    python3 smoke_checks.py --endpoint <domain endpoint> --summary "$GITHUB_STEP_SUMMARY"

Environment: SMOKE_CREDS_FILE, the ENGINE role's credentials (used for the domain's own `_count` calls; the engine container
reads the same file; the other phases sign with the deployer's AWS_*), and AWS_REGION. Needs botocore (sigv4_call.py).

What it does: loads the Dragons tutorial data through the engine, then compares what the engine answers (a count per
type, one hop per relationship) with `_count` on the domain; creates a query, a cursor and a page (fuse_system),
fetches a cursor page, saves a projection and runs `DELETE /fuse/projection?olderThan=`. Every row of the result
table is a measured value; a 403 from the domain or from an engine call is listed with the call that caused it.
Exits 1 if any check fails.

Feature checks (`--feature-checks`, the 0.17.0 features; each failure is a FAIL row and the run goes on):
  knn          200 generated documents with a 16-dimension knn_vector in the index smoke_knn; `knn(p.embedding, $v, 5)` must
               return the 5 nearest (cosine, computed here by brute force), nearest first, for three known vectors
  budgets      a lowered budget with onBreach fail is refused with HTTP 422 naming the budget and the hop (on POST /query and
               on the cursor page route); with truncate the answer holds fewer rows and the truncated flag
  subgraph     the subgraph cursor on the tutorial data: distinct nodes and edges, hops, edge count = the CSV's
  mcp          the engine routes fuse-mcp calls: catalog list and get (aiContext), cypher run and explain, projection
               list, read-back and aggregate
  mcp process  with --mcp-cmd: starts the fuse-mcp process (stdio) and drives it with JSON-RPC: initialize, tools/list (the
               required tools must be there; others are info), tools/call list_ontologies and run_cypher (rows returned). Fails
               cleanly when the process exits early, writes non-JSON-RPC to stdout, or does not answer in time

Production questions (every figure is measured in the run, no threshold is assumed, so these rows are `info`):
  latency      p50 / p95 / max of a count, a one-hop query and a first page, 20 runs each
  concurrency  10 workers at once: one-hop queries (answers must equal the single-run answer) and query creations
  restart      with --restart-cmd: restart the engine, time its way back, check what survived (fuse_system documents,
               a fresh query, the counts), and that the next page and a new page of a cursor made just before the
               restart are refused with 409 (each row shows the engine's answer and what fuse_system holds)
  settings     the shards, replicas and codec the engine gave its indices (read as the engine role)
  --phase probe   as the master user (the deployer role): which index.codec values, shard and replica settings and a
               force-merge the service accepts, on throw-away indices that are deleted at the end
  bulk         with --bulk-rows N: N generated Horse rows through the engine in one request, or in requests of at most
               --bulk-request-rows rows (the engine holds a whole request in memory; it sends each one to OpenSearch in
               chunks): seconds, rows per second, failures, stored count; the 429s are read from the domain's write
               thread pool (`rejected`) in the probe phase and from the engine log
  --phase minimize  as the master user: take each permission of the engine role away, one at a time, rerun a small
               suite as the engine role, put the role back. Reports which removals broke the suite
  --phase projection   the dedicated projection smoke (workflow aws-projection-smoke.yml), as the engine role: the engine's init calls, the
               bulk load (--bulk-rows, --bulk-request-rows) and each --projection-sizes size (normal run, projection write, full read-back,
               first page re-run against read, aggregate). Nothing else: no tutorial data, no feature checks, no latency, no restart
  --phase pool   as the master user, around the projection phase: --pool-stage before keeps a snapshot of the write and search thread pool
               rejections, the CPU and the heap of each data node; --pool-stage after reads them again and adds projection_pool to
               results.json (rejections during the run, CPU and heap as one reading at each end: not a peak)
  --results-json PATH   writes the measured numbers (and only those) to a JSON file: see "results.json" below
  multi-task   with --tasks URL,URL[,URL] (each engine task's own /fuse) and --balancer URL (the balancer in front of them;
               smoke.sh task-args, workflow input engine_tasks). The other checks stay on --fuse (task 1): without
               stickiness their cursor follow-ups would meet the 409 at random. Rows: a saved page made on task 1 read on task 2; the next page and a new
               page of that cursor asked on task 2 (refused with 409, F35.3a); next pages through the balancer, which has
               no stickiness (info: how many answered, how many 409); the same one-hop load against task 1 alone and
               through the balancer (queries per second, p50, p95: measured, info); each task's share of the balanced
               load from its GET /fuse/metrics before and after (fuse_query_latency count, fuse_cursors_open). Every
               task runs on the same runner, so this measures balancing, not scale-out
  multi-node   with --data-nodes N (2 or 3, smoke.sh cluster-args, workflow input data_nodes), --zone-aware, --dedicated-masters: the
               rows run in the probe phase, as the master user (a scratch index needs create rights the engine role lacks), on the
               data the checks phase loaded. Rows: cluster health is green and number_of_data_nodes is N; a scratch index with
               min(N-1, 2) replicas turns green and is deleted; shards of the fuse/smoke indices per node, counted (numbers only,
               every data node must hold some); the replicas the engine gave its own indices (info); with --zone-aware a primary
               and its replicas sit in different zones (read from _cat/nodeattrs; an info row saying so when the domain does not
               expose a zone attribute). Node names, ids and addresses are used for counting only and never stored
  --phase refresh with --renew-cmd: the engine runs on renewable credentials (credential_process, see smoke.sh refresh);
               the first credentials expire during the loop, a renewal is written part-way through, queries must go on
               answering after the first credentials' expiry

results.json (--results-json PATH, schema_version 1; the benchmark report docs/benchmarks/aws.html is built from it):
  scale, instance_type, volume_gb (from --scale, --instance-type, --volume-gb), bulk_rows, opensearch_version, date (UTC day),
  engine_host (the EC2 instance type the engine ran on, null = the GitHub runner),
  engine_budget ({maxNodes, timeoutMs, opensearch.default_search_size, with agg_bench also maxFrontier, maxEdgesPerNode} smoke.sh raised for a bulk load, from --engine-budget; null = the image's own caps),
  bulk_load {seconds, rows_per_second (both null unless every request was answered), requests, request_rows,
  requests_answered, rows_stored (the domain's Horse count after minus before), failed_rows, error (the HTTP status and the
  start of the answer of the request that stopped the load, or the first failed row; masked)},
  and, for a load run by this version, bulk_load also has: workers (load requests in flight at once, --load-streams), request_seconds_p50 / request_seconds_p95,
  shards (the domain's number_of_shards of the data index, read back, only with --index-shards), checkpoints [{requests_answered, rows_answered,
  rows_stored, seconds, reconciled}] (only a load of 100,000,000 rows or more); then
  load_sweep (only --load-sweep: {rows_per_step, request_rows, shards, go_rows_per_second, go (true | false | null: no speed at 4 or 8 streams),
  steps [{streams, rows, seconds, rows_per_second (null unless the step finished), requests, requests_answered, failed_rows, rows_stored,
  count_reconciled, request_seconds_p50/p95, loader_cpu_seconds, domain_write_rejected_during, domain_cpu_percent_after, domain_heap_percent_after
  (null when the domain refused the reading), engine_cpu_percent, engine_heap_percent (always null: not sampled), not_measured, error}]}),
  partial (true only in a file written part-way: a run that was cut off; the final write has no such key), projection [{target_rows, saved_rows, normal_run_ms, write_ms, read_back_ms,
  read_back_pages, aggregate_p50_ms, rerun_first_page_p50_ms, read_first_page_p50_ms; after a failed write also write_error
  (the HTTP status and the start of the engine's answer, masked; for a failed background projection its progress and up to
  2,000 characters of its `error`, masked) and write_failed_after_ms}], latency_ms {probe: {p50, p95, max, runs}},
  latency_ms_with_bulk_rows (the same after the bulk load), concurrency {workers, queries, right, queries_per_second,
  cursors_created, asked_again}, concurrency_with_bulk_rows, restart_healthy_seconds, probe {write_rejected, search_rejected,
  projection_index_bytes}, projection_pool (only the projection smoke: {write_rejected_during, search_rejected_during (counter after minus before; null if a node restarted),
  cpu_percent_before_max, cpu_percent_after_max, heap_percent_before_max, heap_percent_after_max: the highest node reading at that moment, not a peak}), storage (the Horse index the bulk load wrote, read in the probe phase as the master user: {index,
  primary_store_bytes, total_store_bytes (with replicas), docs, bytes_per_row_primary (primary bytes / docs, null when docs is 0),
  replicas, shards}; null when not measured. Measured after a refresh and before any force-merge (the smoke never force-merges
  that index), so it includes unmerged segments and the deleted-doc overhead; it holds for the smoke's generated Horse rows and
  is not a general figure for other data. The projection phase also fills bytes_per_row_total (total bytes / rows loaded),
  disk_used_percent_max and stages: a list, one per reading (after_bulk_load, then one after_projection per target_rows), of
  {stage, target_rows, indices {horse, projection_dragons: each {primary_store_bytes, total_store_bytes, docs, rows, bytes_per_row_primary,
  bytes_per_row_total, replicas, shards}}, node_disk [{disk_used_percent, disk_used_bytes, disk_total_bytes}], disk_used_percent_max,
  not_measured [why a figure is null]), multi_task (with --tasks: engine_tasks, balancer, saved_page_other_task, next_page_other_task
  {next_page, new_page}, next_pages_through_balancer {asked, answered, refused_409, other}, balancer_spread [requests per
  engine, most first], throughput {one_task, balanced:
  {workers, queries, right, not_right, asked_again, queries_per_second, p50_ms, p95_ms}}, per_task [{task, queries, share, cursors_open_before,
  cursors_open_after}]), cluster (null for one node and no dedicated masters; else {data_nodes, zone_aware, dedicated_masters, status
  (the health colour, set by the probe phase), shards_per_node [shards on each data node, most first, numbers only]}), checks {passed, failed, info, failed_names, failure_messages {check name: "domain=<what the domain said>; engine=<what the engine said>", masked, at most 300 characters; the error type survives}}. Anything not produced is null. The file carries no run id,
  endpoint, domain name, account, role, user, ARN, e-mail, IP or host name: the writer replaces any string that looks like one.
"""
import argparse, threading, concurrent.futures, datetime, http.client, math, csv, io, json, os, re, subprocess, sys, time, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.normpath(os.path.join(HERE, "..", "..", "..", "..", "docker", "e2e")))

import load_tutorial  # noqa: E402  (docker/e2e)
from log_tail import masked  # noqa: E402  (this folder)

PATTERNS = ["dragon", "person", "horse", "kingdom", "guild", "idx_fire_*", "idx_freeze_*", "know", "memberof",
            "originatedin", "own", "registeredin", "subjectof"]
# What the engine role may use: the tutorial's indices and the feature checks' knn index. Not in PATTERNS: the loader refreshes
# PATTERNS in one call, and a call naming an index that does not exist yet answers 404.
ROLE_PATTERNS = PATTERNS + ["smoke_knn"]
TYPES = ["Dragon", "Person", "Horse", "Kingdom", "Guild"]
# (label, cypher, relationship type, index holding the stored edges, entityB.type filter or None,
#  edge CSV, CSV of the A vertices, CSV of the B vertices)
HOPS = [("MemberOf, Person to Guild", "MATCH (a:Person)-[m:MemberOf]->(g:Guild) RETURN *", "MemberOf", "memberof", "Guild",
         "MembersOfGuilds.csv", "Person.csv", "Guilds.csv"),
        ("Own, Person to Dragon", "MATCH (a:Person)-[o:Own]->(d:Dragon) RETURN *", "Own", "own", "Dragon",
         "OwnsDragon.csv", "Person.csv", "Dragons.csv")]

rows = []        # (check, from the domain, from the engine, verdict)
results = {}     # the measured numbers for --results-json
results_ctx = ""  # "" or "_with_bulk_rows": the reads rerun on the bulk-loaded data go to their own sections
RESULTS_SCHEMA_VERSION = 1
# bulk_load before a load: nothing measured. error, requests_answered and rows_stored say why and how far a failed load got
BULK_LOAD_EMPTY = {"seconds": None, "rows_per_second": None, "requests": None, "request_rows": None, "requests_answered": None,
                   "rows_stored": None, "failed_rows": None, "error": None}
# What the results file must never hold (the unit test scans a fake run for the same patterns)
RESULTS_FORBIDDEN = [r"\b\d{12}\b", r"arn:", r"amazonaws", r"@", r"search-", r"yangdb-smoke-", r"\b\d{1,3}(?:\.\d{1,3}){3}\b", r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"]
mask_extra = []   # words of this run that failure messages must not carry (set in main: the endpoint, the GitHub run id, the domain and engine role names)
forbidden = []   # (call, detail): every 403 seen
engine_http = load_tutorial.http


def whole_search(path, status, text):
    """(status, text) of a call. A search or count answered 200 without all its shards, or timed out, becomes a 503: its
    numbers would be too low (KNOWN_ISSUES Q103). A shard with no active copy is not in `failed`, so successful is compared
    with total. Reads only the part before the hits: a page of rows is not parsed twice."""
    if status != 200 or not re.search(r"/_(search|count)\b", path):
        return status, text
    head = text.partition('"hits"')[0]
    shards = re.search(r'"_shards"\s*:\s*\{\s*"total"\s*:\s*(\d+)\s*,\s*"successful"\s*:\s*(\d+)', head)
    missing = int(shards[1]) - int(shards[2]) if shards else 0
    timed_out = re.search(r'"timed_out"\s*:\s*true', head)
    if not missing and not timed_out:
        return status, text
    return 503, f"incomplete search: {'timed out, ' if timed_out else ''}{missing} shards failed or are unavailable"


class Domain:
    """Signed calls to the domain as the engine role; every 403 is recorded with the call that caused it."""
    def __init__(self, endpoint, region, local_url=None):
        # local_url: a plain OpenSearch (the CI Docker one) for the rehearsal: no signing, no role, no botocore
        self.local = bool(local_url)
        self.base, self.region = (local_url.rstrip("/") if local_url else f"https://{endpoint}"), region

    def call(self, method, path, body=None):
        if self.local:
            return whole_search(path, *self._plain(method, path, body))
        import sigv4_call  # needs botocore, which the rehearsal does not
        status, text = sigv4_call.call(method, self.base + path, body, self.region)
        if status == 403:
            forbidden.append((f"{method} {path}", text[:300]))
        return whole_search(path, status, text)

    def call_quiet(self, method, path, body=None):
        """As call, but a 403 is not added to the list that fails the run: for the optional size readings, whose answer
        "not allowed" is "not measured", never a failure."""
        n = len(forbidden)
        out = self.call(method, path, body)
        del forbidden[n:]
        return out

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


def new_results(scale=None, instance_type=None, volume_gb=None, bulk_rows=None, version=None, today=None, standing=False, engine_image=None, engine_heap=None, standing_template=None, engine_budget=None, engine_host=None):
    """Every key exists from the start with null (not measured); the checks fill them in."""
    results.clear()
    results.update({
        "schema_version": RESULTS_SCHEMA_VERSION, "scale": scale, "instance_type": instance_type, "volume_gb": volume_gb,
        "bulk_rows": bulk_rows or None, "opensearch_version": version,
        "date": today or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d"),
        "engine_image": engine_image or None,   # the published image the run used (ghcr.io/yang-db/yang.db:X.Y.Z), null when the workflow built it
        "engine_heap": engine_heap or None,   # the engine container's heap (workflow input engine_heap, e.g. 2g), null = the image's default
        "engine_host": engine_host or None,   # the EC2 instance type the engine ran on (ec2.sh), null = the GitHub runner
        "engine_budget": engine_budget or None,   # the fuse.traversal.budget.* caps smoke.sh set for a bulk load {maxNodes, timeoutMs, opensearch.default_search_size (an engine key, not a budget)}; null = the image's own
        "standing_domain": bool(standing), "cleanup": None,   # standing_domain: the run used a domain made by hand (no name is ever written)
        "standing_template": standing_template or None,   # the stale composable template at the start of a standing-domain run: present_deleted | absent
        "bulk_load": dict(BULK_LOAD_EMPTY), "projection": [],
        "latency_ms": {}, "latency_ms_with_bulk_rows": {},
        "concurrency": None, "concurrency_with_bulk_rows": None,
        "restart_healthy_seconds": None, "multi_task": None, "cluster": None, "storage": None,
        "probe": {"write_rejected": None, "search_rejected": None, "projection_index_bytes": None},
        "checks": {"passed": 0, "failed": 0, "info": 0, "failed_names": [], "failure_messages": {}}})


def rec(key, value, ctx=False):
    """Records a measured value under results[key + results_ctx] (ctx=True) or results[key]."""
    results[key + (results_ctx if ctx else "")] = value


def scrubbed(o):
    """The same structure with every string that matches RESULTS_FORBIDDEN replaced by '[removed]'."""
    if isinstance(o, str):
        return "[removed]" if any(re.search(x, o) for x in RESULTS_FORBIDDEN) else o
    if isinstance(o, dict):
        return {scrubbed(k): scrubbed(v) for k, v in o.items()}
    if isinstance(o, list):
        return [scrubbed(v) for v in o]
    return o


def write_results(path):
    """Writes results.json: the measured numbers and the pass/fail counts. A later phase (the probe) adds its probe numbers and
    its check counts to the file an earlier phase wrote and changes nothing else in it."""
    out = dict(results)
    if os.path.exists(path):
        with open(path) as f:
            out = json.load(f)
        mine, c = results, out["checks"]
        out["checks"] = {k: c[k] + mine["checks"][k] for k in ("passed", "failed", "info")}
        out["checks"]["failed_names"] = c["failed_names"] + mine["checks"]["failed_names"]
        out["checks"]["failure_messages"] = {**c.get("failure_messages", {}), **mine["checks"]["failure_messages"]}
        if mine.get("cleanup"):   # the end-of-run cleanup of a standing domain
            out["cleanup"] = mine["cleanup"]
        if (mine.get("cluster") or {}).get("status") is not None:   # the probe phase measured the cluster
            out["cluster"] = mine["cluster"]
        if mine.get("projection_pool"):   # the pool phase (after stage) of the projection smoke
            out["projection_pool"] = mine["projection_pool"]
        if mine.get("storage") is not None:   # the probe phase measured the bulk-loaded index
            out["storage"] = mine["storage"]
        out["probe"] = {k: (mine["probe"][k] if mine["probe"].get(k) is not None else out["probe"].get(k)) for k in mine["probe"]}
    with open(path, "w") as f:
        json.dump(scrubbed(out), f, indent=2, sort_keys=True)
        f.write("\n")


def tally_checks():
    """The check counts and the name of every failed check, from the rows of this run."""
    results["checks"] = {"passed": sum(r[3] == "pass" for r in rows), "failed": sum(r[3] == "FAIL" for r in rows),
                         "info": sum(r[3] == "info" for r in rows), "failed_names": [r[0] for r in rows if r[3] == "FAIL"],
                         "failure_messages": {r[0]: failure_message(r) for r in rows if r[3] == "FAIL"}}


def failure_message(row):
    """What a failed row said, for results.json: both columns, masked as the rows' error texts are (log_tail.masked, with the
    endpoint and the run id of this run as extra words) and cut at 300 characters. The exception class, HTTP status and engine error
    text are kept: the message is there to tell the error type."""
    return f"domain={masked(str(row[1]), mask_extra)}; engine={masked(str(row[2]), mask_extra)}"[:300]


def add(check, domain, engine, ok):
    verdict = "info" if ok is None else "pass" if ok else "FAIL"
    rows.append((check, domain, engine, verdict))
    print(f"  {verdict.upper():4} {check}: domain={domain} engine={engine}", flush=True)
    try:
        _save_partial()   # after every check: a run that is cut off or killed keeps the numbers so far
    except Exception:  # noqa: BLE001
        pass   # the copy is best effort: a full disk must not fail a check


def answer_error(resp):
    """The error an answer carries, or None: at the top (`error`) or under `data` (`data.error`, where a page's error is)."""
    if isinstance(resp, dict):
        for holder in (resp, resp.get("data")):
            if isinstance(holder, dict) and holder.get("error"):
                return holder["error"]
    return None


class EngineError(Exception):
    """An answer that carries an engine error: it is an error, never an empty result (KNOWN_ISSUES Q48)."""


def engine_run(fuse, cypher, cursor=None, page_size=100000, http=None):
    """Distinct entity ids per type and distinct relationship ids of one run, like docker/e2e/doc_queries.run.
    Raises EngineError when the answer holds an error, even with a 2xx status (Q48 sent some that way)."""
    params = {"cypher": cypher, "ontology": "Dragons", "pageSize": str(page_size)}
    if cursor:
        params["cursorType"] = cursor
    d = (http or engine_http)("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(params))
    ents, rels = {}, set()

    def walk(o):
        if isinstance(o, dict):
            err = o.get("error")
            if isinstance(err, dict) and ("errorCode" in err or "errorDescription" in err):
                raise EngineError(f"{err.get('errorCode')}: {err.get('errorDescription')}")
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
        try:
            page = engine_http("GET", f"{fuse}/query/{qid}/cursor/{cid}/nextPageData?pageSize=5")
            err = answer_error(page)
            add("fetch the next page of the cursor", "-", "answered" if page and not err else err or page, bool(page) and not err)
        except urllib.error.HTTPError as e:
            # Q55: a failed page is an HTTP error status (it was 200 with the error in the body); a fail row, the checks go on
            add("fetch the next page of the cursor", "-", f"HTTP {e.code}", False)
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


BULK_HEADER = ["id", "name", "weight", "maxSpeed", "distance"]


def bulk_csv(n, first_id=10_000_000):
    """n generated Horse rows in the tutorial's horses.csv layout, ids far from the tutorial's."""
    out = io.StringIO()
    w = csv.writer(out, quoting=csv.QUOTE_ALL, lineterminator="\n")
    w.writerow(BULK_HEADER)
    for i in range(n):
        w.writerow([first_id + i, f"Bulk Horse {i}", 100 + i % 400, 10 + i % 30, i % 1000])
    return out.getvalue().encode()


def break_even(t_run, t_write, t_read):
    """Reuses of a saved result after which writing it has paid off, from three measured times (ms): re-running the
    query, running it with the projection cursor, reading the saved rows back. None when reading is not faster."""
    saved = t_run - t_read
    if saved <= 0:
        return None
    return max(0.0, t_write - t_run) / saved


def projection_where(target_rows, bulk_rows):
    """A filter on the generated Horse rows (distance = row % 1000) that picks about target_rows of them."""
    k = min(1000, max(1, -(-target_rows * 1000 // max(bulk_rows, 1))))
    return f"h.distance < {k}"


# Finer filters than distance < 1 (every 1,000th row): a second field narrows it. The generated rows have distance = row % 1000, weight = 100 + row % 400,
# maxSpeed = 10 + row % 30, so (distance < 1 and weight < 101) is every 2,000th row, (distance < 1 and maxSpeed < 11) every 3,000th, all three every 6,000th.
FINE_FILTERS = [(6000, "h.distance < 1 AND h.weight < 101 AND h.maxSpeed < 11"), (3000, "h.distance < 1 AND h.maxSpeed < 11"), (2000, "h.distance < 1 AND h.weight < 101")]


def projection_query(target_rows, bulk_rows):
    """The query a projection of about target_rows rows runs on the generated Horse rows: the filter of projection_where, and when even
    its finest filter (distance < 1, 0.1% of the rows) picks more than the target (a load of more than 1,000 times the target: 1.4 billion
    rows against "100,000" picks 1,400,000) the FINE_FILTERS entry with the fewest rows that still keeps at least the target. When even every 6,000th
    row is more than the target (233,334 rows at 1.4 billion) the finest is used and the run saves more than asked: saved_rows says how many. (A LIMIT is not
    used: the projection cursors refuse one, and a filter on id answers no rows, KNOWN_ISSUES Q90.)"""
    if bulk_rows <= 1000 * target_rows:
        return f"MATCH (h:Horse) WHERE {projection_where(target_rows, bulk_rows)} RETURN *"
    where = "h.distance < 1"   # keeps at least the target: bulk_rows > 1000 * target_rows
    for every, text in sorted(FINE_FILTERS):   # the largest step that still keeps at least the target
        if -(-bulk_rows // every) >= target_rows:
            where = text
    return f"MATCH (h:Horse) WHERE {where} RETURN *"


RUN_PAGE_SIZE = 10000   # rows asked per page when a normal run is counted: pages, never one page of everything


def page_problem(p):
    """What a page says about itself when it is not a page of rows: its keys and any truncated / error value."""
    if not isinstance(p, dict):
        return f"a {type(p).__name__}, not an object"
    return f"keys {sorted(p)}, truncated={p.get('truncated')}, error={answer_error(p)}"


def walk_entities(o, ids):
    if isinstance(o, dict):
        if "eType" in o:
            ids.setdefault(o["eType"], set()).add(o.get("id") or o.get("eID"))
        for v in o.values():
            walk_entities(v, ids)
    elif isinstance(o, list):
        for x in o:
            walk_entities(x, ids)


def engine_run_paged(fuse, cypher, page_size=RUN_PAGE_SIZE, max_pages=100000):
    """Distinct entity ids per type of one run, read page by page: POST /query/cypher (first page), then
    nextPageData until a page without rows (the documented end, docs/info/python-client.md). A truncated page or an
    error is an EngineError (a cut run is not a count). Returns ({type: count}, pages)."""
    body = {"id": f"smoke-{time.time_ns()}", "name": "smoke run", "type": "cypher", "query": cypher, "ontology": "Dragons",
            "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": page_size, "fetch": True}}}
    created = engine_http("POST", f"{fuse}/query/cypher", body)
    data = (created or {}).get("data") or {}
    qid = data.get("resourceId")
    cursors = data.get("cursorResourceInfos") or []
    cid = cursors[0].get("resourceId") if cursors else None
    page = ((cursors[0].get("pageResourceInfos") or [{}])[0].get("data") if cursors else None) or {}
    ids, pages = {}, 0
    while True:
        err = answer_error(created if pages == 0 else {"data": page}) or answer_error(page)
        if err:
            raise EngineError(str(err)[:200])
        if page.get("truncated"):
            raise EngineError(f"the run was truncated: {page['truncated']}")
        rows = (page.get("results") if isinstance(page.get("results"), dict) else page).get("assignments") or []
        pages += 1
        for r in rows:
            walk_entities(r, ids)
        if not rows or not cid or pages >= max_pages:
            return {k: len(v) for k, v in ids.items()}, pages
        page = (engine_http("GET", f"{fuse}/query/{qid}/cursor/{cid}/nextPageData?pageSize={page_size}") or {}).get("data")
        if not isinstance(page, dict):
            raise EngineError(f"a page without data: {page_problem(page)}")


def read_back_all(fuse, qid, page_size):
    """Pages through GET /query/{id}/projection with `after`; returns (rows, pages). A page of no rows is the end (the
    Python client does the same); a page that is no page at all (no `results`, an error, a truncation) is an EngineError
    that names the page's keys."""
    rows, pages, after = 0, 0, None
    while True:
        params = {"pageSize": page_size}
        if after is not None:
            params["after"] = after
        p = engine_http("GET", f"{fuse}/query/{qid}/projection?" + urllib.parse.urlencode(params)).get("data")
        if not isinstance(p, dict) or not isinstance(p.get("results"), dict) or answer_error(p) or p.get("truncated"):
            raise EngineError(f"page {pages + 1} of the read-back is not a page of rows: {page_problem(p)}")
        pages += 1
        rows += len(p["results"].get("assignments") or [])
        after = p.get("next")
        if after is None or pages > 100000:
            return rows, pages


ASYNC_PROJECTION_ROWS = 1000000   # targets of this many rows or more are saved on the engine's background thread and polled
PROJECTION_POLL_SECONDS = 5
PROJECTION_MAX_WAIT_SECONDS = 7200
PROJECTION_ERROR_CHARS = 2000   # of a failed background projection's `error`: the engine's error with its causes (300 cuts the cause off)


class ProjectionFailed(EngineError):
    """A background projection that did not finish cleanly; the message is already masked and cut (projection_failure)."""


def projection_failure(p):
    """What a progress that is not `done` says: the record without its error (masked, 400 characters), then the error the
    engine recorded (masked, up to PROJECTION_ERROR_CHARS characters: the top of a failed search, "all shards failed", says
    nothing; its cause, below it, names the reason)."""
    head = {k: v for k, v in p.items() if k != "error"}
    text = f"the projection did not finish cleanly: {masked(json.dumps(head), mask_extra)[:400]}"
    if p.get("error"):
        text += f"; error: {masked(str(p['error']), mask_extra)[:PROJECTION_ERROR_CHARS]}"
    return text


def projection_write(fuse, query, target):
    """Saves the query's rows to the projection index and returns the query id. Below ASYNC_PROJECTION_ROWS one blocking
    call (cursorType projection); from there POST /query/cypher with `async: true` answers at once and
    GET /query/{id}/projection/progress is polled until `done` (`failed` is an EngineError carrying the progress)."""
    if target < ASYNC_PROJECTION_ROWS:
        return (engine_run(fuse, query, cursor="projection", page_size=RUN_PAGE_SIZE)[2].get("data") or {}).get("resourceId")
    body = {"id": f"smoke-{time.time_ns()}", "name": "smoke projection", "type": "cypher", "query": query, "ontology": "Dragons",
            "createCursorRequest": {"cursorType": "projection", "async": True, "createPageRequest": {"pageSize": RUN_PAGE_SIZE}}}
    created = engine_http("POST", f"{fuse}/query/cypher", body)
    err = answer_error(created)
    if err:
        raise EngineError(str(err)[:200])
    qid = ((created or {}).get("data") or {}).get("resourceId")
    deadline = time.time() + PROJECTION_MAX_WAIT_SECONDS
    while True:
        p = (engine_http("GET", f"{fuse}/query/{qid}/projection/progress") or {}).get("data") or {}
        if p.get("state") == "done" and not p.get("errors"):
            return qid
        if p.get("state") != "running":   # failed, done with bulk errors, or an answer that is no progress
            raise ProjectionFailed(projection_failure(p))
        if time.time() > deadline:
            raise EngineError(f"the projection was still {p.get('state')} after {PROJECTION_MAX_WAIT_SECONDS} s: {masked(json.dumps(p))[:200]}")
        time.sleep(PROJECTION_POLL_SECONDS)


def check_projection_scale(fuse, domain, bulk_rows, targets, page_size=1000):
    """What saving a result costs and what it gives back, on the generated Horse rows: for each target size, the same
    query run normally, run with the projection cursor (the write), read back page by page and aggregated. Every time is
    measured here. The rows saved must equal the rows of the normal run (a FAIL otherwise)."""
    for target in targets:
        label = f"about {target} rows"
        q = projection_query(target, bulk_rows)
        entry = {"target_rows": target, "saved_rows": None, "normal_run_ms": None, "write_ms": None, "read_back_ms": None,
                 "read_back_pages": None, "aggregate_p50_ms": None, "rerun_first_page_p50_ms": None, "read_first_page_p50_ms": None}
        results.setdefault("projection", []).append(entry)
        try:
            t = time.perf_counter()
            ents, _ = engine_run_paged(fuse, q)
            t_run = (time.perf_counter() - t) * 1000
            entry["normal_run_ms"] = round(t_run)
            rows = ents.get("Horse", 0)
            t = time.perf_counter()
            # the projection cursor drains the whole query itself, page_size rows per bulk write: never one batch of everything
            try:
                qid = projection_write(fuse, q, target)
            except Exception as e:  # noqa: BLE001 - keep what the engine said and how long it took, then fail the row below
                # a failed background projection keeps its whole (already cut) error; any other error its first 300 characters
                entry["write_error"] = error_text(e, limit=None) if isinstance(e, ProjectionFailed) else error_text(e)
                entry["write_failed_after_ms"] = round((time.perf_counter() - t) * 1000)
                raise
            t_write = (time.perf_counter() - t) * 1000
            entry["write_ms"] = round(t_write)
            domain.call("POST", "/projection_dragons/_refresh")
            stored = domain.count("projection_dragons", {"query": {"term": {"queryId": qid}}})
            entry["saved_rows"] = stored if isinstance(stored, int) else None
            record_storage(domain, "after_projection", target_rows=target)
            add(f"projection, {label}: rows saved against rows of the normal run", rows, stored, stored == rows and rows > 0)
            t = time.perf_counter()
            read_rows, pages = read_back_all(fuse, qid, page_size)
            t_read = (time.perf_counter() - t) * 1000
            entry["read_back_ms"], entry["read_back_pages"] = round(t_read), pages
            add(f"projection, {label}: read back in pages of {page_size}", rows, f"{read_rows} rows in {pages} pages, {t_read:.0f} ms",
                read_rows == rows)
            first_run = timed(lambda: engine_run(fuse, q, page_size=100), 5)
            first_read = timed(lambda: engine_http("GET", f"{fuse}/query/{qid}/projection?pageSize=100"), 5)
            entry["rerun_first_page_p50_ms"], entry["read_first_page_p50_ms"] = round(percentile(first_run, 50)), round(percentile(first_read, 50))
            add(f"projection, {label}: first page of 100, re-running against reading", "-",
                f"re-run p50 {percentile(first_run, 50):.0f} ms, read p50 {percentile(first_read, 50):.0f} ms", None)
            agg = timed(lambda: engine_http("GET", f"{fuse}/query/{qid}/projection/aggregate?" + urllib.parse.urlencode(
                {"tag": "h", "field": "weight"})), 3)
            entry["aggregate_p50_ms"] = round(percentile(agg, 50))
            add(f"projection, {label}: aggregate over the saved rows (weight)", "-",
                f"p50 {percentile(agg, 50):.0f} ms, against {t_run:.0f} ms to run the query again", None)
            be = break_even(t_run, t_write, t_read)
            add(f"projection, {label}: normal run, projection run (the write), full read-back", "-",
                f"{t_run:.0f} ms, {t_write:.0f} ms, {t_read:.0f} ms; "
                + ("reading is not faster than re-running" if be is None else f"the write pays off after {be:.1f} reuse(s)"), None)
        except Exception as e:  # noqa: BLE001
            # an HTTPError body can be read once: the write's handler above already did
            add(f"projection, {label}", "-", entry.get("write_error", error_text(e))
                + (f" after {entry['write_failed_after_ms']} ms" if "write_failed_after_ms" in entry else ""), False)
        save_partial()


def parse_projection_sizes(text, bulk_rows):
    """The sizes of --projection-sizes as ints, or [] when the text is not 1 to 10 positive whole numbers each at most bulk_rows."""
    if not re.fullmatch(r"[1-9][0-9]*(,[1-9][0-9]*)*", text or ""):
        return []
    sizes = [int(x) for x in text.split(",")]
    return sizes if len(sizes) <= 10 and bulk_rows and all(x <= bulk_rows for x in sizes) else []


def init_engine(fuse):
    """The engine's init calls of load_tutorial.load (id generator, the Dragons ontology, the indices) without any tutorial CSV."""
    try:   # not idempotent: HTTP 500 "already exists" once the id generator index is there
        engine_http("GET", f"{fuse}/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId")
    except urllib.error.HTTPError as e:
        if "already exists" not in e.read()[:300].decode(errors="replace"):
            raise
    with open(load_tutorial.ONTOLOGY) as f:
        onto = json.load(f)
    engine_http("POST", f"{fuse}/catalog/ontology", onto)
    engine_http("GET", f"{fuse}/load/ontology/Dragons/init")
    add("engine init (id generator, Dragons ontology, indices)", "-", "done", True)


def pool_snapshot(domain, quiet=False):
    """As the master user: the write and search thread pool rejection counters (sum over the data nodes) and the highest CPU and heap
    percent of any node, now. None for a figure the domain did not answer. quiet: a refusal (403) is not recorded as a failure of the
    run, the figure is just null (the load sweep reads this as the engine role)."""
    call = getattr(domain, "call_quiet", domain.call) if quiet else domain.call
    snap = {"write_rejected": None, "search_rejected": None, "cpu_percent_max": None, "heap_percent_max": None}
    status, text = call("GET", "/_nodes/stats/thread_pool")
    if status == 200:
        nodes = json.loads(text or "{}").get("nodes", {})
        for pool in ("write", "search"):
            snap[pool + "_rejected"] = sum((n.get("thread_pool", {}).get(pool, {}) or {}).get("rejected", 0) for n in nodes.values())
    status, text = call("GET", "/_nodes/stats/os,jvm")
    if status == 200:
        nodes = json.loads(text or "{}").get("nodes", {}).values()
        cpu = [(n.get("os", {}).get("cpu", {}) or {}).get("percent") for n in nodes]
        heap = [(n.get("jvm", {}).get("mem", {}) or {}).get("heap_used_percent") for n in nodes]
        snap["cpu_percent_max"] = max((c for c in cpu if isinstance(c, (int, float))), default=None)
        snap["heap_percent_max"] = max((h for h in heap if isinstance(h, (int, float))), default=None)
    return snap


def pool_result(before, after):
    """projection_pool of results.json from the two snapshots (before may be None: its figures are then null)."""
    before = before or {}
    def delta(k):
        b, a_ = before.get(k), after.get(k)
        return a_ - b if isinstance(a_, int) and isinstance(b, int) and a_ >= b else None   # a counter that went down: a node restarted
    return {"write_rejected_during": delta("write_rejected"), "search_rejected_during": delta("search_rejected"),
            "cpu_percent_before_max": before.get("cpu_percent_max"), "cpu_percent_after_max": after.get("cpu_percent_max"),
            "heap_percent_before_max": before.get("heap_percent_max"), "heap_percent_after_max": after.get("heap_percent_max")}


def restore_tutorial(fuse, domain):
    problems = load_tutorial.load(fuse, domain.base, reset=True)
    add("tutorial data reloaded after the bulk test (rehearsal only)", "-", f"{problems} problem(s)", problems == 0)


def bulk_requests(n, request_rows):
    """(first row, rows) of each request of a bulk load of n rows, at most request_rows rows each (0: all in one)."""
    step = request_rows if request_rows and request_rows > 0 else max(n, 1)
    return [(i, min(step, n - i)) for i in range(0, n, step)]


LOAD_FIRST_ID = 10_000_000          # the first id of the generated Horse rows; the tutorial's own ids are far below
MAX_LOAD_STREAMS = 8                # most parallel load requests one run starts (the REST client of the engine keeps 10 connections per host)
MAX_INDEX_SHARDS = 24
MAX_SEARCH_SIZE = 2_147_483_647     # the engine casts opensearch.default_search_size to a 32-bit integer (KNOWN_ISSUES Q100)
SWEEP_STREAMS = (1, 2, 4, 8)
SWEEP_GO_ROWS_PER_SECOND = 90_000   # go / no-go of docs/benchmarks/LOAD_100GB_PLAN.md: 4 or 8 streams at least this fast, 0 failed rows
CHECKPOINT_PERCENTS = (10, 50, 100)
CHECKPOINT_MIN_ROWS = 100_000_000   # a load of fewer rows runs as one segment, as always
partial = {"path": None, "written": False}   # results.json written part-way (save_partial); the final write replaces it


def parse_percents(text):
    """The checkpoint percents of --load-checkpoints (comma-separated whole numbers 1 to 100, rising) as ints, or None when it is not that."""
    if not re.fullmatch(r"[1-9][0-9]{0,2}(,[1-9][0-9]{0,2})*", text or ""):
        return None
    out = [int(x) for x in text.split(",")]
    return out if all(1 <= x <= 100 for x in out) and out == sorted(set(out)) else None


def segment_bounds(n_parts, n_rows, percents):
    """Request indexes where a segment of a load ends: one per percent (rounded up), the last always n_parts. A load of fewer
    than CHECKPOINT_MIN_ROWS rows is one segment."""
    if n_rows < CHECKPOINT_MIN_ROWS or not percents:
        return [n_parts]
    bounds = sorted({min(n_parts, max(1, -(-p * n_parts // 100))) for p in percents} | {n_parts})
    return bounds


def save_partial():
    _save_partial()


def _save_partial():
    """Writes what is measured so far to results.json (marked "partial": true), so a run that is cut off keeps its numbers. The
    final write replaces it. Never overwrites a file this run did not start: another phase's results are not ours to replace."""
    path = partial["path"]
    if not path or (os.path.exists(path) and not partial["written"]):
        return
    tally_checks()
    out = dict(results)
    out["partial"] = True
    tmp = path + ".part"
    with open(tmp, "w") as f:
        json.dump(scrubbed(out), f, indent=2, sort_keys=True)
        f.write("\n")
    os.replace(tmp, path)
    partial["written"] = True


def send_requests(fuse, parts, first_id, streams, base_k=0, total=None, t_start=None):
    """Sends the requests of parts (the (first row, rows) pairs of bulk_requests), at most `streams` at a time, each exactly once.
    Request ids are first_id + first row, so no two requests share an id. One failed request (no answer, an error status) stops
    new requests; those in flight end. With streams 1 the requests go one after the other in order, as the load always did.
    {answered, answered_rows, ok, bad, first, size, error, req_seconds: [of each answered request]}; base_k and total only number the
    requests in the error text when the load runs in segments."""
    total = total or len(parts)
    t_start = t_start or time.time()
    lock = threading.Lock()
    st = {"next": 0, "stop": False}
    out = {"answered": 0, "answered_rows": 0, "ok": 0, "bad": 0, "first": None, "size": 0, "error": None, "req_seconds": []}

    def worker():
        while True:
            with lock:
                if st["stop"] or st["next"] >= len(parts):
                    return
                k = st["next"]
                st["next"] += 1
            start, rows_in = parts[k]
            body = bulk_csv(rows_in, first_id=first_id + start)
            t0 = time.time()
            try:
                resp = engine_http("POST", f"{fuse}/load/ontology/Dragons/csv/load?" + urllib.parse.urlencode(
                    {"directive": "INSERT", "type": "vertex", "label": "Horse"}), body)
            except Exception as e:  # noqa: BLE001 - an HTTP error status, a timeout or a closed connection: recorded, load stops
                with lock:
                    st["stop"] = True
                    out["size"] += len(body)
                    out["error"] = out["error"] or (f"request {base_k + k + 1} of {total} ({rows_in} rows, after "
                                                    f"{round(time.time() - t_start)} s): {error_text(e)}")
                return
            r_ok, r_bad, r_first = load_tutorial.count_outcomes(resp)
            if isinstance(resp, dict) and resp.get("error"):
                r_bad, r_first = max(r_bad, 1), r_first or load_tutorial.error_text(resp["error"])
            with lock:
                out["size"] += len(body)
                out["answered"] += 1
                out["answered_rows"] += rows_in
                out["ok"] += r_ok
                out["bad"] += r_bad
                out["first"] = out["first"] or r_first
                out["req_seconds"].append(time.time() - t0)
    if streams <= 1:
        worker()
    else:
        threads = [threading.Thread(target=worker, daemon=True) for _ in range(min(streams, len(parts)))]
        for th in threads:
            th.start()
        for th in threads:
            th.join()
    return out


def load_rows(fuse, domain, n, request_rows=0, streams=1, first_id=LOAD_FIRST_ID, percents=CHECKPOINT_PERCENTS):
    """Loads n generated Horse rows through the engine's CSV route with `streams` requests in flight, in segments (checkpoints at
    `percents` of the requests for a load of CHECKPOINT_MIN_ROWS rows or more; one segment otherwise). At the end of each segment but
    the last the requests in flight have ended, the index is refreshed and its count must equal the rows the engine said it stored
    (a difference stops the load: the speed would mean nothing), and results.json is written. Returns the figures of the load; the
    caller turns them into rows and results."""
    before = domain.count("horse")
    parts = bulk_requests(n, request_rows)
    t0 = time.time()
    cpu0 = time.process_time()
    tot = {"answered": 0, "answered_rows": 0, "ok": 0, "bad": 0, "first": None, "size": 0, "error": None, "req_seconds": []}
    checkpoints = []
    bounds = segment_bounds(len(parts), n, percents)
    lo = 0
    for hi in bounds:
        seg = send_requests(fuse, parts[lo:hi], first_id, streams, base_k=lo, total=len(parts), t_start=t0)
        for k in ("answered", "answered_rows", "ok", "bad", "size"):
            tot[k] += seg[k]
        tot["req_seconds"] += seg["req_seconds"]
        tot["first"] = tot["first"] or seg["first"]
        tot["error"] = tot["error"] or seg["error"]
        lo = hi
        if tot["error"] or tot["bad"] or hi == bounds[-1]:
            break
        domain.call("POST", "/horse/_refresh")
        counted = domain.count("horse")
        stored = counted - before if isinstance(counted, int) and isinstance(before, int) else None
        cp = {"requests_answered": tot["answered"], "rows_answered": tot["ok"], "rows_stored": stored,
              "seconds": round(time.time() - t0, 1), "reconciled": stored == tot["ok"]}
        checkpoints.append(cp)
        add(f"bulk load checkpoint at {tot['answered']} of {len(parts)} requests: the domain's count against the rows the engine stored",
            tot["ok"], stored, cp["reconciled"])
        if not cp["reconciled"]:
            tot["error"] = f"checkpoint after {tot['answered']} requests: the domain holds {stored} rows, the engine said {tot['ok']}"
            save_partial()
            break
        save_partial()
    return {"before": before, "parts": parts, "seconds": time.time() - t0, "loader_cpu_seconds": time.process_time() - cpu0,
            "checkpoints": checkpoints, "first_id": first_id, **tot}


def request_percentiles(seconds):
    """(p50, p95) of the seconds each answered request took, rounded to 0.1 s; (None, None) for no request."""
    if not seconds:
        return None, None
    return round(percentile(seconds, 50), 1), round(percentile(seconds, 95), 1)


def read_shards(domain, index="horse"):
    """The number of primary shards the domain holds for the index (read from its settings), or None when it did not say."""
    try:
        status, text = getattr(domain, "call_quiet", domain.call)("GET", f"/{index}/_settings/index.number_of_shards")
        if status != 200:
            return None
        for body in json.loads(text or "{}").values():
            return _int_or_none((((body or {}).get("settings") or {}).get("index") or {}).get("number_of_shards"))
    except Exception:  # noqa: BLE001 - an optional reading: not measured
        return None
    return None


def check_bulk_load(fuse, domain, n, restore=False, request_rows=0, streams=1, shards=None, percents=CHECKPOINT_PERCENTS):
    """n generated Horse rows through the engine's CSV route, in requests of at most request_rows rows (0: one request), with up to
    `streams` requests in flight (1: one at a time, as always; ids are disjoint by request). The engine holds a whole request in memory
    while it loads it (the CSV, a document per row, an index request per row, the id of every stored row in the answer), so the request
    size is the client's lever on the engine's heap. A request that gets no answer or an error status stops the load: results.json
    then keeps why (bulk_load.error), how far it got (requests_answered, rows_stored) and no speed, so a failed load is diagnosable
    without the run's logs. `shards` is the primary shard count the run asked for: the domain's real count is read back and must match."""
    r = load_rows(fuse, domain, n, request_rows, streams, percents=percents)
    before, parts, ok, bad, first, size = r["before"], r["parts"], r["ok"], r["bad"], r["first"], r["size"]
    entry = {"seconds": None, "rows_per_second": None, "requests": len(parts), "request_rows": parts[0][1] if parts else 0,
             "requests_answered": r["answered"], "rows_stored": None, "failed_rows": bad, "error": r["error"], "workers": streams}
    entry["request_seconds_p50"], entry["request_seconds_p95"] = request_percentiles(r["req_seconds"])
    if r["checkpoints"]:
        entry["checkpoints"] = r["checkpoints"]
    results["bulk_load"] = entry
    secs = r["seconds"]
    if first and not entry["error"]:
        entry["error"] = masked(str(first))[:300]
    domain.call("POST", "/horse/_refresh")
    after = domain.count("horse")
    if isinstance(before, int) and isinstance(after, int):
        entry["rows_stored"] = after - before
    if shards is not None:
        entry["shards"] = read_shards(domain)
    want = before + n if isinstance(before, int) else "?"
    how = "in one request" if len(parts) == 1 else f"in {len(parts)} requests of at most {entry['request_rows']} rows"
    if streams > 1:
        how += f", {streams} at a time"
    got = f"{ok} loaded, {bad} failed" + (f" (first: {str(first)[:80]})" if first else "") + f"; domain {after}"
    if entry["error"] and entry["requests_answered"] < len(parts):
        got = f"stopped at {entry['error'][:200]}; " + got
    add(f"bulk load of {n} Horse rows {how} ({size / 1e6:.1f} MB sent): stored after", want, got,
        bad == 0 and after == want and entry["requests_answered"] == len(parts))
    if shards is not None:
        add(f"primary shards of the data index: asked, read back from the domain", shards, entry["shards"], entry["shards"] == shards)
    if entry["requests_answered"] == len(parts):   # a speed only for a load that was answered in full
        entry["seconds"], entry["rows_per_second"] = round(secs, 1), round(n / max(secs, 0.001))
        add("bulk load speed", "-", f"{secs:.0f} s, {n / max(secs, 0.001):.0f} rows/s", None)
    if entry["requests_answered"] == len(parts):   # a load that stopped has no size worth reading
        record_storage(domain, "after_bulk_load", rows_loaded=entry["rows_stored"])
    save_partial()
    if restore:   # the CI rehearsal shares its OpenSearch with the steps after it: put the tutorial data back
        restore_tutorial(fuse, domain)


def sweep_go(steps, threshold=SWEEP_GO_ROWS_PER_SECOND):
    """The go / no-go of the load plan from the measured steps: True when the 4-stream or the 8-stream step loaded at least
    `threshold` rows per second with no failed row and a count that matched; False when both ran and neither did; None when
    neither of them has a speed (not measured: a go or no-go from nothing is not given)."""
    judged = [s for s in steps if s.get("streams") in (4, 8)]
    fast = [s for s in judged if isinstance(s.get("rows_per_second"), (int, float)) and s["rows_per_second"] >= threshold
            and s.get("failed_rows") == 0 and s.get("count_reconciled") is True]
    if fast:
        return True
    return False if any(s.get("rows_per_second") is not None for s in judged) else None


def check_load_sweep(fuse, domain, rows_per_step, request_rows=0, streams_list=SWEEP_STREAMS, shards=None):
    """The load sweep of docs/benchmarks/LOAD_100GB_PLAN.md: rows_per_step Horse rows at each stream count in turn, into one index, with
    ids that continue where the step before ended. Each step records rows/s, failed rows, the count reconciled against the domain, the
    seconds per request (p50, p95), the loader's own CPU seconds and the domain's write rejections, CPU and heap (read as the engine
    role: null when the domain refuses it). The engine's CPU and heap are not sampled by this harness: "not measured". The steps run
    in order and each step's numbers are written to results.json when it ends, so a run that is cut off keeps them."""
    sweep = {"rows_per_step": rows_per_step, "request_rows": request_rows, "shards": shards, "go_rows_per_second": SWEEP_GO_ROWS_PER_SECOND,
             "go": None, "steps": []}
    results["load_sweep"] = sweep
    first_id = LOAD_FIRST_ID
    for streams in streams_list:
        step = {"streams": streams, "rows": rows_per_step, "seconds": None, "rows_per_second": None, "requests": None,
                "requests_answered": None, "failed_rows": None, "rows_stored": None, "count_reconciled": None,
                "request_seconds_p50": None, "request_seconds_p95": None, "loader_cpu_seconds": None, "error": None,
                "domain_write_rejected_during": None, "domain_cpu_percent_after": None, "domain_heap_percent_after": None,
                "engine_cpu_percent": None, "engine_heap_percent": None, "not_measured": ["engine_cpu_percent", "engine_heap_percent"]}
        sweep["steps"].append(step)
        snap0 = pool_snapshot(domain, quiet=True)
        r = load_rows(fuse, domain, rows_per_step, request_rows, streams, first_id=first_id, percents=())
        first_id += rows_per_step
        domain.call("POST", "/horse/_refresh")
        after = domain.count("horse")
        snap1 = pool_snapshot(domain, quiet=True)
        before, parts = r["before"], r["parts"]
        step.update(requests=len(parts), requests_answered=r["answered"], failed_rows=r["bad"], loader_cpu_seconds=round(r["loader_cpu_seconds"], 1),
                    error=r["error"] or (masked(str(r["first"]))[:300] if r["first"] else None))
        step["request_seconds_p50"], step["request_seconds_p95"] = request_percentiles(r["req_seconds"])
        if isinstance(before, int) and isinstance(after, int):
            step["rows_stored"] = after - before
            step["count_reconciled"] = after - before == r["ok"]
        done = r["answered"] == len(parts) and r["bad"] == 0 and r["error"] is None
        if done:
            step["seconds"], step["rows_per_second"] = round(r["seconds"], 1), round(rows_per_step / max(r["seconds"], 0.001))
        if isinstance(snap0.get("write_rejected"), int) and isinstance(snap1.get("write_rejected"), int) and snap1["write_rejected"] >= snap0["write_rejected"]:
            step["domain_write_rejected_during"] = snap1["write_rejected"] - snap0["write_rejected"]
        step["domain_cpu_percent_after"], step["domain_heap_percent_after"] = snap1.get("cpu_percent_max"), snap1.get("heap_percent_max")
        add(f"load sweep, {streams} stream(s): {rows_per_step} rows, count of the domain against the rows the engine stored",
            r["ok"], step["rows_stored"], step["count_reconciled"] is True and done)
        add(f"load sweep, {streams} stream(s): speed", "-", (f"{step['seconds']} s, {step['rows_per_second']} rows/s" if done else f"not measured ({step['error'] or 'the load did not finish'})")
            + f"; failed rows {step['failed_rows']}; request p50 / p95 {step['request_seconds_p50']} / {step['request_seconds_p95']} s", None)
        save_partial()
        if not done or step["count_reconciled"] is not True:
            break   # a step with failures or lost rows has no speed, and the next step would only add rows on top of it
    sweep["go"] = sweep_go(sweep["steps"])
    results["bulk_rows"] = sum(s["rows"] for s in sweep["steps"] if s["rows_stored"])
    add(f"load sweep go / no-go ({SWEEP_GO_ROWS_PER_SECOND} rows/s at 4 or 8 streams, 0 failed rows)", "-",
        {True: "go", False: "no-go", None: "not measured"}[sweep["go"]], None)


def percentile(values, q):
    """Nearest-rank percentile of a non-empty list."""
    v = sorted(values)
    return v[max(0, min(len(v) - 1, math.ceil(q / 100 * len(v)) - 1))]


def timed(fn, n):
    out = []
    for _ in range(n):
        t = time.perf_counter()
        fn()
        out.append((time.perf_counter() - t) * 1000)
    return out


def latency_row(label, ms):
    results.setdefault("latency_ms" + results_ctx, {})[label] = {
        "p50": round(percentile(ms, 50)), "p95": round(percentile(ms, 95)), "max": round(max(ms)), "runs": len(ms)}
    add(f"latency, {label} ({len(ms)} runs)", "-",
        f"p50 {percentile(ms, 50):.0f} ms, p95 {percentile(ms, 95):.0f} ms, max {max(ms):.0f} ms", None)


READ_BACK_CAP = 10_000_000   # the full count of every Horse is skipped above this many rows (--read-back-cap): at 100M it did not finish


def check_scale_reads(fuse, domain, runs=10, cap=READ_BACK_CAP, bulk_rows=None):
    """--rerun-after-bulk: the read checks again with the bulk-loaded Horse rows in the domain, and the latency of reading them."""
    global results_ctx
    results_ctx = "_with_bulk_rows"
    try:
        _scale_reads(fuse, domain, runs, cap=cap, bulk_rows=bulk_rows)
    finally:
        results_ctx = ""


def budget_refusal(body):
    """The ': budget=maxNodes limit=5000000 hop=A' of a 422 body (the fields FuseError carries next to errorDescription, at
    any depth: docs/tutorial/sample/dragons/traversal-budgets.md), or '' when the body names no budget (the status alone)."""
    def find(o):
        if isinstance(o, dict):
            if o.get("budget") or o.get("hop"):
                return o
            o = list(o.values())
        for v in (o if isinstance(o, list) else []):
            hit = find(v)
            if hit:
                return hit
        return None
    try:
        hit = find(json.loads(body))
    except ValueError:
        return ""
    if not hit:
        return ""
    return ": " + " ".join(f"{k}={masked(str(hit[k]))[:40]}" for k in ("budget", "limit", "hop") if hit.get(k) is not None)


def error_text(e, limit=300):
    """What a failed call says, for a row: the HTTP status and the start of the answer's body (the engine's own error
    text, which `HTTP Error 500: Internal Server Error` alone hides), or the exception. Words that could name the
    domain or the account are removed (log_tail.masked)."""
    if isinstance(e, urllib.error.HTTPError):
        try:
            body = e.read().decode("utf-8", "replace") if e.fp is not None else ""
        except Exception:  # noqa: BLE001 - a body that can't be read is no body
            body = ""
        if e.code == 422:   # a refused budget: only the budget, its limit and the hop (no requestId, no urls)
            return "HTTP 422" + budget_refusal(body)
        body = masked(body)[:limit]
        return f"HTTP {e.code}" + (f": {body}" if body else "")
    return f"{type(e).__name__}: {masked(str(e))[:limit]}"


NO_ANSWER = (ConnectionResetError, ConnectionRefusedError, BrokenPipeError, http.client.RemoteDisconnected)


def no_answer(e):
    """True when a call got no HTTP answer at all: the connection was refused, or closed before any status line
    (http.client.RemoteDisconnected), bare or wrapped in a URLError. An HTTP status, an engine error and a timeout are answers."""
    if isinstance(e, urllib.error.HTTPError):
        return False
    return isinstance(e, NO_ANSWER) or (isinstance(e, urllib.error.URLError) and isinstance(e.reason, NO_ANSWER))


def once_more(call, asked_again):
    """call(), and once more when it got no HTTP answer (no_answer): appends what the first try said to asked_again.
    Q59: under a burst of 10 concurrent new connections, one now and then is closed with no answer and never reaches
    the engine (its log has no line for it; CI runs [run id removed] and [run id removed]). A second failure is raised."""
    try:
        return call()
    except Exception as e:  # noqa: BLE001 - only a connection with no answer is asked again
        if not no_answer(e):
            raise
        asked_again.append(error_text(e))   # list.append is atomic under the GIL
        return call()


def asked_again_text(asked_again):
    """The words a row adds for the requests asked again (Q59), or nothing."""
    if not asked_again:
        return ""
    return f"; {len(asked_again)} asked again after the connection closed with no answer (Q59): {asked_again[0]}"


SCALE_COUNT_RUNS = 2   # the paged count of every Horse at scale: each run reads all the rows (about 35 s at 500,500)


def _scale_reads(fuse, domain, runs, count_runs=SCALE_COUNT_RUNS, cap=READ_BACK_CAP, bulk_rows=None):
    want = domain.count("horse")
    add("reads with the bulk rows loaded", "-", f"horse documents in the domain: {want}", None)
    count_name = f"count of Horse (bulk rows), in pages of {RUN_PAGE_SIZE}"
    if (bulk_rows or want) > cap:   # the rows loaded, not the index (it also holds the tutorial rows)
        # engine_run_paged keeps every distinct id in memory (walk_entities): the cost grows with the rows, not with the page size
        add(count_name, "-", f"not measured: skipped above {cap} rows ({want} in the domain); the load checkpoints reconciled the counts", None)
    else:
        # the count reads every Horse in pages of RUN_PAGE_SIZE: one page of all of them answered 500 at 500,500 rows
        try:
            counted = []
            ms = timed(lambda: counted.append(engine_run_paged(fuse, "MATCH (a:Horse) RETURN *")), count_runs)
            (ents, pages) = counted[-1]
            add(count_name, want, f"{ents.get('Horse')} in {pages} pages", all(c[0].get("Horse") == want for c in counted))
            latency_row(f"count of Horse (bulk rows, pages of {RUN_PAGE_SIZE})", ms)
        except Exception as e:  # noqa: BLE001
            add(count_name, want, error_text(e), False)
    try:
        latency_row("first page of 10 Horses", timed(lambda: engine_run(fuse, "MATCH (a:Horse) RETURN *", page_size=10), runs))
    except Exception as e:  # noqa: BLE001
        add("first page of 10 Horses", "-", error_text(e), False)
    for step in (check_latency, check_concurrency, check_budgets):
        try:
            step(fuse, domain)
        except Exception as e:  # noqa: BLE001
            add(step.__name__ + " (bulk rows loaded)", "-", f"{type(e).__name__}: {str(e)[:200]}", False)


def check_latency(fuse, domain, runs=20):
    latency_row("count of Dragon", timed(lambda: engine_run(fuse, "MATCH (a:Dragon) RETURN *"), runs))
    latency_row("one hop MemberOf", timed(lambda: engine_run(fuse, HOPS[0][1]), runs))
    latency_row("first page of 10 Persons", timed(lambda: engine_run(fuse, "MATCH (a:Person) RETURN *", page_size=10), runs))


def check_concurrency(fuse, domain, workers=10, per_worker=5):
    want = edges_with_both_ends(*HOPS[0][5:])
    t = time.perf_counter()
    started = datetime.datetime.now(datetime.timezone.utc)
    failed_at = []  # Q54: when each failure happened (UTC), to read the engine log of that moment
    asked_again = []   # Q59: requests that got no HTTP answer, asked once more (once_more)
    def one(_):
        try:
            return once_more(lambda: engine_run(fuse, HOPS[0][1]), asked_again)[1]
        except Exception as e:  # noqa: BLE001 - an error is an answer too: counted and named
            failed_at.append(datetime.datetime.now(datetime.timezone.utc))
            return f"{type(e).__name__}: {str(e)[:60]}"
    with concurrent.futures.ThreadPoolExecutor(workers) as pool:
        answers = list(pool.map(one, range(workers * per_worker)))
    secs = time.perf_counter() - t
    if failed_at:
        # one line a later step can read (docker/e2e/os_diagnostics.py --window-from-log): the window of the failures
        print(f"CONCURRENCY_WINDOW from={min(failed_at):%Y-%m-%d %H:%M:%S.%f} to={max(failed_at):%Y-%m-%d %H:%M:%S.%f} "
              f"started={started:%Y-%m-%d %H:%M:%S.%f} failures={len(failed_at)}", flush=True)
    wrong = {}
    for a in answers:
        if a != want:
            wrong[a] = wrong.get(a, 0) + 1
    rec("concurrency", {"workers": workers, "queries": len(answers), "right": len(answers) - sum(wrong.values()),
                        "queries_per_second": round(len(answers) / secs, 1), "cursors_created": None}, ctx=True)
    add(f"{workers} workers, {workers * per_worker} one-hop queries, each answers {want}", f"CSV {want}",
        f"{len(answers) - sum(wrong.values())} of {len(answers)} right, {len(answers) / secs:.1f} queries/s"
        + (f"; the others answered {wrong}" if wrong else "") + asked_again_text(asked_again), not wrong)
    run_again = len(asked_again)

    def create(i):
        body = {"id": f"smoke-conc-{i}", "name": f"smoke concurrent {i}", "ontology": "Dragons",
                "query": {"ont": "Dragons", "name": "all kingdoms", "elements": [
                    {"type": "Start", "eNum": 0, "next": 1}, {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Kingdom"}]},
                "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}}
        res = once_more(lambda: engine_http("POST", f"{fuse}/query", body), asked_again)
        return bool((res.get("data") or {}).get("cursorResourceInfos"))
    with concurrent.futures.ThreadPoolExecutor(workers) as pool:
        made = list(pool.map(create, range(workers)))
    results["concurrency" + results_ctx]["cursors_created"] = sum(made)
    results["concurrency" + results_ctx]["asked_again"] = len(asked_again)
    add(f"{workers} queries with a cursor created at once", "-",
        f"{sum(made)} of {workers} created" + asked_again_text(asked_again[run_again:]), all(made))


def check_index_settings(fuse, domain):
    """What the engine gave its indices (engine config of the smoke test: no codec, default shards and replicas)."""
    for index in ("dragon", "memberof"):
        status, text = domain.call("GET", f"/{index}/_settings")
        if status != 200:
            add(f"settings of the index {index}", "-", f"HTTP {status}", False)
            continue
        s = next(iter(json.loads(text).values()))["settings"]["index"]
        add(f"settings of the index {index}", f"shards {s.get('number_of_shards')}, replicas {s.get('number_of_replicas')}, "
            f"codec {s.get('codec', 'none set')}", "-", None)


def engine_healthy(fuse, timeout=300):
    t = time.time()
    while time.time() - t < timeout:
        try:
            with urllib.request.urlopen(fuse + "/health", timeout=5) as r:
                if r.status == 200:
                    return round(time.time() - t)
        except Exception:  # noqa: BLE001 - not up yet
            pass
        time.sleep(3)
    return None


RESTART_QUERY_TTL_MS = 3600000   # the query made before the restart lives an hour; the default (_volatile) is 5 minutes


def stored_view(domain, qid, cid, now_ms=None):
    """What fuse_system holds for a query and its cursor, in words for a row: kind, storage type, age against ttl, and
    the cursor's state. No ids (the query id is the smoke's own name)."""
    now_ms = now_ms or int(time.time() * 1000)
    status, text = domain.call("POST", "/fuse_system/_search", {
        "query": {"ids": {"values": [qid, f"{qid}/{cid}"]}},
        "_source": ["kind", "storageType", "ttl", "creationTime", "state", "heartbeat"]})
    if status != 200:
        return f"fuse_system search: HTTP {status}"
    parts = []
    for hit in (json.loads(text or "{}").get("hits") or {}).get("hits") or []:
        s = hit.get("_source") or {}
        try:
            if s.get("kind") == "query":
                age, ttl = (now_ms - int(s["creationTime"])) / 1000, int(s["ttl"]) / 1000
                parts.append(f"query: {s.get('storageType')}, {age:.0f} s old, ttl {ttl:.0f} s"
                             + (", expired" if s.get("storageType") != "_stored" and age > ttl else ""))
            elif s.get("kind") == "cursor":
                beat = s.get("heartbeat")
                parts.append(f"cursor: state {s.get('state')}"
                             + (f", last heartbeat {(now_ms - int(beat)) / 1000:.0f} s ago" if beat is not None else ""))
        except (KeyError, TypeError, ValueError) as e:
            parts.append(f"{s.get('kind')}: unreadable ({type(e).__name__})")
    return "; ".join(sorted(parts)) or "neither the query nor the cursor document is there"


def old_cursor_requests(fuse, qid, cid):
    """The next page and a new page of a cursor: (what, HTTP status or None, what the engine said)."""
    out = []
    for what, method, url, body in (
            ("next page", "GET", f"{fuse}/query/{qid}/cursor/{cid}/nextPageData?pageSize=5", None),
            ("new page", "POST", f"{fuse}/query/{qid}/cursor/{cid}/page", {"pageSize": 5})):
        try:
            page = engine_http(method, url, body)
            out.append((what, None, "answered" if page and not answer_error(page) else
                        f"error {masked(str(answer_error(page) or page))[:300]}"))
        except urllib.error.HTTPError as e:
            out.append((what, e.code, error_text(e)))
    return out


def all_healthy(urls, timeout=300):
    """Seconds until every one of these engines answers /health (one after the other), or None."""
    t = time.time()
    for u in urls:
        if engine_healthy(u, max(1, timeout - (time.time() - t))) is None:
            return None
    return round(time.time() - t)


def check_restart(fuse, domain, restart_cmd, timeout=300, tutorial_query="smoke-persons", tasks=None):
    # The cursor asked for after the restart is made here, just before it, with a ttl of an hour. The tutorial query of
    # check_fuse_system is _volatile with the default ttl of 5 minutes: on a long run (scale=large, 500k rows) it had
    # expired by the restart, and the engine answered as for a query it does not know (404, and 500 on the page route)
    qid, cid = f"smoke-restart-{time.time_ns()}", None
    try:
        made = engine_http("POST", f"{fuse}/query", {
            "id": qid, "name": "before restart", "ontology": "Dragons", "ttl": RESTART_QUERY_TTL_MS,
            "query": {"ont": "Dragons", "name": "all persons", "elements": [
                {"type": "Start", "eNum": 0, "next": 1}, {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Person"}]},
            "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}})
        data = (made or {}).get("data") or {}
        qid = data.get("resourceId") or qid
        cursors = data.get("cursorResourceInfos") or []
        cid = cursors[0].get("resourceId") if cursors else None
        add("a query with a cursor made just before the restart", "-", f"cursor {cid}", bool(cid))
    except Exception as e:  # noqa: BLE001
        add("a query with a cursor made just before the restart", "-", error_text(e), False)
    domain.call("POST", "/fuse_system/_refresh")   # the engine finds a query's cursors by a search: make them searchable
    before = {k: domain.count("fuse_system", {"query": {"match": {"kind": k}}}) for k in ("query", "cursor", "page")}
    # one line the workflow reads (`docker logs --since`) to put the engine log after the restart on the run page
    print(f"RESTART_AT={datetime.datetime.now(datetime.timezone.utc):%Y-%m-%dT%H:%M:%SZ}", flush=True)
    subprocess.run(restart_cmd, shell=True, check=True)
    # several tasks (--tasks): the restart command restarts each and then the balancer; wait until each task answers,
    # so the multi-task setup is whole again for any later step
    back = all_healthy(tasks, timeout) if tasks else engine_healthy(fuse, timeout)
    results["restart_healthy_seconds"] = back
    add("restart the engine: it is healthy again after", "-", f"{back} s" if back is not None else "not in %d s" % timeout, back is not None)
    if back is None:
        return
    for k, n in before.items():
        now = domain.count("fuse_system", {"query": {"match": {"kind": k}}})
        add(f"fuse_system documents of kind {k}, before and after the restart", n, now, isinstance(now, int) and now > 0)
    ents, _, _ = engine_run(fuse, "MATCH (a:Dragon) RETURN *")
    want = domain.count("dragon")
    add("count of Dragon after the restart", want, ents.get("Dragon"), want == ents.get("Dragon"))
    created = engine_http("POST", f"{fuse}/query", {"id": "smoke-after-restart", "name": "after restart", "ontology": "Dragons",
                          "query": {"ont": "Dragons", "name": "kingdoms", "elements": [
                              {"type": "Start", "eNum": 0, "next": 1}, {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Kingdom"}]},
                          "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}})
    add("a new query with a cursor after the restart", "-", "created" if (created.get("data") or {}).get("cursorResourceInfos") else created,
        bool((created.get("data") or {}).get("cursorResourceInfos")))
    # the cursor made before the restart has no iterator here (continuing it is the planned F35.3b): its next page and
    # a new page are refused with 409 (F35.3a, Q55), not a 500. The row shows what the engine said and what the store holds
    if cid:
        held = stored_view(domain, qid, cid)
        for what, code, said in old_cursor_requests(fuse, qid, cid):
            add(f"the cursor made before the restart, {what}: refused with 409", "HTTP 409", f"{said} (store: {held})", code == 409)
    # the tutorial query of check_fuse_system, as it is now (info): past its ttl the engine no longer serves it
    for what, code, said in old_cursor_requests(fuse, tutorial_query, "1"):
        add(f"the tutorial query's cursor after the restart, {what} (info)", "-",
            f"{said} (store: {stored_view(domain, tutorial_query, '1')})", None)


MULTI_TASK_WORKERS = 10     # the load of the throughput rows: the same on one task and through the balancer
MULTI_TASK_QUERIES = 100
MULTI_TASK_NEXT_PAGES = 6   # next pages asked through the balancer of one cursor made through it
LOAD_NOT_RIGHT_KEPT = 5     # the wrong answers of a load run kept in results.json (each is said, error_text)


def fetch_text(url, timeout=30):
    with urllib.request.urlopen(url, timeout=timeout) as r:
        return r.read().decode("utf-8", "replace")


def parse_metrics(text):
    """From GET /fuse/metrics (Prometheus text, F15): the queries the engine timed so far (the count of
    fuse_query_latency_seconds, every language) and its open cursors (fuse_cursors_open). Not there: None."""
    queries = cursors = None
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        name = re.split(r"[{\s]", line, maxsplit=1)[0]
        try:
            value = float(line.rsplit(None, 1)[1])
        except (IndexError, ValueError):
            continue
        if name == "fuse_query_latency_seconds_count":
            queries = (queries or 0) + value
        elif name == "fuse_cursors_open":
            cursors = value
    return {"queries": None if queries is None else int(queries), "cursors_open": None if cursors is None else int(cursors)}


def task_metrics(tasks):
    """parse_metrics of each task, in order; a task whose /metrics fails has None values and the error."""
    out = []
    for t in tasks:
        try:
            out.append(parse_metrics(fetch_text(t + "/metrics")))
        except Exception as e:  # noqa: BLE001 - a failed scrape is a measure too
            out.append({"queries": None, "cursors_open": None, "error": error_text(e)})
    return out


def engine_run_seen(fuse, cypher):
    """engine_run's relationship count, and which engine served the request: the X-Upstream-Addr header balancer.sh adds
    (an address, only counted, never stored or printed). None without the header."""
    seen = {}

    def http(method, url, body=None, timeout=600):
        req = urllib.request.Request(url, method=method, headers={"Accept": "application/json"})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            seen["addr"] = r.headers.get("X-Upstream-Addr")
            raw = r.read()
        return json.loads(raw) if raw else None
    return engine_run(fuse, cypher, http=http)[1], seen.get("addr")


def load_run(fuse, workers=MULTI_TASK_WORKERS, queries=MULTI_TASK_QUERIES, served=None):
    """`queries` one-hop queries from `workers` threads against one URL: how many answered right, queries per second,
    p50 and p95 of each query's time. A failed or wrong answer counts as not right, and not_right says what each was (in
    order, the first LOAD_NOT_RIGHT_KEPT): the status and body (error_text), the relationship count, or the exception.
    A request that got no HTTP answer is asked once more (once_more, Q59) and asked_again says what the first try got.
    With `served` (a dict), each request goes through engine_run_seen and served[engine address] counts the requests
    each engine answered."""
    want = edges_with_both_ends(*HOPS[0][5:])
    asked_again = []

    def one(_):
        t = time.perf_counter()
        try:
            if served is None:
                got = once_more(lambda: engine_run(fuse, HOPS[0][1]), asked_again)[1]
            else:
                got, addr = once_more(lambda: engine_run_seen(fuse, HOPS[0][1]), asked_again)
                served[addr] = served.get(addr, 0) + 1   # dict updates are atomic enough under the GIL for a count
            wrong = None if got == want else f"{got} relationships, not {want}"
        except Exception as e:  # noqa: BLE001 - counted as not right, and said
            wrong = error_text(e)
        return (time.perf_counter() - t) * 1000, wrong
    t = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(workers) as pool:
        done = list(pool.map(one, range(queries)))
    secs = time.perf_counter() - t
    ms = [d[0] for d in done]
    return {"workers": workers, "queries": queries, "right": sum(d[1] is None for d in done),
            "not_right": [d[1] for d in done if d[1] is not None][:LOAD_NOT_RIGHT_KEPT],
            "asked_again": asked_again[:LOAD_NOT_RIGHT_KEPT],
            "queries_per_second": round(queries / max(secs, 0.001), 1),
            "p50_ms": round(percentile(ms, 50)), "p95_ms": round(percentile(ms, 95))}


def only_bad_gateway(r):
    """True when every wrong answer of a load_run is an HTTP 502 and all of them were kept (none cut by LOAD_NOT_RIGHT_KEPT)."""
    wrong = r["queries"] - r["right"]
    kept = r.get("not_right", [])
    return 0 < wrong == len(kept) and all(str(k).startswith("HTTP 502") for k in kept)


def load_row(r):
    """The text of a load_run row: right of asked, the rate and the times; what the first two wrong answers were; and the
    requests asked again (Q59)."""
    said = f"{r['right']} of {r['queries']} right, {r['queries_per_second']} queries/s, p50 {r['p50_ms']} ms, p95 {r['p95_ms']} ms"
    wrong = r["queries"] - r["right"]
    if wrong:
        shown = r.get("not_right", [])[:2]
        said += "; not right: " + "; ".join(shown) + (f"; and {wrong - len(shown)} more" if wrong > len(shown) else "")
    return said + asked_again_text(r.get("asked_again"))


def task_query(fuse, name):
    """A query (ttl an hour) with a cursor and its first page, made on one engine: (query id, cursor id, page id)."""
    made = engine_http("POST", f"{fuse}/query", {
        "id": name, "name": name, "ontology": "Dragons", "ttl": RESTART_QUERY_TTL_MS,
        "query": {"ont": "Dragons", "name": "all persons", "elements": [
            {"type": "Start", "eNum": 0, "next": 1}, {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Person"}]},
        "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}})
    data = (made or {}).get("data") or {}
    cursors = data.get("cursorResourceInfos") or []
    pages = (cursors[0].get("pageResourceInfos") or []) if cursors else []
    return (data.get("resourceId") or name, cursors[0].get("resourceId") if cursors else None,
            pages[0].get("resourceId") if pages else None)


def check_multi_task(balancer, domain, tasks, workers=MULTI_TASK_WORKERS, queries=MULTI_TASK_QUERIES, next_pages=MULTI_TASK_NEXT_PAGES):
    """--tasks: several engine tasks behind a balancer, each also reached directly. Every task is on this runner."""
    n = len(tasks)
    mt = {"engine_tasks": n, "balancer": "nginx least_conn", "saved_page_other_task": None, "next_page_other_task": None,
          "next_pages_through_balancer": None, "balancer_spread": None, "throughput": {"one_task": None, "balanced": None}, "per_task": []}
    results["multi_task"] = mt
    # (1) and (2): what one task made, asked of another
    qid = cid = pid = None
    try:
        qid, cid, pid = task_query(tasks[0], f"smoke-multi-{time.time_ns()}")
        add("multi-task: a query, a cursor and its first page made on task 1", "-", f"cursor {cid}, page {pid}", bool(cid and pid))
    except Exception as e:  # noqa: BLE001
        add("multi-task: a query, a cursor and its first page made on task 1", "-", error_text(e), False)
    if cid:
        domain.call("POST", "/fuse_system/_refresh")   # the other task finds the documents by a search
        if pid:
            try:
                page = engine_http("GET", f"{tasks[1]}/query/{qid}/cursor/{cid}/page/{pid}/data")
                err = answer_error(page)
                ok = bool(page) and not err
                mt["saved_page_other_task"] = "answered" if ok else "error"
                add("multi-task: the saved first page read on task 2", "-",
                    "answered" if ok else f"error {masked(str(err or page))[:300]}", ok)
            except urllib.error.HTTPError as e:
                mt["saved_page_other_task"] = f"HTTP {e.code}"
                add("multi-task: the saved first page read on task 2", "-", error_text(e), False)
        held = stored_view(domain, qid, cid)
        answers = {}
        for what, code, said in old_cursor_requests(tasks[1], qid, cid):
            answers[what.replace(" ", "_")] = code if code is not None else (200 if said == "answered" else None)
            add(f"multi-task: the cursor made on task 1, {what} asked on task 2: refused with 409 (F35.3a)", "HTTP 409",
                f"{said} (store: {held})", code == 409)
        mt["next_page_other_task"] = answers
    # through the balancer, no stickiness: the next pages of one cursor go to whichever task least_conn picks
    try:
        bq, bc, _ = task_query(balancer, f"smoke-multi-lb-{time.time_ns()}")
        tally = {"asked": next_pages, "answered": 0, "refused_409": 0, "other": 0}
        others = []   # what the "other" answers were: the first two, status and the start of the body
        for _ in range(next_pages if bc else 0):
            try:
                page = engine_http("GET", f"{balancer}/query/{bq}/cursor/{bc}/nextPageData?pageSize=5")
                err = answer_error(page)
                tally["other" if err else "answered"] += 1
                if err:
                    others.append(f"2xx with an error: {masked(str(err))[:150]}")
            except urllib.error.HTTPError as e:
                tally["refused_409" if e.code == 409 else "other"] += 1
                if e.code != 409:
                    others.append(error_text(e, limit=150))
        mt["next_pages_through_balancer"] = tally if bc else None
        add(f"multi-task: {next_pages} next pages of one cursor through the balancer (no stickiness)", "-",
            (f"{tally['answered']} answered, {tally['refused_409']} refused with 409, {tally['other']} other"
             + (f" ({'; '.join(others[:2])})" if others else "")) if bc else "no cursor made",
            None if bc else False)
    except Exception as e:  # noqa: BLE001
        add(f"multi-task: {next_pages} next pages of one cursor through the balancer (no stickiness)", "-", error_text(e), False)
    # (3) the same load on task 1 alone, then through the balancer; (4) each task's share of the balanced load
    one = load_run(tasks[0], workers, queries)
    mt["throughput"]["one_task"] = one
    before = task_metrics(tasks)
    served = {}
    balanced = load_run(balancer, workers, queries, served=served)
    after = task_metrics(tasks)
    mt["throughput"]["balanced"] = balanced
    for label, r in (("task 1 directly", one), (f"the balancer, {n} tasks", balanced)):
        # through the runner's nginx, an HTTP 502 alone is a warning (info), not a FAIL: the dropped connection of Q59
        warn = r is balanced and only_bad_gateway(r)
        add(f"multi-task: {queries} one-hop queries from {workers} workers, {label}", "-",
            load_row(r) + ("; HTTP 502 from the rehearsal balancer only: a warning (Q59)" if warn and r["right"] != r["queries"] else ""),
            None if r["right"] == r["queries"] or warn else False)
    # the spread as the balancer saw it (its X-Upstream-Addr header): requests per engine, most first, no address kept
    spread = sorted((n for a, n in served.items() if a), reverse=True)
    mt["balancer_spread"] = spread or None
    unseen = served.get(None, 0)
    add("multi-task: requests each engine answered through the balancer (its X-Upstream-Addr header)", "-",
        (" / ".join(str(n) for n in spread) + f" of {queries}" + (f", {unseen} without the header" if unseen else ""))
        if spread else "no X-Upstream-Addr header seen", None)
    deltas = [None if b["queries"] is None or a["queries"] is None else a["queries"] - b["queries"] for b, a in zip(before, after)]
    total = sum(d for d in deltas if d is not None)
    for i, (b, a, d) in enumerate(zip(before, after, deltas), 1):
        share = round(d / total, 2) if d is not None and total else None
        mt["per_task"].append({"task": i, "queries": d, "share": share,
                               "cursors_open_before": b["cursors_open"], "cursors_open_after": a["cursors_open"]})
        if d is None:
            # the first CI rehearsal (2026-12-17): the timer is not there after the load. The engine registers
            # /fuse/query/cypher/run as its own route (QueryControllerRegistrar), which the per-language timer of
            # /fuse/query/:lang/run does not see (KNOWN_ISSUES Q58); the balancer_spread row counts instead
            said = a.get("error") or b.get("error") or ("fuse_query_latency_seconds_count is not in /fuse/metrics: the engine does not "
                                                         "time GET /query/cypher/run (Q58)")
        else:
            said = (f"{d} queries ({share:.0%} of {total})" if share is not None else f"{d} queries") + \
                f", open cursors {b['cursors_open']} before, {a['cursors_open']} after"
        add(f"multi-task: task {i}'s share of the balanced load (its /fuse/metrics)", "-", said, None)


DEFAULT_LOAD_ACTIONS = ('["write","indices:admin/create","indices:admin/settings/update","indices:admin/mapping/put",'
                        '"indices:monitor/settings/get","indices:monitor/stats","indices:admin/mappings/get","indices:admin/refresh*"]')  # as smoke.sh
CODECS = ["zstd", "zstd_no_dict", "best_compression", "default"]


EXPECTED_STORAGE_SHARDS = 1
STORAGE_INDEX = "horse"   # the index the bulk load writes (label Horse, see check_bulk_load)


def _int_or_none(v):
    return v if isinstance(v, int) and not isinstance(v, bool) else (int(v) if isinstance(v, str) and v.isdigit() else None)


def measure_storage(domain, index=STORAGE_INDEX):
    """As the master user (the engine role has no stats rights): the size on disk of the index the bulk load wrote, after a
    refresh and before any force-merge (the smoke never force-merges it). Numbers only into results["storage"]; a read that
    fails or answers something unexpected is an info row "not measured", never a FAIL."""
    why = None
    try:
        domain.call("POST", f"/{index}/_refresh")
        status, text = domain.call("GET", f"/{index}/_stats/store,docs")
        if status != 200:
            why = f"HTTP {status}"
        else:
            a = json.loads(text or "{}").get("_all", {})
            primary = _int_or_none(a.get("primaries", {}).get("store", {}).get("size_in_bytes"))
            total = _int_or_none(a.get("total", {}).get("store", {}).get("size_in_bytes"))
            docs = _int_or_none(a.get("primaries", {}).get("docs", {}).get("count"))
            if None in (primary, total, docs):
                why = "unexpected answer"
            else:
                status, text = domain.call("GET", f"/{index}/_settings")
                conf = {}
                if status == 200:
                    conf = next(iter(json.loads(text or "{}").values()), {}).get("settings", {}).get("index", {})
                results["storage"] = {"index": index, "primary_store_bytes": primary, "total_store_bytes": total, "docs": docs,
                                      "bytes_per_row_primary": round(primary / docs, 1) if docs else None,
                                      "replicas": _int_or_none(conf.get("number_of_replicas")), "shards": _int_or_none(conf.get("number_of_shards"))}
    except Exception as e:  # noqa: BLE001 - a bad answer must not fail the probe
        why = type(e).__name__
    label = f"bulk-loaded index {index}: size on disk after refresh, before any force-merge (this row shape only)"
    st = results.get("storage")
    if why or not st:
        results["storage"] = None
        add(label, "-", f"not measured ({why or 'no answer'})", None)
    else:
        per = f"{st['bytes_per_row_primary']} bytes per row" if st["docs"] else "no rows, no bytes per row"
        add(label, "-", f"primary {st['primary_store_bytes']} bytes, total {st['total_store_bytes']} bytes, {st['docs']} docs, {per}, "
            f"{st['shards']} shards, {st['replicas']} replicas", None)
        if st["shards"] is not None and index == STORAGE_INDEX:   # the engine's legacy template gives 1; a composable template over it gave 5
            add(f"bulk-loaded index {index} has the {EXPECTED_STORAGE_SHARDS} primary shard its legacy template sets", "-", f"{st['shards']} shards", st["shards"] == EXPECTED_STORAGE_SHARDS)


STORAGE_STAGE_INDICES = (STORAGE_INDEX, "projection_dragons")   # the data index the bulk load writes, and the saved-results index


def _ratio(num, den):
    return round(num / den, 1) if isinstance(num, int) and isinstance(den, int) and den else None


def index_storage(stats, conf, rows_loaded=None):
    """One index's size figures from the answers of GET /<index>/_stats/store,docs and GET /<index>/_settings (parsed JSON, either may
    be None). bytes per row = size / rows (rows_loaded when given, else the index's own docs count: the saved-results index counts
    nested documents too). None for every figure that is not in the answers; never a number that was not read."""
    a = (stats or {}).get("_all", {})
    primary = _int_or_none(a.get("primaries", {}).get("store", {}).get("size_in_bytes"))
    total = _int_or_none(a.get("total", {}).get("store", {}).get("size_in_bytes"))
    docs = _int_or_none(a.get("primaries", {}).get("docs", {}).get("count"))
    s = next(iter((conf or {}).values()), {}).get("settings", {}).get("index", {}) if conf else {}
    rows = rows_loaded if isinstance(rows_loaded, int) and not isinstance(rows_loaded, bool) and rows_loaded > 0 else docs
    return {"primary_store_bytes": primary, "total_store_bytes": total, "docs": docs, "rows": rows,
            "bytes_per_row_primary": _ratio(primary, rows), "bytes_per_row_total": _ratio(total, rows),
            "replicas": _int_or_none(s.get("number_of_replicas")), "shards": _int_or_none(s.get("number_of_shards"))}


def node_disk(cat_allocation):
    """Per data node disk figures from GET /_cat/allocation?format=json&bytes=b (parsed JSON list). No node name or address: the
    file is committed. The UNASSIGNED row has no disk figures and is left out."""
    out = []
    for r in cat_allocation if isinstance(cat_allocation, list) else []:
        pct = r.get("disk.percent")
        pct = float(pct) if isinstance(pct, (int, float, str)) and str(pct).replace(".", "", 1).isdigit() else None
        if pct is None:
            continue
        out.append({"disk_used_percent": pct, "disk_used_bytes": _int_or_none(r.get("disk.used")),
                    "disk_total_bytes": _int_or_none(r.get("disk.total"))})
    return out


def storage_stage(domain, stage, rows_loaded=None, target_rows=None, indices=STORAGE_STAGE_INDICES):
    """The size on disk now, as one entry of results["storage"]["stages"]: for each of the data index and the saved-results index
    its primary and total store bytes, docs, replicas, shards, and bytes per row (primary and total; the data index's divided by
    the rows the bulk load stored), and every node's disk used percent from _cat/allocation. A read that fails (the engine role may
    lack the stats rights) leaves its figures None and says why in "not_measured"; it never fails the run."""
    read = getattr(domain, "call_quiet", None) or domain.call
    entry = {"stage": stage, "target_rows": target_rows, "indices": {}, "node_disk": [], "disk_used_percent_max": None,
             "not_measured": []}
    for index in indices:
        try:
            status, text = read("GET", f"/{index}/_stats/store,docs")
            stats = json.loads(text or "{}") if status == 200 else None
            conf = None
            if stats is not None:
                s2, t2 = read("GET", f"/{index}/_settings")
                conf = json.loads(t2 or "{}") if s2 == 200 else None
            figures = index_storage(stats, conf, rows_loaded if index == STORAGE_INDEX else None)
            if stats is None or figures["primary_store_bytes"] is None:
                entry["not_measured"].append(f"{index}: " + (f"HTTP {status}" if status != 200 else "unexpected answer"))
            entry["indices"][index] = figures
        except Exception as e:  # noqa: BLE001 - a bad answer must not fail the run
            entry["indices"][index] = index_storage(None, None)
            entry["not_measured"].append(f"{index}: {type(e).__name__}")
    try:
        status, text = read("GET", "/_cat/allocation?format=json&bytes=b&h=disk.percent,disk.used,disk.total")
        if status == 200:
            entry["node_disk"] = node_disk(json.loads(text or "[]"))
            entry["disk_used_percent_max"] = max((n["disk_used_percent"] for n in entry["node_disk"]), default=None)
        if not entry["node_disk"]:
            entry["not_measured"].append("node disk: " + (f"HTTP {status}" if status != 200 else "no answer"))
    except Exception as e:  # noqa: BLE001
        entry["not_measured"].append(f"node disk: {type(e).__name__}")
    return entry


def record_storage(domain, stage, rows_loaded=None, target_rows=None):
    """storage_stage into results["storage"]: the flat figures of the first stage that read the data index (after the bulk load) stay
    at the top of the block, as the probe phase writes them, every stage is appended to "stages". An info row per stage."""
    try:
        entry = storage_stage(domain, stage, rows_loaded, target_rows)
    except Exception as e:  # noqa: BLE001
        add(f"size on disk, {stage}", "-", f"not measured ({type(e).__name__})", None)
        return
    st = results.get("storage")
    horse = entry["indices"].get(STORAGE_INDEX) or {}
    if not isinstance(st, dict):
        st = results["storage"] = {"index": STORAGE_INDEX, "primary_store_bytes": None, "total_store_bytes": None, "docs": None,
                                   "bytes_per_row_primary": None, "bytes_per_row_total": None, "replicas": None, "shards": None,
                                   "disk_used_percent_max": None, "stages": []}
    st.setdefault("stages", [])
    if st.get("primary_store_bytes") is None and horse.get("primary_store_bytes") is not None:
        for k in ("primary_store_bytes", "total_store_bytes", "docs", "bytes_per_row_primary", "bytes_per_row_total", "replicas", "shards"):
            st[k] = horse.get(k)
        st["disk_used_percent_max"] = entry["disk_used_percent_max"]
    st["stages"].append(entry)
    label = f"size on disk, {stage}" + (f" (about {target_rows} rows)" if target_rows else "")
    parts = []
    for index, f in entry["indices"].items():
        if f.get("primary_store_bytes") is not None:
            parts.append(f"{index}: primary {f['primary_store_bytes']} bytes, total {f['total_store_bytes']} bytes, {f['docs']} docs, "
                         f"{f['bytes_per_row_primary']} bytes per row primary, {f['bytes_per_row_total']} total, {f['replicas']} replicas")
    if entry["disk_used_percent_max"] is not None:
        parts.append(f"disk used, highest node {entry['disk_used_percent_max']} %")
    if entry["not_measured"]:
        parts.append("not measured: " + "; ".join(entry["not_measured"]))
    add(label, "-", "; ".join(parts) or "not measured", None)


def probe_service(domain):
    """As the master user: which index settings the service accepts. Throw-away indices, deleted at the end."""
    for codec in CODECS:
        index = f"smoke_probe_{codec}"
        domain.call("DELETE", f"/{index}")
        status, text = domain.call("PUT", f"/{index}", {"settings": {"index": {"codec": codec, "number_of_shards": 2, "number_of_replicas": 0}}})
        if status != 200:
            reason = (json.loads(text).get("error", {}) or {}).get("reason", text) if text.startswith("{") else text
            add(f"create an index with index.codec = {codec}, 2 shards, 0 replicas", "-", f"refused, HTTP {status}: {str(reason)[:140]}", None)
            continue
        status, text = domain.call("GET", f"/{index}/_settings")
        got = next(iter(json.loads(text).values()))["settings"]["index"] if status == 200 else {}
        add(f"create an index with index.codec = {codec}, 2 shards, 0 replicas", "-",
            f"accepted, read back codec {got.get('codec', 'none')}, shards {got.get('number_of_shards')}, replicas {got.get('number_of_replicas')}", None)
        domain.call("POST", f"/{index}/_doc?refresh=true", {"x": 1})
        status, text = domain.call("POST", f"/{index}/_forcemerge?max_num_segments=1")
        add(f"force-merge an index with index.codec = {codec}", "-", "accepted" if status == 200 else f"refused, HTTP {status}: {text[:100]}", None)
    for codec in CODECS:
        domain.call("DELETE", f"/smoke_probe_{codec}")
    status, text = domain.call("GET", "/_nodes/stats/thread_pool")  # no filter_path: its commas and asterisks failed the signature on a real domain (run 7)
    if status == 200:
        nodes = json.loads(text).get("nodes", {})
        for pool in ("write", "search"):
            rejected = sum((n.get("thread_pool", {}).get(pool, {}) or {}).get("rejected", 0) for n in nodes.values())
            results.setdefault("probe", {})[pool + "_rejected"] = rejected
            add(f"{pool} thread pool: requests rejected since the domain started", "-", rejected, None)
    else:
        add("thread pool rejections", "-", f"HTTP {status}", None)
    status, text = domain.call("GET", "/projection_dragons/_stats/store,docs")
    if status == 200:
        t = json.loads(text or "{}").get("_all", {}).get("primaries", {})
        results.setdefault("probe", {})["projection_index_bytes"] = t.get("store", {}).get("size_in_bytes")
        add("saved-results index projection_dragons: size on disk, documents (nested ones included)", "-",
            f"{t.get('store', {}).get('size_in_bytes', '?')} bytes, {t.get('docs', {}).get('count', '?')} documents", None)
    # The answer is JSON (the call asks for it), so counting words counted the empty list "[]" as 1 index (runs 6 and 7)
    status, text = domain.call("GET", "/_cat/indices?format=json&h=index")
    if status == 200:
        left = [r.get("index", "") for r in json.loads(text or "[]")]
        left = [i for i in left if i.startswith("smoke_probe_")]
        add("throw-away probe indices left", "-", ", ".join(left) if left else "none", None)
    else:
        add("throw-away probe indices left", "-", f"HTTP {status}", None)


MULTI_NODE_SCRATCH = "smoke_scratch_replicas"
MULTI_NODE_MAX_REPLICAS = 2
ENGINE_INDICES = ["dragon", "person", "horse", "kingdom", "guild", "memberof", "own", "know"]


def engine_shards(rows_):
    """The _cat/shards rows of the indices the engine and the checks made: not the service's own (dot) indices, not the scratch one."""
    return [r for r in rows_ if not r.get("index", ".").startswith(".") and r.get("index") != MULTI_NODE_SCRATCH]


def shards_per_node(rows_):
    """Started shards per node, most first. Numbers only: the node names are keys of a throw-away dict."""
    per = {}
    for r in rows_:
        if r.get("state") == "STARTED" and r.get("node"):
            per[r["node"]] = per.get(r["node"], 0) + 1
    return sorted(per.values(), reverse=True)


def zone_split_problems(rows_, zone_of):
    """How many shard copies of the same shard share a zone: [] when every copy of every shard is in its own zone."""
    groups = {}
    for r in rows_:
        if r.get("state") == "STARTED" and r.get("node") in zone_of:
            groups.setdefault((r["index"], r["shard"]), []).append(zone_of[r["node"]])
    return [g for g in groups.values() if len(set(g)) != len(g)]


# use_existing_domain: the indices this smoke test (and the engine it starts) creates, and nothing else. Exact names, or a prefix the
# smoke owns. Cleanup deletes only an index that matches, one DELETE per index (never a wildcard); anything else, and every dot index
# (the service's and the security plugin's), is left alone.
OWNED_EXACT = frozenset(p for p in PATTERNS if "*" not in p) | {"smoke_knn", "projection_dragons", "projection_dragonsaggbench", "fuse_system", MULTI_NODE_SCRATCH}
OWNED_PREFIXES = tuple(p[:-1] for p in PATTERNS if p.endswith("*")) + ("smoke_probe_", "projection_slicetest_")
SAFE_INDEX_NAME = re.compile(r"^[a-z0-9_][a-z0-9_.-]*$")


def smoke_owned_index(name):
    if not SAFE_INDEX_NAME.match(name or "") or name.startswith("."):
        return False
    return name in OWNED_EXACT or any(name.startswith(p) and len(name) > len(p) for p in OWNED_PREFIXES)


def cleanup_standing(domain, stage):
    """Deletes the smoke's own indices on a standing domain, as the master user. A failure is a warning in the result (never a
    hidden pass): {"stage", "deleted", "left_alone", "warnings": [text without a name]}."""
    warnings, deleted, left = [], 0, 0
    try:
        status, text = domain.call("GET", "/_cat/indices?format=json&h=index")
        names = [r.get("index", "") for r in json.loads(text)] if status == 200 else None
        if names is None:
            warnings.append(f"listing the indices: HTTP {status}")
    except Exception as e:  # noqa: BLE001
        names = None
        warnings.append(f"listing the indices: {type(e).__name__}")
    for name in names or []:
        if not smoke_owned_index(name):
            left += 1
            continue
        try:
            status, _ = domain.call("DELETE", f"/{name}")
        except Exception as e:  # noqa: BLE001
            warnings.append(f"deleting a smoke index: {type(e).__name__}")
            continue
        if status in (200, 404):
            deleted += 1
        else:
            warnings.append(f"deleting a smoke index: HTTP {status}")
    entry = {"stage": stage, "deleted": deleted, "left_alone": left, "warnings": warnings}
    add(f"cleanup of the smoke's own indices on the standing domain ({stage})", "-",
        f"deleted {deleted}, left alone {left}" + (f", WARNING: {len(warnings)} problem(s): {'; '.join(warnings[:3])}" if warnings else ""), None)
    for w in warnings:
        print(f"  WARNING cleanup ({stage}): {w}")
    return entry


def check_multi_node(domain, n, zone_aware=False, masters=False):
    """--data-nodes 2 or 3, in the probe phase as the master user. The topology is recorded in results.json."""
    cl = results["cluster"] = {"data_nodes": n, "zone_aware": zone_aware, "dedicated_masters": masters,
                               "status": None, "shards_per_node": None}
    status, text = domain.call("GET", "/_cluster/health")
    health = json.loads(text) if status == 200 and text.startswith("{") else {}
    cl["status"] = health.get("status")
    add(f"cluster health: green with {n} data nodes", "-",
        f"{health.get('status')}, {health.get('number_of_data_nodes')} data nodes" if health else f"HTTP {status}",
        bool(health) and health.get("status") == "green" and health.get("number_of_data_nodes") == n)
    # a scratch index with replicas on other nodes must turn green: the replicas found a node to live on
    reps = min(n - 1, MULTI_NODE_MAX_REPLICAS)
    try:
        domain.call("DELETE", f"/{MULTI_NODE_SCRATCH}")
        status, text = domain.call("PUT", f"/{MULTI_NODE_SCRATCH}", {"settings": {"index": {"number_of_shards": 1, "number_of_replicas": reps}}})
        if status != 200:
            add(f"scratch index with {reps} replicas turns green", "-", f"HTTP {status}: {text[:140]}", False)
        else:
            status, text = domain.call("GET", f"/_cluster/health/{MULTI_NODE_SCRATCH}?wait_for_status=green&timeout=60s")
            got = json.loads(text) if status == 200 and text.startswith("{") else {}
            add(f"scratch index with {reps} replicas turns green", "-",
                f"{got.get('status', f'HTTP {status}')}, timed out: {got.get('timed_out')}", got.get("status") == "green")
    finally:
        domain.call("DELETE", f"/{MULTI_NODE_SCRATCH}")
    asked = "/_cat/shards/" + ",".join(ENGINE_INDICES) + "?format=json&h=index,shard,prirep,state,node"   # not all indices: the deployer role is denied the system ones
    status, text = domain.call("GET", asked)
    shard_rows = engine_shards(json.loads(text or "[]")) if status == 200 else None
    if shard_rows is None:
        add("shards per node", "-", f"HTTP {status} for GET {asked.split('?')[0]}: {text[:140]}", False)
    else:
        spread = shards_per_node(shard_rows)
        cl["shards_per_node"] = spread
        add("shards per node of the fuse and smoke indices (most first; every data node must hold some)", "-",
            f"{spread} on {len(spread)} of {n} nodes", len(spread) == n and all(c > 0 for c in spread))
    status, text = domain.call("GET", "/" + ",".join(ENGINE_INDICES) + "/_settings/index.number_of_replicas?flat_settings=true&ignore_unavailable=true")
    if status == 200:
        counts = sorted({str(v.get("settings", {}).get("index.number_of_replicas")) for v in json.loads(text or "{}").values()})
        add("replicas the engine gave its own indices (distinct counts)", "-", ", ".join(counts) or "none read", None)
    else:
        add("replicas the engine gave its own indices", "-", f"not read, HTTP {status}", None)
    if zone_aware:
        status, text = domain.call("GET", "/_cat/nodeattrs?format=json&h=node,attr,value")
        zone_of = {r["node"]: r["value"] for r in json.loads(text or "[]") if r.get("attr") == "zone"} if status == 200 else {}
        if not zone_of or shard_rows is None:
            add("shard copies in different zones", "-", "not checked: the domain's node attributes show no zone", None)
        else:
            bad = zone_split_problems(shard_rows, zone_of)
            add("shard copies in different zones", "-",
                f"{len(set(zone_of.values()))} zones; {len(bad)} shards with two copies in one zone", not bad)


def role_body(fgac_role_path, load_actions):
    """The role smoke.sh creates: fgac-role.json with the tutorial's index patterns plus the load block."""
    with open(fgac_role_path) as f:
        role = json.load(f)
    for block in role["index_permissions"]:
        if block["index_patterns"] == ["your-index-pattern-*"]:
            block["index_patterns"] = list(ROLE_PATTERNS)
    role["index_permissions"].append({"index_patterns": list(ROLE_PATTERNS), "allowed_actions": list(load_actions)})
    return role


def without_action(role, action):
    """A copy of the role with one permission taken away everywhere it appears (blocks left empty are dropped)."""
    r = json.loads(json.dumps(role))
    r["cluster_permissions"] = [a for a in r.get("cluster_permissions", []) if a != action]
    blocks = []
    for b in r.get("index_permissions", []):
        b["allowed_actions"] = [a for a in b["allowed_actions"] if a != action]
        if b["allowed_actions"]:
            blocks.append(b)
    r["index_permissions"] = blocks
    return r


def permission_names(role):
    seen = []
    for a in role.get("cluster_permissions", []) + [a for b in role.get("index_permissions", []) for a in b["allowed_actions"]]:
        if a not in seen:
            seen.append(a)
    return seen


def small_suite(fuse):
    """What the engine does day to day, as the engine role. Returns the name of the first step that broke, or None."""
    def query():
        ents, _, _ = engine_run(fuse, "MATCH (a:Kingdom) RETURN *")
        return ents.get("Kingdom") == 8

    def saved_query():
        res = engine_http("POST", f"{fuse}/query", {"id": "smoke-min", "name": "min", "ontology": "Dragons",
                          "query": {"ont": "Dragons", "name": "kingdoms", "elements": [
                              {"type": "Start", "eNum": 0, "next": 1}, {"type": "ETyped", "eNum": 1, "eTag": "A", "eType": "Kingdom"}]},
                          "createCursorRequest": {"cursorType": "paths", "createPageRequest": {"pageSize": 5}}})
        return bool((res.get("data") or {}).get("cursorResourceInfos"))

    def projection():
        _, _, run = engine_run(fuse, "MATCH (a:Kingdom) RETURN *", cursor="projection", page_size=100)
        return not (isinstance(run, dict) and run.get("error"))

    def delete_saved():
        res = engine_http("DELETE", f"{fuse}/projection?olderThan=1m")
        return not (isinstance(res, dict) and res.get("error"))
    for name, fn in (("a query", query), ("a saved query with a cursor", saved_query), ("a saved projection", projection),
                     ("the delete of saved results", delete_saved)):
        try:
            if not fn():
                return name
        except Exception as e:  # noqa: BLE001
            return f"{name} ({type(e).__name__}: {str(e)[:60]})"
    return None


def check_minimal_role(fuse, domain, role, settle=4):
    """As the master user: take each permission of the engine role away, one at a time, rerun the suite as the engine
    role, restore the role. A removal that breaks the suite names a needed permission. A removal that does not is NOT
    shown to be unneeded: the suite does not load data, create indices or force-merge, so those stay."""
    path = "/_plugins/_security/api/roles/yangdb_engine"

    def put(body):
        status, text = domain.call("PUT", path, body)
        if status not in (200, 201):
            raise RuntimeError(f"PUT role: HTTP {status} {text[:100]}")
        time.sleep(settle)
    needed, not_shown = [], []
    try:
        base = small_suite(fuse)
        add("suite with the full role", "-", "passes" if base is None else f"breaks at {base}", base is None)
        if base is not None:
            return
        for name in permission_names(role):
            put(without_action(role, name))
            broke = small_suite(fuse)
            (needed if broke else not_shown).append(name)
            add(f"role without {name}", "-", f"the suite breaks at {broke}" if broke else "the suite still passes", None)
    finally:
        put(role)
    last = small_suite(fuse)
    add("role restored, suite passes", "-", "passes" if last is None else f"breaks at {last}", last is None)
    add("needed by the suite", "-", ", ".join(needed) or "none", None)
    add("not shown needed by the suite (kept: load, index creation and force-merge are not in it)", "-", ", ".join(not_shown) or "none", None)


def start_renewals(renew_cmd, every_minutes):
    """Runs renew_cmd every `every_minutes` in the background while the checks go on: they can outlast the credentials' hour. A
    failed renewal is tried again at the next turn. Returns the function that stops it and adds the row that says how it went."""
    stop, written = threading.Event(), []

    def loop():
        while not stop.wait(every_minutes * 60):
            written.append(subprocess.run(renew_cmd, shell=True).returncode == 0)

    thread = threading.Thread(target=loop, daemon=True)
    thread.start()

    def finish():
        stop.set()
        thread.join(60)   # a renewal that is running counts
        add(f"engine-role credentials renewed every {every_minutes:g} minutes during the checks", "-",
            f"{sum(written)} of {len(written)} renewals written", written[-1] if written else None)   # a short run has none; a broken renewal must show before a run is long enough to need it
    return finish


def check_credential_renewal(fuse, domain, minutes, renew_at, renew_cmd, step_seconds=60):
    """The engine reads its credentials through credential_process; the first ones expire after 15 minutes. A renewal is
    written at `renew_at`; every query after the first expiry proves the engine picked it up without a restart."""
    start = time.time()
    renewed = False
    results = []
    while time.time() - start < minutes * 60:
        minute = (time.time() - start) / 60
        if not renewed and minute >= renew_at:
            subprocess.run(renew_cmd, shell=True, check=True)
            renewed = True
            print(f"  renewal written at minute {minute:.1f}")
        try:
            ents, _, _ = engine_run(fuse, "MATCH (a:Kingdom) RETURN *")
            ok = ents.get("Kingdom") == 8
            detail = "answered 8 kingdoms" if ok else f"answered {ents}"
        except Exception as e:  # noqa: BLE001
            ok, detail = False, f"{type(e).__name__}: {str(e)[:100]}"
        results.append((minute, ok, detail))
        print(f"  minute {minute:4.1f}: {detail}")
        time.sleep(step_seconds)
    failed = [r for r in results if not r[1]]
    add(f"queries for {minutes} minutes on credentials that expire at minute 15, renewed at minute {renew_at}", "-",
        f"{len(results) - len(failed)} of {len(results)} answered" + (f", first failure at minute {failed[0][0]:.1f}" if failed else ""),
        not failed and len(results) > 0)

# --- the 0.17.0 features (--feature-checks): knn (F16), traversal budgets (F26), subgraph (F27), the routes fuse-mcp calls (F28)

KNN_INDEX, KNN_ONTOLOGY, KNN_DOCS, KNN_DIM = "smoke_knn", "SmokeKnn", 200, 16
KNN_TOPICS = ["graphs", "vectors", "search"]


def knn_vector(i, dim=KNN_DIM):
    """A deterministic dim-vector for document i (no random numbers: the same documents in every run)."""
    return [round(math.sin((i + 1) * (j + 1) * 0.37 + j), 4) for j in range(dim)]


def knn_docs(n=KNN_DOCS):
    return [{"paperId": f"p{i}", "title": f"paper {i}", "topic": KNN_TOPICS[i % 3], "embedding": knn_vector(i)} for i in range(n)]


def knn_queries():
    """A few known query vectors: the vector of one document, and two that are no document's."""
    return [("the vector of p5", knn_vector(5)),
            ("a vector between p3 and p90", [round((a + b) / 2, 4) for a, b in zip(knn_vector(3), knn_vector(90))]),
            ("an ascending vector", [round(0.1 * (j + 1), 4) for j in range(KNN_DIM)])]


def cosine(a, b):
    return sum(x * y for x, y in zip(a, b)) / (math.sqrt(sum(x * x for x in a)) * math.sqrt(sum(y * y for y in b)))


def nearest_ids(docs, v, k):
    """The k documents nearest to v by cosine similarity, nearest first, computed here (not by the engine)."""
    return [d["paperId"] for d in sorted(docs, key=lambda d: -cosine(d["embedding"], v))[:k]]


def knn_ontology():
    return {"ont": KNN_ONTOLOGY,
            "entityTypes": [{"eType": "Paper", "name": "Paper", "metadata": ["id", "type"],
                             "properties": ["paperId", "title", "topic", "embedding"]},
                            {"eType": "Topic", "name": "Topic", "metadata": ["id", "type"], "properties": []}],
            "relationshipTypes": [{"rType": "About", "name": "About", "directional": True,
                                   "ePairs": [{"eTypeA": "Paper", "eTypeB": "Topic"}], "metadata": ["id", "type"], "properties": []}],
            "properties": [{"pType": n, "name": n, "type": t} for n, t in
                           [("paperId", "string"), ("title", "string"), ("topic", "string"),
                            ("embedding", f"knn_vector({KNN_DIM})"), ("id", "string"), ("type", "string")]]}


def knn_provider():
    return {"ontology": KNN_ONTOLOGY,
            "entities": [{"type": "Paper", "partition": "static", "mapping": "Event", "idField": "paperId", "props": {"values": [KNN_INDEX]}},
                         {"type": "Topic", "partition": "static", "mapping": "Derived", "props": {"values": []}}],
            "relations": [{"type": "About", "partition": "static", "mapping": "Field", "targetIdField": "topic", "props": {"values": [KNN_INDEX]}}]}


def entity_ids(d, etype):
    """Ids of every entity of one type in an answer, in the order they appear, once each."""
    out = []

    def walk(o):
        if isinstance(o, dict):
            if o.get("eType") == etype:
                out.append(o.get("eID") or o.get("id"))
            for x in o.values():
                walk(x)
        elif isinstance(o, list):
            for x in o:
                walk(x)
    walk(d)
    return list(dict.fromkeys(out))


def post_text(url, body):
    """(status, text) of a POST whatever the status: an engine refusal is an answer to read, not an exception."""
    try:
        return 200, json.dumps(engine_http("POST", url, body))
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace")


def check_knn(fuse, domain, k=5):
    """F16: load generated documents with a knn_vector field, then knn(p.embedding, $v, k) must return the k nearest
    (cosine, computed here by brute force over the same vectors), nearest first, for each known query vector."""
    docs = knn_docs()
    status, text = domain.call("PUT", f"/{KNN_INDEX}", {
        "settings": {"index.knn": True, "number_of_shards": 2, "number_of_replicas": 0},
        "mappings": {"dynamic": False, "properties": {
            "paperId": {"type": "keyword"}, "title": {"type": "keyword"}, "topic": {"type": "keyword"},
            "embedding": {"type": "knn_vector", "dimension": KNN_DIM,
                          "method": {"name": "hnsw", "space_type": "cosinesimil", "engine": "lucene"}}}}})
    if status != 200 and "resource_already_exists" not in text:   # no DELETE first: a delete of a missing index is a 403 under the engine role
        add(f"create the knn index {KNN_INDEX} ({KNN_DIM} dimensions)", "-", f"HTTP {status}: {text[:120]}", False)
        return
    bulk = "".join(json.dumps({"index": {"_index": KNN_INDEX, "_id": d["paperId"]}}) + "\n" + json.dumps(d) + "\n" for d in docs)
    status, text = domain.call("POST", "/_bulk?refresh=true", bulk.encode())
    errors = status != 200 or json.loads(text).get("errors")
    stored = domain.count(KNN_INDEX)
    add(f"load {len(docs)} generated documents with a {KNN_DIM}-dimension knn_vector", len(docs), f"bulk errors: {bool(errors)}; domain {stored}",
        not errors and stored == len(docs))
    engine_http("POST", f"{fuse}/catalog/ontology", knn_ontology())
    engine_http("POST", f"{fuse}/catalog/indexProvider", knn_provider())
    engine_http("GET", f"{fuse}/load/ontology/{KNN_ONTOLOGY}/init")
    for label, v in knn_queries():
        want = nearest_ids(docs, v, k)
        body = {"id": "smoke-knn", "name": "smoke knn", "ontology": KNN_ONTOLOGY, "parameters": {"v": v},
                "query": f"MATCH (p:Paper) WHERE knn(p.embedding, $v, {k}) RETURN p ORDER BY search.score(p) DESC LIMIT {k}",
                "createCursorRequest": {"cursorType": "forwardPaths", "createPageRequest": {"pageSize": 1000}}}
        try:
            status, text = post_text(f"{fuse}/query/cypher", body)
            got = entity_ids(json.loads(text), "Paper") if status == 200 else f"HTTP {status}: {text[:100]}"
        except ValueError as e:
            got = f"not JSON: {e}"
        add(f"knn, the {k} nearest to {label}, nearest first", ", ".join(want), ", ".join(got) if isinstance(got, list) else got, got == want)


def budget_query(name):
    return {"ont": "Dragons", "name": name, "elements": [
        {"eNum": 0, "type": "Start", "next": 1}, {"eNum": 1, "type": "ETyped", "eTag": "A", "eType": "Person", "next": 2},
        {"eNum": 2, "type": "Rel", "rType": "Own", "dir": "R", "next": 3}, {"eNum": 3, "type": "ETyped", "eTag": "B", "eType": "Dragon"}]}


def find_all(text, key):
    hits = []

    def walk(o):
        if isinstance(o, dict):
            if key in o:
                hits.append(o[key])
            for v in o.values():
                walk(v)
        elif isinstance(o, list):
            for v in o:
                walk(v)
    try:
        walk(json.loads(text))
    except ValueError:
        pass
    return hits


def check_budgets(fuse, domain):
    """F26: a cursor request's budget lowers the engine's caps. Over budget with onBreach fail the engine refuses and
    names the budget and the hop; with truncate the page holds fewer rows and says truncated."""
    def post(name, budget):
        cursor = {"cursorType": "paths", "createPageRequest": {"pageSize": 100000}}
        if budget:
            cursor["budget"] = budget
        return post_text(f"{fuse}/query", {"id": f"smoke-budget-{name}", "name": name, "ontology": "Dragons",
                                           "query": budget_query(name), "createCursorRequest": cursor})
    _, full = post("full", None)
    rows = len(find_all(full, "rType"))
    add("budget: no budget, every row and no truncated flag", "-", f"{rows} relationships, truncated {bool(find_all(full, 'truncated'))}",
        rows > 3 and not find_all(full, "truncated"))
    status, failed = post("fail", {"maxNodes": 3})
    add("budget: maxNodes=3 with onBreach fail is refused with 422 naming the budget and the hop", "HTTP 422",
        f"HTTP {status}: {failed[:140]}", status == 422 and "maxNodes=3 at hop" in failed)
    # the same refusal on the cursor page route (Q53): a query, a cursor with the budget, then its page
    qid = "smoke-budget-page"
    post_text(f"{fuse}/query", {"id": qid, "name": qid, "ontology": "Dragons", "query": budget_query(qid)})
    _, cursor = post_text(f"{fuse}/query/{qid}/cursor", {"cursorType": "paths", "budget": {"maxNodes": 3}})
    cid = ((json.loads(cursor) if cursor.startswith("{") else {}).get("data") or {}).get("resourceId") or "1"
    status, page = post_text(f"{fuse}/query/{qid}/cursor/{cid}/page", {"pageSize": 100000})
    add("budget: maxNodes=3 on the cursor page route is refused with 422 naming the budget and the hop", "HTTP 422",
        f"HTTP {status}: {page[:140]}", status == 422 and "maxNodes=3 at hop" in page)
    status, cut = post("truncate", {"maxNodes": 3, "onBreach": "truncate"})
    flag, cut_rows = find_all(cut, "truncated"), len(find_all(cut, "rType"))
    add("budget: maxNodes=3 with onBreach truncate gives fewer rows and the truncated flag", f"fewer than {rows}",
        f"HTTP {status}, {cut_rows} relationships, truncated {flag[:1]}",
        bool(flag) and isinstance(flag[0], dict) and flag[0].get("budget") == "maxNodes" and cut_rows < rows)


def check_subgraph(fuse, domain):
    """F27: the subgraph cursor on the tutorial data returns the distinct nodes and edges of the Person-Own-Dragon paths."""
    q = "MATCH (p:Person)-[o:Own]->(d:Dragon) RETURN *"
    ents, rels, _ = engine_run(fuse, q, cursor="forwardPaths")
    sub = engine_http("GET", f"{fuse}/query/cypher/run?" + urllib.parse.urlencode(
        {"cypher": q, "ontology": "Dragons", "pageSize": "100000", "cursorType": "subgraph"}))
    page = sub["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"]
    nodes, edges = page.get("nodes") or [], page.get("edges") or []
    types = {}
    for n in nodes:
        types[n["type"]] = types.get(n["type"], 0) + 1
    want = edges_with_both_ends(*HOPS[1][5:])
    add("subgraph: resultType subgraph, rows read", "-", f"{page.get('resultType')}, rows {page.get('rows')}",
        page.get("resultType") == "subgraph" and (page.get("rows") or 0) > 0)
    add("subgraph: distinct Own edges = the CSV edges whose two vertices exist", f"CSV {want}", len(edges), len(edges) == want == rels)
    add("subgraph: distinct nodes = the paths' distinct Person and Dragon entities", f"{ents.get('Person')} Person, {ents.get('Dragon')} Dragon",
        f"{types.get('Person')} Person, {types.get('Dragon')} Dragon", types.get("Person") == ents.get("Person") and types.get("Dragon") == ents.get("Dragon"))
    add("subgraph: no node or edge twice", "-", f"{len(nodes)} nodes, {len(edges)} edges",
        len({(n["type"], n["id"]) for n in nodes}) == len(nodes) and len({e["id"] for e in edges}) == len(edges))
    add("subgraph: hops (Person 0, Dragon 1, Own 1), each edge Own between a Person and a Dragon", "-", "checked on every node and edge",
        bool(nodes) and all(n["hop"] == (0 if n["type"] == "Person" else 1) for n in nodes) and all(
            e["hop"] == 1 and e["type"] == "Own" and {e["source"].get("type"), e["target"].get("type")} == {"Person", "Dragon"} for e in edges))


def check_mcp_routes(fuse, domain):
    """F28: the engine routes fuse-mcp calls (YangDbTools.java), without running fuse-mcp: catalog list and get with
    aiContext, cypher run and explain, projection list and read-back."""
    listed = engine_http("GET", f"{fuse}/catalog/ontology").get("data") or []
    dragons = next((o for o in listed if o.get("ont") == "Dragons"), {})
    add("mcp: GET /catalog/ontology lists Dragons with its types (list_ontologies)", "-",
        f"{len(listed)} ontologies, Dragons {len(dragons.get('entityTypes') or [])} entity and {len(dragons.get('relationshipTypes') or [])} relationship types",
        bool(dragons.get("entityTypes")) and bool(dragons.get("relationshipTypes")))
    onto = engine_http("GET", f"{fuse}/catalog/ontology/Dragons").get("data") or {}
    dragon = next((t for t in onto.get("entityTypes") or [] if t.get("eType") == "Dragon"), {})
    fire = next((t for t in onto.get("relationshipTypes") or [] if t.get("rType") == "Fire"), {})
    ai = lambda t: bool((t.get("aiContext") or {}).get("description"))  # noqa: E731
    add("mcp: GET /catalog/ontology/Dragons carries aiContext on Dragon and Fire (get_ontology)", "-",
        f"Dragon {ai(dragon)}, Fire {ai(fire)}", ai(dragon) and ai(fire))
    ents, _, _ = engine_run(fuse, "MATCH (d:Dragon) RETURN *", page_size=10)
    add("mcp: GET /query/cypher/run answers a page of Dragon rows (run_cypher)", "-", f"{ents.get('Dragon')} dragons in a page of 10", (ents.get("Dragon") or 0) > 0)
    qid = "smoke-mcp-explain"
    engine_http("POST", f"{fuse}/query/cypher", {"id": qid, "name": qid, "ontology": "Dragons", "query": "MATCH (d:Dragon) RETURN d", "ttl": 60000})
    try:
        plan = engine_http("GET", f"{fuse}/query/{qid}/plan/print").get("data")
        add("mcp: POST /query/cypher then GET /query/{id}/plan/print answers a plan (explain_cypher)", "-", f"{len(plan or '')} characters",
            isinstance(plan, str) and len(plan) > 0)
    finally:
        try:
            engine_http("DELETE", f"{fuse}/query/{qid}")
        except Exception:  # noqa: BLE001 - the query expires on its own (ttl)
            pass
    _, _, run = engine_run(fuse, "MATCH (d:Dragon) RETURN *", cursor="projection", page_size=100)
    pid = (run.get("data") or {}).get("resourceId")
    domain.call("POST", "/projection_dragons/_refresh")
    listing = (engine_http("GET", f"{fuse}/projection?ontology=Dragons").get("data") or {}).get("results") or []
    add("mcp: GET /projection?ontology=Dragons lists the saved query (list_projections)", "-", f"{len(listing)} saved queries",
        any(q.get("queryId") == pid for q in listing))
    page = (engine_http("GET", f"{fuse}/query/{pid}/projection?pageSize=5").get("data") or {}) if pid else {}
    got = len((page.get("results") or {}).get("assignments") or [])
    add("mcp: GET /query/{id}/projection reads saved rows back (read_projection)", "-", f"{got} rows of {page.get('total')}",
        got > 0 and (page.get("total") or 0) >= got)
    agg = engine_http("GET", f"{fuse}/query/{pid}/projection/aggregate?" + urllib.parse.urlencode({"tag": "d", "field": "color"})).get("data") if pid else None
    add("mcp: GET /query/{id}/projection/aggregate answers per-tag counts (aggregate_projection)", "-", str(agg)[:100], bool(agg) and bool(agg.get("groups")))


# --- the fuse-mcp process (--mcp-cmd): started over stdio next to the engine and driven with JSON-RPC (MCP 2024-11-05)
# Tools every build of fuse-mcp on main has (YangDbMcpServer.specifications). Any other tool (search_by_text, resources and
# prompts of the open pull requests) is only listed as info: it may not be on main yet.
MCP_REQUIRED_TOOLS = ("list_ontologies", "get_ontology", "run_cypher", "explain_cypher", "list_projections", "read_projection",
                      "aggregate_projection")
MCP_REQUEST_SECONDS = 90   # one answer, the JVM's start included
MCP_QUERY = "MATCH (d:Dragon) RETURN *"


class McpProcessError(Exception):
    """The fuse-mcp process did not behave like an MCP server: it exited, wrote something that is not JSON-RPC, or timed out."""


class McpProcess:
    """One fuse-mcp process on stdio. stdout is the protocol (one JSON object a line); a reader thread queues every line, so a
    process that hangs, exits or writes plain text is told apart from a slow one. stderr is kept only to say why it died."""
    def __init__(self, cmd, env, timeout=MCP_REQUEST_SECONDS):
        import queue, shlex
        self.timeout, self.next_id, self.err = timeout, 0, []
        self.proc = subprocess.Popen(cmd if isinstance(cmd, list) else shlex.split(cmd), stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                     stderr=subprocess.PIPE, text=True, env=env)
        self.lines = queue.Queue()
        for stream, sink, ends in ((self.proc.stdout, self.lines.put, True), (self.proc.stderr, self.err.append, False)):
            threading.Thread(target=self._pump, args=(stream, sink, ends), daemon=True).start()

    @staticmethod
    def _pump(stream, sink, ends):
        for line in stream:
            sink(line)
        if ends:
            sink(None)   # end of stdout: the process is gone

    def _why(self):
        try:
            code = self.proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            code = None
        tail = masked(" ".join(l.strip() for l in self.err[-3:] if l), ())[:200]
        return f"exit code {code}" + (f", stderr: {tail}" if tail else "")

    def send(self, message):
        try:
            self.proc.stdin.write(json.dumps(message) + "\n")
            self.proc.stdin.flush()
        except (BrokenPipeError, OSError):
            raise McpProcessError(f"the process closed its input ({self._why()})")

    def request(self, method, params=None):
        import queue
        self.next_id += 1
        rid = self.next_id
        self.send({"jsonrpc": "2.0", "id": rid, "method": method, **({"params": params} if params is not None else {})})
        deadline = time.time() + self.timeout
        while True:
            try:
                line = self.lines.get(timeout=max(0.01, deadline - time.time()))
            except queue.Empty:
                raise McpProcessError(f"{method}: no answer in {self.timeout} s")
            if line is None:
                raise McpProcessError(f"{method}: the process exited before answering ({self._why()})")
            if not line.strip():
                continue
            try:
                msg = json.loads(line)
            except ValueError:
                raise McpProcessError(f"{method}: stdout holds something that is not JSON-RPC: {masked(line.strip(), ())[:80]!r}")
            if not isinstance(msg, dict) or msg.get("jsonrpc") != "2.0":
                raise McpProcessError(f"{method}: stdout holds JSON that is not a JSON-RPC 2.0 message: {masked(line.strip(), ())[:80]!r}")
            if msg.get("id") == rid and ("result" in msg or "error" in msg):
                if "error" in msg:
                    raise McpProcessError(f"{method}: JSON-RPC error {str((msg['error'] or {}).get('message'))[:120]}")
                return msg["result"]
            # a notification (log message, list_changed) or a request of the server: not the answer, read on

    def notify(self, method):
        self.send({"jsonrpc": "2.0", "method": method})

    def close(self):
        for f in (self.proc.stdin,):
            try:
                f.close()
            except OSError:
                pass
        try:
            self.proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            self.proc.kill()
            self.proc.wait()


def mcp_env(fuse):
    """The environment of the process: PATH and Java's own, and the engine over plain HTTP. No AWS credential and no API key reaches
    it: in the smoke layout the engine signs for the domain and the process talks to the engine as it does locally."""
    env = {k: v for k, v in os.environ.items() if k in ("PATH", "HOME", "JAVA_HOME", "LANG", "TMPDIR", "SYSTEMROOT")}
    env["YANGDB_URL"] = fuse[:-len("/fuse")] if fuse.endswith("/fuse") else fuse
    return env


def tool_text(result):
    """The text of a tools/call result, and whether it is an error."""
    text = "".join(c.get("text", "") for c in (result or {}).get("content") or [] if isinstance(c, dict) and c.get("type") == "text")
    return text, bool((result or {}).get("isError"))


def count_elements(o):
    if isinstance(o, dict):
        return int("eType" in o or "rType" in o) + sum(count_elements(v) for v in o.values())
    if isinstance(o, list):
        return sum(count_elements(v) for v in o)
    return 0


def check_mcp_process(fuse, cmd, timeout=MCP_REQUEST_SECONDS, required=MCP_REQUIRED_TOOLS):
    """Starts the fuse-mcp process (`cmd`, e.g. `java -jar fuse-mcp-<version>-jar-with-dependencies.jar`) and drives it over stdio:
    initialize, tools/list, then tools/call list_ontologies and run_cypher (read-only, one page of Dragons). One FAIL row says why
    when the process exits early, writes something that is not JSON-RPC, or does not answer in `timeout` seconds."""
    name = "mcp process"
    try:
        proc = McpProcess(cmd, mcp_env(fuse), timeout)
    except OSError as e:
        add(f"{name}: starts", "-", f"{type(e).__name__}: {str(e)[:120]}", False)
        return
    try:
        init = proc.request("initialize", {"protocolVersion": "2024-11-05", "capabilities": {},
                                           "clientInfo": {"name": "yangdb-smoke", "version": "1"}})
        info = (init or {}).get("serverInfo") or {}
        add(f"{name}: initialize answers over stdio", "-", f"server {info.get('name')}, protocol {(init or {}).get('protocolVersion')}",
            bool(info.get("name")))
        proc.notify("notifications/initialized")
        tools = [t.get("name") for t in proc.request("tools/list", {}).get("tools") or [] if isinstance(t, dict)]
        missing = [t for t in required if t not in tools]
        add(f"{name}: tools/list holds the required tools", "-", f"{len(tools)} tools" + (f", missing {missing}" if missing else ""), not missing)
        extra = sorted(set(tools) - set(required))
        add(f"{name}: other tools found (not required)", "-", ", ".join(extra) if extra else "none", None)
        if "list_ontologies" in tools:
            text, err = tool_text(proc.request("tools/call", {"name": "list_ontologies", "arguments": {}}))
            add(f"{name}: tools/call list_ontologies lists Dragons", "-", text[:100] or "empty", not err and "Dragons" in text)
        if "run_cypher" in tools:
            text, err = tool_text(proc.request("tools/call", {"name": "run_cypher", "arguments": {"ontology": "Dragons", "query": MCP_QUERY, "pageSize": 5}}))
            try:
                rows = count_elements(json.loads(text))
            except ValueError:
                rows = 0
            add(f"{name}: tools/call run_cypher returns rows", "-", f"{rows} elements in a page of 5" if not err else f"tool error: {masked(text, ())[:100]}",
                not err and rows > 0)
    except McpProcessError as e:
        add(f"{name}: drive over stdio", "-", str(e), False)
    finally:
        proc.close()


def mcp_step(fuse, mcp_cmd, engine_image):
    """The fuse-mcp process check: runs with --mcp-cmd; with a published engine image (no build, so no jar) it is an info row."""
    if mcp_cmd:
        try:
            check_mcp_process(fuse, mcp_cmd)
        except Exception as e:  # noqa: BLE001
            add("check_mcp_process", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    elif engine_image:
        add("mcp process", "-", "not run: needs the build (the fuse-mcp jar; this run uses a published engine image)", None)


FEATURE_CHECKS = (check_knn, check_budgets, check_subgraph, check_mcp_routes)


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
    p.add_argument("--phase", choices=["checks", "probe", "refresh", "minimize", "cleanup", "projection", "pool"], default="checks",
                   help="checks: the main checks (default); probe: index settings the service accepts (as the master user); "
                        "refresh: queries across the expiry of renewable credentials; "
                        "cleanup: with --standing-domain, as the master user, delete only the indices the smoke itself creates (see --cleanup-stage); "
                        "minimize: take each permission of the engine role away, one at a time (as the master user)")
    p.add_argument("--feature-checks", action="store_true",
                   help="checks phase: also check the 0.17.0 features: knn on generated vectors, traversal budgets, the subgraph cursor, "
                        "and the engine routes fuse-mcp calls (the MCP process itself runs only with --mcp-cmd)")
    p.add_argument("--mcp-cmd", help="checks phase, with --feature-checks: the command that starts the fuse-mcp process, e.g. "
                   "'java -jar fuse-mcp-<version>-jar-with-dependencies.jar'; it talks to --fuse's engine over plain HTTP (no AWS credential is passed)")
    p.add_argument("--bulk-rows", type=int, default=0, help="checks phase: also load this many generated Horse rows in one request")
    p.add_argument("--bulk-request-rows", type=int, default=0, help="with --bulk-rows: at most this many rows per load request (0: one request)")
    p.add_argument("--load-streams", type=int, default=1, help="with --bulk-rows: this many load requests in flight at once, 1 to %d (default 1: one at a time, as always)" % MAX_LOAD_STREAMS)
    p.add_argument("--index-shards", type=int, help="primary shards the data index was created with (smoke.sh puts it in the engine's config); read back from the domain and checked. Default: not checked")
    p.add_argument("--load-sweep", action="store_true", help="--phase projection: instead of the load and the projections, load --bulk-rows rows at 1, 2, 4 and 8 streams in turn (the plan's sweep) into one index and record load_sweep in results.json")
    p.add_argument("--load-checkpoints", default=",".join(str(x) for x in CHECKPOINT_PERCENTS), help="with a load of %d rows or more: the percents of its requests after which the load pauses, refreshes, reconciles the domain's count and writes results.json" % CHECKPOINT_MIN_ROWS)
    p.add_argument("--projection-sizes", default="", help="checks phase, with --bulk-rows: comma-separated target row counts for the projection write/read test")
    p.add_argument("--read-back-cap", type=int, default=READ_BACK_CAP, help="with --rerun-after-bulk: the full count of every bulk Horse is skipped (an info row says so) when the domain holds more than this many (default %(default)s)")
    p.add_argument("--rerun-after-bulk", action="store_true", help="with --bulk-rows: rerun latency, concurrency and the budget checks after the bulk load and projection test, and time reads of the bulk rows")
    p.add_argument("--restore-after-bulk", action="store_true", help="rehearsal: reload the tutorial data after the bulk load")
    p.add_argument("--restart-cmd", help="a command that restarts the engine (adds the restart checks), e.g. 'docker restart yangdb-smoke'")
    p.add_argument("--renew-cmd", help="refresh phase, and checks and projection phases with --renew-every: the command that writes renewed credentials")
    p.add_argument("--renew-every", type=float, metavar="MINUTES", help="checks and projection phases: run --renew-cmd this often while the checks run")
    p.add_argument("--refresh-minutes", type=int, default=17)
    p.add_argument("--renew-at", type=int, default=5)
    p.add_argument("--results-json", metavar="PATH", help="write the measured numbers to this JSON file (no ids, endpoints or accounts); the probe phase adds to an existing file")
    p.add_argument("--scale", help="the scale's name in the benchmark report (small, medium, large), from smoke.sh scale-meta")
    p.add_argument("--instance-type", help="the domain's instance type, from smoke.sh scale-meta")
    p.add_argument("--volume-gb", type=int, help="the domain's volume size in GB, from smoke.sh scale-meta")
    p.add_argument("--tasks", default="", help="checks phase: comma-separated /fuse URLs of each engine task, 2 or more, the first "
                   "the same as --fuse (smoke.sh task-args): adds the multi-task rows")
    p.add_argument("--balancer", help="with --tasks: the /fuse URL of the balancer in front of the tasks")
    p.add_argument("--data-nodes", type=int, default=1, choices=[1, 2, 3], help="the domain's data nodes (smoke.sh cluster-args): 2 or 3 adds the "
                   "multi-node rows in the probe phase and the cluster section of results.json")
    p.add_argument("--zone-aware", action="store_true", help="with --data-nodes 2 or 3: the domain is zone aware (adds the zone row)")
    p.add_argument("--dedicated-masters", action="store_true", help="the domain has dedicated master nodes (recorded in results.json)")
    p.add_argument("--engine-image", help="the published engine image of the run (smoke.sh image-args), recorded as engine_image in results.json; "
                   "with it, --mcp-cmd is not passed (the fuse-mcp jar comes from the build, which this run skips) and the mcp process row is info")
    p.add_argument("--engine-heap", help="the engine container's heap of the run (smoke.sh image-args), recorded as engine_heap in results.json")
    p.add_argument("--engine-host", help="the EC2 instance type the engine and this script run on (ec2.sh), recorded as engine_host in results.json; not given: the GitHub runner")
    p.add_argument("--engine-budget", help="the budget caps smoke.sh set for a bulk load (smoke.sh image-args), name=value,..., recorded as engine_budget in results.json")
    p.add_argument("--standing-domain", action="store_true", help="the domain was made by hand and outlives the run (smoke.sh standing-args): "
                   "recorded as standing_domain in results.json; no name is written. Required by --phase cleanup")
    p.add_argument("--standing-template", choices=("present_deleted", "absent"), help="smoke.sh domain-template found the stale composable template and "
                   "deleted it, or found none (smoke.sh standing-args); recorded as standing_template in results.json")
    p.add_argument("--cleanup-stage", choices=["start", "end"], default="end", help="--phase cleanup: start (before the checks; its outcome is kept in "
                   "--cleanup-state) or end (adds both to results.json under cleanup)")
    p.add_argument("--cleanup-state", default="cleanup_start.json", help="--phase cleanup: where the start stage keeps its outcome for the end stage")
    p.add_argument("--pool-stage", choices=["before", "after"], default="after", help="--phase pool: before (keeps the snapshot in --pool-state) or after (adds projection_pool to results.json)")
    p.add_argument("--pool-state", default="pool_before.json", help="--phase pool: where the before stage keeps its snapshot")
    p.add_argument("--delete-wait", type=int, default=70, help="seconds to wait before the olderThan=1m delete")
    a = p.parse_args(argv)
    if bool(a.endpoint) == bool(a.local_opensearch):
        p.error("give exactly one of --endpoint and --local-opensearch")
    if not a.local_opensearch and not a.region:
        p.error("--region or AWS_REGION is needed with --endpoint")
    if a.renew_every and not a.renew_cmd:
        p.error("--renew-every needs --renew-cmd")
    tasks = [t.strip().rstrip("/") for t in a.tasks.split(",") if t.strip()]
    if len(tasks) == 1:
        p.error("--tasks needs the URLs of two or more engine tasks (one task needs no balancer)")
    if bool(tasks) != bool(a.balancer):
        p.error("--tasks and --balancer go together")
    if not 1 <= a.load_streams <= MAX_LOAD_STREAMS:
        p.error(f"--load-streams must be 1 to {MAX_LOAD_STREAMS}")
    if a.index_shards is not None and not 1 <= a.index_shards <= MAX_INDEX_SHARDS:
        p.error(f"--index-shards must be 1 to {MAX_INDEX_SHARDS}")
    percents = parse_percents(a.load_checkpoints) if a.load_checkpoints else []
    if percents is None:
        p.error("--load-checkpoints must be rising whole percents from 1 to 100, like 10,50,100")
    if a.load_sweep and (a.phase != "projection" or not a.bulk_rows):
        p.error("--load-sweep needs --phase projection and --bulk-rows (the rows of each step)")
    domain = Domain(a.endpoint, a.region, a.local_opensearch)
    partial["path"] = a.results_json
    partial["written"] = False   # run_checks.py runs two phases in one process: the second must not replace the first one's file
    mask_extra[:] = [a.endpoint, os.environ.get("GITHUB_RUN_ID"), os.environ.get("SMOKE_DOMAIN"), os.environ.get("ENGINE_ROLE_NAME")]
    if a.phase == "cleanup" and not a.standing_domain:
        p.error("--phase cleanup deletes indices: it runs only with --standing-domain")
    new_results(a.scale, a.instance_type, a.volume_gb, a.bulk_rows if a.phase in ("checks", "projection") else None, a.version, standing=a.standing_domain, standing_template=a.standing_template, engine_image=a.engine_image, engine_heap=a.engine_heap, engine_host=a.engine_host,
                engine_budget={k: int(v) for k, v in (kv.split("=") for kv in a.engine_budget.split(","))} if a.engine_budget else None)
    if (a.zone_aware and a.data_nodes < 2):
        p.error("--zone-aware needs --data-nodes 2 or 3")
    if a.data_nodes > 1 or a.dedicated_masters:   # recorded in both phases; the probe phase fills in the measured part
        results["cluster"] = {"data_nodes": a.data_nodes, "zone_aware": a.zone_aware, "dedicated_masters": a.dedicated_masters,
                              "status": None, "shards_per_node": None}
    if a.phase != "checks":
        if a.phase == "probe":
            probe_service(domain)
            measure_storage(domain)
            if a.data_nodes > 1:
                try:
                    check_multi_node(domain, a.data_nodes, a.zone_aware, a.dedicated_masters)
                except Exception as e:  # noqa: BLE001
                    add("check_multi_node", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
        elif a.phase == "projection":
            sizes = parse_projection_sizes(a.projection_sizes, a.bulk_rows)
            if not sizes and not a.load_sweep:
                p.error("--phase projection needs --bulk-rows and --projection-sizes (positive whole numbers, each at most --bulk-rows)")
            load_tutorial.http = protect(domain)
            finish_renewals = start_renewals(a.renew_cmd, a.renew_every) if a.renew_every else None   # the projections outlast the credentials' hour
            if a.load_sweep:
                steps = (lambda: init_engine(a.fuse), lambda: check_load_sweep(a.fuse, domain, a.bulk_rows, a.bulk_request_rows, shards=a.index_shards))
            else:
                steps = (lambda: init_engine(a.fuse), lambda: check_bulk_load(a.fuse, domain, a.bulk_rows, request_rows=a.bulk_request_rows,
                                                                              streams=a.load_streams, shards=a.index_shards, percents=percents),
                         lambda: check_projection_scale(a.fuse, domain, a.bulk_rows, sizes))
            for step in steps:
                try:
                    step()
                except Exception as e:  # noqa: BLE001 - a failed init or load is a failed row; the run goes on to say so
                    add("projection smoke step", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
            if finish_renewals:
                finish_renewals()
        elif a.phase == "pool":
            snap = pool_snapshot(domain)
            if a.pool_stage == "before":   # results.json does not exist yet: the projection phase starts it
                with open(a.pool_state, "w") as f:
                    json.dump(snap, f)
                a.results_json = None
            else:
                before = None
                if os.path.exists(a.pool_state):
                    with open(a.pool_state) as f:
                        before = json.load(f)
                results["projection_pool"] = pool_result(before, snap)
                for k, v in results["projection_pool"].items():
                    add(f"projection smoke, around the run: {k}", "-", v if v is not None else "not measured", None)
        elif a.phase == "cleanup":
            if a.cleanup_stage == "start":
                partial["path"] = None   # the cleanup's own row would save a part-way results file (Q117); this stage writes none
            entry = cleanup_standing(domain, a.cleanup_stage)
            if a.cleanup_stage == "start":   # results.json does not exist yet: the checks phase starts it; keep this for the end stage
                with open(a.cleanup_state, "w") as f:
                    json.dump(entry, f)
                a.results_json = None
            else:
                start = None
                if os.path.exists(a.cleanup_state):
                    with open(a.cleanup_state) as f:
                        start = json.load(f)
                results["cleanup"] = {"start": start, "end": entry}
        elif a.phase == "minimize":
            if a.local_opensearch:
                p.error("--phase minimize needs a domain with fine-grained access control (--endpoint)")
            load_actions = json.loads(os.environ.get("LOAD_ACTIONS") or DEFAULT_LOAD_ACTIONS)
            check_minimal_role(a.fuse, domain, role_body(os.path.join(HERE, "..", "fgac-role.json"), load_actions))
        else:
            if not a.renew_cmd:
                p.error("--phase refresh needs --renew-cmd")
            check_credential_renewal(a.fuse, domain, a.refresh_minutes, a.renew_at, a.renew_cmd)
        note, title = {"probe": ("Master user (the deployer role). Throw-away indices, deleted at the end. Every value was measured in this run.", "Service probe"),
                       "minimize": ("Master user changes the role, the engine role runs the suite; the role is restored at the end. Every value was measured in this run.", "Engine role, one permission at a time"),
                       "projection": ("Engine role, `opensearch.auth.type = sigv4`: the engine's init, the bulk load and the projections, nothing else. Every value was measured in this run.", "Projection smoke"),
                       "pool": ("Master user: the write and search thread pool rejections, CPU and heap of the data nodes, read before and after the projections. Every value was measured in this run.", "Projection smoke, thread pools"),
                       "cleanup": ("Master user, on the standing domain: only the smoke's own indices are deleted (an exact allow-list and smoke prefixes); every other index is left alone.", "Standing domain cleanup"),
                       "refresh": ("The engine reads renewable credentials (credential_process). Every value was measured in this run.", "Credential renewal")}[a.phase]
        write_summary(a.summary, a.version, note, title=title)
        finish_results(a)
        failed = [r for r in rows if r[3] == "FAIL"]
        print("SMOKE PASS" if not failed and not forbidden else f"SMOKE FAIL: {len(failed)} check(s), {len(forbidden)} 403(s)")
        return 1 if failed or forbidden else 0
    finish_renewals = start_renewals(a.renew_cmd, a.renew_every) if a.renew_every else None
    check_load.reset = a.reset
    load_tutorial.http = protect(domain)
    for step in (check_load, check_counts, check_hops, check_fuse_system, check_index_settings, check_latency, check_concurrency):
        try:
            step(a.fuse, domain)
        except Exception as e:  # noqa: BLE001 - record and go on, one failed check must not hide the others
            add(step.__name__, "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    try:
        check_projection_and_delete(a.fuse, domain, a.delete_wait)
    except Exception as e:  # noqa: BLE001
        add("check_projection_and_delete", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    if tasks:   # on the tutorial data, before the feature checks and the bulk load
        try:
            check_multi_task(a.balancer, domain, tasks)
        except Exception as e:  # noqa: BLE001
            add("check_multi_task", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    if a.feature_checks:
        for step in FEATURE_CHECKS:   # before the bulk load: the rehearsal's restore reloads the tutorial data afterwards
            try:
                step(a.fuse, domain)
            except Exception as e:  # noqa: BLE001 - one failed feature must not hide the others
                add(step.__name__, "-", f"{type(e).__name__}: {str(e)[:200]}", False)
        mcp_step(a.fuse, a.mcp_cmd, a.engine_image)
    if a.bulk_rows:
        try:
            check_bulk_load(a.fuse, domain, a.bulk_rows, request_rows=a.bulk_request_rows, streams=a.load_streams, shards=a.index_shards, percents=percents)
        except Exception as e:  # noqa: BLE001
            add("check_bulk_load", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
        if a.projection_sizes:   # on the generated rows, so before the rehearsal puts the tutorial data back
            check_projection_scale(a.fuse, domain, a.bulk_rows, [int(x) for x in a.projection_sizes.split(",")])
        if a.rerun_after_bulk:   # the data is large now: latency, concurrency and the traversal budgets once more
            try:
                check_scale_reads(a.fuse, domain, cap=a.read_back_cap, bulk_rows=a.bulk_rows)
            except Exception as e:  # noqa: BLE001
                add("check_scale_reads", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
        if a.restore_after_bulk:
            try:
                restore_tutorial(a.fuse, domain)
            except Exception as e:  # noqa: BLE001
                add("restore_tutorial", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    if a.restart_cmd:
        try:
            check_restart(a.fuse, domain, a.restart_cmd, tasks=tasks or None)
        except Exception as e:  # noqa: BLE001
            add("check_restart", "-", f"{type(e).__name__}: {str(e)[:200]}", False)
    if finish_renewals:
        finish_renewals()
    if a.local_opensearch:
        write_summary(a.summary, a.version, "Rehearsal against the CI Docker OpenSearch: no signing, no role, no AWS. It checks the checks "
                      "(counts, hops, fuse_system, projection delete), not SigV4 or the role. Every value was measured in this run.",
                      title="Smoke checks, rehearsal")
    else:
        write_summary(a.summary, a.version, f"Engine role, `opensearch.auth.type = sigv4`, region {a.region}. Every value was measured in this run.")
    finish_results(a)
    failed = [r for r in rows if r[3] == "FAIL"]
    print("SMOKE PASS" if not failed and not forbidden else f"SMOKE FAIL: {len(failed)} check(s), {len(forbidden)} 403(s)")
    return 1 if failed or forbidden else 0


def finish_results(a):
    if a.results_json:
        if partial["written"] and os.path.exists(a.results_json):
            os.remove(a.results_json)   # the part-way file of this run: the final one replaces it (write_results would add to it)
        tally_checks()
        write_results(a.results_json)


if __name__ == "__main__":
    sys.exit(main())
