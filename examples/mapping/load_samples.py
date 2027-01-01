#!/usr/bin/env python3
"""Two small datasets for trying the mapping assistant on layouts the other examples don't have (ROADMAP F32).

  shop_customers, shop_products, shop_orders   normalized indices that point at each other by key; an order holds
                                               its customer's id and an array of product ids
  dyn_users, dyn_events                        written without a mapping: every string is text with a keyword
                                               sub-field, as OpenSearch's dynamic mapping makes it
  otel_logs, otel_service_map                  from the spans in otel_spans (load examples/otel/load_otel.py first):
                                               a log line for every third span, and the service map Data Prepper
                                               writes (service -> destination service), for a schema across indices

    python3 examples/mapping/load_samples.py [--opensearch http://localhost:9200] [--only shop|dynamic|traces]

Deterministic (seeded). Standard library only. Then ask the assistant, for example:
    tools/map_index.py suggest 'shop_*' --name Shop
"""
import argparse
import json
import random
import re
import sys
import urllib.error
import urllib.request

KW = {"type": "keyword"}


def whole_answer(path, resp):
    """Raises when a _search or _count answered 200 without all its shards or timed out (KNOWN_ISSUES Q116)."""
    if isinstance(resp, dict) and re.search(r"/_(search|count)\b", path):
        shards = resp.get("_shards") or {}
        missing = (shards.get("total") or 0) - (shards.get("successful") or 0)
        if missing > 0 or resp.get("timed_out"):
            raise RuntimeError(f"incomplete answer from {path}: {'timed out, ' if resp.get('timed_out') else ''}{max(missing, 0)} shards failed or are unavailable")
    return resp


def http(base, method, path, body=None, ndjson=False):
    data = body if isinstance(body, (bytes, type(None))) else json.dumps(body).encode()
    req = urllib.request.Request(base.rstrip("/") + path, data=data, method=method,
                                 headers={"Content-Type": "application/x-ndjson" if ndjson else "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return whole_answer(path, json.load(r))
    except urllib.error.HTTPError as e:
        if method == "DELETE" and e.code == 404:
            return None
        raise RuntimeError(f"{method} {path}: HTTP {e.code} {e.read().decode(errors='replace')[:300]}") from None


def shop():
    rnd = random.Random(7)
    countries, categories = ["IL", "US", "FR", "DE", "JP"], ["books", "toys", "food", "tools"]
    customers = [{"customerId": f"c{i}", "name": f"Customer {i}", "country": countries[i % 5]} for i in range(120)]
    products = [{"productId": f"p{i}", "title": f"Product {i}", "category": categories[i % 4], "price": round(5 + i * 1.5, 2)}
                for i in range(60)]
    orders = [{"orderId": f"o{i}", "customerId": f"c{rnd.randrange(120)}",
               "productIds": rnd.sample([f"p{j}" for j in range(60)], rnd.randint(1, 4)),
               "total": round(rnd.uniform(5, 200), 2), "placed": f"2026-11-{1 + i % 28:02d}"} for i in range(800)]
    return {
        "shop_customers": ({"customerId": KW, "name": KW, "country": KW}, customers, "customerId"),
        "shop_products": ({"productId": KW, "title": KW, "category": KW, "price": {"type": "double"}}, products, "productId"),
        "shop_orders": ({"orderId": KW, "customerId": KW, "productIds": KW, "total": {"type": "double"},
                         "placed": {"type": "date"}}, orders, "orderId"),
    }


def dynamic():
    rnd = random.Random(3)
    users = [{"userId": f"u{i}", "name": f"User {i}", "plan": ["free", "pro", "team"][i % 3]} for i in range(50)]
    events = [{"eventId": f"e{i}", "userId": f"u{rnd.randrange(50)}", "action": rnd.choice(["login", "view", "buy", "logout"]),
               "ts": f"2026-11-{1 + i % 28:02d}T10:00:00Z"} for i in range(500)]
    return {"dyn_users": (None, users, None), "dyn_events": (None, events, None)}   # no mapping: dynamic


def traces(base):
    """otel_logs and otel_service_map, derived from the spans already in otel_spans"""
    r = http(base, "POST", "/otel_spans/_search", {"size": 10000, "sort": ["spanId"],
                                                    "_source": ["spanId", "parentSpanId", "traceId", "serviceName", "name"]})
    spans = [h["_source"] for h in r["hits"]["hits"]]
    if not spans:
        raise RuntimeError("otel_spans is empty: load it first, python3 examples/otel/load_otel.py")
    rnd = random.Random(7)
    severity = ["INFO", "INFO", "WARN", "ERROR"]
    logs = [{"logId": f"log-{i}", "traceId": s["traceId"], "spanId": s["spanId"], "serviceName": s["serviceName"],
             "severityText": rnd.choice(severity), "body": f"{s['name']} handled"} for i, s in enumerate(spans) if i % 3 == 0]
    by_id = {s["spanId"]: s for s in spans}
    edges = {}
    for s in spans:
        parent = by_id.get(s.get("parentSpanId") or "")
        if parent and parent["serviceName"] != s["serviceName"]:
            key = (parent["serviceName"], s["serviceName"], s["name"])
            edges.setdefault(key, {"hashId": f"{len(edges):06d}", "serviceName": parent["serviceName"], "kind": "SPAN_KIND_CLIENT",
                                   "destination": {"domain": s["serviceName"], "resource": s["name"]},
                                   "target": {"domain": s["serviceName"], "resource": s["name"]},
                                   "traceGroupName": None})
    service_map = list(edges.values())
    obj = {"properties": {"domain": KW, "resource": KW}}
    return {
        "otel_logs": ({"logId": KW, "traceId": KW, "spanId": KW, "serviceName": KW, "severityText": KW, "body": {"type": "text"}},
                      logs, "logId"),
        "otel_service_map": ({"hashId": KW, "serviceName": KW, "kind": KW, "destination": obj, "target": obj,
                              "traceGroupName": KW}, service_map, "hashId"),
    }


def load(base, datasets):
    counts = {}
    for index, (mapping, docs, id_field) in datasets.items():
        http(base, "DELETE", "/" + index)
        if mapping:
            http(base, "PUT", "/" + index, {"mappings": {"properties": mapping}})
        lines = []
        for d in docs:
            action = {"_index": index}
            if id_field:
                action["_id"] = d[id_field]
            lines += [json.dumps({"index": action}), json.dumps(d)]
        r = http(base, "POST", "/_bulk?refresh=true", ("\n".join(lines) + "\n").encode(), ndjson=True)
        if r.get("errors"):
            raise RuntimeError(f"{index}: bulk errors: {json.dumps(r)[:300]}")
        counts[index] = len(docs)
    return counts


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--only", choices=["shop", "dynamic", "traces"])
    a = p.parse_args(argv)
    sets = {}
    if a.only in (None, "shop"):
        sets.update(shop())
    if a.only in (None, "dynamic"):
        sets.update(dynamic())
    if a.only == "traces":
        sets.update(traces(a.opensearch))
    for index, n in load(a.opensearch, sets).items():
        print(f"  {index}: {n} documents")
    return 0


if __name__ == "__main__":
    sys.exit(main())
