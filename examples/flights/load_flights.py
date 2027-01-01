#!/usr/bin/env python3
"""Load OpenSearch's sample flight data into YANG-DB as a graph (showcase S1), in one of two ways.

Reshaped (the default, ontology Flights): the sample has one document per flight, with both airports inline. The
script splits it into entity and relationship documents in YANG-DB's own layout and loads them through the
documented API. Only this layout has Route, a relationship computed from all the flights between two airports.

In place (--in-place, ontology FlightEvents, ROADMAP F21.5): nothing is reshaped or copied. The sample index is
queried as it is, through the FlightEvents index provider (examples/flights/event: Event, Derived and Field
mappings), with the same entity, relationship and property names as Flights. If the index is missing it is created
the way Dashboards' "Add sample data" creates it (same name, same field types); if you clicked "Add sample data", it
is already there and only the ontology is registered.

    Airport  (156)    id = airport code, e.g. SYD; name, city, country, region, location
    Carrier  (4)      id = the carrier name, e.g. Logstash Airways; name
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
        python3 load_flights.py --in-place [--reset]
Python 3 standard library only.
"""
import argparse, collections, csv, gzip, io, json, os, re, sys, tempfile, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ONTOLOGY = os.path.join(HERE, "ontology", "Flights.json")
EVENT_ONTOLOGY = os.path.join(HERE, "event", "FlightEvents.json")
EVENT_PROVIDER = os.path.join(HERE, "event", "FlightEvents-indexProvider.json")
SAMPLE_URL = ("https://raw.githubusercontent.com/opensearch-project/OpenSearch-Dashboards/2.19.0/"
              "src/plugins/home/server/services/sample_data/data_sets/flights/flights.json.gz")
SAMPLE_INDEX = "opensearch_dashboards_sample_data_flights"
# the sample index's field types, as OpenSearch Dashboards 2.19 creates them (flights/field_mappings.ts)
SAMPLE_MAPPING = {"properties": dict(
    {f: {"type": "keyword"} for f in ["Carrier", "FlightNum", "Origin", "OriginAirportID", "OriginCityName", "OriginRegion",
                                      "OriginCountry", "Dest", "DestAirportID", "DestCityName", "DestRegion", "DestCountry",
                                      "OriginWeather", "DestWeather", "FlightDelayType", "FlightTimeHour"]},
    timestamp={"type": "date"}, dayOfWeek={"type": "integer"}, OriginLocation={"type": "geo_point"},
    DestLocation={"type": "geo_point"}, AvgTicketPrice={"type": "float"}, Cancelled={"type": "boolean"},
    DistanceMiles={"type": "float"}, DistanceKilometers={"type": "float"}, FlightDelayMin={"type": "integer"},
    FlightDelay={"type": "boolean"}, FlightTimeMin={"type": "float"})}


def whole_answer(url, resp):
    """Raises when a _search or _count answered 200 without all its shards or timed out: its numbers would be too low, and a test or
    example that used them as the expected value would be wrong (KNOWN_ISSUES Q116; the same as in docker/e2e/load_tutorial.py)."""
    if not isinstance(resp, dict) or not re.search(r"/_(search|count)\b", url):
        return resp
    shards = resp.get("_shards") or {}
    missing = (shards.get("total") or 0) - (shards.get("successful") or 0)
    if missing > 0 or resp.get("timed_out"):
        why = "; ".join(f"{f.get('index')}: {(f.get('reason') or {}).get('type')}" for f in (shards.get("failures") or [])[:3])
        raise RuntimeError(f"incomplete answer from {url.split('?')[0]}: {'timed out, ' if resp.get('timed_out') else ''}{max(missing, 0)} shards failed or are unavailable" + (f" ({why})" if why else ""))
    return resp


def http(method, url, body=None, timeout=600):
    """JSON request. `Accept: application/json` is required: without it the API renders Java toString() (A1)."""
    data = body if isinstance(body, bytes) else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    return whole_answer(url, json.loads(raw)) if raw else None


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
        cid = d["Carrier"]   # the same id the in-place mapping reads from the Carrier field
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

def load(fuse, os_url, data, reset, chunk_rows, ontology_file=ONTOLOGY):
    """registers the ontology of ontology_file (Flights by default; examples/fraud loads its own through here),
    initialises its indices, loads `data` ({label: (kind, header, rows)}) through the CSV loader and compares the
    stored document counts with the rows. Returns the number of problems."""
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
    with open(ontology_file) as f:
        onto = json.load(f)
    name = onto["ont"]
    step(f"POST catalog/ontology ({name})", lambda: http("POST", f"{fuse}/catalog/ontology", onto))
    if reset:  # after registering: drop needs the ontology to know which indices are its
        step(f"GET load/ontology/{name}/drop (reset)", lambda: http("GET", f"{fuse}/load/ontology/{name}/drop"))
    step(f"GET load/ontology/{name}/init", lambda: http("GET", f"{fuse}/load/ontology/{name}/init"))

    print("\nCSV load (directive=INSERT)")
    for label, (kind, header, rows) in data.items():
        qs = urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label})
        ok, bad, first = 0, 0, None
        try:
            for body in csv_chunks(header, rows, chunk_rows):
                resp = http("POST", f"{fuse}/load/ontology/{name}/csv/load?{qs}", body)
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
        except RuntimeError as e:   # a partial answer (Q116): a FAIL row, not a traceback
            got = f"incomplete: {e}"
        problems += got != want
        print(f"  {'ok  ' if got == want else 'FAIL'}  {label.lower():12} stored={got}  expected={want}")
    return problems


def exists(url):
    try:
        http("HEAD", url)
        return True
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        return False


def load_in_place(fuse, os_url, docs, reset):
    """The sample index as it is, plus the FlightEvents ontology and index provider. Returns the number of problems."""
    problems = 0
    present = exists(f"{os_url}/{SAMPLE_INDEX}")
    if present and reset:
        http("DELETE", f"{os_url}/{SAMPLE_INDEX}")
        present = False
    print(f"In place against {fuse}")
    if present:
        print(f"  ok    {SAMPLE_INDEX} exists; using it as it is (--reset to index the sample again)")
    else:
        http("PUT", f"{os_url}/{SAMPLE_INDEX}", {"mappings": SAMPLE_MAPPING})
        for i in range(0, len(docs), 5000):
            bulk = "".join(json.dumps({"index": {"_index": SAMPLE_INDEX}}) + "\n" + json.dumps(d) + "\n" for d in docs[i:i + 5000])
            req = urllib.request.Request(f"{os_url}/_bulk", data=bulk.encode(), method="POST",
                                         headers={"Content-Type": "application/x-ndjson", "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=600) as r:
                problems += sum(1 for item in json.loads(r.read())["items"] if item["index"].get("error"))
        http("POST", f"{os_url}/{SAMPLE_INDEX}/_refresh")
        print(f"  {'ok  ' if not problems else 'FAIL'}  indexed {len(docs) - problems} flights into {SAMPLE_INDEX}, unchanged")
    for name, path, body in [("POST catalog/ontology (FlightEvents)", "/catalog/ontology", json.load(open(EVENT_ONTOLOGY))),
                             ("POST catalog/indexProvider (FlightEvents)", "/catalog/indexProvider", json.load(open(EVENT_PROVIDER)))]:
        http("POST", fuse + path, body)
        print(f"  ok    {name}")
    http("GET", f"{fuse}/load/ontology/FlightEvents/init")
    print("  ok    GET load/ontology/FlightEvents/init (creates nothing: the index is the sample's)")
    count = http("GET", f"{os_url}/{SAMPLE_INDEX}/_count")["count"]
    print(f"  ok    {count} flights in {SAMPLE_INDEX}")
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
    p.add_argument("--in-place", action="store_true",
                   help=f"query the sample index as it is ({SAMPLE_INDEX}, ontology FlightEvents) instead of reshaping it")
    a = p.parse_args(argv)

    if a.in_place:
        docs = []
        present = not a.reset and exists(f"{a.opensearch}/{SAMPLE_INDEX}")
        if not present:
            docs = read_sample_ndjson(a.sample_file) if a.sample_file else read_sample_file(a.sample_url)
        try:
            problems = load_in_place(a.fuse, a.opensearch, docs, a.reset)
        except Exception as e:  # noqa: BLE001
            print(f"  FAIL  {type(e).__name__}: {str(e)[:300]}")
            problems = 1
        print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
        return 1 if problems else 0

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
