#!/usr/bin/env python3
"""Map existing OpenSearch indices as a graph with YANG-DB's mapping assistant (ROADMAP F32).

    suggest   INDEX...      ask the engine for an ontology and index provider; writes them to edit
    validate  NAME          check the pair against the data; prints findings and recommendations
    register  NAME          check, then register and initialise it
    queries   NAME          run a first query per relationship and entity type, with their row counts
    plugins                 the installed rules, namers, checks and recommenders

A typical session:

    tools/map_index.py suggest 'otel-v1-apm-span-*' 'logs-*' --name Traces
    tools/map_index.py suggest 'otel-v1-apm-span-*' 'logs-*' --name Traces \\
        --choose property:Span.kind=entity --rename Span=Operation
    tools/map_index.py validate Traces --apply     # apply the recommended patches to the index provider
    tools/map_index.py register Traces
    tools/map_index.py queries Traces

The pair is written to NAME.json and NAME-indexProvider.json (and the whole answer, with the evidence, to
NAME-suggestion.json) in --dir. Edit them freely between the steps. Standard library only; the engine is
--engine or $YANGDB_URL (default http://localhost:8888/fuse). Spec: docs/spec/mapping/SPEC.md.
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

DEFAULT_ENGINE = os.environ.get("YANGDB_URL", "http://localhost:8888/fuse")
PATCH_KEYS = {"idField", "targetIdField", "props", "fields"}   # recommendation changes that patch the provider


class EngineError(Exception):
    def __init__(self, status, body):
        super().__init__(f"HTTP {status}")
        self.status, self.body = status, body


def call(engine, method, path, body=None, params=None, timeout=600):
    url = engine.rstrip("/") + path + ("?" + urllib.parse.urlencode(params) if params else "")
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        text = e.read().decode(errors="replace")
        try:
            raise EngineError(e.code, json.loads(text)) from None
        except ValueError:
            raise EngineError(e.code, text) from None


def error_text(body):
    if isinstance(body, dict):
        d = body.get("data", body)
        if isinstance(d, dict):
            return d.get("errorDescription") or d.get("message") or json.dumps(d)[:300]
    return str(body)[:300]


def files(directory, name):
    return (os.path.join(directory, f"{name}.json"), os.path.join(directory, f"{name}-indexProvider.json"),
            os.path.join(directory, f"{name}-suggestion.json"))


def load_pair(directory, name):
    ont, prov, _ = files(directory, name)
    for f in (ont, prov):
        if not os.path.exists(f):
            sys.exit(f"{f} not found: run `suggest ... --name {name}` first, or give --dir")
    with open(ont) as a, open(prov) as b:
        return json.load(a), json.load(b)


def write_json(path, value):
    with open(path, "w") as f:
        json.dump(value, f, indent=2)
        f.write("\n")


def pairs(arguments, what):
    out = {}
    for a in arguments or []:
        if "=" not in a:
            sys.exit(f"--{what} takes KEY=VALUE, not {a!r}")
        k, v = a.split("=", 1)
        out[k.strip()] = v.strip()
    return out


# ---------------------------------------------------------------- printing

def print_suggestion(s):
    p = s["indexProvider"]
    print(f"Indices: {', '.join(s['indices'])}")
    conf = {e["element"]: e for e in s.get("evidence", [])}
    print("\nEntities")
    seen = set()
    for e in p["entities"]:
        if e["type"] in seen:   # a nested entity is listed under its parent too
            continue
        seen.add(e["type"])
        how = e.get("mapping") or e.get("partition")
        key = f" by {e['idField']}" if e.get("idField") else ""
        where = ", ".join(e.get("props", {}).get("values", [])) or "(derived from field values)"
        ev = conf.get("entity:" + e["type"], {})
        print(f"  {e['type']:<18} {how:<8}{key:<18} {where}  {ev.get('confidence', ''):<6} {ev.get('reason', '')[:70]}")
    ends = {r["rType"]: r["ePairs"] for r in s["ontology"].get("relationshipTypes", [])}
    print("\nRelationships")
    for r in p["relations"]:
        pr = ", ".join(f"{x['eTypeA']}->{x['eTypeB']}" for x in ends.get(r["type"], []))
        by = f" by {r['targetIdField']}" if r.get("targetIdField") else ""
        ev = conf.get("relation:" + r["type"], {})
        print(f"  {r['type']:<18} {pr:<28}{by:<24} {ev.get('confidence', ''):<6} {ev.get('reason', '')[:60]}")
    if s.get("alternatives"):
        print("\nChoices (change one with --choose ELEMENT=OPTION)")
        for a in s["alternatives"]:
            others = [o["id"] for o in a["options"] if o["id"] != a["chosen"]]
            print(f"  {a['question']}  now: {a['chosen']}   --choose '{a['element']}={'|'.join(others)}'")
    for n in s.get("notes", []):
        print(f"  note: {n}")


def print_report(v, verbose=False):
    status = "OK" if v["ok"] else "ERRORS"
    print(f"{status}: {v['errors']} errors, {v['warnings']} warnings, {v['infos']} info ({', '.join(v['checks'])})")
    for sev in ("ERROR", "WARNING") + (("INFO",) if verbose else ()):
        for f in v["findings"]:
            if f["severity"] == sev:
                print(f"  {sev:<7} {f['check']:<14} {f['element']}: {f['message']}")
    recs = v.get("recommendations", [])
    if recs:
        print("\nRecommendations")
        for r in recs:
            mark = " [patch]" if is_patch(r) else " [template]" if isinstance(r.get("change"), dict) and "mappings" in r["change"] else ""
            print(f"  {r['kind']:<8} {r['element']}: {r['advice']}{mark}")


def is_patch(r):
    c = r.get("change")
    return isinstance(c, dict) and c and set(c) <= PATCH_KEYS and r["element"].split(":")[0] in ("entity", "relation")


def apply_patches(provider, recommendations):
    """applies the recommendations whose change patches an index provider element; returns what was applied"""
    applied = []
    for r in recommendations:
        if not is_patch(r):
            continue
        kind, name = r["element"].split(":", 1)
        items = provider["entities"] if kind == "entity" else provider["relations"]
        target = next((x for x in items if x["type"] == name), None)
        if target is None:
            continue
        for k, v in r["change"].items():
            if isinstance(v, dict) and isinstance(target.get(k), dict):
                target[k].update(v)
            else:
                target[k] = v
        applied.append(r)
    return applied


# ---------------------------------------------------------------- commands

def cmd_suggest(a):
    body = {"indices": a.indices, "choices": pairs(a.choose, "choose"), "renames": pairs(a.rename, "rename")}
    if a.name:
        body["ontology"] = a.name
    s = call(a.engine, "POST", "/mapping/suggest", body)["data"]
    name = s["ontology"]["ont"]
    ont, prov, sug = files(a.dir, name)
    if not a.force and os.path.exists(prov) and not (a.choose or a.rename):
        sys.exit(f"{prov} exists: --force to overwrite it (or --choose / --rename to redo the suggestion)")
    write_json(ont, s["ontology"])
    write_json(prov, s["indexProvider"])
    write_json(sug, dict(s, request=body))
    print_suggestion(s)
    print(f"\nWrote {ont}, {prov} and {sug}.\nNext: edit them if you like, then `{os.path.basename(sys.argv[0])} validate {name}`.")
    return 0


def cmd_validate(a):
    if a.registered:
        body = {"registered": a.name}
    else:
        o, p = load_pair(a.dir, a.name)
        body = {"ontology": o, "indexProvider": p}
    v = call(a.engine, "POST", "/mapping/validate", body)["data"]
    print_report(v, a.verbose)
    if a.apply and not a.registered:
        _, prov, _ = files(a.dir, a.name)
        applied = apply_patches(body["indexProvider"], v.get("recommendations", []))
        if applied:
            write_json(prov, body["indexProvider"])
            print(f"\nApplied {len(applied)} patch(es) to {prov}: " + "; ".join(f"{r['element']} {r['change']}" for r in applied))
            print("Validate again to check the result.")
        else:
            print("\nNo recommendation patches the index provider.")
    return 0 if v["ok"] else 1


def cmd_register(a):
    o, p = load_pair(a.dir, a.name)
    try:
        r = call(a.engine, "POST", "/mapping/register", {"ontology": o, "indexProvider": p, "force": a.force, "init": not a.no_init})["data"]
    except EngineError as e:
        if e.status == 409 and isinstance(e.body, dict):
            r = e.body.get("data", {})
            print_report(r["report"])
            print(f"\nNot registered: {r.get('message')}. Fix the errors, or --force.")
            return 1
        sys.exit(f"register failed: {e} {error_text(e.body)}")
    print_report(r["report"])
    print(f"\n{r['message']}" + ("" if r.get("initialized") else " (not initialised)"))
    print(f"Next: `{os.path.basename(sys.argv[0])} queries {o['ont']}`.")
    return 0


def found(value, key):
    """the first non-empty value under key, anywhere in a response (rows sit in the cursor's first page)"""
    if isinstance(value, dict):
        if value.get(key):
            return value[key]
        value = list(value.values())
    if isinstance(value, list):
        for v in value:
            r = found(v, key)
            if r:
                return r
    return None


def first_queries(ontology):
    """one pattern per relationship pair, then one per entity type"""
    out = []
    for r in ontology.get("relationshipTypes", []):
        for p in r.get("ePairs", []):
            out.append(f"MATCH (a:{p['eTypeA']})-[r:{r['rType']}]->(b:{p['eTypeB']}) RETURN *")
    for e in ontology.get("entityTypes", []):
        out.append(f"MATCH (n:{e['eType']}) RETURN *")
    return out


def cmd_queries(a):
    ont = load_pair(a.dir, a.name)[0] if not a.registered else call(a.engine, "GET", f"/catalog/ontology/{a.name}")["data"]
    for q in first_queries(ont):
        try:
            d = call(a.engine, "GET", "/query/cypher/run", params={"cypher": q, "ontology": a.name, "pageSize": a.page_size})
            rows, err = found(d, "assignments") or [], found(d, "errorDescription")
            print(f"  {'ERROR' if err else str(len(rows)) + ' rows':<10} {q}" + (f"\n             {err[:200]}" if err else ""))
        except EngineError as e:
            print(f"  {'HTTP ' + str(e.status):<10} {q}\n             {error_text(e.body)}")
    print(f"\n(first {a.page_size} rows each; --page-size for more)")
    return 0


def cmd_plugins(a):
    for p in call(a.engine, "GET", "/mapping/plugins")["data"]:
        where = p.get("phase") or ""
        print(f"  {p['kind']:<12} {p['name']:<18} {where:<7} {p.get('description', '')}")
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0], formatter_class=argparse.RawDescriptionHelpFormatter,
                                 epilog=__doc__.split("\n\n", 1)[1])
    ap.add_argument("--engine", default=DEFAULT_ENGINE, help="YANG-DB's base URL (default %(default)s)")
    ap.add_argument("--dir", default=".", help="where the pair is written and read (default: here)")
    sub = ap.add_subparsers(dest="command", required=True)

    s = sub.add_parser("suggest", help="suggest an ontology and index provider for indices")
    s.add_argument("indices", nargs="+", help="index names and patterns; together they make one schema")
    s.add_argument("--name", help="the ontology's name (default: from the first entity)")
    s.add_argument("--choose", action="append", metavar="ELEMENT=OPTION", help="answer a choice (repeatable)")
    s.add_argument("--rename", action="append", metavar="OLD=NEW", help="rename a type, or Type.property (repeatable)")
    s.add_argument("--force", action="store_true", help="overwrite the files of an earlier suggestion")
    s.set_defaults(fn=cmd_suggest)

    v = sub.add_parser("validate", help="check the pair against the data")
    v.add_argument("name")
    v.add_argument("--registered", action="store_true", help="check the pair registered under NAME instead of the files")
    v.add_argument("--apply", action="store_true", help="apply the recommendations that patch the index provider")
    v.add_argument("-v", "--verbose", action="store_true", help="show info findings (counts, coverage) too")
    v.set_defaults(fn=cmd_validate)

    r = sub.add_parser("register", help="check, then register and initialise the pair")
    r.add_argument("name")
    r.add_argument("--force", action="store_true", help="register even with errors")
    r.add_argument("--no-init", action="store_true", help="don't initialise the ontology")
    r.set_defaults(fn=cmd_register)

    q = sub.add_parser("queries", help="run a first query per relationship and entity type")
    q.add_argument("name")
    q.add_argument("--registered", action="store_true", help="take the ontology from the engine instead of the file")
    q.add_argument("--page-size", type=int, default=10)
    q.set_defaults(fn=cmd_queries)

    sub.add_parser("plugins", help="the installed plugins").set_defaults(fn=cmd_plugins)

    a = ap.parse_args(argv)
    try:
        return a.fn(a)
    except EngineError as e:
        sys.exit(f"{e}: {error_text(e.body)}")
    except urllib.error.URLError as e:
        sys.exit(f"can't reach {a.engine}: {e.reason}")


if __name__ == "__main__":
    sys.exit(main())
