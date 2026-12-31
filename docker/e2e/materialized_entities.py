#!/usr/bin/env python3
"""F51.3: the engine builds, refreshes and drops materialized entities, on a real OpenSearch with its transform plugin.

First that every call is refused while the feature is off (the default). Then --enable-cmd turns it on and:
- the FlightSummaries checks of doc_queries.py (materialized_entities_check), with the engine as the builder;
- on a small index of its own: values of documents without the field, a text key with the id's separator, a definition
  that changed, an index the engine didn't build, and a rebuild behind an alias with an untyped node before and after the
  swap (Q129), with the time of the last run in the query's profile.

    python3 docker/e2e/materialized_entities.py --enable-cmd "docker exec dragons-graph sh -c \\
      'printf \"\\nfuse.materialized.enabled = true\\n\" >> /opt/engine/config/application.conf' && docker restart dragons-graph"

Deletes its indices; the ontologies stay registered. Python 3 standard library only.
"""
import argparse, json, os, subprocess, sys, time, urllib.error, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from doc_queries import _page_data, _pmap, materialized_entities_check, run  # noqa: E402
from load_tutorial import http  # noqa: E402
from provider_restart import wait_healthy  # noqa: E402

NAME, SOURCE, READ_AS = "Pairs", "f51_3_events", "f51_3_pairs"
DOCS = [{"a": "x", "b": "1", "n": 4, "at": "2025-01-01T01:00:00Z", "k": 7}, {"a": "x", "b": "1", "n": 7, "at": "2025-01-01T02:00:00Z", "k": 7},
        {"a": "x", "b": "2", "k": 8}, {"a": "y", "b": "1", "n": 1, "k": 7, "off": True}]
failed = 0


def check(title, ok, detail=""):
    global failed
    failed += not ok
    print(f"  {'PASS' if ok else 'FAIL':5} {title}" + ("" if ok else f"\n        {str(detail)[:600]}"))


def call(method, url, body=None):
    """(status, body), an error status included"""
    request = urllib.request.Request(url, method=method, headers={"Content-Type": "application/json", "Accept": "application/json"},
                                     data=None if body is None else json.dumps(body).encode())
    try:
        with urllib.request.urlopen(request, timeout=120) as r:
            return r.status, json.loads(r.read() or b"null")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace")


class Engine:
    """builds with the engine's calls, for one ontology; the methods of materialize.py"""

    def __init__(self, fuse, ontology, entities):
        self.url, self.entities = f"{fuse}/catalog/indexProvider/{ontology}/materialized", entities

    def each(self, method, after="", want=(200, 202)):
        for entity in self.entities:
            status, body = call(method, f"{self.url}/{entity}{after}")
            if status not in want:
                raise RuntimeError(f"{method} {entity}{after}: {status} {body}")

    def wait(self, os_url, timeout=240):
        end = time.time() + timeout
        for entity in self.entities:
            while True:
                now = call("GET", f"{self.url}/{entity}")[1]["data"]
                if now["status"] == "finished":
                    http("POST", f"{os_url}/{now['index']}/_refresh")
                    break
                if now["status"] != "running" or time.time() > end:
                    raise RuntimeError(f"{entity}: {now}")
                time.sleep(2)

    def build(self, os_url, source=None):
        self.each("POST")
        self.wait(os_url)

    def refresh(self, os_url):
        self.each("POST", "/refresh")
        self.wait(os_url)

    def drop(self, os_url):
        # 404: before the first registration
        self.each("DELETE", "", (200, 404))


def ontology():
    kinds = {"id": "string", "type": "string", "a": "string", "b": "string", "k": "int", "n": "int", "events": "int", "mean": "float",
             "least": "int", "last": "datetime"}
    return {"ont": NAME, "relationshipTypes": [], "enumeratedTypes": [], "compositeTypes": [],
            "properties": [{"pType": p, "name": p, "type": t} for p, t in kinds.items()],
            "entityTypes": [{"eType": "Event", "name": "Event", "metadata": ["id", "type"], "properties": ["a", "b", "n"]},
                            {"eType": "Pair", "name": "Pair", "metadata": ["id", "type"], "properties": ["a", "b", "events", "mean", "least", "last"]},
                            {"eType": "Number", "name": "Number", "metadata": ["id", "type"], "properties": ["k", "events"]}]}


def provider(index, separator=":"):
    pair = {"source": SOURCE, "index": index, "idTemplate": f"pair:{{a}}{separator}{{b}}",
            "key": [{"field": "a", "name": "a"}, {"field": "b", "name": "b"}],
            "values": [{"name": "events", "function": "count"}, {"name": "mean", "function": "avg", "field": "n"},
                       {"name": "least", "function": "min", "field": "n"}, {"name": "last", "function": "max", "field": "at"}]}
    number = {"source": SOURCE, "query": {"bool": {"must_not": [{"term": {"off": True}}]}}, "idTemplate": "k{k}",
              "key": [{"field": "k", "name": "k"}], "values": [{"name": "events", "function": "count"}]}
    return {"ontology": NAME, "relations": [], "entities": [
        {"type": "Event", "partition": "static", "mapping": "Event", "idField": "no", "props": {"values": [SOURCE]}},
        {"type": "Pair", "partition": "static", "mapping": "Event", "idField": "pairId", "props": {"values": [READ_AS]}, "materialized": pair},
        {"type": "Number", "partition": "static", "mapping": "Event", "idField": "numberId", "props": {"values": ["f51_3_numbers"]}, "materialized": number}]}


def pairs_check(fuse, os_url):
    print("\nMaterialized entities: definitions, refusals and a rebuild behind an alias (F51.3, Q129)")
    engine = Engine(fuse, NAME, ["Pair", "Number"])
    pair = f"{engine.url}/Pair"

    def register(index, separator=":"):
        http("POST", f"{fuse}/catalog/ontology", ontology())
        http("POST", f"{fuse}/catalog/indexProvider", provider(index, separator))

    def store(no, doc):
        http("PUT", f"{os_url}/{SOURCE}/_doc/{no}?refresh=true", dict(doc, no=f"e{no}"))

    def found(query):
        """{id: properties} of every node, or the error"""
        r = run(fuse, query, ontology=NAME)
        return r.get("error") or {str(e.get("id") or e.get("eID")): dict(_pmap(e), type=e["eType"])
                                  for a in (_page_data(r) or {}).get("assignments") or [] for e in a["entities"]}

    def clean():
        for index in ("f51_3_pairs_1", "f51_3_pairs_2", "f51_3_numbers"):
            for url in (f"_plugins/_transform/yangdb-{index}?force=true", index, f"_ingest/pipeline/yangdb-{index}"):
                call("DELETE", f"{os_url}/{url}")
        call("DELETE", f"{os_url}/{SOURCE}")

    clean()
    try:
        keyword, whole = {"type": "keyword"}, {"type": "integer"}
        http("PUT", f"{os_url}/{SOURCE}", {"mappings": {"properties": {"no": keyword, "a": keyword, "b": keyword, "n": whole, "k": whole,
                                                                       "at": {"type": "date"}, "off": {"type": "boolean"}}}})
        for no, doc in enumerate(DOCS):
            store(no, doc)
        register("f51_3_pairs_1")
        status, _ = call("POST", f"{pair}/refresh")
        check("a refresh before a build is refused (409)", status == 409, status)
        store(9, {"a": "x:1", "b": "1", "k": 7})
        status, body = call("POST", pair)
        check("a text key with the id's separator refuses the build (400) and names the document", status == 400 and "document 9" in str(body), (status, body))
        check("... and nothing is created", call("GET", f"{os_url}/f51_3_pairs_1")[0] == 404)
        http("DELETE", f"{os_url}/{SOURCE}/_doc/9?refresh=true")

        engine.build(os_url)
        got = found("MATCH (p:Pair) RETURN *")
        want = {"pair:x:1": (2, 5.5, 4, 1735696800000), "pair:x:2": (1, None, None, None), "pair:y:1": (1, 1.0, 1, None)}
        check("counts, an average, a minimum and a last date; no value where no document had one", not isinstance(got, str)
              and {i: tuple(p.get(name) for name in ("events", "mean", "least", "last")) for i, p in got.items()} == want, f"got {got}, expected {want}")
        got = found("MATCH (n:Number) RETURN *")
        check("a whole number as the key, and only the documents of the definition's query", not isinstance(got, str)
              and {i: (p.get("k"), p.get("events")) for i, p in got.items()} == {"k7": (7, 2), "k8": (8, 1)}, got)
        events = {f"e{no}" for no in range(len(DOCS))}
        got = found("MATCH (n) RETURN *")
        check("an untyped node reads an entity behind an alias (Q129)", not isinstance(got, str)
              and set(got) == events | set(want) | {"k7", "k8"} and got["pair:x:1"]["type"] == "Pair", got)
        status, body = call("POST", pair)
        check("a second build is refused (409)", status == 409 and "exists already" in str(body), (status, body))
        status, body = call("PUT", f"{os_url}/f51_3_pairs_1/_doc/z", {"a": "x:1", "b": "1", "_doc_count": 1})
        check("the pipeline refuses a separator that arrives during a run", status == 400 and "separator" in str(body), (status, body))
        store(4, {"a": "x", "b": "3", "k": 8})
        engine.refresh(os_url)
        got = found("MATCH (p:Pair) RETURN *")
        check("a refresh adds the new pair", set(got) == set(want) | {"pair:x:3"}, got)
        want["pair:x:3"] = (1, None, None, None)

        # a rebuild next to the index that is read, then the alias swap. With another separator ':' may be in a key, and the
        # transform's own document ids for these two are the same
        store(5, {"a": "p:1", "b": "2"})
        store(6, {"a": "p", "b": "1:2"})
        http("DELETE", f"{os_url}/{SOURCE}/_doc/3?refresh=true")  # the only event of pair:y:1
        register("f51_3_pairs_2", "*")
        status, body = call("POST", f"{pair}/refresh")
        check("a changed definition needs a build, not a refresh (409)", status == 409, (status, body))
        first = call("GET", f"{fuse}/catalog/indexProvider/{NAME}/materialized/Pair")[1]["data"]
        check("the new index is not built yet", first["status"] == "none" and first["index"] == "f51_3_pairs_2", first)
        only_pair = Engine(fuse, NAME, ["Pair"])
        only_pair.build(os_url)
        check("queries read the old index until the swap", set(found("MATCH (p:Pair) RETURN *")) == set(want))

        def profile():
            query = urllib.parse.urlencode({"cypher": "MATCH (p:Pair) RETURN *", "ontology": NAME, "profile": "true"})
            told = http("GET", f"{fuse}/query/cypher/run?{query}")["profile"].get("materialized") or []
            return {m["entity"]: m for m in told}
        before = profile()
        check("the profile has the last run of the index that is read", set(before) == {"Pair", "Number"}
              and before["Pair"]["index"] == "f51_3_pairs_1" and before["Pair"]["status"] == "finished" and before["Pair"].get("lastRun"), before)
        http("POST", f"{os_url}/_aliases", {"actions": [{"remove": {"index": "f51_3_pairs_1", "alias": READ_AS}}, {"add": {"index": "f51_3_pairs_2", "alias": READ_AS}}]})
        got = found("MATCH (n) RETURN *")
        check("after the swap: the new ids, and the entity whose events are gone is gone", not isinstance(got, str)
              and {i for i, p in got.items() if p["type"] == "Pair"} == {"pair:x*1", "pair:x*2", "pair:x*3", "pair:p:1*2", "pair:p*1:2"}, got)
        after = profile()
        check("... and the profile follows", after["Pair"]["index"] == "f51_3_pairs_2" and after["Pair"]["lastRun"] > before["Pair"]["lastRun"], after)

        call("DELETE", f"{os_url}/_plugins/_transform/yangdb-f51_3_numbers?force=true")
        http("DELETE", f"{os_url}/f51_3_numbers")
        http("PUT", f"{os_url}/f51_3_numbers", {})
        status, body = call("DELETE", f"{engine.url}/Number")
        check("an index the engine didn't build is not dropped (409)", status == 409 and call("GET", f"{os_url}/f51_3_numbers")[0] == 200, (status, body))
        only_pair.drop(os_url)
        left = [url for url in ("f51_3_pairs_2", "_ingest/pipeline/yangdb-f51_3_pairs_2", "_plugins/_transform/yangdb-f51_3_pairs_2")
                if call("GET", f"{os_url}/{url}")[0] != 404]
        check("a drop deletes the index, the pipeline and the transform", not left, left)
    except Exception as e:  # noqa: BLE001
        body = e.read().decode(errors="replace")[:400] if isinstance(e, urllib.error.HTTPError) else ""
        check("definitions and rebuild", False, f"{type(e).__name__}: {e} {body}")
    finally:
        clean()


def main(argv=None):
    global failed
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--enable-cmd", help="turns the feature on and restarts the engine; without it, it must be on already")
    a = p.parse_args(argv)
    if a.enable_cmd:
        print("\nMaterialized entities: off by default (F51.3)")
        for method, after in (("POST", ""), ("POST", "/refresh"), ("GET", ""), ("DELETE", "")):
            status, body = call(method, f"{a.fuse}/catalog/indexProvider/{NAME}/materialized/Pair{after}")
            check(f"{method} {after or 'the entity'} is refused (403)", status == 403 and "fuse.materialized.enabled" in str(body), (status, body))
        subprocess.run(a.enable_cmd, shell=True, check=True)
        wait_healthy(a.fuse)
    pairs_check(a.fuse, a.opensearch)
    failed += materialized_entities_check(a.fuse, a.opensearch, Engine(a.fuse, "FlightSummaries", ["Carrier", "Shift", "Route"]))
    print(f"\n{'ALL PASS' if not failed else f'{failed} check(s) not passing'}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
