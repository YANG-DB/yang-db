#!/usr/bin/env python3
"""Q87: a query on an index that does not exist, or that OpenSearch refuses to search, is an error, not an empty answer.

Registers the ontology MissingIndexProbe and asks for its one type while there is no index provider, while the provider
names an index that is not there, once that index exists and is empty (no rows, no error), and while it is closed. Then
the name is an alias of two indices, one of whose shards can't be allocated (Q103): OpenSearch answers with the hits of the
other index and counts no failed shard, and the query must be an error. That turns the cluster red until it ends. Also
asks for Dragons' Profession, a type stored in the Person documents: it has no index, and no rows is its answer.

    python3 docker/e2e/missing_index.py

Leaves the ontology and provider registered (the catalog has no delete); deletes its indices. Run it on a new engine: with
the provider of an earlier run registered, the first check fails. Python 3 standard library only.
"""
import argparse, os, sys, urllib.error

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from doc_queries import run  # noqa: E402
from load_tutorial import http  # noqa: E402

NAME, INDEX = "MissingIndexProbe", "missing-index-docs"
ONTOLOGY = {"ont": NAME, "relationshipTypes": [], "enumeratedTypes": [], "compositeTypes": [],
            "entityTypes": [{"eType": "NoSuchProbe", "name": "NoSuchProbe", "metadata": ["id", "type"], "properties": ["name"]}],
            "properties": [{"pType": "id", "name": "id", "type": "string"}, {"pType": "type", "name": "type", "type": "string"},
                           {"pType": "name", "name": "name", "type": "string"}]}
PROVIDER = {"ontology": NAME, "relations": [], "entities": [
    {"type": "NoSuchProbe", "partition": "static", "mapping": "Event", "idField": "probeId", "props": {"values": [INDEX]}}]}
MAPPINGS = {"properties": {"probeId": {"type": "keyword"}}}


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    a = p.parse_args(argv)
    failed = 0

    def check(what, expected, query="MATCH (p:NoSuchProbe) RETURN p", ontology=NAME, says=""):
        """expected: the number of rows, or the start of the error, which also holds says"""
        nonlocal failed
        result = run(a.fuse, query, ontology=ontology)
        got = result.get("error", result.get("rows"))
        ok = got == expected if isinstance(expected, int) else str(got).startswith(expected) and says in str(got)
        failed += not ok
        print(f"{'PASS' if ok else 'FAIL'}  {what}: {got}")

    http("POST", f"{a.fuse}/catalog/ontology", ONTOLOGY)
    check("no index provider", f"HTTP 400: no index provider is registered for ontology {NAME}; the engine searched index "
                               "nosuchprobe for NoSuchProbe, which does not exist")
    http("POST", f"{a.fuse}/catalog/indexProvider", PROVIDER)
    check("a provider that names a missing index", f"HTTP 400: index {INDEX} does not exist; the index provider of ontology "
                                                   f"{NAME} names it for NoSuchProbe")
    http("PUT", f"{a.opensearch}/{INDEX}", {"mappings": MAPPINGS})
    try:
        check("an empty index", 0)
        http("POST", f"{a.opensearch}/{INDEX}/_close")
        check("a closed index", "HTTP 500: ")
    finally:
        http("DELETE", f"{a.opensearch}/{INDEX}")
    half, lost = {"mappings": MAPPINGS, "aliases": {INDEX: {}}}, {"index.routing.allocation.require._name": "no-such-node"}
    http("PUT", f"{a.opensearch}/{INDEX}-1", half)
    try:
        check("an alias of one index", 0)
        http("PUT", f"{a.opensearch}/{INDEX}-2?wait_for_active_shards=0", {**half, "settings": lost})
        check("an alias of two indices, one without an active shard", "HTTP 500: ", says="1 of 2 shards failed or are unavailable")
    finally:
        http("DELETE", f"{a.opensearch}/{INDEX}-1,{INDEX}-2?ignore_unavailable=true")
    check("a type stored in another type's documents", 0, "MATCH (p:Profession) RETURN p", "Dragons")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
