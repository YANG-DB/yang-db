#!/usr/bin/env python3
"""Load the OpenAlex GraphRAG dataset (showcase S7) into YANG-DB and OpenSearch.

Reads the CSV files written by fetch_openalex.py (default: the committed 200-paper sample in ./sample) and loads them
through the documented API, as the Flights example does:

    GET  idgen/init, POST catalog/ontology (OpenAlex), GET load/ontology/OpenAlex/init
    POST load/ontology/OpenAlex/csv/load?directive=INSERT&type=vertex|edge&label=...   (one call per file)

If paper-embeddings.ndjson.gz is present, the `paper` index is created first with the knn_vector `embedding` field
(mappings/paper-index.json: dimension 384, cosinesimil, lucene) and the vectors are added with a bulk update after the
papers are loaded. Queries that use `embedding` need F16 (0.17.0); the rest of the graph works without it.

Usage:  python3 load_openalex.py [--data DIR] [--fuse http://localhost:8888/fuse] [--opensearch http://localhost:9200] [--reset]
Python 3 standard library only.
"""
import argparse, csv, gzip, io, json, os, sys, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ONTOLOGY = os.path.join(HERE, "ontology", "OpenAlex.json")
PAPER_INDEX = os.path.join(HERE, "mappings", "paper-index.json")
LABELS = [("Paper", "vertex"), ("Author", "vertex"), ("Institution", "vertex"), ("Topic", "vertex"),
          ("authored", "edge"), ("affiliated_with", "edge"), ("has_topic", "edge"), ("cites", "edge")]


def http(method, url, body=None, timeout=600, ndjson=False):
    data = body if isinstance(body, bytes) else (json.dumps(body).encode() if body is not None else None)
    headers = {"Content-Type": "application/x-ndjson" if ndjson else "application/json", "Accept": "application/json"}
    with urllib.request.urlopen(urllib.request.Request(url, data=data, method=method, headers=headers), timeout=timeout) as r:
        raw = r.read()
    return json.loads(raw) if raw else None


def check_loaded(resp):
    """Raise when a csv/load answer reports failed rows: a loader must not print ok after the engine lost rows.
    (Same walk as load_tutorial.py and load_flights.py; the example loaders are standalone scripts, so it is repeated.)"""
    bad = []

    def walk(o):
        if isinstance(o, dict):
            bad.extend(o.get("failures") or [])
            for k, v in o.items():
                if k != "failures":
                    walk(v)
        elif isinstance(o, list):
            for v in o:
                walk(v)
    walk(resp)
    if isinstance(resp, dict) and resp.get("error"):  # a whole-file failure, e.g. "load stopped"
        bad.append(resp["error"])
    if bad:
        raise RuntimeError(f"{len(bad)} failed row(s), first: {json.dumps(bad[0], default=str)[:200]}")


def paper_index_body():
    """The paper index definition without its `_comment`-style keys: OpenSearch rejects unknown top-level keys."""
    with open(PAPER_INDEX) as f:
        return {k: v for k, v in json.load(f).items() if not k.startswith("_")}


def read_csv(path):
    with gzip.open(path, "rt", encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))
    return rows[0], rows[1:]


def read_embeddings(path):
    with gzip.open(path, "rt", encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def chunks(header, rows, size):
    for i in range(0, len(rows), size):
        out = io.StringIO()
        w = csv.writer(out, quoting=csv.QUOTE_ALL, lineterminator="\n")
        w.writerow(header)
        w.writerows(rows[i:i + size])
        yield out.getvalue().encode()


def bulk_updates(embeddings, index="paper"):
    return "".join(json.dumps({"update": {"_index": index, "_id": e["id"]}}) + "\n" +
                   json.dumps({"doc": {"embedding": e["embedding"]}}) + "\n" for e in embeddings)


def load(fuse, os_url, data, reset, chunk_rows=2000):
    problems = 0
    emb_path = os.path.join(data, "paper-embeddings.ndjson.gz")
    embeddings = read_embeddings(emb_path) if os.path.exists(emb_path) else []

    def step(name, fn):
        nonlocal problems
        try:
            fn()
            print(f"  ok    {name}")
        except urllib.error.HTTPError as e:
            body = e.read()[:200].decode(errors="replace")
            if "already exists" in body:
                print(f"  ok    {name}: already exists")
            else:
                print(f"  FAIL  {name}: HTTP {e.code} {body}")
                problems += 1
        except RuntimeError as e:  # check_loaded: the engine answered 200 but reported failed rows
            print(f"  FAIL  {name}: {e}")
            problems += 1

    step("GET idgen/init", lambda: http("GET", f"{fuse}/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId"))
    step("POST catalog/ontology (OpenAlex)", lambda: http("POST", f"{fuse}/catalog/ontology", json.load(open(ONTOLOGY))))
    if reset:
        step("GET load/ontology/OpenAlex/drop (reset)", lambda: http("GET", f"{fuse}/load/ontology/OpenAlex/drop"))
    if embeddings:  # the knn index must exist before init: knn is an index setting, fixed at creation
        step("PUT paper index with knn_vector embedding", lambda: http("PUT", f"{os_url}/paper", paper_index_body()))
    step("GET load/ontology/OpenAlex/init", lambda: http("GET", f"{fuse}/load/ontology/OpenAlex/init"))
    for label, kind in LABELS:
        header, rows = read_csv(os.path.join(data, label + ".csv.gz"))
        qs = urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label})
        step(f"load {label} ({len(rows)} rows)",
             lambda: [check_loaded(http("POST", f"{fuse}/load/ontology/OpenAlex/csv/load?{qs}", b)) for b in chunks(header, rows, chunk_rows)])
    http("POST", f"{os_url}/_refresh")
    if embeddings:
        def add():
            r = http("POST", f"{os_url}/_bulk?refresh=true", bulk_updates(embeddings).encode(), ndjson=True)
            if r.get("errors"):
                raise urllib.error.HTTPError(os_url, 500, "bulk update failed", None, io.BytesIO(json.dumps(r["items"][:1]).encode()))
        step(f"add {len(embeddings)} embeddings to paper", add)
    return problems


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--data", default=os.path.join(HERE, "sample"), help="directory written by fetch_openalex.py")
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--reset", action="store_true", help="drop the ontology's indices first")
    a = p.parse_args(argv)
    problems = load(a.fuse, a.opensearch, a.data, a.reset)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
