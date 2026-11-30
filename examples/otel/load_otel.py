#!/usr/bin/env python3
"""Load the OpenTelemetry trace sample into OpenSearch, as it is, and register it with YANG-DB as a graph (showcase S2).

The spans are indexed unchanged, in the format Data Prepper writes for OpenSearch trace analytics. Nothing is
reshaped: the OtelTraces index provider maps the span index onto a graph (ROADMAP F21):

    (Span)-[ChildOf]->(Span)     a span and its parent, by parentSpanId   (Span: one per document, keyed by spanId)
    (Span)-[Of]->(Service)       Service is derived from serviceName      (no documents of its own)
    (Span)-[In]->(Trace)         Trace is derived from traceId            (no documents of its own)

Steps: create the otel_spans index and bulk-load the sample, then
    POST /fuse/catalog/ontology        OtelTraces.json
    POST /fuse/catalog/indexProvider   OtelTraces-indexProvider.json
    GET  /fuse/load/ontology/OtelTraces/init     (creates nothing: the index is yours)

Usage:  python3 examples/otel/load_otel.py [--fuse http://localhost:8888/fuse] [--opensearch http://localhost:9200] [--reset]
Needs YANG-DB 0.12 or later. Python 3 standard library only.
"""
import argparse, gzip, json, os, sys, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
SAMPLE = os.path.join(HERE, "otel-spans-sample.ndjson.gz")
INDEX = "otel_spans"
KEYWORD = ["spanId", "traceId", "parentSpanId", "serviceName", "name", "kind", "traceGroup"]


def http(method, url, body=None, timeout=600, ndjson=False):
    data = body if isinstance(body, bytes) else (json.dumps(body).encode() if body is not None else None)
    headers = {"Content-Type": "application/x-ndjson" if ndjson else "application/json", "Accept": "application/json"}
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    return json.loads(raw) if raw else None


def load(fuse, os_url, sample=SAMPLE, reset=False):
    """Index the spans and register the graph. Returns the number of problems."""
    docs = [json.loads(line) for line in gzip.open(sample, "rt") if line.strip()]
    print(f"{len(docs)} spans of {len({d['traceId'] for d in docs})} traces from {os.path.basename(sample)}")
    problems = 0
    try:
        exists = True
        try:
            http("HEAD", f"{os_url}/{INDEX}")
        except urllib.error.HTTPError:
            exists = False
        if exists and reset:
            http("DELETE", f"{os_url}/{INDEX}")
            exists = False
        if exists:
            print(f"  ok    {INDEX} exists; keeping it (--reset to load it again)")
        else:
            # the fields the graph uses, typed as trace analytics types them; everything else stays in _source only
            mapping = {"dynamic": False, "properties": dict({f: {"type": "keyword"} for f in KEYWORD},
                                                             durationInNanos={"type": "long"}, startTime={"type": "date_nanos"},
                                                             endTime={"type": "date_nanos"})}
            http("PUT", f"{os_url}/{INDEX}", {"mappings": mapping})
            bulk = "".join(json.dumps({"index": {"_index": INDEX}}) + "\n" + json.dumps(d) + "\n" for d in docs)
            r = http("POST", f"{os_url}/_bulk?refresh=true", bulk.encode(), ndjson=True)
            bad = sum(1 for item in r["items"] if item["index"].get("error"))
            print(f"  {'ok  ' if not bad else 'FAIL'}  indexed {len(docs) - bad} spans into {INDEX}" + (f", {bad} failed" if bad else ""))
            problems += bad > 0
        for name, path, body in [
            ("POST catalog/ontology (OtelTraces)", "/catalog/ontology", json.load(open(os.path.join(HERE, "OtelTraces.json")))),
            ("POST catalog/indexProvider (OtelTraces)", "/catalog/indexProvider", json.load(open(os.path.join(HERE, "OtelTraces-indexProvider.json")))),
        ]:
            http("POST", fuse + path, body)
            print(f"  ok    {name}")
        http("GET", f"{fuse}/load/ontology/OtelTraces/init")
        print("  ok    GET load/ontology/OtelTraces/init")
        try:   # projection writes into the engine's projection index, whose template the assembly ontology creates
            http("GET", f"{os_url}/_template/projection")
        except urllib.error.HTTPError:
            print("  note  no projection index template: for cursorType=projection, initialise the Dragons ontology once\n"
                  "        (python3 docker/e2e/load_tutorial.py, or GET /fuse/load/ontology/Dragons/init)")
    except Exception as e:  # noqa: BLE001
        print(f"  FAIL  {type(e).__name__}: {str(e)[:300]}")
        problems += 1
    return problems


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="YANG-DB base URL")
    p.add_argument("--opensearch", default="http://localhost:9200", help="OpenSearch URL")
    p.add_argument("--sample", default=SAMPLE, help="spans, one JSON document per line (gzip)")
    p.add_argument("--reset", action="store_true", help=f"delete and load {INDEX} again")
    a = p.parse_args(argv)
    problems = load(a.fuse, a.opensearch, a.sample, a.reset)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
