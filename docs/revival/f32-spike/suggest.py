#!/usr/bin/env python3
"""F32.0 spike: suggest a YANG-DB ontology and index provider for existing OpenSearch indices.

Reads only what OpenSearch can tell: mappings, document counts and aggregations (cardinality, terms, sub-aggregations)
over the indices. No documents leave the cluster except a few sampled values per field.

    python3 suggest.py --opensearch http://127.0.0.1:19201 otel_spans
    python3 suggest.py --opensearch http://127.0.0.1:19201 opensearch_dashboards_sample_data_flights
    python3 suggest.py --opensearch http://127.0.0.1:19201 person dragon horse guild kingdom own know 'idx_fire_*' ...

Prints the suggestion as JSON: entities and relationships, each with the evidence (confidence and reason).
Python 3 standard library only.
"""
import argparse, collections, json, re, sys, urllib.parse, urllib.request

ID_SUFFIX = re.compile(r"(?:_?id|ID|Id|Key|key|Num)$")
NAME_SUFFIX = re.compile(r"(?:Name|_name)$")
LABEL_FIELDS = {"name", "title", "label", "description", "message", "body"}
SAMPLE = 200          # distinct values sampled per field for link tests
FD_BUCKETS = 100      # key values checked for functional dependencies


def http(os_url, method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(os_url + path, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read())


# ---------------------------------------------------------------- evidence

def resolve(os_url, patterns):
    names = []
    for p in patterns:
        r = http(os_url, "GET", f"/_resolve/index/{urllib.parse.quote(p, safe='*,')}")
        names += [i["name"] for i in r.get("indices", []) if not i["name"].startswith(".")]
    return sorted(set(names))


def fields_of(props, prefix="", nested_in=None):
    """{path: (type, nested parent path or None)} for a mapping's properties"""
    out = {}
    for k, d in props.items():
        path = prefix + k
        if "properties" in d:
            if d.get("type") == "nested":
                out[path] = ("nested", nested_in)
                out.update(fields_of(d["properties"], path + ".", path))
            else:
                out.update(fields_of(d["properties"], path + ".", nested_in))
        else:
            out[path] = (d.get("type", "object"), nested_in)
    return out


def index_evidence(os_url, index):
    mapping = http(os_url, "GET", f"/{index}/_mapping")[index]["mappings"]
    fields = fields_of(mapping.get("properties", {}))
    docs = http(os_url, "GET", f"/{index}/_count")["count"]
    stats = {}
    agg_fields = [f for f, (t, nest) in fields.items() if t in ("keyword", "long", "integer", "short", "boolean", "date") and nest is None]
    if docs and agg_fields:
        aggs = {}
        for i, f in enumerate(agg_fields):
            aggs[f"c{i}"] = {"cardinality": {"field": f, "precision_threshold": 40000}}
            aggs[f"n{i}"] = {"value_count": {"field": f}}
        r = http(os_url, "POST", f"/{index}/_search", {"size": 0, "aggs": aggs})["aggregations"]
        for i, f in enumerate(agg_fields):
            stats[f] = {"card": r[f"c{i}"]["value"], "count": r[f"n{i}"]["value"]}
    return {"index": index, "docs": docs, "fields": fields, "stats": stats}


def top_values(os_url, index, field, size=SAMPLE):
    r = http(os_url, "POST", f"/{index}/_search", {"size": 0, "aggs": {"v": {"terms": {"field": field, "size": size}}}})
    return [b["key"] for b in r["aggregations"]["v"]["buckets"] if b["key"] not in ("", None)]


def coverage(os_url, values, index, field):
    """the share of the sampled values found in index.field"""
    if not values:
        return 0.0
    r = http(os_url, "POST", f"/{index}/_search", {"size": 0, "query": {"terms": {field: values}},
                                                   "aggs": {"m": {"cardinality": {"field": field, "precision_threshold": 40000}}}})
    return min(1.0, r["aggregations"]["m"]["value"] / len(values))


def dependents(os_url, ev, key, candidates):
    """fields with one value per value of key (allowing 2% noisy buckets): the key's entity's properties"""
    if not candidates:
        return []
    aggs = {f"d{i}": {"cardinality": {"field": c}} for i, c in enumerate(candidates)}
    r = http(os_url, "POST", f"/{ev['index']}/_search",
             {"size": 0, "aggs": {"k": {"terms": {"field": key, "size": FD_BUCKETS}, "aggs": aggs}}})
    buckets = r["aggregations"]["k"]["buckets"]
    out = []
    for i, c in enumerate(candidates):
        if not buckets:
            continue
        ok = sum(1 for b in buckets if b[f"d{i}"]["value"] <= 1) / len(buckets)
        if ok >= 0.98:
            out.append(c)
    return out


# ---------------------------------------------------------------- naming

def tokens(field):
    return [t for t in re.findall(r"[A-Z]+(?![a-z])|[A-Z]?[a-z]+|\d+", field.split(".")[-1])]


def pascal(ts):
    return "".join(t[:1].upper() + t[1:] for t in ts)


def entity_name_from_index(index):
    base = re.sub(r"^(opensearch_dashboards_sample_data_|otel_|otel-v1-apm-|logs?-|idx_)", "", index)
    base = re.sub(r"[-_]?\d+$", "", base)
    word = re.split(r"[-_]", base)[-1]
    word = word[:-1] if word.endswith("s") and not word.endswith("ss") else word
    return word[:1].upper() + word[1:]


def stem(field):
    """the field's name without an id / name suffix: OriginAirportID -> [Origin, Airport], serviceName -> [service]"""
    ts = tokens(field)
    while len(ts) > 1 and ts[-1].lower() in ("id", "key", "name", "num"):
        ts = ts[:-1]
    return ts


def common_suffix(lists):
    out = []
    for parts in zip(*[reversed(l) for l in lists]):
        if len({p.lower() for p in parts}) == 1:
            out.insert(0, parts[0])
        else:
            break
    return out


# ---------------------------------------------------------------- suggestion

def suggest(os_url, patterns):
    indices = resolve(os_url, patterns)
    evs = {i: index_evidence(os_url, i) for i in indices}
    entities, relations, notes = [], [], []

    # 1. YANG-DB's own layout: relationship indices (entityA / entityB / direction) and entity indices (type / id),
    #    with time-partitioned groups (same fields, a numeric suffix)
    groups = collections.defaultdict(list)
    for i, ev in evs.items():
        m = re.match(r"^(.*?)[-_](\d+)$", i)
        key = (m.group(1), tuple(sorted(ev["fields"]))) if m else (i, None)
        groups[key].append(i)
    native = set()
    for (base, sig), members in groups.items():
        ev = evs[members[0]]
        f = ev["fields"]
        is_rel = all(k in f for k in ("entityA.id", "entityB.id", "direction", "type"))
        is_ent = not is_rel and f.get("type", ("",))[0] == "keyword" and "id" in f
        if not (is_rel or is_ent):
            continue
        native.update(members)
        nonempty = [m for m in members if evs[m]["docs"]]
        if not nonempty:
            notes.append(f"{base}: {len(members)} empty indices, layout not decidable")
            continue
        types = sorted({v for m in nonempty for v in top_values(os_url, m, "type", 50)})
        partition = {"partition": "static", "values": members}
        if sig is not None and len(members) > 1:
            dates = [k for k, (t, n) in f.items() if t == "date" and not k.startswith("entity")]
            partition = {"partition": "time", "values": sorted(members, key=lambda x: int(re.search(r"(\d+)$", x).group(1))),
                         "partition.field": dates[0] if dates else None}
        if is_rel:
            for t in types:
                pairs = set()
                for m in nonempty:
                    r = http(os_url, "POST", f"/{m}/_search", {"size": 0, "query": {"bool": {"filter": [
                        {"term": {"type": t}}, {"term": {"direction": "out"}}]}},
                        "aggs": {"a": {"terms": {"field": "entityA.type", "size": 20},
                                       "aggs": {"b": {"terms": {"field": "entityB.type", "size": 20}}}}}})
                    pairs |= {(a["key"], b["key"]) for a in r["aggregations"]["a"]["buckets"] for b in a["b"]["buckets"]}
                red = sorted({k.split(".", 1)[1] for k in f if k.startswith(("entityA.", "entityB.")) and k.split(".", 1)[1] not in ("id", "type")})
                props = sorted(k for k in f if "." not in k and k not in ("id", "type", "direction", "entityA", "entityB"))
                relations.append({"type": t, "kind": "native", "pairs": sorted(pairs), **partition, "redundant": red,
                                  "properties": props, "symmetric": all(a == b for a, b in pairs) and bool(pairs),
                                  "confidence": "high", "reason": "documents with entityA / entityB / direction: YANG-DB's relationship layout"})
        else:
            for t in types:
                nested = [k for k, (ty, n) in f.items() if ty == "nested"]
                props = sorted(k for k, (ty, n) in f.items() if n is None and ty != "nested" and k not in ("id", "type"))
                entities.append({"type": t, "kind": "native", **partition, "idField": "id", "properties": props,
                                 "confidence": "high", "reason": "documents with a type and an id: YANG-DB's entity layout"})
                for n in nested:
                    if f.get(n + ".type") and f.get(n + ".id"):
                        nt = n.split(".")[-1]   # the nested field's name (Profession); its type field could confirm it
                        entities.append({"type": nt, "kind": "nested", "nestedIn": t, "field": n,
                                         "properties": sorted(k[len(n) + 1:] for k in f if k.startswith(n + ".") and k[len(n) + 1:] not in ("id", "type")),
                                         "confidence": "high", "reason": f"a nested field of {t} with its own type and id"})
                        relations.append({"type": "Has" + nt, "kind": "nested", "pairs": [(t, nt)], "field": n,
                                          "confidence": "medium", "reason": "an entity nested in another: the relationship's name is a guess"})

    # 2. other indices: one entity per document (Event), keys, links and derived entities
    docents = {}
    for i, ev in evs.items():
        if i in native or not ev["docs"]:
            continue
        st = ev["stats"]
        keyword = [k for k, (t, n) in ev["fields"].items() if t == "keyword" and n is None]
        unique = [k for k in keyword if st.get(k) and st[k]["count"] == ev["docs"] and st[k]["card"] >= 0.98 * ev["docs"]]
        unique.sort(key=lambda k: (not ID_SUFFIX.search(k), len(k)))
        id_field = unique[0] if unique else None
        name = entity_name_from_index(i)
        docents[i] = {"type": name, "kind": "Event", "index": i, "idField": id_field or "_id",
                      "confidence": "high" if id_field else "medium",
                      "reason": f"{id_field} is unique in every document" if id_field else "no unique keyword field: the document _id is the id"}
    # links: a field whose values are another document entity's ids
    for i, ent in docents.items():
        ev = evs[i]
        st = ev["stats"]
        keys = [k for k, (t, n) in ev["fields"].items() if t == "keyword" and n is None and k != ent["idField"]
                and st.get(k) and 1 < st[k]["card"] <= 0.5 * ev["docs"] or (t == "keyword" and n is None and k != ent["idField"]
                and st.get(k) and ID_SUFFIX.search(k) and st[k]["card"] > 1)]
        ent["_keys"] = keys
        ent["links"] = []
        for k in list(keys):
            vals = top_values(os_url, i, k)
            for j, target in docents.items():
                if target["idField"] == "_id":
                    continue
                cov = coverage(os_url, vals, j, target["idField"])
                if cov >= 0.8:
                    ent["links"].append({"field": k, "target": target["type"], "coverage": round(cov, 2)})
                    keys.remove(k)
                    break
    # derived entities: key fields that look like references, with the fields they determine
    derived = []   # {fields: [(index, key)], deps: {(index,key): [fields]}}
    for i, ent in docents.items():
        ev = evs[i]
        keys = ent["_keys"]
        dep_of = {}
        for k in keys:
            others = [o for o in keys if o != k]
            dep_of[k] = dependents(os_url, ev, k, others)
        ranked = sorted(keys, key=lambda k: (not ID_SUFFIX.search(k), not NAME_SUFFIX.search(k), -len(dep_of[k]), k))
        taken = set()
        for k in ranked:
            if k in taken:
                continue
            if k.split(".")[-1].lower() in LABEL_FIELDS:
                continue
            strong = ID_SUFFIX.search(k) or NAME_SUFFIX.search(k) or dep_of[k]
            deps = [d for d in dep_of[k] if d not in taken and not (ID_SUFFIX.search(d) and d not in dep_of[k])]
            # a dependent that also determines the key is the same thing under another name (Origin <-> OriginAirportID)
            taken.add(k)
            taken.update(deps)
            derived.append({"index": i, "field": k, "deps": deps, "values": set(top_values(os_url, i, k)),
                            "confidence": "high" if (ID_SUFFIX.search(k) or NAME_SUFFIX.search(k)) else ("medium" if deps else "low"),
                            "strong": bool(strong)})
    # one entity for fields with the same values (OriginAirportID and DestAirportID; serviceName in two indices)
    merged = []
    for d in derived:
        for m in merged:
            if any(len(d["values"] & o["values"]) >= 0.5 * min(len(d["values"]), len(o["values"])) for o in m) and \
                    all(o["confidence"] != "low" for o in m) and d["confidence"] != "low":
                m.append(d)
                break
        else:
            merged.append([d])
    for m in merged:
        ts = common_suffix([stem(d["field"]) for d in m]) or stem(m[0]["field"])
        name = pascal(ts)
        conf = min((d["confidence"] for d in m), key=["high", "medium", "low"].index)
        props = collections.OrderedDict()
        for d in m:
            pre = stem(d["field"])[:len(stem(d["field"])) - len(ts)]
            for dep in d["deps"]:
                dt = tokens(dep)
                dt = dt[len(pre):] if [t.lower() for t in dt[:len(pre)]] == [t.lower() for t in pre] else dt
                props.setdefault(pascal(dt)[:1].lower() + pascal(dt)[1:] if dt else "name", []).append(dep)
        e = {"type": name, "kind": "Derived" if conf != "low" else "Derived?", "from": [f"{d['index']}.{d['field']}" for d in m],
             "properties": dict(props), "confidence": conf,
             "reason": ("named like a reference" if conf == "high" else "determines other fields" if conf == "medium" else
                        "repeating values, but nothing says it is a thing of its own: a property, unless you know better")}
        entities.append(e)
        for d in m:
            src = docents[d["index"]]
            pre = stem(d["field"])[:len(stem(d["field"])) - len(ts)]
            relations.append({"type": pascal(pre + ts) if pre else name, "kind": "Field", "pairs": [(src["type"], name)],
                              "index": d["index"], "targetIdField": d["field"],
                              "redundant": {p: next((x for x in fs if x in d["deps"]), None) for p, fs in props.items()},
                              "confidence": conf, "reason": e["reason"]})
    for i, ent in docents.items():
        for l in ent.pop("links"):
            relations.append({"type": pascal(stem(l["field"])), "kind": "Field", "pairs": [(ent["type"], l["target"])],
                              "index": i, "targetIdField": l["field"], "confidence": "high" if l["coverage"] >= 0.95 else "medium",
                              "reason": f"{l['coverage']:.0%} of its sampled values are {l['target']} ids"})
        ent.pop("_keys")
        entities.append(ent)
    return {"indices": indices, "entities": entities, "relations": relations, "notes": notes}


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("indices", nargs="+", help="index names or patterns")
    a = p.parse_args(argv)
    json.dump(suggest(a.opensearch, a.indices), sys.stdout, indent=1, default=list)
    print()


if __name__ == "__main__":
    main()
