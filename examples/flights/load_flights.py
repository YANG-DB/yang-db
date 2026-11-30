#!/usr/bin/env python3
"""Load OpenSearch's sample flight data into YANG-DB as a graph (showcase S1, prototype).

The sample data has one document per flight, with both airports inline. YANG-DB needs entities and relationships as
separate documents, so this script reshapes the data and loads it through the documented API. That is the step F21
(map event indices directly) would remove.

    Airport  (156)    id = airport code, e.g. SYD; name, city, country, region, location
    Carrier  (4)      id = slug of the carrier name; name
    Flight   (13,059) id = FlightNum; timestamp, price, distanceKm, durationMin, delayMin, delayed, delayType,
                      cancelled, originWeather, destWeather, dayOfWeek
    (Flight)-[DepartsFrom]->(Airport)   (Flight)-[ArrivesAt]->(Airport)   (Flight)-[OperatedBy]->(Carrier)
    (Airport)-[Route]->(Airport)        one per origin/destination pair: flights, minPrice, avgPrice, distanceKm

The data comes from one of two places:
  - by default, the sample file OpenSearch Dashboards ships (a pinned release tag), downloaded;
  - with --from-index, the opensearch_dashboards_sample_data_flights index of a cluster where "Add sample data" was
    used. That is what a user on Amazon OpenSearch Service or the Playground has.

Usage:  python3 load_flights.py [--fuse http://localhost:8888/fuse] [--opensearch http://localhost:9200] [--reset]
        python3 load_flights.py --from-index http://localhost:9200
Python 3 standard library only.
"""
import argparse, collections, csv, gzip, io, json, os, re, sys, tempfile, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ONTOLOGY = os.path.join(HERE, "ontology", "Flights.json")
SAMPLE_URL = ("https://raw.githubusercontent.com/opensearch-project/OpenSearch-Dashboards/2.19.0/"
              "src/plugins/home/server/services/sample_data/data_sets/flights/flights.json.gz")
SAMPLE_INDEX = "opensearch_dashboards_sample_data_flights"


def http(method, url, body=None, timeout=600):
    """JSON request. `Accept: application/json` is required: without it the API renders Java toString() (A1)."""
    data = body if isinstance(body, bytes) else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    return json.loads(raw) if raw else None


# ---------------------------------------------------------------- read the sample data

def read_sample_file(url):
    with urllib.request.urlopen(url, timeout=120) as r:
        raw = gzip.decompress(r.read())
    return [json.loads(line) for line in raw.decode().splitlines() if line.strip()]


def read_sample_ndjson(path):
    """A local copy of the sample (one JSON document per line), e.g. the 200-flight test fixture."""
    with open(path) as f:
        return [json.loads(line) for line in f if line.strip()]


def read_sample_index(os_url):
    """Every document of the sample index, with the scroll API."""
    docs = []
    r = http("POST", f"{os_url}/{SAMPLE_INDEX}/_search?scroll=1m", {"size": 2000, "sort": ["_doc"]})
    while r["hits"]["hits"]:
        docs += [h["_source"] for h in r["hits"]["hits"]]
        r = http("POST", f"{os_url}/_search/scroll", {"scroll": "1m", "scroll_id": r["_scroll_id"]})
    return docs


# ---------------------------------------------------------------- reshape into entities and relationships

def slug(s):
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")


def geo(loc):
    return f"{float(loc['lat'])},{float(loc['lon'])}" if loc else ""


def reshape(docs):
    """{label: (kind, header, rows)} in load order."""
    airports = collections.defaultdict(collections.Counter)   # code -> Counter of (name, city, country, region, loc)
    carriers = {}
    flights, departs, arrives, operated = [], [], [], []
    routes = collections.defaultdict(list)                    # (origin, dest) -> [(price, km)]
    for d in docs:
        fid = d["FlightNum"]
        for side in ("Origin", "Dest"):
            airports[d[side + "AirportID"]][(d[side], d[side + "CityName"], d[side + "Country"], d[side + "Region"],
                                             geo(d.get(side + "Location")))] += 1
        cid = slug(d["Carrier"])
        carriers[cid] = d["Carrier"]
        flights.append([fid, fid, d["timestamp"], d["dayOfWeek"], round(d["AvgTicketPrice"], 2),
                        round(d["DistanceKilometers"], 1), round(d["FlightTimeMin"], 1), d["FlightDelayMin"],
                        str(d["FlightDelay"]).lower(), d["FlightDelayType"], str(d["Cancelled"]).lower(),
                        d["OriginWeather"], d["DestWeather"]])
        departs.append([f"{fid}_dep", fid, "Flight", d["OriginAirportID"], "Airport"])
        arrives.append([f"{fid}_arr", fid, "Flight", d["DestAirportID"], "Airport"])
        operated.append([f"{fid}_op", fid, "Flight", cid, "Carrier"])
        if d["OriginAirportID"] != d["DestAirportID"]:   # the sample has 602 flights from an airport to itself
            routes[(d["OriginAirportID"], d["DestAirportID"])].append((d["AvgTicketPrice"], d["DistanceKilometers"]))
    # a few airports appear with slightly different attributes; keep the most frequent variant
    airport_rows = [[code, *variants.most_common(1)[0][0]] for code, variants in sorted(airports.items())]
    route_rows = [[f"{o}_{t}", o, "Airport", t, "Airport", len(v), round(min(p for p, _ in v), 2),
                   round(sum(p for p, _ in v) / len(v), 2), round(v[0][1], 1)] for (o, t), v in sorted(routes.items())]
    edge = ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"]
    return {
        "Airport": ("vertex", ["id", "name", "city", "country", "region", "location"], airport_rows),
        "Carrier": ("vertex", ["id", "name"], sorted([k, v] for k, v in carriers.items())),
        "Flight": ("vertex", ["id", "flightNum", "timestamp", "dayOfWeek", "price", "distanceKm", "durationMin",
                              "delayMin", "delayed", "delayType", "cancelled", "originWeather", "destWeather"], flights),
        "DepartsFrom": ("edge", edge, departs),
        "ArrivesAt": ("edge", edge, arrives),
        "OperatedBy": ("edge", edge, operated),
        "Route": ("edge", edge + ["flights", "minPrice", "avgPrice", "distanceKm"], route_rows),
    }


def csv_chunks(header, rows, size):
    for i in range(0, len(rows), size):
        out = io.StringIO()
        w = csv.writer(out, quoting=csv.QUOTE_ALL, lineterminator="\n")
        w.writerow(header)
        w.writerows(rows[i:i + size])
        yield out.getvalue().encode()


def outcomes(resp):
    """(successes, failures, first failure) summed over a LoadResponse."""
    ok, bad, first = 0, 0, None
    def walk(o):
        nonlocal ok, bad, first
        if isinstance(o, dict):
            if isinstance(o.get("successes"), list): ok += len(o["successes"])
            if isinstance(o.get("failures"), list) and o["failures"]:
                bad += len(o["failures"]); first = first or o["failures"][0]
            for k, v in o.items():
                if k not in ("successes", "failures"): walk(v)
        elif isinstance(o, list):
            for v in o: walk(v)
    walk(resp)
    return ok, bad, first


# ---------------------------------------------------------------- load

def load(fuse, os_url, data, reset, chunk_rows):
    problems = 0
    def step(name, fn, tolerate=None):
        nonlocal problems
        try:
            r = fn()
            err = r.get("error") if isinstance(r, dict) else None
            print(f"  {'FAIL' if err else 'ok  '}  {name}" + (f": {str(err)[:200]}" if err else ""))
            problems += bool(err)
        except urllib.error.HTTPError as e:
            body = e.read()[:300].decode(errors="replace")
            if tolerate and tolerate in body:
                print(f"  ok    {name}: {tolerate}")
                return
            print(f"  FAIL  {name}: HTTP {e.code} {body[:200]}")
            problems += 1

    print(f"Init sequence against {fuse}")
    step("GET idgen/init", lambda: http("GET", f"{fuse}/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId"),
         tolerate="already exists")
    with open(ONTOLOGY) as f:
        onto = json.load(f)
    step("POST catalog/ontology (Flights)", lambda: http("POST", f"{fuse}/catalog/ontology", onto))
    if reset:  # after registering: drop needs the ontology to know which indices are its
        step("GET load/ontology/Flights/drop (reset)", lambda: http("GET", f"{fuse}/load/ontology/Flights/drop"))
    step("GET load/ontology/Flights/init", lambda: http("GET", f"{fuse}/load/ontology/Flights/init"))

    print("\nCSV load (directive=INSERT)")
    for label, (kind, header, rows) in data.items():
        qs = urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label})
        ok, bad, first = 0, 0, None
        try:
            for body in csv_chunks(header, rows, chunk_rows):
                resp = http("POST", f"{fuse}/load/ontology/Flights/csv/load?{qs}", body)
                c_ok, c_bad, c_first = outcomes(resp)
                if isinstance(resp, dict) and resp.get("error"):
                    c_bad, c_first = max(c_bad, 1), c_first or resp["error"]
                ok, bad, first = ok + c_ok, bad + c_bad, first or c_first
        except Exception as e:  # noqa: BLE001 - report and continue with the next label
            bad, first = bad + 1, f"{type(e).__name__}: {e}"
        print(f"  {'ok  ' if not bad else 'FAIL'}  {label:12} rows={len(rows):6}  successes={ok}  failures={bad}"
              + (f"  first: {json.dumps(first, default=str)[:300]}" if first else ""))
        problems += bad > 0

    print("\nStored documents (relationships are stored twice, as .in and .out)")
    http("POST", f"{os_url}/_refresh")
    for label, (kind, _, rows) in data.items():
        want = len(rows) * (2 if kind == "edge" else 1)
        try:
            got = http("GET", f"{os_url}/{label.lower()}/_count")["count"]
        except urllib.error.HTTPError as e:
            got = f"HTTP {e.code}"
        problems += got != want
        print(f"  {'ok  ' if got == want else 'FAIL'}  {label.lower():12} stored={got}  expected={want}")
    return problems


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="YANG-DB base URL")
    p.add_argument("--opensearch", default="http://localhost:9200", help="OpenSearch URL behind YANG-DB (counts)")
    p.add_argument("--from-index", metavar="OPENSEARCH_URL",
                   help=f"read the {SAMPLE_INDEX} index of this cluster instead of downloading the sample file")
    p.add_argument("--sample-url", default=SAMPLE_URL)
    p.add_argument("--sample-file", help="a local NDJSON copy of the sample instead of downloading it")
    p.add_argument("--reset", action="store_true", help="drop the Flights indices first (INSERT rejects existing ids)")
    p.add_argument("--chunk-rows", type=int, default=5000, help="rows per load request (bulk size limit, L5)")
    p.add_argument("--csv-dir", help="also write the reshaped CSV files here")
    a = p.parse_args(argv)

    docs = read_sample_index(a.from_index) if a.from_index else \
        read_sample_ndjson(a.sample_file) if a.sample_file else read_sample_file(a.sample_url)
    data = reshape(docs)
    print(f"Read {len(docs)} flight documents -> " +
          ", ".join(f"{label} {len(rows)}" for label, (_, _, rows) in data.items()))
    if a.csv_dir:
        os.makedirs(a.csv_dir, exist_ok=True)
        for label, (_, header, rows) in data.items():
            with open(os.path.join(a.csv_dir, f"{label}.csv"), "wb") as f:
                for part in csv_chunks(header, rows, len(rows) or 1):
                    f.write(part)
    problems = load(a.fuse, a.opensearch, data, a.reset, a.chunk_rows)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
