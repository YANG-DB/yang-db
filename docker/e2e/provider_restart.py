#!/usr/bin/env python3
"""Q86: an index provider posted to the catalog is still there after a restart of the same engine container.

Registers the ontology RestartProbe over an index of its own whose name is not the one the engine would generate for the
type, restarts the engine with --restart-cmd, and requires the same provider and the same rows. The provider is posted
twice, the first time over another index, so the second one has to replace the stored file.

    python3 docker/e2e/provider_restart.py --restart-cmd "docker restart dragons-graph"

Leaves the ontology and provider registered (the catalog has no delete); deletes its index. Python 3 standard library only.
"""
import argparse, os, subprocess, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from doc_queries import run  # noqa: E402
from load_tutorial import http  # noqa: E402

NAME, INDEX, DOCS = "RestartProbe", "provider-restart-docs", 3
ONTOLOGY = {"ont": NAME, "relationshipTypes": [], "enumeratedTypes": [], "compositeTypes": [],
            "entityTypes": [{"eType": "Probe", "name": "Probe", "metadata": ["id", "type"], "properties": ["name"]}],
            "properties": [{"pType": "id", "name": "id", "type": "string"}, {"pType": "type", "name": "type", "type": "string"},
                           {"pType": "name", "name": "name", "type": "string"}]}


def provider(index):
    return {"ontology": NAME, "relations": [], "entities": [
        {"type": "Probe", "partition": "static", "mapping": "Event", "idField": "probeId", "props": {"values": [index]}}]}


def answers(fuse):
    """what a restart must not change: the registered provider and the query's row count"""
    result = run(fuse, "MATCH (p:Probe) RETURN p", ontology=NAME)
    try:
        registered = http("GET", f"{fuse}/catalog/indexProvider/{NAME}")["data"]
    except OSError as e:
        registered = str(e)
    return registered, result.get("rows", result.get("error"))


def wait_healthy(fuse, seconds=300):
    end = time.time() + seconds
    while time.time() < end:
        try:
            http("GET", f"{fuse}/health", timeout=5)
            return
        except (OSError, ValueError):
            time.sleep(2)
    sys.exit(f"FAIL  the engine is not healthy {seconds} s after the restart")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--restart-cmd", required=True)
    a = p.parse_args(argv)

    for i in range(DOCS):
        http("PUT", f"{a.opensearch}/{INDEX}/_doc/{i}?refresh=true", {"probeId": f"p{i}", "name": f"probe {i}"})
    try:
        http("POST", f"{a.fuse}/catalog/ontology", ONTOLOGY)
        http("POST", f"{a.fuse}/catalog/indexProvider", provider("another-index"))
        http("POST", f"{a.fuse}/catalog/indexProvider", provider(INDEX))
        before = answers(a.fuse)
        subprocess.run(a.restart_cmd, shell=True, check=True)
        wait_healthy(a.fuse)
        after = answers(a.fuse)
    finally:
        http("DELETE", f"{a.opensearch}/{INDEX}")
    ok = before[1] == DOCS and after == before
    print(f"{'PASS' if ok else 'FAIL'}  the posted index provider and its {DOCS} rows survive a restart (Q86)")
    if not ok:
        print(f"  before: {before}\n  after:  {after}")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
