#!/usr/bin/env python3
"""Load LDBC Social Network Benchmark data (showcase S4) into YANG-DB and OpenSearch.

    python3 examples/ldbc/load_ldbc.py                    # SF0.1: downloads LDBC's data set (about 16 MB), then loads it
    python3 examples/ldbc/load_ldbc.py --sf 1             # a larger scale factor: opt in, it needs a bigger cluster
    python3 examples/ldbc/load_ldbc.py --data DIR         # a folder you already unpacked (holds static/ and dynamic/)
    python3 examples/ldbc/load_ldbc.py --fixture          # the tiny generated sample in the repository (no download)

The repository ships no LDBC data. `--sf` downloads LDBC's own pre-generated archive,
`social_network-sf<SF>-CsvCompositeMergeForeign-LongDateFormatter.tar.zst`, from datasets.ldbcouncil.org (the data
set and its terms are LDBC's: see README.md) and unpacks it under --cache with the `zstd` program, which must be
installed. Nothing is loaded from the network but that archive.

Steps (as the OpenAlex example): GET idgen/init, POST catalog/ontology (LdbcSnb), GET load/ontology/LdbcSnb/init,
then one POST load/ontology/LdbcSnb/csv/load per chunk of each entity type and relationship kind.

Scale factors above 0.1 are not run by this repository's CI. Load times are not measured here.

Python 3 standard library only.
"""
import argparse, csv, io, json, os, shutil, subprocess, sys, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ldbc_data as data  # noqa: E402

ONTOLOGY = os.path.join(HERE, "LdbcSnb.json")
FIXTURE = os.path.join(HERE, "fixture")
BASE_URL = "https://datasets.ldbcouncil.org/snb-interactive-v1/"
ARCHIVE = "social_network-sf{sf}-CsvCompositeMergeForeign-LongDateFormatter.tar.zst"


def http(method, url, body=None, timeout=600):
    payload = body if isinstance(body, bytes) else (json.dumps(body).encode() if body is not None else None)
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    with urllib.request.urlopen(urllib.request.Request(url, data=payload, method=method, headers=headers), timeout=timeout) as r:
        raw = r.read()
    return json.loads(raw) if raw else None


def download(sf, cache):
    """Fetch and unpack LDBC's pre-generated archive for a scale factor; returns the folder with static/ and dynamic/."""
    target = os.path.join(cache, f"sf{sf}")
    try:
        return data.find_root(target)
    except FileNotFoundError:
        pass
    os.makedirs(target, exist_ok=True)
    archive = os.path.join(cache, ARCHIVE.format(sf=sf))
    if not os.path.exists(archive):
        url = BASE_URL + ARCHIVE.format(sf=sf)
        print(f"  downloading {url}")
        # the dataset server answers 403 to urllib's default User-Agent
        req = urllib.request.Request(url, headers={"User-Agent": "yang-db-ldbc-loader"})
        with urllib.request.urlopen(req) as r, open(archive, "wb") as f:
            shutil.copyfileobj(r, f)
    print(f"  unpacking {os.path.basename(archive)}")
    zstd = subprocess.Popen(["zstd", "-dc", archive], stdout=subprocess.PIPE)
    subprocess.run(["tar", "-x", "-C", target], stdin=zstd.stdout, check=True)
    zstd.stdout.close()
    if zstd.wait():
        raise RuntimeError("zstd could not unpack the archive")
    return data.find_root(target)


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


def chunks(header, rows, size):
    """YANG-DB CSV bodies of `size` rows each from an iterator of row lists."""
    batch = []
    for row in rows:
        batch.append(row)
        if len(batch) >= size:
            yield _csv(header, batch)
            batch = []
    if batch:
        yield _csv(header, batch)


def _csv(header, rows):
    out = io.StringIO()
    w = csv.writer(out, quoting=csv.QUOTE_ALL, lineterminator="\n")
    w.writerow(header)
    w.writerows(rows)
    return out.getvalue().encode()


def vertex_batches(root, etype, size):
    props = list(data.ENTITIES[etype][2])
    rows = ([i] + [p[c] for c in props] for i, p in data.iter_entities(root, etype))
    return chunks(["id"] + props, rows, size)


def edge_batches(root, spec, size):
    label, _, _, a_type, _, b_type, _, eprops = spec
    props = list(eprops)
    rows = ([i, a, a_type, b, b_type] + [p[c] for c in props] for i, a, b, p in data.iter_edges(root, spec))
    return chunks(["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"] + props, rows, size)


def load(fuse, os_url, root, reset=False, chunk_rows=5000):
    """Register the ontology, create the indices and load every file under root. Returns the number of problems."""
    problems = 0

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
        except Exception as e:  # noqa: BLE001
            print(f"  FAIL  {name}: {type(e).__name__}: {str(e)[:200]}")
            problems += 1

    base = f"{fuse}/load/ontology/{data.ONTOLOGY_NAME}"
    step("GET idgen/init", lambda: http("GET", f"{fuse}/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId"))
    step("POST catalog/ontology (LdbcSnb)", lambda: http("POST", f"{fuse}/catalog/ontology", json.load(open(ONTOLOGY))))
    if reset:
        step("GET load/ontology/LdbcSnb/drop (reset)", lambda: http("GET", f"{base}/drop"))
    step("GET load/ontology/LdbcSnb/init", lambda: http("GET", f"{base}/init"))

    def send(kind, label, batches):
        qs = urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label})
        for body in batches:
            check_loaded(http("POST", f"{base}/csv/load?{qs}", body))

    for etype in data.ENTITIES:
        step(f"load {etype}", lambda: send("vertex", etype, vertex_batches(root, etype, chunk_rows)))
    for spec in data.EDGES:
        step(f"load {spec[0]} ({spec[3]} to {spec[5]})", lambda: send("edge", spec[0], edge_batches(root, spec, chunk_rows)))
    step("POST _refresh", lambda: http("POST", f"{os_url}/_refresh"))
    return problems


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--sf", default="0.1", help="scale factor to download: 0.1 (default), 1, 3, 10 ...; larger ones are opt-in")
    p.add_argument("--data", help="a folder holding static/ and dynamic/ (an unpacked LDBC archive); skips the download")
    p.add_argument("--fixture", action="store_true", help="load the generated sample in examples/ldbc/fixture")
    p.add_argument("--cache", default=os.path.join(HERE, ".cache"), help="where downloads are kept (git-ignored)")
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--chunk-rows", type=int, default=5000, help="rows per csv/load call")
    p.add_argument("--reset", action="store_true", help="drop the ontology's indices first")
    a = p.parse_args(argv)
    root = data.find_root(a.data) if a.data else FIXTURE if a.fixture else download(a.sf, a.cache)
    print(f"loading {root}")
    problems = load(a.fuse, a.opensearch, root, a.reset, a.chunk_rows)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
