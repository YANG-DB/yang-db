#!/usr/bin/env python3
"""F35.3b slicing spike: would one projection be faster if several engines each saved a part of it? No engine takes part.

    python3 slice_test.py --endpoint <domain endpoint> --results-json results.json --summary summary.md     (ec2.sh, after the normal run)
    python3 slice_test.py --local-opensearch http://localhost:9200

K worker processes (1, 2, 4, 8), each standing in for one engine, copy the rows of an existing index into projection-shaped rows. All read one Point in
Time (PIT), page with search_after and write in bulk. THE ROWS PER SECOND ARE AN UPPER BOUND for as many engines: there is no row numbering across the
slices, no digest, no heartbeat, no saved position, no query plan and no traversal, and a page is turned into rows by a few lines of Python.
THE SPEED-UP OF K OVER 1 IS NOT A BOUND: a worker here asks more of the domain than an engine does, so the domain is full at a smaller K. Real engines, which
are slower one by one, can gain more (docs/benchmarks/MULTI_ENGINE_DISJOINT.md: 1.68 times with 2 small engines on a laptop).

Copied from the engine, so that the requests look like its own:
  10,000 rows per page and per bulk    opensearch.scroll_size of the image's application conf, and the smoke's projection page size
  4 bulks in flight at most            IndexProjectionCursor.DEFAULT_BULKS_IN_FLIGHT, counting the one built next (ParallelBulks.send)
  refused rows are sent again          LoadSettings: 5 retries, 200 ms at first, doubling
  the sort _doc, _index, _id           SearchHitScrollIterable.fetchFromPointInTime
  row ids like murmur3's               64 bits of a hash, not the source's ids (ProjectionTransformer.buildAssignment): ids in order are cheaper to index
  the target's mapping and settings    read from --like, the index the engine itself saved projections in

Each case is <cut>/<target>, measured for every K, so two cases differ in one thing only:
  slice/own      PIT slice {id, max}, each worker writes to its own new index
  range/own      a contiguous range of _seq_no (the load order) instead of the PIT slice: shows what the slice filter itself costs
  range/shared   the same ranges into ONE index, as a real projection would (projection_<ontology>; the primary shards of --like, 1 on the measured domain)
  range/shared-shards  the same, but the one index has P primary shards (--shards, 2, 4 and 8), everything else of its settings equal: does the shared
                 index scale with K when it has more shards? Each P is measured for every K, P in the outer loop
With K=1 nothing is cut, so the K=1 runs of the cases repeat one measurement: their spread is the noise.

Not like the engine: each request opens a connection and signs with credentials asked for again (sigv4_call.py); that time is in read_ms_per_page and
bulk_ms. A refused bulk waits on its own thread, while the engine's reading waits with it.

Check of each run: rows stored = rows of the source (a repeated row overwrites itself, or is one too many in another worker's index), and the
checksum of the ids is that of the first complete K=1 run. A run that fails it is reported without a speed, and the script exits 1.

--split-phases adds a K=1 run with 1 bulk in flight: read and write never overlap, so read_ms_per_page against bulk_ms shows which side is slower.

results.json, key slice_test: {rows, page_rows, runs [{case, shards (primary shards of the target index), workers, bulks_in_flight, rows, seconds, rows_per_second, read_ms_per_page (search and
JSON parsing), build_ms_per_page, write_wait_ms_per_page (reading stood still for the writes), bulk_ms (one bulk, sent to answered), client_cores
(CPU seconds of the workers per second), bulk_rejections (refused rows, whole refused bulks counted in full),
write_queue_max, cpu_percent_max (highest node reading, sampled once a second; null when the role may not read node stats, as the engine role on the
domain), error}]}. The indices it creates (projection_slicetest_*) are deleted after each run.
"""
import argparse, concurrent.futures as cf, hashlib, json, multiprocessing, os, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import smoke_checks as sc  # noqa: E402

PAGE_ROWS, BULKS_IN_FLIGHT, RETRIES, BACKOFF_SECONDS, KEEP_ALIVE = 10000, 4, 5, 0.2, "5m"
CASES = ("slice/own", "range/own", "range/shared", "range/shared-shards")
SHARDED = "range/shared-shards"   # the only case that takes --shards
SHARED = ("range/shared", SHARDED)
PREFIX = "projection_slicetest_"   # in smoke_checks.OWNED_PREFIXES: the domain's cleanup deletes what a killed run leaves
LIKE_SETTINGS = ("number_of_shards", "number_of_replicas", "codec", "refresh_interval", "mapping")


def ask(domain, method, path, body=None):
    status, text = domain.call(method, path, body)
    if status >= 300:
        raise RuntimeError(f"{method} {path.split('?')[0]}: HTTP {status}: {text[:200]}")
    return json.loads(text)


def settings_with_shards(new_index, shards):
    """The target's mapping and settings, equal but for the number of primary shards (None: the engine's own)."""
    if shards is None:
        return new_index
    return {**new_index, "settings": {"index": {**new_index["settings"]["index"], "number_of_shards": str(shards)}}}


def cut_filter(case, i, k, seq_nos):
    """The part of the search body that gives worker i of k its rows."""
    if k == 1:
        return {}
    if case.startswith("slice/"):
        return {"slice": {"id": i, "max": k}}
    return {"query": {"range": {"_seq_no": {"gte": seq_nos * i // k, "lt": seq_nos * (i + 1) // k}}}}


def row_of(hit, row_id):
    """A projection row of one entity, as ProjectionTransformer writes it: the metadata and the entity as a nested element, its values as strings."""
    entity = {"id": hit["_id"], "type": "Horse", "tag": "h"}
    entity.update((k, str(v)) for k, v in hit["_source"].items() if k not in entity)
    return {"type": "projection", "queryId": "slicetest", "cursorId": "slicetest", "executionTime": 1700000000000, "rowId": row_id, "Horse": [entity]}


def send_bulk(domain, index, lines):
    """Sends one bulk, and its refused rows again as the engine does; (seconds, rejections). Any other error raises."""
    start, rejected = time.perf_counter(), 0
    for attempt in range(RETRIES + 1):
        status, text = domain.call("POST", f"/{index}/_bulk?filter_path=errors,items.*.status,items.*.error.type", "\n".join(lines) + "\n")
        if status == 429:
            refused = lines
        elif status != 200:
            raise RuntimeError(f"bulk: HTTP {status}: {text[:200]}")
        else:
            answer = json.loads(text)
            items = [next(iter(item.values())) for item in answer["items"]] if answer["errors"] else []
            for item in items:
                if item["status"] >= 300 and item["status"] != 429:
                    raise RuntimeError(f"bulk: a row was refused: {item}")
            refused = [line for i, item in enumerate(items) if item["status"] == 429 for line in lines[2 * i:2 * i + 2]]
        if not refused:
            return time.perf_counter() - start, rejected
        rejected, lines = rejected + len(refused) // 2, refused
        if attempt < RETRIES:
            time.sleep(BACKOFF_SECONDS * 2 ** attempt)
    raise RuntimeError(f"bulk: {len(lines) // 2} rows still refused after {RETRIES} retries")


def worker_ready(barrier):
    worker_ready.barrier = barrier


def copy_part(domain, pit, cut, index, in_flight):
    """One worker: the engine's drain loop. Reads on one thread; at most in_flight bulks, counting the one built next."""
    done = {"rows": 0, "pages": 0, "bulks": 0, "ids": 0, "read": 0.0, "build": 0.0, "wait": 0.0, "bulk": 0.0, "rejected": 0}
    body = {"size": PAGE_ROWS, "pit": {"id": pit, "keep_alive": KEEP_ALIVE}, "sort": [{f: "asc"} for f in ("_doc", "_index", "_id")], **cut}

    def settle(futures):
        for f in futures:
            seconds, rejected = f.result()
            done["bulk"] += seconds
            done["bulks"] += 1
            done["rejected"] += rejected

    worker_ready.barrier.wait(120)   # all workers start together: starting a process is not measured
    done["start"], cpu, pending = time.time(), time.process_time(), set()
    with cf.ThreadPoolExecutor(in_flight) as pool:
        while True:
            t0 = time.perf_counter()
            hits = ask(domain, "POST", "/_search", body)["hits"]["hits"]
            t1 = time.perf_counter()
            done["read"] += t1 - t0
            done["pages"] += 1
            if hits:
                lines = []
                for hit in hits:
                    row = int.from_bytes(hashlib.blake2b(hit["_id"].encode(), digest_size=8).digest(), "big", signed=True)
                    done["ids"] += row
                    lines += ['{"index":{"_id":"%d"}}' % row, json.dumps(row_of(hit, done["rows"]), separators=(",", ":"))]
                    done["rows"] += 1
                t2 = time.perf_counter()
                pending.add(pool.submit(send_bulk, domain, index, lines))
                while len(pending) >= in_flight:
                    answered, pending = cf.wait(pending, return_when=cf.FIRST_COMPLETED)
                    settle(answered)
                done["build"] += t2 - t1
                done["wait"] += time.perf_counter() - t2
            if len(hits) < PAGE_ROWS:
                break
            body["search_after"] = hits[-1]["sort"]
        t3 = time.perf_counter()
        settle(pending)
        done["wait"] += time.perf_counter() - t3
    done["end"], done["cpu"] = time.time(), time.process_time() - cpu
    return done


class NodeStats(threading.Thread):
    """The highest write queue and CPU of any node, once a second. A refused or failed reading ends it and gives nulls."""
    def __init__(self, domain):
        super().__init__(daemon=True)
        self.domain, self.stop, self.queue, self.cpu = domain, threading.Event(), None, None

    def run(self):
        while not self.stop.wait(1):
            try:
                nodes = ask(self.domain, "GET", "/_nodes/stats/thread_pool,os")["nodes"].values()
            except Exception:  # noqa: BLE001 - optional: the engine role may not read them
                self.queue = self.cpu = None
                return
            self.queue = max([self.queue or 0] + [n["thread_pool"]["write"]["queue"] for n in nodes])
            self.cpu = max([self.cpu or 0] + [n["os"]["cpu"]["percent"] for n in nodes])


def run_case(domain, source, new_index, case, k, in_flight, rows, seq_nos, ids_expected, shards=None):
    """One measured run as an entry of slice_test.runs, and the checksum of the ids it read (None after an error)."""
    new_index = settings_with_shards(new_index, shards)
    entry = {"case": case, "shards": int(new_index["settings"]["index"].get("number_of_shards", 1)), "workers": k, "bulks_in_flight": in_flight, "rows": None, "seconds": None, "rows_per_second": None, "error": None}
    targets = [f"{PREFIX}{0 if case in SHARED else i}" for i in range(k)]
    pit = ids = None
    stats = NodeStats(domain)
    try:
        for index in sorted(set(targets)):
            domain.call("DELETE", f"/{index}")   # left by a killed run
            ask(domain, "PUT", f"/{index}", new_index)
        pit = ask(domain, "POST", f"/{source}/_search/point_in_time?keep_alive={KEEP_ALIVE}")["pit_id"]
        spawn = multiprocessing.get_context("spawn")
        with cf.ProcessPoolExecutor(k, spawn, worker_ready, (spawn.Barrier(k),)) as pool:
            stats.start()
            parts = [f.result() for f in [pool.submit(copy_part, domain, pit, cut_filter(case, i, k, seq_nos), targets[i], in_flight) for i in range(k)]]
        stats.stop.set()
        total = {key: sum(p[key] for p in parts) for key in parts[0]}
        seconds = max(p["end"] for p in parts) - min(p["start"] for p in parts)
        entry.update({"rows": total["rows"], "bulk_rejections": total["rejected"], "write_queue_max": stats.queue, "cpu_percent_max": stats.cpu,
                      "client_cores": round(total["cpu"] / seconds, 2), "bulk_ms": round(1000 * total["bulk"] / max(total["bulks"], 1)),
                      **{f"{name}_ms_per_page": round(1000 * total[key] / total["pages"]) for name, key in (("read", "read"), ("build", "build"), ("write_wait", "wait"))}})
        stored = 0
        for index in sorted(set(targets)):
            ask(domain, "POST", f"/{index}/_refresh")
            stored += ask(domain, "GET", f"/{index}/_count")["count"]
        if not rows == total["rows"] == stored:
            raise RuntimeError(f"wrong rows: the source has {rows}, the workers read {total['rows']}, the targets hold {stored}")
        if total["ids"] != (ids_expected if ids_expected is not None or k > 1 else total["ids"]):
            raise RuntimeError("wrong rows, or no complete K=1 run before this one: the ids are not those of a K=1 run")
        ids = total["ids"]
        entry.update(seconds=round(seconds, 2), rows_per_second=round(rows / seconds))
    except Exception as e:  # noqa: BLE001 - a failed run is a result; the next one goes on
        entry["error"] = sc.masked(f"{type(e).__name__}: {e}", sc.mask_extra)[:300]
    finally:
        stats.stop.set()
        for path, body in ([("/_search/point_in_time", {"pit_id": [pit]})] if pit else []) + [(f"/{index}", None) for index in sorted(set(targets))]:
            try:
                ask(domain, "DELETE", path, body)
            except Exception as e:  # noqa: BLE001 - the measurements so far must not be lost: the run says what is left
                entry["error"] = sc.masked(f"{entry['error'] or ''} cleanup: {type(e).__name__}: {e}", sc.mask_extra)[:300]
    return entry, ids


def table(result):
    head = ("case", "shards", "workers", "bulks_in_flight", "rows", "seconds", "rows_per_second", "read_ms_per_page", "build_ms_per_page", "write_wait_ms_per_page", "bulk_ms",
            "client_cores", "bulk_rejections", "write_queue_max", "cpu_percent_max", "error")
    lines = ["", "### One projection in slices, without the engine (rows/s: an upper bound; the speed-up is not a bound)", "", f"{result['rows']} rows, {result['page_rows']} per page and per bulk.", "",
             "| " + " | ".join(head) + " |", "|" + "---|" * len(head)]
    lines += ["| " + " | ".join("-" if r.get(h) is None else str(r[h]).replace("|", "/") for h in head) + " |" for r in result["runs"]]
    return "\n".join(lines) + "\n"


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--endpoint", help="the domain's endpoint host name (signed calls)")
    p.add_argument("--local-opensearch", metavar="URL", help="a plain OpenSearch instead (no signing)")
    p.add_argument("--region", default=os.environ.get("AWS_REGION"))
    p.add_argument("--source", default="horse", help="the index to copy; it must not change during the test")
    p.add_argument("--like", default="projection_dragons", help="the engine's projection index, for its mapping and settings")
    p.add_argument("--workers", default="1,2,4,8", help="comma-separated, 1 first")
    p.add_argument("--cases", default=",".join(CASES))
    p.add_argument("--shards", default="2,4,8", help=f"comma-separated primary shard counts of the target of {SHARDED}")
    p.add_argument("--split-phases", action="store_true", help="also K=1 with 1 bulk in flight")
    p.add_argument("--results-json", metavar="PATH", help="adds the key slice_test to this file")
    p.add_argument("--summary", help="file to append the table to")
    a = p.parse_args(argv)
    if bool(a.endpoint) == bool(a.local_opensearch):
        p.error("give exactly one of --endpoint and --local-opensearch")
    try:
        workers, cases, shards = [int(k) for k in a.workers.split(",")], a.cases.split(","), [int(s) for s in a.shards.split(",")]
    except ValueError:
        p.error("--workers and --shards are comma-separated whole numbers")
    if len(set(shards)) < len(shards):
        p.error("--shards: each count once")
    if workers[0] != 1 or min(workers) < 1 or min(shards) < 1 or not set(cases) <= set(CASES):
        p.error(f"--workers starts with 1 (the runs are compared with it); --cases are of {', '.join(CASES)}")
    domain = sc.Domain(a.endpoint, a.region, a.local_opensearch)
    sc.mask_extra[:] = [a.endpoint]
    like = ask(domain, "GET", f"/{a.like}")[a.like]
    new_index = {"mappings": like["mappings"], "settings": {"index": {k: v for k, v in like["settings"]["index"].items() if k in LIKE_SETTINGS}}}
    ask(domain, "POST", f"/{a.source}/_refresh")
    rows = ask(domain, "GET", f"/{a.source}/_count")["count"]
    last = ask(domain, "POST", f"/{a.source}/_search", {"size": 1, "_source": False, "sort": [{"_seq_no": "desc"}]})["hits"]["hits"]
    if not last:
        p.error("the source index is empty")
    result, ids = {"rows": rows, "page_rows": PAGE_ROWS, "runs": []}, None
    plan = [(case, k, BULKS_IN_FLIGHT, s) for case in cases for s in (shards if case == SHARDED else [None]) for k in workers]
    plan += [(cases[0], 1, 1, None)] if a.split_phases else []
    for case, k, in_flight, s in plan:
        entry, seen = run_case(domain, a.source, new_index, case, k, in_flight, rows, last[0]["sort"][0] + 1, ids, s)
        ids = seen if ids is None and k == 1 else ids
        result["runs"].append(entry)
        print(json.dumps(entry), flush=True)
    text = table(result)
    print(text)
    if a.summary:
        with open(a.summary, "a") as f:
            f.write(text)
    if a.results_json:
        out = {}
        if os.path.exists(a.results_json):
            with open(a.results_json) as f:
                out = json.load(f)
        out["slice_test"] = sc.scrubbed(result)
        with open(a.results_json, "w") as f:
            json.dump(out, f, indent=2, sort_keys=True)
            f.write("\n")
    return 1 if any(r["error"] for r in result["runs"]) else 0


if __name__ == "__main__":
    sys.exit(main())
